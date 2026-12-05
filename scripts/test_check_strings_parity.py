"""多语言资源一致性门禁：证明 S001/S002/S003 三条断言在违规输入上真的会失败。

只验证「仓库当前通过」是不够的——一个只会打印 PASS 的脚本等于没有门禁。这里为每条规则
构造最小 res 目录，断言对应错误码出现；最后再跑一遍真实仓库，确认现状本身是通过的。
"""
from __future__ import annotations

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts" / "ci"))

import check_strings_parity as gate  # noqa: E402


def write_locale(res_dir: Path, locale: str, body: str) -> None:
    directory = res_dir / ("values" if locale == "values" else f"values-{locale}")
    directory.mkdir(parents=True, exist_ok=True)
    (directory / "strings.xml").write_text(
        "<?xml version='1.0' encoding='UTF-8'?>\n<resources>\n" + body + "\n</resources>\n",
        encoding="utf-8",
    )


def codes_for(files: dict[str, str]) -> set[str]:
    with tempfile.TemporaryDirectory() as tmp:
        res_dir = Path(tmp) / "res"
        for locale, body in files.items():
            write_locale(res_dir, locale, body)
        return {problem.code for problem in gate.check(res_dir).problems}


BASE = '  <string name="a">A</string>\n  <string name="b">Count %1$d</string>'


class MissingTranslationTest(unittest.TestCase):
    def test_missing_key_in_locale_is_reported(self) -> None:
        self.assertEqual(
            {"S001"},
            codes_for({"values": BASE, "zh": '  <string name="a">甲</string>'}),
        )

    def test_fully_translated_locale_passes(self) -> None:
        self.assertEqual(
            set(),
            codes_for(
                {
                    "values": BASE,
                    "zh": '  <string name="a">甲</string>\n  <string name="b">共 %1$d 条</string>',
                }
            ),
        )


class ExtraKeyTest(unittest.TestCase):
    def test_key_only_in_translation_is_reported(self) -> None:
        # 只在译文里存在的 key：代码引用不到，默认语言也没有，属于漏加到 values/。
        self.assertEqual(
            {"S002"},
            codes_for(
                {
                    "values": BASE,
                    "zh": '  <string name="a">甲</string>\n  <string name="b">共 %1$d 条</string>\n  <string name="ghost">幽灵</string>',
                }
            ),
        )


class PlaceholderTest(unittest.TestCase):
    def test_placeholder_type_mismatch_is_reported(self) -> None:
        self.assertEqual(
            {"S003"},
            codes_for(
                {
                    "values": BASE,
                    "zh": '  <string name="a">甲</string>\n  <string name="b">共 %1$s 条</string>',
                }
            ),
        )

    def test_positional_and_plain_single_argument_are_equivalent(self) -> None:
        # `%d` 与 `%1$d` 在只有一个参数时完全等价，不能报错（values-ru 的历史写法）。
        self.assertEqual(
            set(),
            codes_for(
                {
                    "values": '  <string name="b">Count %d</string>',
                    "ru": '  <string name="b">Всего %1$d</string>',
                }
            ),
        )

    def test_missing_placeholder_is_reported(self) -> None:
        self.assertEqual(
            {"S003"},
            codes_for(
                {
                    "values": BASE,
                    "zh": '  <string name="a">甲</string>\n  <string name="b">共若干条</string>',
                }
            ),
        )


class NonLocaleDirectoryTest(unittest.TestCase):
    def test_values_night_is_not_treated_as_a_language(self) -> None:
        # values-night 是同一语言的另一套主题资源，缺 key 不该算翻译缺失。
        self.assertEqual(
            set(),
            codes_for(
                {
                    "values": BASE,
                    "night": '  <string name="a">A</string>',
                    "zh": '  <string name="a">甲</string>\n  <string name="b">共 %1$d 条</string>',
                }
            ),
        )


class DedicatedResourceFileTest(unittest.TestCase):
    """`mode_rule_roles.xml` 这类专用资源文件里的 key 也要算「已翻译」。"""

    def _write(self, res_dir: Path, locale: str, filename: str, body: str) -> None:
        directory = res_dir / ("values" if locale == "values" else f"values-{locale}")
        directory.mkdir(parents=True, exist_ok=True)
        (directory / filename).write_text(
            "<?xml version='1.0' encoding='UTF-8'?>\n<resources>\n" + body + "\n</resources>\n",
            encoding="utf-8",
        )

    def test_key_in_dedicated_file_counts_as_translated(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            res_dir = Path(tmp) / "res"
            self._write(res_dir, "values", "strings.xml", BASE)
            self._write(res_dir, "values", "mode_rule_roles.xml", '  <string name="role">System</string>')
            self._write(
                res_dir,
                "th",
                "strings.xml",
                '  <string name="a">ก</string>\n  <string name="b">ทั้งหมด %1$d</string>',
            )
            self._write(res_dir, "th", "mode_rule_roles.xml", '  <string name="role">ระบบ</string>')
            self.assertEqual(set(), {p.code for p in gate.check(res_dir).problems})

    def test_key_duplicated_across_files_is_reported(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            res_dir = Path(tmp) / "res"
            self._write(res_dir, "values", "strings.xml", BASE)
            self._write(res_dir, "values", "mode_rule_roles.xml", '  <string name="a">A</string>')
            self.assertEqual({"S004"}, {p.code for p in gate.check(res_dir).problems})


class CliTest(unittest.TestCase):
    def test_cli_returns_non_zero_and_json_on_failure(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            res_dir = Path(tmp) / "res"
            write_locale(res_dir, "values", BASE)
            write_locale(res_dir, "zh", '  <string name="a">甲</string>')
            result = subprocess.run(
                [
                    sys.executable,
                    str(ROOT / "scripts" / "ci" / "check_strings_parity.py"),
                    "--res-dir",
                    str(res_dir),
                    "--format",
                    "json",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
        self.assertEqual(1, result.returncode)
        payload = json.loads(result.stdout)
        self.assertFalse(payload["ok"])
        self.assertEqual("S001", payload["problems"][0]["code"])

    def test_cli_fails_loudly_when_no_resources_found(self) -> None:
        # 「0 个模块全部通过」必须变成显式失败，否则目录名写错时门禁静默放行。
        with tempfile.TemporaryDirectory() as tmp:
            result = subprocess.run(
                [
                    sys.executable,
                    str(ROOT / "scripts" / "ci" / "check_strings_parity.py"),
                    "--res-dir",
                    str(Path(tmp) / "missing"),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
        self.assertEqual(2, result.returncode)
        self.assertIn("没有找到任何", result.stderr)

    def test_real_repository_is_consistent(self) -> None:
        # 真实仓库现状必须通过：这条用例同时是「新增文字补齐全部语言」的回归点。
        result = subprocess.run(
            [sys.executable, str(ROOT / "scripts" / "ci" / "check_strings_parity.py")],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
