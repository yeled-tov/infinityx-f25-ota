#!/system/bin/sh
# Qin F21 Pro: whoever set a PIN, a pattern or a password could not open the phone again. The maker's part that holds the keys
# (keymaster) is handed a note that the right PIN was typed. The note is 69 bytes long, but the part compares its length with
# the size of a pointer, 8, by mistake, and so refuses every note.
# The library is not ours and stays on its partition as it is. At every start, before it is used, a copy of it in the memory
# gets the right number in this one instruction, and lies over the original. Where the instruction is not found (in another
# version by the maker, which may have it right) nothing is done.
LIB=/vendor/lib64/libkeymaster_portable.so
OWN=/mnt/f21key
LOG=/dev/kmsg
say() { log -t f21key "$1"; echo "f21key: $1" > $LOG; }
# cmp x2,#8; b.ne; ldr x1,[sp,#0x18]; str x1,[x20]; ldrb w8,[x1]
found=$(xxd -p "$LIB" | tr -d '\n' | grep -obE '5f2000f1[0-9a-f]{6}54e10f40f9810200f928004039')
case "$found" in
"") say "nothing to correct"; exit 0;;
*:*:*) say "in several places, left as it is"; exit 0;;
esac
at=${found%%:*}
[ $((at % 8)) = 0 ] || { say "not at an instruction, left as it is"; exit 0; }
at=$((at / 2)); new=$OWN/${LIB##*/}
back() { umount "$OWN"; rmdir "$OWN"; } 2> /dev/null
mkdir -p "$OWN" && mount -t tmpfs -o mode=755 f21key "$OWN" || { say "no memory for it"; exit 0; }
if cp --preserve=all "$LIB" "$new" && printf '\137\024\001\361' | dd of="$new" bs=1 seek=$at conv=notrunc 2> /dev/null &&
        [ "$(xxd -p "$new" | tr -d '\n' | cut -c$((at * 2 + 1))-$((at * 2 + 8)))" = 5f1401f1 ] &&
        [ "$(cmp -l "$LIB" "$new" | wc -l)" = 2 ] && [ "$(ls -Z "$new" | cut -d' ' -f1)" = "$(ls -Z "$LIB" | cut -d' ' -f1)" ] &&
        mount -o bind "$new" "$LIB"; then
    say "in place"
else
    back; say "cannot be put in place"
fi
exit 0
