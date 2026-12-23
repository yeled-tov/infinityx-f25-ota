#!/bin/bash
# what the emulator says to the commands the editions use
export PATH=$ANDROID_HOME/platform-tools:$PATH
a() { echo "--- $*"; timeout 40 adb shell "$@" 2>&1 | head -${N:-12} | cut -c1-${W:-600}; }
T=com.android.systemui:string/quick_settings_tiles_stock
L="cmd overlay lookup --user 0 com.android.systemui $T"
a "$L; cmd overlay lookup --user 0 --verbose com.android.systemui $T | tail -5"
a "cmd overlay fabricate --target com.android.systemui --name f25_tiles $T 0x03 'bt,flashlight'; cmd overlay enable --user 0 com.android.shell:f25_tiles; $L; sleep 5; $L"
N=60 a "cmd overlay dump com.android.shell:f25_tiles; ls -lZ /data/resource-cache | grep -i f25; idmap2 dump --idmap-path /data/resource-cache/*f25_tiles*@idmap"
N=30 a "cmd overlay list --user 0 | grep -iE 'f25|shell'; pm list users; cmd overlay lookup --user 0 --verbose com.android.systemui $T"
N=30 W=300 a "logcat -d | grep -iE 'idmap|frro|f25_tiles|OverlayManager' | tail -28"
a "cmd overlay fabricate --target com.android.systemui --name f25_word $T string 'bt,dnd'; echo rc \$?; cmd overlay enable --user 0 com.android.shell:f25_word; sleep 2; $L"
a "am crash com.android.systemui; killall com.android.systemui; sleep 12; $L"
adb shell 'cmd statusbar expand-settings'; sleep 3; adb exec-out screencap -p > out/1.png
adb shell 'uiautomator dump /data/local/tmp/u.xml > /dev/null; cat /data/local/tmp/u.xml' > out/panel.xml
grep -oE 'content-desc="[^"]+"' out/panel.xml | head -20
adb shell 'cmd statusbar collapse; am start -W -a android.settings.DEVICE_INFO_SETTINGS'; sleep 3
a "uiautomator dump /data/local/tmp/u.xml; uiautomator dump --compressed /data/local/tmp/u.xml"
