"""官网一致性门禁（scripts/check_site_consistency.py）的回归测试。"""
from __future__ import annotations

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))

import check_site_consistency as gate  # noqa: E402


def make_fixture(tmp: str) -> Path:
    root = Path(tmp)
    shutil.copy(ROOT / "README.md", root / "README.md")
    shutil.copytree(ROOT / "website", root / "website")
    shutil.copytree(ROOT / "docs" / "releases", root / "docs" / "releases")
    (root / ".github" / "workflows").mkdir(parents=True)
    shutil.copy(ROOT / ".github" / "workflows" / "pages.yml", root / ".github" / "workflows" / "pages.yml")
    shutil.copy(ROOT / ".github" / "workflows" / "sync-readme.yml", root / ".github" / "workflows" / "sync-readme.yml")
    (root / "scripts" / "ci").mkdir(parents=True)
    shutil.copy(ROOT / "scripts" / "sync_site_release.py", root / "scripts" / "sync_site_release.py")
    shutil.copy(
        ROOT / "scripts" / "ci" / "check_workflow_permissions.py",
        root / "scripts" / "ci" / "check_workflow_permissions.py",
    )
    return root


class SiteGateTest(unittest.TestCase):
    def test_repository_site_passes(self):
        self.assertEqual(gate.check_site(ROOT), [])

    def test_cli_exits_zero_on_repository(self):
        result = subprocess.run(
            [sys.executable, "scripts/check_site_consistency.py"],
            cwd=ROOT, capture_output=True, text=True, check=False,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("官网一致性检查通过", result.stdout)

    def test_reads_release_fields_from_readme(self):
        release = gate.parse_release_block(ROOT)
        self.assertRegex(release["version"], r"^\d+\.\d+\.\d+$")
        self.assertRegex(release["date"], r"^\d{4}-\d{2}-\d{2}$")
        self.assertEqual(release["apk_name"], f"RikkaM-{release['version']}.apk")
        self.assertTrue(release["apk_url"].startswith("https://github.com/cs9527h/RikkaM/releases/download/"))
        self.assertRegex(release["sha256"], r"^[0-9a-f]{64}$")

    def test_detects_stale_checksum_against_readme(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            readme = (root / "README.md").read_text(encoding="utf-8")
            old_sha = gate.parse_release_block(root)["sha256"]
            (root / "README.md").write_text(readme.replace(old_sha, "0" * 64), encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("sha256" in p for p in problems), problems)

    def test_detects_legacy_brand_and_unreleased_rm4_copy(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            page = root / "website" / "index.html"
            page.write_text(page.read_text(encoding="utf-8") + "\n<!-- Rikkahub-M RM4 已发布 -->\n", encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("旧公开品牌名" in p for p in problems), problems)
            self.assertTrue(any("未发布版本宣传" in p for p in problems), problems)

    def test_allows_current_stable_version_but_rejects_future_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            released = gate.parse_release_block(root)["version"]
            self.assertFalse(gate.unreleased_version_claim(f"RikkaM {released}", released))
            self.assertTrue(gate.unreleased_version_claim("RikkaM 99.0.0", released))
            self.assertTrue(gate.unreleased_version_claim("RM4 preview", released))

    def test_detects_missing_local_asset(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            (root / "website" / "assets" / "screenshots" / "chat.png").unlink()
            problems = gate.check_site(root)
            self.assertTrue(any("chat.png" in p for p in problems), problems)

    def test_detects_missing_release_notes_for_changelog_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            # 从当前官网时间线取一个真实展示的版本（避免写死版本在后续发布被挤出 8 条时间线后失效）。
            html = (root / "website" / "index.html").read_text(encoding="utf-8")
            versions = __import__("re").findall(r'class="version-tag">v(\d+\.\d+\.\d+)<', html)
            self.assertTrue(versions)
            target = versions[0]
            (root / "docs" / "releases" / f"{target}.md").unlink()
            problems = gate.check_site(root)
            self.assertTrue(any(target in p for p in problems), problems)

    def test_detects_missing_viewport_and_language_switch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            page = root / "website" / "en" / "index.html"
            text = page.read_text(encoding="utf-8")
            text = text.replace('<meta name="viewport" content="width=device-width, initial-scale=1">', "")
            text = text.replace("../index.html", "#")
            page.write_text(text, encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("viewport" in p for p in problems), problems)
            self.assertTrue(any("语言切换" in p for p in problems), problems)

    def test_workflow_is_registered_in_permission_gate(self):
        source = (ROOT / "scripts" / "ci" / "check_workflow_permissions.py").read_text(encoding="utf-8")
        self.assertIn('"pages.yml": (frozenset({"push", "workflow_dispatch"})', source)

    def test_local_refs_skips_external_links(self):
        html = '<a href="https://example.com">x</a><img src="./a.png"><a href="#top">t</a><a href="mailto:a@b.c">m</a>'
        self.assertEqual(gate.local_refs(html), ["./a.png"])

    def test_detects_missing_auto_sync_markers(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            page = root / "website" / "index.html"
            page.write_text(page.read_text(encoding="utf-8").replace('data-sync="sha256"', 'data-old="sha256"'), encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any('data-sync="sha256"' in p for p in problems), problems)

    def test_detects_missing_timeline_marker(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            page = root / "website" / "en" / "index.html"
            page.write_text(page.read_text(encoding="utf-8").replace("<!-- SYNC-TIMELINE:END -->", ""), encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("SYNC-TIMELINE" in p for p in problems), problems)

    def test_detects_release_sync_workflow_not_wired_to_site(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            wf = root / ".github" / "workflows" / "sync-readme.yml"
            wf.write_text(wf.read_text(encoding="utf-8").replace("scripts/sync_site_release.py", "scripts/other.py"), encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("sync_site_release.py" in p for p in problems), problems)

    def test_detects_release_sync_workflow_without_pages_dispatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            wf = root / ".github" / "workflows" / "sync-readme.yml"
            wf.write_text(wf.read_text(encoding="utf-8").replace("gh workflow run pages.yml", "echo skip"), encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("gh workflow run pages.yml" in p for p in problems), problems)

    def test_detects_invalid_translations_json(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            (root / "website" / "assets" / "release-translations.json").write_text("{broken", encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("release-translations.json" in p for p in problems), problems)


if __name__ == "__main__":
    unittest.main()