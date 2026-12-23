#!/system/bin/sh
# opens everything in the list FILE (arguments of "am start", one in a line) and tells what is on the screen then
F=/data/local/tmp/ui.xml
while IFS= read -r x; do
    input keyevent HOME < /dev/null
    echo "@@@ $x"
    eval "am start --user 0 $x" < /dev/null 2>&1 | grep -iE 'error|exception' | head -1
    sleep 1.6
    dumpsys activity activities < /dev/null | grep -m1 topResumedActivity
    echo '<none/>' > $F; uiautomator dump $F < /dev/null > /dev/null 2>&1
    grep -o ' text="[^"]*"' $F | sort -u | head -70
done < "$1"
