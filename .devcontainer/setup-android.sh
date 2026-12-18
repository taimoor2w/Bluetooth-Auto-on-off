#!/usr/bin/env bash
set -euo pipefail

export ANDROID_HOME=/opt/android-sdk
export ANDROID_SDK_ROOT=/opt/android-sdk
CMDLINE_TOOLS_VERSION=15859902
GRADLE_VERSION=8.13

sudo mkdir -p "$ANDROID_HOME/cmdline-tools" /opt/gradle
sudo chown -R "$(id -un):$(id -gn)" "$ANDROID_HOME" /opt/gradle

if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  tmpdir="$(mktemp -d)"
  curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" -o "$tmpdir/cmdline-tools.zip"
  unzip -q "$tmpdir/cmdline-tools.zip" -d "$tmpdir"
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv "$tmpdir/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf "$tmpdir"
fi

yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null || true
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
  "platform-tools" \
  "platforms;android-36" \
  "build-tools;36.0.0"

if [ ! -x "/opt/gradle/gradle-${GRADLE_VERSION}/bin/gradle" ]; then
  tmpdir="$(mktemp -d)"
  curl -fsSL "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -o "$tmpdir/gradle.zip"
  unzip -q "$tmpdir/gradle.zip" -d /opt/gradle
  rm -rf "$tmpdir"
fi

sudo ln -sf "/opt/gradle/gradle-${GRADLE_VERSION}/bin/gradle" /usr/local/bin/gradle
sudo ln -sf "$ANDROID_HOME/platform-tools/adb" /usr/local/bin/adb

java -version
gradle --version
echo "Android SDK ready at $ANDROID_HOME"
echo "Build the APK with: cd BluetoothAutoOff && gradle assembleDebug"
