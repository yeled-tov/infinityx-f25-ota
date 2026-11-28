#!/system/bin/sh
# f25d - applies the choices made in the "F25 settings" app (org.f25.settings).
# Started by /system/etc/init/f25d.rc as root in the phh service domain.
# The app only writes "key=number" lines; every value is range-checked here before it is used.
#
#   f25d.sh watch          apply now, then re-apply whenever the app saves (inotifyd)
#   f25d.sh apply          apply once
#   f25d.sh EVENT DIR FILE (called by inotifyd)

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

say() { echo "f25d: $*" > /dev/kmsg 2>/dev/null; }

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

# ---------- finish an on-phone update so Magisk works again ----------
# The Treble updater boots the new system from an image in /data (phh-ota). Magisk hooks the boot before
# that switch and is lost, so: copy the running image into the normal system partition (system_a in
# super), check it byte for byte, then stop using the image. After one reboot the phone boots system_a
# normally (with Magisk). If anything fails, /metadata/phh/img is kept and the phone keeps booting the image.
notify() {
    cmd notification post -S bigtext -t "$1" f25_ota "$2" > /dev/null 2>&1
}

u32_at() { dd if="$1" bs=1 skip="$2" count=4 2> /dev/null | od -A n -t u4 | tr -d ' \n'; }
u16_at() { dd if="$1" bs=1 skip="$2" count=2 2> /dev/null | od -A n -t u2 | tr -d ' \n'; }

ota_commit() {
    grep -q '^/dev/root-otaphh / ' /proc/mounts || return 0
    [ -s /metadata/phh/img ] || return 0
    src=/dev/root-otaphh
    sys=/dev/block/mapper/system_a
    [ -b "$src" ] && [ -b "$sys" ] || { say "commit: devices missing"; return 0; }
    sysdev=$(readlink -f "$sys")
    if grep -q -E "^($sys|$sysdev) " /proc/mounts; then say "commit: system_a is mounted"; return 0; fi
    [ "$(u16_at "$src" 1080)" = 61267 ] || { say "commit: no ext4 on $src"; return 0; }
    blocks=$(u32_at "$src" 1028); lbs=$(u32_at "$src" 1048)
    bs=$((1024 << lbs)); bytes=$((blocks * bs))
    asz=$(blockdev --getsize64 "$sys")
    if [ "$bytes" -le 0 ] || [ "$bytes" -gt "$asz" ]; then
        say "commit: image $bytes > system_a $asz"
        notify "העדכון הותקן" "המערכת החדשה גדולה ממחיצת המערכת, ולכן היא ממשיכה לפעול מתוך קובץ העדכון (בלי רוט)."
        return 0
    fi
    say "commit: copying $bytes bytes to system_a ($asz)"
    notify "משלים את העדכון…" "מעתיק את המערכת החדשה למחיצה הרגילה כדי להחזיר את הרוט. זה לוקח כמה דקות, אפשר להמשיך להשתמש בטלפון."
    # a writable view of exactly system_a's extents in super (the normal mapping is read-only)
    dst=$sys; rw=""
    if [ "$(blockdev --getro "$sys")" != 0 ]; then
        args=""; total=0; ok=1
        tbl=$(dmctl table system_a 2> /dev/null | grep -E '^[0-9]+-[0-9]+: ')
        oifs=$IFS; IFS='
'
        for l in $tbl; do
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
        if [ $ok != 1 ] || [ $((total * 512)) != "$asz" ]; then say "commit: unexpected system_a table"; return 0; fi
        dmctl delete f25_system_a_w > /dev/null 2>&1
        dmctl create f25_system_a_w $args > /dev/null 2>&1 || { say "commit: dmctl create failed"; return 0; }
        rw=$(dmctl getpath f25_system_a_w 2> /dev/null | tr -d ' \n')
        [ -b "$rw" ] || { dmctl delete f25_system_a_w; say "commit: no rw device"; return 0; }
        [ "$(blockdev --getsize64 "$rw")" = "$asz" ] || { dmctl delete f25_system_a_w; return 0; }
        dst=$rw
    fi
    dd if="$src" of="$dst" bs="$bs" count="$blocks" conv=fsync 2> /dev/null
    sync
    echo 3 > /proc/sys/vm/drop_caches
    a=$(head -c "$bytes" "$src" | sha256sum | cut -c1-64)
    b=$(head -c "$bytes" "$dst" | sha256sum | cut -c1-64)
    [ -n "$rw" ] && dmctl delete f25_system_a_w > /dev/null 2>&1
    if [ -n "$a" ] && [ "$a" = "$b" ]; then
        rm -f /metadata/phh/img
        sync
        say "commit: done ($a)"
        notify "העדכון הושלם ✓" "המערכת החדשה הועתקה ונבדקה. הפעל מחדש את הטלפון כדי שהרוט (Magisk) יחזור."
    else
        say "commit: verify failed ($a / $b), still booting from the update image"
        notify "השלמת העדכון נכשלה" "הטלפון ממשיך לפעול מתוך קובץ העדכון. ננסה שוב בהפעלה הבאה."
    fi
}

# after a finished update the image in /data is no longer used: free the space (only at boot, never
# while the updater has a slot mapped)
ota_cleanup() {
    grep -q '^/dev/root-otaphh / ' /proc/mounts && return 0
    [ -e /metadata/phh/img ] && return 0
    getprop | grep -q 'gsid.mapped_image.system_otaphh.*/dev' && return 0
    ls /data/gsi/phh/system_otaphh_* > /dev/null 2>&1 || return 0
    rm -f /data/gsi/phh/system_otaphh_* /metadata/gsi/phh/system_otaphh_* /metadata/gsi/phh/lp_metadata
    say "removed the old update image"
}

write_status() {
    [ -d "$DIR" ] || return 0
    owner=$(stat -c '%u:%g' "$DIR"); ctx=$(stat -c '%C' "$DIR")
    t=$DIR/.status.tmp
    {
        echo "applied=$(date +%s)"; echo "speech=$SPEECH"; echo "reload=$RELOAD"; echo "incall=$INCALL"
        echo "stock_nr=$S_NR"; echo "stock_exp=$S_EX"; echo "stock_mic=$S_MIC"; echo "stock_agc=$S_AGC"; echo "stock_es=$S_ES"
        echo "nr=$NR"; echo "exp=$EX"; echo "mic=$MIC"; echo "agc=$AGC"; echo "es=$ES"
    } > "$t"
    chown "$owner" "$t"; chmod 0644 "$t"; chcon "$ctx" "$t" 2>/dev/null
    mv -f "$t" "$STATUS"
}

apply_all() {
    SPEECH=unchanged; RELOAD=none; INCALL=0
    in_call && INCALL=1
    speech_apply
    ims_apply
    pcs_apply
    cts_apply
    write_status
}

FORCE=0
case "$1" in
    watch)
        FORCE=1; apply_all; FORCE=0
        ota_cleanup
        ota_commit &
        while true; do
            while [ ! -d "$DIR" ]; do sleep 30; done
            inotifyd "$0" "$DIR:wy"
            sleep 5
        done ;;
    apply|"")
        FORCE=1; apply_all ;;
    *)
        # inotifyd: EVENT DIR FILE - only react to the settings file itself
        [ "$3" = f25.conf ] && apply_all ;;
esac
exit 0
