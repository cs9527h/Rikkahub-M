"""启动器图标契约：资源必须存在、尺寸正确、图层语义正确，且与源图保持同步。

只用标准库解析 PNG（zlib + 反滤波），不依赖 Pillow：
CI 只装 Gradle/Node，没有 Pillow 时这条测试也必须真跑，不能静默跳过。

重新生成图标：

    python3 scripts/generate_launcher_icon.py
"""
from __future__ import annotations

import struct
import unittest
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
SOURCE = ROOT / "docs/assets/launcher-icon-source.png"

# 108dp 自适应图层 / 48dp 传统图标
ADAPTIVE = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def read_png(path: Path):
    """返回 (宽, 高, RGBA 像素列表)。只支持 8bit RGBA/灰度图，够覆盖本仓库图标。"""
    data = path.read_bytes()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", f"{path} 不是 PNG"
    pos, idat = 8, b""
    width = height = color_type = bit_depth = None
    while pos < len(data):
        (length,) = struct.unpack(">I", data[pos : pos + 4])
        kind = data[pos + 4 : pos + 8]
        chunk = data[pos + 8 : pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            width, height, bit_depth, color_type = struct.unpack(">IIBB", chunk[:10])
        elif kind == b"IDAT":
            idat += chunk
        elif kind == b"IEND":
            break
    assert bit_depth == 8, f"{path} 位深不是 8"
    channels = {0: 1, 2: 3, 4: 2, 6: 4}[color_type]
    raw = zlib.decompress(idat)
    stride = width * channels
    rows, prev = [], bytearray(stride)
    for y in range(height):
        start = y * (stride + 1)
        filt = raw[start]
        line = bytearray(raw[start + 1 : start + 1 + stride])
        for i in range(stride):
            left = line[i - channels] if i >= channels else 0
            up = prev[i]
            upleft = prev[i - channels] if i >= channels else 0
            if filt == 1:
                line[i] = (line[i] + left) & 0xFF
            elif filt == 2:
                line[i] = (line[i] + up) & 0xFF
            elif filt == 3:
                line[i] = (line[i] + (left + up) // 2) & 0xFF
            elif filt == 4:
                p = left + up - upleft
                pa, pb, pc = abs(p - left), abs(p - up), abs(p - upleft)
                pred = left if pa <= pb and pa <= pc else (up if pb <= pc else upleft)
                line[i] = (line[i] + pred) & 0xFF
            elif filt != 0:
                raise AssertionError(f"{path} 未知滤波类型 {filt}")
        rows.append(bytes(line))
        prev = line
    pixels = []
    for y in range(height):
        row = rows[y]
        for x in range(width):
            ch = row[x * channels : x * channels + channels]
            if channels == 4:
                pixels.append(tuple(ch))
            elif channels == 1:
                pixels.append((ch[0], ch[0], ch[0], 255))
            elif channels == 3:
                pixels.append((ch[0], ch[1], ch[2], 255))
            else:
                pixels.append((ch[0], ch[0], ch[0], ch[1]))
    return width, height, pixels


def alpha_at(pixels, width, x, y):
    return pixels[y * width + x][3]


class LauncherIconTest(unittest.TestCase):
    def test_source_is_committed_and_square(self):
        self.assertTrue(SOURCE.exists(), "缺少 docs/assets/launcher-icon-source.png")
        w, h, _ = read_png(SOURCE)
        self.assertEqual(w, h, "源图必须是正方形")

    def test_adaptive_layers_exist_with_expected_size(self):
        for density, size in ADAPTIVE.items():
            for name in ("ic_launcher_background", "ic_launcher_foreground", "ic_launcher_monochrome"):
                path = RES / f"mipmap-{density}/{name}.png"
                self.assertTrue(path.exists(), f"缺少 {path.relative_to(ROOT)}")
                w, h, _ = read_png(path)
                self.assertEqual((w, h), (size, size), f"{path.relative_to(ROOT)} 尺寸不对")

    def test_legacy_icons_exist_with_expected_size(self):
        for density, size in LEGACY.items():
            path = RES / f"mipmap-{density}/ic_launcher.png"
            self.assertTrue(path.exists(), f"缺少 {path.relative_to(ROOT)}")
            w, h, _ = read_png(path)
            self.assertEqual((w, h), (size, size), f"{path.relative_to(ROOT)} 尺寸不对")

    def test_foreground_keeps_transparent_margin(self):
        """前景层必须留透明边：不透明的话遮罩裁切后只剩一个纯色块。"""
        for density, size in ADAPTIVE.items():
            path = RES / f"mipmap-{density}/ic_launcher_foreground.png"
            w, h, pixels = read_png(path)
            for x, y in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
                self.assertEqual(alpha_at(pixels, w, x, y), 0, f"{path.name} 角点应透明")
            center = pixels[(h // 2) * w + w // 2]
            self.assertEqual(center[3], 255, f"{path.name} 中心应为不透明图形")
            # 图形不得贴到左右边缘（否则遮罩会把轮廓切掉）
            left_alpha = max(alpha_at(pixels, w, x, h // 2) for x in range(0, max(1, w // 12)))
            self.assertEqual(left_alpha, 0, f"{path.name} 左边缘外侧应留空")

    def test_background_is_opaque_and_dark(self):
        for density, size in ADAPTIVE.items():
            path = RES / f"mipmap-{density}/ic_launcher_background.png"
            w, h, pixels = read_png(path)
            for x, y in ((0, 0), (w // 2, h // 2), (w - 1, h - 1)):
                r, g, b, a = pixels[y * w + x]
                self.assertEqual(a, 255, f"{path.name} 背景必须不透明")
                self.assertLess(max(r, g, b), 40, f"{path.name} 背景应为深色")

    def test_manifest_declares_icon_and_round_icon(self):
        """桌面、圆形图标、系统设置都从清单取值：两个属性必须都指向当前图标。

        双开/分身读的是同一份 APK 资源，但部分 OEM 桌面只查 roundIcon；缺了它就回落到
        自己的缓存，表现成"正常应用是新图标、分身还是旧图标"。
        """
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:icon="@mipmap/ic_launcher"', manifest)
        self.assertIn('android:roundIcon="@mipmap/ic_launcher"', manifest)

    def test_adaptive_xml_references_only_current_layers(self):
        xml = (RES / "mipmap-anydpi-v26/ic_launcher.xml").read_text(encoding="utf-8")
        for layer in ("background", "foreground", "monochrome"):
            self.assertIn(f'@mipmap/ic_launcher_{layer}', xml)
        # 不允许再出现任何别的 mipmap/drawable 图标引用（旧品牌资源残留）
        import re
        referenced = set(re.findall(r"@(?:mipmap|drawable)/([A-Za-z0-9_]+)", xml))
        self.assertEqual(
            {"ic_launcher_background", "ic_launcher_foreground", "ic_launcher_monochrome"},
            referenced,
        )

    def test_no_stale_launcher_bitmaps(self):
        """图标只允许存在 PNG 与 anydpi-v26 的自适应 XML。

        .webp 或旧命名的位图会和 PNG 抢同一个资源名，打出来的 APK 里谁赢取决于构建，
        正是"部分入口还是旧图标"的经典成因。
        """
        for path in RES.rglob("ic_launcher*"):
            expected = ".xml" if path.parent.name == "mipmap-anydpi-v26" else ".png"
            self.assertEqual(expected, path.suffix, f"意外的图标文件：{path.relative_to(ROOT)}")
        self.assertFalse(list(RES.glob("drawable*/ic_launcher*")), "drawable 里不应再有启动器图标")

    def test_background_layer_is_one_flat_color(self):
        """底色必须整块纯色，不能有渐变/暗角/重影——那些都会被看成"水印"。

        源图暗部带 AI 生成残留（左下角更黑的 V 形重影、自带圆角方块的边界、
        图形外少量中间灰），生成器用黑白场重映射把它们归零。这条断言直接看
        成品：背景层只要出现第二种颜色就说明残影被放回来了。
        """
        for density in ADAPTIVE:
            path = RES / f"mipmap-{density}/ic_launcher_background.png"
            w, h, pixels = read_png(path)
            colors = {px[:3] for px in pixels}
            self.assertEqual(
                len(colors), 1, f"{path.name} 底色不唯一，疑似残影：{sorted(colors)[:5]}"
            )

    def test_foreground_has_no_ultra_faint_alpha(self):
        """半透明像素的 alpha 不得低于 8（3%）。

        源图图形之外散落灰度 1–26 的斑点、左下角还有一块更黑的 V 形重影（生成残留），
        重采样后又会造出 alpha 1–7 的碎边。这类像素在深色底上看不见，却会让黑底出现
        一层"脏点"，肉眼容易被读成水印。生成器已在缩放后把它们清零，这里守住结果。
        """
        for density in ADAPTIVE:
            for name in ("ic_launcher_foreground", "ic_launcher_monochrome"):
                path = RES / f"mipmap-{density}/{name}.png"
                w, h, pixels = read_png(path)
                faint = [px[3] for px in pixels if 0 < px[3] < 8]
                self.assertFalse(
                    faint, f"{path.name} 有 {len(faint)} 个 alpha<8 的像素，疑似残影/脏点"
                )

    def test_monochrome_is_white_shape_with_alpha(self):
        for density, size in ADAPTIVE.items():
            path = RES / f"mipmap-{density}/ic_launcher_monochrome.png"
            w, h, pixels = read_png(path)
            self.assertEqual(alpha_at(pixels, w, 0, 0), 0, f"{path.name} 角点应透明")
            center = pixels[(h // 2) * w + w // 2]
            self.assertEqual(center[3], 255, f"{path.name} 中心应不透明")
            self.assertEqual(center[:3], (255, 255, 255), f"{path.name} 应为纯白，由系统着色")

    def test_legacy_icon_has_transparent_corners(self):
        for density in LEGACY:
            path = RES / f"mipmap-{density}/ic_launcher.png"
            w, h, pixels = read_png(path)
            self.assertEqual(alpha_at(pixels, w, 0, 0), 0, f"{path.name} 圆角外应透明")
            center = pixels[(h // 2) * w + w // 2]
            self.assertEqual(center[3], 255, f"{path.name} 中心应不透明")

    def test_adaptive_xml_references_all_three_layers(self):
        xml = (RES / "mipmap-anydpi-v26/ic_launcher.xml").read_text(encoding="utf-8")
        for layer in ("ic_launcher_background", "ic_launcher_foreground", "ic_launcher_monochrome"):
            self.assertIn(layer, xml, f"自适应图标缺少 {layer} 层")
        manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
        self.assertIn('android:icon="@mipmap/ic_launcher"', manifest)


if __name__ == "__main__":
    unittest.main()
