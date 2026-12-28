#!/usr/bin/env bash
# Runs inside the build container: fetches runtime components and assembles the Dev APK.
# Invoked by tools/docker-build/build-dev.sh (docker run ... bash /src/tools/docker-build/build-inside.sh).
set -euo pipefail
cd /src

# Windows checkouts have CRLF; the Linux shell scripts, the checksum list and the Python helper must be LF.
for f in gradlew tools/fetch_components.sh tools/components.sha256 tools/wow-session-bridge/test.sh tools/wow-session-bridge/build.sh tools/trim_proton_i386.py; do
    [ -f "$f" ] && sed -i 's/\r$//' "$f"
done
chmod +x gradlew

printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties

# github.com is not reachable from some build networks; gh-proxy mirrors release assets and the sha256 check still applies.
export GITHUB_PROXY="${GITHUB_PROXY:-https://gh-proxy.com/}"

PROTON=app/src/main/assets/bundled_components/proton-11.0-3-arm64ec.wcp
# The trim step rewrites the archive in place, so a repeat build restores the pristine copy first
# (its sha256 is checked by fetch_components.sh) and trims it again below.
[ -s "$PROTON.orig" ] && cp -f "$PROTON.orig" "$PROTON"

echo "== fetch components =="
bash tools/fetch_components.sh

echo "== trim 32-bit Proton files =="
[ -s "$PROTON.orig" ] || cp "$PROTON" "$PROTON.orig"
python3 tools/trim_proton_i386.py "$PROTON"

echo "== session bridge tests =="
sh tools/wow-session-bridge/test.sh

echo "== build session bridge =="
sh tools/wow-session-bridge/build.sh aarch64-w64-mingw32-clang app/src/main/assets/wow-session-bridge.exe
test -s app/src/main/assets/wow-session-bridge.exe

echo "== assemble Dev APK =="
# services.gradle.org is unreachable here; fetch the same Gradle distribution from a mirror for this run only.
WRAPPER=gradle/wrapper/gradle-wrapper.properties
cp "$WRAPPER" "$WRAPPER.orig"
trap 'mv -f "$WRAPPER.orig" "$WRAPPER" 2>/dev/null || true' EXIT
sed -i 's#https\\://services.gradle.org/distributions/#https\\://mirrors.cloud.tencent.com/gradle/#' "$WRAPPER"
./gradlew --no-daemon --no-watch-fs -Pdev :app:assembleModernDebug

ls -lh app/build/outputs/apk/modern/debug/app-modern-debug.apk
