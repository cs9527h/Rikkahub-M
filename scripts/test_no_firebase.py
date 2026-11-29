"""RM-068 契约：仓库不得重新引入 Firebase / Crashlytics。

历史原因：仓库从不提交 `google-services.json`（`.gitignore` 明确忽略），CI 与 release 都
写入一个无效占位项目（`mate-preview-ci-invalid`）。结果是正式 APK 里 Crashlytics SDK 既
无法上报（无效 API Key），又常驻初始化与网络尝试。2026-11-29 已移除插件、BOM 与依赖；
本测试防止它们被无意加回。
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parent.parent
WORKFLOWS = sorted((ROOT / ".github/workflows").glob("*.yml"))
GRADLE_FILES = [
    ROOT / "build.gradle.kts",
    ROOT / "app/build.gradle.kts",
    ROOT / "gradle/libs.versions.toml",
]
FORBIDDEN = ("firebase", "google-services", "googleServices", "crashlytics")

# Kotlin 源码里同样不允许出现 Firebase 符号。2026-11-29 首次校验只覆盖 Gradle 与 workflow，
# 漏掉 `di/AppModule.kt` 里的 `Firebase.crashlytics` 注入，CI 编译才发现，故补这一层。
SOURCE_ROOTS = [ROOT / "app/src", ROOT / "ai/src", ROOT / "common/src", ROOT / "mediagen/src"]
KOTLIN_FORBIDDEN = ("com.google.firebase", "Firebase.crashlytics", "firebaseCrashlytics")


class NoFirebaseTest(unittest.TestCase):
    def test_gradle_has_no_firebase_plugin_or_dependency(self):
        for path in GRADLE_FILES:
            text = path.read_text(encoding="utf-8").lower()
            for needle in FORBIDDEN:
                self.assertNotIn(
                    needle,
                    text,
                    f"{path.relative_to(ROOT)} still references {needle}",
                )

    def test_workflows_do_not_generate_google_services_placeholder(self):
        for path in WORKFLOWS:
            text = path.read_text(encoding="utf-8")
            self.assertNotIn("google-services.json", text, path.name)
            self.assertNotIn("google-services", text.lower(), path.name)

    def test_kotlin_sources_have_no_firebase_symbols(self):
        offenders = []
        for root in SOURCE_ROOTS:
            if not root.exists():
                continue
            for path in root.rglob("*.kt"):
                text = path.read_text(encoding="utf-8", errors="ignore")
                for needle in KOTLIN_FORBIDDEN:
                    if needle in text:
                        offenders.append(f"{path.relative_to(ROOT)}: {needle}")
        self.assertEqual([], offenders, "Kotlin sources still import Firebase:\n" + "\n".join(offenders))

    def test_repo_never_commits_google_services_json(self):
        committed = list(ROOT.rglob("google-services.json"))
        # 只允许构建目录里的历史残留，源码树里不得出现
        source_tree = [p for p in committed if "build" not in p.parts and ".git" not in p.parts]
        self.assertEqual([], source_tree)
        ignore = (ROOT / "app/.gitignore").read_text(encoding="utf-8")
        self.assertIn("google-services.json", ignore)


if __name__ == "__main__":
    unittest.main()
