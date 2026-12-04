#!/usr/bin/env bash
# 真机（模拟器）界面截图：空态 / 输入态 / 发送后 / 消息菜单 / 抽屉，浅色与暗色各一组。
#
# 用途：UI 改动的视觉验收。CI 全绿、编译通过都不能说明界面好看，
# 只有真实渲染的截图可以。脚本不写入任何用户数据以外的内容，
# 也不导出 UI 文本（dump 只用来定位发送按钮坐标，用完即删）。
#
# 用法：bash scripts/capture-ui-screens.sh <label> [package]
#   label    输出目录名（如 baseline-v089 / candidate-v090）
#   package  要截图的包名，默认 debug 包
set -uo pipefail

label=${1:?expected label}
package=${2:-com.rikkahub.mate.debug}
activity="me.rerere.rikkahub.RouteActivity"
out="evidence/ui-$label"
mkdir -p "$out"

# 系统错误弹窗会抢焦点，把应用窗口挡掉
adb shell settings put global hide_error_dialogs 1 >/dev/null 2>&1 || true

shot() {
  local name=$1
  adb exec-out screencap -p > "$out/$name.png"
  # 空文件说明 screencap 失败，不要让残缺截图冒充证据
  if [ ! -s "$out/$name.png" ]; then
    echo "ERROR: $name.png is empty"
    return 1
  fi
  echo "captured $out/$name.png ($(wc -c < "$out/$name.png") bytes)"
}

# 从 uiautomator dump 里取某个 content-desc 元素的中心坐标。
# 只读取几何信息，落盘的 xml 会被删掉，不会带出界面文字。
center_of() {
  local desc=$1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
  adb pull /sdcard/ui.xml "$out/dump.xml" >/dev/null 2>&1 || return 1
  python3 - "$out/dump.xml" "$desc" <<'PY'
import sys, xml.etree.ElementTree as ET
path, want = sys.argv[1], sys.argv[2]
try:
    tree = ET.parse(path)
except Exception:
    sys.exit(1)
for node in tree.iter():
    if node.get("content-desc") == want:
        box = node.get("bounds", "")
        try:
            left, top = box.split("][")[0].strip("[]").split(",")
            right, bottom = box.split("][")[1].strip("[]").split(",")
            print((int(left) + int(right)) // 2, (int(top) + int(bottom)) // 2)
            sys.exit(0)
        except Exception:
            continue
sys.exit(1)
PY
  local rc=$?
  rm -f "$out/dump.xml"
  return $rc
}

capture_theme() {
  local theme=$1
  adb shell cmd uimode night "$theme" >/dev/null 2>&1 || true
  # 切深浅色后系统会跑一次转场，太早启动+截图会拍到半透明的中间帧
  # （实测出现过整屏亮度 95 的"浅色"截图）。这里多等两拍再启动、启动后再等两拍。
  sleep 4
  adb shell am force-stop "$package" >/dev/null 2>&1 || true
  sleep 2
  adb shell am start -W -n "$package/$activity" > "$out/$theme-start.txt" 2>&1 || return 1
  grep -q '^Status: ok' "$out/$theme-start.txt" || { echo "ERROR: app failed to start ($theme)"; return 1; }
  sleep 5

  # 1) 空态：顶栏 + 背景 + 输入框
  shot "$theme-1-empty" || return 1

  local size w h
  size=$(adb shell wm size | tr -d '\r' | awk '{print $3}')
  w=${size%x*}
  h=${size#*x}

  # 进程重启后抽屉会延迟恢复成展开态：先等一拍确认，关掉后再点输入框拿焦点。
  # 抽屉展开时输入会落到抽屉上，发送按钮也会被遮住，后面几步全部失效。
  sleep 2
  if center_of "Chat History" >/dev/null || center_of "聊天记录" >/dev/null; then
    adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
    sleep 1
  fi
  adb shell input tap $((w / 2)) $((h * 92 / 100)) >/dev/null 2>&1 || true
  sleep 1

  # 2) 输入态：输入框随文字变化的高度与工具行
  adb shell input text "Hello%sRikkahub" >/dev/null 2>&1 || true
  sleep 2
  if center_of "Chat History" >/dev/null || center_of "聊天记录" >/dev/null; then
    echo "note: drawer reopened while typing, retry after closing it"
    adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
    sleep 1
    adb shell input tap $((w / 2)) $((h * 92 / 100)) >/dev/null 2>&1 || true
    sleep 1
    adb shell input text "Hello%sRikkahub" >/dev/null 2>&1 || true
    sleep 2
  fi
  shot "$theme-2-typing" || return 1

  # 3) 发送后：用户气泡 + 无模型配置时的失败提示，用来检查消息排版。
  #    键盘盖住输入行时发送按钮点不到，先收起 IME；按钮语义节点在部分镜像上不暴露，
  #    直接点输入行右下角的发送圆钮（与空态截图同一位置）。
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
  sleep 1
  adb shell input tap $((w * 89 / 100)) $((h * 91 / 100)) >/dev/null 2>&1 || true
  sleep 5
  shot "$theme-3-sent" || true

  # 4) 消息操作菜单：长按用户气泡（与「更多」进同一个面板）。
  #    不能按 content-desc 找「更多」——顶栏的会话菜单用的是同一个描述，会点错。
  adb shell input swipe $((w / 2)) $((h * 22 / 100)) $((w / 2)) $((h * 22 / 100)) 900 >/dev/null 2>&1 || true
  sleep 2
  shot "$theme-4-message-menu" || true
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
  sleep 1

  # 5) 新建会话菜单（侧边栏）——检查抽屉与列表密度
  local menu
  if menu=$(center_of "Messages"); then
    adb shell input tap $menu >/dev/null 2>&1 || true
    sleep 2
    shot "$theme-5-drawer" || true
  fi
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
}

status=0
capture_theme no || status=1
capture_theme yes || status=1
# 恢复系统默认（浅色），避免影响后续任务
adb shell cmd uimode night no >/dev/null 2>&1 || true
exit $status
