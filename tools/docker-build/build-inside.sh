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

# github.com is not reachable from some build networks; only then fall back to a mirror (the sha256 check still applies).
# Set GITHUB_PROXY explicitly to force a mirror, or to "" to insist on a direct connection.
if [ -z "${GITHUB_PROXY+x}" ]; then
    if curl -fsS -m 6 -o /dev/null https://github.com/ 2>/dev/null; then GITHUB_PROXY=""
    else GITHUB_PROXY="https://gh-proxy.com/"; fi
fi
export GITHUB_PROXY

PROTON=app/src/main/assets/bundled_components/proton-11.0-3-arm64ec.wcp
# The trim step rewrites the archive in place, so a repeat build restores the pristine copy first
# (its sha256 is checked by fetch_components.sh) and trims it again below. The copy lives outside
# app/src/main/assets because Gradle packages everything in assets into the APK (about 118 MB).
PRISTINE=tools/docker-build/cache/proton-11.0-3-arm64ec.wcp.orig
rm -f "$PROTON.orig"
[ -s "$PRISTINE" ] && cp -f "$PRISTINE" "$PROTON"

echo "== fetch components =="
bash tools/fetch_components.sh

echo "== trim 32-bit Proton files =="
[ -s "$PRISTINE" ] || { mkdir -p "$(dirname "$PRISTINE")"; cp "$PROTON" "$PRISTINE"; }
python3 tools/trim_proton_i386.py "$PROTON"

echo "== session bridge tests =="
sh tools/wow-session-bridge/test.sh

echo "== build session bridge =="
sh tools/wow-session-bridge/build.sh aarch64-w64-mingw32-clang app/src/main/assets/wow-session-bridge.exe
test -s app/src/main/assets/wow-session-bridge.exe

echo "== assemble Dev APK =="
# Everything under assets/ is packaged: drop stale backups or scratch files before Gradle runs.
find app/src/main/assets -type f \( -name '*.orig' -o -name '*.part' -o -name '*.bak' -o -name '*~' \) -delete

VARIANT="${1:-debug}"
case "$VARIANT" in
    debug) TASK=:app:assembleModernDebug; OUT=app/build/outputs/apk/modern/debug/app-modern-debug.apk ;;
    release) TASK=:app:assembleModernRelease; OUT=app/build/outputs/apk/modern/release/app-modern-release.apk ;;
    *) echo "usage: build-inside.sh [debug|release]" >&2; exit 2 ;;
esac

# services.gradle.org is unreachable here; fetch the same Gradle distribution from a mirror for this run only.
WRAPPER=gradle/wrapper/gradle-wrapper.properties
cp "$WRAPPER" "$WRAPPER.orig"
trap 'mv -f "$WRAPPER.orig" "$WRAPPER" 2>/dev/null || true' EXIT
sed -i 's#https\\://services.gradle.org/distributions/#https\\://mirrors.cloud.tencent.com/gradle/#' "$WRAPPER"
./gradlew --no-daemon --no-watch-fs -Pdev "$TASK"

ls -lh "$OUT"
