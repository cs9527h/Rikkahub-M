#!/usr/bin/env python3
"""APK 体积报告：按条目类型、按 DEX、按包名拆开，给体积优化一个可复核的入口。

只读 APK，不需要 Gradle/Android SDK，因此本地也能跑：

    python3 scripts/ci/apk_size_report.py app/build/outputs/apk/github/debug/app-github-debug.apk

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
    if len(argv) < 2:
        print(__doc__)
        return 2
    depth = 2
    paths = []
    args = argv[1:]
    if args and args[0].startswith("--depth="):
        depth = int(args[0].split("=", 1)[1])
        args = args[1:]
    paths = args
    for path in paths:
        print(report(Path(path), depth))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
