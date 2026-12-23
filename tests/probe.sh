#!/bin/bash
# what the emulator says to the commands the editions use
export PATH=$ANDROID_HOME/platform-tools:$PATH
a() { echo "--- $*"; timeout 40 adb shell "$@" 2>&1 | head -${N:-12} | cut -c1-600; }
T=com.android.systemui:string/quick_settings_tiles_stock
a "id; cmd overlay fabricate --target com.android.systemui --name f25_tiles $T 0x03 'bt,flashlight'; echo rc \$?"
a "cmd overlay enable --user 0 com.android.shell:f25_tiles; echo rc \$?"
a "cmd overlay list --user 0 com.android.systemui; cmd overlay lookup --user 0 com.android.systemui $T"
a "cmd overlay dump com.android.shell:f25_tiles; logcat -d | grep -iE 'overlay|idmap' | tail -15"
a "cmd overlay help | grep -A25 fabricate"
a "cmd statusbar help | grep -iE 'tile'"
a "settings put global f25_hide ,internet_settings,top_level_network,"
a "content query --uri content://com.android.settings/settings/non_indexables_key | head -5"
a "content query --uri content://com.android.settings/settings/non_indexables_key | grep -cE 'internet_settings|top_level_network'"
a "logcat -c; am force-stop com.android.settings; am start -W -a android.settings.SETTINGS; sleep 4; dumpsys activity activities | grep -m3 -iE 'topResumed|Hist '"
N=40 a "logcat -d | grep -iE 'com.android.settings|AndroidRuntime|heb/X' | grep -viE 'chatty|PackageManager' | tail -40"
adb exec-out screencap -p > out/1.png
a "am start -W -n com.android.settings/.Settings; sleep 3; dumpsys activity activities | grep -m1 topResumed"
adb exec-out screencap -p > out/2.png
a "am start -W -n com.android.settings/.homepage.SettingsHomepageActivity; sleep 3; dumpsys activity activities | grep -m1 topResumed"
adb exec-out screencap -p > out/3.png
a "settings put global device_provisioned 1; settings put secure user_setup_complete 1; sleep 1; am force-stop com.android.settings; am start -W -a android.settings.SETTINGS; sleep 3; dumpsys activity activities | grep -m1 topResumed"
adb exec-out screencap -p > out/4.png
a "cmd statusbar expand-settings; sleep 2; uiautomator dump /data/local/tmp/u.xml; grep -oE 'text=\"[^\"]+\"' /data/local/tmp/u.xml | head -30"
adb exec-out screencap -p > out/5.png
