#!/usr/bin/env bash
# Convenience wrapper: build the image (cached) and build the Dev APK in the current checkout.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
image="${IMAGE:-forevergo-build}"
dest="$repo/app/src/main/assets/bundled_components"

# downloads.gamenative.app is reachable from the host but not from the container, so fetch the wrapper archives here.
mkdir -p "$dest"
for f in wrapper.tzst wrapper-gamenative-20261212.tzst; do
    if [ ! -s "$dest/$f" ]; then
        echo "fetching $f on the host"
        curl -fL --retry 3 -o "$dest/$f.part" "https://downloads.gamenative.app/graphics_driver/$f" && mv "$dest/$f.part" "$dest/$f"
    fi
done

# LLVM-MinGW is fetched on the host and copied into the image (github.com is usually unreachable in Docker).
toolchain="$repo/tools/docker-build/llvm-mingw.tar.xz"
if [ ! -s "$toolchain" ]; then
    url="https://github.com/mstorsjo/llvm-mingw/releases/download/20261104/llvm-mingw-20261104-ucrt-ubuntu-22.04-x86_64.tar.xz"
    echo "fetching LLVM-MinGW on the host"
    curl -fL --retry 3 -o "$toolchain.part" "$url" || curl -fL --retry 3 -o "$toolchain.part" "https://gh-proxy.com/$url" || curl -fL --retry 3 -o "$toolchain.part" "https://ghproxy.net/$url"
    mv "$toolchain.part" "$toolchain"
fi

docker build -t "$image" "$repo/tools/docker-build"
# Named volumes keep the Gradle cache and downloaded runtime components between runs.
# Pass the build variant through: build-dev.sh [debug|release] (default debug).
docker run --rm \
    -v "$repo:/src" \
    -v forevergo-gradle-cache:/gradle-cache \
    "$image" \
    bash /src/tools/docker-build/build-inside.sh "${1:-debug}"
