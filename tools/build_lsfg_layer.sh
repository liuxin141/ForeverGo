#!/usr/bin/env bash
# Builds liblsfg-vk-layer.so, the Legacy LSFG layer, from GameNative/lsfg-vk-android (MIT) at a pinned commit with
# tools/patches/lsfg-vk-delta-motion.patch, and puts it where the app packs it. The app build doesn't compile it, so run
# this and commit the library after every change, and raise RUNTIME_VERSION in LsfgVkManager.kt with it.
# PATCH= builds the source as it is; OUT_LIB= writes the library somewhere else.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
# The compiler of GameNative's own releases: with another one the library can't be compared with theirs.
NDK="${ANDROID_NDK:-$SDK/ndk/27.3.13750724}"
CMAKE="$SDK/cmake/3.22.1/bin"
OUT="${BUILD_DIR:-$ROOT/app/build/lsfg-layer}"
PATCH="${PATCH-$ROOT/tools/patches/lsfg-vk-delta-motion.patch}"
OUT_LIB="${OUT_LIB:-$ROOT/app/src/main/jniLibs/arm64-v8a/liblsfg-vk-layer.so}"
SRC="$OUT/src"

# path | url | commit. v1.0.5-android and the submodules it records; dxbc's recorded address is gone, GameNative's fork has the commit.
PINS=(
    ".|https://github.com/GameNative/lsfg-vk-android.git|d33caceb5e26cc6773834c00b4eb570ad4906272"
    "thirdparty/dxbc|https://github.com/GameNative/dxbc.git|78ab59a8aaeb43cd1b0a5e91ba86722433a10b78"
    "thirdparty/pe-parse|https://github.com/trailofbits/pe-parse.git|31ac5966503689d5693cd9fb520bd525a8710e17"
    "thirdparty/toml11|https://github.com/ToruNiina/toml11.git|be08ba2be2a964edcdb3d3e3ea8d100abc26f286"
    "thirdparty/volk|https://github.com/zeux/volk.git|be3dbd49bf77052665e96b6c7484af855e7e5f67"
)

[ -d "$NDK" ] || { echo "NDK not found at $NDK; install ndk;27.3.13750724 or set ANDROID_NDK" >&2; exit 1; }

# The checkout is this script's own and is put back to the pins on every run.
for pin in "${PINS[@]}"; do
    IFS='|' read -r path url commit <<< "$pin"
    dir="$SRC/$path"
    mkdir -p "$dir"
    [ -e "$dir/.git" ] || git -C "$dir" init -q
    git -C "$dir" cat-file -e "$commit^{commit}" 2>/dev/null || git -C "$dir" fetch -q --depth 1 "$url" "$commit"
    git -C "$dir" checkout -q --force --detach "$commit"
done
if [ -n "$PATCH" ]; then
    git -C "$SRC" apply "$PATCH"
    # Which images the delta passes read, checked on this machine before anything is built for the phone.
    rm -rf "$OUT/check" && mkdir -p "$OUT/check"
    HEADERS="$(echo "$NDK"/toolchains/llvm/prebuilt/*/sysroot/usr/include)"
    INCLUDES=(-I "$SRC"/framegen/include -I "$SRC"/framegen/public -I "$SRC"/framegen/v3.1_include -I "$SRC"/framegen/v3.1p_include
        -I "$SRC"/thirdparty/volk -idirafter "$HEADERS")
    cc -c "${INCLUDES[@]}" "$SRC/thirdparty/volk/volk.c" -o "$OUT/check/volk.o"
    for file in "$SRC"/framegen/src/*/*.cpp "$SRC"/framegen/v3.1{,p}_src/{*,shaders/*}.cpp "$ROOT/app/src/test/cpp/lsfg_layer_wiring_test.cpp"; do
        c++ -c -std=c++20 -g -w "${INCLUDES[@]}" "$file" -o "$OUT/check/$(echo "${file#"$SRC"/}" | tr / _).o" &
    done
    wait
    c++ "$OUT"/check/*.o -o "$OUT/check/wiring"
    "$OUT/check/wiring"
fi

# The library carries its build time; the source commit's makes every build the same.
SOURCE_DATE_EPOCH="$(git -C "$SRC" log -1 --format=%ct)"
export SOURCE_DATE_EPOCH
rm -rf "$OUT/build"

# The options of the source's scripts/build/android.sh. The prefix map keeps this machine's paths out of the library.
FLAGS="-DVK_USE_PLATFORM_ANDROID_KHR -ffile-prefix-map=$SRC=lsfg-vk-android"
"$CMAKE/cmake" -S "$SRC" -B "$OUT/build" -G Ninja -DCMAKE_MAKE_PROGRAM="$CMAKE/ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 \
    -DCMAKE_BUILD_TYPE=Release -DLSFGVK_ANDROID_WINE=ON -DVOLK_STATIC_DEFINES=VK_USE_PLATFORM_ANDROID_KHR \
    -DCMAKE_C_FLAGS="$FLAGS" -DCMAKE_CXX_FLAGS="$FLAGS" -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384"
"$CMAKE/ninja" -C "$OUT/build" lsfg-vk
"$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin/llvm-strip)" --strip-unneeded -o "$OUT_LIB" "$OUT/build/liblsfg-vk.so"
