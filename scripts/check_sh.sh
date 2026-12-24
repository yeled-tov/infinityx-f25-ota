#!/bin/bash
# The phone's scripts run in Android's shell (mksh), which has aliases of its own: a function with such a name is never
# called, without any error. usage: check_sh.sh FILE...
bad=0
for f in "$@"; do
    sh -n "$f" || bad=1
    for n in autoload functions global hash history integer local login nameref nohup r stop suspend type source; do
        grep -nE "^[[:space:]]*$n[[:space:]]*\\(\\)" "$f" && { echo "$f: \"$n\" is an alias in Android's shell, choose another name"; bad=1; }
    done
    # f25d runs as phhsu_daemon: SELinux lets no app hand it an open file or the rows of an answer, so this always says "nothing",
    # and lets the phone app take no open file from it, so this always fails
    case "$f" in tests/*) continue ;; esac
    grep -nE '^[^#]*(^|[^a-zA-Z0-9_./-])content (query|read)' "$f" && { echo "$f: \"content query\" gets no answer in f25d, let the app ask"; bad=1; }
    grep -nE '^[^#]*(^|[^a-zA-Z0-9_./-])(svc data|cmd phone)' "$f" && { echo "$f: the phone app does not answer f25d, let the app do it"; bad=1; }
done
exit $bad
