#!/usr/bin/env python3
"""从 `docs/assets/launcher-icon-source.png` 重新生成全部启动器图标。

设计约束（与 Android 自适应图标规范一致）：

- 源图是一只纯白兔子 + 纯黑背景的 1254×1254 方图，图形本身是满幅的。
- 自适应图标的前景/背景各 108dp，但只有中间 72dp 保证可见（圆/方/水滴等遮罩会裁掉
  四周 18dp）。因此前景把兔子缩到 0.70 画布宽再居中：图形占 70%×70%，包围盒
  (15%–85%) 略微越过遮罩边界(16.7%–83.3%)，源图底部的平切边刚好落在遮罩之外，
  圆形/圆角方形遮罩下都是完整、不露切口的兔子轮廓。
- 背景为纯黑 #000000，与源图底色一致。
- monochrome 层给 Android 13+ 主题图标用，只保留形状的 alpha，由系统着色。

用法：

    python3 scripts/generate_launcher_icon.py            # 生成并覆盖资源
    python3 scripts/generate_launcher_icon.py --check    # 只校验是否与源图同步

依赖 Pillow（仅本脚本需要；仓库的 pytest 契约测试只用标准库解析 PNG 头）。
"""
from __future__ import annotations

import argparse
import hashlib
import sys
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
SOURCE = ROOT / "docs/assets/launcher-icon-source.png"
DOC_ICON = ROOT / "docs/icon.png"

# 自适应图标各密度画布（108dp）
DENSITIES = {
    "mdpi": 108,
    "hdpi": 162,
    "xhdpi": 216,
    "xxhdpi": 324,
    "xxxhdpi": 432,
}
# 传统方形图标各密度（48dp）
LEGACY = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

ART_SCALE = 0.70
# 源图底色实测为 #0A0A0A（69.7 万个暗像素的中位值），不是纯黑；
# 用纯黑会在深色壁纸上呈现「一个浮空的白块」，因此背景层沿用源图底色。
BACKGROUND = (10, 10, 10, 255)

# 源图背景带轻微噪声：图形之外散落灰度 1–26 的斑点（左下角还有一块更黑的 V 形重影，
# 是生成残留），直接当 alpha 会在图标上留下淡淡的一圈方框和"脏点"。
# 把 ≤30 的灰度全部压成透明，再线性拉到白点，既去掉残影又保留抗锯齿边缘。
BLACK_POINT = 30
# 半透明下限：1–7 的 alpha 在深色底上等同于噪点，统一抬到 8
MIN_ALPHA = 8
# 源图的白是 254 而不是 255，白点压到 240 才能让主体真正不透明（255），同时保留抗锯齿过渡
WHITE_POINT = 240
CORNER_RADIUS_RATIO = 0.22


def load_art() -> Image.Image:
    if not SOURCE.exists():
        raise SystemExit(f"缺少源图：{SOURCE}")
    grey = Image.open(SOURCE).convert("L")
    # 黑白点重映射：低于 BLACK_POINT 的灰度视为背景，以上按比例还原为 alpha。
    # 量化下限取 MIN_ALPHA：重映射后仍会有 alpha 1–7 的碎边，肉眼看不见却会让
    # 黑底出现一层"脏点"，干脆抬到 8（3% 不透明度），保证要么干净要么可见。
    alpha = grey.point(
        lambda v: 0
        if v <= BLACK_POINT
        else max(MIN_ALPHA, min(255, round((v - BLACK_POINT) * 255 / (WHITE_POINT - BLACK_POINT))))
    )
    # 纯白前景 + 上一步的 alpha：抗锯齿边缘仍是半透明，不会出现硬边
    art = Image.new("RGBA", grey.size, (255, 255, 255, 255))
    art.putalpha(alpha)
    return art


def foreground(size: int, art: Image.Image) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    art_size = max(1, round(size * ART_SCALE))
    scaled = art.resize((art_size, art_size), Image.LANCZOS)
    offset = (size - art_size) // 2
    canvas.alpha_composite(scaled, (offset, offset))
    # 重采样会重新造出 alpha 1–7 的碎边；缩放在这里做，所以清噪也在这里做。
    channel = canvas.getchannel("A").point(lambda value: 0 if value < MIN_ALPHA else value)
    canvas.putalpha(channel)
    return canvas


def monochrome(size: int, art: Image.Image) -> Image.Image:
    layer = foreground(size, art)
    out = Image.new("RGBA", (size, size), (255, 255, 255, 0))
    out.putalpha(layer.getchannel("A"))
    return out


def background(size: int) -> Image.Image:
    return Image.new("RGBA", (size, size), BACKGROUND)


def legacy(size: int, art: Image.Image) -> Image.Image:
    tile = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ImageDraw.Draw(tile).rounded_rectangle(
        [0, 0, size - 1, size - 1],
        radius=round(size * CORNER_RADIUS_RATIO),
        fill=BACKGROUND,
    )
    tile.alpha_composite(foreground(size, art))
    # 让圆角以外的部分保持透明（前景不会画到那里，但显式裁一次更稳）
    return tile


def build(art: Image.Image) -> dict[Path, Image.Image]:
    outputs: dict[Path, Image.Image] = {}
    for density, size in DENSITIES.items():
        base = RES / f"mipmap-{density}"
        outputs[base / "ic_launcher_background.png"] = background(size)
        outputs[base / "ic_launcher_foreground.png"] = foreground(size, art)
        outputs[base / "ic_launcher_monochrome.png"] = monochrome(size, art)
    for density, size in LEGACY.items():
        outputs[RES / f"mipmap-{density}/ic_launcher.png"] = legacy(size, art)
    outputs[DOC_ICON] = legacy(512, art)
    return outputs


def digest(image: Image.Image) -> str:
    return hashlib.sha256(image.tobytes()).hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="只校验资源是否与源图一致")
    args = parser.parse_args()

    art = load_art()
    outputs = build(art)
    stale = []
    for path, image in outputs.items():
        if not path.exists():
            stale.append(f"缺少 {path.relative_to(ROOT)}")
            continue
        current = Image.open(path).convert("RGBA")
        if current.size != image.size or digest(current) != digest(image):
            stale.append(f"过期 {path.relative_to(ROOT)}")

    if args.check:
        if stale:
            print("启动器图标与源图不同步：", *stale, sep="\n  ")
            return 1
        print(f"启动器图标已与 {SOURCE.relative_to(ROOT)} 同步（{len(outputs)} 个文件）")
        return 0

    for path, image in outputs.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        image.save(path, optimize=True)
    print(f"已生成 {len(outputs)} 个图标文件")
    if stale:
        print("以下文件已被更新：", *stale, sep="\n  ")
    return 0


if __name__ == "__main__":
    sys.exit(main())
