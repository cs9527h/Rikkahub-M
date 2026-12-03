#!/usr/bin/env bash
# 装 CI 需要的 SDK 组件。两个 channel 都试，避免 android-37.2 还没进稳定源时整步失败。
set -uo pipefail

SDK_ROOT="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
SDK_MANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$SDK_MANAGER" ]; then
  SDK_MANAGER="$SDK_ROOT/cmdline-tools/16.0/bin/sdkmanager"
fi
test -x "$SDK_MANAGER"

yes | "$SDK_MANAGER" --licenses >/dev/null || true
"$SDK_MANAGER" --channel=3 "platform-tools" "platforms;android-37.2" "build-tools;37.0.0" \
  || "$SDK_MANAGER" --channel=3 "platform-tools" "platforms;android-37.0" "build-tools;37.0.0"
