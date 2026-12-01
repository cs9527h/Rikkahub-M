#!/usr/bin/env bash
# 真机长会话数据生成 + 基础帧/内存采集。只操作已连接的物理设备，不伪造数据。
#
# 用法：
#   scripts/perf/run-physical-stress.sh 1000
#   COUNT=10000 OUT_DIR=docs/perf/runs scripts/perf/run-physical-stress.sh
#
# 前置：adb 可用、设备已解锁、允许 USB 调试；使用 githubDebug（debuggable，可 run-as 拉取报告）。
set -euo pipefail

COUNT="${1:-${COUNT:-1000}}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
OUT_DIR="${OUT_DIR:-docs/perf/runs}"
mkdir -p "$OUT_DIR"

case "$COUNT" in 100|1000|10000|20000) ;; *) echo "count must be 100/1000/10000/20000" >&2; exit 2;; esac
command -v adb >/dev/null || { echo "adb not found" >&2; exit 2; }
adb get-state >/dev/null 2>&1 || { echo "no adb device" >&2; exit 2; }

PKG="${PKG:-com.rikkahub.mate.debug}"
TEST_PKG="${PKG}.test"
RUNNER="androidx.test.runner.AndroidJUnitRunner"
SHA="$(git rev-parse HEAD 2>/dev/null || echo unknown)"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
MODEL="$(adb shell getprop ro.product.model | tr -d '\r')"
SDK="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
FINGERPRINT="$(adb shell getprop ro.build.fingerprint | tr -d '\r')"
IS_EMULATOR="$(adb shell getprop ro.kernel.qemu | tr -d '\r')"

if [ "$IS_EMULATOR" = "1" ]; then
  echo "refusing to label emulator data as physical: ro.kernel.qemu=1" >&2
  exit 3
fi

echo "== build =="
./gradlew :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest --stacktrace --no-daemon

APP_APK="$(find app/build/outputs/apk/github/debug -name '*.apk' | head -1)"
TEST_APK="$(find app/build/outputs/apk/androidTest -name '*.apk' | head -1)"
[ -n "$APP_APK" ] && [ -n "$TEST_APK" ] || { echo "APK not found" >&2; exit 4; }

echo "== install =="
adb install -r "$APP_APK" >/dev/null
adb install -r "$TEST_APK" >/dev/null
adb shell am force-stop "$PKG"

echo "== generate $COUNT messages =="
INSTRUMENT_OUT="$(adb shell am instrument -w \
  -e class me.rerere.rikkahub.stress.ChatStressDataGeneratorTest \
  -e messageCount "$COUNT" \
  "$TEST_PKG/$RUNNER")"
echo "$INSTRUMENT_OUT"

REPORT_JSON="$(adb shell run-as "$PKG" cat files/stress-report.json 2>/dev/null | tr -d '\r')"
[ -n "$REPORT_JSON" ] || { echo "stress-report.json not found; instrumentation failed" >&2; exit 5; }
CONVERSATION_ID="$(printf '%s' "$REPORT_JSON" | python3 -c 'import json,sys; print(json.load(sys.stdin)["conversationId"])')"

echo "== launch conversation =="
adb shell am force-stop "$PKG"
adb shell am start -n "$PKG/me.rerere.rikkahub.RouteActivity" --es conversationId "$CONVERSATION_ID" >/dev/null
sleep 4

MEMINFO="$(adb shell dumpsys meminfo "$PKG" | tr -d '\r')"
PID="$(adb shell pidof "$PKG" | tr -d '\r' | awk '{print $1}')"
[ -n "$PID" ] || { echo "app process not found" >&2; exit 6; }

# 10 次上滑，采集真实滚动帧；不做“平均值”伪装，保留原始 gfxinfo。
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
for _ in $(seq 1 10); do
  adb shell input swipe 540 1700 540 500 250 >/dev/null
  sleep 0.2
done
GFXINFO="$(adb shell dumpsys gfxinfo "$PKG" | tr -d '\r')"

python3 - "$OUT_DIR" "$STAMP" "$SHA" "$COUNT" "$MODEL" "$SDK" "$FINGERPRINT" "$CONVERSATION_ID" "$REPORT_JSON" "$MEMINFO" "$GFXINFO" <<'PY'
import json, os, re, sys
out_dir, stamp, sha, count, model, sdk, fingerprint, cid, report_json, meminfo, gfxinfo = sys.argv[1:]
def grab(pattern, text, default=None):
    m = re.search(pattern, text, re.M)
    return m.group(1).strip() if m else default
mem = {
    "totalPssKb": grab(r"TOTAL PSS:\s*(\d+)", meminfo),
    "javaHeapKb": grab(r"Java Heap:\s*(\d+)", meminfo),
    "nativeHeapKb": grab(r"Native Heap:\s*(\d+)", meminfo),
}
frames = {
    "totalFrames": grab(r"Total frames rendered:\s*(\d+)", gfxinfo),
    "jankyFrames": grab(r"Janky frames:\s*(\d+)", gfxinfo),
    "p50": grab(r"50th percentile:\s*([0-9.]+ms)", gfxinfo),
    "p90": grab(r"90th percentile:\s*([0-9.]+ms)", gfxinfo),
    "p95": grab(r"95th percentile:\s*([0-9.]+ms)", gfxinfo),
    "p99": grab(r"99th percentile:\s*([0-9.]+ms)", gfxinfo),
}
doc = {
    "schema": 1,
    "status": "raw-device-sample",
    "capturedAt": stamp,
    "gitSha": sha,
    "device": {"model": model, "sdk": sdk, "fingerprint": fingerprint, "emulator": False},
    "fixture": {"messageCount": int(count), "conversationId": cid},
    "generator": json.loads(report_json),
    "memory": mem,
    "scrollFrames": frames,
    "notes": [
        "gfxinfo 统计的是 10 次固定上滑期间的真实帧，未做平滑或补点。",
        "该文件是原始样本，不是验收结论；至少 10 次同设备运行后才能计算 P50/P95。",
    ],
}
path = os.path.join(out_dir, f"{stamp}-{sha[:8]}-{count}.json")
with open(path, "w", encoding="utf-8") as f:
    json.dump(doc, f, ensure_ascii=False, indent=2)
print(path)
PY
