"""RM-011/RM-013 Expressive 盘点脚本的契约测试。

锁住几条会改变盘点结论的行为：

- 六类写法都能被正则命中（写死色值、裸 Card、裸 Divider、写死字号、写死间距、写死圆角）；
- 主题预设目录与有意保留的语法高亮/品牌渐变/状态色不算违规；
- ``--check`` 在存在阻断类（写死色值、裸 Divider）时非零退出，干净时通过；
- 汇总计数与明细一致。
"""
from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

import rm011_expressive_inventory as inventory  # noqa: E402


def write(root: Path, relative: str, content: str) -> None:
    path = root / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


class ExpressiveInventoryTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)

    def tearDown(self) -> None:
        self.temp.cleanup()

    def test_detects_each_non_expressive_category(self) -> None:
        write(
            self.root,
            "ui/pages/demo/Foo.kt",
            "package demo\n"
            "import androidx.compose.material3.Card\n"
            "fun Comp() {\n"
            "    Card(modifier = Modifier.padding(8.dp)) { }\n"
            "    Divider()\n"
            "    Text(fontSize = 14.sp, color = Color(0xFF112233))\n"
            "    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { }\n"
            "    Box(shape = RoundedCornerShape(16.dp)) { }\n"
            "}\n",
        )
        findings = inventory.scan(self.root)
        self.assertEqual(1, len(findings["legacy_card"]))
        self.assertEqual(1, len(findings["legacy_divider"]))
        self.assertEqual(1, len(findings["hardcoded_fontsize"]))
        self.assertEqual(1, len(findings["hardcoded_color"]))
        # padding(8.dp) + Arrangement.spacedBy(12.dp) 两处写死间距
        self.assertEqual(2, len(findings["literal_spacing"]))
        self.assertEqual(1, len(findings["literal_shape"]))

    def test_preset_and_allowlisted_colors_are_not_violations(self) -> None:
        write(
            self.root,
            "ui/theme/presets/SakuraTheme.kt",
            "package theme\nval x = Color(0xFF8E4955)\n",
        )
        write(
            self.root,
            "ui/theme/CodeColor.kt",
            "package theme\nval y = Color(0xFF111111)\n",
        )
        write(
            self.root,
            "ui/pages/setting/SettingTelemetryStatsPage.kt",
            "package setting\nval z = Color(0xFF2E7D32)\n",
        )
        findings = inventory.scan(self.root)
        self.assertEqual([], findings["hardcoded_color"])

    def test_check_fails_on_blocking_violation_and_passes_clean(self) -> None:
        write(
            self.root,
            "ui/pages/demo/Bad.kt",
            "package demo\nval c = Color(0xFF112233)\n",
        )
        self.assertEqual(1, inventory.main(["--check", "--root", str(self.root)]))

        write(
            self.root,
            "ui/pages/demo/Bad.kt",
            "package demo\nval c = MaterialTheme.colorScheme.onSurface\n",
        )
        self.assertEqual(0, inventory.main(["--check", "--root", str(self.root)]))

    def test_summary_matches_findings(self) -> None:
        write(
            self.root,
            "ui/pages/demo/Foo.kt",
            "package demo\nDivider()\nCard { }\n",
        )
        findings = inventory.scan(self.root)
        summary = inventory.summarize(findings)
        self.assertEqual(len(findings["legacy_divider"]), summary["legacy_divider"])
        self.assertEqual(len(findings["legacy_card"]), summary["legacy_card"])


if __name__ == "__main__":
    unittest.main()
