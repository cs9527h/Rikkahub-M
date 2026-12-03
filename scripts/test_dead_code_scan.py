"""RM-069 死代码扫描器的契约测试。

扫描器是启发式的，所以这里测的不是「它能不能找到所有死代码」，而是几条会导致
**误删**或**门禁失效**的边界：

- 声明行上的父类/参数类型必须算引用，否则 `object A : Base()` 会把 Base 判死；
- 字符串模板 `${...}` 里的调用必须算引用；
- 注释里的名字不算引用；
- 框架反射入口（@Serializable、测试类、清单里注册的组件）不能进候选；
- 基线内的候选不阻塞，基线外的新候选必须让退出码变成 1。
"""
from __future__ import annotations

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts" / "ci" / "dead_code_scan.py"
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

import dead_code_scan as scanner  # noqa: E402


def write(root: Path, relative: str, content: str) -> None:
    path = root / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


class StripCommentsTest(unittest.TestCase):
    def test_block_comment_markers_inside_strings_are_not_comments(self):
        source = 'val pattern = "*/*"\nval after = 1\n'
        stripped = scanner.strip_comments(source)
        self.assertIn("val after = 1", stripped)
        self.assertIn("*/*", stripped)

    def test_string_templates_keep_their_calls(self):
        source = 'val label = "Screenshot of ${screen.appName()}"\n'
        self.assertIn("appName", scanner.strip_comments(source))

    def test_comments_are_blanked_and_line_numbers_survive(self):
        source = "// helper()\n/* block() */\nval x = 1\n"
        stripped = scanner.strip_comments(source)
        self.assertEqual(len(stripped.splitlines()), 3)
        self.assertNotIn("helper", stripped)
        self.assertNotIn("block", stripped)


class FindCandidatesTest(unittest.TestCase):
    def scan(self, files: dict[str, str]) -> list[scanner.Declaration]:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for relative, content in files.items():
                write(root, relative, content)
            return scanner.find_candidates(root)

    def names(self, candidates: list[scanner.Declaration]) -> set[str]:
        return {candidate.name for candidate in candidates}

    def test_unreferenced_top_level_function_is_reported(self):
        candidates = self.scan({
            "app/src/main/java/p/A.kt": "fun deadHelper(): Int = 1\n",
        })
        self.assertIn("deadHelper", self.names(candidates))

    def test_reference_from_another_file_is_not_reported(self):
        candidates = self.scan({
            "app/src/main/java/p/A.kt": "fun helper(): Int = 1\n",
            "app/src/main/java/p/B.kt": "fun use(): Int = helper()\n",
        })
        self.assertNotIn("helper", self.names(candidates))

    def test_supertype_on_a_declaration_line_counts_as_usage(self):
        candidates = self.scan({
            "app/src/main/java/p/A.kt": "abstract class Base\n",
            "app/src/main/java/p/B.kt": "object Impl : Base()\n",
        })
        self.assertNotIn("Base", self.names(candidates))

    def test_string_template_call_counts_as_usage(self):
        candidates = self.scan({
            "app/src/main/java/p/A.kt": "fun appName(): String = \"x\"\n",
            "app/src/main/java/p/B.kt": "val label = \"App: ${appName()}\"\n",
        })
        self.assertNotIn("appName", self.names(candidates))

    def test_comment_mention_does_not_count_as_usage(self):
        candidates = self.scan({
            "app/src/main/java/p/A.kt": "fun helper(): Int = 1\n",
            "app/src/main/java/p/B.kt": "// helper() used to live here\nval x = 1\n",
        })
        self.assertIn("helper", self.names(candidates))

    def test_framework_annotations_are_excluded(self):
        candidates = self.scan({
            "app/src/main/java/p/A.kt": "@Serializable\ndata class Payload(val id: String)\n",
        })
        self.assertNotIn("Payload", self.names(candidates))

    def test_test_classes_are_never_reported(self):
        candidates = self.scan({
            "app/src/test/java/p/SomeTest.kt": "class SomeTest { }\n",
        })
        self.assertNotIn("SomeTest", self.names(candidates))

    def test_manifest_registered_component_is_not_reported(self):
        candidates = self.scan({
            "app/src/main/AndroidManifest.xml":
                '<manifest><application><provider android:name=".DocProvider"/></application></manifest>\n',
            "app/src/main/java/p/DocProvider.kt": "class DocProvider\n",
        })
        self.assertNotIn("DocProvider", self.names(candidates))

    def test_members_and_constants_are_out_of_scope(self):
        candidates = self.scan({
            "app/src/main/java/p/A.kt": (
                "object Holder {\n"
                "    fun member() = 1\n"
                "}\n"
                "private const val SECRET = \"x\"\n"
            ),
            "app/src/main/java/p/B.kt": "fun useHolder() = Holder\n",
        })
        names = self.names(candidates)
        self.assertNotIn("member", names)
        self.assertNotIn("SECRET", names)


class BaselineGateTest(unittest.TestCase):
    def run_fixture(self, files: dict[str, str], baseline: str) -> subprocess.CompletedProcess[str]:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for relative, content in files.items():
                write(root, relative, content)
            baseline_path = root / "baseline.txt"
            baseline_path.write_text(baseline, encoding="utf-8")
            return subprocess.run(
                [sys.executable, str(SCRIPT), "--root", str(root),
                 "--baseline", str(baseline_path), "--check-baseline"],
                capture_output=True, text=True, timeout=30,
            )

    def test_baselined_candidate_does_not_fail(self):
        result = self.run_fixture(
            {"app/src/main/java/p/A.kt": "fun deadHelper(): Int = 1\n"},
            "app/main:fun:deadHelper  # 待复核\n",
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_new_candidate_fails_the_gate(self):
        result = self.run_fixture(
            {"app/src/main/java/p/A.kt": "fun freshDead(): Int = 1\n"},
            "app/main:fun:deadHelper  # 待复核\n",
        )
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("freshDead", result.stderr)


if __name__ == "__main__":
    unittest.main()
