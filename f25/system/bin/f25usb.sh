#!/system/bin/sh
# The phone's name and number on the cable. Windows asks a phone for its name only the first time it sees it, and remembers it by
# this number, so a phone that had another version on it keeps the name of that one for ever ("F22Pro", "M402 Pro"). And many F21
# left the factory without a number: all of them say 0123456789ABCDEF, so Windows takes them for one phone. Here the phone gets a
# number of its own, made from the number of its memory chip: always the same, at every start and after a reset, and new to the
# computer, which asks for the name again (scripts/mtp_name.py). Only the cable: ro.serialno and every other number of the phone
# stay as they are.
CID=/sys/block/mmcblk0/device/cid
TO=/config/usb_gadget/g1/strings/0x409
[ -w "$TO/serialnumber" ] && c=$(cat "$CID" 2> /dev/null) && [ ${#c} = 32 ] || exit 0
is="Qin F25"; [ "$(getprop ro.board.platform)" = mt6761 ] && is="Qin F21 Pro"
set -- $(echo -n "$c" | sha256sum) $is
n=$(echo "$1" | cut -c1-8 | tr a-f A-F)
[ ${#n} = 8 ] && echo "$4-$n" > "$TO/serialnumber" && echo "$is" > "$TO/product"
exit 0
