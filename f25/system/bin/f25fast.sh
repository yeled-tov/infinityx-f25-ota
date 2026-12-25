#!/system/bin/sh
# Read ahead: how much of a file is fetched when a piece of it is asked for. Android leaves 128 KiB, and while a phone starts it
# reads almost everything it has. With 1 MiB the F21 is up 2 seconds sooner. Afterwards it is as it was: then it would only fill
# the memory.  usage: f25fast.sh KIB
for f in /sys/block/dm-*/queue/read_ahead_kb /sys/block/loop*/queue/read_ahead_kb; do echo "$1" > "$f"; done 2> /dev/null
exit 0
