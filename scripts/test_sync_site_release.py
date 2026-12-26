"""官网自动同步（scripts/sync_site_release.py）的回归测试。"""
from __future__ import annotations

from pathlib import Path
import re
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))

import check_site_consistency as site_gate  # noqa: E402
import sync_site_release as sync  # noqa: E402

EXPECTED_VERSIONS = ("4.0.2", "4.0.1", "4.0.0", "3.6.1", "3.6.0", "3.5.2", "3.5.1", "3.5.0", "3.4.0", "3.3.0")


def fake_release(version="4.0.1", date="2026-12-25", size=20123456) -> dict:
    apk = f"RikkaM-{version}.apk"
    return {
        "tag_name": f"v{version}",
        "published_at": f"{date}T08:00:00Z",
        "target_commitish": "abcdef1234567890",
        "body": "RikkaM 正式版。\n\n### 新增\n\n- 发布正文要点一\n- 发布正文要点二\n",
        "_apk": apk,
        "_apk_size": size,
        "_apk_url": f"https://github.com/cs9527h/RikkaM/releases/download/v{version}/{apk}",
    }


def make_fixture(tmp: str, version="4.0.1", version_code=118, updates_entry=None, strip_current=True) -> Path:
    root = Path(tmp)
    shutil.copy(ROOT / "README.md", root / "README.md")
    shutil.copytree(ROOT / "website", root / "website")
    shutil.copytree(ROOT / "docs" / "releases", root / "docs" / "releases")
    if strip_current:
        # 仓库官网已经是当前正式版；多数用例模拟“发布新版本”的同步，先移除该版本的
        # 时间线条目，避免被 sync_timeline 的幂等守卫当成已同步。
        pattern = re.compile(
            r'<article class="release[^"]*">(?:(?!</article>).)*?'
            r'<span class="version-tag">v' + re.escape(version) + r'</span>.*?</article>\s*',
            re.S,
        )
        for page in ("website/index.html", "website/en/index.html"):
            target = root / page
            target.write_text(pattern.sub("", target.read_text(encoding="utf-8"), count=1), encoding="utf-8")
    (root / "docs" / "releases" / f"{version}.md").unlink(missing_ok=True)
    (root / "app" / "src" / "main" / "assets").mkdir(parents=True)
    gradle = (ROOT / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    gradle = re.sub(r"versionCode = \d+", f"versionCode = {version_code}", gradle, count=1)
    gradle = re.sub(r'versionName = "[^"]+"', f'versionName = "{version}"', gradle, count=1)
    (root / "app" / "build.gradle.kts").write_text(gradle, encoding="utf-8")
    if updates_entry is None:
        (root / "app" / "src" / "main" / "assets" / "updates.json").write_text('{"releases": []}', encoding="utf-8")
    else:
        import json
        (root / "app" / "src" / "main" / "assets" / "updates.json").write_text(
            json.dumps({"releases": [updates_entry]}, ensure_ascii=False), encoding="utf-8"
        )
    (root / ".github" / "workflows").mkdir(parents=True)
    for name in ("pages.yml", "sync-readme.yml"):
        shutil.copy(ROOT / ".github" / "workflows" / name, root / ".github" / "workflows" / name)
    (root / "scripts" / "ci").mkdir(parents=True)
    for name in ("sync_readme_release.py", "sync_site_release.py", "check_site_consistency.py"):
        shutil.copy(ROOT / "scripts" / name, root / "scripts" / name)
    shutil.copy(
        ROOT / "scripts" / "ci" / "check_workflow_permissions.py",
        root / "scripts" / "ci" / "check_workflow_permissions.py",
    )
    return root


def update_readme_fixture(root: Path, release: dict, sha: str) -> None:
    text = (root / "README.md").read_text(encoding="utf-8")
    version = release["tag_name"].lstrip("v")
    published = release["published_at"][:10]
    size_mb = f"{release['_apk_size'] / (1024 * 1024):.1f} MB"
    text = re.sub(r"最新正式版：v\d+\.\d+\.\d+", f"最新正式版：v{version}", text, count=1)
    text = re.sub(r"（\d{4}-\d{2}-\d{2}，commit", f"（{published}，commit", text, count=1)
    text = re.sub(r"RikkaM-\d+\.\d+\.\d+\.apk", release["_apk"], text)
    text = re.sub(r"releases/download/v\d+\.\d+\.\d+/", f"releases/download/v{version}/", text)
    text = re.sub(r"· \d+\.\d+ MB ·", f"· {size_mb} ·", text)
    text = re.sub(r"(?m)^> SHA-256：`[0-9a-f]{64}`", f"> SHA-256：`{sha}`", text, count=1)
    (root / "README.md").write_text(text, encoding="utf-8")


class SyncSiteTest(unittest.TestCase):
    def test_markdown_bullets_strips_markup_and_dedupes(self):
        items = sync.markdown_bullets("### 新增\n\n- **品牌**统一 `RikkaM`\n- 条目二\n- **品牌**统一 `RikkaM`\n- 条目三\n- 条目四\n- 条目五\n", limit=4)
        self.assertEqual(items[:3], ["品牌统一 RikkaM", "条目二", "条目三"])
        self.assertEqual(len(items), 4)

    def test_strip_summary_prefix_handles_full_and_ascii_colon(self):
        self.assertEqual(sync.strip_summary_prefix("4.0.1：摘要内容", "4.0.1"), "摘要内容")
        self.assertEqual(sync.strip_summary_prefix("4.0.1: summary", "4.0.1"), "summary")
        self.assertEqual(sync.strip_summary_prefix("没有前缀", "4.0.1"), "没有前缀")

    def test_sync_updates_every_dynamic_field_and_timeline(self):
        with tempfile.TemporaryDirectory() as tmp:
            release = fake_release()
            sha = "a" * 64
            root = make_fixture(tmp, updates_entry={
                "version": "4.0.1",
                "summary": "4.0.1：自动化同步测试摘要。",
                "body": "### 新增\n\n- 要点甲\n- 要点乙\n- 要点丙\n",
            })
            changed = sync.sync_site(root, release, sha)
            self.assertEqual(changed, ["website/index.html", "website/en/index.html"])
            zh = (root / "website" / "index.html").read_text(encoding="utf-8")
            en = (root / "website" / "en" / "index.html").read_text(encoding="utf-8")
            for page in (zh, en):
                self.assertIn('"softwareVersion": "4.0.1"', page)
                self.assertIn('"datePublished": "2026-12-25"', page)
                self.assertIn("https://github.com/cs9527h/RikkaM/releases/download/v4.0.1/RikkaM-4.0.1.apk", page)
                self.assertIn("RikkaM-4.0.1.apk", page)
                self.assertIn("19.2 MB", page)
                self.assertIn("20,123,456", page)
                self.assertIn("118", page)
                self.assertNotIn('<span data-sync="vversion">v4.0.0</span>', page)
            self.assertIn("自动化同步测试摘要。", zh)
            self.assertIn("要点甲", zh)
            self.assertNotIn("4.0.1：自动化同步测试摘要", zh)
            self.assertIn("UX-focused update fixing blank function plots and normal_cdf arguments", en)
            self.assertIn("Compact single-row sliders with advanced-parameter folding", en)
            # 新条目置顶并带 latest 标记，旧最新条目退休，时间线保持 8 条上限。
            # 期望集合从 fixture 当前时间线动态推导，不写死易随正式版发布漂移的旧版本号。
            self.assertEqual(zh.count('class="release release-latest reveal"'), 1)
            self.assertIn('<span class="version-tag">v4.0.1</span>', zh)
            self.assertIn("最新正式版", zh)
            initial = re.findall(r'<span class="version-tag">v(\d+\.\d+\.\d+)</span>', zh)
            expected = (["4.0.1"] + [v for v in initial if v != "4.0.1"])[:8]
            dropped = [v for v in initial if v not in expected]
            self.assertEqual(len(expected), 8)
            self.assertIn("4.0.1", expected)
            for page in (zh, en):
                for version in expected:
                    self.assertIn(f"v{version}", page)
                for version in dropped:
                    self.assertNotIn(f"v{version}", page)
                self.assertEqual(page.count('class="version-tag"'), 8)
            self.assertEqual(zh.count("badge-latest"), 1)

    def test_sync_uses_english_translation_override(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            import json
            trans_path = root / "website" / "assets" / "release-translations.json"
            data = json.loads(trans_path.read_text(encoding="utf-8"))
            data["4.0.1"] = {
                "summary": "Automated sync release summary.",
                "highlights": ["English highlight one.", "English highlight two."],
            }
            trans_path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
            sync.sync_site(root, fake_release(), "b" * 64)
            en = (root / "website" / "en" / "index.html").read_text(encoding="utf-8")
            zh = (root / "website" / "index.html").read_text(encoding="utf-8")
            self.assertIn("Automated sync release summary.", en)
            self.assertIn("English highlight one.", en)
            self.assertIn("发布正文要点一", zh)
            self.assertNotIn("English highlight one.", zh)

    def test_sync_falls_back_to_release_notes_markdown_for_chinese_bullets(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            (root / "docs" / "releases" / "4.0.1.md").write_text(
                "# RikkaM 4.0.1\n\n## 本版内容\n\n- **正式说明要点**：来自 docs/releases\n- 第二条\n",
                encoding="utf-8",
            )
            sync.sync_site(root, fake_release(), "c" * 64)
            zh = (root / "website" / "index.html").read_text(encoding="utf-8")
            self.assertIn("正式说明要点：来自 docs/releases", zh)
            self.assertNotIn("发布正文要点一", zh)

    def test_sync_falls_back_to_release_body_bullets(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            sync.sync_site(root, fake_release(), "d" * 64)
            zh = (root / "website" / "index.html").read_text(encoding="utf-8")
            self.assertIn("发布正文要点一", zh)

    def test_second_run_is_idempotent(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            release = fake_release()
            self.assertEqual(len(sync.sync_site(root, release, "e" * 64)), 2)
            zh_before = (root / "website" / "index.html").read_text(encoding="utf-8")
            en_before = (root / "website" / "en" / "index.html").read_text(encoding="utf-8")
            self.assertEqual(sync.sync_site(root, release, "e" * 64), [])
            self.assertEqual((root / "website" / "index.html").read_text(encoding="utf-8"), zh_before)
            self.assertEqual((root / "website" / "en" / "index.html").read_text(encoding="utf-8"), en_before)

    def test_current_release_is_noop_on_repository(self):
        import json
        updates = json.loads((ROOT / "app" / "src" / "main" / "assets" / "updates.json").read_text(encoding="utf-8"))
        block = site_gate.parse_release_block(ROOT)
        current_version = block["version"]
        current_entry = next(entry for entry in updates["releases"] if entry.get("version") == current_version)
        html = (ROOT / "website" / "index.html").read_text(encoding="utf-8")
        size_bytes = re.search(r'data-sync="size_bytes">([\d,]+)<', html)
        version_code = re.search(r'data-sync="version_code">(\d+)<', html)
        self.assertIsNotNone(size_bytes)
        self.assertIsNotNone(version_code)
        release = {
            "tag_name": f"v{current_version}",
            "published_at": f"{block['date']}T08:00:00Z",
            "body": "",
            "_apk": block["apk_name"],
            "_apk_size": int(size_bytes.group(1).replace(",", "")),
            "_apk_url": block["apk_url"],
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(
                tmp,
                version=current_version,
                version_code=int(version_code.group(1)),
                updates_entry=current_entry,
                strip_current=False,
            )
            zh_before = (root / "website" / "index.html").read_text(encoding="utf-8")
            current_sha = site_gate.parse_release_block(root)["sha256"]
            self.assertEqual(sync.sync_site(root, release, current_sha), [])
            self.assertEqual((root / "website" / "index.html").read_text(encoding="utf-8"), zh_before)

    def test_synced_site_passes_consistency_gate(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            release = fake_release()
            sha = "f" * 64
            (root / "docs" / "releases" / "4.0.1.md").write_text(
                "# RikkaM 4.0.1\n\n- 测试发布说明\n", encoding="utf-8"
            )
            sync.sync_site(root, release, sha)
            # 同步工作流里 README 由 sync_readme_release.py 一起更新
            update_readme_fixture(root, release, sha)
            self.assertEqual(site_gate.check_site(root), [])

    def test_rejects_gradle_version_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp, version="4.0.1")
            gradle = root / "app" / "build.gradle.kts"
            gradle.write_text(gradle.read_text(encoding="utf-8").replace('versionName = "4.0.1"', 'versionName = "3.6.1"'), encoding="utf-8")
            with self.assertRaises(ValueError):
                sync.sync_site(root, fake_release(), "1" * 64)

    def test_rejects_missing_marker(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            page = root / "website" / "index.html"
            page.write_text(page.read_text(encoding="utf-8").replace('data-sync-href="apk_url"', 'data-old="apk_url"'), encoding="utf-8")
            with self.assertRaises(ValueError):
                sync.sync_site(root, fake_release(), "2" * 64)

    def test_cli_without_token_preserves_site(self):
        import os
        env = {k: v for k, v in os.environ.items() if k not in ("GH_TOKEN", "GITHUB_TOKEN")}
        import subprocess
        result = subprocess.run(
            [sys.executable, "scripts/sync_site_release.py"],
            cwd=ROOT, env=env, capture_output=True, text=True, check=False,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("保留官网现有内容", result.stdout)

    def test_release_translations_cover_current_changelog_versions(self):
        import json
        translations = json.loads((ROOT / "website" / "assets" / "release-translations.json").read_text(encoding="utf-8"))
        for version in EXPECTED_VERSIONS:
            self.assertIn(version, translations)
            self.assertTrue(translations[version]["summary"].strip())
            self.assertGreaterEqual(len(translations[version]["highlights"]), 1)


if __name__ == "__main__":
    unittest.main()