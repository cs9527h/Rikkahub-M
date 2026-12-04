#!/usr/bin/env python3
"""RM-073 数据兼容护栏：持久化的多态 `@Serializable` 层级必须在源码里写死判别符。

为什么需要这个检查
------------------
kotlinx.serialization 的多态判别符默认取**子类全限定名**。R8 开 `-repackageclasses 'o'`
之后全限定名统一变成 `o.*`，旧数据库 / 备份 JSON 里记录的判别符就对不上，反序列化
会静默丢掉分支（数据还在，但读出来变成默认值）。所以凡是会落库或进备份的多态层级，
每个子类都要显式 `@SerialName("<历史全限定名>")`，把契约钉在源码里，而不是依赖包名。

这个脚本在纯 python 上跑（本机没有 JDK / Android SDK），作为 CI 与本地 `pytest scripts`
的护栏：新加一个多态子类却忘了 `@SerialName` 时会直接失败。

用法：
    python3 scripts/check_polymorphic_serial_names.py          # 检查，失败退出码 1
    python3 scripts/check_polymorphic_serial_names.py -v       # 打印全部已覆盖层级
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

# 会被持久化（数据库 / DataStore / 备份 JSON）的源码根。UI / 网络 DTO 不在此列。
PERSISTED_ROOTS = (
    "app/src/main/java",
    "ai/src/main/java",
    "search/src/main/java",
    "speech/src/main/java",
    "mediagen/src/main/java",
)

# 有意豁免的层级：不写多态 JSON，所以没有判别符可失配。当前为空——2026-12-04 全仓核对后
# 每个落库/进备份的多态 @Serializable 层级都已显式写 @SerialName。以下层级已逐个确认
# **不会**产生判别符，因此没有列进来：
#   * PartMetadata（ai/ui/MessageMetadata.kt）：sealed interface 但**没有** @Serializable；
#     metadata 在序列化层是 JsonObject，读写走 reified 具体类型序列化器。
#   * ProviderQuota / UpdateCheckResult：没有 @Serializable，是运行期返回值/UI 联合类型。
#   * Screen（RouteActivity）：NavKey，只进 Bundle 供同进程保存恢复，不落库、不进备份。
#   * LogEntry：内存环形缓冲，只在本进程展示。
ALLOWED_WITHOUT_SERIAL_NAME: dict[str, str] = {}

ANNOTATION_BLOCK_RE = re.compile(r"^\s*@")
SERIAL_NAME_RE = re.compile(r"@SerialName\(")
TYPE_DECL_RE = re.compile(r"\b(class|object|interface)\s+([A-Z][A-Za-z0-9_]*)")
DECL_KEYWORD_RE = re.compile(r"\b(class|object)\b")


def kotlin_files() -> list[Path]:
    files: list[Path] = []
    for root in PERSISTED_ROOTS:
        directory = ROOT / root
        if directory.exists():
            files.extend(sorted(directory.rglob("*.kt")))
    return files


def strip_comments(text: str) -> str:
    """把注释替换成空白（保留换行与偏移），避免字符串里的 `//`、KDoc 里的示例被误删或误认。"""
    out: list[str] = []
    index = 0
    length = len(text)
    in_block = False
    quote: str | None = None
    while index < length:
        if in_block:
            if text.startswith("*/", index):
                in_block = False
                out.append("  ")
                index += 2
            else:
                out.append("\n" if text[index] == "\n" else " ")
                index += 1
            continue
        if quote is not None:
            if text.startswith(quote, index):
                out.append(quote)
                index += len(quote)
                quote = None
                continue
            if text[index] == "\\" and index + 1 < length:
                out.append("  ")
                index += 2
                continue
            # 字符串内容替换成空格：保留偏移与换行，但不让 "class Fake : Avatar()" 被当成声明
            out.append("\n" if text[index] == "\n" else " ")
            index += 1
            continue
        if text.startswith("/*", index):
            in_block = True
            out.append("  ")
            index += 2
            continue
        if text.startswith("//", index):
            while index < length and text[index] != "\n":
                out.append(" ")
                index += 1
            continue
        if text.startswith('"""', index):
            quote = '"""'
            out.append('"""')
            index += 3
            continue
        if text[index] == '"':
            quote = '"'
        out.append(text[index])
        index += 1
    return "".join(out)


def serializable_sealed_types(sources: dict[Path, str]) -> dict[str, Path]:
    """找出带 @Serializable 的 sealed class / sealed interface。"""
    parents: dict[str, Path] = {}
    pattern = re.compile(r"sealed\s+(?:class|interface)\s+([A-Z][A-Za-z0-9_]*)")
    for path, text in sources.items():
        for match in pattern.finditer(text):
            head = text[max(0, match.start() - 400):match.start()]
            # 只有紧邻声明的那段注解属于这个类
            annotations = head[head.rfind("}\n"):] if "}\n" in head else head
            if "@Serializable" in annotations:
                parents[match.group(1)] = path
    return parents


def _skip_balanced(text: str, index: int, open_char: str, close_char: str) -> int:
    """从 [index] 指向的开括号开始，返回匹配闭括号之后的下标。"""
    depth = 0
    while index < len(text):
        char = text[index]
        if char == open_char:
            depth += 1
        elif char == close_char:
            depth -= 1
            if depth == 0:
                return index + 1
        index += 1
    return index


def _supertypes(text: str, index: int) -> list[str]:
    """解析声明头之后的父类型列表（`class A(...) : B(), C` 里的 B / C）。"""
    length = len(text)
    while index < length and text[index] in " \t\n\r":
        index += 1
    # 泛型参数：class Framed<T>(...)
    if index < length and text[index] == "<":
        index = _skip_balanced(text, index, "<", ">")
        while index < length and text[index] in " \t\n\r":
            index += 1
    if index < length and text[index] == "(":
        index = _skip_balanced(text, index, "(", ")")
        while index < length and text[index] in " \t\n\r":
            index += 1
    if index >= length or text[index] != ":":
        return []
    index += 1
    body: list[str] = []
    depth = 0
    while index < length and len(body) < 400:
        char = text[index]
        if char in "(<[":
            depth += 1
        elif char in ")>]":
            depth -= 1
        elif char == "{" and depth == 0:
            break
        elif char in "\n\r" and depth == 0 and body and body[-1].strip().endswith(","):
            body.append(" ")
            index += 1
            continue
        elif char in "\n\r" and depth == 0:
            break
        body.append(char)
        index += 1
    raw = "".join(body)
    parts: list[str] = []
    depth = 0
    current = ""
    for char in raw:
        if char in "(<[":
            depth += 1
        elif char in ")>]":
            depth -= 1
        if char == "," and depth == 0:
            parts.append(current)
            current = ""
            continue
        current += char
    parts.append(current)
    names: list[str] = []
    for part in parts:
        cleaned = part.split("(")[0].strip()
        if not cleaned:
            continue
        names.append(cleaned.split(".")[-1].strip())
    return names


def subtypes_of(sources: dict[Path, str], parent: str) -> list[tuple[Path, int, str, bool]]:
    """返回 [(文件, 行号, 子类名, 是否已写 @SerialName)]，只认真正的继承声明。"""
    found: list[tuple[Path, int, str, bool]] = []
    declaration = re.compile(r"\b(class|object)\s+([A-Z][A-Za-z0-9_]*)")
    for path, text in sources.items():
        for match in declaration.finditer(text):
            line_start = text.rfind("\n", 0, match.start()) + 1
            line_text = text[line_start:text.find("\n", match.start()) if "\n" in text[match.start():] else len(text)]
            if "sealed" in line_text:
                continue
            if parent not in _supertypes(text, match.end()):
                continue
            line = text.count("\n", 0, match.start()) + 1
            annotations: list[str] = []
            cursor = line_start
            while cursor > 0:
                previous_end = cursor - 1
                previous_start = text.rfind("\n", 0, previous_end) + 1
                candidate = text[previous_start:previous_end].strip()
                if ANNOTATION_BLOCK_RE.match(candidate):
                    annotations.append(candidate)
                    cursor = previous_start
                    continue
                if not candidate:
                    cursor = previous_start
                    continue
                break
            has_serial_name = any(SERIAL_NAME_RE.search(a) for a in annotations)
            found.append((path, line, match.group(2), has_serial_name))
    return found


def check_sources(sources: dict[Path, str], label: Path | None = None) -> list[str]:
    """对给定的 (路径 → 源码) 映射做检查；供 main 与用例共用。"""
    parents = serializable_sealed_types(sources)
    problems: list[str] = []
    for parent, parent_path in sorted(parents.items()):
        subtypes = subtypes_of(sources, parent)
        if not subtypes:
            continue
        if parent in ALLOWED_WITHOUT_SERIAL_NAME:
            continue
        for path, line, name, has_serial_name in subtypes:
            if has_serial_name:
                continue
            location = path.relative_to(label) if label else path
            problems.append(
                f"{parent}.{name} 缺 @SerialName（{location}:{line}）："
                "R8 -repackageclasses 会改全限定名，旧 DB / 备份 JSON 的判别符将失配。"
                " 修法：加 @SerialName(\"<历史全限定名>\")，或在此脚本的豁免表里写明原因。"
            )
    return problems


def check(verbose: bool = False) -> list[str]:
    sources = {path: strip_comments(path.read_text(encoding="utf-8")) for path in kotlin_files()}
    if verbose:
        for parent, parent_path in sorted(serializable_sealed_types(sources).items()):
            subtypes = subtypes_of(sources, parent)
            if not subtypes:
                continue
            missing = [s for s in subtypes if not s[3]]
            print(
                f"{parent} ({parent_path.relative_to(ROOT)}): "
                f"{len(subtypes)} 个子类，缺 @SerialName {len(missing)} 个"
            )
    return check_sources(sources, label=ROOT)


def stale_allowlist() -> list[str]:
    """豁免表里已经不存在或已经写了 @SerialName 的条目，防止豁免表腐烂。"""
    sources = {path: strip_comments(path.read_text(encoding="utf-8")) for path in kotlin_files()}
    parents = serializable_sealed_types(sources)
    stale: list[str] = []
    for parent in ALLOWED_WITHOUT_SERIAL_NAME:
        if parent not in parents:
            stale.append(f"豁免项 {parent} 已不是持久化层里带 @Serializable 的 sealed 类型，请删除。")
            continue
        subtypes = subtypes_of(sources, parent)
        if subtypes and all(s[3] for s in subtypes):
            stale.append(f"豁免项 {parent} 的所有子类都写了 @SerialName，请删除豁免。")
    return stale


def main(argv: list[str]) -> int:
    verbose = "-v" in argv or "--verbose" in argv
    problems = check(verbose=verbose)
    problems.extend(stale_allowlist())
    if not problems:
        print("所有持久化多态 @Serializable 子类都写死了判别符。")
        return 0
    for problem in problems:
        print(f"::error title=多态判别符护栏::{problem}")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
