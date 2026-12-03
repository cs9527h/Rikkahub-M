#!/usr/bin/env python3
"""RM-073 体积门禁的单元测试。

验证 `summary` 的分类口径、变体识别、与基线的比较规则，以及命令行入口的退出码。
用例里的 APK 是用 zipfile 现造的合成包：dex 用非 dex 魔数的占位内容，类数按 0 计。
"""
from __future__ import annotations

import io
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))

from ci.apk_size_report import (  # noqa: E402
    category_of,
    compare_with_baseline,
    summarize,
    variant_of,
)


def make_apk(path: Path, entries: dict[str, int]) -> Path:
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for name, size in entries.items():
            zf.writestr(name, b"\0" * size)
    return path


class CategoryTest(unittest.TestCase):
    def test_categories_follow_apk_layout(self):
        self.assertEqual(category_of("classes2.dex"), "dex")
        self.assertEqual(category_of("lib/arm64-v8a/libfoo.so"), "so")
        self.assertEqual(category_of("lib/arm64-v8a/notalib"), "so")
        self.assertEqual(category_of("res/font/a.ttf"), "res")
        self.assertEqual(category_of("assets/html/mark.html"), "assets")
        self.assertEqual(category_of("META-INF/MANIFEST.MF"), "META-INF")
        self.assertEqual(category_of("androidmanifest.xml"), "other")


class SummarizeTest(unittest.TestCase):
    def test_summarize_sums_each_category(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = make_apk(
                Path(tmp) / "app-github-release.apk",
                {
                    "classes.dex": 1000,
                    "classes2.dex": 500,
                    "lib/x86_64/liba.so": 700,
                    "res/font/a.ttf": 300,
                    "assets/data.json": 200,
                    "META-INF/CERT.RSA": 50,
                    "resources.arsc": 400,
                },
            )
            summary = summarize(apk)
            self.assertEqual(summary["file"], "app-github-release.apk")
            self.assertEqual(summary["size"], apk.stat().st_size)
            self.assertEqual(summary["dex_count"], 2)
            self.assertEqual(summary["class_count"], 0)  # 占位内容不是真 dex
            self.assertEqual(summary["dex_uncompressed"], 1500)
            cats = summary["categories"]
            self.assertEqual(cats["dex"]["uncompressed"], 1500)
            self.assertEqual(cats["so"]["uncompressed"], 700)
            self.assertEqual(cats["res"]["uncompressed"], 300)
            self.assertEqual(cats["assets"]["uncompressed"], 200)
            self.assertEqual(cats["META-INF"]["uncompressed"], 50)
            self.assertEqual(cats["other"]["uncompressed"], 400)
            self.assertEqual(
                summary["entries_uncompressed"], 1000 + 500 + 700 + 300 + 200 + 50 + 400
            )

    def test_variant_of_reads_agp_artifact_names(self):
        self.assertEqual(variant_of(Path("app-github-release.apk")), "release")
        self.assertEqual(variant_of(Path("app-github-debug.apk")), "debug")
        self.assertEqual(variant_of(Path("app-play-release.apk")), "release")
        self.assertEqual(variant_of(Path("weird.apk")), "unknown")


class BaselineCompareTest(unittest.TestCase):
    def baseline(self, size: int, compressed_dex: int = 1000):
        return {
            "schema": 1,
            "variants": {
                "release": {
                    "size": size,
                    "categories": {"dex": {"compressed": compressed_dex}},
                }
            },
        }

    def summary(self, size: int, compressed_dex: int = 1000):
        return {
            "file": "app-github-release.apk",
            "size": size,
            "categories": {"dex": {"compressed": compressed_dex}},
        }

    def test_growth_within_tolerance_passes(self):
        ok, lines = compare_with_baseline(
            self.summary(10_100_000),
            self.baseline(10_000_000),
            variant="release",
            max_growth_percent=2.0,
        )
        self.assertTrue(ok, lines)
        self.assertTrue(any("✅" in line for line in lines))

    def test_growth_beyond_tolerance_fails(self):
        ok, lines = compare_with_baseline(
            self.summary(10_500_000),
            self.baseline(10_000_000),
            variant="release",
            max_growth_percent=2.0,
        )
        self.assertFalse(ok)
        self.assertTrue(any("❌" in line for line in lines))

    def test_exact_tolerance_boundary_passes(self):
        ok, _ = compare_with_baseline(
            self.summary(10_200_000),
            self.baseline(10_000_000),
            variant="release",
            max_growth_percent=2.0,
        )
        self.assertTrue(ok)

    def test_missing_variant_is_failure_not_skip(self):
        ok, lines = compare_with_baseline(
            self.summary(1),
            {"schema": 1, "variants": {}},
            variant="release",
            max_growth_percent=2.0,
        )
        self.assertFalse(ok)
        self.assertTrue(any("基线缺少" in line for line in lines))

    def test_category_shift_is_reported(self):
        ok, lines = compare_with_baseline(
            self.summary(10_000_000, compressed_dex=1_200_000),
            self.baseline(10_000_000),
            variant="release",
            max_growth_percent=2.0,
        )
        self.assertTrue(ok)
        self.assertTrue(any("`dex`" in line for line in lines))


class CliTest(unittest.TestCase):
    def run_cli(self, *args: str) -> int:
        import subprocess

        script = Path(__file__).resolve().parent / "ci" / "apk_size_report.py"
        return subprocess.run(
            [sys.executable, str(script), *args],
            capture_output=True,
            text=True,
        ).returncode

    def test_summary_json_and_gate_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = make_apk(Path(tmp) / "app-github-release.apk", {"classes.dex": 900})
            baseline = Path(tmp) / "baseline.json"
            baseline.write_text(
                json.dumps(
                    {
                        "schema": 1,
                        "variants": {"release": {"size": apk.stat().st_size}},
                    }
                ),
                encoding="utf-8",
            )
            summary_json = Path(tmp) / "summary.json"
            code = self.run_cli(
                "--summary-json",
                str(summary_json),
                "--baseline",
                str(baseline),
                "--variant",
                "release",
                str(apk),
            )
            self.assertEqual(code, 0)
            data = json.loads(summary_json.read_text(encoding="utf-8"))
            self.assertIn("app-github-release.apk", data)

    def test_gate_fails_when_apk_grows(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = make_apk(Path(tmp) / "app-github-release.apk", {"classes.dex": 900})
            baseline = Path(tmp) / "baseline.json"
            baseline.write_text(
                json.dumps({"schema": 1, "variants": {"release": {"size": 10}}}),
                encoding="utf-8",
            )
            code = self.run_cli(
                "--baseline",
                str(baseline),
                "--variant",
                "release",
                "--max-growth-percent",
                "2",
                str(apk),
            )
            self.assertEqual(code, 1)

    def test_no_arguments_shows_usage(self):
        self.assertEqual(self.run_cli(), 2)


if __name__ == "__main__":
    unittest.main()
