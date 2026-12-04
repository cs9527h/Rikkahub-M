"""数据库 schema 门禁的契约测试：缺文件必须拦下，齐全必须放行。"""
from __future__ import annotations

import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts" / "ci" / "check_db_schemas.py"


class CheckDbSchemasTest(unittest.TestCase):
    def run_script(self) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            ["python3", str(SCRIPT)], capture_output=True, text=True, timeout=60, cwd=ROOT
        )

    def test_current_tree_passes(self):
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("门禁通过", result.stdout)

    def test_migration_matrix_lagging_behind_schema_fails(self):
        matrix = ROOT / "app/src/androidTest/java/me/rerere/rikkahub/data/db/migrations/FullMigrationMatrixTest.kt"
        original = matrix.read_text(encoding="utf-8")
        match = __import__("re").search(r"LATEST_VERSION\s*=\s*(\d+)", original)
        assert match is not None
        lagged = int(match.group(1)) - 1
        matrix.write_text(
            original.replace(match.group(0), f"LATEST_VERSION = {lagged}"), encoding="utf-8"
        )
        try:
            result = self.run_script()
        finally:
            matrix.write_text(original, encoding="utf-8")
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("迁移矩阵只覆盖到", result.stdout)

    def test_missing_schema_for_current_version_fails(self):
        latest = sorted(
            (ROOT / "app/schemas/me.rerere.rikkahub.data.db.AppDatabase").glob("*.json"),
            key=lambda p: int(p.stem) if p.stem.isdigit() else -1,
        )[-1]
        with tempfile.TemporaryDirectory() as tmp:
            moved = Path(tmp) / latest.name
            shutil.move(str(latest), moved)
            try:
                result = self.run_script()
            finally:
                shutil.move(str(moved), latest)
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn(f"{latest.stem}.json", result.stdout)


if __name__ == "__main__":
    unittest.main()
