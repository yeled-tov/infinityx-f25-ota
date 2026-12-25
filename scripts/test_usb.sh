#!/bin/bash
# f25/system/bin/f25usb.sh: a number of its own for every phone, always the same one, and nothing at all where something is missing.
set -eu
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "${D:?}"' EXIT
sed -e "s|^CID=.*|CID=$D/cid|" -e "s|^TO=.*|TO=$D/to|" f25/system/bin/f25usb.sh > "$D/usb.sh"
[ "$(grep -c "$D" "$D/usb.sh")" = 2 ] || { echo "f25usb.sh has other paths now"; exit 1; }
mkdir "$D/bin" "$D/to"; printf '#!/bin/sh\ncat "%s/platform"\n' "$D" > "$D/bin/getprop"; chmod +x "$D/bin/getprop"; export PATH="$D/bin:$PATH"
is() { sh "$D/usb.sh"; now="$(cat "$D/to/serialnumber" 2> /dev/null || echo none)|$(cat "$D/to/product" 2> /dev/null || echo none)"
       [ "$now" = "$1" ] || { echo "f25usb: $2: $now, not $1"; exit 1; }; }
new() { echo 0123456789ABCDEF > "$D/to/serialnumber"; echo old > "$D/to/product"; }
own() { echo "$1-$(printf %s "$2" | sha256sum | cut -c1-8 | tr a-f A-F)|Qin $3"; }
A=150100424a5444345203a1b2c3d4e5f6 B=150100424a5444345203a1b2c3d4e5f7 no="0123456789ABCDEF|old"
echo mt6761 > "$D/platform"; echo $A > "$D/cid"
is "none|none" "no cable folder"
new; is "$(own F21 $A "F21 Pro")" "the first start"; is "$(own F21 $A "F21 Pro")" "the next start"
new; echo $B > "$D/cid"; is "$(own F21 $B "F21 Pro")" "another phone"; [ "$(own F21 $A x)" != "$(own F21 $B x)" ]
new; echo mt6768 > "$D/platform"; is "$(own F25 $B F25)" "an F25"
new; echo 1501 > "$D/cid"; is "$no" "a number that was cut off"
new; rm "$D/cid"; is "$no" "no number of the chip"
echo "f25usb: ok"
