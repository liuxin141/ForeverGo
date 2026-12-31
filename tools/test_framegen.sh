#!/usr/bin/env bash
# Host tests of the frame generation math that needs no phone.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
for test in "$ROOT"/app/src/test/cpp/framegen_*_test.cpp; do
    c++ -std=c++17 -O1 -g -Wall -Wextra -Werror -fsanitize=address,undefined -I "$ROOT/app/src/main/cpp/framegen" "$test" -o "$OUT/test"
    "$OUT/test"
done

# The real LSFG chain on a recording Vulkan; the headers come from the NDK the renderer is built with.
NDK="${ANDROID_NDK:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/27.1.12297006}"
LSFG="$ROOT/app/src/main/cpp/lsfg"
c++ -std=c++20 -O1 -g -Wall -Wextra -fsanitize=address,undefined -I "$LSFG" -idirafter "$(echo "$NDK"/toolchains/llvm/prebuilt/*/sysroot/usr/include)" \
    "$LSFG"/lsfg_{common,mipmaps,alpha,beta,gamma,delta,generate,chain}.cpp "$ROOT/app/src/test/cpp/lsfg_delta_wiring_test.cpp" -o "$OUT/test"
"$OUT/test"
