"""RM-011/RM-013 盘点棘轮的单测：变大要红、变小要提示、真仓库要等于基线。"""

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from ci.rm011_expressive_inventory import (  # noqa: E402
    BLOCKING,
    compare_baseline,
    scan,
    summarize,
)

BASELINE = Path(__file__).resolve().parent.parent / "docs/perf/rm011-expressive-baseline.json"


class CompareBaselineTest(unittest.TestCase):
    def test_growth_is_reported(self):
        worse, better = compare_baseline({"literal_spacing": 5}, {"totals": {"literal_spacing": 3}})
        self.assertEqual(["literal_spacing: 3 → 5（+2）"], worse)
        self.assertEqual([], better)

    def test_shrink_is_reported(self):
        worse, better = compare_baseline({"legacy_card": 1}, {"totals": {"legacy_card": 4}})
        self.assertEqual([], worse)
        self.assertEqual(["legacy_card: 4 → 1（-3）"], better)

    def test_unknown_category_in_baseline_is_ignored(self):
        worse, better = compare_baseline({"legacy_card": 0}, {"totals": {"removed_category": 9}})
        self.assertEqual(([], []), (worse, better))


class ScanTest(unittest.TestCase):
    def write(self, root: Path, name: str, body: str) -> None:
        path = root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body, encoding="utf-8")

    def test_counts_literal_spacing_and_shape(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.write(root, "pages/Chat.kt", "Modifier.padding(12.dp)\nRoundedCornerShape(16.dp)\n")
            totals = summarize(scan(root))
            self.assertEqual(1, totals["literal_spacing"])
            self.assertEqual(1, totals["literal_shape"])

    def test_token_definition_file_color_is_ignored(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.write(root, "theme/Color.kt", "val x = Color(0xFF112233)\n")
            self.assertEqual(0, summarize(scan(root))["hardcoded_color"])


class ShippedBaselineTest(unittest.TestCase):
    def test_baseline_matches_current_tree(self):
        # 计数变小了却没同步基线，这里会提醒；变大则说明这一轮又新写了绕过 token 的代码
        baseline = json.loads(BASELINE.read_text(encoding="utf-8"))
        current = summarize(scan())
        worse, better = compare_baseline(current, baseline)
        self.assertEqual([], worse, f"UI 收敛度变差：{worse}")
        self.assertEqual([], better, f"计数变好但基线没同步：{better}；请一起改 {BASELINE.name}")

    def test_blocking_categories_are_clean(self):
        totals = summarize(scan())
        self.assertEqual(0, sum(totals[category] for category in BLOCKING))


if __name__ == "__main__":
    unittest.main()
