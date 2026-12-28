#!/bin/bash
# the stand-in filter and the list of its files, as the download page of the real one has them; and the stand-in shop. usage: build.sh OUT_DIR KEY.pk8 CERT.pem
set -euo pipefail
mkdir -p "$1"; OUT=$(cd "$1" && pwd); KEY=$(realpath "$2"); CERT=$(realpath "$3"); cd "$(dirname "$0")"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); JAR=$(ls "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -1)
make() {      # FOLDER FILE [MANIFEST]
    W=$(mktemp -d); mkdir "$W/c" "$W/assets"
    [ "$1" = . ] && openssl req -x509 -newkey rsa:2048 -nodes -keyout /dev/null -outform DER -out "$W/assets/ca.der" -days 3650 -subj "/CN=Filter stand-in" 2> /dev/null
    "$BT/aapt2" compile --dir "$1/res" -o "$W/res.zip"
    "$BT/aapt2" link -o "$W/a.apk" -I "$JAR" -A "$W/assets" --manifest "${3:-$1/AndroidManifest.xml}" --min-sdk-version 30 --target-sdk-version 33 "$W/res.zip"
    # (a lambda needs a class that is not in android.jar)
    javac -nowarn -source 8 -target 8 -cp "$JAR" -d "$W/c" $(find "$1/src" -name '*.java') 2> "$W/err" || { cat "$W/err"; exit 1; }
    "$BT/d8" --release --min-api 30 --lib "$JAR" --output "$W" $(find "$W/c" -name '*.class')
    (cd "$W" && zip -q a.apk classes.dex); mkdir -p "$(dirname "$OUT/$2")"; "$BT/zipalign" -p -f 4 "$W/a.apk" "$W/b.apk"
    "$BT/apksigner" sign --v4-signing-enabled false --key "$KEY" --cert "$CERT" --out "$OUT/$2" "$W/b.apk"
}
make . FilterPhone.apk
# the shop as its site has it, and the newer one that can manage the phone
sed '/only in the newer version/,/<!-- to here -->/d' store/AndroidManifest.xml > "$OUT/older.xml"
make store kosherplay1.apk "$OUT/older.xml"; rm "$OUT/older.xml"
make store manager/kosherplay1.apk
sum=$(sha256sum "$OUT/FilterPhone.apk" | cut -c1-64); size=$(stat -c %s "$OUT/FilterPhone.apk")
cat > "$OUT/FilterPhone.json" <<J
{
 "version_name": "test",
 "files": [
  {
   "name": "FilterPhone-universal.apk",
   "abis": [ "x86_64", "arm64-v8a" ],
   "size": 1,
   "sha256": "0000000000000000000000000000000000000000000000000000000000000000"
  },
  {
   "name": "FilterPhone.apk",
   "abis": [ "arm64-v8a" ],
   "size": $size,
   "sha256": "$sum"
  }
 ]
}
J
cert=$(openssl x509 -in "$CERT" -outform DER | sha256sum | cut -c1-64)
sed -e 's#^url=.*#url=http://10.0.2.2:8098#' -e "s#^cert=.*#cert=$cert#" ../../../f25/system/etc/f25-filter > "$OUT/f25-filter.good"
sed -e 's#^url=.*#url=http://10.0.2.2:8098#' ../../../f25/system/etc/f25-filter > "$OUT/f25-filter"      # expects the real one's signature
sed -e 's#^url=.*#url=http://10.0.2.2:8098#' -e "s#^cert=.*#cert=$cert#" ../../../f25/system/etc/f25-store > "$OUT/f25-store.good"
sed -e 's#^url=.*#url=http://10.0.2.2:8098#' ../../../f25/system/etc/f25-store > "$OUT/f25-store"
cat "$OUT/f25-filter.good" "$OUT/f25-store.good"; ls -l "$OUT"
