#!/bin/bash
# What f25ed.sh decides at a start, and its codes, without a phone: Android's own shell (mksh) and stand-ins for its commands.
# usage: unit.sh [shell]
SH=${1:-mksh}; ED=$(cd "$(dirname "$0")/../.." && pwd)/f25/system/bin/f25ed.sh
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; mkdir "$W/bin"
for c in pm am cmd settings svc log dpm iptables ip6tables chown chcon getprop setprop reboot; do printf '#!/bin/sh\necho "%s $*" >> "%s/calls"\nexit 0\n' $c "$W" > "$W/bin/$c"; done
for c in iptables ip6tables; do printf '#!/bin/sh\nsed "s/^/%s: /" >> "%s/calls"\n' $c "$W" > "$W/bin/$c-restore"; done
# these two remember: what is hidden is written with one and looked up with it again
export UNIT=$W
cat > "$W/bin/settings" <<'E'
#!/bin/sh
echo "settings $*" >> "$UNIT/calls"; mkdir -p "$UNIT/set"
# (another one writes to the same place at the same moment, and wins)
[ "$1 $3" = "put enabled_accessibility_services" ] && [ -f "$UNIT/lose" ] && { mv "$UNIT/lose" "$UNIT/set/$3"; exit; }
case "$1" in put) printf '%s' "$4" > "$UNIT/set/$3" ;; delete) rm -f "$UNIT/set/$3" ;; get) cat "$UNIT/set/$3" 2> /dev/null || echo null ;; esac
E
cat > "$W/bin/cmd" <<'E'
#!/bin/sh
echo "cmd $*" >> "$UNIT/calls"
case "$1 $2" in
    "overlay lookup") cat "$UNIT/set/over" 2> /dev/null || echo internet,wifi,bt,flashlight,cell,hotspot,vpn,location,airplane,dns,sync ;;
    "overlay fabricate") mkdir -p "$UNIT/set"; echo "$9" > "$UNIT/set/made" ;;
    "overlay enable") cp "$UNIT/set/made" "$UNIT/set/over" 2> /dev/null ;;
    "overlay disable") rm -f "$UNIT/set/over" ;;
    "statusbar set-tiles") mkdir -p "$UNIT/set"; printf '%s' "$3" > "$UNIT/set/sysui_qs_tiles" ;;
esac
exit 0
E
# (the file "locked": nobody typed the code of the screen yet)
printf '#!/bin/sh\n[ "$1" = get-started-user-state ] && { cat "$UNIT/locked" 2> /dev/null || echo RUNNING_UNLOCKED; exit 0; }\necho "am $*" >> "$UNIT/calls"\n' > "$W/bin/am"
# Android is up at once
printf '#!/bin/sh\n[ "$1" = sys.boot_completed ] && echo 1\n[ "$1" = debug.f25.back ] && cat "$UNIT/back" 2> /dev/null\nexit 0\n' > "$W/bin/getprop"
# what is switched off is listed as Android lists it
cat > "$W/bin/pm" <<'E'
#!/bin/sh
echo "pm $*" >> "$UNIT/calls"; mkdir -p "$UNIT/set"; touch "$UNIT/set/off"
# as on a phone, it takes a while until there is an answer
if [ "$1 $2" = "path android" ] && [ ! -e "$UNIT/set/up" ]; then echo x >> "$UNIT/set/asked"; [ "$(grep -c . "$UNIT/set/asked")" -gt 2 ] || exit 1; touch "$UNIT/set/up"; fi
case "$1 $4" in
    disable\ */*) echo "$4" >> "$UNIT/set/off" ;;
    default-state\ */*) grep -vxF "$4" "$UNIT/set/off" > "$UNIT/set/off.new"; mv "$UNIT/set/off.new" "$UNIT/set/off" ;;
esac
exit 0
E
cat > "$W/bin/dumpsys" <<'E'
#!/bin/sh
case "$*" in "package resolvers receiver") ;; package*)
    echo '    User 0: installed=true'; echo '      disabledComponents:'
    sed -n "s|^$2/\\.|$2.|p;s|^$2/||p" "$UNIT/set/off" 2> /dev/null | sort -u | sed 's/^/        /'; echo '      enabledComponents:'; echo '        a.b.C' ;; esac
[ "$*" = "activity activities" ] && cat "$UNIT/front" 2> /dev/null
case "$*" in "package resolvers receiver")
    printf '  Schemes:\n      android_secret_code:\n        1a2b3c org.f25.settings/.EditionReceiver filter 1\n        1a2b3d a.maker/.TestCodes filter 2\n          Action: "x"\n      content:\n        1a2b3e not.a/.Code filter 3\n' ;; esac
E
chmod +x "$W/bin/"*; export PATH=$W/bin:$PATH F25ED_STAY=1 F25ED_FREE=$W/free
bad=0
# the codes of this test, and what the app makes of a code that was typed
HERE=$(dirname "$ED")/../../..; MENU=31415 DEV=271 RESET=1618 APPS=5772
F25_CODES="menu=$MENU dev=$DEV reset=$RESET apps=$APPS" python3 "$HERE/scripts/make_codes.py" "$W/codes" --rounds 100 > /dev/null; export F25ED_CODES=$W/codes
code() { ask act=dial "key=$(python3 "$HERE/scripts/make_codes.py" --key "$W/codes" "$1")"; }
printf 'no_wifi com.android.settings/.Wifi\nno_apk com.android.settings/.Sources\nno_data com.android.settings/.Data\noffline com.android.settings/.Net\nlocked com.android.settings/.Shortcut\n' > "$W/parts"; export F25ED_PARTS=$W/parts
export F25ED_BOOT=$W/boot_id F25ED_UP=$W/up F25ED_WMT=$W/wmt F25ED_FILES=$W/files
# the phone was switched on: number, seconds ago. The switch of the Wi-Fi chip is a new file then
started() { echo "start-$1" > "$W/boot_id"; echo "${2:-100}.5 7.0" > "$W/up"; touch "$W/wmt"; chmod 660 "$W/wmt"; }
off() { for k in "$@"; do if grep -q "\.$k\$" "$W/sys/f25/parts" 2> /dev/null; then printf 1; else printf 0; fi; done; }
debug() { grep -c 'setprop persist.sys.usb.config none' "$W/calls"; }
said() { grep -o 'SAY --es what [a-z_]* --ei n [0-9]*' "$W/calls" | tail -1 | sed 's/.*what //;s/ --ei n / /'; }
last() { grep "set-user-restriction --user 0 $1 " "$W/calls" | tail -1 | grep -o '.$'; }
new() { rm -rf "$W/sys" "$W/sys."* "$W/keep" "$W/app" "$W/calls" "$W/set" "$W/ims"; mkdir -p "$W/sys" "$W/keep" "$W/app"; started 1; export F25ED_SYS=$W/sys F25ED_KEEP=$W/keep/f25 F25ED_DIR=$W/app F25ED_FILTER=$W/filter F25ED_STORE=$W/store F25ED_NEW=$W/none; }
ed() { $SH "$ED" "$@" 2> /dev/null; }
is() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: \"$2\" instead of \"$3\""; bad=1; fi; }
edition() { ed show | sed -n 's/^edition //p'; }
ask() { printf '%s\n' "$@" > "$W/app/edition.req"; ed request; }
state() { grep -m1 "^$1=" "$W/app/edition" | cut -d= -f2; }

speaks() { grep -c 'setprop persist.sys.locale he-IL' "$W/calls"; }
# the first questions, when nobody asks them (Google's app ended, or could not run)
new; : > "$W/calls"; echo 'topResumedActivity=ActivityRecord{1 u0 com.android.launcher3/.uioverrides.QuickstepLauncher t5}' > "$W/front"
F25ED_WAIT=0 ed questions; is "somebody stands on the home screen: the questions are over" "$(cat "$W/set/user_setup_complete" "$W/set/device_provisioned" 2> /dev/null)" 11
new; : > "$W/calls"; echo 'topResumedActivity=ActivityRecord{1 u0 com.google.android.setupwizard/.WelcomeActivity t5}' > "$W/front"
F25ED_WAIT=0 timeout 5 $SH "$ED" questions 2> /dev/null; is "while they are asked nobody ends them" "$(cat "$W/set/user_setup_complete" 2> /dev/null)" ""
printf 'package=a.shop\n' > "$W/store"; new; : > "$W/calls"; echo 'topResumedActivity=ActivityRecord{1 u0 a.shop/.bootact.WelcomeActivity t5}' > "$W/front"
F25ED_WAIT=0 timeout 20 $SH "$ED" questions 2> /dev/null; is "nor does anybody ask them behind the page of the filter" "$(cat "$W/set/user_setup_complete" 2> /dev/null)" 1; rm -f "$W/store"
rm -f "$W/front"
new; : > "$W/calls"; ed language; is "an empty phone begins in Hebrew" "$(speaks)" 1
new; : > "$W/calls"; touch "$W/sys/packages.xml"; ed language; is "a phone in use keeps its language" "$(speaks)" 0
new; touch "$W/sys/packages.xml"; ed early; ed boot
is "a phone in use is left alone" "$(edition)$(ls "$W/sys/f25" | grep fresh)" 0
is "nor its debugging" "$(debug)" 0
is "and nothing is restricted" "$(grep -c "set-user-restriction\|pm hide" "$W/calls")" 0
is "nor is its clock on the dark screen touched" "$(grep -c doze "$W/calls")" 0
ask act=choose want=4
is "it cannot be locked without the code" "$(edition) $(state phase)" "0 refused"
is "nothing was kept for after a reset" "$(ls "$W/keep")" ""
code $DEV; is "and its developer options are nobody's business" "$(state dev) $(said)" " dev_free 0"
code $MENU; is "but the code opens the choice" "$(state phase)" open
ask act=close; ask act=choose want=4; is "until it is closed" "$(edition) $(state phase)" "0 refused"

new; ed early; is "the questions of Google are off before Android shows anything" "$(grep -c 'pm disable-user --user 0 com.google.android.setupwizard' "$W/calls") $(grep -c 'pm enable --user 0 org.f25.settings/.EditionHome' "$W/calls")" "1 1"
is "and so is the service that crashes without its part" "$(grep -c 'pm disable com.google.android.as.oss/' "$W/calls")" 1
new; ed early; ed boot
is "a new phone asks" "$(state fresh)" 1
is "and its shade can be opened" "$(grep -c 'send-disable-flag recents$' "$W/calls") $(grep -c 'send-disable-flag.*expansion' "$W/calls")" "1 0"
is "and lets no computer in before" "$(debug)" 1
is "and its screen is really off when it is off" "$(cat "$W/set/doze_always_on")" 0
ask act=choose want=1; is "an open phone" "$(edition)" 1
is "with nothing blocked, also not the developer options" "$(grep 'set-user-restriction' "$W/calls" | grep -c ' 1$')$(grep -c 'adb_enabled 0' "$W/calls")$(off Wifi Shortcut)" 0000

# the restart waits until Android has written it: first all is as before, then the apps are there, and at last the pages too
new; ed early; ed boot; ask act=choose want=4; cp "$W/set/off" "$W/off.was"
printf '#!/bin/sh\n[ "$2" = - ] || exit 1\necho x >> "$UNIT/set/reads"; cat "$UNIT/xml.$(grep -c . "$UNIT/set/reads")"\n' > "$W/bin/abx2xml"; chmod +x "$W/bin/abx2xml"
page='<pkg name="com.android.settings" inst="true"><disabled-components><item name="com.android.settings.Wifi" /></disabled-components><enabled-components><item name="a.b.C" /></enabled-components></pkg>'
echo '<package-restrictions><pkg name="com.android.chrome" stopped="true" hidden="true" />'"$page</package-restrictions>" > "$W/xml.1"
echo '<package-restrictions><pkg name="com.android.chrome" stopped="true" />'"$page</package-restrictions>" > "$W/xml.2"
echo '<package-restrictions><pkg name="com.android.chrome" stopped="true" /><pkg name="com.android.settings" /></package-restrictions>' > "$W/xml.3"
code $MENU; ask act=choose want=1; rm -f "${W:?}/bin/abx2xml"
is "the restart waits until Android has written what was changed" "$(edition) $(cat "$W/sys/f25/wrote") $(ls "$W/sys/f25" | grep -c 'written')" "1 2 0"
is "and nothing was left unwritten" "$(ls "$W/sys/f25" | grep -c not_written)" 0
cp "$W/off.was" "$W/set/off"; : > "$W/calls"; ed boot
is "pages that are closed after it all the same are opened" "$(grep -c 'pm default-state --user 0 com.android.settings/com.android.settings.Wifi$\|pm default-state --user 0 a.maker/a.maker.TestCodes$' "$W/calls") $(cat "$W/sys/f25/look")" "2 2"
: > "$W/set/off"; : > "$W/calls"; ed boot; ed boot; is "and when all is well nobody looks any more" "$(grep 'pm default-state\|pm unhide' "$W/calls" | grep -vc SoundActivity) $(ls "$W/sys/f25" | grep -c 'look\|parts.was')" "0 0"

new; ed early; ed boot
ask act=choose want=4
is "kosher" "$(edition) $(ls "$W/sys/f25" | grep fresh)" "4 "
ask act=choose want=1
is "no other choice without the code" "$(edition) $(state phase)" "4 refused"
is "the pages behind it are off, and other codes" "$(off Wifi Sources Data Net Shortcut TestCodes) $(grep -c 'pm disable --user 0 com.android.settings/.Wifi' "$W/calls")$(grep -c 'pm disable.*EditionReceiver\|pm disable.*not.a' "$W/calls")" "111111 10"
is "the shortcuts of the settings too" "$(grep -c 'overlay enable --user 0 org.f25.fix.noshortcuts' "$W/calls")" 1
is "and the Wi-Fi chip" "$(stat -c %a "$W/wmt")" 0
: > "$W/calls"; started 2; ed early; ed boot
is "after a restart nothing has to be switched off again" "$(grep 'pm disable\|pm default-state' "$W/calls" | grep -vc SoundActivity) $(off Wifi TestCodes)" "0 11"
is "nothing forbids to change the settings of the SIM" "$(last no_config_mobile_networks)" 0
is "Settings is told which pages to leave alone" "$(cat "$W/set/f25_off")" ",.Data,.Net,.Shortcut,.Sources,.Wifi,"
grep -v 'Wifi' "$W/set/off" > "$W/x"; mv "$W/x" "$W/set/off"; : > "$W/calls"; ed boot
is "a page that Settings opened again is closed at the next start" "$(grep 'pm disable\|pm default-state' "$W/calls" | grep -v SoundActivity)" "pm disable --user 0 com.android.settings/.Wifi"
is "the chip closes before Android is up" "$(started 3; ed early; stat -c %a "$W/wmt")" 0

# somebody tries codes
: > "$W/calls"
code 11111; is "a wrong code does nothing" "$(state phase)$(said)" ""
for i in 1 2 3 4; do code 2222$i; done
code $MENU; is "after five wrong ones also the right one waits" "$(state phase) $(said)" " locked 10"
echo "400.0 1" > "$W/up"; code $MENU; is "for ten minutes" "$(said)" "locked 5"
started 4 30; code $MENU; is "a restart does not help" "$(state phase) $(said)" " locked 10"
echo "700.0 1" > "$W/up"; for i in 1 2 3 4 5; do code 3333$i; done
is "then one more try, and again a wait" "$(said)" "locked 10"
sed -i 's/^n=.*/n=10/' "$W/sys/f25/tries"; code $MENU; is "in the end an hour" "$(said)" "locked 60"
echo "4400.0 1" > "$W/up"; code $MENU; is "the right one opens, and all is forgotten" "$(state phase)$(ls "$W/sys/f25" | grep -c tries)" open0
echo "5100.0 1" > "$W/up"; ask act=choose want=1; is "after ten minutes the menu is closed again" "$(edition) $(state phase)" "4 refused"
code $MENU; started 5; ask act=choose want=1; is "and after a restart" "$(edition) $(state phase)" "4 refused"
hides() { for k in "$@"; do case "$(cat "$W/set/f25_hide" 2> /dev/null)" in *",$k,"*) printf 1 ;; *) printf 0 ;; esac; done; }
# shut CLASS...: is this page of the settings closed?
shut() { for k in "$@"; do y=0; for p in $(tr , ' ' < "$W/set/f25_pages" 2> /dev/null); do case "com.android.settings.$k" in "$p"*) y=1 ;; esac; done; printf $y; done; }
is "a kosher phone keeps the settings of its SIM" "$(hides top_level_network mobile_network_list airplane_mode_on telephony_apn_key enhanced_4g_lte choose_network_key top_level_display)" 0000000
is "with pages that open" "$(shut network.NetworkDashboardFragment network.telephony.MobileNetworkSettings network.apn.ApnSettings DisplaySettings MainClear)" 00000
is "but no Wi-Fi, hotspot, data, accounts or reset" "$(hides internet_settings tether_settings mobile_data_enable data_usage_summary billing_preference_catalyst vpn_settings factory_reset top_level_accounts)" 11111111
is "nor the pages behind them" "$(shut wifi.ConfigureWifiSettings network.NetworkProviderSettings network.tether.TetherSettings datausage.DataUsageSummary vpn2.VpnSettings accounts.AccountDashboardFragment development.AdbWirelessDebuggingFragment system.ResetDashboardFragment)" 11111111
is "and what was read into the search before is forgotten, once" "$(grep -c 'pm clear --user 0 com.android.settings.intelligence' "$W/calls")" 0
is "and offers no such tile" "$(cat "$W/set/over") $(cat "$W/set/sysui_qs_tiles")" "bt,flashlight,location,airplane bt,flashlight,dnd,airplane,rotation,battery,screenrecord"
rm -f "$W/set/over" "$W/set/made"; ed boot
is "an overlay that got lost is made again" "$(cat "$W/set/over")" "bt,flashlight,location,airplane"
code $DEV; is "the developer code opens" "$(state dev) $(said)" "1 dev_on 0"
is "really, and nothing else" "$(last no_debugging_features)$(shut development.AdbWirelessDebuggingFragment wifi.WifiInfo)$(off Data Wifi)" 00111
is "Google's services are in no list of apps" "$(hides app:com.google.android.gms app:com.google.android.gsf)" 11
is "and shows the shop the page with the state of the network, but not Wi-Fi or data" "$(hides radio_info_settings internet_settings mobile_data_enable)" 011
code $DEV; is "and closes" "$(state dev) $(said) $(shut development.AdbWirelessDebuggingFragment)" " dev_off 0 1"
code $DEV; started 6; ed early; ed boot; is "a restart closes them too" "$(state dev)$(last no_debugging_features)" 1
code $RESET; is "the code of the reset opens Android's page" "$(grep -c 'am start.*FactoryResetActivity' "$W/calls") $(last no_factory_reset)" "1 0"
echo "2000.0 1" > "$W/up"; ed late; is "for ten minutes" "$(last no_factory_reset)" 1

# installing, by its code
mkdir -p "$W/files/Download/.x"; printf 'an app' > "$W/files/Download/My app.apk"; echo no > "$W/files/Download/a.txt"; echo no > "$W/files/Download/.x/b.apk"
ask act=apps_list; is "no installing without the code" "$(ls "$W/app" | grep -c apks)" 0
code $APPS
is "the code opens it" "$(state apps)$(last no_install_apps)$(last no_usb_file_transfer)$(last no_config_wifi) $(grep -c 'am start.*InstallActivity' "$W/calls")" "1001 1"
ask act=apps_list; is "the file is found" "$(cat "$W/app/apks")" "6 $W/files/Download/My app.apk"
ask act=apps_look "path=/etc/passwd"; is "only a file from the list" "$(ls "$W/app" | grep -c app.apk)" 0
ask act=apps_look "path=$W/files/Download/My app.apk"; is "it can be looked at" "$(cat "$W/app/app.apk")" "an app"
cp "$W/bin/pm" "$W/pm.was"; printf '#!/bin/sh\necho "pm $*" >> "%s/calls"\n[ "$1" = install ] && { cat > "%s/put"; echo Success; }\nexit 0\n' "$W" "$W" > "$W/bin/pm"
ask act=apps_put package=a.good.app; is "and installed" "$(cat "$W/put") $(grep done "$W/app/app") $(cat "$W/sys/f25/allowed")" "an app done=ok a.good.app"
ask act=apps_look "path=$W/files/Download/My app.apk"; ask act=apps_put package=com.android.chrome
is "a browser is installed too, but it stays hidden, and the page says so" "$(grep done "$W/app/app")" "done=hidden"
cat > "$W/bin/pm" <<'E'
#!/bin/sh
echo "pm $*" >> "$UNIT/calls"
case "$1" in install-create) echo "Success: created install session [7]" ;; install-write) cat >> "$UNIT/parts_put" ;; install-commit) echo Success ;; esac
E
python3 - "$W/files/Download/A player.apk_" "$W/files/whole.apks" "$W/files/none.xapk" <<'E'
import sys, zipfile
def z(p, *files):
    with zipfile.ZipFile(p, 'w', zipfile.ZIP_DEFLATED) as x:
        for n, d in files: x.writestr(n, d)
z(sys.argv[1], ('base.apk', 'the player '), ('split_config.arm64_v8a.apk', 'for us '), ('split_config.armeabi_v7a.apk', 'for others '), ('icon.png', 'x'))
z(sys.argv[2], ('splits/a.player.apk', 'another '), ('splits/config.iw.apk', 'in Hebrew '))
z(sys.argv[3], ('readme', 'x'))
E
ask act=apps_list; is "files with an app in parts are found too" "$(grep -c . "$W/app/apks")" 4
ask act=apps_look "path=$W/files/Download/A player.apk_"; is "what is looked at is the app itself" "$(cat "$W/app/app.apk")" "the player "
ask act=apps_put package=a.player; is "and it is installed whole, without the parts for other processors" "$(cat "$W/parts_put")$(grep done "$W/app/app") $(ls "$W/sys/f25" | grep -c parts_of)" "the player for us done=ok 0"; rm -f "$W/parts_put"
ask act=apps_look "path=$W/files/whole.apks"; is "also where nothing is called base" "$(cat "$W/app/app.apk")" "another "
ask act=apps_put package=a.player; is "   in whole" "$(cat "$W/parts_put")" "another in Hebrew "
ask act=apps_look "path=$W/files/none.xapk"; is "a file with no app in it is left to the page" "$(ls "$W/sys/f25" | grep -c parts_of)" 0
rm -f "$W/files/whole.apks" "$W/files/none.xapk" "$W/files/Download/A player.apk_"
cp "$W/pm.was" "$W/bin/pm"
ask act=apps_close; is "then it is closed" "$(state apps)$(last no_install_apps)$(last no_usb_file_transfer) $(said)" "11 apps_off 0"
code $APPS; echo "6000.0 1" > "$W/up"; ed late; is "also when somebody forgot it" "$(state apps)$(last no_install_apps)" 1
started 7
code $MENU; is "the menu code" "$(state phase)" open
is "the codes are not written anywhere" "$(grep -rlE "=($MENU|$DEV|$RESET|$APPS)$" "$W/sys" "$W/keep" "$W/app" | wc -l)" 0
ask act=choose want=2 no_wifi=1 no_sms=1
is "made to measure, by the code" "$(edition) $(state no_wifi)$(state no_sms)$(state no_camera)" "2 11"
is "and other pages" "$(off Wifi Sources Data Net Shortcut)" 10001
is "without Wi-Fi only its rows are gone" "$(hides internet_settings wifi_mac_address top_level_network mobile_network_list tether_settings factory_reset radio_info_settings)" 1100001
is "and mobile data has a tile again" "$(cat "$W/set/over")" "bt,flashlight,cell,hotspot,vpn,location,airplane,dns,sync"
is "Wi-Fi stays off, the rest that was off is on again" "$(tr '\n' ' ' < "$W/sys/f25/off")$(grep -c 'DATA --es to on\|sensor_privacy disable' "$W/calls")" "wifi 2"
code $MENU; ask act=choose want=1
is "a regular phone has all its pages and codes" "$(off Wifi Sources Data Net Shortcut TestCodes) $(grep -c 'pm default-state --user 0 a.maker/.TestCodes' "$W/calls") $(last no_debugging_features)" "000000 1 0"
is "a regular phone shows everything" "$(ls "$W/set" | grep -c "f25_hide\|f25_pages")$(ls "$W/sys/f25" "$W/set" | grep -cE '^(tiles|over)$')" 00
is "a regular phone gets its Wi-Fi back" "$(edition) $(cat "$W/sys/f25/off")$(grep -c 'set-wifi-enabled enabled' "$W/calls")" "1 1"
ed boot; ed boot
is "and nobody turns it on again later" "$(grep -c 'set-wifi-enabled enabled\|DATA --es to on' "$W/calls")" 2
code $MENU; ask act=choose want=2 no_wifi=1 no_sms=1

: > "$W/calls"; rm -rf "$W/sys" "$W/app"; mkdir "$W/sys" "$W/app"; ed early; ed boot       # a factory reset
is "after a factory reset the pages are off again" "$(off Wifi Shortcut) $(stat -c %a "$W/wmt")" "11 0"
is "after a factory reset the same phone" "$(edition) $(state no_wifi)$(state fresh)" "2 1"
is "and no computer gets in before the blocks" "$(debug)" 1
code $MENU; is "with the same code" "$(state phase)" open
rm -rf "$W/sys" "$W/app"; mkdir "$W/sys" "$W/app"; sed -i '/^end=/d' "$W/keep/f25/edition"; ed early; ed boot
is "a damaged record is not used" "$(state fresh)" 1

# the program of the shop erased the phone and flashed it: it asks again, once
new; ed early; ed boot; ask act=choose want=4; export F25ED_NEW=$W/keep/new; touch "$W/keep/new"
started 2; ed early; ed boot; is "a phone in use is not opened by it" "$(edition) $(ls "$W/keep")" "4 f25"
touch "$W/keep/new"; mv "$W/sys" "$W/sys.1"; mkdir "$W/sys"; ed early; ed boot
is "a phone that was flashed asks which edition" "$(state fresh)$(ls "$W/keep/f25")" 1
ask act=choose want=4; mv "$W/sys" "$W/sys.2"; mkdir "$W/sys"; ed early; ed boot
is "but a factory reset after it does not" "$(edition)" 4

# the computer that flashed it puts back what was on the phone: it alone is let in, until it is done or somebody goes on without it
export F25ED_COMPUTERS=$W/computers F25ED_FILES=$W/files; mkdir -p "$W/files/Android"; K=$(head -c 700 /dev/zero | tr '\0' Q)=
in_() { echo "$(cat "$W/computers" 2> /dev/null | cut -c1-3)$(grep -c 'adb_enabled 1' "$W/calls")$(state back)"; }
flashed() { new; export F25ED_NEW=$W/keep/new; rm -f "$W/back" "$W/computers"; touch "$W/keep/new"; { echo "$1"; head -c 3000 /dev/zero | tr '\0' -; echo; } > "$W/keep/key"; ed early; ed boot; sleep 0.5; }
flashed "$K shop@pc"; is "a phone that gets its things back lets that computer in" "$(in_) $(ls "$W/keep")" "QQQ11 "
is "by the cable, at once" "$(grep 'usb.config' "$W/calls" | sed 's/.* //' | tr '\n' ' ')" "none adb "
echo done > "$W/back"; sleep 2.5; is "and nobody when it is done" "$(state fresh)$(in_) $(grep -c 'adb_enabled 0' "$W/calls")$(grep usb.config "$W/calls" | tail -1 | sed 's/.* //')" "11 1none"
flashed "$K shop@pc"; ask act=back_stop; is "somebody does not wait for it" "$(state fresh)$(in_) $(ls "$W/sys/f25" | grep -c back)" "11 0"
flashed "$K shop@pc"; ask act=choose want=4; is "nor after the choice" "$(edition)$(in_) $(last no_debugging_features)" "41 1"
flashed "F25-KEY:-----------"; is "a phone that was only flashed lets nobody in" "$(state fresh)$(in_)" 10
flashed 'QQQ$(reboot)'; is "nor for something that is no key" "$(state fresh)$(in_)" 10
new; export F25ED_NEW=$W/keep/new; rm -f "$W/computers"; echo "$K" > "$W/keep/key"; ed early; ed boot; is "a key without the word that the phone is new opens nothing" "$(in_)$(ls "$W/keep")" 0

# without Wi-Fi the tile of the internet makes room for the one of mobile data
new; mkdir -p "$W/set"; printf internet,bt,flashlight > "$W/set/sysui_qs_tiles"; ed early; ed boot
ask act=choose want=2 no_wifi=1
is "mobile data in the place of the internet" "$(cat "$W/set/sysui_qs_tiles")" "cell,bt,flashlight"
code $MENU; ask act=choose want=1
is "and an open phone has its own tiles again" "$(cat "$W/set/sysui_qs_tiles")" "internet,bt,flashlight"
code $MENU; ask act=choose want=4; is "a kosher phone has none for a network" "$(cat "$W/set/sysui_qs_tiles")" "bt,flashlight"
code $MENU; ask act=choose want=2 no_data=1; is "one with Wi-Fi after it gets its tile back" "$(cat "$W/set/sysui_qs_tiles")" "wifi,bt,flashlight"
ed boot; is "and keeps it" "$(cat "$W/set/sysui_qs_tiles")" "wifi,bt,flashlight"

# the kosher phone: calls and more can be recorded, there is a files app for it, and it comes with a player or without
mkdir -p "$W/mem/Android/data/com.chiller3.bcr/files"; printf '#!/bin/sh\necho "mount $*" >> "$UNIT/calls"\n' > "$W/bin/mount"; chmod +x "$W/bin/mount"; export F25ED_MEDIA=$W/mem F25ED_MOUNTS=$W/mounts; : > "$W/mounts"
new; ed early; ed boot; ask act=choose want=4; ed boot
is "the recorder, the recorded calls and the files stay" "$(state no_recorder)$(state no_files) $(grep 'pm hide' "$W/calls" | grep -c 'recorder\|bcr\|documentsui')" " 0"
is "the recorded calls are seen among the recordings" "$(grep -c "mount -o bind $W/mem/Android/data/com.chiller3.bcr/files $W/mem/Recordings/שיחות" "$W/calls") $(ls "$W/mem/Recordings")" "1 שיחות"
echo "x $W/mem/Recordings/שיחות y" > "$W/mounts"; : > "$W/calls"; ed boot; is "once" "$(grep -c '^mount' "$W/calls")" 0; : > "$W/mounts"
is "without a player the cable only charges" "$(state no_usb)$(last no_usb_file_transfer) $(state player)" "11 "
printf 'org.lineageos.recorder strict\ncom.chiller3.bcr strict\ncom.android.documentsui no_files\n' >> "$W/sys/f25/hidden"; : > "$W/calls"; ed boot
is "a phone that was blocked before update 28 gets them back" "$(grep 'pm unhide' "$W/calls" | sed 's/.* //' | sort | tr '\n' ' ')" "com.android.documentsui com.chiller3.bcr org.lineageos.recorder "
code $MENU; ask act=choose want=4 player=1
is "with a player: music comes over the cable" "$(edition) $(state player)$(state no_usb)$(last no_usb_file_transfer)$(state no_install)$(last no_install_apps)" "4 1011"
rm -rf "${W:?}/sys" "${W:?}/app"; mkdir "$W/sys" "$W/app"; started 2; ed early; ed boot; is "also after a factory reset" "$(edition) $(state player)$(last no_usb_file_transfer)" "4 10"
code $MENU; ask act=choose want=1 player=1; : > "$W/calls"; ed boot; is "no other phone has it, or sees the calls there" "$(state player)$(grep -c '^mount' "$W/calls")" 0
rm -f "$W/bin/mount"; unset F25ED_MEDIA F25ED_MOUNTS

# the kosher phone with a camera: with text messages, or without
for t in 0 1; do
    new; ed early; ed boot; ask act=choose want=3 no_sms=$t no_camera=1
    is "a player, without messages: $t" "$(edition) $(state no_sms) $(state no_camera)" "3 ${t#0} "
    is "   its messages app" "$(grep -c 'pm hide --user 0 com.google.android.apps.messaging' "$W/calls")$(grep -c 'set-user-restriction --user 0 no_sms 1' "$W/calls")" $t$t
done
is "Google's services stay, and the search of the settings" "$(grep -c 'pm hide --user 0 com.google.android.gms$' "$W/calls")$(grep -c 'pm hide --user 0 .*settings.intelligence' "$W/calls")" 00
is "it reads the settings again" "$(grep -c 'pm clear --user 0 com.android.settings.intelligence' "$W/calls")" 1
echo "com.android.settings.intelligence no_net" >> "$W/sys/f25/hidden"; ed boot
is "until update 23 it was hidden: it comes back" "$(grep -c 'pm unhide --user 0 com.android.settings.intelligence' "$W/calls")$(grep -c intelligence "$W/sys/f25/hidden")" 10
rm -rf "$W/sys" "$W/app"; mkdir "$W/sys" "$W/app"; : > "$W/calls"; ed early; ed boot
is "a factory reset does not bring the messages back" "$(edition) $(state no_sms)" "3 1"
is "it closes everything behind a page, and restarts" "$(grep -c 'set-home-activity.*EditionHome' "$W/calls") $(grep -c 'pm disable .*EditionHome' "$W/calls") $(state phase) $(ls "$W/sys/f25/reset" 2> /dev/null)" "1 1 restarting "
is "nothing covers the page while everything is closed" "$(grep -c 'statusbar send-disable-flag recents statusbar-expansion quick-settings' "$W/calls")" 1

# VoLTE: its part is installed once, before anything is chosen, and never on a phone in use
printf 'the part' | gzip -c > "$W/ims.gz"; echo mtkradioex > "$W/vintf"; export F25ED_IMS=$W/ims.gz F25ED_VINTF=$W/vintf
cp "$W/bin/pm" "$W/pm.was"; cp "$W/bin/getprop" "$W/getprop.was"
cat > "$W/bin/pm" <<'E'
#!/bin/sh
echo "pm $*" >> "$UNIT/calls"
case "$1 $2" in "path com.mediatek.ims") [ -f "$UNIT/ims" ]; exit ;; "install --user") cat > "$UNIT/ims"; echo Success ;; esac
exit 0
E
cat > "$W/bin/getprop" <<'E'
#!/bin/sh
case "$1" in gsm.sim.operator.numeric) echo 42508,42503 ;; esac
E
nets() { echo $(sed -n 's/.*settings\.APN --es net \([0-9]*\)$/\1/p' "$W/calls"); }      # the app looks what each of them has (Apn)
printf '#!/bin/sh\nexit 0\n' > "$W/bin/setprop"; chmod +x "$W/bin/"*
new; touch "$W/sys/packages.xml"; ed early; ed boot
is "a phone in use gets no VoLTE part" "$(ls "$W" | grep -cx ims)$(nets)" 0
new; ed early; ed boot
is "a new phone gets it" "$(cat "$W/ims")" "the part"
ask act=choose want=4; : > "$W/calls"; ed boot; sleep 2
is "once, and the app is asked for the access point of each SIM" "$(grep -c 'pm install' "$W/calls") $(nets)" "0 42508 42503"
is "and it is never hidden" "$(grep -c 'pm hide --user 0 com.mediatek.ims' "$W/calls")" 0
rm -rf "${W:?}/sys" "${W:?}/app" "${W:?}/ims"; mkdir "$W/sys" "$W/app"; ed early; ed boot
is "after a factory reset it is installed again, with one restart" "$(cat "$W/ims") $(state phase)" "the part restarting"
ed boot; is "and not another one" "$(state phase)" ""
cp "$W/pm.was" "$W/bin/pm"; cp "$W/getprop.was" "$W/bin/getprop"; unset F25ED_IMS

# the app says what a kosher phone blocks, so it has to be what is really blocked
J=$(dirname "$ED")/../../app/src/org/f25/settings/EditionActivity.java
for n in 3 4; do
    is "the app and the engine agree on edition $n" "$(sed -n "s/.*PRESET_$n = \"\(.*\)\";/\1/p" "$J")" "$(sed -n "s/^ *$n) echo \"\(no_net .*\)\" ;;/\1/p" "$ED")"
done
is "the phone that KosherPlay manages is a regular one" "$(sed -n 's/^ *6) echo "\(.*\)" ;;/\1/p' "$ED")$(grep -c PRESET_6 "$J")" store0
for i in $(sed -n '/^ITEMS=/,/"$/p' "$ED" | tr -d '"' | sed 's/ITEMS=//'); do grep -q "\"$i\"" "$J" || { echo "FAIL the page does not offer $i"; bad=1; }; done

# the filter: downloaded as its list says, installed as the manager or not at all
mkdir "$W/web"; printf 'the real thing' > "$W/web/F.apk"
list() { printf '{ "files": [ { "name": "X.apk", "size": 5, "sha256": "%064d" },\n { "name": "F.apk", "abis": [ "a" ], "size": 14, "sha256": "%s" } ] }' 0 "$1" > "$W/web/F.json"; }
printf 'url=file://%s\nlist=F.json\nfile=F.apk\npackage=a.filter\nadmin=a.filter/.Admin\nready=a.filter/.Ready\nopen=a.filter/.Main\n' "$W/web" > "$W/filter"
owner() { printf '#!/bin/sh\necho "dpm $*" >> "%s/calls"\ncase "$1" in list-owners) cat "%s/owner" 2> /dev/null ;; set-device-owner) %s ;; esac\n' "$W" "$W" "$1" > "$W/bin/dpm"; }
# what app_process does here is Owner.java: it lets the manager go, unless the file "stuck" is there
cat > "$W/bin/app_process" <<'E'
#!/bin/sh
echo "app_process $*" >> "$UNIT/calls"
[ "$3" = release ] || exit 0
[ -f "$UNIT/stuck" ] && { echo "it is still the manager"; exit 1; }
rm -f "$UNIT/owner"; echo released
E
cp "$W/bin/dumpsys" "$W/dumpsys.was"; sed -i '1a [ "$1 $2" = "package a.shop" ] \&\& cat "$UNIT/version" 2> /dev/null' "$W/bin/dumpsys"
chmod 755 "$W/bin/app_process" "$W/bin/dumpsys"
# an app that was taken away is in the file "removed" until one is installed again
cat > "$W/bin/pm" <<'E'
#!/bin/sh
echo "pm $*" >> "$UNIT/calls"
[ "$1" = install ] && { cat > "$UNIT/installed"; rm -f "$UNIT/removed"; echo Success; }
[ "$1" = uninstall ] && echo "$4" >> "$UNIT/removed"
[ "$1" = path ] && { for last; do :; done; grep -qx "$last" "$UNIT/removed" 2> /dev/null && exit 1; }
case "$*" in "list packages --user 0") cat "$UNIT/set/seen" 2> /dev/null ;; "list packages -u --user 0") cat "$UNIT/set/seen" "$UNIT/set/unseen" 2> /dev/null ;; esac
exit 0
E
step() { grep -m1 "^$1=" "$W/app/filter" | cut -d= -f2; }
new; ed early; ed boot; list "$(sha256sum < "$W/web/F.apk" | cut -c1-64)"; takes="if [ -f '$W/owner' ]; then echo 'already set'; else echo \"\$4\" > '$W/owner'; fi"; owner "$takes"
ed filter-get
is "the filter is downloaded" "$(step step) $(cat "$W/app/filter.apk")" "ready the real thing"
ask act=choose want=5
is "a filtered phone" "$(edition) $(state filter) $(cat "$W/installed")" "5 1 the real thing"
is "its manager was set and told" "$(grep -c 'dpm set-device-owner --user 0 a.filter/.Admin\|ADMIN_POLICY_COMPLIANCE' "$W/calls")" 2
left() { ls "$W/sys/f25" | grep -c 'switching\|leaving'; }
ask act=choose want=1
is "without the code of the seller nobody lets the filter go" "$(edition) $(state phase) $(cat "$W/owner")" "5 refused a.filter/.Admin"
code $MENU; is "the page knows who manages the phone" "$(state owner)" filter
touch "$W/stuck"; ask act=choose want=1
is "a filter that does not go stays, and so does the edition" "$(edition) $(state phase) $(cat "$W/owner") $(left)$(grep -c 'pm uninstall' "$W/calls")" "5 release_failed a.filter/.Admin 00"
rm "$W/stuck"; code $MENU; ask act=choose want=1
is "another choice lets the filter go and takes it away" "$(edition) $(state phase) $(cat "$W/owner" 2> /dev/null)$(cat "$W/removed") $(left)" "1 restarting a.filter 0"
ed boot; code $MENU; is "nobody manages it now" "$(state owner)" ""
ask act=choose want=5; is "without its file the filter does not come" "$(edition) $(state phase) $(state why)" "1 filter_failed no_file"
ed filter-get; ask act=choose want=5
is "and with it the filter is back" "$(edition) $(cat "$W/owner")" "5 a.filter/.Admin"
rm -f "$W/owner"; touch "$W/sys/f25/switching"; ed boot
is "a change that was cut off: the old edition has its manager again" "$(edition) $(cat "$W/owner") $(left)" "5 a.filter/.Admin 0"
rm -rf "${W:?}/sys" "${W:?}/app" "${W:?}/owner"; mkdir "$W/sys" "$W/app"; ed early; ed boot
is "after a factory reset the filter comes first" "$(edition) $(state filter_first)" "5 1"
# (once before Android is up, and once after)
is "and nothing else has the internet" "$(grep -c '^iptables: -A f25net -m owner --uid-owner 10000-999999999 -j REJECT' "$W/calls")" 2
ed filter-get; ask act=filter_again
is "then the phone goes on" "$(state filter_first)$(state phase) $(cat "$W/owner")" "restarting a.filter/.Admin"
new; rm -f "${W:?}/owner"; ed early; ed boot; owner "echo 'there are already some accounts on the device'"; ed filter-get
ask act=choose want=5
is "with accounts there is no manager and nothing changes" "$(state fresh) $(state phase) $(state why)" "1 filter_failed accounts"
# a phone in use has accounts: Android takes a manager while the first questions are open, and afterwards they are over again
owner "if [ \"\$(cat '$W/set/user_setup_complete')\" = 0 ]; then echo \"\$4\" > '$W/owner'; else echo 'there are already some accounts on the device'; fi"
new; ed early; ed boot; ask act=choose want=1; mkdir -p "$W/set"; for i in user_setup_complete device_provisioned; do echo 1 > "$W/set/$i"; done
code $MENU; ed filter-get; : > "$W/calls"; ask act=choose want=5
is "a phone in use gets its filter, with its accounts" "$(edition) $(cat "$W/owner") $(cat "$W/set/user_setup_complete")$(cat "$W/set/device_provisioned") $(grep -c 'app_process .*Owner setup' "$W/calls")" "5 a.filter/.Admin 11 2"
# the one that was refused is still being taken off Android's list when it is asked again
owner "if [ \"\$(cat '$W/set/user_setup_complete')\" = 1 ]; then echo 'there are already some accounts on the device'; echo 3 > '$W/going'; elif [ \"\$(cat '$W/going')\" -gt 0 ]; then echo \$((\$(cat '$W/going') - 1)) > '$W/going'; echo \"Can't set package a.filter as device owner.\"; else echo \"\$4\" > '$W/owner'; fi"
rm -f "${W:?}/owner"; new; ed early; ed boot; ask act=choose want=1; mkdir -p "$W/set"; for i in user_setup_complete device_provisioned; do echo 1 > "$W/set/$i"; done
code $MENU; ed filter-get; ask act=choose want=5
is "and it waits for the list of administrators" "$(edition) $(cat "$W/owner") $(cat "$W/set/user_setup_complete")$(cat "$W/set/device_provisioned") $(ls "$W/sys/f25" | grep -c asked)" "5 a.filter/.Admin 11 0"
for i in user_setup_complete device_provisioned; do echo 0 > "$W/set/$i"; done; touch "$W/sys/f25/asked"; ed boot
is "switched off in that moment, the first questions do not come back" "$(cat "$W/set/user_setup_complete")$(cat "$W/set/device_provisioned") $(ls "$W/sys/f25" | grep -c asked)" "11 0"
owner "$takes"; rm -f "${W:?}/owner"
list "$(printf '%064d' 1)"; ed filter-get
is "a damaged file is thrown away" "$(step step) $(step why) $(ls "$W/sys/f25" | grep -c apk)" "error sum 0"

# KosherPlay: no list of files on its site, the number of the marketer, and everything else is as in a regular phone
printf 'the shop itself' > "$W/web/S.apk"; rm -f "${W:?}/owner"
printf 'url=file://%s\nfile=S.apk\npackage=a.shop\ncert=00\nadmin=a.shop/.Dpm\nguard=a.shop/.Guard\nopen=a.shop/.Main\nfield=a.shop:id/friend\n' "$W/web" > "$W/store"
cp "$W/bin/cmd" "$W/cmd.was"; sed -i 's|^case "$1 $2" in|&\n    "appops query-op") printf "a.shop\\na.browser\\n" ;;|' "$W/bin/cmd"
FILLER=org.f25.settings/org.f25.settings.DealerService
list "$(sha256sum "$W/web/F.apk" | cut -c1-64)"
got=; for n in 1 2 3 4 5; do       # as the app asks for it: in the background, while the request is already thrown away
    new; ed early; ed boot; ask act=filter_get from=store
    for i in $(seq 50); do [ "$(step step)" = ready ] && break; sleep 0.2; done
    got="$got $(step step):$(cat "$W/app/filter.apk")"
done
is "the app asks for the shop and gets it, not the filter" "$got" "$(for n in 1 2 3 4 5; do printf ' ready:the shop itself'; done)"
new; ed early; ed boot; ed filter-get store
is "the shop is downloaded, without a list" "$(step step) $(cat "$W/app/filter.apk")" "ready the shop itself"
ask act=choose want=6 dealer=2468
is "a phone with the shop" "$(edition) $(state store) $(state dealer) $(cat "$W/installed")" "6 1 2468 the shop itself"
is "its page signs up without a payment" "$(stat -c %a "$W/free")" 644
is "Google's store is there and everything is open" "$(grep 'pm hide' "$W/calls" | grep -cv ' com.android.dynsystem$\| com.android.devicediagnostics$') $(last no_factory_reset)$(last no_install_apps)$(last no_install_unknown_sources)" "0 000"
is "the shop may install, and nobody else loses that" "$(grep 'appops set.*REQUEST_INSTALL' "$W/calls" | sed 's/.*--user 0 //' | sort -u | tr '\n' ',')" "a.shop REQUEST_INSTALL_PACKAGES allow,"
is "nothing writes the number before the page is shown" "$(cat "$W/set/enabled_accessibility_services" 2> /dev/null)" ""
mkdir -p "$W/set"; echo 1 > "$W/set/user_setup_complete"; echo a.reader/.Service > "$W/set/enabled_accessibility_services"; ls "$W/sys/f25" | grep -c filter_open > "$W/x"; ed boot; sleep 10
is "the page of the shop opens, once" "$(cat "$W/x") $(grep -c 'am start --user 0 -n a.shop/.Main' "$W/calls") $(ls "$W/sys/f25" | grep -c filter_open)" "1 1 0"
is "with the service that writes it, beside those that were there" "$(cat "$W/set/enabled_accessibility_services")" "a.reader/.Service:$FILLER"
ask act=dealer dealer=1357; is "no other number without the code, and it says so" "$(state dealer) $(state phase)" "2468 refused"
code $MENU; ask act=dealer dealer=1357; is "another number by the code" "$(edition) $(state dealer) $(state phase) $(cat "$W/set/enabled_accessibility_services")" "6 1357 open a.reader/.Service:$FILLER"
printf a.reader/.Service > "$W/set/enabled_accessibility_services"; printf a.reader/.Service:a.shop/.Guard > "$W/lose"; code $MENU; ask act=dealer dealer=1357
is "it is on also when the guard of the shop comes at the same moment" "$(cat "$W/set/enabled_accessibility_services")" "a.reader/.Service:a.shop/.Guard:$FILLER"
ask act=dealer 'dealer=12;3'; is "a number is only digits" "$(state dealer)" ""
is "without a marketer the page asks for a payment" "$(ls "$W" | grep -cx free)" 0
ask act=dealer dealer=12345; is "and four of them at most" "$(state dealer)" ""
ask act=dealer dealer=77; is "and with one it does not" "$(ls "$W" | grep -cx free)" 1
rm -f "${W:?}/free"; rm -rf "${W:?}/sys" "${W:?}/app"; mkdir "$W/sys" "$W/app"; ed early; ed boot
is "after a factory reset the shop comes first, and the number stayed" "$(edition) $(state filter_first) $(state dealer) $(ls "$W" | grep -cx free)" "6 1 77 1"
ed filter-get store; rm -f "$W/installed"; ask act=filter_again
is "then the phone goes on, with the shop" "$(state filter_first)$(state phase) $(cat "$W/installed")" "restarting the shop itself"
is "an older shop manages nothing" "$(cat "$W/owner" 2> /dev/null)$(grep -c 'set-device-owner' "$W/calls")" 0
echo '  a.shop/.Dpm filter 1' > "$W/version"; ed boot
is "one that brought itself up to date does" "$(cat "$W/owner") $(grep -o 'a.shop/.Guard' "$W/set/enabled_accessibility_services")" "a.shop/.Dpm a.shop/.Guard"
rm -f "$W/owner"; ed boot; is "but only once: what its maker let go stays free" "$(ls "$W" | grep -cx owner)" 0
rm -f "$W/sys/f25/managed"; owner "echo \"Can't set package a.shop as device owner.\""; : > "$W/calls"; ed boot
is "when Android refuses, it is told to count the accounts" "$(ls "$W" | grep -cx owner) $(grep -c 'app_process .*Owner accounts' "$W/calls")" "0 1"
owner "$takes"; ed late; is "some minutes later it tries again" "$(cat "$W/owner") $(cat "$W/sys/f25/managed")" "a.shop/.Dpm 2"
rm -f "$W/owner" "$W/sys/f25/managed"; ed boot; is "and so does the next start" "$(cat "$W/owner")" a.shop/.Dpm
rm -f "$W/owner" "$W/sys/f25/managed"; echo RUNNING_LOCKED > "$W/locked"; : > "$W/calls"; ed boot
is "a phone with a code on its screen starts without a manager" "$(ls "$W" | grep -cx owner) $(grep -c 'set-device-owner' "$W/calls")" "0 0"
rm -f "$W/locked"; ed managers; is "and gets it when the code was typed" "$(cat "$W/owner")" a.shop/.Dpm
rm -f "$W/owner" "$W/sys/f25/managed"; owner "[ -f \"\$UNIT/ready\" ] || { : > \"\$UNIT/ready\"; echo 'java.lang.IllegalStateException: not now'; exit 1; }; $takes"; ed boot
is "a phone that is not ready for it yet is asked again at once" "$(cat "$W/owner")" a.shop/.Dpm; rm -f "$W/ready"; owner "$takes"
echo a.shop/.Dpm > "$W/owner"; code $MENU; ed filter-get; ask act=choose want=5
is "from the shop to the filter" "$(edition) $(cat "$W/owner") $(cat "$W/removed" 2> /dev/null) $(ls "$W" | grep -cx free)$(left)" "5 a.filter/.Admin a.shop 00"
ed boot; code $MENU; ask act=choose want=6 dealer=77
is "without the shop's file the filter stays" "$(edition) $(state phase) $(state why) $(cat "$W/owner")" "5 filter_failed no_file a.filter/.Admin"
ed filter-get store; ask act=choose want=6 dealer=77
is "and from the filter to the shop" "$(edition) $(cat "$W/owner") $(cat "$W/removed" 2> /dev/null) $(state dealer)" "6 a.shop/.Dpm a.filter 77"
# the seller put the shop in with the program: no internet, and it is not installed before the app looked who signed it
printf 'the newer shop' > "$W/N.apk"; python3 "$HERE/scripts/pack_apps.py" "$W/pack" "6:a.shop:$W/N.apk"
: > "$W/calls"; F25ED_PACK=$W/pack ed boot; is "the pack does not install the shop by itself" "$(grep -c 'pm install' "$W/calls")" 0
mv "$W/web/S.apk" "$W/web/away"; F25ED_PACK=$W/pack ed filter-get store; mv "$W/web/away" "$W/web/S.apk"
is "the shop comes from the pack, without internet" "$(step step) $(cat "$W/app/filter.apk")" "ready the newer shop"
printf 'package:a.b\n' > "$W/set/seen"; printf 'package:a.lost\n' > "$W/set/unseen"; : > "$W/calls"
code $MENU; ask act=choose want=2 store=1 no_wifi=1; is "it is no block that can be chosen by itself" "$(edition) $(state store) $(state no_wifi)" "2  1"
is "an app that is hidden and in no list comes back, the others are left alone" "$(grep -c 'pm unhide --user 0 a.lost$' "$W/calls") $(grep -c 'hide --user 0 a.b$' "$W/calls")" "1 0"
is "and another edition has no page without a payment" "$(ls "$W" | grep -cx free)" 0
: > "$W/calls"; ed boot; ed boot
is "it is looked for again after the restart, as long as it is hidden" "$(grep -c 'pm unhide --user 0 a.lost$' "$W/calls") $(grep -c 'hide --user 0 a.b$' "$W/calls") $(cat "$W/sys/f25/look")" "2 0 3"
echo package:a.gone > "$W/set/unseen"; code $MENU; ask act=choose want=6 dealer=77; : > "$W/calls"; ed boot
is "what KosherPlay hides stays hidden, now that it manages the phone" "$(grep -c 'pm unhide' "$W/calls") $(ls "$W/sys/f25" | grep -cx look)" "0 0"
printf 'com.android.vending no_play\ncom.android.chrome store\ncom.google.android.youtube no_youtube\n' >> "$W/sys/f25/hidden"; echo > "$W/sys/f25/managed"; : > "$W/calls"; ed boot
is "until update 27 this edition hid Google's store and the browsers: they come back" "$(grep 'pm unhide' "$W/calls" | sed 's/.* //' | sort | tr '\n' ' ')$(grep -cv ' locked$' "$W/sys/f25/hidden")" "com.android.chrome com.android.vending com.google.android.youtube 0"
is "and it gets the rest of what its maker gives it, once" "$(grep -c 'appops set --user 0 a.shop POST_NOTIFICATION allow' "$W/calls")$(: > "$W/calls"; ed boot; grep -c 'appops set --user 0 a.shop' "$W/calls")" 10
rm -f "$W/set/seen" "$W/set/unseen"
code $MENU; ask act=choose want=6; is "without a number there is none" "$(edition) $(state dealer)" "6 "
cp "$W/cmd.was" "$W/bin/cmd"

# the apps that the seller put in: installed in the editions they are for, again after a factory reset, and never lost by an update
cat > "$W/bin/pm" <<'E'
#!/bin/sh
echo "pm $*" >> "$UNIT/calls"; mkdir -p "$UNIT/apps"
case "$1" in
    install-create) echo "Success: created install session [77]" ;;
    install-write) for p in "$@"; do :; done; cat >> "$UNIT/session" ;;
    install-commit) x=$(cat "$UNIT/session"); rm -f "$UNIT/session"; echo "$x" > "$UNIT/apps/${x%%:*}"; echo Success ;;
    uninstall) rm -f "$UNIT/apps/$4" ;;
    path) [ "$2" = --user ] || exit 0; [ "$4" = com.mobisystems.office ] && echo "package:$UNIT/mobi/base.apk"; [ -f "$UNIT/apps/$4" ] ;;
esac
E
apps_are() { (cd "$W/apps" 2> /dev/null && cat * 2> /dev/null | tr '\n' ' '); }
wipe() { rm -rf "${W:?}/apps" "${W:?}/sys" "${W:?}/app" "${W:?}/calls"; mkdir -p "$W/sys" "$W/app"; started "$1"; }
printf 'a.notes:1 ' > "$W/base.apk"; printf 'b' > "$W/config.apk"; printf 'an.office:1' > "$W/office.apk"
python3 "$HERE/scripts/pack_apps.py" "$W/pack" "34:a.notes:$W/base.apk,$W/config.apk" "3:an.office:$W/office.apk" > /dev/null; export F25ED_PACK=$W/pack
new; wipe 1; ed early; ed boot
is "no edition, no apps of the seller" "$(apps_are)" ""
ask act=choose want=4
is "a kosher phone gets what is for it, in all its parts" "$(apps_are)" "a.notes:1 b "
is "and shows it" "$(cat "$W/sys/f25/allowed")" a.notes
rm -f "${W:?}/calls"; ed boot
is "it is installed once" "$(grep -c install-create "$W/calls")" 0
printf 'a.player:1 ' > "$W/player.apk"; cp "$W/pack" "$W/pack.was"
python3 "$HERE/scripts/pack_apps.py" "$W/pack" "34:a.notes:$W/base.apk,$W/config.apk" "3a:a.player:$W/player.apk" "3:an.office:$W/office.apk" > /dev/null
ed boot; is "no player where it was not asked for" "$(apps_are)$(state music)" "a.notes:1 b 1"
code $MENU; ask act=choose want=4 player=1; is "the player of the seller, where it was" "$(apps_are)$(tr '\n' ' ' < "$W/sys/f25/allowed")" "a.notes:1 b a.player:1  a.notes a.player "
code $MENU; ask act=choose want=4; is "and it goes with the choice" "$(apps_are)$(tr '\n' ' ' < "$W/sys/f25/allowed")" "a.notes:1 b a.notes "
code $MENU; ask act=choose want=3; is "the one with a camera has it always" "$(apps_are)" "a.notes:1 b a.player:1  an.office:1 "
code $MENU; ask act=choose want=4; mv "$W/pack.was" "$W/pack"
wipe 2; ed early; ed boot
is "after a factory reset it is there again" "$(edition) $(apps_are)" "4 a.notes:1 b "
code $MENU; ask act=choose want=3
is "the one with a player gets the office too" "$(apps_are)$(tr '\n' ' ' < "$W/sys/f25/allowed")" "a.notes:1 b an.office:1 a.notes an.office "
code $MENU; ask act=choose want=4
is "and loses it when it becomes a kosher one" "$(apps_are)$(tr '\n' ' ' < "$W/sys/f25/allowed")" "a.notes:1 b a.notes "
printf 'a.notes:2 ' > "$W/base.apk"; python3 "$HERE/scripts/pack_apps.py" "$W/pack" "34:a.notes:$W/base.apk" > /dev/null; ed boot
is "a newer file is installed over it" "$(apps_are) $(grep -c 'pm uninstall --user 0 a.notes' "$W/calls")" "a.notes:2   0"
python3 "$HERE/scripts/pack_apps.py" "$W/pack" "3:an.office:$W/office.apk" > /dev/null; ed boot; rm -f "$W/pack"; ed boot
is "what left the pack stays on the phone" "$(apps_are)$(cat "$W/sys/f25/allowed")" "a.notes:2  a.notes"

# the office app, whose tour and templates show people (a stand-in with the same files inside)
mobi() {      # NUMBER TOUR TEMPLATES
    rm -rf "${W:?}/mobi"; mkdir -p "$W/mobi"; python3 - "$W/mobi/base.apk" "$@" <<'E'
import io, json, sys, zipfile
out, number, tour, count = sys.argv[1:]
one = {'type': 'vc', 'parameter': [{'key': 'collection', 'value': json.dumps({tour: 'true'}, separators=(',', ':'))}]}
inner = io.BytesIO()
with zipfile.ZipFile(inner, 'w', zipfile.ZIP_DEFLATED) as z: z.writestr('GTM-AB1.json', json.dumps({'variable': [one, one]}))
with zipfile.ZipFile(out, 'w') as z:
    z.writestr('assets/GTM-AB1-%s.zip' % number, inner.getvalue())
    for i in range(int(count)): z.writestr('assets/doc/A name (%d).%s' % (i, 'docx' if i == 4 else 'dotx'), b'x')
    z.writestr('assets/doc/a.png', b'x')
E
}
switches() { (cd "$F25ED_DATA/com.mobisystems.office/no_backup/configManager" 2> /dev/null && for f in *.json; do [ -f "$f" ] && echo "$f $(grep -o 'OnboardingEnabled[^,}]*' "$f" | tr -d '\\"' | tr '\n' ' ')"; done); }
templates() { grep -o 'overlay [a-z]* --user 0 org.f25.fix.officetemplates' "$W/calls" | tail -1 | cut -d' ' -f2; }
export F25ED_DATA=$W/data; mkdir -p "$W/data/com.mobisystems.office"; printf 'com.mobisystems.office:1' > "$W/office.apk"
python3 "$HERE/scripts/pack_apps.py" "$W/pack" "3:com.mobisystems.office:$W/office.apk" > /dev/null
mobi 1483 OnboardingEnabled 12; wipe 4; ed early; ed boot
is "without the office nothing is written for it" "$(switches)$(templates)" disable
code $MENU; ask act=choose want=3
is "the office opens without its tour, and without the templates that show people" "$(switches) $(templates)" "GTM-AB1-1484.json OnboardingEnabled:false OnboardingEnabled:false  enable"
rm -rf "${W:?}/data/com.mobisystems.office/no_backup"; ask act=cleared
is "also after somebody emptied it" "$(switches)" "GTM-AB1-1484.json OnboardingEnabled:false OnboardingEnabled:false "
mobi 1490 Another 13; rm -rf "${W:?}/data/com.mobisystems.office/no_backup"; ed boot
is "another version, which is built differently, is left as it is" "$(switches) $(templates)" " disable"
head -c 20000 /dev/urandom > "$W/pack"; wipe 3; ed early; ed boot
is "a pack that is none is left alone" "$(edition) $(apps_are)" "3 "
exit $bad
