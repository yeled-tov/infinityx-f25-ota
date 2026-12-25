#!/bin/bash
# The light of the keys: what lamp_apply in f25d.sh tells Android for each choice, only when it changed, and only on the F25.
set -e
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "${D:?}"' EXIT
mkdir "$D/f"
{
    echo "PHONE=\$1; DIR=$D/f; STATE=$D/state; say() { :; }; settings() { echo \"\$*\" >&3; }; exec 3>&1"
    grep -E '^(last|remember)\(\) \{' f25/system/bin/f25d.sh
    sed -n '/^lamp_apply() {/,/^}/p' f25/system/bin/f25d.sh
    echo lamp_apply
} > "$D/t.sh"
is() {      # WHAT PHONE LINES-OF-keys.conf EXPECTED
    printf "$3" > "$D/f/keys.conf"
    got=$(sh "$D/t.sh" "$2" | sed 's/ --lineage secure / /; s/button_//' | paste -sd, -)
    [ "$got" = "$4" ] || { echo "test_lamp: $1: got '$got', expected '$4'"; exit 1; }
}
is "nothing chosen"     F25 'long_ms 500\n'                  ''
is "2 seconds"          F25 'long_ms 500\nlight_ms 2000\n'   'delete brightness,put backlight_timeout 2000'
is "the same again"     F25 'long_ms 700\nlight_ms 2000\n'   ''
is "never"              F25 'light_ms 0\n'                   'put brightness 0'
is "10 seconds"         F25 'light_ms 10000\n'               'delete brightness,put backlight_timeout 10000'
is "as it was"          F25 'long_ms 500\n'                  'delete brightness,delete backlight_timeout'
is "no longer changed"  F25 'long_ms 500\n'                  ''
is "the F21"            F21 'light_ms 2000\n'                ''
echo "test_lamp: ok"
