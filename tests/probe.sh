#!/bin/bash
# the messages app in a phone whose Google services are hidden
export PATH=$ANDROID_HOME/platform-tools:$PATH
G="com.google.android.gms com.android.vending com.google.android.googlequicksearchbox com.google.android.gms.location.history com.google.android.partnersetup com.google.android.setupwizard com.google.android.pixel.setupwizard com.google.android.apps.setupwizard.searchselector com.google.android.apps.restore com.google.android.configupdater com.google.android.apps.turbo com.google.android.apps.wellbeing com.google.android.apps.work.clouddpc com.google.android.projection.gearhead com.google.android.as com.google.android.as.oss com.google.android.settings.intelligence"
a() { echo "--- $*"; timeout 60 adb shell "$@" 2>&1 | head -${N:-20} | cut -c1-${W:-400}; }
pic() { adb exec-out screencap -p > out/$1.png; }
crash() { echo "--- crashes $1"; adb shell 'logcat -d -b crash -v brief' | head -45 | cut -c1-260; adb shell 'logcat -b crash -c'; }
a "settings put global device_provisioned 1; settings put secure user_setup_complete 1"
M=com.google.android.apps.messaging
short() { adb shell 'logcat -d -b crash -v brief' | grep -A1 'Process: ' | grep -v '^--' | cut -c1-260 | sort | uniq -c; adb shell 'logcat -b crash -c'; }
who() { a "dumpsys package providers | sed -n '/^ContentProvider Authorities/,\$p' | grep -A3 -E 'com.google.android.gsf.gservices|com.google.settings\]'"; a "content query --uri content://com.google.android.gsf.gservices/prefix | head -3; content query --uri content://com.google.settings/partner | head -3"; }
fresh() {  # every app that a kosher phone keeps, as on its first day
    echo "=== $1"; adb shell 'logcat -b crash -c'
    for p in $M com.google.android.dialer com.google.android.contacts com.google.android.deskclock com.google.android.calculator com.google.android.apps.photos com.google.android.documentsui com.android.camera2; do
        adb shell "pm clear --user 0 $p > /dev/null; monkey -p $p -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 7; dumpsys activity activities | grep -m1 topResumed" | sed 's/.*u0 //'
        [ "$p" = $M ] && pic "$1"
    done
    short
}
who
a "dumpsys package com.google.android.gsf | grep -iE 'enabled=|hidden=|disabledComp|versionName|sharedUser' ; dumpsys package com.google.android.gsf | grep -A8 -i 'disabledComponents'"
fresh 1-open
a "pm hide --user 0 com.google.android.gms; pm hide --user 0 com.android.vending; pm hide --user 0 com.google.android.settings.intelligence"
who
fresh 2-hidden
a "pm enable --user 0 com.google.android.gsf/.gservices.GservicesProvider; pm enable --user 0 com.google.android.gsf/.settings.GoogleSettingsProvider"
who
fresh 3-gsf-on
a "pm unhide --user 0 com.google.android.gms; pm suspend --user 0 com.google.android.gms"
who
fresh 4-suspended
adb emu sms send 5559876 fourth; sleep 5; a "content query --uri content://sms --projection address:body"
