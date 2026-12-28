# Linux build environment for ForeverGo Dev (JDK 21 + Android SDK 36 + NDK 27 + LLVM-MinGW + Lua 5.4).
# Based on the tool list in DEVICE-AGENT.md and .github/workflows/release.yml.
FROM ubuntu:24.04

ENV DEBIAN_FRONTEND=noninteractive \
    ANDROID_HOME=/opt/android-sdk \
    JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 \
    LLVM_MINGW=llvm-mingw-20261104-ucrt-ubuntu-22.04-x86_64 \
    GRADLE_USER_HOME=/gradle-cache \
    PATH=/opt/android-sdk/cmdline-tools/latest/bin:/opt/android-sdk/platform-tools:/opt/llvm-mingw/bin:/usr/lib/jvm/java-21-openjdk-amd64/bin:$PATH

RUN apt-get update && apt-get install -y --no-install-recommends \
        openjdk-21-jdk-headless git curl ca-certificates unzip xz-utils python3 perl zstd lua5.4 file gcc libc6-dev \
    && ln -sf /usr/bin/lua5.4 /usr/bin/lua \
    && rm -rf /var/lib/apt/lists/*

# Android command line tools + SDK packages the app compiles against.
RUN mkdir -p "$ANDROID_HOME/cmdline-tools" \
    && cd /tmp \
    && curl -fsSL --retry 3 -o cmdline-tools.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip \
    && unzip -q cmdline-tools.zip -d "$ANDROID_HOME/cmdline-tools" \
    && mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest" \
    && rm cmdline-tools.zip \
    && yes | sdkmanager --licenses > /dev/null \
    && sdkmanager "platform-tools" "platforms;android-36" "build-tools;35.0.0" "build-tools;36.0.0" "ndk;27.3.13750724" > /dev/null \
    && rm -rf "$ANDROID_HOME/.temp" "$ANDROID_HOME/.downloadIntermediates"

# LLVM-MinGW (UCRT), same release and hash as the release workflow, for wow-session-bridge.exe.
# The tarball is downloaded on the host by tools/docker-build/build-dev.sh (github.com is often unreachable
# inside Docker), copied in here, and still checked against the pinned sha256.
COPY llvm-mingw.tar.xz /tmp/llvm-mingw.tar.xz
RUN cd /tmp \
    && echo "919380403de87dca3c581c2053230cd298af5e891286628ba0613b7fed370926  llvm-mingw.tar.xz" | sha256sum -c - \
    && tar -xJf llvm-mingw.tar.xz -C /opt \
    && mv "/opt/$LLVM_MINGW" /opt/llvm-mingw \
    && rm llvm-mingw.tar.xz \
    && aarch64-w64-mingw32-clang --version | head -1

RUN git config --global --add safe.directory '*'

WORKDIR /src
