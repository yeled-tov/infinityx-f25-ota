#!/system/bin/sh
# f25ed - the edition of the phone, for phones that are sold: an open one, one with an internet filter that manages it, one
# that blocks what the seller chose, a kosher one with a camera and a player, a kosher one. Runs as root (see f25d.rc), so the phone needs no Magisk and its
# owner gets no root: the blocks are Android's own user restrictions, hidden apps, and a firewall for the apps.
#
#   f25ed.sh early        early in every boot: a phone that starts for the first time gets the choice of an edition
#   f25ed.sh boot         when the phone is up: put everything in force again
#   f25ed.sh request      the app wrote a request (edition.req in its folder)
#   f25ed.sh show         what is in force (root shell)
#
# A phone that was already in use when this came to it (an update) is edition 0: nothing about it changes.
# The state is kept twice: in /data, and in a small partition that a factory reset does not erase - so a reset does not
# open a blocked phone.

PKG=org.f25.settings
DIR=${F25ED_DIR:-/data/user_de/0/$PKG/files}
SYS=${F25ED_SYS:-/data/system}
OWN=$SYS/f25
KEEP=${F25ED_KEEP:-/mnt/vendor/nvcfg/f25}
CODES=/system/etc/f25-codes                  # "menu=..." and "dev=..." that open every phone, if the builder set them
FILTER=${F25ED_FILTER:-/system/etc/f25-filter}   # which filter: where it is downloaded, its package, who signs it
HOME_PAGE=$PKG/.EditionHome
ST=$OWN/edition
umask 077

say() { echo "f25ed: $*" > /dev/kmsg 2> /dev/null; log -t f25ed "$*" 2> /dev/null; }

# every block, by its name in the app and here. The order is the order on the screen.
ITEMS="filter no_net no_wifi no_data no_roaming no_hotspot no_bluetooth no_vpn no_play no_apk no_install no_uninstall no_gms no_browser
no_youtube no_search no_sms no_camera no_gallery no_recorder no_files no_usb no_accounts no_location no_time no_reset"

preset() {
    case "$1" in
        3) echo "no_net no_wifi no_data no_hotspot no_vpn no_play no_apk no_install no_gms no_browser no_accounts no_uninstall no_reset" ;;
        4) echo "no_net no_wifi no_data no_hotspot no_vpn no_play no_apk no_install no_gms no_browser no_sms no_camera no_gallery no_recorder no_files no_usb no_accounts no_uninstall no_reset" ;;
        5) echo "filter" ;;
    esac
}

# ---------- the state ----------
val() {
    [ -f "${2:-$ST}" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$1="*) echo "${l#*=}"; return 0 ;; esac; done < "${2:-$ST}"
}
valid() { case "$(val edition "$1")" in [0-5]) [ -n "$(val end "$1")" ] ;; *) false ;; esac; }
edition() { e=$(val edition); echo "${e:-0}"; }
blocked() {
    case "$(edition)" in
        0|1) return 1 ;;
        2) [ "$(val "$1")" = 1 ] ;;
        *) case " $(preset "$(edition)") " in *" $1 "*) true ;; *) false ;; esac ;;
    esac
}
strict() { case "$(edition)" in 3|4) true ;; *) false ;; esac; }

# save FILE: this becomes the state, in both places
save() {
    chmod 600 "$1"; sync "$1"
    mkdir -p "$OWN"
    cp "$1" "$ST.new" && mv -f "$ST.new" "$ST"
    if [ "$(edition)" != 0 ] && mkdir -p "$KEEP" 2> /dev/null; then
        cp "$1" "$KEEP/edition.new" && sync "$KEEP/edition.new" && mv -f "$KEEP/edition.new" "$KEEP/edition"
    fi
    sync
}
put() { { grep -v -e "^$1=" -e '^end=' "$ST"; echo "$1=$2"; echo "end=1"; } > "$OWN/w"; save "$OWN/w"; rm -f "$OWN/w"; }

# ---------- codes ----------
# (function names: Android's shell has aliases of its own, among them r, hash, type, stop; scripts/check_sh.sh looks)
digest() { printf '%s:%s' "$1" "$2" | sha256sum | cut -c1-64; }
digits() { case "$1" in ''|*[!0-9]*) false ;; *) [ ${#1} -ge 4 ] && [ ${#1} -le 12 ] ;; esac; }
# is CODE the one called NAME (menu, dev)?
code_is() {
    digits "$1" || return 1
    s=$(val salt)
    [ -n "$s" ] && [ -n "$(val "$2")" ] && [ "$(digest "$s" "$1")" = "$(val "$2")" ] && return 0
    s=$(val salt "$CODES")
    [ -n "$s" ] && [ -n "$(val "$2" "$CODES")" ] && [ "$(digest "$s" "$1")" = "$(val "$2" "$CODES")" ]
}
has_code() { [ -n "$(val "$1")" ] || [ -n "$(val "$1" "$CODES")" ]; }

# ---------- blocking ----------
restrict() { pm set-user-restriction --user 0 "$1" "$2" > /dev/null 2>&1 || say "restriction $1 is not known here"; }
# rule RESTRICTION ITEM...: on if any of the items is blocked
rule() {
    n=$1; shift; v=0
    for i in "$@"; do blocked "$i" && v=1; done
    restrict "$n" $v
}

restrictions() {
    rule no_config_wifi no_wifi no_net
    rule no_change_wifi_state no_wifi no_net
    rule no_add_wifi_config no_wifi no_net
    rule no_wifi_direct no_wifi no_net
    rule no_config_mobile_networks no_data no_net
    rule no_data_roaming no_roaming no_data no_net
    rule no_config_tethering no_hotspot no_net
    rule no_wifi_tethering no_hotspot no_net
    rule no_bluetooth no_bluetooth
    rule no_config_vpn no_vpn no_net
    rule no_install_unknown_sources no_apk no_install
    rule no_install_unknown_sources_globally no_apk no_install
    rule no_install_apps no_install
    rule no_uninstall_apps no_uninstall
    rule no_sms no_sms
    rule no_usb_file_transfer no_usb
    rule no_physical_media no_usb
    rule no_modify_accounts no_accounts
    rule no_share_location no_location
    rule no_config_location no_location
    rule no_config_date_time no_time
    rule no_factory_reset no_reset
    rule no_camera no_camera
    # in every blocked phone: no second user and no safe mode to go around the blocks
    v=0; [ "$(edition)" -ge 2 ] && v=1
    restrict no_add_user $v; restrict no_user_switch $v; restrict no_safe_boot $v
    dev_apply
}

# the developer options: closed in every edition, until the code for them is dialled
dev_apply() {
    [ "$(edition)" = 0 ] && return
    if [ "$(val dev_open)" = 1 ]; then
        restrict no_debugging_features 0
        settings put global development_settings_enabled 1
    else
        settings put global development_settings_enabled 0
        settings put global adb_enabled 0
        settings put global adb_wifi_enabled 0
        restrict no_debugging_features 1
    fi
}

# not com.google.android.gsf: it only holds settings, and apps that look for them crash without it. The search in the
# settings crashes without the services, and the translation of the screen reads it with them: both go too
GOOGLE="com.google.android.gms com.android.vending com.google.android.googlequicksearchbox
com.google.android.gms.location.history com.google.android.partnersetup com.google.android.setupwizard
com.google.android.pixel.setupwizard com.google.android.apps.setupwizard.searchselector com.google.android.apps.restore
com.google.android.configupdater com.google.android.apps.turbo com.google.android.apps.wellbeing
com.google.android.apps.work.clouddpc com.google.android.projection.gearhead com.google.android.as com.google.android.as.oss
com.google.android.settings.intelligence org.f25.translate"
CAMERAS="org.lineageos.aperture com.google.android.apps.googlecamera.fishfood"
YOUTUBE="com.google.android.youtube com.google.android.apps.youtube.music com.google.android.apps.youtube.kids"
SEARCH="com.google.android.googlequicksearchbox com.google.android.apps.bard com.google.android.apps.searchlite"
GALLERIES="org.lineageos.glimpse com.google.android.apps.photos com.android.gallery3d com.google.android.markup"
# what a kosher phone may show; everything else with an icon is hidden, whatever a later version of the system brings
KOSHER="com.android.dialer com.google.android.dialer com.android.contacts com.google.android.contacts com.android.deskclock
com.google.android.deskclock com.android.calculator2 com.google.android.calculator com.android.settings com.android.stk
com.android.launcher3 com.google.android.apps.nexuslauncher com.android.emergency $PKG"

icons() {
    cmd package query-activities --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER 2> /dev/null |
        grep / | sed 's#/.*##;s/ //g' | sort -u
}
browsers() {
    cmd package query-activities --brief --user 0 -a android.intent.action.VIEW -c android.intent.category.BROWSABLE \
        -d https://www.example.com 2> /dev/null | grep / | sed 's#/.*##;s/ //g' | sort -u
}

with() { cmd package query-activities --brief --user 0 "$@" 2> /dev/null | grep / | sed 's#/.*##;s/ //g' | sort -u; }
category() { with -a android.intent.action.MAIN -c "android.intent.category.$1"; }

# "app reason", one in a line
because() { w=$1; shift; for p in $*; do echo "$p $w"; done; }
to_hide() {
    blocked no_gms && because no_gms $GOOGLE
    blocked no_play && because no_play com.android.vending
    blocked no_browser && because no_browser com.android.chrome $(browsers)
    blocked no_net && because no_net com.android.chrome $(browsers)
    blocked no_youtube && because no_youtube $YOUTUBE
    blocked no_search && because no_search $SEARCH
    blocked no_camera && because no_camera $CAMERAS $(with -a android.media.action.IMAGE_CAPTURE)
    blocked no_gallery && because no_gallery $GALLERIES $(category APP_GALLERY)
    blocked no_recorder && because no_recorder org.lineageos.recorder $(with -a android.provider.MediaStore.RECORD_SOUND)
    blocked no_files && because no_files com.android.documentsui com.google.android.documentsui
    blocked no_sms && because no_sms com.android.messaging com.google.android.apps.messaging $(category APP_MESSAGING)
    strict || return
    ok="$KOSHER"
    blocked no_camera || ok="$ok $CAMERAS com.android.camera2"
    blocked no_gallery || ok="$ok $GALLERIES"
    blocked no_recorder || ok="$ok org.lineageos.recorder"
    blocked no_files || ok="$ok com.android.documentsui com.google.android.documentsui"
    blocked no_sms || ok="$ok com.android.messaging com.google.android.apps.messaging"
    ok=" $(echo $ok) "
    for p in $(icons); do case "$ok" in *" $p "*) ;; *) echo "$p strict" ;; esac; done
}
holds() { if [ "$1" = strict ]; then strict; else blocked "$1"; fi; }

# apps [new]: hides and shows. "new" = another edition was chosen, so everything is looked at afresh; otherwise what was
# hidden and is therefore not found any more stays hidden while its reason holds.
apps() {
    H=$OWN/hidden; [ -f "$H" ] || : > "$H"
    if [ "$1" != new ] && [ -f "$OWN/rescued" ]; then : > "$H"; say "no app is hidden, see guard"; return; fi
    if [ "$1" = new ]; then
        rm -f "$OWN/rescued"
        while read -r p w; do pm unhide --user 0 "$p" < /dev/null > /dev/null 2>&1; done < "$H"
        : > "$H"
    fi
    { to_hide; while read -r p w; do holds "$w" && echo "$p $w"; done < "$H"; } | sort -u > "$H.new"
    while read -r p w; do grep -q "^$p " "$H.new" || pm unhide --user 0 "$p" < /dev/null > /dev/null 2>&1; done < "$H"
    : > "$H.now"
    while read -r p w; do
        # without these the phone does not start, or cannot be used
        case "$p" in android|com.android.systemui|com.android.phone|com.android.settings|com.android.launcher3|*.packageinstaller|*.permissioncontroller|$PKG) continue ;; esac
        if ! grep -q "^$p " "$H.now"; then
            grep -q "^$p " "$H" || pm path "$p" < /dev/null > /dev/null 2>&1 || continue          # not on this phone
            pm hide --user 0 "$p" < /dev/null > /dev/null 2>&1
        fi
        echo "$p $w" >> "$H.now"
    done < "$H.new"
    mv -f "$H.now" "$H"; rm -f "$H.new"
}

# apps (uid 10000 and up) get no network at all, or none over Wi-Fi / the mobile network. Calls over the network (VoLTE)
# belong to the system and go on. The chain oem_out is the place Android keeps for the maker of the phone.
firewall() {
    for t in iptables ip6tables; do
        $t -w -N f25net 2> /dev/null
        $t -w -F f25net 2> /dev/null || { say "no $t"; continue; }
        parent=oem_out; $t -w -L oem_out -n > /dev/null 2>&1 || parent=OUTPUT
        $t -w -C $parent -j f25net 2> /dev/null || $t -w -I $parent -j f25net
        apps="-m owner --uid-owner 10000-999999999"
        $t -w -A f25net -o lo -j RETURN
        { blocked no_net || [ -f "$OWN/filter_first" ]; } && $t -w -A f25net $apps -j REJECT
        blocked no_wifi && $t -w -A f25net -o wlan+ $apps -j REJECT
        blocked no_data && $t -w -A f25net -o ccmni+ $apps -j REJECT
        blocked no_data && $t -w -A f25net -o rmnet+ $apps -j REJECT
    done
}

# our own player, for phones where none can be installed (the system has none)
player() {
    w=disable; { blocked no_play || blocked no_install; } && [ "$(edition)" != 4 ] && w=enable
    # both: since Android 13 the one for all the files shows no music without the one for music
    [ $w = enable ] && for x in READ_EXTERNAL_STORAGE READ_MEDIA_AUDIO; do
        pm grant --user 0 $PKG android.permission.$x > /dev/null 2>&1 || say "$x was not granted"
    done
    pm $w --user 0 $PKG/.PlayerActivity > /dev/null 2>&1
}

# settings pages of the system's builder that reach deeper than the blocks
pages() {
    w=enable; [ "$(edition)" -ge 2 ] && w=disable
    for c in me.phh.treble.app/.TopLevelSettingsActivity com.android.frameworks.core.batterystatsviewer/.BatteryConsumerPickerActivity; do
        pm path "${c%%/*}" > /dev/null 2>&1 && pm $w --user 0 "$c" > /dev/null 2>&1
    done
}

# turn WHAT ON OFF ITEM...: off while one of the items is blocked; back on if it was this that turned it off
turn() {
    what=$1; on=$2; off=$3; shift 3
    for item in "$@"; do
        blocked "$item" || continue
        eval "$off" > /dev/null 2>&1
        grep -qx "$what" "$OWN/off" 2> /dev/null || echo "$what" >> "$OWN/off"
        return 0
    done
    grep -qx "$what" "$OWN/off" 2> /dev/null || return 0
    eval "$on" > /dev/null 2>&1
    grep -vx "$what" "$OWN/off" > "$OWN/off.new"; mv -f "$OWN/off.new" "$OWN/off"
}
# before the restrictions: with them on, Android refuses to switch these also to root
radios() {
    for item in no_change_wifi_state no_config_wifi no_config_mobile_networks no_bluetooth no_share_location no_config_location; do
        restrict $item 0
    done
    turn wifi 'cmd wifi set-wifi-enabled enabled || svc wifi enable' 'cmd wifi set-wifi-enabled disabled || svc wifi disable' no_wifi no_net
    turn data 'svc data enable' 'svc data disable' no_data no_net
    turn bluetooth 'cmd bluetooth_manager enable' 'cmd bluetooth_manager disable' no_bluetooth
    turn location 'cmd location set-location-enabled true --user 0' 'cmd location set-location-enabled false --user 0' no_location
    turn camera 'cmd sensor_privacy disable 0 camera' 'cmd sensor_privacy enable 0 camera' no_camera
}

# what the app may know: the edition, what is blocked, whether there is a code
tell() {
    [ -d "$DIR" ] || return 0
    {
        echo "edition=$(edition)"
        [ -f "$OWN/fresh" ] && echo "fresh=1"
        for i in $ITEMS; do blocked "$i" && echo "$i=1"; done
        has_code menu && echo "code=1"
        [ "$(val dev_open)" = 1 ] && echo "dev=1"
        [ -n "$1" ] && echo "phase=$1"
        [ -n "$2" ] && echo "why=$2"
        [ -f "$OWN/filter_first" ] && echo "filter_first=1"
        echo "t=$(date +%s)"
    } > "$DIR/.edition.tmp"
    chown "$(stat -c '%u:%g' "$DIR")" "$DIR/.edition.tmp"; chmod 600 "$DIR/.edition.tmp"
    chcon "$(stat -c '%C' "$DIR")" "$DIR/.edition.tmp" 2> /dev/null
    mv -f "$DIR/.edition.tmp" "$DIR/edition"
}

enforce() {
    [ "$(edition)" = 0 ] && return
    # opening first: the package manager refuses some changes while a restriction is on
    firewall
    restrict no_uninstall_apps 0; restrict no_install_apps 0
    apps $1
    player
    pages
    radios
    restrictions
    say "edition $(edition) is in force, $(cut -d" " -f1 "$OWN/hidden" | sort -u | grep -c .) apps hidden"
}

# ---------- the filter ----------
# An internet filter that manages the phone (Android's "device owner"): it cannot be removed or switched off. It is
# downloaded when it is chosen, so it is the newest one; the app looks who signed it before it says "choose". Android
# allows a manager only on a phone without accounts, which is what a phone at its first start is.
filter_on() { dpm list-owners 2> /dev/null | grep -q "$(val package "$FILTER")/"; }

# give NAME STDIN: a file of ours for the app
give() {
    [ -d "$DIR" ] || return 0
    cat > "$DIR/.$1.tmp"; chown "$(stat -c '%u:%g' "$DIR")" "$DIR/.$1.tmp"; chmod 600 "$DIR/.$1.tmp"
    chcon "$(stat -c '%C' "$DIR")" "$DIR/.$1.tmp" 2> /dev/null
    mv -f "$DIR/.$1.tmp" "$DIR/$1"
}
get_step() { printf 'step=%s\npct=%s\nwhy=%s\nt=%s\n' "$1" "${2:-0}" "$3" "$(date +%s)" | give filter; }

# waits for the internet, then downloads; the list at the same address tells the size and the hash of the file
filter_get() {
    me=$OWN/filter_get; echo "$$" > "$me"; mine() { [ "$(cat "$me" 2> /dev/null)" = "$$" ]; }
    url=$(val url "$FILTER"); name=$(val file "$FILTER"); list=$(val list "$FILTER"); f=$OWN/filter.apk
    get_step offline
    n=0
    until about=$(curl -fsSL --connect-timeout 8 --max-time 20 "$url/$list" 2> /dev/null) && [ -n "$about" ]; do
        mine || return; n=$((n + 1)); [ $n -gt 600 ] && { get_step error 0 net; return; }; sleep 2
    done
    about=$(printf '%s' "$about" | tr -d ' \t\r\n' | sed "s/.*\"name\":\"$name\"\([^}]*\)}.*/\1/")
    size=$(printf '%s' "$about" | sed -n 's/.*"size":\([0-9]*\).*/\1/p'); sum=$(printf '%s' "$about" | sed -n 's/.*"sha256":"\([0-9a-f]*\)".*/\1/p')
    if [ -z "$size" ] || [ ${#sum} != 64 ]; then say "filter: the list of its files is not understood"; get_step error 0 list; return; fi
    rm -f "$f"; get_step downloading 0
    curl -fL --retry 5 --retry-delay 3 --connect-timeout 30 -C - -s -o "$f" "$url/$name" & c=$!
    while kill -0 $c 2> /dev/null; do
        mine || { kill $c; rm -f "$f"; return; }
        sleep 1; have=$(stat -c %s "$f" 2> /dev/null); get_step downloading $((${have:-0} / 1024 * 100 / (size / 1024 + 1)))
    done
    if ! wait $c; then say "filter: the download failed"; rm -f "$f"; get_step error 0 net; return; fi
    if [ "$(sha256sum "$f" | cut -c1-64)" != "$sum" ]; then say "filter: the file is damaged"; rm -f "$f"; get_step error 0 sum; return; fi
    give filter.apk < "$f"; rm -f "$f"
    get_step ready 100
}

# installs the file the app looked at, and makes it the manager; WHY says what went wrong
filter_install() {
    p=$(val package "$FILTER"); admin=$(val admin "$FILTER"); f=$DIR/filter.apk; WHY=other
    filter_on && return 0
    for item in no_install_apps no_install_unknown_sources no_install_unknown_sources_globally; do restrict $item 0; done
    if [ -s "$f" ]; then
        out=$(pm install --user 0 -r -S "$(stat -c %s "$f")" < "$f" 2>&1); rm -f "$f"
        case "$out" in *Success*) ;; *) say "filter: $out"; return 1 ;; esac
    fi
    pm path "$p" > /dev/null 2>&1 || { WHY=no_file; return 1; }
    out=$(dpm set-device-owner --user 0 "$admin" 2>&1)
    if ! filter_on; then
        say "filter: $out"
        case "$out" in *account*) WHY=accounts ;; esac
        return 1
    fi
    # what the filter itself does after it was made the manager from a computer or with root
    pm grant --user 0 "$p" android.permission.WRITE_SECURE_SETTINGS > /dev/null 2>&1
    pm grant --user 0 "$p" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1
    page=$(val ready "$FILTER"); [ -n "$page" ] && am start --user 0 -a android.app.action.ADMIN_POLICY_COMPLIANCE -n "$page" > /dev/null 2>&1
    touch "$OWN/filter_open"
    say "the filter manages the phone"
}

# once, when the questions of the new phone are over: the filter's own page, where the customer signs in
filter_show() {
    [ -f "$OWN/filter_open" ] || return
    n=0
    until [ "$(settings get secure user_setup_complete)" = 1 ]; do n=$((n + 1)); [ $n -gt 1200 ] && return; sleep 3; done
    sleep 4; rm -f "$OWN/filter_open"
    am start --user 0 -n "$(val open "$FILTER")" > /dev/null 2>&1
}

# ---------- the first start ----------
WIZARDS="com.google.android.setupwizard com.google.android.pixel.setupwizard org.lineageos.setupwizard"
used_before() {
    for f in packages.xml packages.xml.reservecopy packages-backup.xml packages.list users/0/settings_global.xml users/0/settings_secure.xml; do
        [ -e "$SYS/$f" ] && return 0
    done
    return 1
}
packages_up() { n=0; until pm path android > /dev/null 2>&1; do sleep 0.3; n=$((n + 1)); [ $n -gt 600 ] && return 1; done; }

# If Android does not come up on a blocked phone, one of the hidden apps may be something it cannot start without (its
# system process then starts again and again). Then all hidden apps are shown again: without this file Android sees every
# app as it is by itself. All other blocks stay, and no app is hidden until an edition is chosen again.
guard() {
    [ "$(edition)" -ge 2 ] && [ ! -f "$OWN/rescued" ] || return
    n=0
    while [ "$(getprop sys.boot_completed)" != 1 ] && [ $n -lt 300 ]; do
        c=$(getprop sys.system_server.start_count)
        if [ "${c:-0}" -ge 4 ]; then
            touch "$OWN/rescued"
            rm -f /data/system/users/0/package-restrictions.xml /data/system/users/0/package-restrictions.xml.reservecopy \
                /data/system/users/0/package-restrictions-backup.xml
            sync; say "Android did not start: all hidden apps are shown again"
            return
        fi
        sleep 2; n=$((n + 1))
    done
}

early() {
    if [ -s "$ST" ]; then guard; return; fi
    mkdir -p "$OWN"
    if [ -f "$OWN/fresh" ]; then :                       # switched off before an edition was chosen
    elif used_before; then
        printf 'edition=0\nend=1\n' > "$OWN/w"; save "$OWN/w"; rm -f "$OWN/w"
        say "a phone in use: nothing is changed"; return
    elif valid "$KEEP/edition" && [ "$(val edition "$KEEP/edition")" != 0 ]; then
        cp "$KEEP/edition" "$ST"; touch "$OWN/reset"
        say "after a factory reset: edition $(edition) again"
        blocked filter && touch "$OWN/filter_first"      # the reset removed the filter: it comes before anything else
        packages_up || return
        if [ -f "$OWN/filter_first" ]; then wizard_off; pm enable --user 0 "$HOME_PAGE" > /dev/null 2>&1; elif strict; then wizard_off; fi
        return
    else
        touch "$OWN/fresh"; say "first start: an edition has to be chosen"
    fi
    packages_up || return
    wizard_off
    pm enable --user 0 "$HOME_PAGE" > /dev/null 2>&1
}
wizard_off() { for w in $WIZARDS; do pm path $w > /dev/null 2>&1 && pm disable-user --user 0 $w > /dev/null 2>&1; done; }
wizard_on() { for w in $WIZARDS; do pm enable --user 0 $w > /dev/null 2>&1; done; }

boot() {
    if [ -f "$OWN/fresh" ]; then
        tell
        # the choice is the home screen of this phone until it is made
        cmd package set-home-activity --user 0 "$HOME_PAGE" > /dev/null 2>&1
        am start --user 0 -n "$PKG/.EditionActivity" > /dev/null 2>&1
        return
    fi
    enforce
    if [ -f "$OWN/filter_first" ]; then
        tell
        cmd package set-home-activity --user 0 "$HOME_PAGE" > /dev/null 2>&1
        am start --user 0 -n "$PKG/.EditionActivity" > /dev/null 2>&1
        return
    fi
    if [ -f "$OWN/reset" ]; then strict && provisioned; rm -f "$OWN/reset"; fi
    tell
    filter_show &
}
provisioned() { settings put global device_provisioned 1; settings put secure user_setup_complete 1; }

# ---------- requests of the app ----------
request() {
    q=$OWN/req; mv -f "$DIR/edition.req" "$q" 2> /dev/null || return
    act=$(val act "$q"); code=$(val code "$q")
    case "$act" in
        dial)                                            # *#*#CODE#*#* in the dialer
            [ "$(edition)" = 0 ] && ! has_code menu && { rm -f "$q"; return; }
            if code_is "$code" menu; then
                date +%s > "$OWN/open"; tell open
                am start --user 0 -f 0x10008000 -n "$PKG/.EditionActivity" > /dev/null 2>&1
                say "the menu was opened with the code"
            elif code_is "$code" dev; then
                if [ "$(val dev_open)" = 1 ]; then put dev_open 0; else put dev_open 1; fi
                dev_apply; tell
                am broadcast --user 0 -f 0x20 -n "$PKG/.EditionReceiver" -a org.f25.settings.DEV_CHANGED \
                    --ez on "$([ "$(val dev_open)" = 1 ] && echo true || echo false)" > /dev/null 2>&1
                say "developer options: $(val dev_open)"
            fi ;;
        choose) choose "$q" ;;
        close) rm -f "$OWN/open"; tell ;;
        # only while a choice is open, or while a phone waits for its filter
        filter_get) { allowed || [ -f "$OWN/filter_first" ]; } && setsid sh "$0" filter-get > /dev/null 2>&1 < /dev/null & ;;
        filter_stop) rm -f "$OWN/filter_get" ;;
        filter_again)
            if [ -f "$OWN/filter_first" ]; then
                tell working
                if filter_install; then
                    rm -f "$OWN/filter_first" "$OWN/reset"
                    if blocked no_gms; then provisioned; else wizard_on; fi
                    pm disable --user 0 "$HOME_PAGE" > /dev/null 2>&1
                    restart
                else tell filter_failed "$WHY"; fi
            fi ;;
        wifi_scan)
            if allowed || [ -f "$OWN/filter_first" ]; then
                cmd wifi set-wifi-enabled enabled > /dev/null 2>&1
                for n in 1 2 3 4 5; do                       # a Wi-Fi that was just switched on takes a while
                    cmd wifi start-scan > /dev/null 2>&1; sleep 2
                    list=$(cmd wifi list-scan-results 2> /dev/null); case "$list" in *:*:*:*:*:*) break ;; esac
                done
                printf '%s\n' "$list" | give wifi
            fi ;;
        wifi_join)
            if allowed || [ -f "$OWN/filter_first" ]; then
                kind=$(val kind "$q"); ssid=$(val ssid "$q"); pass=$(val pass "$q"); rm -f "$q"
                case "$kind" in
                    open|owe) cmd wifi connect-network "$ssid" "$kind" > /dev/null 2>&1 ;;
                    wpa2|wpa3) cmd wifi connect-network "$ssid" "$kind" "$pass" > /dev/null 2>&1 ;;
                esac
                pass=
            fi ;;
    esac
    rm -f "$q"
}

# the menu may change something: on the first start, or for ten minutes after the code
allowed() {
    [ -f "$OWN/fresh" ] && return 0
    at=$(cat "$OWN/open" 2> /dev/null); now=$(date +%s)
    [ -n "$at" ] && [ "$now" -ge "$at" ] && [ $((now - at)) -lt 600 ]
}

choose() {
    allowed || { say "refused: the menu is not open"; tell refused; return; }
    e=$(val want "$1"); case "$e" in [1-5]) ;; *) tell refused; return ;; esac
    w=$OWN/w; new=$(val new_menu "$1"); ndev=$(val new_dev "$1")
    if ! digits "$new" && ! has_code menu; then tell need_code; return; fi
    s=$(val salt); [ -n "$s" ] || s=$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')
    {
        echo "edition=$e"; echo "salt=$s"
        if digits "$new"; then echo "menu=$(digest "$s" "$new")"; elif [ -n "$(val menu)" ]; then echo "menu=$(val menu)"; fi
        if digits "$ndev"; then echo "dev=$(digest "$s" "$ndev")"; elif [ -n "$(val dev)" ]; then echo "dev=$(val dev)"; fi
        if [ "$e" = 2 ]; then for i in $ITEMS; do [ "$(val "$i" "$1")" = 1 ] && echo "$i=1"; done; fi
        echo "end=1"
    } > "$w"
    # the filter first: if it cannot be installed, or is there and would have to go, nothing changes
    if [ "$e" = 5 ] || grep -q '^filter=1$' "$w"; then
        tell working
        if ! filter_install; then rm -f "$w"; tell filter_failed "$WHY"; return; fi
    elif [ -s "$FILTER" ] && filter_on; then rm -f "$w"; tell filter_on; return
    fi
    first=0; [ -f "$OWN/fresh" ] && first=1
    save "$w"; rm -f "$w" "$OWN/open"
    if ! valid "$ST"; then say "the state could not be saved"; tell failed; return; fi
    tell working
    say "edition $e was chosen"
    enforce new
    [ -f "$OWN/filter_first" ] && { first=1; rm -f "$OWN/filter_first" "$OWN/reset"; }
    if [ $first = 1 ]; then
        # the usual questions of a new phone follow, unless their app is blocked
        if strict || blocked no_gms; then provisioned; else wizard_on; fi
        pm disable --user 0 "$HOME_PAGE" > /dev/null 2>&1
        rm -f "$OWN/fresh"
    fi
    restart
}
restart() {
    tell restarting
    sync; sleep 3
    [ -n "$F25ED_STAY" ] || svc power reboot || reboot
}

case "$1" in
    early) early ;;
    boot) boot ;;
    request) request ;;
    filter-get) filter_get ;;
    show) echo "edition $(edition)"; for i in $ITEMS; do blocked "$i" && echo "  $i"; done; echo "hidden:"; cat "$OWN/hidden" 2> /dev/null ;;
    *) sed -n '2,12p' "$0" ;;
esac
exit 0
