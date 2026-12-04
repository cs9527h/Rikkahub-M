#!/usr/bin/env python3
"""`check_metric_single_writer.py` 的自测：确认它真的能拦住双写，也不会误报跨行写法。"""
from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "ci"))

import check_metric_single_writer as gate  # noqa: E402


def _write(root: Path, rel: str, body: str) -> None:
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(body, encoding="utf-8")


class MetricSingleWriterTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name) / "repo"
        self.root.mkdir()

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_two_files_writing_same_metric_is_reported(self) -> None:
        _write(self.root, "app/src/main/java/a/A.kt", "DiagnosticsMetrics.record(MetricId.API_FIRST_TOKEN_MS, 1L)\n")
        _write(self.root, "app/src/main/java/b/B.kt", "DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.API_FIRST_TOKEN_MS)\n")

        problems = gate.report(gate.collect(self.root))

        self.assertEqual(1, len(problems))
        self.assertIn("API_FIRST_TOKEN_MS", problems[0])
        self.assertIn("2 个写入点", problems[0])

    def test_single_writer_with_multiline_call_passes(self) -> None:
        _write(
            self.root,
            "app/src/main/java/a/A.kt",
            "DiagnosticsMetrics.recordSampled(\n    DiagnosticsMetrics.MetricId.FRAME_TIME_MS,\n    16,\n)\n",
        )

        self.assertEqual([], gate.report(gate.collect(self.root)))

    def test_test_sources_and_reads_are_ignored(self) -> None:
        _write(self.root, "app/src/test/java/a/A.kt", "DiagnosticsMetrics.increment(MetricId.JANK_COUNT)\n")
        _write(self.root, "app/src/main/java/a/A.kt", "DiagnosticsMetrics.increment(MetricId.JANK_COUNT)\n")

        problems = gate.report(gate.collect(self.root))

        self.assertEqual([], problems)

    def test_main_exit_code_is_one_when_duplicated(self) -> None:
        _write(self.root, "app/src/main/java/a/A.kt", "DiagnosticsMetrics.increment(MetricId.PSS_KB)\n")
        _write(self.root, "app/src/main/java/b/B.kt", "DiagnosticsMetrics.increment(MetricId.PSS_KB)\n")

        self.assertEqual(1, gate.main(["--root", str(self.root), "--check"]))


if __name__ == "__main__":
    unittest.main()
