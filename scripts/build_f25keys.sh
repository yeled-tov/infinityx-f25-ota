#!/bin/bash
# Build f25keys (f25/keys/f25keys.c) for arm64 with the Android NDK.
# usage: build_f25keys.sh OUT
set -euo pipefail
OUT=$1
NDK=${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}
[ -d "$NDK" ] || { echo "Android NDK not found"; exit 1; }
CC=$(ls "$NDK"/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android30-clang)
SRC=$(cd "$(dirname "$0")/../f25/keys" && pwd)/f25keys.c
"$CC" -O2 -Wall -Wextra -Wno-unused-result -Wno-unused-parameter -fPIE -pie -o "$OUT" "$SRC"
"$NDK"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip "$OUT"
file "$OUT" 2>/dev/null || true
ls -l "$OUT"
