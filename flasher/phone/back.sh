# What the flashing program asks of a phone (src/Back.cs), as adb's shell, in the maker's system and in ours. It lies beside back.apk and
# the lists of the folders (KIND.list) in a folder that is removed again. No name of a file and nothing of a person is on a command line.
#   look                    how many people, messages and calls there are ("contacts=12")
#   dirs                    the folders of the storage
#   size KIND               the size of every file of a kind, and "end"
#   save-rows|put-rows KIND people, messages and calls: to and from the file KIND
#   save|put KIND           files, as a tar on the standard output or input; how it ended is in the file rc
T=/data/local/tmp/f25back
L=$T/$2.list

rows() { CLASSPATH=$T/back.apk app_process / org.f25.back.Back "$@" 2> /dev/null; }

# Android 11 does not show the calls to the shell. An app may ask for them, so the same file is an app there, for a moment
inside() {
    said=$(pm install -r -g $T/back.apk 2>&1) || { echo "wrong calls: the app was not taken: $said" | head -c 300; echo; return 1; }
    am instrument -w -r -e what $1 org.f25.back/.Inside > $T/inside 2>&1
    grep -E '^[a-z]+=[0-9]+$|^ok |^wrong ' $T/inside || { echo "wrong calls: $(grep -v said= $T/inside | tr '\n' ' ')" | head -c 300; echo; }
    if [ $1 = save ]; then cp /sdcard/Android/media/org.f25.back/calls $T/calls; fi
    pm uninstall org.f25.back > /dev/null 2>&1
}

cd /sdcard || exit 1
case $1 in
    look)
        rows look > $T/said
        if grep -q '^calls=-1' $T/said; then
            inside count > $T/more; cat $T/more; grep -q '^calls=' $T/more && sed -i '/^calls=/d;/^wrong calls/d' $T/said
        fi
        cat $T/said ;;
    dirs)
        for d in *; do [ -d "$d" ] && [ "$d" != Android ] && echo "$d"; done
        for d in Android/media/com.whatsapp Android/media/com.whatsapp.w4b; do [ -d $d ] && echo $d; done
        true ;;
    size)
        while IFS= read -r d; do
            [ -d "$d" ] && find "$d" -type f ! -path '*/.thumbnails/*' -exec stat -c %s {} + 2> /dev/null
        done < $L
        echo end ;;
    save-rows)
        rows save $2 $T/$2 > $T/said
        if [ $2 = calls ] && ! grep -q '^ok ' $T/said; then inside save; else cat $T/said; fi ;;
    put-rows)
        [ $2 = sms ] && appops set com.android.shell WRITE_SMS allow
        rows put $2 $T/$2
        [ $2 = sms ] && appops set com.android.shell WRITE_SMS default
        true ;;
    save) rm -f $T/rc; tar -c -f - --exclude .thumbnails -T $L 2> /dev/null; echo $? > $T/rc ;;
    # adb closes the way as soon as it has sent the last piece, and a newer Android then stops what was reading it
    # The first line is no part of it: on some computers Windows puts its own mark in front of all that is sent
    put) rm -f $T/rc; trap '' HUP TERM PIPE; read -r hello; tar -x -f - 2> /dev/null; echo $? > $T/rc ;;
esac
