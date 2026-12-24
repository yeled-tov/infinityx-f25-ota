#!/usr/bin/env python3
"""Show the Hebrew date + parasha inside the at-a-glance DATE LINE of the launcher (home) and SystemUI (lock).

Every place that builds that line formats the date with an ICU DateFormat.format(Object), so the patch hooks the
FORMATTED STRING, not one particular view: right after each such call, org.f25.heb.H.s(context, date, which) appends
the text for today from the table the F25 app publishes (see strip_patch/H.smali). The launcher has three of them,
one per quickspace style - QuickEventsController (extended / alternate), QuickSpaceView and DateTextView (single
line) - and they must all be patched together, because QuickSpaceView compares its own date with the event title to
hide a duplicate. SystemUI has two date lines, and which one a phone shows depends on its settings: the smartspace view
(IcuDateTextView) and, on a phone where nothing was chosen yet and with every custom clock, Android's own line
(KeyguardSliceProvider). In both the hook lands before the "text did not change" check, so a new date or a flipped switch
shows on the next minute tick.

The launcher and SystemUI are signed with a private key we do NOT have, so the patched APK CANNOT be re-signed.
Instead the original APK Signing Block is carried over verbatim: on this build the system reads a system app's
certificate but does not verify its digests (the same basis the in-place launcher-clock patch already relies on),
so a stale-digest block with the real certificate keeps the app's identity and permissions.

Two steps, with apktool (d / b) run by the caller in between:

  apktool d -r APK -> DIR
  patch_strip.py inject DIR TARGET WHICH        # edit smali + drop in H.smali; exit 3 = anchor gone (skip, keep stock)
  patch_strip.py settings DIR                   # launcher only: our entry in its settings list (P.smali); same exit codes
  patch_strip.py hold DIR                       # launcher only: the long press on the navigation handle works without Google's app
  patch_strip.py dial DIR ACTIVITY              # launcher and dialer: a digit of the keypad begins to dial (K.smali)
  patch_strip.py hide DIR DEXES                 # Settings only: blocked rows and pages are not there (X.smali); writes the dex names
  apktool b DIR -> BUILT.apk
  patch_strip.py splice ORIG.apk BUILT.apk DEX OUT.apk   # swap the dex (or a,b), re-attach the signing block, verify cert

TARGET is a .smali file, or a directory whose every .smali with a date format is patched, under DIR (its top smali
dir name picks the dex, e.g. smali_classes2 -> classes2.dex). Several of them, with a comma between, are independent: one
that no longer fits is left out with a warning. WHICH: 0 = home switch, 1 = lock switch.
"""
import os, re, struct, sys, zlib, zipfile

HELPER_CALL = "Lorg/f25/heb/H;->s(Landroid/content/Context;Ljava/lang/String;I)Ljava/lang/String;"
FORMAT = re.compile(r"Landroid/icu/text/DateFormat;->format\(Ljava/(?:lang/Object|util/Date);\)Ljava/lang/String;")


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


def _patch_method(lines, i, which):
    """Hook the DateFormat.format call at line i. Returns the new line list, or None if the code is not as expected."""
    mstart, mend = _find_method(lines, i)
    res = next((j for j in range(i + 1, mend) if lines[j].strip()), None)
    m = re.match(r"\s*move-result-object ([vp]\d+)$", lines[res]) if res is not None else None
    loc = next((j for j in range(mstart, i) if lines[j].strip().startswith(".locals ")), None)
    if not m or loc is None:
        return None
    text, n = m.group(1), int(lines[loc].split()[1])
    # the method reuses its parameter registers, so the context is saved at entry in a register of our own
    sig = lines[mstart]
    if " static " in sig:
        if "(Landroid/content/Context;" not in sig:
            return None
        save = ["    move-object/from16 v%d, p0" % n]
    else:
        sup = next((ln.split()[1] for ln in lines if ln.startswith(".super ")), "")
        owner = "Landroid/content/ContentProvider;" if sup.endswith("Provider;") else "Landroid/view/View;"
        save = ["    invoke-virtual {p0}, %s->getContext()Landroid/content/Context;" % owner,
                "    move-result-object v%d" % n]
    params = 3                                    # generous: this + a wide argument
    if n + 2 + params > 16:                       # 35c invokes and const/4 only reach v0..v15
        return None
    call = ["    const/4 v%d, 0x%x" % (n + 1, which),
            "    invoke-static {v%d, %s, v%d}, %s" % (n, text, n + 1, HELPER_CALL),
            "    move-result-object %s" % text]
    return (lines[:loc] + ["    .locals %d" % (n + 2)] + save + lines[loc + 1:res + 1] + call + lines[res + 1:])


def inject(src_dir, targets, which):
    bad = [t for t in targets.split(",") if _inject(src_dir, t, which)]
    if len(bad) == len(targets.split(",")):
        return 3
    for t in bad:
        print("::warning::no Hebrew date in " + t)
    return 0


def _inject(src_dir, target, which):
    root = os.path.join(src_dir, target)
    files = [root] if root.endswith(".smali") else sorted(
        os.path.join(d, f) for d, _, fs in os.walk(root) for f in fs if f.endswith(".smali"))
    done = {}
    for path in files:
        if not os.path.isfile(path):
            continue
        with open(path, encoding="utf-8") as f:
            lines = f.read().split("\n")
        hits = [i for i, ln in enumerate(lines) if FORMAT.search(ln)]
        if not hits:
            continue
        for i in reversed(hits):                  # bottom up, so earlier indices stay valid
            lines = _patch_method(lines, i, which)
            if lines is None:
                print("patch_strip: unexpected code around the date format in %s - skipping" % path)
                return 3
        done[path] = lines
    if not done:
        print("patch_strip: no date format found under %s - skipping" % target)
        return 3
    for path, lines in done.items():              # all or nothing: written only once every site is understood
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(lines))
        print("patch_strip: hooked the date in %s (which=%d)" % (os.path.basename(path), which))

    _drop_helper(src_dir, target, "H.smali")
    return 0


def _drop_helper(src_dir, target, name):
    """Put a helper class into the SAME smali dir as the patched code (same dex -> no cross-dex reference)."""
    dst = os.path.join(src_dir, target.split("/")[0], "org", "f25", "heb", name)
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    here = os.path.dirname(os.path.abspath(__file__))
    with open(os.path.join(here, "strip_patch", name), encoding="utf-8") as f:
        helper = f.read()
    with open(dst, "w", encoding="utf-8", newline="\n") as f:
        f.write(helper)


# ---------------------------------------------------------------- settings entry

SETTINGS = "smali_classes2/com/android/launcher3/settings/SettingsActivity$LauncherSettingsFragment.smali"


def settings(src_dir):
    """Launcher settings: hand the finished list to org.f25.heb.P.add, which adds our "Custom settings" entry."""
    path = os.path.join(src_dir, *SETTINGS.split("/"))
    if not os.path.isfile(path):
        print("patch_strip: no launcher settings fragment - skipping the settings entry")
        return 3
    with open(path, encoding="utf-8") as f:
        text = f.read()
    text, n = re.subn(
        r"(->setPreferencesFromResource\(ILjava/lang/String;\)V\n"
        r"(?:\s*(?:\.line \d+)?\n)*"
        r"\s*invoke-virtual \{p0\}, [^\n]*->getPreferenceScreen\(\)Landroidx/preference/PreferenceScreen;\n\s*\n?"
        r"\s*move-result-object ([vp]\d+)\n)",
        r"\1\n    invoke-static/range {\2 .. \2}, Lorg/f25/heb/P;->add(Landroidx/preference/PreferenceScreen;)V\n", text)
    if n != 1:
        print("patch_strip: the launcher settings code changed (%d matches) - skipping the settings entry" % n)
        return 3
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    _drop_helper(src_dir, SETTINGS, "P.smali")
    print("patch_strip: added the custom settings entry to the launcher settings")
    return 0


# ---------------------------------------------------------------- the long press on the navigation handle

HOLD = "smali_classes2/com/android/quickstep/util/ContextualSearchStateManager.smali"


def hold(src_dir):
    """The launcher lets the long press through only if Google's own app can answer it. The Google app that comes with
    the phone cannot, until it was updated from the store, so on a new phone the translation on the phone never opened
    either. Any app that answers counts now; who gets the press is the system's decision (f25d.sh)."""
    path = os.path.join(src_dir, *HOLD.split("/"))
    if not os.path.isfile(path):
        print("patch_strip: the launcher has no %s" % HOLD)
        return 3
    with open(path, encoding="utf-8") as f:
        text = f.read()
    gap = r"(?:\s*(?:\.line \d+)?\n)*"
    text, n = re.subn(
        r'(const-string [vp]\d+, "android\.app\.contextualsearch\.action\.LAUNCH_CONTEXTUAL_SEARCH"\n' + gap +
        r"\s*invoke-direct \{([vp]\d+), [vp]\d+\}, Landroid/content/Intent;-><init>\(Ljava/lang/String;\)V\n" + gap +
        r"\s*iget-object [vp]\d+, [vp]\d+, [^\n]*->mContextualSearchPackage:Ljava/lang/String;\n)" + gap +
        r"\s*invoke-virtual \{\2, [vp]\d+\}, Landroid/content/Intent;->setPackage\([^\n]*\n" + gap +
        r"\s*move-result-object \2\n", r"\1", text)
    if n != 1:
        print("patch_strip: the launcher's long press code changed (%d matches)" % n)
        return 3
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("patch_strip: the long press on the navigation handle works with every app that answers it")
    return 0


# ---------------------------------------------------------------- a digit begins to dial

def dial(src_dir, activity):
    """The activity asks K.down about every key that nothing on its screen wanted."""
    path, dex = _find(src_dir, activity)
    if not path:
        print("patch_strip: there is no %s" % activity)
        return 3
    with open(path, encoding="utf-8") as f:
        lines = f.read().split("\n")
    ask = ["    invoke-static/range {p0 .. p2}, Lorg/f25/heb/K;->down(Landroid/app/Activity;ILandroid/view/KeyEvent;)Z", "",
           "    move-result v0", "", "    if-eqz v0, :f25_own", "", "    return v0", "", "    :f25_own"]
    at = [i for i, ln in enumerate(lines) if re.match(r"\.method public (final )?onKeyDown\(ILandroid/view/KeyEvent;\)Z$", ln)]
    if at:
        _, end = _find_method(lines, at[0])
        loc = next((i for i in range(at[0], end) if lines[i].strip().startswith(".locals ")), None)
        if loc is None or lines[at[0] + 1:loc] != []:
            print("patch_strip: onKeyDown of %s is not as expected" % activity)
            return 3
        if lines[loc].strip() == ".locals 0":
            lines[loc] = "    .locals 1"
        first = next(i for i in range(loc + 1, end) if lines[i].strip() and not lines[i].strip().startswith((".", "#")))
        if any(ln.strip().startswith(".annotation") for ln in lines[loc:first]):
            print("patch_strip: onKeyDown of %s has annotations inside" % activity)
            return 3
        lines[first:first] = ask + [""]
    else:
        sup = next((ln.split()[1] for ln in lines if ln.startswith(".super ")), None)
        if not sup:
            return 3
        lines += [".method public onKeyDown(ILandroid/view/KeyEvent;)Z", "    .locals 1", ""] + ask + [
            "    invoke-super {p0, p1, p2}, %s->onKeyDown(ILandroid/view/KeyEvent;)Z" % sup, "", "    move-result v0", "", "    return v0",
            ".end method", ""]
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))
    _drop_helper(src_dir, "smali" if dex == "classes.dex" else "smali_" + dex[:-4], "K.smali")
    print("patch_strip: a digit begins to dial in %s (%s)" % (activity.split("/")[-1], dex))
    return 0


# ---------------------------------------------------------------- Settings without the rows that are blocked

def _find(src_dir, name):
    """(path, "classesN.dex") of a class in whichever dex it is"""
    for d in sorted(os.listdir(src_dir)):
        m = re.match(r"smali(?:_(classes\d+))?$", d)
        p = os.path.join(src_dir, d, *name.split("/"))
        if m and os.path.isfile(p):
            return p, (m.group(1) or "classes") + ".dex"
    return None, None


def _first(text, method, code):
    """text with code at the very beginning of a method (a regex of its name and parameters); None if it is not there once,
    or has no register of its own"""
    text, n = re.subn(r"(\.method [^\n]*\b%s[^\n]*\n)(\s*\.locals [1-9]\d*\n)" % method, lambda m: m[1] + m[2] + "\n" + code + "\n", text)
    return text if n == 1 else None


GAP = r"(?:\s*(?:\.line \d+)?\n)*"


def _closed(text):
    return _first(text, r"switchToFragment\(Ljava/lang/String;", """    invoke-static {p0, p1}, Lorg/f25/heb/X;->closed(Landroid/app/Activity;Ljava/lang/String;)Z

    move-result v0

    if-eqz v0, :f25_open

    return-void

    :f25_open""")


def _pages(text):
    text, n = re.subn(r"(->getProviderValues\(\)Ljava/util/Collection;\n" + GAP + r"\s*move-result-object ([vp]\d+)\n)",
                      r"\1\n    invoke-static {\2}, Lorg/f25/heb/X;->pages(Ljava/util/Collection;)Ljava/util/Collection;\n\n    move-result-object \2\n", text)
    return text if n >= 3 else None                  # the pages, their loose rows, and the rows that change


def _live(text):
    """the rows that are no page's own: Google's rows on our pages, and those of the new kind of page"""
    n = 0

    def one(m):
        nonlocal n
        body, k = re.subn(r"( *)return-object ([vp]\d+)\n", r"\1invoke-static {\2}, Lorg/f25/heb/X;->rest(Landroid/database/Cursor;)Landroid/database/Cursor;\n\n"
                          r"\1move-result-object \2\n\n\1return-object \2\n", m[0])
        n += k > 0
        return body
    text = re.sub(r"\.method [^\n]*query(?:Dynamic)?RawData\(\[Ljava/lang/String;\)Landroid/database/Cursor;\n(?:(?!\.end method)[^\n]*\n)*", one, text)
    return text if n == 2 else None


def _found(text):
    text, n = re.subn(r"(->getSearchResult\(I\)(L[\w/$]+;)\n" + GAP + r"\s*move-result-object ([vp]\d+)\n)",
                      r"\1\n    invoke-static {\3}, Lorg/f25/heb/X;->found(\2)\2\n\n    move-result-object \3\n", text)
    return text if n else None


def _line(text):
    text, n = re.subn(r"(\.method public getSummary\(\)[^\n]*\n(?:(?!\.end method)[^\n]*\n)*?[^\n]*->getString\(I\)Ljava/lang/String;\n" + GAP
                      + r"\s*move-result-object ([vp]\d+)\n)",
                      r"\1\n    invoke-static {\2}, Lorg/f25/heb/X;->line(Ljava/lang/String;)Ljava/lang/String;\n\n    move-result-object \2\n", text)
    return text if n == 1 else None


def _lost(text):
    call = "Landroid/app/Activity;->startActivityForResult(Landroid/content/Intent;ILandroid/os/Bundle;)V"
    text, n = re.subn(r"(\.method [^\n]*\bstartActivityForResult\(Landroid/content/Intent;ILandroid/os/Bundle;\)V\n)\s*\.locals (\d+)\n"
                      r"((?:(?!\.end method)[^\n]*\n)*?)(\s*invoke-super \{p0, p1, p2, p3\}, " + re.escape(call) + r"\n)" + GAP + r"\s*return-void\n",
                      lambda m: m[1] + "    .locals %d\n" % max(1, int(m[2])) + m[3] + "    :f25_ask\n" + m[4] + """    :f25_asked
    .catch Landroid/content/ActivityNotFoundException; {:f25_ask .. :f25_asked} :f25_lost

    return-void

    :f25_lost
    move-exception v0

    invoke-static {v0}, Lorg/f25/heb/X;->lost(Landroid/content/ActivityNotFoundException;)V

    return-void
""", text)
    return text if n == 1 else None


NODATA = """    invoke-static {}, Lorg/f25/heb/X;->nodata()Z

    move-result v0

    if-eqz v0, :f25_data

%s
    :f25_data"""


def _sims(text):
    text = _first(text, r"MobileDataSectionImpl\(", NODATA % "    return-void\n")
    if not text:
        return None
    at = text.find("->getDataList()")               # the third choice of a SIM on this page: the one for the data
    call = "Lcom/android/settings/spa/network/SimOnboardingPrimarySimKt;->CreatePrimarySimListPreference("
    at = text.find(call, at) if at > 0 else -1
    if at < 0 or text.count("->getDataList()") != 1:
        return None
    return text[:at] + "Lorg/f25/heb/X;->dataSim(" + text[at + len(call):]


def _sims_found(text):
    about = re.findall(r"\.method [^\n]*?(\w*Search\w*\([^\n]*)\n\s*(\.locals \d+)", text)
    if not [m for m, _ in about if m.startswith("getSearchItems(")]:       # an older Settings: the search hears nothing of its rows
        print("patch_strip: the list of SIMs has no rows for the search:", about)
        return text
    return _first(text, r"getSearchItems\(", NODATA % """    invoke-static {}, Lkotlin/collections/CollectionsKt;->emptyList()Ljava/util/List;

    move-result-object v0

    return-object v0
""")


def hide(src_dir, dexes_out):
    """Every page asks Preference.isVisible for each of its rows, whatever built the page: there X.hidden is asked first."""
    path, dex = _find(src_dir, "androidx/preference/Preference.smali")
    if not path:
        print("patch_strip: no Preference class")
        return 3
    with open(path, encoding="utf-8") as f:
        text = f.read()
    text, n = re.subn(
        r"(\.method public (?:final )?isVisible\(\)Z\n)\s*\.locals \d+\n(?:\s*(?:\.line \d+)?\n)*"
        r"(\s*iget-boolean (p0|v0), p0, Landroidx/preference/Preference;->mVisible:Z\n(?:\s*(?:\.line \d+)?\n)*\s*return \3\n\s*\.end method)",
        r"\1    .locals 1\n\n    invoke-static {p0}, Lorg/f25/heb/X;->hidden(Landroidx/preference/Preference;)Z\n\n    move-result v0\n\n"
        r"    if-eqz v0, :own\n\n    const/4 v0, 0x0\n\n    return v0\n\n    :own\n\2", text)
    if n != 1:
        print("patch_strip: isVisible is not as expected (%d matches)" % n)
        return 3
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    # the helper goes where there is most room: the first dex is a few methods away from the limit of 65536
    room = min((d for d in os.listdir(src_dir) if re.match(r"smali(_classes\d+)?$", d)),
               key=lambda d: (sum(len(f) for _, _, f in os.walk(os.path.join(src_dir, d))), d))
    _drop_helper(src_dir, room, "X.smali")
    dexes = [dex]
    if (room[6:] or "classes") + ".dex" not in dexes:
        dexes.append((room[6:] or "classes") + ".dex")

    path, dex = _find(src_dir, "com/android/settings/search/SettingsSearchIndexablesProvider.smali")
    n = 0
    if path:
        with open(path, encoding="utf-8") as f:
            text = f.read()
        text, n = re.subn(
            r"(invoke-(?:direct|virtual) \{[vp]\d+, ([vp]\d+)\}, [^\n]*->getNonIndexableKeysFromProvider\(Landroid/content/Context;\)Ljava/util/List;\n"
            r"(?:\s*(?:\.line \d+)?\n)*\s*move-result-object ([vp]\d+)\n)",
            r"\1\n    invoke-static {\2, \3}, Lorg/f25/heb/X;->rows(Landroid/content/Context;Ljava/util/List;)Ljava/util/List;\n\n"
            r"    move-result-object \3\n", text)
        if n == 1:
            with open(path, "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
            if dex not in dexes:
                dexes.append(dex)
    if n != 1:
        print("patch_strip: the search of the settings is not as expected (%d matches): blocked rows could be found by searching" % n)
        return 3
    # wherever Settings switches a page of its own on or off, X.turn is asked (it leaves alone what is blocked), and every list
    # of apps goes through X.apps (without the hidden ones)
    n, lists = 0, set()
    for d in sorted(os.listdir(src_dir)):
        if not re.match(r"smali(_classes\d+)?$", d):
            continue
        for at, _, files in os.walk(os.path.join(src_dir, d, "com")):
            for f in files:
                path = os.path.join(at, f)
                with open(path, encoding="utf-8") as x:
                    text = x.read()
                if "->setComponentEnabledSetting(" not in text and "->getInstalled" not in text and "ParceledListSlice;->getList(" not in text:
                    continue
                text, k = re.subn(r"invoke-virtual(/range)? (\{[^}]*\}), Landroid/content/pm/PackageManager;->setComponentEnabledSetting\(Landroid/content/ComponentName;II\)V",
                                  r"invoke-static\1 \2, Lorg/f25/heb/X;->turn(Landroid/content/pm/PackageManager;Landroid/content/ComponentName;II)V", text)
                n += k if f.startswith("Settings") else 0
                text, m = re.subn(r"(invoke-(?:virtual|interface)(?:/range)? \{[^}]*\}, Landroid/content/pm/(?:PackageManager;->getInstalled(?:Applications|Packages)\w*"
                                  r"|ParceledListSlice;->getList)\([^)\n]*\)Ljava/util/List;\n(?:\s*(?:\.line \d+)?\n)*\s*move-result-object ([vp]\d+)\n)",
                                  r"\1\n    invoke-static/range {\2 .. \2}, Lorg/f25/heb/X;->apps(Ljava/util/List;)Ljava/util/List;\n\n    move-result-object \2\n", text)
                if m:
                    lists.add(f.split("$")[0].split(".")[0])
                if not k + m:
                    continue
                with open(path, "w", encoding="utf-8", newline="\n") as x:
                    x.write(text)
                if (d[6:] or "classes") + ".dex" not in dexes:
                    dexes.append((d[6:] or "classes") + ".dex")
    if not n:
        print("patch_strip: the code that switches the pages of the settings was not found: blocked pages would come back")
        return 3
    print("patch_strip: lists of apps in " + ", ".join(sorted(lists)))
    if "ApplicationsState" not in lists or not any(x.startswith("AppListRepositoryImpl") for x in lists):
        print("patch_strip: the lists of all apps were not found: hidden apps would be in them")
        return 3
    # a page asked for by its class, the pages the search is told about, and the page with the SIMs, whose rows have no keys
    for name, what, change in (
            ("com/android/settings/SettingsActivity.smali", "the place where every page is opened", _closed),
            ("com/android/settings/search/SettingsSearchIndexablesProvider.smali", "the list of pages for the search", _pages),
            ("com/android/settings/search/SettingsSearchIndexablesProvider.smali", "the rows the search asks for each time", _live),
            ("com/android/settings/network/telephony/MobileNetworkSettingsSearchIndex.smali", "what the search knows of a SIM", _found),
            ("com/android/settings/spa/network/NetworkCellularGroupProviderKt.smali", "the switch of the mobile data in the list of SIMs", _sims),
            ("com/android/settings/spa/network/NetworkCellularGroupProvider.smali", "what the search knows of the list of SIMs", _sims_found),
            ("com/android/settings/network/TopLevelNetworkEntryPreferenceController.smali", "the line under the row of the networks", _line),
            ("androidx/activity/ComponentActivity.smali", "the place where a button asks for a page", _lost)):
        path, dex = _find(src_dir, name)
        text = open(path, encoding="utf-8").read() if path else ""
        text = change(text)
        if not text:
            print("patch_strip: %s was not found: what is blocked could be reached there" % what)
            return 3
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
        if dex not in dexes:
            dexes.append(dex)
    with open(dexes_out, "w", encoding="utf-8") as f:
        f.write(",".join(dexes))
    print("patch_strip: blocked rows are left out of Settings (%s)" % ", ".join(dexes))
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
    new_dex = {n: zbuilt.read(n) for n in dexname.split(",")}

    out = bytearray()
    central = []
    count = 0
    for info in zorig.infolist():
        name = info.filename
        if name.endswith("/"):
            continue
        # everything else keeps the bytes it has, so the file does not grow
        o = info.header_offset
        at = o + 30 + sum(struct.unpack_from("<HH", orig, o + 26))
        if name in new_dex:
            raw = new_dex[name]
            method, crc, size = 0, zlib.crc32(raw) & 0xffffffff, len(raw)
        else:
            raw = orig[at:at + info.compress_size]
            method, crc, size = info.compress_type, info.CRC, info.file_size
        stored = method == 0
        # local header
        lho = len(out)
        extra = b""
        if stored:
            # zipalign: pad extra so the data starts 4-byte aligned (4096 for .so)
            align = 4 if not name.endswith(".so") else 16384 if at % 16384 == 0 else 4096
            header_end = lho + 30 + len(name)
            pad = (-header_end) % align
            extra = b"\x00" * pad
        out += struct.pack("<IHHHHHIIIHH", 0x04034b50, 20, 0, method, 0, 0,
                           crc, len(raw), size, len(name), len(extra))
        out += name.encode("utf-8") + extra + raw
        central.append((name, method, crc, len(raw), size, lho))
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
    for n, data in new_dex.items():
        assert z.read(n) == data, "dex mismatch in output"
    assert z.testzip() is None, "a damaged entry in the output"
    print("patch_strip: spliced %s into %s; signing certificate preserved (%s)" % (dexname, os.path.basename(out_path), b[:16]))
    return 0


# ---------------------------------------------------------------- cli

def main(argv):
    if len(argv) >= 4 and argv[1] == "inject":
        return inject(argv[2], argv[3].replace("\\", "/"), int(argv[4]) if len(argv) > 4 else 0)
    if len(argv) == 3 and argv[1] == "settings":
        return settings(argv[2])
    if len(argv) == 3 and argv[1] == "hold":
        return hold(argv[2])
    if len(argv) == 4 and argv[1] == "dial":
        return dial(argv[2], argv[3])
    if len(argv) == 4 and argv[1] == "hide":
        return hide(argv[2], argv[3])
    if len(argv) == 6 and argv[1] == "splice":
        return splice(argv[2], argv[3], argv[4], argv[5])
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
