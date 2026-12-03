#!/usr/bin/env bash
# 装 CI 需要的 SDK 组件。两个 channel 都试，避免 android-37.2 还没进稳定源时整步失败。
set -uo pipefail

SDK_ROOT="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
SDK_MANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$SDK_MANAGER" ]; then
  SDK_MANAGER="$SDK_ROOT/cmdline-tools/16.0/bin/sdkmanager"
fi
test -x "$SDK_MANAGER"

# 带重试的组件安装：CDN 偶尔返回截断包，sdkmanager 会直接失败（实测 NDK 读到
# "Error reading Zip content from a SeekableByteChannel"），截断文件留在 $SDK_ROOT
# 之后每次重跑都会继续读同一个坏包。所以失败时先清掉本次组件的残留再重试。
install_component() {
  local package="$1"
  local attempt
  for attempt in 1 2 3; do
    if "$SDK_MANAGER" "$package" >/dev/null 2>&1; then
      return 0
    fi
    echo "::warning title=SDK 组件安装失败::${package} 第 ${attempt} 次失败，清理残留后重试"
    rm -rf "$SDK_ROOT/.temp" 2>/dev/null || true
    local name="${package%%;*}"
    local version="${package#*;}"
    if [ "$name" != "$package" ]; then
      rm -rf "$SDK_ROOT/$name/$version" 2>/dev/null || true
    fi
    sleep $((attempt * 10))
  done
  return 1
}

yes | "$SDK_MANAGER" --licenses >/dev/null || true
"$SDK_MANAGER" --channel=3 "platform-tools" "platforms;android-37.2" "build-tools;37.0.0" \
  || "$SDK_MANAGER" --channel=3 "platform-tools" "platforms;android-37.0" "build-tools;37.0.0"

# :terminal 的 externalNativeBuild 会让 AGP 在**配置阶段**自动补装 NDK，而这一步没法
# 被 gradle-retry 的断点保护，损坏的包会直接把整个 connected 任务判红。这里先把它装好，
# 让配置阶段只做探测。失败不致命（Gradle 仍会自己装，retry 包装也会兜住），
# 所以用 `|| true`，避免 AGP 换默认 NDK 版本时把 CI 卡死。
NDK_VERSION="${CI_NDK_VERSION:-28.2.13676358}"
if [ ! -d "$SDK_ROOT/ndk/$NDK_VERSION" ]; then
  echo "预装 NDK $NDK_VERSION（:terminal 的 externalNativeBuild 会在配置期自动下载）"
  install_component "ndk;$NDK_VERSION" || echo "::warning title=NDK 预装失败::交给 Gradle 自装，由 gradle-retry 兜底"
  rm -rf "$SDK_ROOT/ndk/$NDK_VERSION/.temp" 2>/dev/null || true
fi
