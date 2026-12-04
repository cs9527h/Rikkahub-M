#!/usr/bin/env python3
"""RM-073：字体只保留 UI 真正会动的轴（瘦身门禁）。

背景：`res/font/google_sans_flex.ttf` 是 6 轴的 Google Sans Flex 可变字体（opsz / wdth / wght /
GRAD / ROND / slnt），原文件 4,153,300 B，占 APK 的 20% 以上。界面代码实际只会动三个轴：
`weight`（各档字重）、`opticalSizing`（45/57sp）、`round(100)`；`width` 恒为 100、`grade` 恒为 0、
`slant` 从不设置。用 fontTools 的 instancer 把 wdth=100 / GRAD=0 / slnt=0 固定掉以后，
文件降到 569,380 B，字形数（682）与码位（535）不变，PIL 逐像素对比 400/500/700/900 × 18/57、
ROND 0/100、含字距对（TY、AV、Wa）与扩展拉丁的文本全部零差异。

这个门禁做三件事，任何一条不满足就红：
1. 字体文件里不能出现已固定的轴（wdth / GRAD / slnt）——防止有人把 4MB 的原文件放回来；
2. 必须保留 UI 会动的轴（wght / opsz / ROND）——防止过度实例化把字重变化压平成单字重；
3. 界面代码里 `FontVariation.width(...)` 只能是 100、`grade` 只能是 0、不能出现 slant——
   否则固定轴会静默失效，字宽/字重看起来「设置没生效」。

用法：
    python3 scripts/ci/check_font_variation.py            # 打印轴与体积
    python3 scripts/ci/check_font_variation.py --strict   # 违规退出 1
"""
from __future__ import annotations

import argparse
import re
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
FONT = ROOT / "app" / "src" / "main" / "res" / "font" / "google_sans_flex.ttf"
UI_SRC = ROOT / "app" / "src" / "main" / "java" / "me" / "rerere" / "rikkahub" / "ui"

FROZEN_AXES = ("wdth", "GRAD", "slnt")
REQUIRED_AXES = ("wght", "opsz", "ROND")
MAX_BYTES = 700_000

WIDTH_RE = re.compile(r"FontVariation\.width\(\s*([0-9.]+)f?\s*\)")
GRADE_RE = re.compile(r"FontVariation\.grade\(\s*(-?[0-9.]+)f?\s*\)")
SLANT_RE = re.compile(r"FontVariation\.(slant|italic)\(|FontVariation\.Setting\(\s*\"slnt\"")
RAW_AXIS_RE = re.compile(r"FontVariation\.Setting\(\s*\"(wdth|GRAD|slnt)\"")


def fvar_axes(data: bytes) -> list[str]:
    """从 sfnt 表目录里读出 fvar 的轴 tag，不依赖 fontTools。"""
    if len(data) < 12:
        raise ValueError("不是 sfnt 字体文件")
    num_tables = struct.unpack(">H", data[4:6])[0]
    fvar_offset = None
    for i in range(num_tables):
        base = 12 + i * 16
        tag, _checksum, offset, _length = struct.unpack(">4sIII", data[base:base + 16])
        if tag == b"fvar":
            fvar_offset = offset
            break
    if fvar_offset is None:
        raise ValueError("字体里没有 fvar 表（不是可变字体）")
    axis_count, axis_size = struct.unpack(">HH", data[fvar_offset + 8:fvar_offset + 12])
    axes = []
    for i in range(axis_count):
        start = fvar_offset + 16 + i * axis_size
        axes.append(data[start:start + 4].decode("latin-1"))
    return axes


def code_violations(ui_src: Path) -> list[str]:
    problems: list[str] = []
    for path in sorted(ui_src.rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        rel = path.relative_to(ROOT)
        for match in WIDTH_RE.finditer(text):
            if float(match.group(1)) != 100.0:
                problems.append(f"{rel}: FontVariation.width({match.group(1)}) 不在 100（wdth 轴已固定）")
        for match in GRADE_RE.finditer(text):
            if float(match.group(1)) != 0.0:
                problems.append(f"{rel}: FontVariation.grade({match.group(1)}) 不为 0（GRAD 轴已固定）")
        for match in SLANT_RE.finditer(text):
            problems.append(f"{rel}: 使用了 slant（slnt 轴已固定为 0）")
        for match in RAW_AXIS_RE.finditer(text):
            problems.append(f"{rel}: 直接设置了已固定的轴 {match.group(1)}")
    return problems


def inspect(font: Path = FONT, ui_src: Path = UI_SRC) -> dict:
    data = font.read_bytes()
    axes = fvar_axes(data)
    problems: list[str] = []
    for axis in FROZEN_AXES:
        if axis in axes:
            problems.append(f"字体仍带 {axis} 轴：该轴在 UI 里恒定，应被 instancer 固定掉")
    for axis in REQUIRED_AXES:
        if axis not in axes:
            problems.append(f"字体缺少 {axis} 轴：UI 会按这个轴调字重/字宽/圆度")
    if len(data) > MAX_BYTES:
        problems.append(f"字体 {len(data)} B 超过 {MAX_BYTES} B：可能把未实例化的原文件放回来了")
    problems.extend(code_violations(ui_src))
    return {"bytes": len(data), "axes": axes, "problems": problems}


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--strict", action="store_true", help="有违规时以非零码退出")
    args = parser.parse_args(argv)
    report = inspect()
    print(f"font: {FONT.relative_to(ROOT)} = {report['bytes']} B")
    print(f"axes: {', '.join(report['axes'])}")
    if report["problems"]:
        print("违规：")
        for problem in report["problems"]:
            print(f"- {problem}")
        return 1 if args.strict else 0
    print("OK：只保留 UI 会动的轴，固定轴没有残留在代码或字体里")
    return 0


if __name__ == "__main__":
    sys.exit(main())
