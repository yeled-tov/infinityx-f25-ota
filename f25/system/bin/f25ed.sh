#!/system/bin/sh
# f25ed - the edition of the phone, for phones that are sold: an open one, one with an internet filter that manages it, one
# that blocks what the seller chose, a kosher one with a camera and a player, a kosher one, one that KosherPlay manages. Runs as root (see f25d.rc), so the phone needs no Magisk and its
# owner gets no root: the blocks are Android's own user restrictions, hidden apps, and a firewall for the apps.
#
#   f25ed.sh early        early in every boot: a phone that starts for the first time gets the choice of an edition
#   f25ed.sh boot         when the phone is up: put everything in force again
#   f25ed.sh request      the app wrote a request (edition.req in its folder)
#   f25ed.sh show         what is in force (root shell)
#   f25ed.sh check        whether it really is (root shell)
#   f25ed.sh is ITEM...   is one of these blocked? (for f25d.sh)
#   f25ed.sh late         what was opened by a code for a while is over; what apps switched on again is closed
#
# A phone that was already in use when this came to it (an update) is edition 0: nothing about it changes.
# The state is kept twice: in /data, and in a small partition that a factory reset does not erase - so a reset does not
# open a blocked phone.

PKG=org.f25.settings
DIR=${F25ED_DIR:-/data/user_de/0/$PKG/files}
SYS=${F25ED_SYS:-/data/system}
OWN=$SYS/f25
KEEP=${F25ED_KEEP:-/mnt/vendor/nvcfg/f25}
NEW=${F25ED_NEW:-/metadata/f25/new}                      # written by the program of the shop, when it erases a phone and flashes it
CODES=${F25ED_CODES:-/system/etc/f25-codes}       # what the four codes of the dialer become (scripts/make_codes.py)
PARTS=${F25ED_PARTS:-/system/etc/f25-parts}       # the pages of the settings behind what may be blocked (scripts/settings_parts.py)
IMS=${F25ED_IMS:-/system/etc/f25-ims.apk.gz}      # MediaTek's part for calls over the network (VoLTE)
DATA=${F25ED_DATA:-/data/user/0}                    # where the apps keep their own files
PACK=${F25ED_PACK:-/dev/block/mapper/f25apps}     # apps that the seller put in with the program of the shop
APP=${F25ED_APP:-/system/priv-app/F25Settings/F25Settings.apk}
FILTER=${F25ED_FILTER:-/system/etc/f25-filter}   # which filter: where it is downloaded, its package, who signs it
STORE=${F25ED_STORE:-/system/etc/f25-store}      # which shop for kosher apps: the same, and the field for the number of the marketer
FREE=${F25ED_FREE:-/dev/f25ed.fk}                # where the link /system/etc/fk leads (track)
WMT=${F25ED_WMT:-/dev/wmtWifi}                    # the switch of the Wi-Fi chip in this phone
HOME_PAGE=$PKG/.EditionHome
ST=$OWN/edition
umask 077

# (the kernel's log takes no line of more than 1024 bytes, and says nothing about it: an answer of Android with all its "at ..." was lost)
say() { printf 'f25ed: %.700s\n' "$*" > /dev/kmsg 2> /dev/null; log -t f25ed "$*" 2> /dev/null; }

# every block, by its name in the app and here. The order is the order on the screen.
ITEMS="filter store no_net no_wifi no_data no_roaming no_hotspot no_bluetooth no_vpn no_play no_apk no_install no_uninstall no_gms no_browser
no_youtube no_search no_sms no_camera no_gallery no_recorder no_files no_usb no_accounts no_location no_time no_reset"

preset() {
    case "$1" in
        3) echo "no_net no_wifi no_data no_hotspot no_vpn no_play no_apk no_install no_gms no_browser no_accounts no_uninstall no_reset" ;;
        4) echo "no_net no_wifi no_data no_hotspot no_vpn no_play no_apk no_install no_gms no_browser no_sms no_camera no_gallery no_usb no_accounts no_uninstall no_reset" ;;
        5) echo "filter" ;;
        6) echo "store" ;;
    esac
}

# ---------- the state ----------
val() {
    [ -f "${2:-$ST}" ] || return 0
    while IFS= read -r l || [ -n "$l" ]; do case "$l" in "$1="*) echo "${l#*=}"; return 0 ;; esac; done < "${2:-$ST}"
}
valid() { case "$(val edition "$1")" in [0-6]) [ -n "$(val end "$1")" ] ;; *) false ;; esac; }
edition() { e=$(val edition); echo "${e:-0}"; }
blocked() {
    case "$(edition)" in
        0|1) return 1 ;;
        2) [ "$(val "$1")" = 1 ] ;;
        *)  # the kosher phone with a camera comes with text messages or without; the other one with a player or without, and
            # the music comes over the cable or on a card
            case "$(edition)$1" in
                3no_sms) [ "$(val no_sms)" = 1 ]; return ;;
                4no_usb) [ "$(val player)" != 1 ]; return ;;
            esac
            case " $(preset "$(edition)") " in *" $1 "*) true ;; *) false ;; esac ;;
    esac
}
strict() { case "$(edition)" in 3|4) true ;; *) false ;; esac; }
# no way to the internet at all
offline() { blocked no_net || { blocked no_wifi && blocked no_data; }; }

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

# ---------- codes ----------
# (function names: Android's shell has aliases of its own, among them r, hash, type, stop; scripts/check_sh.sh looks)
# Four codes of the dialer, the same in every phone and never shown anywhere: menu (the choice of an edition), dev (the
# developer options), reset (a factory reset), apps (installing). The system holds only what a slow hash makes of them; the
# app does the slow part (EditionReceiver) and KEY is what came out.
code_is() {
    case "$1" in ''|*[!0-9a-f]*) return 1 ;; esac
    want=$(val "$2" "$CODES"); [ ${#1} = 64 ] && [ ${#want} = 64 ] && [ "$(printf '%s' "$1" | sha256sum | cut -c1-64)" = "$want" ]
}

# Time is counted from the start of the phone: its owner can set the clock, but not this.
boot_id() { cat "${F25ED_BOOT:-/proc/sys/kernel/random/boot_id}"; }
up() { read -r t rest < "${F25ED_UP:-/proc/uptime}"; echo "${t%.*}"; }
now_is() { printf 'boot=%s\nup=%s\n' "$(boot_id)" "$(up)"; }
# What a code opened: until the phone restarts, and no longer than SECONDS
open_up() { now_is > "$OWN/open_$1"; }
opened() { f=$OWN/open_$1; [ -f "$f" ] && [ "$(val boot "$f")" = "$(boot_id)" ] && [ $(($(up) - $(val up "$f"))) -lt "$2" ]; }
dev_on() { opened dev 999999999; }
apps_on() { opened apps 3600; }

# After five wrong codes none is looked at for ten minutes, and after ten wrong ones only one in an hour. A restart does not help:
# then the time begins again. "locked" says how many minutes are left.
TRIES=$OWN/tries
locked() {
    n=$(val n "$TRIES"); [ "${n:-0}" -ge 5 ] || return 1
    wait=600; [ "$n" -ge 10 ] && wait=3600
    from=0; [ "$(val boot "$TRIES")" = "$(boot_id)" ] && from=$(val up "$TRIES")
    left=$((from + wait - $(up))); [ $left -gt 0 ] && echo $(((left + 59) / 60))
}
missed() { n=$(val n "$TRIES"); { echo "n=$((${n:-0} + 1))"; now_is; } > "$TRIES.new"; mv -f "$TRIES.new" "$TRIES"; sync; }

# ---------- blocking ----------
restrict() { pm set-user-restriction --user 0 "$1" "$2" > /dev/null 2>&1 || say "restriction $1 is not known here"; }
# what the code for installing opens for a while
INSTALLING="no_install_apps no_install_unknown_sources no_install_unknown_sources_globally no_uninstall_apps no_usb_file_transfer no_physical_media"
# rule RESTRICTION ITEM...: on if any of the items is blocked
rule() {
    n=$1; shift; v=0
    for i in "$@"; do blocked "$i" && v=1; done
    case " $INSTALLING " in *" $n "*) apps_on && v=0 ;; esac
    restrict "$n" $v
}

restrictions() {
    rule no_config_wifi no_wifi no_net
    rule no_change_wifi_state no_wifi no_net
    rule no_add_wifi_config no_wifi no_net
    rule no_wifi_direct no_wifi no_net
    # (Android's own block of the mobile network takes all pages of the SIM away, also calls and access points. Only the data is
    # blocked, inside the phone service: radios, MobileData)
    restrict no_config_mobile_networks 0
    rule no_data_roaming no_roaming no_data no_net
    rule no_config_tethering no_hotspot no_net
    rule no_wifi_tethering no_hotspot no_net
    rule no_bluetooth no_bluetooth
    rule no_bluetooth_sharing no_bluetooth no_files no_usb
    rule no_config_vpn no_vpn no_net
    rule disallow_config_private_dns no_vpn no_net
    installing
    rule no_sms no_sms
    rule no_modify_accounts no_accounts
    rule no_share_location no_location
    rule no_config_location no_location
    rule no_config_date_time no_time
    rule no_factory_reset no_reset
    rule no_network_reset no_wifi no_data no_net
    rule no_camera no_camera
    # in every blocked phone no safe mode, and no second user of any kind: a hidden app is hidden for one user only
    v=0; [ "$(edition)" -ge 2 ] && v=1
    for i in no_add_user no_user_switch no_safe_boot no_add_managed_profile no_add_clone_profile no_add_private_profile; do restrict $i $v; done
    dev_apply
}
installing() {
    rule no_install_unknown_sources no_apk no_install
    rule no_install_unknown_sources_globally no_apk no_install
    rule no_install_apps no_install
    rule no_uninstall_apps no_uninstall
    rule no_usb_file_transfer no_usb
    rule no_physical_media no_usb
}

# ---------- what is blocked is not there ----------
# The rows of the settings by their keys. Our Settings leaves out every row whose key is in the global setting f25_hide, on
# all pages and in its search (scripts/patch_strip.py hide).
# the rows that Google's services put into the settings themselves: Settings makes a key of the name of their page
gms_rows() {
    for a in com.android.settings.action.IA_SETTINGS com.android.settings.action.EXTRA_SETTINGS; do
        cmd package query-activities --brief --user 0 -a $a 2> /dev/null
    done | sed -n 's#^ *com\.google\.android\.gms/##p' | while read -r c; do
        case "$c" in .*) c=com.google.android.gms$c ;; esac
        echo "dashboard_tile_pref_$c"
    done | sort -u
}
rows() {
    out=
    for i in $ITEMS; do
        blocked "$i" || { offline && case "$i" in no_wifi|no_data|no_hotspot|no_vpn) true ;; *) false ;; esac; } || continue
        case "$i" in
            no_wifi) set -- internet_settings wifi_calling calling_category wifi_display_settings wifi_ip_address saved_accesspoints_wifi_mac_address \
                wifi_mac_address wifi_standard_icon location_services_wifi_scanning change_wifi_state install_wifi_certificate \
                sleep_mode_wifi_toggle network_reset_bluetooth_wifi_pref ;;
            # of the pages of the SIM only what is about the data. Pictures in messages (MMS) go over it too
            no_data) set -- main_toggle_mobile_data restrict_background_parent_entry data_saver unrestricted_access sleep_mode_cellular_toggle \
                network_reset_mobile_network_settings_pref mobile_data_enable auto_data_switch data_usage_summary billing_preference \
                billing_preference_catalyst button_roaming_key status_header mms_message sim_mobile_datas_preference_key ;;
            no_roaming) set -- button_roaming_key ;;
            no_hotspot) set -- tether_settings event_hotspot ;;
            no_vpn) set -- vpn_settings event_vpn ;;
            no_bluetooth) set -- top_level_connected_devices bluetooth_switchbar_screen bt_address bluetooth_show_battery qs_bt_show_dialog ;;
            no_apk|no_install) set -- manage_external_sources ;;
            no_gms) set -- content_protection_preference module_version top_level_services top_level_wb top_level_google search_gesture_press_hold $(gms_rows) \
                app:$GMS app:com.google.android.gsf ;;            # in no list of apps either (X.apps)
            no_camera) set -- privacy_camera_toggle ;;
            no_sms) set -- premium_sms disable_flash_sms ;;
            no_usb) set -- default_usb_configuration ;;
            no_accounts) set -- top_level_accounts top_level_accounts_and_backup backup_settings ;;
            no_search) set -- search_gesture_press_hold ;;
            no_location) set -- top_level_location ;;
            no_time) set -- date_time_settings ;;
            no_reset) set -- factory_reset factory_reset_demo_user reset_dashboard ;;      # (that page is closed: pages)
            *) continue ;;
        esac
        out="$out $*"
    done
    # without internet: what is only about the internet. The page of networks stays, with the SIM and the airplane mode
    offline && out="$out private_dns_settings adaptive_connectivity
        data_settings network_traffic_mode qs_show_data_usage software_update_category system_update_settings
        additional_system_update_settings location_data_sharing_updates privacy_app_data_sharing_updates top_level_support"
    strict && out="$out reset_dashboard top_level_supervision supervision_web_content_filters web_content_filters_browser_filter
        web_content_filters_search_filter gaming_mode computer_control_automation"
    [ "$(edition)" -ge 2 ] && out="$out radio_info_settings system_multiuser cloned_apps interact_across_profiles device_diagnostics
        spoofing pm_downgrade_allowed hide_developer_status_settings private_space"
    all=,; dev=0; dev_on && dev=1
    for i in $out; do
        # the shop may need this one, when it opened the phone with the code for the developer options
        [ "$i$dev" = radio_info_settings1 ] && continue
        case "$all" in *",$i,"*) ;; *) all="$all$i," ;; esac
    done
    [ "$all" = , ] && all=
    changed=; for_settings f25_hide "$all" && changed=1; for_settings f25_pages "$(pages)" && changed=1
    # the search of the settings remembers every row it ever saw: it looks at all of them again
    [ -n "$changed" ] && finders_clear
    return 0
}
finders_clear() { for p in $FINDERS; do pm clear --user 0 $p < /dev/null > /dev/null 2>&1; done; }
# for_settings NAME VALUE: says yes if it was another one until now
for_settings() {
    was=$(settings get global "$1" 2> /dev/null); [ "$was" = null ] && was=
    [ "$was" = "$2" ] && return 1
    if [ -n "$2" ]; then settings put global "$1" "$2"; else settings delete global "$1"; fi > /dev/null 2>&1
}
# The pages of the settings by the beginning of their classes. Our Settings opens none of these, whoever asks for it - a row of
# another page, its search, a shortcut, an app - and its search does not know them (scripts/strip_patch/X.smali, closed).
pages() {
    list=
    for i in no_wifi no_data no_hotspot no_vpn no_bluetooth no_accounts no_apk no_usb no_location no_time no_gms no_reset offline locked debug strict; do
        holds $i || continue
        case $i in
            no_wifi) set -- wifi. network.NetworkProviderSettings location.WifiScanning ;;
            no_data) set -- datausage. ;;
            no_hotspot) set -- network.tether. wifi.tether. ;;
            no_vpn) set -- vpn2. network.PrivateDns ;;
            no_bluetooth) set -- bluetooth. connecteddevice. location.BluetoothScanning ;;
            no_accounts) set -- accounts. backup. dashboard.profileselector.ProfileSelectAccount dashboard.profileselector.ProfileAccounts ;;
            no_apk) set -- applications.appinfo.ExternalSources ;;
            no_usb) set -- connecteddevice.usb. deviceinfo.PublicVolume deviceinfo.PrivateVolume deviceinfo.StorageWizard ;;
            no_location) set -- location. ;;
            no_time) set -- datetime. ;;
            no_gms) set -- security.ContentProtection ;;
            no_reset) set -- system.ResetDashboard ;;
            offline) set -- network.AdaptiveConnectivity ;;
            locked) set -- users. privatespace. applications.specialaccess.interactacrossprofiles. ;;
            debug) set -- development. ;;
            strict) set -- supervision. ;;
        esac
        for c in "$@"; do list="$list,com.android.settings.$c"; done
    done
    echo "${list:+$list,}"
}

# The tiles of the quick settings: the ones that are blocked are taken out of the panel, and out of the list a tile can be
# added from (a resource of SystemUI, covered by an overlay that Android makes here).
TILES_OVERLAY=com.android.shell:f25_tiles
TILES_LIST=com.android.systemui:string/quick_settings_tiles_stock
tiles_gone() {
    if blocked no_wifi || blocked no_net; then echo internet wifi infinity_internet cast; fi
    if blocked no_data || blocked no_net; then echo internet cell dataswitch saver preferred_network; fi
    if blocked no_hotspot || offline; then echo hotspot usb_tether vpn_tethering; fi
    if blocked no_vpn || offline; then echo vpn vpn_tethering; fi
    offline && echo sync dns
    blocked no_bluetooth && echo bt
    blocked no_location && echo location
    blocked no_camera && echo cameratoggle qr_code_scanner
    blocked no_gms && echo wallet
    [ "$(edition)" -ge 2 ] && echo record_issue
}
# without LIST GONE: LIST (a,b,c) without the words of GONE
without() { l=; for i in $(echo "$1" | tr ',' ' '); do case " $2 " in *" $i "*) ;; *) l="$l,$i" ;; esac; done; echo "${l#,}"; }
# instead LIST NAME: NAME where "internet" was, once
instead() { l=; for i in $(echo "$1" | tr ',' ' '); do [ "$i" = internet ] && i=$2; case ",$l," in *",$i,"*) ;; *) l="$l,$i" ;; esac; done; echo "${l#,}"; }
offered() { cmd overlay lookup --user 0 com.android.systemui $TILES_LIST 2> /dev/null; }
tiles() {
    f=$OWN/tiles; gone=$(echo $(tiles_gone)); now=$(settings get secure sysui_qs_tiles); [ "$now" = null ] && now=
    if [ -z "$gone" ]; then
        [ -f "$f" ] || return 0
        cmd overlay disable --user 0 $TILES_OVERLAY > /dev/null 2>&1
        was=$(val was "$f"); rm -f "$f"
        [ -n "$was" ] && cmd statusbar set-tiles "$was" > /dev/null 2>&1
        return 0
    fi
    system=$(getprop ro.build.version.incremental)
    if [ ! -f "$f" ] || [ "$(val system "$f")" != "$system" ]; then     # the list as it is in this system
        was=$(val was "$f"); [ -n "$was" ] || was=$now
        cmd overlay disable --user 0 $TILES_OVERLAY > /dev/null 2>&1
        printf 'system=%s\nwas=%s\nstock=%s\n' "$system" "$was" "$(offered)" > "$f"
    fi
    # Looked up, not remembered: Android can lose an overlay that was made just before a restart.
    offer=$(without "$(val stock "$f")" "$gone")
    if [ -n "$offer" ] && [ "$(offered)" != "$offer" ]; then
        cmd overlay fabricate --target com.android.systemui --name f25_tiles $TILES_LIST 0x03 "$offer" > /dev/null 2>&1
        cmd overlay enable --user 0 $TILES_OVERLAY > /dev/null 2>&1
        [ "$(offered)" = "$offer" ] || say "the list of tiles could not be changed"
    fi
    # another edition was chosen: from the panel as it was before the first one, or what is open now would not come back
    if [ "$1" = new ]; then was=$(val was "$f"); now=${was:-$now}; fi
    # what is in the panel. Where only one of Wi-Fi and mobile data is blocked, the other gets the place of "internet"
    [ -n "$now" ] || now=internet,bt,flashlight,dnd,airplane,rotation,battery,screenrecord
    case ",$now," in *,internet,*)
        if ! offline; then
            i=; if blocked no_wifi; then i=cell; elif blocked no_data; then i=wifi; fi
            case ",$(val stock "$f")," in *",$i,"*) [ -n "$i" ] && now=$(instead "$now" $i) ;; esac      # not every system has the two apart
        fi ;;
    esac
    want=$(without "$now" "$gone")
    [ "$want" = "$(settings get secure sysui_qs_tiles)" ] || cmd statusbar set-tiles "$want" > /dev/null 2>&1
}

# the developer options: closed in every edition but the open one, however often somebody taps the build number, until the
# code for them is dialled
dev_apply() {
    case "$(edition)" in 0) return ;; 1) restrict no_debugging_features 0; rows; return ;; esac
    rows
    if dev_on; then
        restrict no_debugging_features 0
        settings put global development_settings_enabled 1
    else
        settings put global development_settings_enabled 0
        settings put global adb_enabled 0
        settings put global adb_wifi_enabled 0
        restrict no_debugging_features 1
    fi
}

# The services themselves (GMS) stay and are cut off from every network (firewall), and their rows are not in the settings:
# Google's own messages and photos keep their settings inside them and crash when they are hidden. Android does not let them
# be suspended either, in a phone where no app may be removed. com.google.android.gsf only holds settings and stays too.
GMS=com.google.android.gms
GOOGLE="com.android.vending com.google.android.googlequicksearchbox
com.google.android.gms.location.history com.google.android.partnersetup com.google.android.setupwizard
com.google.android.pixel.setupwizard com.google.android.apps.setupwizard.searchselector com.google.android.apps.restore
com.google.android.configupdater com.google.android.apps.turbo com.google.android.apps.wellbeing
com.google.android.apps.work.clouddpc com.google.android.projection.gearhead com.google.android.as com.google.android.as.oss
org.f25.translate"
gms_uid() { pm list packages -U --user 0 $GMS 2> /dev/null | sed -n "s/^package:$GMS uid:\([0-9]*\).*/\1/p"; }
# true where there are no such services at all
gms_cut() {
    pm path $GMS > /dev/null 2>&1 || return 0
    for t in iptables ip6tables; do $t -w -S f25net | grep -q -- "--uid-owner $(gms_uid) -j REJECT" || return 1; done
}
# The search of the settings. It is told only about what is not blocked (rows, pages), so it stays.
FINDERS="com.android.settings.intelligence com.google.android.settings.intelligence"
CAMERAS="org.lineageos.aperture com.google.android.apps.googlecamera.fishfood"
YOUTUBE="com.google.android.youtube com.google.android.apps.youtube.music com.google.android.apps.youtube.kids"
SEARCH="com.google.android.googlequicksearchbox com.google.android.apps.bard com.google.android.apps.searchlite"
PORTALS="com.android.captiveportallogin com.google.android.captiveportallogin com.android.carrierdefaultapp"
CALLS=com.chiller3.bcr                                   # records calls
GALLERIES="org.lineageos.glimpse com.google.android.apps.photos com.android.gallery3d com.google.android.markup"
# what a kosher phone may show; everything else with an icon is hidden, whatever a later version of the system brings
KOSHER="com.android.dialer com.google.android.dialer com.android.contacts com.google.android.contacts com.android.deskclock
com.google.android.deskclock com.android.calculator2 com.google.android.calculator com.android.settings com.android.stk
com.android.launcher3 com.google.android.apps.nexuslauncher com.android.emergency $FINDERS $PKG"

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
    # the page of a network that asks to sign in is a small browser
    for i in no_browser no_net; do blocked $i && because $i $PORTALS; done
    [ "$(edition)" -ge 2 ] && because locked com.android.dynsystem com.android.devicediagnostics
    strict || return
    for p in $(icons); do fine "$p" || echo "$p strict"; done
}
# may this app show its icon in a kosher phone? (OK: what all_fine wrote down for this round)
fine() { case "$OK" in *" $1 "*) true ;; *) false ;; esac; }
all_fine() {
    OK="$KOSHER"
    blocked no_camera || OK="$OK $CAMERAS com.android.camera2"
    blocked no_gallery || OK="$OK $GALLERIES"
    blocked no_recorder || OK="$OK org.lineageos.recorder $CALLS"
    blocked no_files || OK="$OK com.android.documentsui com.google.android.documentsui"
    blocked no_sms || OK="$OK com.android.messaging com.google.android.apps.messaging"
    OK=" $(echo $OK $(cat "$OWN/allowed" 2> /dev/null)) "         # and what the shop itself installed, by its code
}
holds() {
    case "$1" in
        strict) strict ;;
        locked) [ "$(edition)" -ge 2 ] ;;
        offline) offline ;;
        debug) [ "$(edition)" -ge 2 ] && ! dev_on ;;
        no_apk) blocked no_apk || blocked no_install ;;
        store) false ;;                                  # (until update 28 the browsers were hidden because of it)
        no_wifi|no_data|no_hotspot|no_vpn) blocked "$1" || offline ;;
        *) blocked "$1" ;;
    esac
}

# what is hidden, whoever knows about it: Android finds such an app only when it is asked for the removed ones too
unseen() { { pm list packages --user 0; pm list packages -u --user 0; } 2> /dev/null | sed -n 's/^package://p' | sort | uniq -u; }

# apps [new]: hides and shows. "new" = another edition was chosen, so everything is looked at afresh; otherwise what was
# hidden and is therefore not found any more stays hidden while its reason holds.
apps() {
    H=$OWN/hidden; [ -f "$H" ] || : > "$H"
    if [ "$1" != new ] && [ -f "$OWN/rescued" ]; then : > "$H"; say "no app is hidden, see guard"; return; fi
    if [ "$1" = new ]; then
        rm -f "$OWN/rescued"
        # an app that is hidden and in no list would stay away for ever, so Android is asked too
        { cut -d' ' -f1 "$H"; managed || unseen; } | sort -u | while read -r p; do pm unhide --user 0 "$p" < /dev/null > /dev/null 2>&1; done
        : > "$H"
    fi
    all_fine
    # (until update 23 the search of the settings was hidden too; and what a kosher phone may show since an update comes back)
    { to_hide; while read -r p w; do
          case " $FINDERS " in *" $p "*) continue ;; esac; [ "$w" = strict ] && fine "$p" && continue
          holds "$w" && echo "$p $w"
      done < "$H"; } | sort -u > "$H.new"
    while read -r p w; do grep -q "^$p " "$H.new" || pm unhide --user 0 "$p" < /dev/null > /dev/null 2>&1; done < "$H"
    : > "$H.now"
    while read -r p w; do
        # without these the phone does not start, or cannot be used
        case "$p" in android|com.android.systemui|com.android.phone|com.mediatek.ims|me.phh.treble.app|com.android.settings|com.android.launcher3|*.packageinstaller|*.permissioncontroller|$PKG) continue ;; esac
        if ! grep -q "^$p " "$H.now"; then
            grep -q "^$p " "$H" || pm path "$p" < /dev/null > /dev/null 2>&1 || continue          # not on this phone
            pm hide --user 0 "$p" < /dev/null > /dev/null 2>&1
        fi
        echo "$p $w" >> "$H.now"
    done < "$H.new"
    mv -f "$H.now" "$H"; rm -f "$H.new"
}

# Android writes what pm changed into its file some seconds later, and a restart in the middle of that brings the file from before
# back: then every app is hidden again, and nobody has it in a list any more. So the restart waits until the file says what Android does.
APPS_FILE=$SYS/users/0/package-restrictions.xml
full() { awk -F/ '{ c = $2; if (c ~ /^\./) c = $1 c; print $1 "/" c }'; }                   # a.b/.C is a.b/a.b.C
off_now() {     # PACKAGE...: which of their parts are switched off
    for p in "$@"; do
        dumpsys package "$p" < /dev/null 2> /dev/null | awk -v p="$p" '/disabledComponents:/ { on = 1; next } on && !/^ +[a-zA-Z0-9_.$]+$/ { on = 0 } on { print p "/" $1 }'
    done
}
in_file() {     # PACKAGE...: what the file says about hidden apps, and about the parts of these
    { abx2xml "$APPS_FILE" - 2> /dev/null || cat "$APPS_FILE"; } | tr '>' '\n' | awk -v only=" $* " '
        function name(l) { sub(/.* name="/, "", l); sub(/".*/, "", l); return l }
        /<pkg / { p = name($0); if (/ hidden="true"/) print "hidden " p }
        /<disabled-components/ { on = 1 }
        /<\/disabled-components/ { on = 0 }
        on && /<item / && index(only, " " p " ") { print p "/" name($0) }'
}
written() {
    command -v abx2xml > /dev/null 2>&1 || return
    f=$OWN/written; n=0; rm -f "$OWN/not_written"
    set -- $({ cat "$OWN/parts" "$OWN/parts.was" 2> /dev/null; echo com.android.settings/; } | cut -d/ -f1 | sort -u)
    until differs "$@"; [ ! -s "$f.why" ]; do       # (asked anew each time: an app may switch a page of its own meanwhile)
        n=$((n + 1)); [ $n -gt 20 ] && { head -n 20 "$f.why" > "$OWN/not_written"; n=late; break; }
        sleep 1
    done
    rm -f "$f".*; echo "$n" > "$OWN/wrote"; say "written by Android: $n"
}
differs() {     # PACKAGE...: into $f.why, what the file says and Android does not (-), and the other way round (+)
    off_now "$@" > "$f.off"
    { echo -; unseen | sed 's/^/hidden /'; cat "$f.off"; } > "$f.now"                       # nothing else may be in the file
    { echo -; in_file "$@"; } > "$f.file"
    cut -d' ' -f1 "$OWN/hidden" 2> /dev/null | sort -u | sed 's/^/hidden /' > "$f.ours"
    { [ -e "${APPS_FILE%.xml}-backup.xml" ] && echo "it is being written"
      grep -vxFf "$f.now" "$f.file" | sed 's/^/-/'
      { grep -xFf "$f.now" "$f.ours"; cat "$f.off"; } | grep -vxFf "$f.file" | sed 's/^/+/'  # and this has to be
    } > "$f.why"
}
# And after the restart it is looked at: what is hidden or switched off, and belongs to no block, is shown again, for three starts
# at most. (Once also on a phone that chose its edition before this was so.)
look_again() {
    [ -f "$OWN/look" ] || { [ -f "$OWN/healed" ] && return 0; echo 3 > "$OWN/look"; }
    : > "$OWN/healed"
    tries=$(cat "$OWN/look"); left=
    managed || for p in $(unseen); do
        grep -q "^$p " "$OWN/hidden" && continue
        pm unhide --user 0 "$p" < /dev/null > /dev/null 2>&1; pm path --user 0 "$p" < /dev/null > /dev/null 2>&1 && left="$left $p"
    done
    f=$OWN/look
    { echo -; full < "$OWN/parts"; } > "$f.mine" 2> /dev/null
    { echo -; { cat "$OWN/parts.was"; [ -f "$PARTS" ] && sed 's/^[^ ]* *//' "$PARTS"; } 2> /dev/null | full; } > "$f.ours"
    for p in $(off_now $(sed '1d;s#/.*##' "$f.ours" | sort -u) | grep -xFf "$f.ours" | grep -vxFf "$f.mine"); do
        case "$p" in *.DeepLinkHomepageActivity) continue ;; esac       # Settings itself switches it off on a small screen
        pm default-state --user 0 "$p" < /dev/null > /dev/null 2>&1; left="$left $p"
    done
    rm -f "$f.mine" "$f.ours"
    if [ -n "$left" ]; then say "still closed after the restart, opened now:$left"; fi
    if [ -n "$left" ] && [ "${tries:-3}" -lt 3 ]; then echo $((tries + 1)) > "$OWN/look"; else rm -f "$OWN/look" "$OWN/parts.was"; fi
}

# apps (uid 10000 and up) get no network at all, or none over Wi-Fi / the mobile network. Calls over the network (VoLTE)
# belong to the system and go on. The chain oem_out is the place Android keeps for the maker of the phone.
wall() {
    apps="-m owner --uid-owner 10000-999999999"
    echo "*filter"; echo ":f25net - [0:0]"; echo ":f25fwd - [0:0]"
    echo "-A f25net -o lo -j RETURN"
    # every way out, whatever it is: also a network cable or a phone over Bluetooth
    { offline || [ -f "$OWN/filter_first" ]; } && echo "-A f25net $apps -j REJECT"
    blocked no_wifi && echo "-A f25net -o wlan+ $apps -j REJECT"
    blocked no_data && { echo "-A f25net -o ccmni+ $apps -j REJECT"; echo "-A f25net -o rmnet+ $apps -j REJECT"; }
    [ -n "$1" ] && echo "-A f25net -m owner --uid-owner $1 -j REJECT"
    # and nothing goes through this phone to another one
    { offline || blocked no_hotspot; } && echo "-A f25fwd -j REJECT"
    echo COMMIT
}
firewall() {
    u=; blocked no_gms && u=$(gms_uid)
    for t in iptables ip6tables; do
        # both lists in one go. Emptied and filled again rule by rule, they would let everything through for a moment.
        wall "$u" | $t-restore -w --noflush || { say "no $t"; continue; }
        parent=oem_out; $t -w -L oem_out -n > /dev/null 2>&1 || parent=OUTPUT
        $t -w -C $parent -j f25net 2> /dev/null || $t -w -I $parent -j f25net
        parent=oem_fwd; $t -w -L oem_fwd -n > /dev/null 2>&1 || parent=FORWARD
        $t -w -C $parent -j f25fwd 2> /dev/null || $t -w -I $parent -j f25fwd
    done
}

# The Wi-Fi chip: Android's Wi-Fi switches it on through this file, as a user that may not change its permissions. Closed, the
# chip stays without its driver whatever asks for it. It is a new file at every start of the phone.
chip() {
    [ -e "$WMT" ] || return 0
    [ -n "$1" ] || { blocked no_wifi || blocked no_net; } || return 0
    mode=$(stat -c %a "$WMT")
    if [ "$1" = open ]; then
        [ "$mode" != 0 ] || chmod "$(cat "$OWN/chip" 2> /dev/null || echo 660)" "$WMT"
    elif [ "$mode" != 0 ]; then
        echo "$mode" > "$OWN/chip"; ip link set wlan0 down 2> /dev/null; chmod 000 "$WMT" && say "the Wi-Fi chip is closed"
    fi
}

# Before Android is up, so that there is no moment without the blocks: also in the first start after a factory reset
shut() {
    [ "$(edition)" -ge 2 ] || return 0
    chip
    # a SIM that was not here before begins without mobile data
    if { blocked no_data || blocked no_net; } && [ -z "$(getprop ro.com.android.mobiledata)" ]; then setprop ro.com.android.mobiledata false; fi
    n=0; until iptables -w -L oem_out -n > /dev/null 2>&1 || [ $n -gt 60 ]; do n=$((n + 1)); sleep 0.3; done
    firewall
    # the F21 has the file of its Wi-Fi chip only some seconds later
    mediatek || return
    n=0; until [ -e "$WMT" ] || [ $n -gt 60 ]; do n=$((n + 1)); sleep 0.3; done
    chip
}

# Calls over the network. Israel's networks closed 2G and 3G, so without VoLTE a phone cannot call; and VoLTE needs a part of
# MediaTek's that this system does not have. It comes with us and is installed as an app, the way the Treble app does it (the
# same file), because Android does not accept it as a part of the system. It belongs to the phone app (uid 1001), so no block
# reaches it. Says yes if it was installed just now: the phone app has to start again with it.
mediatek() { grep -qs mtkradioex "${F25ED_VINTF:-/vendor/etc/vintf/manifest.xml}"; }
volte() {
    [ -s "$IMS" ] && [ "$(edition)$(ls "$OWN/fresh" 2> /dev/null)" != 0 ] || return 1
    mediatek || return 1
    for p in volte_avail_ovr wfc_avail_ovr allow_ims_off; do [ "$(getprop persist.dbg.$p)" = 1 ] || setprop persist.dbg.$p 1; done
    pm path com.mediatek.ims > /dev/null 2>&1 && return 1
    for item in no_install_apps no_install_unknown_sources no_install_unknown_sources_globally; do restrict $item 0; done
    f=$OWN/ims.apk; gzip -dc "$IMS" > "$f"
    out=$(pm install --user 0 -r -S "$(stat -c %s "$f")" < "$f" 2>&1); rm -f "$f"
    case "$out" in *Success*) say "VoLTE was installed"; return 0 ;; *) say "VoLTE: $out"; return 1 ;; esac
}

# The access point of VoLTE. The system knows it for the large networks; for a SIM of another one it is added, as the button
# in the Treble app does. Waits for the SIM; the app looks and adds (Apn), because no app may hand us the rows of an answer.
volte_apn() {
    [ "$(edition)" != 0 ] && [ -s "$IMS" ] && pm path com.mediatek.ims > /dev/null 2>&1 || return
    n=0
    until case "$(getprop gsm.sim.operator.numeric)" in *[0-9][0-9][0-9][0-9][0-9]*) true ;; *) false ;; esac; do n=$((n + 1)); [ $n -gt 90 ] && return; sleep 2; done
    for net in $(getprop gsm.sim.operator.numeric | tr ',' ' '); do
        case "$net" in *[!0-9]*|''|????) continue ;; esac
        am broadcast --user 0 -f 0x20 -n "$PKG/.EditionReceiver" -a org.f25.settings.APN --es net "$net" > /dev/null 2>&1
    done
}

# a small window that plays one recording, for phones where no app can be installed: the system has none that would do it
sound() {
    w=disable; { blocked no_play || blocked no_install; } && w=enable
    pm $w --user 0 $PKG/.SoundActivity > /dev/null 2>&1
}

# The recorded calls. The app that records them keeps them in a folder of its own, and no file manager may show that one. In a
# kosher phone, where nobody would know how to choose another one, the same folder is also seen among the other recordings.
MEDIA=${F25ED_MEDIA:-/data/media/0}
calls() {
    strict && ! blocked no_recorder && ! blocked no_files || return 0
    from=$MEDIA/Android/data/$CALLS/files; to=$MEDIA/Recordings/שיחות
    until [ -d "$from" ]; do [ -n "$F25ED_STAY" ] && return; sleep 60; done      # it is made when the app is opened for the first time
    grep -qF " $to " "${F25ED_MOUNTS:-/proc/mounts}" && return
    for d in "$MEDIA/Recordings" "$to"; do
        [ -d "$d" ] || { mkdir "$d"; chown "$(stat -c %u:%g "$MEDIA")" "$d"; chmod 2770 "$d"; chcon "$(stat -c %C "$MEDIA")" "$d" 2> /dev/null; }
    done
    if mount -o bind "$from" "$to"; then say "the recorded calls are among the recordings"; else say "the recorded calls stay in their own folder"; fi
}

# Apps for phones that cannot install any (a calendar, notes, a siddur). They are not a part of this system: the seller has their
# files, and the program of the shop writes them into a partition of their own beside the system, where a factory reset does
# not reach. It is a tar; its first file is an index of 8 KB: "f25apps 1", and for every app "EDITIONS PACKAGE STAMP"
# ("34 com.example.notes 5f3a": for the editions 3 and 4; "a" is edition 4 with a player). The others are PACKAGE/*.apk, more than one where Google splits an app.
pack_index() {
    [ -e "$PACK" ] || return
    dd if="$PACK" bs=512 skip=1 count=16 2> /dev/null | tr -d '\0' | {
        read -r a b; [ "$a $b" = "f25apps 1" ] || exit
        while read -r e p s rest; do
            case "$e$s" in ''|*[!0-9a-f]*) continue ;; esac; case "$p" in ''|-*|.*|*[!A-Za-z0-9._]*) continue ;; esac
            echo "$e $p $s"
        done
    }
}
# pack_give PACKAGE: its file for the app to look at, if the seller put it in for this shop
pack_give() {
    pack_index | grep -q "^[0-9]*6[0-9]* $1 " || return 1
    d=$OWN/pack; rm -rf "${d:?}"; mkdir -p "$d"; tar -xf "$PACK" -C "$d" "$1" 2> /dev/null
    set -- "$d/$1"/*.apk; [ $# = 1 ] && [ -s "$1" ] && give filter.apk < "$1"; n=$?
    rm -rf "${d:?}"; return $n
}
# installs an app whose files are in the folder $1, one or more; $out is what Android said
parts_put() {
    n=0; out=; id=
    for x in "$1"/*.apk; do [ -s "$x" ] && n=$((n + $(stat -c %s "$x"))); done
    [ $n -gt 0 ] && id=$(pm install-create --user 0 -r --bypass-low-target-sdk-block -i $PKG -S $n < /dev/null 2>&1 | sed -n 's/.*\[\([0-9]*\)\].*/\1/p')
    [ -n "$id" ] || return
    for x in "$1"/*.apk; do pm install-write -S "$(stat -c %s "$x")" "$id" "${x##*/}" - < "$x" > /dev/null 2>&1; done
    out=$(pm install-commit "$id" < /dev/null 2>&1)
}
pack_put() {
    d=$OWN/pack; rm -rf "${d:?}"; mkdir -p "$d"
    tar -xf "$PACK" -C "$d" "$1" 2> /dev/null
    parts_put "$d/$1"
    rm -rf "${d:?}"
    case "$out" in *Success*) say "$1 came with the phone"; return 0 ;; esac
    say "$1 was not installed: ${out:-its file cannot be read}"; return 1
}
# does it belong to this edition?
ours() { case "$1" in *"$(edition)"*) true ;; *a*) [ "$(edition)" = 4 ] && [ "$(val player)" = 1 ] ;; *) false ;; esac; }
# installs what belongs to this edition, and takes away what came for another one. An app that is no longer in the pack, or a
# pack that is gone, changes nothing: the customer's notes are in there.
pack() {
    I=$OWN/packed; [ -f "$I" ] || : > "$I"
    pack_index > "$I.all"
    while read -r for p s; do
        [ "$p" = "$(val package "$STORE")" ] && continue     # store_install puts it in, after the app looked who signed it
        if ours "$for"; then
            if ! grep -qxF "$p $s" "$I" || ! pm path --user 0 "$p" < /dev/null > /dev/null 2>&1; then
                pack_put "$p" < /dev/null || continue
                pack_note "$p" "$I"; echo "$p $s" >> "$I"
                # its reminders: nobody could allow them later
                pm grant --user 0 "$p" android.permission.POST_NOTIFICATIONS < /dev/null > /dev/null 2>&1
            fi
            grep -qxF "$p" "$OWN/allowed" 2> /dev/null || echo "$p" >> "$OWN/allowed"
        else
            grep -q "^$p " "$I" || continue
            pm uninstall --user 0 "$p" < /dev/null > /dev/null 2>&1; say "$p does not belong to edition $(edition)"
            pack_note "$p" "$I"; pack_note "$p" "$OWN/allowed"
        fi
    done < "$I.all"
    rm -f "$I.all"
}
# The office app (MobiOffice) shows pictures of people: a tour when it is opened for the first time, and two of its templates.
# A phone with the seller's apps shows none of them. The tour is one of the switches in a list that the app has inside; a newer
# list in the app's folder counts instead, so it gets the same list, one number higher, with this one switched off. What it
# shows then is its page with the terms, which the customer still has to accept. The templates: an overlay with a shorter
# list (scripts/fix_overlays.py), only for a version that has exactly the templates which that list was made for.
OFFICE=com.mobisystems.office; TEMPLATES=org.f25.fix.officetemplates
office() {
    a=; grep -qxF $OFFICE "$OWN/allowed" 2> /dev/null &&
        a=$(pm path --user 0 $OFFICE < /dev/null 2> /dev/null | sed -n 's/^package:\(.*base\.apk\)$/\1/p')
    w=disable; [ -n "$a" ] && [ "$(unzip -l "$a" 'assets/doc/*' 2> /dev/null | grep -c '\.do[ct]x$')" = 12 ] && w=enable
    pm path $TEMPLATES > /dev/null 2>&1 && cmd overlay $w --user 0 $TEMPLATES > /dev/null 2>&1
    d=$DATA/$OFFICE; [ -n "$a" ] && [ -d "$d" ] || return 0
    n=$(unzip -l "$a" 'assets/GTM-*.zip' 2> /dev/null | sed -n 's|.* assets/\(GTM-[A-Z0-9]*-[0-9]*\)\.zip$|\1|p' | head -1)
    v=${n##*-}; [ -n "$v" ] || { say "the office app has no list of switches, its tour stays"; return 0; }
    to=$d/no_backup/configManager; f=$to/${n%-*}-$((v + 1)).json
    [ -s "$f" ] && return 0
    mkdir -p "$to"; unzip -p "$a" "assets/$n.zip" > "$OWN/office.zip" 2> /dev/null
    unzip -p "$OWN/office.zip" 2> /dev/null | sed 's/\\"OnboardingEnabled\\":\\"true\\"/\\"OnboardingEnabled\\":\\"false\\"/g' > "$f"
    rm -f "$OWN/office.zip"
    if ! grep -q 'OnboardingEnabled\\":\\"false' "$f"; then rm -f "$f"; say "the tour of the office app was not found"; return 0; fi
    chown "$(stat -c '%u:%g' "$d")" "$d/no_backup" "$to" "$f"; chmod 771 "$d/no_backup"; chmod 700 "$to"; chmod 600 "$f"
    chcon "$(stat -c '%C' "$d")" "$d/no_backup" "$to" "$f" 2> /dev/null
    say "the office app opens without its tour"
}
pack_note() { grep -v -e "^$1 " -e "^$1\$" "$2" > "$2.new" 2> /dev/null; mv -f "$2.new" "$2"; }      # forgets it in this list

# The pages behind what is blocked do not open either, from wherever somebody asks for them: a shortcut of an icon, a widget,
# another app, another code of the dialer. Android itself remembers what is switched off, so only changes take time.
secrets() {     # the receivers of all other codes of the dialer (*#*#...#*#*)
    dumpsys package resolvers receiver 2> /dev/null | awk '
        /^ *[a-z_.A-Z0-9-]+:$/ { on = ($1 == "android_secret_code:") }
        on && $2 ~ /\// { print $2 }' | grep -v "^$PKG/" | sort -u
}
# the pages that should be switched off and are not, as Android sees it
parts_open() {
    [ -s "$OWN/parts" ] || return
    off=" $(echo $(for p in $(cut -d/ -f1 "$OWN/parts" | sort -u); do
        dumpsys package "$p" < /dev/null | awk '/disabledComponents:/ { on = 1; next } on && !/^ +[a-zA-Z0-9_.$]+$/ { on = 0 } on { print $1 }'; done)) "
    while read -r p; do
        c=${p#*/}; case "$c" in .*) c=${p%%/*}$c ;; esac
        case "$off" in *" $c "*) ;; *) echo "$p" ;; esac
    done < "$OWN/parts"
}
parts() {
    P=$OWN/parts; O=$OWN/others; touch "$P" "$O"
    # an app may switch its own pages on again (Settings does it with three of them): then they are switched off once more
    { echo -; parts_open; } > "$P.a"; grep -vxFf "$P.a" "$P" > "$P.b"; mv -f "$P.b" "$P"
    # (Google's services do it with the rows they give to the search, and the search remembers what it was told)
    grep -qi search "$P.a" && again=1 || again=
    # (a receiver that is switched off is not found again, so it is remembered)
    if holds locked; then { cat "$O"; secrets; } | sort -u > "$O.new"; else : > "$O.new"; fi; mv -f "$O.new" "$O"
    last=; now=
    { [ -f "$PARTS" ] && sort "$PARTS" | while read -r why part; do
          [ "$why" = "$last" ] || { last=$why; now=; holds "$why" && now=1; }
          [ -n "$now" ] && echo "$part"
      done
      cat "$O"
    } | sort -u > "$P.new"
    { echo -; cat "$P.new"; } > "$P.a"; { echo -; cat "$P"; } > "$P.b"      # (no list may be empty for grep -f)
    grep -vxFf "$P.a" "$P" | while read -r part; do pm default-state --user 0 "$part" < /dev/null > /dev/null 2>&1; done
    { grep -xFf "$P.a" "$P"
      grep -vxFf "$P.b" "$P.new" | while read -r part; do pm disable --user 0 "$part" < /dev/null > /dev/null 2>&1 && echo "$part"; done
    } | sort -u > "$P.c"
    mv -f "$P.c" "$P"; rm -f "$P.a" "$P.b" "$P.new"
    [ -n "$again" ] && finders_clear
    # and Settings is told which pages it has to leave alone (scripts/strip_patch/X.smali, turn)
    list=$(sed -n 's|^com.android.settings/||p' "$P" | tr '\n' ',')
    if [ -n "$list" ]; then settings put global f25_off ",$list"; else settings delete global f25_off; fi > /dev/null 2>&1
}
# a long press on the icon of the settings offers Wi-Fi and the use of data: an overlay without them
SHORTCUTS=org.f25.fix.noshortcuts
shortcuts() {
    w=disable; { blocked no_wifi || blocked no_data || blocked no_net; } && w=enable
    pm path $SHORTCUTS > /dev/null 2>&1 && cmd overlay $w --user 0 $SHORTCUTS > /dev/null 2>&1
}

# The mobile data; the phone app takes nothing from us, so our own app does it (MobileData). "off" is more than the switch: the
# phone service itself is told to connect no data, whatever the switch says. Calls (VoLTE) go on. It forgets this when it starts
# again or gets another SIM; then the app says it again, by itself (EditionReceiver).
data_to() { am broadcast --user 0 -f 0x20 -n "$PKG/.EditionReceiver" -a org.f25.settings.DATA --es to "$1"; }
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
RADIO="no_change_wifi_state no_config_wifi no_add_wifi_config no_config_mobile_networks no_bluetooth no_share_location no_config_location"
radios() {
    for item in $RADIO; do restrict $item 0; done
    turn wifi 'cmd wifi set-wifi-enabled enabled || svc wifi enable' 'cmd wifi set-wifi-enabled disabled || svc wifi disable' no_wifi no_net
    turn data 'data_to on' 'data_to off' no_data no_net
    turn bluetooth 'cmd bluetooth_manager enable' 'cmd bluetooth_manager disable' no_bluetooth
    turn location 'cmd location set-location-enabled true --user 0' 'cmd location set-location-enabled false --user 0' no_location
    turn camera 'cmd sensor_privacy disable 0 camera' 'cmd sensor_privacy enable 0 camera' no_camera
}

# Another edition may need the internet first, to download its filter: while the menu is open a blocked phone gets its networks back
lend() {
    [ "$(edition)" -ge 2 ] && [ ! -f "$OWN/filter_first" ] && [ ! -f "$OWN/lent" ] || return
    touch "$OWN/lent"; chip open
    [ -f "$DIR/edition" ] && { cat "$DIR/edition"; echo lent=1; } | give edition      # (the app leaves the data alone meanwhile)
    for item in $RADIO; do restrict $item 0; done
    blocked no_data || blocked no_net && data_to on
}
take_back() {
    [ -f "$OWN/lent" ] || return; rm -f "$OWN/lent"
    [ -f "$DIR/edition" ] && grep -v '^lent=' "$DIR/edition" | give edition
    radios; restrictions; chip
}

# what the app may know: the edition and what is blocked
tell() {
    [ -d "$DIR" ] || return 0
    {
        echo "edition=$(edition)"
        [ -f "$OWN/fresh" ] && echo "fresh=1"
        [ -s "$BACK" ] && echo "back=1"
        for i in $ITEMS; do blocked "$i" && echo "$i=1"; done
        blocked store && echo "dealer=$(val dealer)"
        [ "$(edition)" = 4 ] && [ "$(val player)" = 1 ] && echo "player=1"
        pack_index | grep -q '^[0-9]*a' && echo "music=1"          # the seller put a player in
        dev_on && echo "dev=1"
        apps_on && echo "apps=1"
        [ -n "$1" ] && echo "phase=$1"
        [ -n "$2" ] && echo "why=$2"
        [ -n "$3" ] && echo "owner=$3"
        [ -f "$OWN/filter_first" ] && echo "filter_first=1"
        [ -f "$OWN/lent" ] && echo "lent=1"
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
    pack
    office
    track
    [ "$1" = new ] || look_again                         # before the hiding: what it shows by mistake is hidden again at once
    apps $1
    sound
    shortcuts
    parts
    radios
    restrictions
    chip
    tiles $1
    say "edition $(edition) is in force, $(cut -d" " -f1 "$OWN/hidden" | sort -u | grep -c .) apps hidden"
}

# ---------- the filter, and the shop for kosher apps ----------
# An internet filter that manages the phone (Android's "device owner"): it cannot be removed or switched off. It is
# downloaded when it is chosen, so it is the newest one; the app looks who signed it before it says "choose". The shop for
# kosher apps is another one that manages the phone. There can be only one manager, and only the choice of another edition
# (the code of the seller) lets one go.
conf() { if [ "$1" = store ]; then echo "$STORE"; else echo "$FILTER"; fi; }
named() { val package "$(conf "$1")"; }
here() { [ -n "$(named "$1")" ] && pm path --user 0 "$(named "$1")" > /dev/null 2>&1; }
managed() { blocked filter || { blocked store && owns store; }; }          # what a manager hides is its own business
owns() { [ -n "$(named "$1")" ] && dpm list-owners 2> /dev/null | grep -q "$(named "$1")/"; }
owner() { CLASSPATH=$APP app_process / $PKG.Owner "$@" 2>&1; }      # f25/app: Owner.java

# One that was refused is still being taken from the list of administrators, and until that is over Android does not take it again.
# The same answer comes when there are accounts that Android has not counted yet: then it is told to count, and says so
set_owner() {
    asks=0
    while :; do
        out=$(dpm set-device-owner --user 0 "$1" 2>&1)
        case "$out" in
            ""|*Success*|*account*|*"already set"*|*"already has"*) return ;;
            *"Can't set package"*) [ $asks = 0 ] && owner accounts > /dev/null ;;
            # anything else is a phone that is not ready for it: it is asked for ten seconds
            *) [ $asks = 0 ] && say "not yet the manager: $out"; asks=$((asks + 1)) ;;
        esac
        asks=$((asks + 1)); [ $asks -ge 40 ] && return; sleep 0.5
    done
}

# manage filter|store: makes it the manager; WHY says what went wrong
manage() {
    admin=$(val admin "$(conf "$1")"); WHY=other
    [ -n "$admin" ] || return 1
    owns "$1" && return 0
    set_owner "$admin"
    case "$out" in
        *account*)
            # Android takes a manager on a phone with accounts only while the first questions of the phone are open. Whoever chose
            # this edition has read that the accounts stay and that it will manage the phone, so for this moment they are.
            was="$(settings get secure user_setup_complete) $(settings get global device_provisioned)"
            [ "$was" = "1 1" ] && : > "$OWN/asked"; sync        # switched off in this very moment, the next start closes them again
            settings put secure user_setup_complete 0; settings put global device_provisioned 0; owner setup > /dev/null
            set_owner "$admin"
            [ "${was% *}" = 1 ] && settings put secure user_setup_complete 1; [ "${was#* }" = 1 ] && settings put global device_provisioned 1
            owner setup > /dev/null; rm -f "$OWN/asked" ;;
    esac
    owns "$1" && { say "the $1 manages the phone"; return 0; }
    say "$1: $out"
    case "$out" in *account*) WHY=accounts ;; esac
    return 1
}
# release filter|store: it manages the phone no longer, and nothing that it had set stays
release() {
    out=$(owner release "$(named "$1")"); say "$1: $(echo $out | tail -c 900)"
    case "$out" in *released) ! owns "$1" ;; *) false ;; esac
}
# takes the app of a manager away that was released. If that fails, once more after the next start
leave() {
    [ -s "$OWN/leaving" ] || return 0
    restrict no_uninstall_apps 0; : > "$OWN/leaving.new"
    while read -r gone; do
        pm uninstall --user 0 "$gone" < /dev/null > /dev/null 2>&1
        pm path --user 0 "$gone" < /dev/null > /dev/null 2>&1 && { say "$gone is still here"; echo "$gone" >> "$OWN/leaving.new"; }
    done < "$OWN/leaving"
    mv -f "$OWN/leaving.new" "$OWN/leaving"; [ -s "$OWN/leaving" ] || rm -f "$OWN/leaving"
}

# give NAME STDIN: a file of ours for the app
give() {
    [ -d "$DIR" ] || return 0
    cat > "$DIR/.$1.tmp"; chown "$(stat -c '%u:%g' "$DIR")" "$DIR/.$1.tmp"; chmod 600 "$DIR/.$1.tmp"
    chcon "$(stat -c '%C' "$DIR")" "$DIR/.$1.tmp" 2> /dev/null
    mv -f "$DIR/.$1.tmp" "$DIR/$1"
}
get_step() { printf 'step=%s\npct=%s\nwhy=%s\nt=%s\n' "$1" "${2:-0}" "$3" "$(date +%s)" | give filter; }

# waits for the internet, then downloads; the list at the same address tells the size and the hash of the file. The shop for
# kosher apps has no such list, only its address: who signed the file is looked at in any case (EditionActivity.genuine)
filter_get() {
    me=$OWN/filter_get; echo "$$" > "$me"; mine() { [ "$(cat "$me" 2> /dev/null)" = "$$" ]; }
    from=$FILTER; [ "$1" = store ] && from=$STORE
    url=$(val url "$from"); name=$(val file "$from"); list=$(val list "$from"); f=$OWN/filter.apk
    # the seller may have put the shop in with the program: then no internet is needed
    if [ "$1" = store ] && pack_give "$(named store)"; then get_step ready 100; return; fi
    get_step offline
    n=0
    until about=$(if [ -n "$list" ]; then curl -fsSL --connect-timeout 8 --max-time 20 "$url/$list"; else curl -fsSLI --connect-timeout 8 --max-time 20 "$url/$name"; fi 2> /dev/null) && [ -n "$about" ]; do
        mine || return; n=$((n + 1)); [ $n -gt 600 ] && { get_step error 0 net; return; }; sleep 2
    done
    [ -n "$list" ] || about="{\"name\":\"$name\",\"size\":$(printf '%s' "$about" | tr -d '\r' | sed -n 's/^[Cc]ontent-[Ll]ength: *\([0-9]*\)$/\1/p' | tail -1),\"sha256\":\"$(printf '%064d' 0)\"}"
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
    if [ -n "$list" ] && [ "$(sha256sum "$f" | cut -c1-64)" != "$sum" ]; then say "filter: the file is damaged"; rm -f "$f"; get_step error 0 sum; return; fi
    give filter.apk < "$f"; rm -f "$f"
    get_step ready 100
}

# put filter|store: installs the file the app looked at; WHY says what went wrong
put() {
    f=$DIR/filter.apk; WHY=other
    for item in no_install_apps no_install_unknown_sources no_install_unknown_sources_globally; do restrict $item 0; done
    if [ -s "$f" ]; then
        out=$(pm install --user 0 -r --bypass-low-target-sdk-block -S "$(stat -c %s "$f")" < "$f" 2>&1); rm -f "$f"
        # (an app that brought itself up to date is newer than the file, and stays)
        case "$out" in *Success*|*VERSION_DOWNGRADE*) ;; *) say "$1: $out"; return 1 ;; esac
    fi
    here "$1" || { WHY=no_file; return 1; }
}
filter_install() {
    owns filter && return 0
    put filter && manage filter || return 1
    p=$(named filter)
    # what the filter itself does after it was made the manager from a computer or with root
    pm grant --user 0 "$p" android.permission.WRITE_SECURE_SETTINGS > /dev/null 2>&1
    pm grant --user 0 "$p" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1
    page=$(val ready "$FILTER"); [ -n "$page" ] && am start --user 0 -a android.app.action.ADMIN_POLICY_COMPLIANCE -n "$page" > /dev/null 2>&1
    touch "$OWN/filter_open"
}

# The shop for kosher apps. Only its newer versions can manage a phone; an older one guards itself, and its own questions ask for
# what it needs. Here that one gets only what Android would not let it ask for in an app that did not come from a shop.
store_install() {
    put store || return 1
    p=$(named store)
    for op in REQUEST_INSTALL_PACKAGES ACCESS_RESTRICTED_SETTINGS; do cmd appops set --user 0 "$p" $op allow > /dev/null 2>&1; done
    if store_can; then store_manage || return 1; fi
    touch "$OWN/filter_open"
    say "the shop for kosher apps is installed"
}
# (a phone that has just started may not answer in time, and that looks like an old version: it is asked for some seconds)
store_can() {
    a=$(val admin "$STORE"); [ -n "$a" ] && here store || return 1
    for i in 1 2 3 4 5 6; do dumpsys package "$(named store)" 2> /dev/null | grep -qF "${a#*/}" && return 0; sleep 0.5; done
    say "this version of the shop cannot manage a phone"; return 1
}
# "managed" is 2 once it had the phone and all that its maker gives it: what its maker lets go after that stays free. Until then
# every start tries again (a phone from before update 28, or one where Android refused), and once more after some minutes
store_try() {
    [ "$(cat "$OWN/managed" 2> /dev/null)" = 2 ] && return
    if owns store; then store_grant; elif store_can; then store_manage; fi
}
# and what the installing program of its maker gives it from a computer
store_manage() {
    manage store || return 1
    store_grant
}
store_grant() {
    p=$(named store); echo 2 > "$OWN/managed"
    for g in WRITE_SECURE_SETTINGS PACKAGE_USAGE_STATS POST_NOTIFICATIONS READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do
        pm grant --user 0 "$p" android.permission.$g > /dev/null 2>&1
    done
    for op in GET_USAGE_STATS SYSTEM_ALERT_WINDOW MANAGE_EXTERNAL_STORAGE WRITE_SETTINGS RUN_ANY_IN_BACKGROUND RUN_IN_BACKGROUND POST_NOTIFICATION; do cmd appops set --user 0 "$p" $op allow > /dev/null 2>&1; done
    cmd deviceidle whitelist "+$p" > /dev/null 2>&1
    u=$(dumpsys package "$p" 2> /dev/null | sed -n 's/.*[uU]\(serId\|id\)=\([0-9]*\).*/\2/p' | head -1)
    [ -n "$u" ] && cmd netpolicy add restrict-background-whitelist "$u" > /dev/null 2>&1
    settings put global guest_user_enabled 0 > /dev/null 2>&1; settings put global user_switcher_enabled 0 > /dev/null 2>&1
    settings put global add_users_when_locked 0 > /dev/null 2>&1
    g=$(val guard "$STORE"); [ -n "$g" ] && service_on "$g"
    return 0
}
# after a start. A change of the edition that was cut off in the middle (an empty battery): the old edition holds, so its manager
# does too. And a shop that brought itself up to date, to a version that can manage the phone, does so from now on.
# Android takes a manager only when the apps of the phone may read their own files. After a start that is some seconds later, and in
# a phone with a code on its screen only when somebody typed it: then this waits for it, and the start goes on.
unlocked() { case "$(am get-started-user-state 0 2> /dev/null)" in BOOTING*|*_LOCKED*|*_UNLOCKING*) false ;; *) true ;; esac; }
wanted() { [ -f "$OWN/switching" ] || { blocked store && [ ! -f "$OWN/filter_first" ] && [ "$(cat "$OWN/managed" 2> /dev/null)" != 2 ]; }; }
managers() {
    [ -f "$OWN/asked" ] && { provisioned; owner setup > /dev/null; rm -f "$OWN/asked"; }
    n=0; while wanted && ! unlocked; do
        n=$((n + 1)); [ $n -le 20 ] || { [ -n "$F25ED_STAY" ] || setsid sh "$0" managers > /dev/null 2>&1 < /dev/null &
            say "the manager waits for the code of the screen"; return; }
        sleep 0.5
    done
    if [ -f "$OWN/switching" ]; then
        blocked filter && here filter && manage filter
        blocked store && here store && store_can && store_manage
        [ -f "$OWN/filter_first" ] || provisioned
        rm -f "$OWN/switching"
    elif blocked store && [ ! -f "$OWN/filter_first" ]; then
        store_try
    fi
    leave
}
fetched_install() { if [ "$1" = store ]; then store_install; else filter_install; fi; }

# The number of the marketer, who gets the customer that signs up on this phone. It is a field of the shop's own page; a
# service of our app writes it there (DealerService) and switches itself off when the page is done.
FILLER=$PKG/$PKG.DealerService
number() { case "$1" in *[!0-9]*|?????*) ;; *) echo "$1" ;; esac; }      # the shop takes four digits at most for a marketer
dealer_on() {
    [ -n "$(val dealer)" ] || return 0
    pm enable --user 0 $PKG/.DealerService > /dev/null 2>&1
    service_on "$FILLER"
}
service_on() {      # an accessibility service, beside those that are on
    # (it is one list, and Android and the other half of this script write to it too: at the first start of a phone with the shop
    # as its manager, its guard and the service that writes the marketer's number came at once, and one was lost. So it is
    # looked at again, and counts only when it is there twice in a row)
    tries=0; seen=0
    while [ $tries -lt 10 ] && [ $seen -lt 2 ]; do
        tries=$((tries + 1)); on=$(settings get secure enabled_accessibility_services 2> /dev/null); [ "$on" = null ] && on=
        case ":$on:" in
            *":$1:"*) seen=$((seen + 1)) ;;
            *) seen=0; settings put secure enabled_accessibility_services "${on:+$on:}$1" > /dev/null 2>&1 ;;
        esac
        [ $seen -lt 2 ] && sleep 1
    done
    settings put secure accessibility_enabled 1 > /dev/null 2>&1
}
# The shop has a basic version that costs nothing, for the phones of marketers it agreed that with. Its app knows such a phone by a
# file of the system, /system/etc/fk, and then signs the customer up without the page of the payment. Here that is a link, and it
# leads to something only on a phone that was sold with this shop and with the number of a marketer.
track() {
    if blocked store && [ -n "$(val dealer)" ]; then
        [ -e "$FREE" ] || { : > "$FREE"; chmod 644 "$FREE"; chcon u:object_r:system_file:s0 "$FREE" 2> /dev/null; }
    else rm -f "$FREE"; fi
}

# once, when the questions of the new phone are over: the filter's own page, where the customer signs in
filter_show() {
    [ -f "$OWN/filter_open" ] || return
    n=0
    until [ "$(settings get secure user_setup_complete)" = 1 ]; do n=$((n + 1)); [ $n -gt 1200 ] && return; sleep 3; done
    sleep 4; rm -f "$OWN/filter_open"
    page=$(val open "$FILTER"); blocked store && { page=$(val open "$STORE"); dealer_on; }
    am start --user 0 -n "$page" > /dev/null 2>&1
}

# ---------- the first start ----------
WIZARDS="com.google.android.setupwizard com.google.android.pixel.setupwizard org.lineageos.setupwizard"
used_before() {
    for f in packages.xml packages.xml.reservecopy packages-backup.xml packages.list users/0/settings_global.xml users/0/settings_secure.xml; do
        [ -e "$SYS/$f" ] && return 0
    done
    return 1
}
# An empty phone begins in Hebrew. Android reads the language when it starts, so this comes before it (f25d.rc). A language that
# somebody chose stays, and the usual questions of a new phone still ask for it. But a kosher phone is not asked: it stayed English.
language() {
    [ -n "$(getprop persist.sys.locale)" ] || used_before && return
    setprop persist.sys.locale he-IL; say "an empty phone: it begins in Hebrew"
}
# (the last word is needed: a loop that went round once ends with the answer of its last test, which is "no". Without it nothing
# below was done on a real phone, and Google's questions were on the screen for more than a minute)
packages_up() { n=0; until pm path android > /dev/null 2>&1; do sleep 0.3; n=$((n + 1)); [ $n -gt 6000 ] && return 1; done; return 0; }
# a service of Google's that needs a part this system does not have. f25d.sh switches it off for good (pcs_apply), but at a first
# start that came five seconds after its first crash
pcs_off() { pm disable com.google.android.as.oss/com.google.android.apps.miphone.astrea.grpc.AstreaGrpcService > /dev/null 2>&1; }
# our page instead of the usual questions of a new phone: it is the home screen, so nothing else can be reached
page_first() { wizard_off; pm enable --user 0 "$HOME_PAGE" > /dev/null 2>&1; }
# (nothing may cover it: the key of the recent apps did. With a word after it, on a phone that is not closed yet, the shade with
# the quick settings stays shut too. This lasts until the restart, which follows every such page)
page_show() {
    page_first
    cmd statusbar send-disable-flag recents ${1:+statusbar-expansion quick-settings} > /dev/null 2>&1
    cmd package set-home-activity --user 0 "$HOME_PAGE" > /dev/null 2>&1
    am start --user 0 -n "$PKG/.EditionActivity" > /dev/null 2>&1
}
page_gone() { pm disable --user 0 "$HOME_PAGE" > /dev/null 2>&1; }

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
            rm -f "$OWN/parts" /data/system/users/0/package-restrictions.xml /data/system/users/0/package-restrictions.xml.reservecopy \
                /data/system/users/0/package-restrictions-backup.xml
            sync; say "Android did not start: all hidden apps are shown again"
            return
        fi
        sleep 2; n=$((n + 1))
    done
}

# The computer of the shop kept what was on the phone before it erased it, and wants to put it back. Together with the word that
# the phone is new it left the key it is known by (KEYFILE): that computer alone is let in, by the cable, from the first start until
# it says that it is done, or until an edition is chosen. (Whoever can write that word has the whole phone in their hands anyway)
KEYFILE=${NEW%/*}/key
BACK=$OWN/back
COMPUTERS=${F25ED_COMPUTERS:-/data/misc/adb/adb_keys}
back_key() {    # the line of 4096 bytes is empty unless the program wrote its key into it
    k=$(head -c 1024 "$KEYFILE" 2> /dev/null | head -n 1 | cut -d' ' -f1); rm -f "$KEYFILE"
    case "$k" in *[!A-Za-z0-9+/=]*) return ;; esac
    [ ${#k} -ge 600 ] && [ ${#k} -le 900 ] && echo "$k" > "$BACK"
}
back_open() {
    [ -s "$BACK" ] || return
    echo "$(cat "$BACK") shop" > "$COMPUTERS"; chown system:shell "$COMPUTERS"; chmod 640 "$COMPUTERS"; restorecon "$COMPUTERS" 2> /dev/null
    setprop persist.sys.usb.config adb; say "the computer that flashed this phone may put back what was on it"
}
back_ready() {      # Android is up: now there is somewhere to put it
    [ -s "$BACK" ] || return
    settings put global adb_enabled 1
    n=0; until [ -d "${F25ED_FILES:-/storage/emulated/0}/Android" ] || [ $n -ge 60 ]; do sleep 1; n=$((n + 1)); done
    setprop debug.f25.back ready
    n=0; while [ -s "$BACK" ] && [ -f "$OWN/fresh" ] && [ "$(getprop debug.f25.back)" != done ] && [ $n -lt 7200 ]; do sleep 1; n=$((n + 1)); done
    [ -s "$BACK" ] && back_close && tell
}
back_close() {
    [ -e "$BACK" ] || return 1
    rm -f "$BACK" "$COMPUTERS"
    settings put global adb_enabled 0; settings put global adb_wifi_enabled 0
    setprop persist.sys.usb.config none; setprop debug.f25.back over
    say "no computer is let in any more"
}

early() {
    # counts once, for this start only: otherwise the next factory reset would open a kosher phone
    flashed=; [ -e "$NEW" ] && { rm -f "$NEW"; sync; [ -e "$NEW" ] || flashed=1; }
    { [ -n "$flashed" ] && [ ! -s "$ST" ] && ! used_before; } || rm -f "$KEYFILE"
    if [ -s "$ST" ]; then shut; guard; return; fi
    mkdir -p "$OWN"
    [ -n "$flashed" ] && ! used_before && { rm -f "$KEEP/edition"; say "flashed by a computer: like out of the box"; back_key; }
    if [ ! -f "$OWN/fresh" ] && used_before; then
        printf 'edition=0\nend=1\n' > "$OWN/w"; save "$OWN/w"; rm -f "$OWN/w"
        say "a phone in use: nothing is changed"; return
    fi
    # an empty phone: this system comes with debugging switched on, so a computer could come in before the edition is in force
    setprop persist.sys.usb.config none
    if [ -f "$OWN/fresh" ]; then :                       # switched off before an edition was chosen
    elif valid "$KEEP/edition" && [ "$(val edition "$KEEP/edition")" != 0 ]; then
        cp "$KEEP/edition" "$ST"; touch "$OWN/reset"
        say "after a factory reset: edition $(edition) again"
        { blocked filter || blocked store; } && touch "$OWN/filter_first"      # the reset removed it: it comes before anything else
        shut
        packages_up || return
        if [ -f "$OWN/filter_first" ] || strict; then page_first; fi
        pcs_off
        return
    else
        touch "$OWN/fresh"; say "first start: an edition has to be chosen"
    fi
    back_open
    packages_up || return
    page_first
    pcs_off
}
wizard_off() { for w in $WIZARDS; do pm path $w > /dev/null 2>&1 && pm disable-user --user 0 $w > /dev/null 2>&1; done; }
wizard_on() { for w in $WIZARDS; do pm enable --user 0 $w > /dev/null 2>&1; done; }

boot() {
    # what a code opened ended with the restart (dev_on, apps_on)
    rm -f "$OWN"/open_* "$OWN/lent"
    pm grant --user 0 $PKG android.permission.PROCESS_OUTGOING_CALLS > /dev/null 2>&1      # EditionReceiver: a code that was called
    # The clock on the screen that is off: this system comes with it, but in these phones the whole screen has to shine for it,
    # and that empties the battery. A new phone begins without it; whoever wants it switches it on.
    if [ -f "$OWN/fresh" ] || [ -f "$OWN/reset" ]; then
        [ "$(settings get secure doze_always_on)" = null ] && settings put secure doze_always_on 0
    fi
    if [ -f "$OWN/fresh" ]; then
        tell
        page_show                                        # the choice is the home screen of this phone until it is made
        volte                                            # takes effect with the restart after the choice
        back_ready &
        return
    fi
    # the copy that survives a factory reset is there too
    [ "$(edition)" = 0 ] || cmp -s "$ST" "$KEEP/edition" || { cp "$ST" "$OWN/w"; save "$OWN/w"; rm -f "$OWN/w"; }
    # a kosher phone after a factory reset has all its apps again: nobody sees them until they are closed, and then it restarts
    new=; if [ -f "$OWN/reset" ] && strict; then tell working; page_show closing; new=1; fi
    volte && [ ! -f "$OWN/volte" ] && { touch "$OWN/volte"; new=1; }      # a restart for it, once
    managers
    enforce
    if [ -f "$OWN/filter_first" ]; then tell; page_show closing; return; fi
    if [ -f "$OWN/reset" ]; then strict && { provisioned; page_gone; }; rm -f "$OWN/reset"; fi
    [ -n "$new" ] && { restart; return; }
    tell
    [ "$(edition)" -ge 2 ] && later 240                  # Google's services put themselves in order after the start
    filter_show &
    [ -n "$F25ED_STAY" ] || setsid sh "$0" questions > /dev/null 2>&1 < /dev/null &
    volte_apn &
    if [ -n "$F25ED_STAY" ]; then calls; else setsid sh "$0" calls > /dev/null 2>&1 < /dev/null & fi
}
provisioned() { settings put global device_provisioned 1; settings put secure user_setup_complete 1; }

# The first questions of a phone are an app of Google. Where it ended without having said so, or could not run at all, Android
# believes for ever that the phone is new: the home page of its settings then closes by itself, and no page of a filter opens.
# So when somebody has stood on the home screen for two minutes and nobody asks, the questions are over. The same goes for the page of
# the filter: it opens by itself, and waits for somebody to sign in.
questions() {
    n=0; a=$(named store); b=$(named filter)
    until [ "$(settings get secure user_setup_complete)" = 1 ]; do
        case "$(dumpsys activity activities 2> /dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity')" in
            *.launcher3/*|*launcher/*|*" ${a:-none}/"*|*" ${b:-none}/"*) n=$((n + 1)) ;;
            *) n=0 ;;
        esac
        [ $n -ge 9 ] && { say "the first questions are not asked by anybody, so they are over"; provisioned; return; }
        sleep "${F25ED_WAIT:-15}"
    done
}

# ---------- the check ----------
# What is really in force, looked up afresh, for the page that shows it (CheckActivity). The app looks at the blocks by itself;
# here is what only root can see.
yes() { if "$@" > /dev/null 2>&1; then echo 1; else echo 0; fi; }
facts() {
    echo "uid=$(id -u)"; echo "domain=$(id -Z 2> /dev/null)"
    if [ -d /data/adb/magisk ]; then echo magisk=1; else echo magisk=0; fi
    { offline || blocked no_wifi || blocked no_data; } && {
        ok=1
        for t in iptables ip6tables; do
            $t -w -S f25net 2> /dev/null | grep -q -- '-j REJECT' || ok=0
            { $t -w -S oem_out; $t -w -S OUTPUT; } 2> /dev/null | grep -q -- '-j f25net' || ok=0
        done
        echo "wall=$ok"
    }
    { offline || blocked no_hotspot; } && {
        ok=1; for t in iptables ip6tables; do $t -w -S f25fwd 2> /dev/null | grep -q -- '-j REJECT' || ok=0; done; echo "through=$ok"
    }
    [ -e "$WMT" ] && if [ "$(stat -c %a "$WMT")" = 0 ]; then echo chip=1; else echo chip=0; fi
    # the pages that were switched off: does Android say so too?
    n=0; for p in $(parts_open); do say "check: $p is open"; n=$((n + 1)); done
    echo "parts=$(grep -c . "$OWN/parts" 2> /dev/null)"; echo "parts_left=$n"
    echo "wifi=$(yes sh -c 'cmd wifi status | head -1 | grep -qi enabled')"
    seen=" $(echo $(pm list packages --user 0 2> /dev/null | sed 's/^package://')) "; lost=0
    [ -f "$OWN/hidden" ] && while read -r p w; do case "$seen" in *" $p "*) say "check: $p is not hidden"; lost=$((lost + 1)) ;; esac; done < "$OWN/hidden"
    echo "hidden=$(cut -d' ' -f1 "$OWN/hidden" 2> /dev/null | sort -u | grep -c .)"; echo "shown=$lost"
    if [ "$(settings get global f25_hide)" = null ]; then echo rows=0; else echo "rows=$(settings get global f25_hide | tr ',' '\n' | grep -c .)"; fi
    t=0; here=",$(settings get secure sysui_qs_tiles),$(offered),"; for i in $(tiles_gone); do case "$here" in *",$i,"*) t=$((t + 1)) ;; esac; done; echo "tiles=$t"
    echo "keep=$(yes cmp "$ST" "$KEEP/edition")"
    echo "adb=$(settings get global adb_enabled)"
    blocked filter && echo "filter=$(yes owns filter)"
    blocked store && { echo "store=$(yes here store)"; echo "store_owns=$(yes owns store)"; }
    blocked no_gms && echo "gms=$(yes gms_cut)"
    # VoLTE: is its part here, and is the phone connected to the network of the calls
    mediatek && echo "ims=$(yes pm path com.mediatek.ims)"
    echo "ims_on=$(yes sh -c "dumpsys connectivity | grep 'NetworkAgentInfo{' | grep -i 'extra: ims' | grep -q CONNECTED")"
    echo "sim=$(getprop gsm.sim.state)"
    echo "t=$(date +%s)"
}

# ---------- what a code opens ----------
# a word to the person at the phone; the app knows the words (EditionReceiver)
toast() { am broadcast --user 0 -f 0x20 -n "$PKG/.EditionReceiver" -a org.f25.settings.SAY --es what "$1" --ei n "${2:-0}" > /dev/null 2>&1; }
# in SECONDS: what was opened is closed again, also when nobody does it
later() { [ -n "$F25ED_STAY" ] || setsid sh -c "sleep $1; sh $0 late" > /dev/null 2>&1 < /dev/null & }
late() {
    [ -f "$OWN/open_apps" ] && ! apps_on && apps_close
    [ -f "$OWN/open_reset" ] && ! opened reset 600 && { rm -f "$OWN/open_reset"; rule no_factory_reset no_reset; }
    [ -f "$OWN/lent" ] && ! allowed && { rm -f "$OWN/filter_get"; take_back; }
    [ ! -f "$OWN/switching" ] && wanted && unlocked && store_try
    # and what an app switched on again after the start
    [ "$(edition)" -ge 2 ] && [ -n "$(parts_open)" ] && { parts; say "parts were switched on again; closed"; }
}

dial() {
    left=$(locked) && { say "a code while the codes are locked"; toast locked "$left"; return; }
    for name in menu dev reset apps none; do code_is "$1" $name && break; done
    [ $name = none ] && { missed; return; }
    rm -f "$TRIES"; say "the code: $name"
    case $name in
        menu)                                            # the choice again, as on the first day. The old edition holds until then
            open_up menu; tell open
            am start --user 0 -f 0x10008000 -n "$PKG/.EditionActivity" > /dev/null 2>&1
            # before the last question it says who will be let go. Android takes its time to answer this
            for m in filter store; do owns $m && tell open "" $m; done
            later 610 ;;
        dev)
            if [ "$(edition)" -lt 2 ]; then toast dev_free; return; fi
            if dev_on; then rm -f "$OWN/open_dev"; else open_up dev; fi
            dev_apply; parts; tell
            if dev_on; then toast dev_on; else toast dev_off; fi ;;
        reset)                                           # Android's own page, which asks once more
            open_up reset; restrict no_factory_reset 0
            am start --user 0 -f 0x10008000 -n 'com.android.settings/.Settings$FactoryResetActivity' > /dev/null 2>&1
            later 610 ;;
        apps)
            if ! blocked no_apk && ! blocked no_install; then toast apps_free; return; fi
            if apps_on; then apps_close; toast apps_off; return; fi
            open_up apps; installing; tell
            # a computer on the cable sees the files of the phone, and a card or a USB stick is read
            svc usb setScreenUnlockedFunctions mtp > /dev/null 2>&1; svc usb setFunctions mtp > /dev/null 2>&1
            storage mount
            am start --user 0 -f 0x10008000 -n "$PKG/.InstallActivity" > /dev/null 2>&1
            later 3610 ;;
    esac
}

# ---------- installing, by the code ----------
storage() { sm list-volumes public 2> /dev/null | while read -r id state rest; do sm "$1" "$id" < /dev/null > /dev/null 2>&1; done; }
apps_close() {
    rm -f "$OWN/open_apps" "$DIR/app.apk"; rm -rf "${OWN:?}/parts_of"
    blocked no_usb && storage unmount
    svc usb setScreenUnlockedFunctions > /dev/null 2>&1; svc usb setFunctions > /dev/null 2>&1
    installing; tell
}
# the files that can be installed: "size path"
apks() {
    for d in ${F25ED_FILES:-/data/media/0 /mnt/media_rw/*}; do
        [ -d "$d" ] && find "$d" -maxdepth 6 -type f \( -iname '*.apk' -o -iname '*.apks' -o -iname '*.xapk' -o -iname '*.apkm' -o -iname '*.apk+' -o -iname '*.apk_' \) ! -path '*/.*' 2> /dev/null
    done | head -100 | while IFS= read -r f; do echo "$(stat -c %s "$f") $f"; done
}
# Many sites give an app in parts, packed into one file (.apks, .xapk, .apkm, .apk+). Its parts go to a folder, all but those for
# other processors; "base" is the one that is the app itself.
inside() { unzip -l "$1" 2> /dev/null | sed -n 's/^ *[0-9][0-9]* .*[0-9][0-9]:[0-9][0-9] *//p'; }
parts_of() {
    d=$OWN/parts_of; rm -rf "${d:?}"; base=
    inside "$1" > "$OWN/inside"
    grep -qxF AndroidManifest.xml "$OWN/inside" && { rm -f "$OWN/inside"; return 1; }
    mkdir -p "$d"
    grep '\.apk$' "$OWN/inside" | grep -v '[][*?\\]' | while IFS= read -r x; do
        n=${x##*/}
        case "$n" in
            *arm64_v8a*) ;;
            *armeabi*|*x86*|*mips*|*riscv*) continue ;;
        esac
        unzip -p "$1" "$x" > "$d/$n" 2> /dev/null; [ -s "$d/$n" ] || rm -f "$d/$n"
    done
    rm -f "$OWN/inside"
    [ -s "$d/base.apk" ] && base=$d/base.apk
    [ -n "$base" ] || for x in "$d"/*.apk; do case "${x##*/}" in split_*|config.*|*.config.*) ;; *) [ -s "$x" ] && base=$x && break ;; esac; done
    [ -n "$base" ] || { rm -rf "${d:?}"; return 1; }
}
# puts the file where the app can look into it, and later installs the one it looked at. Android may ask Google about it: without
# internet that takes a few seconds.
app_look() {
    want=$1; rm -rf "${OWN:?}/parts_of"
    if apks | cut -d' ' -f2- | grep -qxF "$want"; then
        if parts_of "$want"; then give app.apk < "$base"; else give app.apk < "$want"; fi
    fi
    { echo "t=$(date +%s)"; [ -s "$DIR/app.apk" ] && echo "path=$want"; } | give app
}
app_put() {
    f=$DIR/app.apk; app=$1; case "$app" in ''|*[!A-Za-z0-9._]*) app=none ;; esac      # (apps uses p itself)
    if [ -d "$OWN/parts_of" ]; then parts_put "$OWN/parts_of"; rm -rf "${OWN:?}/parts_of"
    else out=$(pm install --user 0 -r --bypass-low-target-sdk-block -i $PKG -S "$(stat -c %s "$f")" < "$f" 2>&1); fi
    rm -f "$f"
    case "$out" in
        *Success*)
            grep -qxF "$app" "$OWN/allowed" 2> /dev/null || echo "$app" >> "$OWN/allowed"
            apps                                         # a browser that was installed is hidden like any other
            [ "$app" = $OFFICE ] && office
            if grep -q "^$app " "$OWN/hidden"; then why=hidden; else why=ok; fi ;;
        *) why=$(printf '%s' "$out" | sed -n 's/.*\[\([A-Z_]*\).*/\1/p' | head -1); why=${why:-other} ;;
    esac
    say "installing $app: $why"
    { echo "t=$(date +%s)"; echo "done=$why"; } | give app
}

# ---------- requests of the app ----------
request() {
    q=$OWN/req; mv -f "$DIR/edition.req" "$q" 2> /dev/null || return
    act=$(val act "$q")
    case "$act" in
        dial) key=$(val key "$q"); rm -f "$q"; dial "$key" ;;      # *#*#CODE#*#* in the dialer
        apps_list) apps_on && apks | give apks ;;
        apps_look) apps_on && app_look "$(val path "$q")" ;;
        apps_put) apps_on && app_put "$(val package "$q")" ;;
        cleared) office ;;                                 # the customer emptied the app; it is as on its first day
        apps_close) apps_on && { apps_close; toast apps_off; } ;;
        choose) choose "$q" ;;
        check) facts | give check ;;
        dealer)                                          # another number of a marketer, by the code of the choice
            if allowed && blocked store; then
                who=$(number "$(val dealer "$q")"); w=$OWN/w
                { grep -vE '^(dealer|end)=' "$ST"; [ -n "$who" ] && echo "dealer=$who"; echo "end=1"; } > "$w"
                save "$w"; rm -f "$w"; track; dealer_on; tell open
            else tell refused; fi ;;
        close) rm -f "$OWN/open_menu"; take_back; tell ;;
        back_stop) back_close && tell ;;                   # somebody at the phone does not wait for the computer
        # only while a choice is open, or while a phone waits for its filter
        filter_get)
            from=$(val from "$q")                            # now: the request is gone before the background gets to it
            { allowed || [ -f "$OWN/filter_first" ]; } && { lend; true; } && setsid sh "$0" filter-get "$from" > /dev/null 2>&1 < /dev/null & ;;
        filter_stop) rm -f "$OWN/filter_get"; take_back ;;
        filter_again)
            if [ -f "$OWN/filter_first" ]; then
                tell working
                if fetched_install "$(blocked store && echo store)"; then
                    rm -f "$OWN/filter_first" "$OWN/reset"
                    if blocked no_gms; then provisioned; else wizard_on; fi
                    page_gone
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
allowed() { [ -f "$OWN/fresh" ] || opened menu 600; }

choose() {
    allowed || { say "refused: the menu is not open"; tell refused; return; }
    back_close
    e=$(val want "$1"); case "$e" in [1-6]) ;; *) tell refused; return ;; esac
    who=$(number "$(val dealer "$1")")
    w=$OWN/w
    {
        echo "edition=$e"
        [ "$e" = 3 ] && [ "$(val no_sms "$1")" = 1 ] && echo "no_sms=1"
        [ "$e" = 4 ] && [ "$(val player "$1")" = 1 ] && echo "player=1"
        if [ "$e" = 2 ]; then for i in $ITEMS; do [ $i != store ] && [ "$(val "$i" "$1")" = 1 ] && echo "$i=1"; done; fi
        [ "$e" = 6 ] && [ -n "$who" ] && echo "dealer=$who"
        echo "end=1"
    } > "$w"
    # who manages the phone from now on, and who did until now. If one of them cannot come or go, nothing changes
    to=; if [ "$e" = 6 ]; then to=store; elif [ "$e" = 5 ] || grep -q '^filter=1$' "$w"; then to=filter; fi
    old=; for m in filter store; do [ $m != "$to" ] && here $m && { owns $m || blocked $m; } && old="$old $m"; done
    [ -n "$to$old" ] && tell working
    if [ -n "$old" ]; then
        if [ -n "$to" ] && ! here $to && [ ! -s "$DIR/filter.apk" ]; then rm -f "$w"; tell filter_failed no_file; return; fi
        touch "$OWN/switching"; sync
        for m in $old; do release $m || { rm -f "$w"; stay; tell release_failed; return; }; done
    fi
    if [ -n "$to" ] && ! fetched_install $to; then rm -f "$w"; no=$WHY; stay; tell filter_failed "$no"; return; fi
    first=0; [ -f "$OWN/fresh" ] && first=1
    rm -f "$OWN/leaving"; [ -n "$old" ] && for m in $old; do named $m; done > "$OWN/leaving"
    save "$w"; rm -f "$w" "$OWN"/open_* "$OWN/lent" "$OWN/switching"
    if ! valid "$ST"; then say "the state could not be saved"; tell failed; return; fi
    tell working
    say "edition $e was chosen"; echo 1 > "$OWN/look"; cp "$OWN/parts" "$OWN/parts.was" 2> /dev/null
    leave
    enforce new
    [ "$e" = 6 ] || rm -f "$OWN/managed"
    [ -f "$OWN/filter_first" ] && { first=1; rm -f "$OWN/filter_first" "$OWN/reset"; }
    if [ $first = 1 ]; then
        # the usual questions of a new phone follow, unless their app is blocked
        if strict || blocked no_gms; then provisioned; else wizard_on; fi
        page_gone
        rm -f "$OWN/fresh"
    fi
    restart
}
# the edition does not change after all: the manager it has manages again, and what was opened for the other one is closed
stay() {
    rm -f "$DIR/filter.apk" "$OWN/lent"
    if [ -n "$old" ]; then
        for m in $old; do blocked $m && ! owns $m && if [ $m = filter ]; then filter_install; elif store_can; then store_manage; fi; done
        enforce new
        rm -f "$OWN/switching"
    else enforce; fi
}
restart() {
    tell restarting
    written
    sync; sleep 3
    [ -n "$F25ED_STAY" ] || svc power reboot || reboot
}

case "$1" in
    language) language ;;
    early) early ;;
    boot) boot ;;
    request) request ;;
    filter-get) filter_get "$2" ;;
    check) facts ;;
    late) late ;;
    managers) until unlocked; do sleep 2; done; managers ;;
    calls) calls ;;
    questions) questions ;;
    is) shift; for i in "$@"; do blocked "$i" && exit 0; done; exit 1 ;;
    show) echo "edition $(edition)"; for i in $ITEMS; do blocked "$i" && echo "  $i"; done; echo "hidden:"; cat "$OWN/hidden" 2> /dev/null ;;
    *) sed -n '2,14p' "$0" ;;
esac
exit 0
