#!/usr/bin/env bash
# Builds the app's own libhook_impl.so and puts it where the app packs it. Run it and commit the library after a change
# to the pinned adrenotools sources or tools/patches. The patch goes on a copy, so tools/build_renderer.sh is not affected.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
NDK="${ANDROID_NDK:-$SDK/ndk/27.1.12297006}"
CMAKE="$SDK/cmake/3.22.1/bin"
OUT="${BUILD_DIR:-$ROOT/app/build/hook_impl}"

"$ROOT/tools/fetch_renderer_sources.sh"
rm -rf "$OUT"
mkdir -p "$OUT"
cp -R "$ROOT/app/src/main/cpp/extras/adrenotools" "$OUT/src"
patch -d "$OUT/src" -p1 --forward --batch --fuzz=0 -i "$ROOT/tools/patches/hook-impl-resolve-on-first-use.patch"

"$CMAKE/cmake" -S "$OUT/src" -B "$OUT/build" -G Ninja -DCMAKE_MAKE_PROGRAM="$CMAKE/ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 \
    -DANDROID_STL=c++_static -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_SHARED_LINKER_FLAGS_RELEASE=-s
"$CMAKE/ninja" -C "$OUT/build" hook_impl
install -m 644 "$OUT/build/src/hook/libhook_impl.so" "$ROOT/app/src/modern/jniLibs/arm64-v8a/libhook_impl.so"
