"""字体轴门禁的单测：固定轴残留、必需轴缺失、代码里设了固定轴，都要被抓到。"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from ci.check_font_variation import FONT, FROZEN_AXES, REQUIRED_AXES, fvar_axes, inspect  # noqa: E402


class FvarAxesTest(unittest.TestCase):
    def test_reads_shipped_font_axes(self):
        axes = fvar_axes(FONT.read_bytes())
        self.assertEqual(["opsz", "wght", "ROND"], axes)
        for axis in FROZEN_AXES:
            self.assertNotIn(axis, axes)


class InspectTest(unittest.TestCase):
    def test_shipped_font_passes(self):
        report = inspect()
        self.assertEqual([], report["problems"])
        self.assertLess(report["bytes"], 700_000)
        self.assertEqual(set(REQUIRED_AXES), set(report["axes"]))


if __name__ == "__main__":
    unittest.main()
