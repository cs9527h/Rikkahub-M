#!/usr/bin/env python3
"""RM-007 后台唤醒契约：仓库内不得出现周期性调度 API。

验收口径里“减少轮询唤醒”只能靠代码事实证明，“同场景耗电下降”需要真机实测，
所以这里守的是前半句：新增代码如果再引入周期任务，CI 立刻红。

禁止（会把进程从 Doze/待机里拉起来，或在后台无限重排）：
- PeriodicWorkRequest / PeriodicWorkRequestBuilder / enqueueUniquePeriodicWork
- AlarmManager 的 setRepeating / setInexactRepeating / setExactAndAllowWhileIdle / setAlarmClock
- 自建 Handler + postDelayed 无限自递归的轮询（用 `POLLING_LOOP` 标记显式声明）

允许：
- OneTimeWorkRequest + enqueueUniqueWork（一次性、唯一、带约束）
- 进程内 coroutine delay（不唤醒设备，进程被杀即停）
- 用户显式启动的前台服务（聊天生成、后台 shell、媒体创建、Web 导出）

用法：
    python3 scripts/ci/test_background_wakeup_contract.py
    python3 scripts/ci/test_background_wakeup_contract.py --format json
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
SRC_ROOT = REPO_ROOT / "app" / "src" / "main"
MANIFEST = SRC_ROOT / "AndroidManifest.xml"

# (正则, 说明)
FORBIDDEN = [
    (re.compile(r"\bPeriodicWorkRequestBuilder\b"), "周期 WorkManager 任务会按最小间隔反复唤醒"),
    (re.compile(r"\benqueueUniquePeriodicWork\b"), "周期 WorkManager 入队"),
    (re.compile(r"\bsetRepeating\s*\("), "AlarmManager 周期闹钟"),
    (re.compile(r"\bsetInexactRepeating\s*\("), "AlarmManager 非精确周期闹钟"),
    (re.compile(r"\bsetExactAndAllowWhileIdle\s*\("), "精确闹钟可穿透 Doze"),
    (re.compile(r"\bsetAlarmClock\s*\("), "闹钟类唤醒"),
    (re.compile(r"POLLING_LOOP"), "自建轮询循环（如确有必要，请改事件驱动）"),
]

# 允许的前台服务必须能说出来源；这里只做清单输出，供人工/报告核对，不作为失败条件。
FOREGROUND_HINT = re.compile(r"startForeground\s*\(")


def strip_comments(text: str) -> str:
    """去掉 // 与 /* */，避免注释里提到禁用 API 就误报。"""
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    text = re.sub(r"//[^\n]*", "", text)
    return text


def scan_source() -> tuple[list[dict], list[str]]:
    violations: list[dict] = []
    files = sorted(SRC_ROOT.rglob("*.kt"))
    for path in files:
        rel = path.relative_to(REPO_ROOT).as_posix()
        raw = path.read_text(encoding="utf-8", errors="ignore")
        code = strip_comments(raw)
        for lineno, line in enumerate(code.splitlines(), start=1):
            for pattern, reason in FORBIDDEN:
                if pattern.search(line):
                    violations.append(
                        {
                            "file": rel,
                            "line": lineno,
                            "pattern": pattern.pattern,
                            "reason": reason,
                            "code": line.strip()[:160],
                        }
                    )
    return violations, [p.relative_to(REPO_ROOT).as_posix() for p in files]


def foreground_services() -> list[dict]:
    if not MANIFEST.exists():
        return []
    xml = MANIFEST.read_text(encoding="utf-8", errors="ignore")
    services = []
    for match in re.finditer(r"<service\b[^>]*android:name=\"([^\"]+)\"[^>]*>?", xml):
        name = match.group(1)
        simple = name.rsplit(".", 1)[-1]
        services.append({"name": name, "simple": simple})
    return services


def main() -> int:
    parser = argparse.ArgumentParser(description="RM-007 后台唤醒契约")
    parser.add_argument("--format", choices=["text", "json"], default="text")
    args = parser.parse_args()

    violations, scanned = scan_source()
    services = foreground_services()
    result = {
        "scanned_files": len(scanned),
        "violations": violations,
        "manifest_services": services,
        "verdict": "pass" if not violations else "fail",
    }

    if args.format == "json":
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        print(f"扫描 {len(scanned)} 个 Kotlin 文件；前台服务 {len(services)} 个")
        for service in services:
            print(f"  - service {service['simple']}")
        if violations:
            print(f"发现 {len(violations)} 处周期唤醒调用：")
            for item in violations:
                print(f"  {item['file']}:{item['line']}  {item['code']}")
                print(f"    → {item['reason']}")
        else:
            print("未发现周期调度 API（PeriodicWorkRequest / 周期 Alarm / 自建轮询）。")
            print("结论：仓库内没有周期性唤醒源；“同场景耗电下降”仍需真机对比实测。")

    return 0 if not violations else 1


if __name__ == "__main__":
    sys.exit(main())
