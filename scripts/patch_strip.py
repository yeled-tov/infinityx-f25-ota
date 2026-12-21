#!/usr/bin/env python3
"""Show the Hebrew date + parasha inside the at-a-glance DATE LINE of the launcher (home) and SystemUI (lock).

Both draw their date with an ICU DateFormat and then call TextView.setText(CharSequence). We inject, right before
that setText, a call to a tiny helper org.f25.heb.H.d(context, dateText, which) that appends the Hebrew date /
parasha the F25 app publishes into secure settings (f25_hebdate / f25_hebparsha), gated by f25_hebdate_home /
f25_hebdate_lock. H is wrapped in try/catch and returns the date unchanged on any error, so the strip never breaks.

The launcher and SystemUI are signed with a private key we do NOT have, so the patched APK CANNOT be re-signed.
Instead the original APK Signing Block is carried over verbatim: on this build the system reads a system app's
certificate but does not verify its digests (the same basis the in-place launcher-clock patch already relies on),
so a stale-digest block with the real certificate keeps the app's identity and permissions.

Two steps, with apktool (d / b) run by the caller in between:

  apktool d -r APK -> DIR
  patch_strip.py inject DIR SMALI_REL WHICH     # edit smali + drop in H.smali; exit 3 = anchor gone (skip, keep stock)
  apktool b DIR -> BUILT.apk
  patch_strip.py splice ORIG.apk BUILT.apk DEX OUT.apk   # swap the one dex, re-attach the signing block, verify cert

SMALI_REL is the target .smali path under DIR (its smali dir name picks the dex, e.g. smali_classes2 -> classes2.dex).
"""
import os, struct, sys, zlib, zipfile

HELPER_REL = "org/f25/heb/H.smali"
SETTEXT = "Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V"


# ---------------------------------------------------------------- inject

def _find_method(lines, i0):
    """Return (start,end) line indices of the .method .. .end method block containing line i0."""
    start = i0
    while start >= 0 and not lines[start].lstrip().startswith(".method"):
        start -= 1
    end = i0
    while end < len(lines) and not lines[end].lstrip().startswith(".end method"):
        end += 1
    return start, end


def inject(src_dir, smali_rel, which):
    path = os.path.join(src_dir, smali_rel)
    with open(path, encoding="utf-8") as f:
        lines = f.read().split("\n")

    # the date setText: invoke-virtual {VIEW, TEXT}, Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V
    hit = None
    for i, ln in enumerate(lines):
        s = ln.strip()
        if s.startswith("invoke-virtual") and SETTEXT in s and "{" in s:
            regs = s[s.index("{") + 1:s.index("}")].replace(" ", "").split(",")
            if len(regs) == 2:
                hit = (i, regs[0], regs[1])
                break
    if hit is None:
        print("patch_strip: setText(CharSequence) anchor not found in %s - skipping" % smali_rel)
        return 3
    i, view, text = hit

    mstart, mend = _find_method(lines, i)
    locals_line = None
    for j in range(mstart, i):
        if lines[j].lstrip().startswith(".locals"):
            locals_line = j
            break
    if locals_line is None:
        print("patch_strip: no .locals in target method - skipping")
        return 3
    nloc = int(lines[locals_line].split()[1])
    # two fresh high registers as temps; keep them < 16 so const/4 and 35c invokes are valid
    t_ctx, t_which = nloc, nloc + 1
    if t_which > 15:
        print("patch_strip: not enough low registers (locals=%d) - skipping" % nloc)
        return 3
    lines[locals_line] = lines[locals_line].replace(".locals %d" % nloc, ".locals %d" % (nloc + 2))

    indent = lines[i][:len(lines[i]) - len(lines[i].lstrip())]
    block = [
        "%s# --- F25: append the Hebrew date / parasha to the date line ---" % indent,
        "%sinvoke-virtual {%s}, Landroid/widget/TextView;->getContext()Landroid/content/Context;" % (indent, view),
        "%smove-result-object v%d" % (indent, t_ctx),
        "%sconst/4 v%d, 0x%x" % (indent, t_which, which),
        "%sinvoke-static {v%d, %s, v%d}, Lorg/f25/heb/H;->d(Landroid/content/Context;Ljava/lang/CharSequence;I)Ljava/lang/CharSequence;" % (indent, t_ctx, text, t_which),
        "%smove-result-object %s" % (indent, text),
        "%s# --- end F25 ---" % indent,
    ]
    lines[i:i] = block
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))

    # drop H.smali into the SAME smali dir (same dex -> no cross-dex reference)
    smali_root = os.path.join(src_dir, smali_rel.replace("\\", "/").split("/")[0])
    helper_dst = os.path.join(smali_root, HELPER_REL.replace("/", os.sep))
    os.makedirs(os.path.dirname(helper_dst), exist_ok=True)
    here = os.path.dirname(os.path.abspath(__file__))
    with open(os.path.join(here, "strip_patch", "H.smali"), encoding="utf-8") as f:
        helper = f.read()
    with open(helper_dst, "w", encoding="utf-8", newline="\n") as f:
        f.write(helper)
    print("patch_strip: injected into %s (locals %d->%d, which=%d), added %s"
          % (smali_rel, nloc, nloc + 2, which, HELPER_REL))
    return 0


# ---------------------------------------------------------------- splice

def _cd_offset(d):
    i = d.rfind(b"PK\x05\x06")
    if i < 0:
        raise SystemExit("splice: no EOCD")
    return struct.unpack_from("<I", d, i + 16)[0], i


def _sig_block(d, cd):
    if d[cd - 16:cd] != b"APK Sig Block 42":
        raise SystemExit("splice: no APK Signing Block (nothing to preserve)")
    size2 = struct.unpack_from("<Q", d, cd - 24)[0]
    start = cd - 8 - size2
    if struct.unpack_from("<Q", d, start)[0] != size2:
        raise SystemExit("splice: malformed signing block")
    return d[start:cd]


def _v2_cert_sha256(path):
    import hashlib
    d = open(path, "rb").read()
    cd, _ = _cd_offset(d)
    blk = _sig_block(d, cd)
    p, end = 8, len(blk) - 24
    while p < end:
        plen = struct.unpack_from("<Q", blk, p)[0]
        pid = struct.unpack_from("<I", blk, p + 8)[0]
        if pid == 0x7109871a:                      # APK Signature Scheme v2
            v = blk[p + 12:p + 8 + plen]           # value = length-prefixed sequence of signers
            u = lambda b, o: struct.unpack_from("<I", b, o)[0]
            # signers (u32 len) -> first signer (u32 len)
            signer = v[8:8 + u(v, 4)]
            sd = signer[4:4 + u(signer, 0)]        # signed data (u32 len)
            do = 4 + u(sd, 0)                      # skip digests (u32 len + body)
            certs = sd[do + 4:do + 4 + u(sd, do)]  # certificates (u32 len)
            cert = certs[4:4 + u(certs, 0)]        # first cert (u32 len + DER)
            return hashlib.sha256(cert).hexdigest()
        p += 8 + plen
    return None


def splice(orig_path, built_path, dexname, out_path):
    orig = open(orig_path, "rb").read()
    cd, _ = _cd_offset(orig)
    sig = _sig_block(orig, cd)

    zorig = zipfile.ZipFile(orig_path)
    zbuilt = zipfile.ZipFile(built_path)
    new_dex = zbuilt.read(dexname)

    out = bytearray()
    central = []
    count = 0
    for info in zorig.infolist():
        name = info.filename
        if name.endswith("/"):
            continue
        data = new_dex if name == dexname else zorig.read(name)
        stored = (info.compress_type == zipfile.ZIP_STORED) or name == dexname
        if stored:
            raw = data
            method = 0
        else:
            co = zlib.compressobj(6, zlib.DEFLATED, -15)
            raw = co.compress(data) + co.flush()
            method = 8
        crc = zlib.crc32(data) & 0xffffffff
        # local header
        lho = len(out)
        extra = b""
        if stored:
            # zipalign: pad extra so the data starts 4-byte aligned (4096 for .so)
            align = 4096 if name.endswith(".so") else 4
            header_end = lho + 30 + len(name)
            pad = (-header_end) % align
            extra = b"\x00" * pad
        out += struct.pack("<IHHHHHIIIHH", 0x04034b50, 20, 0, method, 0, 0,
                           crc, len(raw), len(data), len(name), len(extra))
        out += name.encode("utf-8") + extra + raw
        central.append((name, method, crc, len(raw), len(data), lho))
        count += 1

    # carry the original signing block over verbatim, immediately before the central directory
    out += sig
    cd_start = len(out)
    for name, method, crc, clen, ulen, lho in central:
        nb = name.encode("utf-8")
        out += struct.pack("<IHHHHHHIIIHHHHHII", 0x02014b50, 20, 20, 0, method, 0, 0,
                           crc, clen, ulen, len(nb), 0, 0, 0, 0, 0, lho)
        out += nb
    cd_size = len(out) - cd_start
    out += struct.pack("<IHHHHIIH", 0x06054b50, 0, 0, count, count, cd_size, cd_start, 0)

    with open(out_path, "wb") as f:
        f.write(out)

    a = _v2_cert_sha256(orig_path)
    b = _v2_cert_sha256(out_path)
    if a != b or not b:
        raise SystemExit("splice: certificate changed (%s -> %s) - aborting" % (a, b))
    # sanity: the output must still open as a zip and contain the new dex
    z = zipfile.ZipFile(out_path)
    assert z.read(dexname) == new_dex, "dex mismatch in output"
    print("patch_strip: spliced %s into %s; signing certificate preserved (%s)" % (dexname, os.path.basename(out_path), b[:16]))
    return 0


# ---------------------------------------------------------------- cli

def main(argv):
    if len(argv) >= 4 and argv[1] == "inject":
        return inject(argv[2], argv[3].replace("\\", "/"), int(argv[4]) if len(argv) > 4 else 0)
    if len(argv) == 6 and argv[1] == "splice":
        return splice(argv[2], argv[3], argv[4], argv[5])
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
