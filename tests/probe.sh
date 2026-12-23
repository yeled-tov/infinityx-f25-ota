#!/bin/bash
# the messages app in a phone whose Google services are hidden
export PATH=$ANDROID_HOME/platform-tools:$PATH
G="com.google.android.gms com.android.vending com.google.android.googlequicksearchbox com.google.android.gms.location.history com.google.android.partnersetup com.google.android.setupwizard com.google.android.pixel.setupwizard com.google.android.apps.setupwizard.searchselector com.google.android.apps.restore com.google.android.configupdater com.google.android.apps.turbo com.google.android.apps.wellbeing com.google.android.apps.work.clouddpc com.google.android.projection.gearhead com.google.android.as com.google.android.as.oss com.google.android.settings.intelligence"
a() { echo "--- $*"; timeout 60 adb shell "$@" 2>&1 | head -${N:-20} | cut -c1-${W:-400}; }
pic() { adb exec-out screencap -p > out/$1.png; }
crash() { echo "--- crashes $1"; adb shell 'logcat -d -b crash -v brief' | head -45 | cut -c1-260; adb shell 'logcat -b crash -c'; }
a "settings put global device_provisioned 1; settings put secure user_setup_complete 1"
M=com.google.android.apps.messaging
top() { a "dumpsys activity activities | grep -m1 topResumed"; pic "$1"; }
a "pm hide --user 0 com.google.android.gms; pm hide --user 0 com.android.vending; dumpsys package $M | grep -m1 versionName"
adb emu sms send 5551234 before; sleep 4
a "am start -W -a android.intent.action.MAIN -c android.intent.category.APP_MESSAGING"; sleep 12; top 1
a "input keyevent BACK"; sleep 3; top 2
a "am start -W -a android.intent.action.MAIN -c android.intent.category.APP_MESSAGING"; sleep 8; top 3
crash "as it is"
a "pm clear --user 0 $M; pm disable --user 0 $M/.gaia.expresssignin.BugleExpressSignInActivity"; sleep 3
adb emu sms send 5559876 second; sleep 4
a "am start -W -a android.intent.action.MAIN -c android.intent.category.APP_MESSAGING"; sleep 12; top 4
crash "without the page of the account"
a "am start -W -a android.intent.action.SENDTO -d sms:5557777 --es sms_body written"; sleep 5; top 5
a "input keyevent HOME"; adb emu sms send 5559876 third; sleep 4; a "content query --uri content://sms --projection address:body"
a "dumpsys role | grep -A3 role.SMS"
crash "end"
