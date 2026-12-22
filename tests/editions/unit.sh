#!/bin/bash
# What f25ed.sh decides at a start, and its codes, without a phone: Android's own shell (mksh) and stand-ins for its commands.
# usage: unit.sh [shell]
SH=${1:-mksh}; ED=$(cd "$(dirname "$0")/../.." && pwd)/f25/system/bin/f25ed.sh
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT; mkdir "$W/bin"
for c in pm am cmd settings svc log dpm iptables ip6tables chown chcon getprop reboot; do printf '#!/bin/sh\necho "%s $*" >> "%s/calls"\nexit 0\n' $c "$W" > "$W/bin/$c"; done
chmod +x "$W/bin/"*; export PATH=$W/bin:$PATH F25ED_STAY=1
bad=0
new() { rm -rf "$W/sys" "$W/keep" "$W/app" "$W/calls"; mkdir -p "$W/sys" "$W/keep" "$W/app"; export F25ED_SYS=$W/sys F25ED_KEEP=$W/keep/f25 F25ED_DIR=$W/app F25ED_FILTER=$W/filter; }
ed() { $SH "$ED" "$@" 2> /dev/null; }
is() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1: \"$2\" instead of \"$3\""; bad=1; fi; }
edition() { ed show | sed -n 's/^edition //p'; }
ask() { printf '%s\n' "$@" > "$W/app/edition.req"; ed request; }
state() { grep -m1 "^$1=" "$W/app/edition" | cut -d= -f2; }

new; touch "$W/sys/packages.xml"; ed early; ed boot
is "a phone in use is left alone" "$(edition)$(ls "$W/sys/f25" | grep fresh)" 0
is "and nothing is restricted" "$(grep -c "set-user-restriction\|pm hide" "$W/calls")" 0
ask act=choose want=4 new_menu=45678 new_dev=98765
is "it cannot be locked without the code" "$(edition) $(state phase)" "0 refused"
is "nothing was kept for after a reset" "$(ls "$W/keep")" ""

new; ed early; ed boot
is "a new phone asks" "$(state fresh)" 1
ask act=choose want=4
is "not without codes" "$(state phase)" need_code
ask act=choose want=4 new_menu=45678 new_dev=98765
is "kosher" "$(edition) $(ls "$W/sys/f25" | grep fresh)" "4 "
is "the codes are not written anywhere" "$(grep -rlE "45678|98765" "$W/sys" "$W/keep" "$W/app" | wc -l)" 0
ask act=choose want=1
is "no other choice without the code" "$(edition) $(state phase)" "4 refused"
ask act=dial code=11111; is "a wrong code" "$(state phase)" refused
ask act=dial code=98765; is "the developer code opens" "$(state dev)" 1
ask act=dial code=98765; is "and closes" "$(state dev)" ""
ask act=dial code=45678; is "the menu code" "$(state phase)" open
ask act=choose want=2 no_wifi=1 no_sms=1
is "made to measure, by the code" "$(edition) $(state no_wifi)$(state no_sms)$(state no_camera)" "2 11"
is "Wi-Fi stays off, the rest that was off is on again" "$(tr '\n' ' ' < "$W/sys/f25/off")$(grep -c 'svc data enable\|sensor_privacy disable' "$W/calls")" "wifi 2"
ask act=dial code=45678; ask act=choose want=1
is "a regular phone gets its Wi-Fi back" "$(edition) $(cat "$W/sys/f25/off")$(grep -c 'set-wifi-enabled enabled' "$W/calls")" "1 1"
ed boot; ed boot
is "and nobody turns it on again later" "$(grep -c 'set-wifi-enabled enabled\|svc data enable' "$W/calls")" 2
ask act=dial code=45678; ask act=choose want=2 no_wifi=1 no_sms=1

rm -rf "$W/sys" "$W/app"; mkdir "$W/sys" "$W/app"; ed early; ed boot       # a factory reset
is "after a factory reset the same phone" "$(edition) $(state no_wifi)$(state fresh)" "2 1"
ask act=dial code=45678; is "with the same code" "$(state phase)" open
rm -rf "$W/sys" "$W/app"; mkdir "$W/sys" "$W/app"; sed -i '/^end=/d' "$W/keep/f25/edition"; ed early; ed boot
is "a damaged record is not used" "$(state fresh)" 1

# the app says what a kosher phone blocks, so it has to be what is really blocked
J=$(dirname "$ED")/../../app/src/org/f25/settings/EditionActivity.java
for n in 3 4; do
    is "the app and the engine agree on edition $n" "$(sed -n "s/.*PRESET_$n = \"\(.*\)\";/\1/p" "$J")" "$(sed -n "s/^ *$n) echo \"\(no_net .*\)\" ;;/\1/p" "$ED")"
done
for i in $(sed -n '/^ITEMS=/,/"$/p' "$ED" | tr -d '"' | sed 's/ITEMS=//'); do grep -q "\"$i\"" "$J" || { echo "FAIL the page does not offer $i"; bad=1; }; done

# the filter: downloaded as its list says, installed as the manager or not at all
mkdir "$W/web"; printf 'the real thing' > "$W/web/F.apk"
list() { printf '{ "files": [ { "name": "X.apk", "size": 5, "sha256": "%064d" },\n { "name": "F.apk", "abis": [ "a" ], "size": 14, "sha256": "%s" } ] }' 0 "$1" > "$W/web/F.json"; }
printf 'url=file://%s\nlist=F.json\nfile=F.apk\npackage=a.filter\nadmin=a.filter/.Admin\nready=a.filter/.Ready\nopen=a.filter/.Main\n' "$W/web" > "$W/filter"
owner() { printf '#!/bin/sh\necho "dpm $*" >> "%s/calls"\ncase "$1" in list-owners) cat "%s/owner" 2> /dev/null ;; set-device-owner) %s ;; esac\n' "$W" "$W" "$1" > "$W/bin/dpm"; }
printf '#!/bin/sh\necho "pm $*" >> "%s/calls"\n[ "$1" = install ] && { cat > "%s/installed"; echo Success; }\nexit 0\n' "$W" "$W" > "$W/bin/pm"
step() { grep -m1 "^$1=" "$W/app/filter" | cut -d= -f2; }
new; ed early; ed boot; list "$(sha256sum < "$W/web/F.apk" | cut -c1-64)"; owner "echo 'a.filter/.Admin' > '$W/owner'"
ed filter-get
is "the filter is downloaded" "$(step step) $(cat "$W/app/filter.apk")" "ready the real thing"
ask act=choose want=5 new_menu=45678 new_dev=98765
is "a filtered phone" "$(edition) $(state filter) $(cat "$W/installed")" "5 1 the real thing"
is "its manager was set and told" "$(grep -c 'dpm set-device-owner --user 0 a.filter/.Admin\|ADMIN_POLICY_COMPLIANCE' "$W/calls")" 2
ask act=dial code=45678; ask act=choose want=1
is "the filter does not go by another choice" "$(edition) $(state phase)" "5 filter_on"
rm -rf "${W:?}/sys" "${W:?}/app" "${W:?}/owner"; mkdir "$W/sys" "$W/app"; ed early; ed boot
is "after a factory reset the filter comes first" "$(edition) $(state filter_first)" "5 1"
is "and nothing else has the internet" "$(grep -c 'iptables -w -A f25net -m owner --uid-owner 10000-999999999 -j REJECT' "$W/calls")" 1
ed filter-get; ask act=filter_again
is "then the phone goes on" "$(state filter_first)$(state phase) $(cat "$W/owner")" "restarting a.filter/.Admin"
new; rm -f "${W:?}/owner"; ed early; ed boot; owner "echo 'there are already some accounts on the device'"; ed filter-get
ask act=choose want=5 new_menu=45678 new_dev=98765
is "with accounts there is no manager and nothing changes" "$(state fresh) $(state phase) $(state why)" "1 filter_failed accounts"
list "$(printf '%064d' 1)"; ed filter-get
is "a damaged file is thrown away" "$(step step) $(step why) $(ls "$W/sys/f25" | grep -c apk)" "error sum 0"
exit $bad
