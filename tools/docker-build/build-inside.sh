#!/usr/bin/env bash
# Runs inside the build container: fetches runtime components and assembles the Dev APK.
# Invoked by tools/docker-build/build-dev.sh (docker run ... bash /src/tools/docker-build/build-inside.sh).
set -euo pipefail
cd /src

# Windows checkouts have CRLF; the Linux shell scripts and the Python helper must be LF.
for f in gradlew tools/fetch_components.sh tools/wow-session-bridge/test.sh tools/wow-session-bridge/build.sh tools/trim_proton_i386.py; do
    [ -f "$f" ] && sed -i 's/\r$//' "$f"
done
chmod +x gradlew

printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties

echo "== fetch components =="
bash tools/fetch_components.sh

echo "== trim 32-bit Proton files =="
python3 tools/trim_proton_i386.py app/src/main/assets/bundled_components/proton-11.0-3-arm64ec.wcp

echo "== session bridge tests =="
sh tools/wow-session-bridge/test.sh

echo "== build session bridge =="
sh tools/wow-session-bridge/build.sh aarch64-w64-mingw32-clang app/src/main/assets/wow-session-bridge.exe
test -s app/src/main/assets/wow-session-bridge.exe

echo "== assemble Dev APK =="
./gradlew --no-daemon --no-watch-fs -Pdev :app:assembleModernDebug

ls -lh app/build/outputs/apk/modern/debug/app-modern-debug.apk
