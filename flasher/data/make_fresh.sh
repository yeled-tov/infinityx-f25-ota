#!/bin/bash
# The small partition of the phone's keys (md_udc, /metadata in Android), empty but for one word: /f25/new. f25ed.sh finds it at
# the first start, forgets the edition that was chosen before, and asks which phone this will be.
# /f25/key is a block of dashes. When the program kept what was on the phone, it writes the key of its computer over them, and the
# phone lets that computer in to put it back (f25ed.sh, back_key; src/Back.cs, Word). No sums cover the inside of a file here.
# usage: make_fresh.sh OUT.img [OUT.gz]
set -euo pipefail
OUT=$1; rm -f "$OUT"
BLOCKS=5786                                                   # the size of the partition, 23699456 bytes
# nothing that an old kernel does not know
mke2fs -q -t ext4 -b 4096 -I 256 -m 0 -L metadata -O '^metadata_csum,^metadata_csum_seed,^64bit,^orphan_file,^huge_file,^flex_bg,^resize_inode' -E lazy_itable_init=0,lazy_journal_init=0,nodiscard "$OUT" $BLOCKS
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
: > "$T/empty"; { printf 'F25-KEY:'; head -c 4087 /dev/zero | tr '\0' '-'; echo; } > "$T/key"; printf 'u:object_r:metadata_file:s0\0' > "$T/label"
{
    echo "mkdir /f25"
    echo "write $T/empty /f25/new"; echo "write $T/key /f25/key"
    for p in / /lost+found /f25 /f25/new /f25/key; do echo "ea_set -f $T/label $p security.selinux"; echo "set_inode_field $p uid 0"; echo "set_inode_field $p gid 0"; done
    echo "set_inode_field / gid 1000"; echo "set_inode_field / mode 040771"
    echo "set_inode_field /f25 mode 040700"; echo "set_inode_field /f25/new mode 0100600"; echo "set_inode_field /f25/key mode 0100600"
} > "$T/do"
debugfs -w -f "$T/do" "$OUT" > "$T/log" 2>&1
! grep -iE 'error|not found|invalid|unknown|usage' "$T/log" || { cat "$T/log"; exit 1; }
e2fsck -fn "$OUT"
[ "$(stat -c %s "$OUT")" = $((BLOCKS * 4096)) ]
debugfs -R 'ls -l /f25' "$OUT" 2> /dev/null | grep -q ' new'
[ "$(debugfs -R 'cat /f25/key' "$OUT" 2> /dev/null | cmp - "$T/key" && grep -c 'F25-KEY:-----' "$OUT")" = 1 ]
for p in / /f25 /f25/new /f25/key; do debugfs -R "ea_get $p security.selinux" "$OUT" 2> /dev/null | grep -q metadata_file || { echo "no label on $p"; exit 1; }; done
[ -z "${2:-}" ] || gzip -9nc "$OUT" > "$2"
ls -l "$@"
