#!/usr/bin/env python3
"""RM-069：Kotlin 顶层声明未引用扫描（保守、可基线化）。

这个脚本不是编译器，也不假装能替代 detekt。它做一件可验证的事：
把每个模块 `src/main` 下的 **列 0 顶层声明** 抽出来，再用去掉注释与字符串之后的
源码统计同名标识符的引用数，把「除声明自身外一次都没出现」的条目列为候选。

几条刻意的保守设定：

- 只认列 0 的声明。对象/伴生对象/类内部的成员一律不参与，避免把反射、序列化、
  Room、Compose 用到的成员误判成死代码。
- 注释和字符串内容在统计引用前被抹掉：文档里提到名字不算引用。
- 框架入口按注解和父类整体排除（@Serializable、@Entity、@Dao、@Composable、@Preview、
  @Module、@Provides、@Inject、@Keep 等，以及 Activity / Service / View 等 Android 组件）。
- 测试代码（`src/test`、`src/androidTest`）里的引用算「有人用」。
- 枚举与 `const val` 常量不报：它们经常只被 `valueOf`、反射或序列化按字符串使用。

用法：

    python3 scripts/ci/dead_code_scan.py                  # 打印候选（人读）
    python3 scripts/ci/dead_code_scan.py --json           # 机器读
    python3 scripts/ci/dead_code_scan.py --check-baseline # 只让新出现的候选导致退出码 1
    python3 scripts/ci/dead_code_scan.py --update-baseline

基线文件是 `scripts/ci/dead_code_baseline.txt`，每行形如
`app/main:fun:someHelper  # 说明`，键是 `模块/源集:种类:名字`，不含行号——行号会随
任何一次改动漂移，用它做门禁只会天天冲突。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
BASELINE_PATH = REPO_ROOT / "scripts/ci/dead_code_baseline.txt"

# 只扫这些模块，其他目录（web-ui、build、脚本生成的代码）不参与
MODULES = (
    "app",
    "ai",
    "common",
    "document",
    "material3",
    "search",
    "speech",
    "terminal",
    "ui",
    "web",
    "workspace",
)

SOURCE_SETS = ("main", "test", "androidTest")

# 列 0 的声明；修饰符顺序按常见写法排，允许省略
DECLARATION = re.compile(
    r"^(?P<annotations>(?:@\w+(?:\([^)]*\))?\s*)*)"
    r"(?P<modifiers>(?:(?:public|internal|private|protected|expect|actual|"
    r"suspend|inline|noinline|tailrec|operator|infix|external|"
    r"data|sealed|abstract|open|enum|annotation|value|fun)\s+)*)"
    r"(?P<kind>class|interface|object|typealias|fun|val|var)\s+"
    r"(?:<[^>]*>\s*)?"
    r"(?:[\w.]+\.)?"
    r"(?P<name>[A-Za-z_]\w*)",
)

# 这些注解意味着声明由框架按名字或反射调用，扫描器无法证明它没被用
FRAMEWORK_ANNOTATIONS = (
    "@Serializable",
    "@SerialName",
    "@JsonClass",
    "@Entity",
    "@Dao",
    "@Database",
    "@Embedded",
    "@Relation",
    "@TypeConverter",
    "@Composable",
    "@Preview",
    "@Module",
    "@Provides",
    "@Binds",
    "@IntoSet",
    "@Inject",
    "@Singleton",
    "@Keep",
    "@JvmName",
    "@JvmStatic",
    "@JsonProperty",
    "@Test",
    "@RunWith",
    "@HiltViewModel",
    "@HiltAndroidApp",
    "@AndroidEntryPoint",
    "@ContributesMultibinding",
    "@ContributesBinding",
    "@Parcelize",
)

# 这些父类/接口由系统或框架实例化
FRAMEWORK_SUPERTYPES = (
    "Activity",
    "AppCompatActivity",
    "ComponentActivity",
    "Fragment",
    "Service",
    "BroadcastReceiver",
    "ContentProvider",
    "Application",
    "View",
    "AppWidgetProvider",
    "Worker",
    "CoroutineWorker",
    "RoomDatabase",
    "TypeConverter",
    "PreviewParameterProvider",
    "DocumentsProvider",
    "TileService",
    "InputMethodService",
    "AccessibilityService",
    "MediaBrowserService",
)

# `class X : SomethingProvider()` 这类父类由系统实例化，按后缀整体排除
FRAMEWORK_SUPERTYPE_SUFFIXES = (
    "Activity()",
    "Service()",
    "Receiver()",
    "Provider()",
    "Fragment()",
    "Worker()",
    "Application()",
    "View(",
)

# 这些种类不报：常量、枚举、typealias 常被字符串化或反射使用
SKIP_KINDS = {"val", "var", "typealias"}


@dataclass(frozen=True)
class Declaration:
    module: str
    source_set: str
    path: str
    line: int
    kind: str
    name: str

    @property
    def key(self) -> str:
        return f"{self.module}/{self.source_set}:{self.kind}:{self.name}"

    def location(self) -> str:
        return f"{self.path}:{self.line}"


def strip_comments(text: str) -> str:
    """把注释抹成空格，保留换行与字符串内容。

    字符串里的 `${...}` 是真实调用，直接抹掉会把 `"${screen.appName()}"` 这类用法
    误判成死代码；字符串里的 `/*`、`//` 又不是注释，必须按字符串状态跳过。
    两边都要照顾，所以这里逐字符扫描并区分「代码 / 行注释 / 块注释 / 字符串」。
    """
    out: list[str] = []
    index = 0
    length = len(text)
    while index < length:
        char = text[index]
        nxt = text[index + 1] if index + 1 < length else ""
        if char == "/" and nxt == "/":
            end = text.find("\n", index)
            end = length if end == -1 else end
            out.append(" " * (end - index))
            index = end
            continue
        if char == "/" and nxt == "*":
            end = text.find("*/", index + 2)
            end = length if end == -1 else end + 2
            out.append("".join("\n" if c == "\n" else " " for c in text[index:end]))
            index = end
            continue
        if char == '"':
            # 原样复制字符串，包含其中的 ${...} 表达式
            quote_end = index + 1
            triple = text.startswith('"""', index)
            if triple:
                quote_end = index + 3
            while quote_end < length:
                if triple:
                    if text.startswith('"""', quote_end):
                        quote_end += 3
                        break
                else:
                    if text[quote_end] == "\\":
                        quote_end += 2
                        continue
                    if text[quote_end] == '"':
                        quote_end += 1
                        break
                    if text[quote_end] == "\n":
                        break
                quote_end += 1
            out.append(text[index:quote_end])
            index = quote_end
            continue
        out.append(char)
        index += 1
    return "".join(out)


def kotlin_files(module: str, source_set: str, repo_root: Path = REPO_ROOT) -> list[Path]:
    root = repo_root / module / "src" / source_set
    if not root.is_dir():
        return []
    return sorted(path for path in root.rglob("*.kt") if path.is_file())


def annotation_block(lines: list[str], start_line: int) -> str:
    """收集声明前面连续的注解行（多行注解按圆括号配平向上找）。"""
    collected: list[str] = []
    index = start_line - 1
    depth = 0
    while index >= 0:
        line = lines[index].strip()
        if not line:
            index -= 1
            continue
        if depth > 0 or line.startswith("@"):
            collected.append(line)
            depth += line.count("(") - line.count(")")
            depth = max(depth, 0)
            if depth == 0 and not line.startswith("@"):
                break
            index -= 1
            continue
        break
    return " ".join(reversed(collected))


def is_framework_owned(declaration: Declaration, header: str) -> bool:
    if any(annotation in header for annotation in FRAMEWORK_ANNOTATIONS):
        return True
    if any(supertype in header for supertype in FRAMEWORK_SUPERTYPES):
        return True
    if any(suffix in header for suffix in FRAMEWORK_SUPERTYPE_SUFFIXES):
        return True
    return False


def collect_declarations(repo_root: Path = REPO_ROOT) -> list[Declaration]:
    declarations: list[Declaration] = []
    for module in MODULES:
        for source_set in SOURCE_SETS:
            for path in kotlin_files(module, source_set, repo_root):
                raw = path.read_text(encoding="utf-8", errors="replace")
                lines = raw.splitlines()
                for index, line in enumerate(lines):
                    if not line or line[0].isspace():
                        continue
                    match = DECLARATION.match(line)
                    if not match:
                        continue
                    kind = match.group("kind")
                    if kind in SKIP_KINDS:
                        continue
                    modifiers = match.group("modifiers") or ""
                    header = (annotation_block(lines, index) + " " + line).strip()
                    if " enum " in f" {modifiers} " or header.startswith("enum "):
                        continue
                    if source_set != "main":
                        # JUnit 用反射按类名实例化测试，扫描器无法证明它没被用
                        continue
                    declaration = Declaration(
                        module=module,
                        source_set=source_set,
                        path=str(path.relative_to(repo_root)),
                        line=index + 1,
                        kind=kind,
                        name=match.group("name"),
                    )
                    if is_framework_owned(declaration, header):
                        continue
                    declarations.append(declaration)
    return declarations


def build_corpus(repo_root: Path = REPO_ROOT) -> dict[str, str]:
    """源集 -> 去注释后的源码文本，供引用统计使用。"""
    corpus: dict[str, str] = {}
    for module in MODULES:
        for source_set in SOURCE_SETS:
            chunks: list[str] = []
            for path in kotlin_files(module, source_set, repo_root):
                raw = path.read_text(encoding="utf-8", errors="replace")
                stripped = strip_comments(raw)
                # 只抹掉声明自己的名字：父类、参数类型、注解里的同名引用要留着，
                # 否则 `object A : B()` 会被算成 B 没人用
                kept: list[str] = []
                for line in stripped.splitlines():
                    match = DECLARATION.match(line) if line and not line[0].isspace() else None
                    if match:
                        kept.append(line[: match.start("name")] + line[match.end("name") :])
                    else:
                        kept.append(line)
                chunks.append("\n".join(kept))
            corpus[f"{module}/{source_set}"] = "\n".join(chunks)
    return corpus


IDENTIFIER = re.compile(r"[A-Za-z_]\w*")

# 清单与资源 XML 会按名字注册组件，这里出现的标识符也算“有人用”
RESOURCE_GLOBS = ("**/src/main/AndroidManifest.xml", "**/src/main/res/xml/*.xml")


def identifier_set(text: str) -> set[str]:
    """一次分词得到全部标识符，避免对每个声明都全文正则扫描（万级声明会慢到不可用）。"""
    return set(IDENTIFIER.findall(text))


def find_candidates(repo_root: Path = REPO_ROOT) -> list[Declaration]:
    corpus = build_corpus(repo_root)
    # 生产代码与测试代码里的标识符都算“有人用”
    referenced: set[str] = set()
    for text in corpus.values():
        referenced |= identifier_set(text)
    # 清单和资源 XML 里按名字引用的组件
    for module in MODULES:
        for pattern in RESOURCE_GLOBS:
            for path in (repo_root / module).glob(pattern):
                if path.is_file():
                    referenced |= identifier_set(path.read_text(encoding="utf-8", errors="replace"))
    candidates: list[Declaration] = []
    for declaration in collect_declarations(repo_root):
        if declaration.name in referenced:
            continue
        candidates.append(declaration)
    return candidates


def read_baseline(path: Path) -> dict[str, str]:
    if not path.exists():
        return {}
    entries: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        key, _, reason = line.partition("#")
        entries[key.strip()] = reason.strip()
    return entries


def write_baseline(path: Path, candidates: list[Declaration], previous: dict[str, str]) -> None:
    lines = [
        "# RM-069 死代码基线：这些候选已在仓库中存在，暂不删除，等人工复核。",
        "# 格式：模块/源集:种类:名字  # 保留理由",
        "# 只有新出现的候选才会让门禁失败；删除时请同步删掉对应行。",
        "",
    ]
    for key in sorted({candidate.key for candidate in candidates}):
        reason = previous.get(key) or "待复核（历史遗留）"
        lines.append(f"{key}  # {reason}")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--json", action="store_true", help="以 JSON 输出候选")
    parser.add_argument("--check-baseline", action="store_true", help="只让基线之外的新候选返回 1")
    parser.add_argument("--update-baseline", action="store_true", help="用当前结果重写基线")
    parser.add_argument("--baseline", type=Path, default=BASELINE_PATH)
    parser.add_argument("--limit", type=int, default=0, help="只打印前 N 条")
    parser.add_argument("--root", type=Path, default=REPO_ROOT, help="仓库根目录（测试用）")
    args = parser.parse_args(argv)

    candidates = find_candidates(args.root)
    baseline = read_baseline(args.baseline)

    if args.update_baseline:
        write_baseline(args.baseline, candidates, baseline)
        print(f"已写入基线 {args.baseline}（{len({c.key for c in candidates})} 条）")
        return 0

    new_candidates = [c for c in candidates if c.key not in baseline]
    # 基线里已经不再候选的条目：说明代码被删了但基线没同步，提示一下，不阻塞
    current_keys = {c.key for c in candidates}
    stale_baseline = sorted(key for key in baseline if key not in current_keys)

    if args.json:
        print(
            json.dumps(
                {
                    "total": len({candidate.key for candidate in candidates}),
                    "new": len({candidate.key for candidate in new_candidates}),
                    "candidates": [
                        {
                            "key": candidate.key,
                            "path": candidate.path,
                            "line": candidate.line,
                            "kind": candidate.kind,
                            "name": candidate.name,
                        }
                        for candidate in candidates
                    ],
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        shown = candidates[: args.limit] if args.limit else candidates
        for candidate in shown:
            mark = "NEW " if candidate.key in {c.key for c in new_candidates} else "    "
            print(f"{mark}{candidate.location()}  {candidate.kind} {candidate.name}")
        print(
            f"\n候选 {len({c.key for c in candidates})} 条，其中基线外新增 {len({c.key for c in new_candidates})} 条；"
            f"基线 {len(baseline)} 条。基线只表示“暂不删除”，不代表一定能删。"
        )

    if stale_baseline:
        print("\n基线里这些条目已经不是候选了，可以删掉：", file=sys.stderr)
        for key in stale_baseline:
            print(f"  {key}", file=sys.stderr)

    if args.check_baseline and new_candidates:
        print("\n新增候选（不在基线内）：", file=sys.stderr)
        for candidate in new_candidates:
            print(f"  {candidate.location()}  {candidate.kind} {candidate.name}", file=sys.stderr)
        print(
            "\n要么删掉它们，要么在 scripts/ci/dead_code_baseline.txt 里加一行说明保留理由。",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
