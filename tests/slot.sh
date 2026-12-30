#!/bin/bash
# A new system is started once: what f25d.sh does when it came up, and when it did not (patch/patch_init.py does the renaming).
# usage: tests/slot.sh
cd "$(dirname "$0")/.." || exit 1
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
F25_SLOT_IS=$D/img F25_SLOT_TRIED=$D/tried F25_MOUNTS=$D/mounts LOCK=$D/lock bad=0
S=f25/system/bin/f25d.sh
eval "$(sed -n '/^SLOT_IS=/,/^}/p' $S; sed -n '/^ota_cleanup() {/,/^}/p' $S; sed -n '/^ota_boot() {/,/^}/p' $S)"
say() { :; }; getprop() { :; }; sync() { :; }; ls() { return 1; }
ota_phase() { cat "$D/phase"; }; ota_set() { echo "$1" > "$D/phase"; echo "$1: $3" >> "$D/log"; }
ota_fail() { ota_set error 0 "$2"; echo "notice: $3" >> "$D/log"; }
start_bg() { echo "job $1" >> "$D/log"; }
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: [$2], not [$3]"; bad=1; fi; }
files() { for f in img tried; do [ -e "$D/$f" ] && printf '%s ' $f; done; }
new() { rm -rf "$D"/*; echo "$1" > "$D/phase"; : > "$D/log"; echo '/dev/block/dm-5 / ext4 ro 0 0' > "$D/mounts"; }
slot() { echo '/dev/root-otaphh / ext4 ro 0 0' > "$D/mounts"; }

new ready_reboot; slot; echo a > "$D/tried"
if on_slot; then r=yes; else r=no; fi;   check "the new system knows that it runs from the slot" $r yes
ota_boot;                                check "it came up: it stays the one to start, and is copied" "$(files)$(cat "$D/log")" "img job ota_commit"
new ready_reboot; slot; echo a > "$D/tried"; mkdir "$LOCK"
ota_boot;                                check "it came up while the copying already runs" "$(files)$(cat "$D/log")" "img "
new ready_reboot; slot; echo a > "$D/img"
ota_boot;                                check "started by an older version, which does not rename" "$(files)$(cat "$D/log")" "img job ota_commit"
new commit_done; slot
if on_slot; then r=yes; else r=no; fi;   check "copied: nothing more to do" $r no
new ready_reboot; echo a > "$D/tried"
ota_boot;                                check "it did not come up: said, and the old one goes on" "$(files)$(ota_phase) $(grep -c 'חזר לבד' "$D/log") $(grep -c notice "$D/log")" "error 1 1"
new ready_reboot
ota_boot;                                check "it was not even started" "$(files)$(ota_phase) $(grep -c 'חזר לבד' "$D/log")" "error 0"
new commit_done
ota_boot;                                check "after an update that worked" "$(files)$(ota_phase)" "idle"
# nothing may be written into the partition of the installed system before the new one is the one to start
check "first the name, then the copy" "$(sed -n '/^ota_commit() {/,/^}/p' $S | grep -n -E '^ *(keep_slot|if ! dd if="\$src" of="\$dst")' | cut -d: -f2 | awk '{ print $1 }' | tr '\n' ' ')" "keep_slot if "
exit $bad
