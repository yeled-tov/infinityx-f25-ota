#!/system/bin/sh
# the emulator has no curl, the phone has: as much of it as f25ed.sh uses, for http from the computer of the test
out=
while [ $# -gt 0 ]; do
    case "$1" in
        -o) out=$2; shift ;;
        --connect-timeout|--max-time|--retry|--retry-delay|-C) shift ;;
        -*) ;;
        *) url=$1 ;;
    esac
    shift
done
rest=${url#http://}; host=${rest%%/*}; page=/${rest#*/}
get() {
    printf 'GET %s HTTP/1.0\r\n\r\n' "$page" | nc -w 8 "${host%:*}" "${host#*:}" | {
        IFS= read -r status; case "$status" in *" 200 "*) ;; *) exit 22 ;; esac
        while IFS= read -r line && [ "${#line}" -gt 1 ]; do :; done
        cat
    }
}
if [ -n "$out" ]; then get > "$out"; else get; fi
