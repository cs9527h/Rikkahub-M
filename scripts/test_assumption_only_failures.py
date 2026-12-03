"""Contract tests: opt-in assumption exits must not read as regressions."""
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

from assumption_only_failures import real_failures  # noqa: E402

REPORT = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="suite" tests="3">
  <testcase classname="a.Skipped" name="optIn">
    <failure type="org.junit.AssumptionViolatedException" message="Opt in">org.junit.AssumptionViolatedException: Opt in</failure>
  </testcase>
  {extra}
  <testcase classname="a.Passed" name="ok" />
  <testcase classname="a.Untyped" name="legacy">
    <failure message="Opt in">org.junit.AssumptionViolatedException: Opt in</failure>
  </testcase>
</testsuite>
"""


class AssumptionOnlyFailuresTest(unittest.TestCase):
    def run_with(self, extra: str) -> tuple[int, int, int]:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "TEST-suite.xml").write_text(REPORT.format(extra=extra), encoding="utf-8")
            return real_failures(root)

    def test_assumptions_alone_are_not_regressions(self):
        self.assertEqual((0, 0, 2), self.run_with(""))

    def test_real_failure_still_counts(self):
        extra = '<testcase classname="a.Real" name="broken"><failure message="x">java.lang.AssertionError</failure></testcase>'
        self.assertEqual((1, 0, 2), self.run_with(extra))

    def test_error_still_counts(self):
        extra = '<testcase classname="a.Real" name="crash"><error message="y">java.lang.IllegalStateException</error></testcase>'
        self.assertEqual((0, 1, 2), self.run_with(extra))


if __name__ == "__main__":
    unittest.main()
