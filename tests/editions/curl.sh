#!/system/bin/sh
# the emulator has no curl, the phone has: as much of it as f25ed.sh uses, for http from the computer of the test
out=; how=GET
while [ $# -gt 0 ]; do
    case "$1" in
        -o) out=$2; shift ;;
        --connect-timeout|--max-time|--retry|--retry-delay|-C) shift ;;
        -*I) how=HEAD ;;                                 # only what the server says about the file
        -*) ;;
        *) url=$1 ;;
    esac
    shift
done
rest=${url#http://}; host=${rest%%/*}; page=/${rest#*/}
get() {
    printf '%s %s HTTP/1.0\r\n\r\n' $how "$page" | nc -w 8 "${host%:*}" "${host#*:}" | {
        IFS= read -r status; case "$status" in *" 200 "*) ;; *) exit 22 ;; esac
        while IFS= read -r line && [ "${#line}" -gt 1 ]; do [ $how = HEAD ] && printf '%s\n' "$line"; done
        cat
    }
}
if [ -n "$out" ]; then get > "$out"; else get; fi
