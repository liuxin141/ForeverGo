#!/usr/bin/env bash
# Convenience wrapper: build the image (cached) and build the Dev APK in the current checkout.
set -euo pipefail
repo="$(cd "$(dirname "$0")/../.." && pwd)"
image="${IMAGE:-forevergo-build}"

docker build -t "$image" "$repo/tools/docker-build"
# Named volumes keep the Gradle cache and downloaded runtime components between runs.
docker run --rm \
    -v "$repo:/src" \
    -v forevergo-gradle-cache:/gradle-cache \
    "$image" \
    bash /src/tools/docker-build/build-inside.sh
