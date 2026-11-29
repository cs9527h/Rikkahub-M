#!/usr/bin/env python3
"""APK 级启动器图标校验。

源码里的资源对了，不代表打出来的 APK 里也对：资源可能被 flavor 覆盖、被 shrinker
丢掉、或者被旧的 mipmap 文件顶替。双开/分身、系统应用管理、最近任务这些入口读的
就是 APK 里的资源，所以发布前必须直接查产物。

只看形状，不依赖资源名——release 包会把 res 文件名混淆，按名字找一定找不到。

检查项：

1. 五档密度（108/162/216/324/432）各有一套自适应图层：一张纯深色不透明背景、
   两张四角透明中心不透明的图形层（前景 + 单色）；
2. 五档密度（48/72/96/144/192）都有合成好的传统图标：不透明、深底 + 白图形；
3. 没有全透明或纯单色的图标文件；
4. 传统图标的白色轮廓与前景层的不透明轮廓基本重合——自适应换了、传统没换，
   正是旧图标在部分入口（含双开）复现的典型原因。

用法：

    python3 scripts/verify_launcher_icon_in_apk.py path/to/app.apk

退出码：0 通过，1 不通过，2 输入问题。
"""
from __future__ import annotations

import struct
import sys
import zipfile
import zlib
from collections import defaultdict

ADAPTIVE_SIZES = (108, 162, 216, 324, 432)
LEGACY_SIZES = (48, 72, 96, 144, 192)


def read_png(data: bytes):
    """返回 (宽, 高, RGBA 像素列表)；只支持 8bit、非调色板、非隔行 PNG。"""
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("不是 PNG")
    pos, idat = 8, b""
    width = height = bit_depth = color_type = 0
    palette = b""
    transparency = b""
    while pos < len(data):
        length = struct.unpack(">I", data[pos : pos + 4])[0]
        ctype = data[pos + 4 : pos + 8]
        chunk = data[pos + 8 : pos + 8 + length]
        if ctype == b"IHDR":
            width, height, bit_depth, color_type = struct.unpack(">IIBB", chunk[:10])
            if bit_depth != 8:
                raise ValueError("只支持 8bit PNG")
        elif ctype == b"PLTE":
            palette = chunk
        elif ctype == b"tRNS":
            transparency = chunk
        elif ctype == b"IDAT":
            idat += chunk
        elif ctype == b"IEND":
            break
        pos += 12 + length

    # AGP 的 png crunch 会把图标压成调色板 PNG，必须支持，否则查 APK 时一张都读不到
    channels = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}.get(color_type)
    if channels is None:
        raise ValueError(f"不支持的 PNG 颜色类型 {color_type}")
    if color_type == 3:
        if not palette:
            raise ValueError("调色板 PNG 缺少 PLTE")
        palette_entries = [
            (palette[i], palette[i + 1], palette[i + 2], transparency[i // 3] if i // 3 < len(transparency) else 255)
            for i in range(0, len(palette), 3)
        ]
    raw = zlib.decompress(idat)
    stride = width * channels
    pixels: list[tuple[int, int, int, int]] = []
    previous = bytearray(stride)
    offset = 0
    for _ in range(height):
        filter_type = raw[offset]
        offset += 1
        line = bytearray(raw[offset : offset + stride])
        offset += stride
        for i in range(stride):
            left = line[i - channels] if i >= channels else 0
            up = previous[i]
            up_left = previous[i - channels] if i >= channels else 0
            if filter_type == 1:
                line[i] = (line[i] + left) & 0xFF
            elif filter_type == 2:
                line[i] = (line[i] + up) & 0xFF
            elif filter_type == 3:
                line[i] = (line[i] + ((left + up) >> 1)) & 0xFF
            elif filter_type == 4:
                p = left + up - up_left
                pa, pb, pc = abs(p - left), abs(p - up), abs(p - up_left)
                predictor = left if (pa <= pb and pa <= pc) else (up if pb <= pc else up_left)
                line[i] = (line[i] + predictor) & 0xFF
        previous = line
        for x in range(width):
            if color_type == 3:
                pixels.append(palette_entries[line[x]])
            elif channels == 4:
                r, g, b, a = line[x * 4 : x * 4 + 4]
                pixels.append((r, g, b, a))
            elif channels == 3:
                r, g, b = line[x * 3 : x * 3 + 3]
                pixels.append((r, g, b, 255))
            elif channels == 2:
                v, a = line[x * 2 : x * 2 + 2]
                pixels.append((v, v, v, a))
            else:
                v = line[x]
                pixels.append((v, v, v, 255))
    return width, height, pixels


def is_opaque_flat_dark(pixels) -> bool:
    """背景层：整张不透明，且只有一种颜色、颜色很暗。"""
    if any(p[3] != 255 for p in pixels):
        return False
    colors = {p[:3] for p in pixels}
    return len(colors) == 1 and max(next(iter(colors))) < 40


def is_transparent_corner_shape(size: int, pixels) -> bool:
    """前景/单色层：四角透明，中心不透明。"""
    corners = (pixels[0], pixels[size - 1], pixels[(size - 1) * size], pixels[size * size - 1])
    center = pixels[(size // 2) * size + size // 2]
    return all(c[3] == 0 for c in corners) and center[3] == 255


def is_legacy_icon(size: int, pixels) -> bool:
    """传统图标：深色底 + 白色图形。圆角处透明是正常的（桌面遮罩之外）。"""
    opaque = sum(1 for p in pixels if p[3] == 255)
    if opaque < len(pixels) * 0.5:
        return False
    colors = {p[:3] for p in pixels if p[3] > 0}
    if len(colors) < 2:
        return False
    white = sum(1 for p in pixels if p[3] == 255 and min(p[:3]) >= 200)
    return white > len(pixels) * 0.03


def verify(apk_path: str) -> list[str]:
    try:
        archive = zipfile.ZipFile(apk_path)
    except (OSError, zipfile.BadZipFile) as error:
        return [f"无法打开 APK：{error}"]

    by_size: dict[int, list[tuple[str, list]]] = defaultdict(list)
    with archive:
        for name in archive.namelist():
            if not name.startswith("res/") or not name.endswith(".png"):
                continue
            try:
                width, height, pixels = read_png(archive.read(name))
            except Exception:
                continue
            if width != height or width not in ADAPTIVE_SIZES + LEGACY_SIZES:
                continue
            by_size[width].append((name, pixels))

    errors: list[str] = []
    for size in ADAPTIVE_SIZES + LEGACY_SIZES:
        if not by_size.get(size):
            errors.append(f"缺少 {size}px 的启动器图标（资源被裁掉或尺寸被改）")

    for size in ADAPTIVE_SIZES:
        entries = by_size.get(size) or []
        backgrounds = [n for n, px in entries if is_opaque_flat_dark(px)]
        shapes = [n for n, px in entries if is_transparent_corner_shape(size, px)]
        if len(backgrounds) != 1:
            errors.append(f"{size}px 背景层异常：找到 {len(backgrounds)} 张纯深色不透明图（应为 1）")
        if len(shapes) < 2:
            errors.append(f"{size}px 图形层不足：只有 {len(shapes)} 张四角透明图（前景+单色应为 2）")
        for name, px in entries:
            if all(p[3] == 0 for p in px):
                errors.append(f"{name} 是全透明图标")

    for size in LEGACY_SIZES:
        entries = by_size.get(size) or []
        mushed = [n for n, px in entries if is_legacy_icon(size, px)]
        if not mushed:
            errors.append(f"{size}px 缺少合成好的传统图标（只有图层，没有合成图）")
        for name, px in entries:
            if all(p[3] == 0 for p in px):
                errors.append(f"{name} 是全透明图标")

    # 传统图标与前景层轮廓必须一致：自适应换了、传统没换会让部分入口显示旧图
    legacy = next((px for _, px in by_size.get(192) or [] if is_legacy_icon(192, px)), None)
    foreground = next(
        (px for _, px in by_size.get(432) or [] if is_transparent_corner_shape(432, px)),
        None,
    )
    if legacy and foreground:
        mismatches = samples = 0
        for y in range(0, 192, 4):
            for x in range(0, 192, 4):
                white = min(legacy[y * 192 + x][:3]) >= 200
                solid = foreground[int(y * 432 / 192) * 432 + int(x * 432 / 192)][3] >= 200
                samples += 1
                mismatches += white != solid
        # 传统图标多了圆角裁切与底色，允许边缘差异；超过 12% 就不是同一套设计了
        if samples and mismatches / samples > 0.12:
            errors.append(
                f"传统图标与自适应前景轮廓不一致（{mismatches}/{samples} 采样点不同），疑似新旧图标混用"
            )

    return errors


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print("usage: verify_launcher_icon_in_apk.py <apk>", file=sys.stderr)
        return 2
    errors = verify(argv[1])
    if errors:
        for error in errors:
            print(f"::error::{error}", file=sys.stderr)
        return 1
    print("启动器图标校验通过：五档密度、三个自适应图层、传统合成图齐全且轮廓一致")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
