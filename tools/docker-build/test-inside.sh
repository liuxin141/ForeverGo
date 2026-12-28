#!/usr/bin/env bash
# Runs the JVM unit tests inside the build container: test-inside.sh [gradle --tests filters...]
set -euo pipefail
cd /src

# Windows checkouts have CRLF; the Linux shell scripts and the checksum list must be LF.
for f in gradlew tools/fetch_components.sh tools/components.sha256 tools/wow-session-bridge/test.sh tools/wow-session-bridge/build.sh tools/trim_proton_i386.py; do
    [ -f "$f" ] && sed -i 's/\r$//' "$f"
done
chmod +x gradlew
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties

# services.gradle.org is unreachable here; fetch the same Gradle distribution from a mirror for this run only.
WRAPPER=gradle/wrapper/gradle-wrapper.properties
cp "$WRAPPER" "$WRAPPER.orig"
trap 'mv -f "$WRAPPER.orig" "$WRAPPER" 2>/dev/null || true' EXIT
sed -i 's#https\\://services.gradle.org/distributions/#https\\://mirrors.cloud.tencent.com/gradle/#' "$WRAPPER"

./gradlew --no-daemon --no-watch-fs -Pdev :app:testModernDebugUnitTest "$@"
