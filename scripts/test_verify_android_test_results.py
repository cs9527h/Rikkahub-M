"""校验器必须同时看「跑过」和「跑全」。

旧版只看「这个类至少有一条用例执行」：一个类声明 5 条 @Test、XML 里只有 3 条时仍然通过，
少掉的两条等于没有人跑。这里用假 XML + 假源码树把这条新规则钉住。
"""
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

from verify_android_test_results import declared_test_count, verify  # noqa: E402

SOURCE = """package a.b

class SampleTest {
    @Test
    fun first() = Unit

    @Test
    fun second() = Unit

    @Test
    fun third() = Unit
}
"""

REPORT = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="suite" tests="{count}">
{case_xml}
</testsuite>
"""

CASE = '<testcase classname="a.b.SampleTest" name="{name}" />'


def write(tmp: Path, names: list[str], source: str = SOURCE) -> tuple[Path, Path]:
    source_root = tmp / "src"
    (source_root / "a" / "b").mkdir(parents=True)
    (source_root / "a" / "b" / "SampleTest.kt").write_text(source, encoding="utf-8")
    results = tmp / "results"
    results.mkdir()
    cases = "\n".join(CASE.format(name=name) for name in names)
    (results / "TEST-sample.xml").write_text(
        REPORT.format(count=len(names), case_xml=cases), encoding="utf-8"
    )
    return results, source_root


class DeclaredCaseCountTest(unittest.TestCase):
    def test_counts_only_the_class_body(self):
        with tempfile.TemporaryDirectory() as tmp:
            _, source_root = write(Path(tmp), [])
            self.assertEqual(3, declared_test_count(source_root, "a.b.SampleTest"))

    def test_all_declared_cases_executed_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            results, source_root = write(Path(tmp), ["first", "second", "third"])
            self.assertEqual(3, len(verify(results, ["a.b.SampleTest"], source_root=source_root)))

    def test_partially_executed_class_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            results, source_root = write(Path(tmp), ["first", "second"])
            with self.assertRaises(ValueError) as caught:
                verify(results, ["a.b.SampleTest"], source_root=source_root)
            self.assertIn("源码声明 3 条 @Test", str(caught.exception))
            self.assertIn("只记录 2 条", str(caught.exception))

    def test_method_specs_are_not_compared_with_source_count(self):
        with tempfile.TemporaryDirectory() as tmp:
            results, source_root = write(Path(tmp), ["first"])
            self.assertEqual(
                1,
                len(verify(results, ["a.b.SampleTest#first"], source_root=source_root)),
            )

    def test_source_count_check_can_be_disabled(self):
        with tempfile.TemporaryDirectory() as tmp:
            results, _ = write(Path(tmp), ["first"])
            self.assertEqual(1, len(verify(results, ["a.b.SampleTest"])))

    def test_class_missing_from_xml_still_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            results, source_root = write(Path(tmp), ["first"])
            with self.assertRaises(ValueError) as caught:
                verify(results, ["a.b.MissingTest"], source_root=source_root)
            self.assertIn("not executed", str(caught.exception))

    def test_failure_marker_still_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            results, source_root = write(Path(tmp), ["first", "second", "third"])
            report = results / "TEST-sample.xml"
            report.write_text(
                report.read_text(encoding="utf-8").replace(
                    '<testcase classname="a.b.SampleTest" name="third" />',
                    '<testcase classname="a.b.SampleTest" name="third"><failure>boom</failure></testcase>',
                ),
                encoding="utf-8",
            )
            with self.assertRaises(ValueError):
                verify(results, ["a.b.SampleTest"], source_root=source_root)


if __name__ == "__main__":
    unittest.main()
