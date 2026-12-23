#!/bin/bash
# the messages app in a phone whose Google services are hidden
export PATH=$ANDROID_HOME/platform-tools:$PATH
G="com.google.android.gms com.android.vending com.google.android.googlequicksearchbox com.google.android.gms.location.history com.google.android.partnersetup com.google.android.setupwizard com.google.android.pixel.setupwizard com.google.android.apps.setupwizard.searchselector com.google.android.apps.restore com.google.android.configupdater com.google.android.apps.turbo com.google.android.apps.wellbeing com.google.android.apps.work.clouddpc com.google.android.projection.gearhead com.google.android.as com.google.android.as.oss com.google.android.settings.intelligence"
a() { echo "--- $*"; timeout 60 adb shell "$@" 2>&1 | head -${N:-20} | cut -c1-${W:-400}; }
pic() { adb exec-out screencap -p > out/$1.png; }
crash() { echo "--- crashes $1"; adb shell 'logcat -d -b crash -v brief' | head -45 | cut -c1-260; adb shell 'logcat -b crash -c'; }
a "settings put global device_provisioned 1; settings put secure user_setup_complete 1"
a "dumpsys package providers | grep -B1 -A3 -E '^ *\[?com.google.android.gsf'"
a "pm list packages -f | grep -E 'gsf|messaging|android.gms'"
a "cmd role get-role-holders android.app.role.SMS"
adb emu sms send 5551234 before; sleep 4
a "content query --uri content://sms --projection address:body"
crash "with Google"
a "for p in $G; do pm hide --user 0 \$p; done; sleep 5; dumpsys package providers | grep -A2 -E '^ *\[?com.google.android.gsf'"
crash "after hiding"
a "am force-stop com.google.android.apps.messaging; am start -W -n com.google.android.apps.messaging/.ui.ConversationListActivity; sleep 8; dumpsys activity activities | grep -m1 topResumed"
pic 1
crash "after opening"
adb emu sms send 5559876 "hello from the test"; sleep 6
a "content query --uri content://sms --projection address:body"
a "cmd statusbar expand-notifications"; sleep 2; pic 2; adb shell cmd statusbar collapse
a "am start -W -a android.intent.action.SENDTO -d sms:5557777 --es sms_body written; sleep 6; dumpsys activity activities | grep -m1 topResumed"
pic 3
crash "after writing"
adb reboot; sleep 5; bash tests/emulator.sh up; sleep 40
crash "after a restart"
a "am start -W -n com.google.android.apps.messaging/.ui.ConversationListActivity; sleep 8; dumpsys activity activities | grep -m1 topResumed"
pic 4
crash "after a restart, open"
