"""拒绝把异常原文或堆栈直接写进日志（RM-066 诊断脱敏的源码门禁）。

两种写法会绕过 `formatExceptionForLog` 的脱敏，把异常 message / 完整堆栈写进
logcat（崩溃上报关闭后仍可能被用户导出或第三方日志工具读取）：

1. `printStackTrace()`：直接写标准错误，带 message 与全部代码帧；
2. `Log.<level>(...)` 里用 `.message` 插值：异常正文常见端点 URL、密钥片段与
   请求体。

规则扫 `app/src/main` 与 `ai/src/main` 的 Kotlin 源码，注释行不算。需要保留原样的位置（例如
崩溃处理把堆栈写进用户可见的崩溃文件）应改用显式白名单，而不是放宽规则。
"""
from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
DEFAULT_SOURCE_ROOTS = (
    ROOT / "app" / "src" / "main",
    ROOT / "ai" / "src" / "main",
)

PRINT_STACK_TRACE = re.compile(r"\.printStackTrace\(\s*\)")
LOG_MESSAGE = re.compile(r"\bLog\.[vdiew]\w*\(")

ALLOWLIST = {
    # 崩溃处理把堆栈写进本地崩溃文件，是用户主动上传的证据，不经过 logcat
    "app/src/main/java/me/rerere/rikkahub/utils/CrashHandler.kt",
}


def scan_text(relative_path: str, text: str) -> list[tuple[int, str]]:
    """返回 (行号, 原因) 列表，行号从 1 开始。"""
    if relative_path in ALLOWLIST:
        return []
    problems: list[tuple[int, str]] = []
    in_block_comment = False
    for number, raw in enumerate(text.splitlines(), start=1):
        line = raw.strip()
        if in_block_comment:
            if "*/" in line:
                in_block_comment = False
            continue
        if line.startswith("/*"):
            if "*/" not in line:
                in_block_comment = True
            continue
        if line.startswith("//"):
            continue
        code = raw.split("//", 1)[0]
        if PRINT_STACK_TRACE.search(code):
            problems.append((number, "printStackTrace() 写入完整堆栈"))
        elif LOG_MESSAGE.search(code) and ".message" in code:
            problems.append((number, "日志插值异常 message 未脱敏"))
    return problems


def scan_tree(source_root: Path) -> list[tuple[str, int, str]]:
    problems: list[tuple[str, int, str]] = []
    for path in sorted(source_root.rglob("*.kt")):
        try:
            relative = path.relative_to(ROOT).as_posix()
        except ValueError:
            relative = path.name
        try:
            text = path.read_text(encoding="utf-8")
        except OSError as error:
            problems.append((relative, 0, f"无法读取：{error}"))
            continue
        for number, reason in scan_text(relative, text):
            problems.append((relative, number, reason))
    return problems


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--source-root",
        action="append",
        default=None,
        help="可重复；默认扫 app/src/main 与 ai/src/main",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="只输出结论；有问题时退出码为 1（CI 用）",
    )
    args = parser.parse_args(argv)

    roots = [Path(item) for item in args.source_root] if args.source_root else list(DEFAULT_SOURCE_ROOTS)
    missing = [root for root in roots if not root.is_dir()]
    if missing:
        for root in missing:
            print(f"source root not found: {root}", file=sys.stderr)
        return 2

    problems = [problem for root in roots for problem in scan_tree(root)]
    if not problems:
        print("diagnostic redaction: ok")
        return 0

    for path, line, reason in problems:
        print(f"{path}:{line}: {reason}")
    print(f"\n{len(problems)} 处日志未脱敏；改用 me.rerere.common.util.formatExceptionForLog")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
