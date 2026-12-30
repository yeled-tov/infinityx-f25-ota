#!/system/bin/sh
# f25d - applies the choices made in the "F25 settings" app (org.f25.settings).
# Started by /system/etc/init/f25d.rc as root in the phh service domain.
# The app only writes "key=number" lines; every value is range-checked here before it is used.
#
#   f25d.sh watch          apply now, finish a pending update, then re-apply whenever the app saves (inotifyd)
#   f25d.sh apply          apply once
#   f25d.sh unlocked       the user's storage was opened: apply what is kept there
#   f25d.sh commit         finish an update by hand (root shell)
#   f25d.sh boot-commit    early in the boot: finish an update that just booted, then restart by itself
#   f25d.sh install        install the newest update by hand (root shell)
#   f25d.sh key ACTION ARG run an action of the key settings (called by f25keys)
#   f25d.sh charge-loop N  hold the battery at N percent (started and stopped by charge_apply)
#   f25d.sh wifi-loop      tell the app when the Wi-Fi network changes (started and stopped by wifi_apply)
#   f25d.sh hold-loop N    choose what a long press on the navigation handle opens (started and stopped by hold_apply)
#   f25d.sh EVENT DIR FILE (called by inotifyd)

# the phone this runs on: the Qin F25, or the Qin F21 Pro. Each has an image of its own beside every update
# and its own changelog and number
PHONE=F25; UPDATE=f25-update.txt NEWS=f25-changelog.txt
[ "$(getprop ro.board.platform)" = mt6761 ] && { PHONE=F21; UPDATE=f21-update.txt NEWS=f21-changelog.txt; }

PKG=org.f25.settings
DIR=/data/user_de/0/$PKG/files
CONF=$DIR/f25.conf
STATUS=$DIR/status
SRC=/vendor/etc/audio_param/Speech_AudioParam.xml
DSTDIR=/data/vendor/audiohal/audio_param
DST=$DSTDIR/Speech_AudioParam.xml
TREBLE=/data/data/me.phh.treble.app/shared_prefs/me.phh.treble.app_preferences.xml
PCS=com.google.android.as.oss/com.google.android.apps.miphone.astrea.grpc.AstreaGrpcService
GSA=com.google.android.googlequicksearchbox
GSA_ENTRY='"com.google.android.googlequicksearchbox":{"MANUFACTURER":"Google","BRAND":"google","MODEL":"Pixel 9 Pro","DEVICE":"caiman","PRODUCT":"caiman"}'

STATE=/data/system/f25d.state

LOG=/data/local/tmp/f25d.log

# log to the kernel log, logcat (adb logcat -s f25d) and a small file (adb shell cat /data/local/tmp/f25d.log)
say() {
    printf 'f25d: %.700s\n' "$*" > /dev/kmsg 2>/dev/null        # (longer than 1024 bytes it would not be written at all)
    log -t f25d "$*" 2>/dev/null
    echo "$(date '+%m-%d %H:%M:%S') $*" >> "$LOG" 2>/dev/null
}

# last value applied for slow actions (pm), so a slider move does not re-run them
last() { grep -m1 "^$1=" "$STATE" 2>/dev/null | cut -d= -f2; }
remember() { { grep -v "^$1=" "$STATE" 2>/dev/null; echo "$1=$2"; } > "$STATE.tmp"; mv -f "$STATE.tmp" "$STATE"; }

# get KEY DEFAULT MIN MAX -> number from the app's file, or DEFAULT
get() {
    v=$(grep -m1 "^$1=" "$CONF" 2>/dev/null | cut -d= -f2 | tr -cd '0-9' | cut -c1-4)
    if [ -z "$v" ] || [ "$v" -lt "$3" ] || [ "$v" -gt "$4" ]; then v=$2; fi
    echo "$v"
}

in_call() { dumpsys telephony.registry 2>/dev/null | grep -q -E 'mCallState=[12]'; }

# ---------- hands-free (speakerphone) speech enhancement ----------
# speech_mode_para fields (MTK SPH_ENH): idx3 b4-5 TX expander, idx4 b12-13 TX AGC, idx7 b0-3 UL gain,
# idx8 b6-8 TX NR strength, idx18 b0-4/b5-9 ES gain lower bound 0-2k/2-4k.
fix_line() {
    pre=${1%%value=\"*}
    rest=${1#*value=\"}
    vals=${rest%%\"*}
    post=${rest#*\"}
    oifs=$IFS; IFS=,; set -- $vals; IFS=$oifs
    out=""; i=0
    for v in "$@"; do
        case $i in
            3) v=$(( (v & ~(3 << 4)) | (EX << 4) )) ;;
            4) v=$(( (v & ~(3 << 12)) | (AGC << 12) )) ;;
            7) v=$(( (v & ~15) | MIC )) ;;
            8) v=$(( (v & ~(7 << 6)) | (NR << 6) )) ;;
            18) [ "$ES" != 99 ] && v=$(( (v & ~1023) | ES | (ES << 5) )) ;;
        esac
        out="$out${out:+,}$(printf '0x%X' "$v")"
        i=$((i + 1))
    done
    echo "${pre}value=\"$out\"$post"
}

speech_apply() {
    [ -f "$SRC" ] || return
    ids=" $(grep -o 'path="[^"]*,Handsfree,[^"]*" param_id="[0-9]*"' "$SRC" | sed 's/.*param_id="//; s/"//' | sort -u | tr '\n' ' ')"
    first=$(echo $ids | cut -d' ' -f1)
    [ -n "$first" ] || return
    # the phone's own (stock) hands-free values, read from the vendor file
    sl=$(sed -n "/<ParamUnit param_id=\"$first\">/,/<\/ParamUnit>/p" "$SRC" | grep -m1 'name="speech_mode_para"')
    sv=${sl#*value=\"}; sv=${sv%%\"*}
    oifs=$IFS; IFS=,; set -- $sv; IFS=$oifs
    [ $# -ge 19 ] || return
    s3=$4; s4=$5; s7=$8; s8=$9; s18=${19}
    S_NR=$(( (s8 >> 6) & 7 )); S_EX=$(( (s3 >> 4) & 3 )); S_MIC=$(( s7 & 15 )); S_AGC=$(( (s4 >> 12) & 3 ))
    S_ES=$(( s18 & 31 ))
    STOCK="$S_NR,$S_EX,$S_MIC,$S_AGC,99"
    # defaults: noise reduction 13 dB, expander 9 dB, everything else as the phone ships
    NR=$(get nr 4 0 7); EX=$(get exp 1 0 3); MIC=$(get mic $S_MIC 0 15); AGC=$(get agc $S_AGC 0 3); ES=$(get es 99 0 99)
    [ "$ES" = 99 ] || [ "$ES" -le 31 ] || ES=99
    newdir=0
    [ -d "$DSTDIR" ] || { mkdir -p "$DSTDIR"; newdir=1; }
    chown audioserver:audio "$DSTDIR"; chmod 0770 "$DSTDIR"; chcon u:object_r:mtk_audiohal_data_file:s0 "$DSTDIR"
    tmp=$DSTDIR/.f25.tmp
    # rewrite only the speech_mode_para line of each hands-free ParamUnit (sed line replace, fast)
    script=$DSTDIR/.f25.sed
    : > "$script"
    for id in $ids; do
        start=$(grep -n "<ParamUnit param_id=\"$id\">" "$SRC" | head -1 | cut -d: -f1)
        [ -n "$start" ] || continue
        off=$(tail -n +"$start" "$SRC" | grep -n -m1 'name="speech_mode_para"' | cut -d: -f1)
        [ -n "$off" ] || continue
        ln=$((start + off - 1))
        printf '%sc\\\n%s\n' "$ln" "$(fix_line "$(sed -n "${ln}p" "$SRC")")" >> "$script"
    done
    sed -f "$script" "$SRC" > "$tmp"
    rm -f "$script"
    if [ "$NR,$EX,$MIC,$AGC,$ES" = "$STOCK" ] || ! grep -q '</AudioParam>' "$tmp"; then
        rm -f "$tmp"; SPEECH=stock
        [ -f "$DST" ] || return
        rm -f "$DST"
    else
        SPEECH=custom
        if cmp -s "$tmp" "$DST"; then rm -f "$tmp"; return; fi
        chown audioserver:audio "$tmp"; chmod 0660 "$tmp"; chcon u:object_r:mtk_audiohal_data_file:s0 "$tmp"
        mv -f "$tmp" "$DST"
    fi
    say "speech params: nr=$NR exp=$EX mic=$MIC agc=$AGC es=$ES -> $SPEECH"
    # the audio HAL watches this folder and reloads by itself; it only needs a restart if the folder is new
    if [ $newdir = 1 ]; then
        if in_call; then RELOAD=after-call; else setprop ctl.restart vendor.audio-hal; RELOAD=restart; fi
    else
        RELOAD=live
    fi
}

# ---------- microphone gain: the vendor gain tables name mixer controls this kernel does not have ----------
# Duoqin's Volume_AudioParam.xml still uses the old MTK names Audio_PGA1/2_Setting for the mic preamp, but the codec
# driver of this kernel (snd-soc-mt6358.ko) calls them "PGA1 Volume" / "PGA2 Volume" (0..4 = 0..24 dB). Every
# setAdcPga() of the audio HAL failed ("get mixer ctl fail"), so the mic never got its tuned analog gain (12 dB in
# a normal call, 30 dB on speaker): the other side heard a weak voice, and on speaker a quiet, choppy one.
# f25-mic.awk renames the controls and caps the preamp at the driver's 24 dB, moving the rest into the digital
# gain (swagc_gain_map, total = preamp - swagc), so the total gain is the one the tables were tuned for.
# The earpiece amplifier has the same problem (Handset_PGA_GAIN, driver: "Handset Volume"): every write failed and
# it stayed at the driver's start value (+8 dB). In a cellular call the HAL asks for +8 dB anyway (the call volume
# is applied digitally by the modem), so the fix matters for the other earpiece uses the HAL tunes (VoIP, playback).
VOLDIR=/vendor/etc/audio_param
CODEC_KO=/vendor/lib/modules/snd-soc-mt6358.ko
MICAWK=/system/etc/f25-mic.awk
mic_apply() {
    [ -f "$MICAWK" ] && [ -f "$CODEC_KO" ] || return
    grep -q 'PGA1 Volume' "$CODEC_KO" || return
    grep -q 'Audio_PGA1_Setting' "$VOLDIR/Volume_AudioParam.xml" 2> /dev/null || return
    [ -d "$DSTDIR" ] || mkdir -p "$DSTDIR"
    chown audioserver:audio "$DSTDIR"; chmod 0770 "$DSTDIR"; chcon u:object_r:mtk_audiohal_data_file:s0 "$DSTDIR"
    hs=0; grep -q 'Handset Volume' "$CODEC_KO" && hs=1
    changed=0
    for f in Volume_AudioParam.xml VolumeGainMapUL_AudioParam.xml; do
        [ -f "$VOLDIR/$f" ] || continue
        tmp=$DSTDIR/.f25mic.tmp
        awk -v MAXPGA=24 -v HS=$hs -f "$MICAWK" "$VOLDIR/$f" > "$tmp"
        if ! grep -q '</AudioParam>' "$tmp" || cmp -s "$tmp" "$DSTDIR/$f"; then rm -f "$tmp"; continue; fi
        chown audioserver:audio "$tmp"; chmod 0660 "$tmp"; chcon u:object_r:mtk_audiohal_data_file:s0 "$tmp"
        mv -f "$tmp" "$DSTDIR/$f"; changed=1
    done
    [ $changed = 1 ] && remember mic_reload pending
    [ "$(last mic_reload)" = pending ] || return
    # the HAL reads the gain tables only when it starts; never restart it in the middle of a call
    (
        while in_call; do sleep 5; done
        setprop ctl.restart vendor.audio-hal
        remember mic_reload done
        say "gain tables fixed (mic PGA1/PGA2 Volume, preamp max 24 dB, earpiece Handset Volume), audio HAL restarted"
    ) < /dev/null > /dev/null 2>&1 &
}

# ---------- VoLTE: stop the Treble app's endless "request IMS network" loop ----------
ims_apply() {
    [ -f "$TREBLE" ] || return
    want=$(get ims_fix 1 0 1)
    val=false; [ "$want" = 0 ] && val=true
    grep -q "name=\"key_ims_request_network\" value=\"$val\"" "$TREBLE" && return
    if grep -q 'name="key_ims_request_network"' "$TREBLE"; then
        new=$(sed "s#<boolean name=\"key_ims_request_network\" value=\"[a-z]*\" />#<boolean name=\"key_ims_request_network\" value=\"$val\" />#" "$TREBLE")
    else
        new=$(sed "s#</map>#    <boolean name=\"key_ims_request_network\" value=\"$val\" />\n</map>#" "$TREBLE")
    fi
    case "$new" in *'</map>'*) ;; *) return ;; esac
    am force-stop me.phh.treble.app
    printf '%s\n' "$new" > "$TREBLE"
    say "treble key_ims_request_network=$val"
}

# ---------- Private Compute Services crash on every boot ----------
pcs_apply() {
    want=$(get pcs_fix 1 0 1)
    [ "$FORCE" = 1 ] || [ "$(last pcs)" != "$want" ] || return 0
    pm path com.google.android.as.oss > /dev/null 2>&1 || return 0
    if [ "$want" = 1 ]; then pm disable "$PCS" > /dev/null 2>&1; else pm enable "$PCS" > /dev/null 2>&1; fi
    remember pcs "$want"
}

# ---------- UI boost: favour the app on screen in the scheduler ----------
# This vendor's frame boosting (FPSGO, mtkpower) is fed by hooks in MediaTek's own framework, which a GSI does not
# have, and the power HAL has no hint sessions, so nothing boosts drawing: SystemUI dropped ~20% of its frames
# while the GPU was nearly idle. Instead the top-app group gets the stock Android scheduler knobs: latency
# sensitive (its threads are placed on idle cores) and a small utilization floor, so the governor ramps up sooner.
# Costs power only while an app on screen is actually running.
# The kernel of the F21 has the older form of the same knobs (schedtune).
UI_TA=/dev/cpuctl/top-app
UI_ST=/dev/stune/top-app
ui_apply() {
    want=$(get ui_boost 1 0 1)
    if [ ! -f "$UI_TA/cpu.uclamp.min" ]; then
        [ -f "$UI_ST/schedtune.boost" ] || return 0
        echo $((want * 15)) > "$UI_ST/schedtune.boost"; echo "$want" > "$UI_ST/schedtune.prefer_idle"
        if [ "$(last ui)" != "$want" ]; then remember ui "$want"; say "ui boost=$want (schedtune)"; fi
        return 0
    fi
    if [ "$want" = 1 ]; then ls=1; mn=15; else ls=0; mn=0; fi
    echo "$mn" > "$UI_TA/cpu.uclamp.min" 2>/dev/null
    [ -f "$UI_TA/cpu.uclamp.latency_sensitive" ] && echo "$ls" > "$UI_TA/cpu.uclamp.latency_sensitive" 2>/dev/null
    if [ "$(last ui)" != "$want" ]; then remember ui "$want"; say "ui boost=$want"; fi
}

# ---------- apps that open fast ----------
# No app of this system comes compiled: Android runs it word by word until a night on the charger, some days later, and an
# update makes even that void. So the ones that everybody opens are compiled here, once after every update, one by one and in
# the background. (On the F21: Settings open in 1.2 seconds instead of 1.4, the dialer in 0.7 instead of 1.0, and a picture of
# the shade is ready in 27 ms instead of 53.) What was compiled already, by Android or by the Play Store, is left as it is:
# they go by what this phone's user really opens.
FAST="com.android.systemui com.android.launcher3 org.f25.settings com.android.settings com.android.dialer com.google.android.dialer com.google.android.contacts
com.android.contacts com.android.messaging com.google.android.apps.messaging com.google.android.deskclock com.android.deskclock
org.lineageos.aperture org.lineageos.glimpse com.google.android.permissioncontroller com.google.android.calendar
com.google.android.calculator com.android.calculator2"
compiled() {   # the state of all apps, a line for each: PACKAGE STATUS
    dumpsys package dexopt 2> /dev/null | awk '/^ *\[[a-zA-Z0-9_.]+\]$/ { gsub(/[][ ]/, ""); p = $0; next }
        p != "" && /status=/ { sub(/.*status=/, ""); sub(/[],].*/, ""); print p, $0; p = "" }'
}
fast_apps() {
    all=$(compiled); n=0
    for p in $FAST $(settings get secure default_input_method 2> /dev/null | cut -d/ -f1); do
        case "$(echo "$all" | grep -m1 -F "$p " | cut -d' ' -f2)" in verify|extract|run-from-apk*|assume-verified) ;; *) continue ;; esac
        while in_call || [ -d "$LOCK" ]; do sleep 60; done
        cmd package compile -m speed -p PRIORITY_BACKGROUND "$p" > /dev/null 2>&1 && n=$((n + 1))
    done
    [ $n = 0 ] || say "compiled $n apps, so that they open faster"
}

# ---------- the phone's name: the F25 reports itself as "F22Pro" (Duoqin's factory model id) ----------
# Only the names people see change (device name: Settings, Quick Share, the PC, Bluetooth default). The model id
# itself (ro.product.model) stays: TrustKernel's keybox check (/vendor/bin/tee_check_keybox) reads it.
# A name the user chose is never touched.
name_apply() {
    is=$(settings get global device_name 2> /dev/null)
    case "$PHONE $is" in "F25 F22Pro") new="Qin F25" ;; "F21 F21 Pro") new="Qin F21 Pro" ;; *) return 0 ;; esac
    settings put global device_name "$new" && say "device name $is -> $new"
}

# ---------- the light of the keys on the F25 ----------
# There Android puts it out by itself, always after 5 seconds. What was chosen in the settings of the keys becomes Android's own
# setting (on the F21 f25keys does it, from the same file). As long as nobody chose anything, nothing is written.
lamp_apply() {
    [ $PHONE = F25 ] || return 0
    ms=$(grep -m1 '^light_ms ' "$DIR/keys.conf" 2> /dev/null | tr -cd '0-9' | cut -c1-5)
    [ "$(last lamp)" = "$ms" ] && return 0
    case "$ms" in
        0)  settings put --lineage secure button_brightness 0 ;;
        '') settings delete --lineage secure button_brightness; settings delete --lineage secure button_backlight_timeout ;;
        *)  settings delete --lineage secure button_brightness; settings put --lineage secure button_backlight_timeout "$ms" ;;
    esac > /dev/null 2>&1
    remember lamp "$ms"
    say "light of the keys: ${ms:-as Android has it}"
}

# ---------- Play Protect certification (BASIC) on every phone, no per-device setup ----------
# The ROM has a built-in, process-scoped Play Integrity fix (secure settings spoof_pif_*). It presents a certified
# Pixel build fingerprint ONLY to Google's own apps (GMS / Play Store), so the phone is seen as Play-certified and
# the "device needs a reset" message in the Play Store goes away, while the device keeps its real model everywhere
# else - nothing global changes and the TrustKernel keymaster is untouched (unlike a global fingerprint spoof).
# It ships OFF and empty. We turn it on and load the fingerprint baked into /system/etc/f25-pif.json, so every phone
# that gets this image is certified out of the box with no per-device registration. We only set it while it is still
# unconfigured, so a fingerprint the owner chose themselves in Settings is never overwritten. (The stricter hardware
# check, STRONG, needs a keybox and is left to the owner's own module; it is not set here.)
PIF=/system/etc/f25-pif.json
pif_apply() {
    [ -f "$PIF" ] || return 0
    cur=$(settings get secure spoof_pif_config 2>/dev/null)
    case "$cur" in ''|null) ;; *) return 0 ;; esac          # already configured (by us earlier, or by the owner)
    cfg=$(tr -d '\r\n' < "$PIF")
    case "$cfg" in *FINGERPRINT*) ;; *) return 0 ;; esac     # ignore an empty/placeholder file
    settings put secure spoof_pif_config "$cfg" || return 0
    settings put secure spoof_pif_enabled 1
    say "play integrity fix enabled (built-in Pixel fingerprint, GMS only)"
}

# Keep that Pixel fingerprint fresh. Google retires each beta build after a while; when ours expires the phone
# drops to Labels: [] and the Play Store starts blocking apps (it happened 2026-12). Our server keeps
# f25-pif.json (fetched next to f25-update.txt) pointing at the current Pixel beta; we refresh the live config
# from it - but ONLY while it still holds a caiman_beta fingerprint WE set, so a fingerprint the owner picked in
# Settings is never touched. spoofProvider stays true (software path: the TrustKernel keymaster is dead on this
# phone, so a hardware attestation must never be attempted - that is exactly what pinned it at Labels: []).
fp_of() { echo "$1" | tr -d '\\\r\n ' | sed -n 's/.*"FINGERPRINT":"\([^"]*\)".*/\1/p'; }
pif_sync() {
    new=""
    for base in $(ota_base); do
        new=$(curl -fsSL --connect-timeout 20 --max-time 60 "$base/f25-pif.json") && [ -n "$new" ] && break
    done
    case "$new" in *caiman_beta*FINGERPRINT*|*FINGERPRINT*caiman_beta*) ;; *) return 0 ;; esac
    nf=$(fp_of "$new"); [ -n "$nf" ] || return 0
    cur=$(settings get secure spoof_pif_config 2>/dev/null)
    case "$cur" in *caiman_beta*) ;; *) return 0 ;; esac     # empty, null, or the owner's own choice -> leave it
    [ "$(fp_of "$cur")" = "$nf" ] && return 0                # already the newest
    settings put secure spoof_pif_config "$(echo "$new" | tr -d '\r\n')" || return 0
    settings put secure spoof_pif_enabled 1
    # if the owner added an Integrity Box module, keep its own copy in step so it does not re-inject the old one
    meow=/data/adb/modules/integrity-box/config.meow
    if [ -f "$meow" ]; then
        sp=$(echo "$new" | tr -d '\\\r\n ' | sed -n 's/.*"SECURITY_PATCH":"\([^"]*\)".*/\1/p')
        bid=$(echo "$nf" | cut -d/ -f4)
        sed -i -e "s#^FINGERPRINT=.*#FINGERPRINT=$nf#" \
            ${bid:+-e "s#^ID=.*#ID=$bid#"} ${sp:+-e "s#^SECURITY_PATCH=.*#SECURITY_PATCH=$sp#"} "$meow" 2> /dev/null
    fi
    ( while in_call; do sleep 5; done
      rm -rf /data/data/com.google.android.gms/app_dg_cache 2> /dev/null   # DroidGuard caches its VM per fingerprint
      killall com.google.android.gms.unstable 2> /dev/null
      am force-stop com.android.vending > /dev/null 2>&1
      say "play integrity fingerprint refreshed -> $nf"
    ) < /dev/null > /dev/null 2>&1 &
}

# ---------- Circle to Search: show only the Google app a Pixel ----------
cts_apply() {
    want=$(get cts 1 0 1)
    cur=$(settings get secure spoof_gameprops_config 2>/dev/null)
    case "$cur" in *googlequicksearchbox*) has=1 ;; *) has=0 ;; esac
    new=""
    if [ "$want" = 1 ] && [ $has = 0 ]; then
        case "$cur" in
            *'"games":{}'*) new=$(echo "$cur" | sed "s#\"games\":{}#\"games\":{$GSA_ENTRY}#") ;;
            *'"games":{'*) new=$(echo "$cur" | sed "s#\"games\":{#\"games\":{$GSA_ENTRY,#") ;;
            *) new="{\"enabled\":true,\"debug\":false,\"games\":{$GSA_ENTRY}}" ;;
        esac
        new=$(echo "$new" | sed 's#"enabled":false#"enabled":true#')
    elif [ "$want" = 0 ] && [ $has = 1 ]; then
        new=$(echo "$cur" | sed 's#"com.google.android.googlequicksearchbox":{[^}]*}##; s#,,#,#g; s#{,#{#g; s#,}#}#g')
    fi
    if [ -n "$new" ]; then
        settings put secure spoof_gameprops_config "$new"
        am force-stop "$GSA"
        say "circle to search spoof=$want"
    fi
}

# ======================================================================================================
# System updates (our own updater) and finishing an update so Magisk keeps working
#
# Install: the app asks (ota_req=<time> in f25.conf). f25d reads f25-update.txt next to
# ro.f25.ota_url (ro.system.ota.json_url before update 9), downloads the image, checks its sha256, writes it into a new phh-ota slot (an image
# file in /data), checks the written image's sha256 and switches the next boot to that slot.
# Finish ("commit"): Magisk hooks the boot before init switches into the slot, so it is lost there. After
# booting the slot, f25d copies the running image into the normal system partition (system_a in super),
# checks it byte for byte and stops using the slot. After one more reboot the phone boots system_a
# normally, with Magisk. If anything fails the slot stays in use and nothing is lost.
#
# Android's shell (mksh) does 32-bit arithmetic: numbers that can pass 2 GB (bytes) go through awk or
# stay in 512-byte sectors / filesystem blocks. (Update 3 failed exactly here: 8958704*512 wrapped around.)
# ======================================================================================================
OTAST=$DIR/ota
AVAIL=$DIR/available
LOCK=/dev/f25d.lock
TMPD=/data/local/tmp/f25-ota

own() {  # make a file in $DIR readable by the app
    chown "$(stat -c '%u:%g' "$DIR")" "$1"; chmod 0644 "$1"; chcon "$(stat -c '%C' "$DIR")" "$1" 2>/dev/null
}

ensure_dir() {
    [ -d "$DIR" ] && return 0
    p=${DIR%/files}
    [ -d "$p" ] || return 1
    mkdir "$DIR" && chown "$(stat -c '%u:%g' "$p")" "$DIR" && chmod 0771 "$DIR" && chcon "$(stat -c '%C' "$p")" "$DIR"
}

# ota_set PHASE PERCENT MESSAGE
# phases: idle checking downloading verifying installing ready_reboot committing commit_done error
ota_set() {
    ensure_dir || return 0
    t=$DIR/.ota.tmp
    printf 'phase=%s\npct=%s\ntarget=%s\nt=%s\nmsg=%s\n' "$1" "$2" "$O_TARGET" "$(date +%s)" "$3" > "$t"
    own "$t"; mv -f "$t" "$OTAST"
}
ota_phase() { grep -m1 '^phase=' "$OTAST" 2>/dev/null | cut -d= -f2; }
ota_fail() { say "ota: $1"; ota_set error 0 "$2"; notify "$3" "$2"; }

notify() {
    [ -n "$1" ] || return 0
    cmd notification post -S bigtext -t "$1" f25_ota "$2" > /dev/null 2>&1
}

# "A new system update is available" - handed to the F25 app so it posts a real notification (own high-importance
# channel, heads-up, an "update now" action and tap-to-open the updater) instead of the plain shell post above,
# which is low key and easy to miss. -f 0x20 = FLAG_INCLUDE_STOPPED_PACKAGES, so it still reaches the app even if
# it was never opened since boot. The in-app banner is the same action, for when the notification is missed.
ota_notify() { am broadcast --user 0 -f 0x20 -n "$PKG/.OtaReceiver" -a org.f25.settings.OTA_AVAILABLE --es version "$1" > /dev/null 2>&1; }

# Hebrew date for the at-a-glance strip. The F25 app (HebDateReceiver) writes a table of the coming 60 days to secure
# setting f25_hebtable; the patched launcher (home) and SystemUI (lock) look today up in it, so nothing has to run at
# midnight. We only nudge the app to extend the table, at boot and twice a day.
# -f 0x20 = FLAG_INCLUDE_STOPPED_PACKAGES, so the nudge reaches the app even if it has never been opened.
hebdate_refresh() { am broadcast --user 0 -f 0x20 -n "$PKG/.HebDateReceiver" -a org.f25.settings.HEBDATE_REFRESH > /dev/null 2>&1; }

# the two user toggles (home / lock) from the F25 app; the patched strip shows the Hebrew date only where set
hebdate_apply() {
    settings put secure f25_hebdate_home "$(get hebdate_home 1 0 1)"
    settings put secure f25_hebdate_lock "$(get hebdate_lock 1 0 1)"
}

pct_of() { awk -v a="$1" -v b="$2" 'BEGIN { p = (b > 0) ? int(a * 100 / b) : 0; if (p > 100) p = 100; print p }'; }
mb() { awk -v a="$1" 'BEGIN { printf "%d", a / 1048576 }'; }
wchar() { grep -m1 '^wchar:' /proc/$1/io 2>/dev/null | tr -cd '0-9'; }
u32_at() { dd if="$1" bs=1 skip="$2" count=4 2> /dev/null | od -A n -t u4 | tr -d ' \n'; }
u16_at() { dd if="$1" bs=1 skip="$2" count=2 2> /dev/null | od -A n -t u2 | tr -d ' \n'; }
awake() { echo f25d > /sys/power/wake_lock 2>/dev/null; }
sleepy() { echo f25d > /sys/power/wake_unlock 2>/dev/null; }

# /metadata/phh/img names the new system that starts next time. The system it is started from calls it "tried" before that
# (patch/patch_init.py), so a new system that does not come up is started once only and the phone returns to the one it had.
SLOT_IS=${F25_SLOT_IS:-/metadata/phh/img}
SLOT_TRIED=${F25_SLOT_TRIED:-/metadata/phh/tried}
on_slot() { grep -q '^/dev/root-otaphh / ' "${F25_MOUNTS:-/proc/mounts}" && { [ -s "$SLOT_IS" ] || [ -s "$SLOT_TRIED" ]; }; }
# the new system runs: from here on it is the one to start, also if the phone is switched off while it is being copied
keep_slot() {
    [ -s "$SLOT_TRIED" ] || return 0
    mv -f "$SLOT_TRIED" "$SLOT_IS"
    sync
}

# run a long job in the background, one at a time
start_bg() {
    if ! mkdir "$LOCK" 2> /dev/null; then say "busy, $1 not started"; return 1; fi
    ( awake; "$@"; sleepy; rmdir "$LOCK" ) < /dev/null > /dev/null 2>&1 &
    return 0
}

# ---------- copy the running update image into the system partition ----------
# system_a, or system_b on a phone that starts from its second set of partitions
SYSPART=system$(getprop ro.boot.slot_suffix); [ "$SYSPART" = system ] && SYSPART=system_a
# only a phone with Magisk has a root that has to come back
if [ -d /data/adb/magisk ]; then BACK=" כדי שהרוט יחזור"; NOROOT=" בלי רוט"; else BACK=; NOROOT=; fi
ota_commit() {
    on_slot || return 0
    src=/dev/root-otaphh
    sys=/dev/block/mapper/$SYSPART
    O_TARGET=$(getprop ro.f25.update)
    E="השלמת העדכון נכשלה"
    if ! [ -b "$src" ] || ! [ -b "$sys" ]; then ota_fail "commit: devices missing" "התקני המערכת לא נמצאו." "$E"; return 0; fi
    sysdev=$(readlink -f "$sys")
    if grep -q -E "^($sys|$sysdev) " /proc/mounts; then ota_fail "commit: $SYSPART mounted" "מחיצת המערכת בשימוש." "$E"; return 0; fi
    [ "$(u16_at "$src" 1080)" = 61267 ] || { ota_fail "commit: no ext4 on $src" "קובץ העדכון לא תקין." "$E"; return 0; }
    blocks=$(u32_at "$src" 1028); lbs=$(u32_at "$src" 1048)
    case "$blocks$lbs" in ''|*[!0-9]*) ota_fail "commit: bad superblock" "קובץ העדכון לא תקין." "$E"; return 0 ;; esac
    bs=$((1024 << lbs)); spb=$((bs / 512))
    secs=$(blockdev --getsz "$sys")              # system_a size in 512-byte sectors (fits 32 bits)
    say "commit: image $blocks blocks of $bs, $SYSPART $secs sectors"
    if [ "$blocks" -le 0 ] || [ -z "$secs" ] || [ $((blocks * spb)) -gt "$secs" ]; then
        M="המערכת החדשה גדולה ממחיצת המערכת, ולכן היא פועלת מתוך קובץ העדכון$NOROOT. צריבה אחת מהמחשב מגדילה את המחיצה."
        ota_fail "commit: image larger than $SYSPART" "$M" "העדכון הותקן$NOROOT"; return 0
    fi
    ota_set committing 0 "משלים את העדכון: מעתיק את המערכת החדשה למחיצה הרגילה$BACK…"
    notify "משלים את העדכון…" "מעתיק את המערכת החדשה למחיצה הרגילה$BACK. זה לוקח כמה דקות; אפשר להמשיך להשתמש בטלפון."
    # system_a is mapped read-only: make a writable view of exactly its extents in super
    dst=$sys; rw=""
    if [ "$(blockdev --getro "$sys")" != 0 ]; then
        tbl=$(dmctl table $SYSPART 2>&1)
        args=""; total=0; ok=1
        lines=$(echo "$tbl" | grep -E '^[0-9]+-[0-9]+: ')
        oifs=$IFS; IFS='
'
        for l in $lines; do
            IFS=$oifs
            set -- $l
            r=${1%:}; s=${r%-*}; e=${r#*-}
            if [ "$2" != "linear," ] || [ $# -ne 4 ] || [ "$s" != "$total" ]; then ok=0; fi
            args="$args linear $s $((e - s)) $3 $4"
            total=$e
            IFS='
'
        done
        IFS=$oifs
        if [ $ok != 1 ] || [ -z "$lines" ] || [ "$total" != "$secs" ]; then
            ota_fail "commit: unexpected $SYSPART table: $(echo $tbl)" "מבנה מחיצת המערכת לא צפוי." "$E"; return 0
        fi
        dmctl delete f25_system_w > /dev/null 2>&1
        if ! err=$(dmctl create f25_system_w $args 2>&1); then
            ota_fail "commit: dmctl create: $err" "לא ניתן לפתוח את מחיצת המערכת לכתיבה." "$E"; return 0
        fi
        rw=$(dmctl getpath f25_system_w 2> /dev/null | tr -d ' \n')
        i=0
        while ! [ -b "$rw" ] && [ $i -lt 50 ]; do sleep 0.2; i=$((i + 1)); done     # ueventd makes the node
        if ! [ -b "$rw" ] || [ "$(blockdev --getsz "$rw")" != "$secs" ] || [ "$(blockdev --getro "$rw")" != 0 ]; then
            dmctl delete f25_system_w > /dev/null 2>&1
            ota_fail "commit: no writable view ($rw)" "לא ניתן לפתוח את מחיצת המערכת לכתיבה." "$E"; return 0
        fi
        dst=$rw
    fi
    keep_slot                                    # half a system in the partition must never be started
    say "commit: writing to $dst"
    n=20; step=$(( (blocks + n - 1) / n )); done_b=0
    while [ $done_b -lt $blocks ]; do
        c=$step; [ $((done_b + c)) -gt $blocks ] && c=$((blocks - done_b))
        if ! dd if="$src" of="$dst" bs=$bs skip=$done_b seek=$done_b count=$c conv=notrunc,fsync 2> /dev/null; then
            [ -n "$rw" ] && dmctl delete f25_system_w > /dev/null 2>&1
            ota_fail "commit: write failed at block $done_b" "הכתיבה למחיצת המערכת נכשלה. הטלפון ממשיך לפעול מתוך קובץ העדכון." "$E"; return 0
        fi
        done_b=$((done_b + c))
        ota_set committing $((done_b * 80 / blocks)) "משלים את העדכון: מעתיק את המערכת למחיצה הרגילה…"
    done
    sync; echo 3 > /proc/sys/vm/drop_caches
    ota_set committing 82 "משלים את העדכון: בודק את ההעתקה…"
    a=$(dd if="$src" bs=$bs count=$blocks 2> /dev/null | sha256sum | cut -c1-64)
    ota_set committing 91 "משלים את העדכון: בודק את ההעתקה…"
    b=$(dd if="$dst" bs=$bs count=$blocks 2> /dev/null | sha256sum | cut -c1-64)
    [ -n "$rw" ] && dmctl delete f25_system_w > /dev/null 2>&1
    if [ ${#a} = 64 ] && [ "$a" = "$b" ]; then
        rm -f "$SLOT_IS" "$SLOT_TRIED"
        sync
        say "commit: done ($a)"
        if [ "${AUTO_REBOOT:-0}" = 1 ]; then
            ota_set commit_done 100 "העדכון הושלם ונבדק. הטלפון מופעל מחדש לבד$BACK…"
            notify "העדכון הושלם ✓" "הטלפון יופעל מחדש לבד בעוד כמה שניות כדי לסיים."
            auto_reboot
        else
            ota_set commit_done 100 "העדכון הושלם ונבדק. הפעל מחדש את הטלפון$BACK."
            notify "העדכון הושלם ✓" "הפעל מחדש את הטלפון$BACK (אפשר מהגדרות ← הגדרות $PHONE)."
        fi
    else
        ota_fail "commit: verify failed ($a / $b)" "בדיקת ההעתקה נכשלה. הטלפון ממשיך לפעול מתוך קובץ העדכון; אפשר לנסות שוב מהגדרות $PHONE." "$E"
    fi
}

# ---------- updates: check / install ----------
ota_base() {
    b=$(getprop ro.f25.ota_url)                  # since update 9 (the Treble updater gets no URL any more)
    [ -n "$b" ] || b=$(getprop ro.system.ota.json_url)
    b=${b%/ota.json}
    # first the public repository that holds only updates, so the source can become private at any time: it is not there
    # until its owner makes it, and then the phones find it by themselves
    case "$b" in https://github.com/*/*/releases/latest/download)
        o=${b#https://github.com/}; o="https://github.com/${o%%/*}/f25-updates/releases/latest/download"
        [ "$o" = "$b" ] || echo "$o" ;;
    esac
    case "$b" in https://*) echo "$b" ;; esac
}

kv() { echo "$INFO" | grep -m1 "^$1=" | cut -d= -f2- | tr -d '\r'; }

# fetch f25-update.txt (f21-update.txt) into INFO and check it; $1 = quiet (no error state shown)
ota_fetch() {
    INFO=""; base=""
    for base in $(ota_base); do
        INFO=$(curl -fsSL --connect-timeout 20 --max-time 60 "$base/$UPDATE")
        [ -n "$(kv update)" ] && break
        INFO=""
    done
    [ -n "$base" ] || { [ "$1" = quiet ] || ota_fail "no json_url" "כתובת העדכונים לא מוגדרת." ""; return 1; }
    if [ -z "$INFO" ]; then
        [ "$1" = quiet ] || ota_fail "cannot fetch $UPDATE" "אין חיבור לשרת העדכונים. בדוק את החיבור לאינטרנט ונסה שוב." ""
        return 1
    fi
    N=$(kv update); URL=$(kv url); SIZE=$(kv size); XSHA=$(kv sha256); ISIZE=$(kv img_size); ISHA=$(kv img_sha256)
    case "$N$SIZE$ISIZE" in ''|*[!0-9]*) ota_fail "bad $UPDATE" "פרטי העדכון בשרת לא תקינים." ""; return 1 ;; esac
    case "$URL" in https://github.com/*) ;; *) ota_fail "bad url $URL" "פרטי העדכון בשרת לא תקינים." ""; return 1 ;; esac
    echo "$XSHA" | grep -q -E '^[0-9a-f]{64}$' && echo "$ISHA" | grep -q -E '^[0-9a-f]{64}$' ||
        { ota_fail "bad sha" "פרטי העדכון בשרת לא תקינים." ""; return 1; }
    # optional delta from the previous update (only the blocks that changed)
    DFROM=$(kv delta_from); DBB=$(kv delta_base_blocks); DBSHA=$(kv delta_base_sha256); DBLOCKS=$(kv delta_blocks)
    DSHA=$(kv delta_sha256); DURL=$(kv delta_url); DSIZE=$(kv delta_size); DXSHA=$(kv delta_xz_sha256)
    DRURL=$(kv delta_runs_url); DRSHA=$(kv delta_runs_sha256)
    case "$DFROM$DBB$DBLOCKS$DSIZE" in ''|*[!0-9]*) DFROM="" ;; esac
    case "$DURL$DRURL" in https://github.com/*https://github.com/*) ;; *) DFROM="" ;; esac
    for h in "$DBSHA" "$DSHA" "$DXSHA" "$DRSHA"; do      # (one at a time: bionic regex repeats stop at 255)
        echo "$h" | grep -q -E '^[0-9a-f]{64}$' || DFROM=""
    done
    # what the app shows: the newest update and its changelog
    t=$DIR/.avail.tmp
    {
        echo "$INFO" | grep -E '^(update|version|date|size)='
        [ -n "$DFROM" ] && [ "$DFROM" = "$(getprop ro.f25.update)" ] && echo "delta_size=$DSIZE"
        # the page of this update: the one in the list of all of them that is about this phone
        p=${URL%/*}
        case "$p" in */releases/download/*) echo "page=${p%/download/*}/tag/${p##*/}" ;; esac
        echo "checked=$(date +%s)"
    } > "$t"
    own "$t"; mv -f "$t" "$AVAIL"
    if curl -fsSL --connect-timeout 20 --max-time 60 "$base/$NEWS" > "$DIR/.cl.tmp"; then
        own "$DIR/.cl.tmp"; mv -f "$DIR/.cl.tmp" "$DIR/changelog"
    else
        rm -f "$DIR/.cl.tmp"
    fi
    return 0
}

# $1: "" = the app's check button (progress and errors shown), quiet = the twice-daily check (notifies about a new
# update), auto = the app opened its screen and the last check is old (nothing shown but the result)
ota_check() {
    ensure_dir || return 0
    O_TARGET=""
    q=$1; [ "$q" = auto ] && q=quiet
    [ "$q" = quiet ] || ota_set checking 0 "בודק אם יש עדכון…"
    ota_fetch "$q" || return 0
    cur=$(getprop ro.f25.update)
    if [ -z "$cur" ] || [ "$N" -gt "$cur" ]; then
        O_TARGET=$N
        case "$(ota_phase)" in ready_reboot|commit_done|committing) ;; *) ota_set idle 0 "יש עדכון חדש: $(kv version)." ;; esac
        if [ "$1" = quiet ] && [ "$(last notified)" != "$N" ]; then
            ota_notify "$(kv version)"
            remember notified "$N"
        fi
    else
        case "$(ota_phase)" in ready_reboot|commit_done|committing) ;; *) ota_set idle 0 "המערכת מעודכנת (עדכון $cur)." ;; esac
    fi
}

ota_install() {
    ensure_dir || return 0
    O_TARGET=""
    E="העדכון נכשל"
    ota_set checking 0 "בודק אם יש עדכון…"
    ota_fetch || return 0
    O_TARGET=$N
    cur=$(getprop ro.f25.update)
    if [ -n "$cur" ] && [ "$N" -le "$cur" ]; then ota_set idle 0 "המערכת מעודכנת (עדכון $cur)."; return 0; fi
    if [ -n "$DFROM" ] && [ "$DFROM" = "$cur" ]; then
        ota_delta
        case $? in
            0) return 0 ;;
            2) return 0 ;;
            *) say "ota: delta not usable, downloading the full update" ;;
        esac
    fi
    # room for the download and the update slot (scripts/patch_gsi.py and scripts/make_f21.sh: 6 GB, in the F21 4 GB)
    free=$(df -k /data | awk 'NR == 2 { print $4 }')
    slot=6; [ $PHONE = F21 ] && slot=4
    need=$(awk -v s="$SIZE" -v g=$slot 'BEGIN { printf "%d", s / 1024 + (g + 1) * 1048576 }')
    if [ -z "$free" ] || [ "$free" -lt "$need" ]; then
        ota_fail "no space ($free KB free, $need needed)" "אין מספיק מקום פנוי. צריך בערך $((need / 1048576)) GB פנויים." "$E"; return 0
    fi
    mkdir -p "$TMPD"
    for old in "$TMPD"/update-*.img.xz; do [ "$old" = "$TMPD/update-$N.img.xz" ] || rm -f "$old"; done
    f=$TMPD/update-$N.img.xz
    if [ "$(stat -c %s "$f" 2> /dev/null)" != "$SIZE" ]; then
        say "ota: downloading update $N from $URL"
        ota_set downloading 0 "מוריד את עדכון $N…"
        curl -fL --retry 5 --retry-delay 10 --connect-timeout 30 -C - -s -o "$f" "$URL" &
        cp=$!
        while kill -0 $cp 2> /dev/null; do
            s=$(stat -c %s "$f" 2> /dev/null); [ -n "$s" ] || s=0
            ota_set downloading "$(pct_of "$s" "$SIZE")" "מוריד את עדכון $N: $(mb "$s") מתוך $(mb "$SIZE") MB"
            sleep 3
        done
        if ! wait $cp || [ "$(stat -c %s "$f" 2> /dev/null)" != "$SIZE" ]; then
            ota_fail "download failed" "ההורדה נכשלה. אפשר לנסות שוב, וההורדה תמשיך מאיפה שנעצרה." "$E"; return 0
        fi
    fi
    ota_set verifying 0 "בודק את הקובץ שהורד…"
    if [ "$(sha256sum "$f" | cut -c1-64)" != "$XSHA" ]; then
        rm -f "$f"; ota_fail "download sha256 mismatch" "הקובץ שהורד פגום ונמחק. נסה שוב." "$E"; return 0
    fi
    ota_set installing 0 "מכין מקום להתקנה…"
    if ! new_slot; then ota_fail "no slot device" "יצירת מקום ההתקנה נכשלה." "$E"; return 0; fi
    dev=$SLOT
    say "ota: writing to $dev"
    busybox_phh xz -d -c "$f" > "$dev" &
    xp=$!
    while kill -0 $xp 2> /dev/null; do
        w=$(wchar $xp); [ -n "$w" ] || w=0
        ota_set installing "$(pct_of "$w" "$ISIZE")" "מתקין את עדכון $N…"
        sleep 3
    done
    if ! wait $xp; then ota_fail "xz failed" "פריסת העדכון נכשלה." "$E"; return 0; fi
    sync; blockdev --flushbufs "$dev" 2> /dev/null; echo 3 > /proc/sys/vm/drop_caches
    ota_set installing 99 "בודק את ההתקנה…"
    got=$(head -c "$ISIZE" "$dev" | sha256sum | cut -c1-64)
    if [ "$got" != "$ISHA" ]; then ota_fail "slot sha256 mismatch ($got)" "בדיקת ההתקנה נכשלה. אפשר לנסות שוב." "$E"; return 0; fi
    out=$(phh-ota switch-slot 2>&1); say "ota: phh-ota switch-slot: $(echo $out)"
    if ! [ -s "$SLOT_IS" ]; then ota_fail "switch-slot failed" "הפעלת העדכון נכשלה." "$E"; return 0; fi
    rm -f "$f"
    say "ota: update $N installed into $(cat "$SLOT_IS")"
    ota_set ready_reboot 100 "עדכון $N הותקן ונבדק. הפעל מחדש פעם אחת: הטלפון יעלה עם המערכת החדשה, ישלים את העדכון לבד (כשתי דקות) ויופעל מחדש לבד."
    notify "עדכון $N מוכן" "הפעל מחדש כדי לעבור למערכת החדשה (אפשר מהגדרות ← הגדרות $PHONE)."
}

# 0 = installed, 1 = not usable (fall back to the full image), 2 = failed (error shown)
new_slot() {
    out=$(phh-ota new-slot 2>&1); say "ota: phh-ota new-slot: $(echo $out)"
    SLOT=/dev/phh-ota
    [ -b "$SLOT" ] || SLOT=$(echo "$out" | grep -o '/dev/[^ ]*' | tail -1)
    [ -b "$SLOT" ]
}

ota_delta() {
    if on_slot; then base=/dev/root-otaphh; else base=/dev/block/mapper/$SYSPART; fi
    [ -b "$base" ] || return 1
    bb=$(u32_at "$base" 1028)
    if [ "$bb" != "$DBB" ]; then say "delta: base has $bb blocks, delta needs $DBB"; return 1; fi
    ota_set verifying 0 "בודק שהמערכת הנוכחית מתאימה לעדכון חלקי…"
    got=$(dd if="$base" bs=4096 count="$bb" 2> /dev/null | sha256sum | cut -c1-64)
    if [ "$got" != "$DBSHA" ]; then say "delta: base sha256 differs ($got)"; return 1; fi
    mkdir -p "$TMPD"
    r=$TMPD/delta-$N.runs; x=$TMPD/delta-$N.bin.xz; d=$TMPD/delta-$N.bin
    if ! curl -fsSL --retry 5 --connect-timeout 30 -o "$r" "$DRURL" || [ "$(sha256sum "$r" | cut -c1-64)" != "$DRSHA" ]; then
        say "delta: runs download failed"; return 1
    fi
    if [ "$(stat -c %s "$x" 2> /dev/null)" != "$DSIZE" ]; then
        say "ota: downloading delta $DFROM -> $N ($DSIZE bytes)"
        curl -fL --retry 5 --retry-delay 10 --connect-timeout 30 -C - -s -o "$x" "$DURL" &
        cp=$!
        while kill -0 $cp 2> /dev/null; do
            s=$(stat -c %s "$x" 2> /dev/null); [ -n "$s" ] || s=0
            ota_set downloading "$(pct_of "$s" "$DSIZE")" "מוריד רק את השינויים של עדכון $N: $(mb "$s") מתוך $(mb "$DSIZE") MB"
            sleep 2
        done
        wait $cp || { say "delta: download failed"; return 1; }
    fi
    if [ "$(sha256sum "$x" | cut -c1-64)" != "$DXSHA" ]; then rm -f "$x"; say "delta: bad download"; return 1; fi
    busybox_phh xz -d -c "$x" > "$d" || { rm -f "$d"; return 1; }
    ota_set installing 0 "מכין מקום להתקנה…"
    new_slot || { rm -f "$d"; ota_fail "no slot device" "יצירת מקום ההתקנה נכשלה." "העדכון נכשל"; return 2; }
    say "ota: delta into $SLOT"
    # the running system first ...
    n=20; step=$(( (bb + n - 1) / n )); done_b=0
    while [ $done_b -lt $bb ]; do
        c=$step; [ $((done_b + c)) -gt $bb ] && c=$((bb - done_b))
        dd if="$base" of="$SLOT" bs=4096 skip=$done_b seek=$done_b count=$c conv=notrunc 2> /dev/null || { rm -f "$d"; return 1; }
        done_b=$((done_b + c))
        ota_set installing $((done_b * 80 / bb)) "מתקין את עדכון $N…"
    done
    # ... then the changed blocks
    off=0
    while read -r s c; do
        case "$s$c" in ''|*[!0-9]*) rm -f "$d"; return 1 ;; esac
        dd if="$d" of="$SLOT" bs=4096 skip=$off seek=$s count=$c conv=notrunc 2> /dev/null || { rm -f "$d"; return 1; }
        off=$((off + c))
    done < "$r"
    rm -f "$d"
    sync; blockdev --flushbufs "$SLOT" 2> /dev/null; echo 3 > /proc/sys/vm/drop_caches
    ota_set installing 95 "בודק את ההתקנה…"
    got=$(dd if="$SLOT" bs=4096 count="$DBLOCKS" 2> /dev/null | sha256sum | cut -c1-64)
    if [ "$got" != "$DSHA" ]; then say "delta: result sha256 differs ($got)"; return 1; fi
    out=$(phh-ota switch-slot 2>&1); say "ota: phh-ota switch-slot: $(echo $out)"
    [ -s "$SLOT_IS" ] || { ota_fail "switch-slot failed" "הפעלת העדכון נכשלה." "העדכון נכשל"; return 2; }
    rm -f "$x" "$r"
    say "ota: update $N (delta from $DFROM) installed into $(cat "$SLOT_IS")"
    ota_set ready_reboot 100 "עדכון $N הותקן ונבדק (הורדו רק השינויים). הפעל מחדש פעם אחת: הטלפון יעלה עם המערכת החדשה, ישלים את העדכון לבד (כשתי דקות) ויופעל מחדש לבד."
    notify "עדכון $N מוכן" "הפעל מחדש כדי לעבור למערכת החדשה (אפשר מהגדרות ← הגדרות $PHONE)."
    return 0
}

do_reboot() {
    case "$(ota_phase)" in
        ready_reboot|commit_done) say "reboot requested by the app"; sync; svc power reboot 2> /dev/null || reboot ;;
        *) say "reboot request ignored (phase $(ota_phase))" ;;
    esac
}

# after a finished update the image in /data is no longer used: free the space (only at boot, never
# while the updater has a slot mapped)
# After a commit made at boot the phone restarts by itself, so an update needs only the one restart the user
# starts (Magisk cannot load from the update slot, hence the second, automatic one). Never during a call.
auto_reboot() {
    # wait for 15 seconds in a row without a call (the call state can flicker), for at most an hour
    i=0; quiet=0
    while [ $quiet -lt 3 ] && [ $i -lt 720 ]; do
        if in_call; then quiet=0; else quiet=$((quiet + 1)); fi
        [ $quiet -lt 3 ] && sleep 5
        i=$((i + 1))
    done
    if [ $quiet -lt 3 ]; then say "commit: still in a call after an hour, restart left to the user"; return 0; fi
    say "commit: restarting to finish the update"
    sync; svc power reboot 2> /dev/null || reboot
}
ota_cleanup() {
    grep -q '^/dev/root-otaphh / ' "${F25_MOUNTS:-/proc/mounts}" && return 0
    [ -e "$SLOT_IS" ] && return 0
    rm -f "$SLOT_TRIED"
    getprop | grep -q 'gsid.mapped_image.system_otaphh.*/dev' && return 0
    ls /data/gsi/phh/system_otaphh_* > /dev/null 2>&1 || return 0
    rm -f /data/gsi/phh/system_otaphh_* /metadata/gsi/phh/system_otaphh_* /metadata/gsi/phh/lp_metadata
    say "removed the old update image"
}

ota_boot() {
    O_TARGET=$(getprop ro.f25.update)
    on_slot && keep_slot                          # it came up
    # the early boot service (f25d.sh boot-commit) may already be finishing the update
    if [ -d "$LOCK" ]; then say "update job already running"; return 0; fi
    case "$(ota_phase)" in
        checking|downloading|verifying|installing|committing)
            ota_set error 0 "הפעולה הופסקה כי הטלפון הופעל מחדש. אפשר לנסות שוב." ;;
    esac
    if on_slot; then
        AUTO_REBOOT=1
        start_bg ota_commit
        return 0
    fi
    case "$(ota_phase)" in
        commit_done) ota_set idle 0 "העדכון הושלם ✓ (עדכון $O_TARGET)." ;;
        ready_reboot)
            if [ -s "$SLOT_TRIED" ]; then
                ota_fail "the new system did not start" "המערכת החדשה לא עלתה, ולכן הטלפון חזר לבד לקודמת. שום דבר לא נמחק. אפשר לנסות להתקין שוב." "הטלפון חזר למערכת הקודמת"
            else
                ota_set error 0 "הטלפון הופעל מחדש אבל המערכת החדשה לא נטענה. אפשר לנסות להתקין שוב."
            fi ;;
    esac
    ota_cleanup
}

conf_stamp() { stat -c '%y %s' "$CONF" 2> /dev/null; }

# the app asks by writing KEY=<unix time>; each request is handled once and only if it is recent
req_new() {
    v=$(grep -m1 "^$1=" "$CONF" 2> /dev/null | cut -d= -f2 | tr -cd '0-9' | cut -c1-10)
    [ -n "$v" ] && [ "$v" != 0 ] || return 1
    [ "$(last "$1")" = "$v" ] && return 1
    remember "$1" "$v"
    now=$(date +%s)
    [ $((now - v)) -lt 600 ] && [ $((v - now)) -lt 600 ]
}

ota_requests() {
    req_new ring_req && ringer_set "$(get ring_to 2 0 2)"
    req_new lower_req && { ( ring_lower ) < /dev/null > /dev/null 2>&1 & }
    req_new full_req && { : > "$FULL"; loop charge 0; charge_apply; }
    req_new net_req && net_list
    req_new root_req && root_state
    req_new root_set && { root_set; root_state; }
    req_new reboot_req && do_reboot
    req_new check_req && start_bg ota_check
    req_new auto_req && start_bg ota_check auto
    req_new ota_req && start_bg ota_install
    req_new commit_req && start_bg ota_commit
}

write_status() {
    ensure_dir || return 0
    t=$DIR/.status.tmp
    slot=0; on_slot && slot=1
    {
        echo "applied=$(date +%s)"; echo "speech=$SPEECH"; echo "reload=$RELOAD"; echo "incall=$INCALL"
        echo "stock_nr=$S_NR"; echo "stock_exp=$S_EX"; echo "stock_mic=$S_MIC"; echo "stock_agc=$S_AGC"; echo "stock_es=$S_ES"
        echo "nr=$NR"; echo "exp=$EX"; echo "mic=$MIC"; echo "agc=$AGC"; echo "es=$ES"
        echo "update=$(getprop ro.f25.update)"; echo "infinity=$(getprop ro.infinity.build.version)"
        echo "android=$(getprop ro.build.version.release)"; echo "spl=$(getprop ro.build.version.security_patch)"
        echo "onslot=$slot"
    } > "$t"
    own "$t"; mv -f "$t" "$STATUS"
}

apply_all() {
    SPEECH=unchanged; RELOAD=none; INCALL=0
    in_call && INCALL=1
    speech_apply
    mic_apply
    ims_apply
    pcs_apply
    cts_apply
    pif_apply
    ui_apply
    name_apply
    lamp_apply
    hebdate_apply
    [ "$LOOPS" = 1 ] && { charge_apply; wifi_apply; hold_apply; }     # not from "apply": init ends everything that one leaves behind
    write_status
}

# ---------- carrier config: make the F25Fix_CarrierConfig overlay count ----------
# Telephony caches each SIM's carrier config and reuses it across updates, so a config cached before the overlay
# existed keeps the crashing iwlan proposal. Drop such a cache; the next boot builds it again with the fix (every
# update boots twice, so this happens by itself).
cc_refresh() {
    cmd overlay list 2> /dev/null | grep -q '\[x\] org.f25.fix.carrierconfig' || return 0
    for f in /data/user_de/0/com.android.phone/files/carrierconfig-com.android.carrierconfig-*.xml; do
        [ -f "$f" ] || continue
        grep -q 'iwlan.supported_integrity_algorithms_int_array' "$f" && grep -q 'qns.ims_transport_type_int' "$f" && continue
        rm -f "$f"
        say "dropped the cached carrier config $f (fix overlay applies on the next boot)"
    done
}

# ---------- loops that run only while a setting needs them ----------
# loop NAME VALUE: keep "f25d.sh NAME-loop VALUE" running, with that value; 0 = stop it
loop() {
    pf=/dev/f25d.$1; p=""; v=""
    [ -f "$pf" ] && read -r p v < "$pf"
    if [ -n "$p" ] && ! grep -q "$1-loop" "/proc/$p/cmdline" 2> /dev/null; then p=""; fi
    [ -n "$p" ] && [ "$v" = "$2" ] && return 0
    [ -n "$p" ] && kill -- "-$p" 2> /dev/null
    rm -f "$pf"
    [ "$2" = 0 ] && return 0
    setsid /system/bin/sh "$0" "$1-loop" "$2" < /dev/null > /dev/null 2>&1 &
    echo "$! $2" > "$pf"
}

# ---------- battery: stop charging at a chosen level ----------
# MediaTek's own switch. "0 1": the battery is not charged and the phone runs from the charger; "0 0": as usual. The
# kernel forgets it at every restart. Below the level minus 5 it charges again, so it does not switch all the time.
CHG=/proc/mtk_battery_cmd/current_cmd
BATTERY=/sys/class/power_supply/battery
FULL=/dev/f25d.full                          # "charge to 100% this time", until the charger is unplugged
plugged() {
    for f in /sys/class/power_supply/*/online; do
        o=0; read -r o < "$f"; [ "$o" = 1 ] && return 0
    done 2> /dev/null
    return 1
}
held() { a=0; b=0; read -r a b < "$CHG" 2> /dev/null; [ "$b" = 1 ]; }
charge_apply() {
    [ -e "$CHG" ] || return 0
    lim=$(get charge_limit 0 60 95)
    loop charge "$lim"
    if [ "$lim" = 0 ]; then
        held && echo "0 0" > "$CHG"
        rm -f "$FULL"
        echo f25charge > /sys/power/wake_unlock 2> /dev/null
    fi
}
charge_loop() {
    lim=$1; lock=0
    say "battery: holding at $lim%"
    while :; do
        cap=0; read -r cap < "$BATTERY/capacity"
        if plugged; then
            if held; then
                if [ "$cap" -le $((lim - 5)) ] || [ -e "$FULL" ]; then echo "0 0" > "$CHG"; say "battery: $cap%, charging"; fi
            elif [ "$cap" -ge "$lim" ] && ! [ -e "$FULL" ]; then
                echo "0 1" > "$CHG"; say "battery: $cap%, charging stopped"
            fi
            # stay awake on the way up, or the phone would sleep past the level
            if held || [ -e "$FULL" ]; then
                [ $lock = 1 ] && { echo f25charge > /sys/power/wake_unlock; lock=0; }
            elif [ $lock = 0 ]; then echo f25charge > /sys/power/wake_lock; lock=1; fi
            sleep 15
        else
            held && echo "0 0" > "$CHG"
            [ -e "$FULL" ] && rm -f "$FULL"
            [ $lock = 1 ] && { echo f25charge > /sys/power/wake_unlock; lock=0; }
            sleep 30
        fi
    done
}

# ---------- automatic modes: tell the app which Wi-Fi network the phone is on ----------
# An app hears about networks only while it runs. The kernel tells here, without polling; the app is started for a
# moment, only when the connection changed and only if one of the modes goes by a network.
wifi_ssid() { cmd wifi status 2> /dev/null | sed -n 's/^WifiInfo: SSID: "\(.*\)", BSSID: .*/\1/p' | head -n 1; }
modes_nudge() {
    am broadcast --user 0 -f 0x20 -n "$PKG/.ModesReceiver" -a org.f25.settings.MODES_REFRESH --es ssid "$(wifi_ssid)" > /dev/null 2>&1
}
wifi_apply() { loop wifi "$(get watch_wifi 0 0 1)"; }
wifi_loop() {
    was=$(wifi_ssid); modes_nudge
    ip -o monitor link dev wlan0 2> /dev/null | while read -r line; do
        while read -r -t 3 line; do :; done            # let it settle
        now=$(wifi_ssid)
        [ "$now" = "$was" ] && continue
        was=$now; modes_nudge
    done
}
# the saved networks, for the app's list
net_list() {
    ensure_dir || return 0
    t=$DIR/.networks.tmp
    { wifi_ssid; echo; cmd wifi list-networks 2> /dev/null | sed -n 's/^[0-9][0-9]*  *\(.*[^ ]\)  *[^ ][^ ]*$/\1/p' | sort -u; } > "$t"
    own "$t"; mv -f "$t" "$DIR/networks"
}

# ---------- hiding Magisk, for the app ----------
# The root of this version is only for this service, no app can see it. Only a phone whose owner also put Magisk on it has
# something to hide, and Magisk does it itself (DenyList): here it only hears from whom.
magisk_bin() { for m in /debug_ramdisk/magisk /sbin/magisk /data/adb/magisk/magisk /data/adb/magisk/magisk64 /data/adb/magisk/magisk32; do [ -x "$m" ] && { echo "$m"; return 0; }; done; return 1; }
ROOT_NEXT=/dev/f25d.magisk                  # what was asked now begins with the next start
magisk_kv() { "$M" --sqlite "SELECT value FROM settings WHERE key='$1'" 2> /dev/null | sed -n 's/^value=//p'; }
root_state() {
    ensure_dir || return 0
    t=$DIR/.root.tmp
    if M=$(magisk_bin) && ver=$("$M" -V 2> /dev/null | tr -cd '0-9') && [ -n "$ver" ]; then
        # the names of the apps that were allowed to use root: they lose it when they are hidden from
        uids=" $("$M" --sqlite "SELECT uid FROM policies WHERE policy=2" 2> /dev/null | sed -n 's/^uid=//p' | tr '\n' ' ') "
        allowed=$(pm list packages -U 2> /dev/null | tr -d '\r' | while read -r p u; do case "$uids" in *" ${u#uid:} "*) printf '%s,' "${p#package:}" ;; esac; done)
        list=$("$M" --denylist ls 2> /dev/null | grep -v '^isolated|')
        hidden=$(echo "$list" | cut -d'|' -f1 | sort -u)
        # Magisk says that it hides also when it does not: one too old for this Android does nothing. So look at what the
        # chosen apps that are running now really have in front of them
        on=0; "$M" --denylist status > /dev/null 2>&1 && on=1
        [ $on = 1 ] && [ -n "$list" ] && for i in $(pidof $(echo "$list" | cut -d'|' -f2)); do
            { [ -e "/proc/$i/root/system/bin/su" ] || grep -q magisk "/proc/$i/mounts" 2> /dev/null; } && { on=0; break; }
        done
        echo "magisk=$((ver / 1000)).$((ver % 1000 / 100))"; echo "on=$on"; on=$(magisk_kv denylist); echo "asked=${on:-0}"
        [ -f "$ROOT_NEXT" ] && echo "restart=1"
        echo "hidden=$(echo $hidden | tr ' ' ',')"
        echo "allowed=${allowed%,}"
    else echo "magisk="; fi > "$t"
    own "$t"; mv -f "$t" "$DIR/root"
}
root_set() {
    M=$(magisk_bin) || return 0
    [ -f "$DIR/root.want" ] || return 0
    # lines of "app|process": Magisk hides from a process, and an app may have several (Google's have, and a bank may look
    # for root in one of its own, or in one without rights: Magisk calls the app of these "isolated")
    want=$(grep -m1 '^hide=' "$DIR/root.want" | cut -d= -f2 | tr ',' '\n' | grep -E '^[A-Za-z][A-Za-z0-9_.]*[|][A-Za-z0-9_.:$]+$' | sort -u)
    is=$("$M" --denylist ls 2> /dev/null | sort -u)
    echo "$want" | while IFS='|' read -r p q; do [ -z "$q" ] || echo "$is" | grep -qxF "$p|$q" || "$M" --denylist add "$p" "$q" < /dev/null > /dev/null 2>&1; done
    echo "$is" | while IFS='|' read -r p q; do [ -z "$q" ] || echo "$want" | grep -qxF "$p|$q" || "$M" --denylist rm "$p" "$q" < /dev/null > /dev/null 2>&1; done
    # Magisk hides through Zygisk, which begins with the next start
    [ "$(magisk_kv zygisk)" = 1 ] && [ "$(magisk_kv denylist)" = 1 ] || : > "$ROOT_NEXT"
    "$M" --sqlite "REPLACE INTO settings (key,value) VALUES('zygisk',1)" > /dev/null 2>&1
    "$M" --denylist enable > /dev/null 2>&1
    [ "$(magisk_kv denylist)" = 1 ] || "$M" --sqlite "REPLACE INTO settings (key,value) VALUES('denylist',1)" > /dev/null 2>&1
    say "Magisk is hidden from: $(echo "$want" | cut -d'|' -f1 | sort -u | tr '\n' ' ' | cut -c1-300)"
}

# ---------- the ringer, for the app (Android ignores it from an app that is not on the screen) ----------
ringer_set() {
    st=$(txn audio_set_ringer_mode); [ -n "$st" ] || return 0
    service call audio "$st" i32 "$1" s16 android > /dev/null 2>&1
    say "automatic mode: ringer $1"
}
ringing() { dumpsys telephony.registry 2> /dev/null | grep -q 'mCallState=1'; }
ring_volume() { cmd media_session volume --stream 2 --get 2> /dev/null | sed -n 's/.*volume is \([0-9]*\) in.*/\1/p'; }
ring_volume_set() { cmd media_session volume --stream 2 --set "$1" > /dev/null 2>&1; }
# the phone was picked up while it rings: a third of the volume until the ringing ends
ring_lower() {
    was=$(ring_volume)
    [ -n "$was" ] && [ "$was" -gt 1 ] && ringing || return 0
    low=$(((was + 2) / 3)); i=0
    remember ring_back "$was"
    ring_volume_set $low
    while ringing && [ $i -lt 120 ]; do sleep 1; i=$((i + 1)); done
    [ "$(ring_volume)" = "$low" ] && ring_volume_set "$was"
    remember ring_back 0
}
ring_restore() {   # the phone restarted in the middle of that
    was=$(last ring_back); [ -n "$was" ] && [ "$was" != 0 ] || return 0
    ring_volume_set "$was"; remember ring_back 0
}

# ---------- call recording (BCR, a priv-app of this system) ----------
# The call log, for the caller's name in the file name, is a permission that Android refuses even when the user allows
# it, unless the installer cleared it. BCR brings a tool for that; its Magisk module runs it the same way.
BCR_APK=/system/priv-app/com.chiller3.bcr/com.chiller3.bcr.apk
bcr_ready() {
    [ -f $BCR_APK ] || return 0
    v=$(stat -c %s $BCR_APK); mkdir -p "$TMPD"
    [ "$(last bcr)" = "$v" ] && return 0
    if CLASSPATH=$BCR_APK app_process / com.chiller3.bcr.standalone.RemoveHardRestrictionsKt > "$TMPD/bcr.txt" 2>&1; then
        remember bcr "$v"; say "call recording: ready"
    else
        say "call recording: $(tail -n 1 "$TMPD/bcr.txt")"
    fi
    rm -f "$TMPD/bcr.txt"
}

# ---------- a long press on the navigation handle: Circle to Search, or the translation on the phone ----------
# Android's own choice stays Google. Only while there is no internet (hold_action 0), or always (2), our translation
# (f25/translate) takes its place. This cannot be left to the app: the picture of the screen may not be passed on
# from one app to another, and Google's screen opens only for the system. Android takes such a choice for 120 seconds
# at most and drops it by itself, so if this loop ever dies, the long press is Google's again.
# A VPN calls itself connected also when nothing is under it, so only the networks below it count.
net_online() {
    dumpsys connectivity networks 2> /dev/null | sed -n 's/^ *NetworkAgentInfo{.*Capabilities: \([A-Z_&]*\).*/\&\1\&/p' \
        | grep '&NOT_VPN&' | grep '&INTERNET&' | grep -q '&VALIDATED&'
}
# Google's app can answer only after it was updated from the store. Until then the long press is the translation's, also
# with internet.
google_answers() {
    cmd package query-activities --brief --user 0 -a android.app.contextualsearch.action.LAUNCH_CONTEXTUAL_SEARCH 2> /dev/null \
        | grep -q 'com.google.android.googlequicksearchbox/'
}
TR_PKG=org.f25.translate
hold_set() { cmd contextual_search set temporary-package "$@" > /dev/null 2>&1; }
hold_apply() {
    ran=0; [ -f /dev/f25d.hold ] && ran=1
    h=$(get hold_action 0 0 2); sh /system/bin/f25ed.sh is no_net no_gms && h=1      # a phone that blocks both has nothing to open
    case "$h" in 1) loop hold 0; [ $ran = 1 ] && hold_set ;; 2) loop hold 2 ;; *) loop hold 1 ;; esac
}
hold_loop() {
    hold_set; ours=0; soon=0; google=0
    ip -o monitor route 2> /dev/null | while :; do
        [ $google = 0 ] && google_answers && google=1
        if [ "$1" = 2 ] || [ $google = 0 ] || ! net_online; then hold_set "$TR_PKG" 120000; ours=1
        elif [ $ours = 1 ]; then hold_set; ours=0; fi
        wait=90; [ $soon -gt 0 ] && { wait=5; soon=$((soon - 1)); }
        read -r -t $wait line; r=$?
        if [ $r = 0 ]; then                            # a network came or went; Android needs some seconds to try it
            while read -r -t 1 line; do :; done; soon=4
        elif [ $r != 142 ]; then sleep 90; fi          # 142 = the time is up; anything else: "ip" is gone
    done
}

# ---------- actions of the key settings (run by f25keys: f25d.sh key ACTION [ARG]) ----------
locked() { dumpsys window policy 2> /dev/null | grep -q 'showing=true'; }

# Ring / vibrate / silent go straight to AudioService (as root). Since Android 15 AudioService ignores
# setRingerMode from an app that is not on screen ("AudioHardening"), so the F25 app's receiver switched the
# mode only while its settings were open. The binder numbers come from this image's framework.jar (written to
# /system/etc/f25-txn.conf at build time). Modes: 2 ring, 1 vibrate, 0 silent; $1 = the order to cycle through.
TXN=/system/etc/f25-txn.conf
txn() { grep -m1 "^$1=" "$TXN" 2> /dev/null | cut -d= -f2; }
ringer_key() {
    st=$(txn audio_set_ringer_mode); gt=$(txn audio_get_ringer_mode)
    [ -n "$st" ] && [ -n "$gt" ] || return 1
    set -- "$1" $(service call audio "$gt" 2> /dev/null | tr -s ' \t' '\n' | grep -E '^[0-9a-f]{8}$')
    [ "$2" = 00000000 ] || return 1
    cur=$(echo "$3" | sed 's/^0*//'); cur=${cur:-0}
    case "$cur" in 0|1|2) ;; *) return 1 ;; esac
    next=""; first=""; take=0
    for m in $1; do
        [ -n "$first" ] || first=$m
        if [ $take = 1 ]; then next=$m; break; fi
        [ "$m" = "$cur" ] && take=1
    done
    [ -n "$next" ] || next=$first
    service call audio "$st" i32 "$next" s16 android > /dev/null 2>&1 || return 1
    if [ "$next" = 1 ]; then ms=200; else ms=40; fi
    cmd vibrator_manager synced -f oneshot $ms > /dev/null 2>&1
    say "key: ringer mode $cur -> $next"
}
app_action() { am broadcast --user 0 -f 0x10000000 -n "$PKG/.KeyActionReceiver" -a org.f25.settings.KEY_ACTION --es action "$1" > /dev/null 2>&1; }

key_action() {
    case "$1" in
        ringer_vibrate) ringer_key "2 1" || app_action "$1" ;;
        ringer_silent) ringer_key "2 0" || app_action "$1" ;;
        ringer_cycle) ringer_key "2 1 0" || app_action "$1" ;;
        torch) app_action "$1" ;;
        camera)
            input keyevent KEYCODE_WAKEUP
            if locked; then a=android.media.action.STILL_IMAGE_CAMERA_SECURE; else a=android.media.action.STILL_IMAGE_CAMERA; fi
            am start --user 0 -a "$a" > /dev/null 2>&1 ;;
        app)
            case "$2" in ''|*[!A-Za-z0-9._/\$]*) return ;; esac
            input keyevent KEYCODE_WAKEUP
            am start --user 0 -n "$2" > /dev/null 2>&1 ;;
        call)
            case "$2" in ''|*[!0-9+*#]*) return ;; esac
            n=$(echo "$2" | sed 's/#/%23/g')
            input keyevent KEYCODE_WAKEUP
            am start --user 0 -a android.intent.action.CALL -d "tel:$n" > /dev/null 2>&1 ;;
        notifications) cmd statusbar expand-notifications ;;
        quick_settings) cmd statusbar expand-settings ;;
        dnd)
            if [ "$(settings get global zen_mode)" = 0 ]; then cmd notification set_dnd priority; else cmd notification set_dnd off; fi ;;
        # not where it is blocked, also when the key got its job before that
        wifi)
            sh /system/bin/f25ed.sh is no_wifi no_net && return
            if [ "$(settings get global wifi_on)" = 0 ]; then cmd wifi set-wifi-enabled enabled; else cmd wifi set-wifi-enabled disabled; fi ;;
        bluetooth)
            sh /system/bin/f25ed.sh is no_bluetooth && return
            if [ "$(settings get global bluetooth_on)" = 0 ]; then cmd bluetooth_manager enable; else cmd bluetooth_manager disable; fi ;;
        data)
            sh /system/bin/f25ed.sh is no_data no_net && return
            am broadcast --user 0 -f 0x20 -n org.f25.settings/.EditionReceiver -a org.f25.settings.DATA --es to toggle ;;      # (MobileData)
    esac
}

# Does this F21 have a camera on the front? The older ones are of two kinds, and only the camera's own service knows. f21face.sh
# reads the answer at the next start: without one there is no face unlock
f21_front() {
    [ "$PHONE" = F21 ] || return 0
    cams=$(dumpsys media.camera 2> /dev/null | grep -E '^ *(Number of camera devices|Facing): ')
    case "$cams" in
        *Facing:*Front*) [ -f /data/system/f25/front ] || { mkdir -p /data/system/f25; touch /data/system/f25/front; say "a camera on the front was found, face unlock comes with the next start"; } ;;
        *Facing:*) rm -f /data/system/f25/front ;;           # (no answer at all changes nothing)
    esac
}

FORCE=0; LOOPS=0
case "$1" in
    watch)
        LOOPS=1
        tail -n 400 "$LOG" > "$LOG.tmp" 2> /dev/null; mv -f "$LOG.tmp" "$LOG"; chmod 0644 "$LOG"
        say "start (update $(getprop ro.f25.update), root $(grep -m1 ' / ' /proc/mounts | cut -d' ' -f1))"
        ensure_dir
        conf_time=$(conf_stamp)
        sh /system/bin/f25ed.sh boot                     # the edition of the phone and what it blocks
        FORCE=1; apply_all; FORCE=0
        # the key settings switch ring / vibrate / silent; silent needs Do Not Disturb access
        cmd notification allow_dnd "$PKG" > /dev/null 2>&1
        # the automatic modes know a Bluetooth device by its address
        pm grant "$PKG" android.permission.BLUETOOTH_CONNECT > /dev/null 2>&1
        ring_restore
        bcr_ready
        cc_refresh
        ota_boot
        hebdate_refresh
        ( sleep 75; f21_front; fast_apps ) < /dev/null > /dev/null 2>&1 &
        # look for new updates a few minutes after boot and then twice a day
        ( sleep 240; while true; do pif_sync; hebdate_refresh; start_bg ota_check quiet; sleep 43200; done ) < /dev/null > /dev/null 2>&1 &
        while true; do
            while [ ! -d "$DIR" ]; do sleep 30; done
            # what was asked while nobody listened (all of the above takes a minute on the F21, and the page that chooses the
            # edition is open by then): one second after the listening began
            ( sleep 1; [ "$(conf_stamp)" = "$conf_time" ] || sh "$0" w "$DIR" f25.conf
              [ ! -f "$DIR/edition.req" ] || sh "$0" w "$DIR" edition.req ) < /dev/null > /dev/null 2>&1 &
            inotifyd "$0" "$DIR:wy"
            conf_time=$(conf_stamp)
            sleep 5
        done ;;
    apply|"")
        FORCE=1; apply_all ;;
    unlocked)
        ims_apply ;;
    commit)
        # manual run from a root shell: f25d.sh commit
        ota_commit ;;
    boot-commit)
        # early in the boot (f25d.rc, on zygote-start): right after an update, finish it while the phone is still
        # starting and restart by itself, so the user restarts only once
        on_slot || exit 0
        O_TARGET=$(getprop ro.f25.update)
        mkdir "$LOCK" 2> /dev/null || exit 0
        say "boot-commit: update $O_TARGET is running from the update slot, finishing it now"
        AUTO_REBOOT=1
        awake; ota_commit; sleepy; rmdir "$LOCK" ;;
    key)
        key_action "$2" "$3" ;;
    charge-loop)
        charge_loop "$2" ;;
    wifi-loop)
        wifi_loop ;;
    hold-loop)
        hold_loop "$2" ;;
    install)
        # manual run from a root shell: f25d.sh install (same as the app's install button)
        mkdir "$LOCK" 2> /dev/null || { echo "busy"; exit 1; }
        awake; ota_install; sleepy; rmdir "$LOCK"
        cat "$OTAST" ;;
    *)
        # inotifyd: EVENT DIR FILE - only react to the files that the app writes
        if [ "$3" = keys.conf ]; then lamp_apply; fi
        if [ "$3" = f25.conf ]; then LOOPS=1; apply_all; ota_requests; fi
        if [ "$3" = edition.req ]; then sh /system/bin/f25ed.sh request; fi ;;
esac
exit 0
