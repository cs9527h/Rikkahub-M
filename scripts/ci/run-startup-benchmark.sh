#!/usr/bin/env bash
# RM-010：在模拟器上跑 Macrobenchmark 的 StartupBenchmarks。
# 单独抽成脚本，是因为 emulator-runner 的 script 入参只接受一行命令，
# 而这里需要「先编译安装、再跑基准」两步，任何一步失败都要让作业红掉。
set -euo pipefail

TEST_CLASS=me.rerere.baselineprofile.StartupBenchmarks

echo "== 构建并运行 $TEST_CLASS =="
bash scripts/ci/gradle-retry.sh ./gradlew \
  :app:baselineprofile:connectedBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class="$TEST_CLASS" \
  --stacktrace --no-daemon

echo "== 基准产物 =="
find app/baselineprofile/build -name '*benchmarkData.json' -print || true
find app/build/outputs -name 'output-metadata.json' -print || true
