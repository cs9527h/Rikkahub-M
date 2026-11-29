#!/usr/bin/env python3
"""APK 图标门禁自身的测试：好包必须过，坏包必须被拦。

用真实图标资源现拼一个"合成 APK"（zip 里只放 res/*.png，文件名故意改乱，模拟
release 包的资源混淆），这样才能证明门禁不是按文件名、而是按像素在判断。

只用标准库（zlib/struct 手写 PNG），CI 没装 Pillow 时也必须真跑。
"""

from __future__ import annotations

import io
import struct
import tempfile
import unittest
import zipfile
import zlib
from pathlib import Path

from verify_launcher_icon_in_apk import verify

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"

ADAPTIVE = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

OBFUSCATED = [
    "res/_q.png", "res/0A.png", "res/3z.png", "res/6N.png", "res/9w.png", "res/Em.png",
    "res/Gx.png", "res/Lf.png", "res/Me.png", "res/QZ.png", "res/RJ.png", "res/Ul.png",
    "res/Yt.png", "res/as.png", "res/c9.png", "res/cV.png", "res/mU.png", "res/o-.png",
    "res/pL.png", "res/yn.png", "res/zr.png", "res/FS.png", "res/I2.png", "res/6h.png",
]


def _solid_png(size: int, rgba: tuple[int, int, int, int]) -> bytes:
    """手写一张纯色 RGBA PNG（标准库，不依赖 Pillow）。"""
    raw = b"".join(b"\x00" + bytes(rgba) * size for _ in range(size))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return (
            struct.pack(">I", len(data))
            + tag
            + data
            + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
        )

    header = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(raw, 9))
        + chunk(b"IEND", b"")
    )


def _icon_entries() -> list[tuple[str, bytes]]:
    entries: list[tuple[str, bytes]] = []
    for density in ADAPTIVE:
        for layer in ("ic_launcher_background", "ic_launcher_foreground", "ic_launcher_monochrome"):
            path = RES / f"mipmap-{density}/{layer}.png"
            assert path.exists(), path
            entries.append((layer, path.read_bytes()))
    for density in LEGACY:
        path = RES / f"mipmap-{density}/ic_launcher.png"
        assert path.exists(), path
        entries.append(("ic_launcher", path.read_bytes()))
    return entries


def _build_apk(entries, replace: dict[str, bytes] | None = None) -> bytes:
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as archive:
        for index, (name, data) in enumerate(entries):
            if replace and name in replace:
                data = replace[name]
            archive.writestr(OBFUSCATED[index % len(OBFUSCATED)], data)
    return buffer.getvalue()


class LauncherIconApkGateTest(unittest.TestCase):
    def _verify(self, payload: bytes) -> list[str]:
        with tempfile.TemporaryDirectory() as folder:
            apk = Path(folder) / "app.apk"
            apk.write_bytes(payload)
            return verify(str(apk))

    def test_complete_icon_set_passes(self):
        self.assertEqual([], self._verify(_build_apk(_icon_entries())))

    def test_missing_legacy_composite_is_rejected(self):
        errors = self._verify(
            _build_apk(_icon_entries(), {"ic_launcher": _solid_png(192, (10, 10, 10, 255))})
        )
        self.assertTrue(any("传统图标" in error for error in errors), errors)

    def test_missing_foreground_layer_is_rejected(self):
        errors = self._verify(
            _build_apk(_icon_entries(), {"ic_launcher_foreground": _solid_png(432, (10, 10, 10, 255))})
        )
        self.assertTrue(any("图形层不足" in error for error in errors), errors)

    def test_old_icon_mixed_with_new_is_rejected(self):
        errors = self._verify(
            _build_apk(_icon_entries(), {"ic_launcher": _solid_png(192, (255, 255, 255, 255))})
        )
        self.assertTrue(errors, "新旧图标混用必须被门禁发现")

    def test_not_an_apk_is_reported(self):
        with tempfile.TemporaryDirectory() as folder:
            apk = Path(folder) / "broken.apk"
            apk.write_bytes(b"not a zip")
            self.assertTrue(verify(str(apk)), "打不开的包必须报错，不能静默通过")


if __name__ == "__main__":
    unittest.main()
