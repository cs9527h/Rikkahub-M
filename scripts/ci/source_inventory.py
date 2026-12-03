#!/usr/bin/env python3
"""RM-061：为每个源码文件生成可复查的静态证据清单。

只做机器能可靠回答的事：文件在哪、多少行、有哪些顶层声明、有没有同名测试、
被多少个其他文件引用、有多少 TODO/FIXME。结论列由这些证据派生，不猜测行为正确性。

用法：
    python3 scripts/ci/source_inventory.py --format json > docs/audit/source-inventory.json
    python3 scripts/ci/source_inventory.py --format markdown > docs/audit/source-inventory.md
    python3 scripts/ci/source_inventory.py --check     # CI：解析器自检，缺失/重复即失败
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import asdict, dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SKIP_DIRS = {".git", "build", ".gradle", "node_modules", ".idea", "generated"}
SOURCE_SUFFIXES = (".kt", ".java")
# 顶层声明：列 0 的 class/object/interface/fun/val/enum/typealias；缩进的都是成员，不算。
DECLARATION = re.compile(
    r"^(?:@\w+(?:\(.*\))?\s+)*"
    r"(?:public\s+|internal\s+|private\s+|open\s+|abstract\s+|sealed\s+|data\s+|inline\s+|suspend\s+|operator\s+)*"
    r"(?:class|interface|object|fun|val|var|enum\s+class|typealias)\s+([A-Za-z_][A-Za-z0-9_]*)"
)
TODO = re.compile(r"\b(TODO|FIXME|XXX)\b")
IDENTIFIER = re.compile(r"\b[A-Za-z_][A-Za-z0-9_]{2,}\b")


@dataclass(frozen=True)
class SourceFile:
    path: str
    module: str
    kind: str
    lines: int
    declarations: tuple[str, ...]
    test_files: tuple[str, ...]
    inbound_refs: int
    todos: int

    @property
    def conclusion(self) -> str:
        if not self.declarations:
            return "无顶层声明（脚本/资源类）"
        if self.test_files:
            return "有同名/匹配测试"
        if self.inbound_refs == 0:
            return "无引用且无测试，待人工确认"
        return "无测试，被其他代码引用"


def module_dirs(root: Path) -> list[Path]:
    return sorted(
        path for path in root.iterdir()
        if path.is_dir() and path.name not in SKIP_DIRS and (path / "src" / "main").exists()
    )


def source_files(root: Path) -> list[Path]:
    files: list[Path] = []
    for module in module_dirs(root):
        for suffix in SOURCE_SUFFIXES:
            files.extend(sorted((module / "src" / "main").rglob(f"*{suffix}")))
    return files


def test_files(root: Path) -> list[Path]:
    files: list[Path] = []
    for module in module_dirs(root):
        for source_set in ("test", "androidTest"):
            base = module / "src" / source_set
            if not base.exists():
                continue
            for suffix in SOURCE_SUFFIXES:
                files.extend(sorted(base.rglob(f"*{suffix}")))
    return files


def declarations_of(text: str) -> tuple[str, ...]:
    names: list[str] = []
    for line in text.splitlines():
        match = DECLARATION.match(line)
        if match and match.group(1) not in names:
            names.append(match.group(1))
    return tuple(names)


def reference_sources(root: Path) -> list[Path]:
    """清单与构建脚本里的注册也算引用：Android 组件和 convention plugin 不靠 import 引用。"""
    files: list[Path] = []
    for module in module_dirs(root):
        files.extend(sorted(module.rglob("AndroidManifest.xml")))
        files.extend(sorted(module.rglob("*.gradle.kts")))
        files.extend(sorted(module.rglob("*.gradle")))
    files.extend(sorted(root.glob("*.gradle.kts")))
    files.extend(sorted(root.glob("*.gradle")))
    files.extend(sorted((root / "gradle").glob("*.toml")) if (root / "gradle").exists() else [])
    return [path for path in files if path.is_file()]


def collect(root: Path) -> list[SourceFile]:
    tests = test_files(root)
    test_text = {path: "" for path in tests}
    sources = source_files(root)
    texts = {path: path.read_text(encoding="utf-8", errors="ignore") for path in sources}
    # 反向引用：按标识符建倒排，数「除自己外还有多少文件提到这个名字」。
    # 只按声明计数会把「被使用但没在本文件声明」的名字算成 0，结论会全变成死代码。
    reference_count: dict[str, int] = {}
    reference_texts = list(texts.values()) + [
        path.read_text(encoding="utf-8", errors="ignore") for path in reference_sources(root)
    ]
    for text in reference_texts:
        for token in set(IDENTIFIER.findall(text)):
            reference_count[token] = reference_count.get(token, 0) + 1

    rows: list[SourceFile] = []
    for path, text in sorted(texts.items()):
        rel = path.relative_to(root).as_posix()
        module = rel.split("/", 1)[0]
        names = declarations_of(text)
        stem = path.stem
        # 只按命名约定匹配测试：内容里出现某个通用类型名会被大量无关测试命中。
        wanted = {f"{stem}Test", f"{stem}Tests"}
        if stem.startswith("Abstract"):
            wanted.add(stem.removeprefix("Abstract") + "Test")
        matched_tests = tuple(
            test_path.relative_to(root).as_posix()
            for test_path in test_text
            if test_path.stem in wanted or test_path.stem.startswith(f"{stem}Test")
        )
        refs = sum(max(reference_count.get(name, 0) - 1, 0) for name in names) if names else 0
        rows.append(
            SourceFile(
                path=rel,
                module=module,
                kind=path.suffix.lstrip("."),
                lines=len(text.splitlines()),
                declarations=names,
                test_files=matched_tests,
                inbound_refs=refs,
                todos=len(TODO.findall(text)),
            )
        )
    return rows


def to_markdown(rows: list[SourceFile]) -> str:
    rows = sorted(rows, key=lambda row: row.path)
    total_lines = sum(row.lines for row in rows)
    modules: dict[str, list[SourceFile]] = {}
    for row in rows:
        modules.setdefault(row.module, []).append(row)
    untested = [row for row in rows if row.declarations and not row.test_files]
    unref = [row for row in untested if row.inbound_refs == 0]
    out: list[str] = []
    out.append("# 源码清单与静态证据（RM-061）\n")
    out.append(
        "由 `python3 scripts/ci/source_inventory.py --format markdown` 生成，"
        "同一输入必得同一输出。每行是机器可复查的证据，不是人工结论；"
        "「结论」只表示有没有测试、有没有引用，不代表代码正确。\n"
    )
    out.append(f"- 文件数：{len(rows)}；总行数：{total_lines}；模块数：{len(modules)}")
    out.append(f"- 有顶层声明但缺测试：{len(untested)}；其中同时没有任何引用：{len(unref)}\n")
    out.append("## 模块统计\n")
    out.append("| 模块 | 文件 | 行数 | 缺测试 | 无引用且无测试 |")
    out.append("| --- | ---: | ---: | ---: | ---: |")
    for module in sorted(modules):
        items = modules[module]
        out.append(
            f"| {module} | {len(items)} | {sum(item.lines for item in items)} | "
            f"{sum(1 for item in items if item.declarations and not item.test_files)} | "
            f"{sum(1 for item in items if item.declarations and not item.test_files and item.inbound_refs == 0)} |"
        )
    out.append("\n## 无引用且无测试（优先人工确认是否死代码）\n")
    if unref:
        out.append("| 文件 | 行数 | 顶层声明 |")
        out.append("| --- | ---: | --- |")
        for row in sorted(unref, key=lambda row: row.path):
            out.append(f"| {row.path} | {row.lines} | {', '.join(row.declarations[:4])} |")
    else:
        out.append("无。")
    out.append("\n## 逐文件清单\n")
    out.append("| 文件 | 行数 | 顶层声明 | 测试 | 引用 | TODO | 结论 |")
    out.append("| --- | ---: | --- | --- | ---: | ---: | --- |")
    for row in rows:
        declared = ", ".join(row.declarations[:6]) + ("…" if len(row.declarations) > 6 else "")
        tests = "、".join(Path(test).name for test in row.test_files[:3]) or "—"
        out.append(
            f"| {row.path} | {row.lines} | {declared or '—'} | {tests} | "
            f"{row.inbound_refs} | {row.todos} | {row.conclusion} |"
        )
    out.append("")
    return "\n".join(out)


def check(rows: list[SourceFile], root: Path) -> int:
    expected = sorted(path.relative_to(root).as_posix() for path in source_files(root))
    actual = sorted(row.path for row in rows)
    if expected != actual:
        missing = sorted(set(expected) - set(actual))
        extra = sorted(set(actual) - set(expected))
        print(f"inventory mismatch: missing={missing[:5]} extra={extra[:5]}", file=sys.stderr)
        return 1
    duplicates = len(actual) - len(set(actual))
    if duplicates:
        print(f"duplicate inventory rows: {duplicates}", file=sys.stderr)
        return 1
    if not rows:
        print("inventory is empty; module detection is broken", file=sys.stderr)
        return 1
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--format", choices=("json", "markdown"), default="markdown")
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args(argv)
    rows = collect(args.root)
    if args.check:
        return check(rows, args.root)
    if args.format == "json":
        print(json.dumps({"schema": 1, "files": [asdict(row) | {"conclusion": row.conclusion} for row in rows]},
                         ensure_ascii=False, indent=1))
    else:
        print(to_markdown(rows))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
