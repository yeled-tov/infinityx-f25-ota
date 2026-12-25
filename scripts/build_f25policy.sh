#!/bin/bash
# Build f25policy (f25/policy/f25policy.c) for arm64 with the Android NDK: static, because it runs before any library is there.
# usage: build_f25policy.sh OUT [-D...]
set -euo pipefail
OUT=$1; shift
NDK=${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}
[ -d "$NDK" ] || { echo "Android NDK not found"; exit 1; }
B=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
"$B/aarch64-linux-android30-clang" -O2 -Wall -Wextra -Werror -static "$@" -o "$OUT" "$(cd "$(dirname "$0")/../f25/policy" && pwd)/f25policy.c"
"$B/llvm-strip" "$OUT"
! "$B/llvm-readelf" -l "$OUT" | grep -q INTERP || { echo "it needs a linker"; exit 1; }
ls -l "$OUT"
