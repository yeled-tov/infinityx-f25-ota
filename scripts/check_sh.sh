#!/bin/bash
# The phone's scripts run in Android's shell (mksh), which has aliases of its own: a function with such a name is never
# called, without any error. usage: check_sh.sh FILE...
bad=0
for f in "$@"; do
    sh -n "$f" || bad=1
    for n in autoload functions hash history integer local login nameref nohup r stop suspend type source; do
        grep -nE "^[[:space:]]*$n[[:space:]]*\\(\\)" "$f" && { echo "$f: \"$n\" is an alias in Android's shell, choose another name"; bad=1; }
    done
done
exit $bad
