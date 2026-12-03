#!/usr/bin/env python3
"""APK 体积报告：按条目类型、按 DEX、按包名拆开，给体积优化一个可复核的入口。

只读 APK，不需要 Gradle/Android SDK，因此本地也能跑：

    python3 scripts/ci/apk_size_report.py app/build/outputs/apk/github/debug/app-github-debug.apk

体积回归门禁（RM-073）：同一个变体与基线比较，超出容忍度就以非 0 退出。

    python3 scripts/ci/apk_size_report.py --summary-json size.json FILE.apk
    python3 scripts/ci/apk_size_report.py --baseline docs/perf/apk-size-baseline.json \
        --variant release --max-growth-percent 2 FILE.apk

门禁只比较「文件大小」这一项，分类体积用于定位增长来源；基线按变体（debug / release）
分别记录，不允许拿 debug 的基线去判定 release，也不允许只在体积下降时更新基线。

输出 markdown：
  * 总字节 + 分类（dex / so / res / assets / META-INF / 其他），按未压缩与压缩后两个口径
  * 每个 DEX 的类数量与体积（39 个 dex 的分布不是均匀的）
  * 类数量最多的包，以及"按类数量占比折算的体积"——DEX 里没有逐包字节数，
    所以这一列是估算，标了 est. 的就是估算，不要当精确值引用
"""
from __future__ import annotations

import struct
import sys
import zipfile
from collections import Counter, defaultdict
from pathlib import Path


def uleb128(data: bytes, index: int) -> tuple[int, int]:
    result = 0
    shift = 0
    while True:
        byte = data[index]
        index += 1
        result |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return result, index
        shift += 7


def read_u32_array(data: bytes, offset: int, size: int) -> list[int]:
    return [struct.unpack_from("<I", data, offset + i * 4)[0] for i in range(size)]


def dex_classes(data: bytes) -> list[str]:
    """返回 dex 里所有类的描述符（Lfoo/bar/Baz;）。"""
    if data[:4] != b"dex\n":
        return []
    string_ids_size, string_ids_off, type_ids_size, type_ids_off = struct.unpack_from(
        "<IIII", data, 56
    )
    class_defs_size, class_defs_off = struct.unpack_from("<II", data, 96)
    strings: list[str] = []
    for offset in read_u32_array(data, string_ids_off, string_ids_size):
        length, start = uleb128(data, offset)
        strings.append(data[start : start + length].decode("utf-8", "replace"))
    types = [strings[slot] for slot in read_u32_array(data, type_ids_off, type_ids_size)]
    classes = []
    for index in range(class_defs_size):
        class_idx = struct.unpack_from("<I", data, class_defs_off + index * 32)[0]
        classes.append(types[class_idx])
    return classes


def top_package(descriptor: str, depth: int) -> str:
    name = descriptor.lstrip("L").rstrip(";")
    if "/" not in name:
        return "<default>"
    package = name.rsplit("/", 1)[0].replace("/", ".")
    return ".".join(package.split(".")[:depth])


CATEGORY_RULES = [
    ("dex", lambda n: n.endswith(".dex")),
    ("so", lambda n: n.startswith("lib/") and n.endswith(".so")),
    ("res", lambda n: n.startswith("res/")),
    ("assets", lambda n: n.startswith("assets/")),
    ("META-INF", lambda n: n.startswith("META-INF/")),
]


def category_of(name: str) -> str:
    for label, predicate in CATEGORY_RULES:
        if predicate(name):
            return label
    if name.startswith("lib/"):
        return "so"
    return "other"


def human(size: int) -> str:
    return f"{size:,} B ({size / 1024 / 1024:.2f} MB)"


def summarize(apk: Path) -> dict:
    """返回与平台无关的体积摘要，供基线比较与机器校验使用。"""
    archive = zipfile.ZipFile(apk)
    raw: Counter[str] = Counter()
    packed: Counter[str] = Counter()
    dex_count = 0
    total_classes = 0
    dex_raw = 0
    for info in archive.infolist():
        label = category_of(info.filename)
        raw[label] += info.file_size
        packed[label] += info.compress_size
        if info.filename.endswith(".dex"):
            dex_count += 1
            dex_raw += info.file_size
            total_classes += len(dex_classes(archive.read(info.filename)))
    return {
        "file": apk.name,
        "size": apk.stat().st_size,
        "entries_uncompressed": sum(raw.values()),
        "entries_compressed": sum(packed.values()),
        "dex_count": dex_count,
        "dex_uncompressed": dex_raw,
        "class_count": total_classes,
        "categories": {
            label: {
                "uncompressed": raw[label],
                "compressed": packed[label],
            }
            for label in raw
        },
    }


def variant_of(apk: Path) -> str:
    """从 AGP 产物名推断变体：app-github-release.apk -> release。"""
    stem = apk.name
    for suffix in (".apk",):
        if stem.endswith(suffix):
            stem = stem[: -len(suffix)]
    parts = stem.split("-")
    for candidate in ("release", "debug"):
        if candidate in parts:
            return candidate
    return "unknown"


def compare_with_baseline(
    summary: dict,
    baseline: dict,
    *,
    variant: str,
    max_growth_percent: float,
) -> tuple[bool, list[str]]:
    """把当前摘要与基线里同变体的记录比较，返回 (是否通过, 需打印的行)。

    通过条件：体积增长不超过基线 * (1 + max_growth_percent/100)。
    分类体积不参与判定，只用于说明变化落在哪里；缺少基线时按失败处理，
    不允许静默跳过门禁。
    """
    lines: list[str] = []
    entry = (baseline.get("variants") or {}).get(variant)
    if not entry:
        lines.append(f"- ❌ 基线缺少 `{variant}` 记录，无法判定体积回归")
        return False, lines
    base_size = int(entry["size"])
    limit = int(base_size * (1 + max_growth_percent / 100.0))
    current = int(summary["size"])
    delta = current - base_size
    percent = delta * 100.0 / base_size if base_size else 0.0
    lines.append(
        f"- 基线 `{variant}`：{base_size:,} B → 当前 {current:,} B "
        f"（{delta:+,} B，{percent:+.2f}%，上限 {limit:,} B，容忍 {max_growth_percent}%）"
    )
    base_categories = entry.get("categories") or {}
    for label, values in sorted(
        (summary.get("categories") or {}).items(),
        key=lambda kv: -int(kv[1]["compressed"]),
    ):
        base_compressed = int((base_categories.get(label) or {}).get("compressed", 0))
        current_compressed = int(values["compressed"])
        if abs(current_compressed - base_compressed) >= 32 * 1024:
            lines.append(
                f"  - `{label}` 压缩后 {base_compressed:,} B → {current_compressed:,} B "
                f"（{(current_compressed - base_compressed) * 100.0 / (base_compressed or 1):+.1f}%）"
            )
    if current > limit:
        lines.append(
            f"- ❌ `{variant}` 体积超出容忍度：需 ≤ {limit:,} B，实际 {current:,} B"
        )
        return False, lines
    lines.append(f"- ✅ `{variant}` 体积在容忍度内")
    return True, lines


def report(apk: Path, depth: int = 2) -> str:
    archive = zipfile.ZipFile(apk)
    raw: Counter[str] = Counter()
    packed: Counter[str] = Counter()
    dex_rows = []
    per_package_classes: Counter[str] = Counter()
    total_classes = 0
    dex_raw_total = 0

    for info in archive.infolist():
        label = category_of(info.filename)
        raw[label] += info.file_size
        packed[label] += info.compress_size
        if info.filename.endswith(".dex"):
            classes = dex_classes(archive.read(info.filename))
            dex_rows.append((info.filename, info.file_size, len(classes)))
            total_classes += len(classes)
            dex_raw_total += info.file_size
            per_package_classes.update(top_package(c, depth) for c in classes)

    lines = [f"### APK 体积报告：`{apk.name}`", ""]
    lines.append(f"- 文件大小：{apk.stat().st_size:,} B")
    lines.append(f"- 条目未压缩合计：{sum(raw.values()):,} B，压缩后合计：{sum(packed.values()):,} B")
    lines.append(f"- DEX：{len(dex_rows)} 个，未压缩 {dex_raw_total:,} B，类 {total_classes:,} 个")
    lines.append("")
    lines.append("| 分类 | 未压缩 | 压缩后 | 占压缩后 |")
    lines.append("| --- | ---: | ---: | ---: |")
    total_packed = sum(packed.values()) or 1
    for label, size in packed.most_common():
        lines.append(
            f"| {label} | {raw[label]:,} B | {size:,} B | {size * 100 / total_packed:.1f}% |"
        )

    lines += ["", "| DEX | 未压缩 | 类数 |", "| --- | ---: | ---: |"]
    for name, size, count in sorted(dex_rows, key=lambda r: -r[1]):
        lines.append(f"| {name} | {size:,} B | {count:,} |")

    lines += [
        "",
        f"类数量最多的包（按 `.` 前 {depth} 段归并，字节为按类数占比折算的估算值）：",
        "",
        "| 包 | 类数 | 占比 | 估算 DEX 字节 |",
        "| --- | ---: | ---: | ---: |",
    ]
    for package, count in per_package_classes.most_common(25):
        share = count / total_classes if total_classes else 0
        lines.append(
            f"| `{package}` | {count:,} | {share * 100:.1f}% | ~{int(share * dex_raw_total):,} B est. |"
        )
    return "\n".join(lines) + "\n"


def main(argv: list[str]) -> int:
    args = argv[1:]
    if not args or args[0] in ("-h", "--help"):
        print(__doc__)
        return 2
    depth = 2
    summary_json: Path | None = None
    baseline_path: Path | None = None
    variant = ""
    max_growth = 2.0
    paths: list[str] = []
    i = 0
    while i < len(args):
        arg = args[i]
        if arg.startswith("--depth="):
            depth = int(arg.split("=", 1)[1])
        elif arg == "--summary-json":
            summary_json = Path(args[i + 1])
            i += 1
        elif arg == "--baseline":
            baseline_path = Path(args[i + 1])
            i += 1
        elif arg == "--variant":
            variant = args[i + 1]
            i += 1
        elif arg.startswith("--max-growth-percent="):
            max_growth = float(arg.split("=", 1)[1])
        elif arg == "--max-growth-percent":
            max_growth = float(args[i + 1])
            i += 1
        elif arg.startswith("-"):
            print(f"未知参数：{arg}")
            return 2
        else:
            paths.append(arg)
        i += 1
    if not paths:
        print(__doc__)
        return 2

    summaries = []
    for path in paths:
        apk = Path(path)
        text = report(apk, depth)
        print(text)
        summary = summarize(apk)
        summaries.append(summary)
        if summary_json is not None:
            existing: dict = {}
            if summary_json.exists():
                import json

                existing = json.loads(summary_json.read_text(encoding="utf-8"))
            existing[summary["file"]] = summary
            import json

            summary_json.write_text(
                json.dumps(existing, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                encoding="utf-8",
            )

    if baseline_path is not None:
        import json

        baseline = json.loads(baseline_path.read_text(encoding="utf-8"))
        targets = [s for s in summaries if not variant or variant_of(Path(s["file"])) == variant]
        if not targets:
            print(f"❌ 没有匹配 `{variant or '(任意)'}` 变体的 APK，门禁无法判定")
            return 1
        ok = True
        for summary in targets:
            passed, lines = compare_with_baseline(
                summary,
                baseline,
                variant=variant_of(Path(summary["file"])),
                max_growth_percent=max_growth,
            )
            print("\n".join(lines))
            ok = ok and passed
        return 0 if ok else 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
