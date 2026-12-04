"""CI 辅助脚本的契约测试：重试判定与 lint 汇总不能靠肉眼。"""
from __future__ import annotations

import os
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CI = ROOT / "scripts" / "ci"


class GradleRetryTest(unittest.TestCase):
    def run_wrapper(self, script: str, env: dict[str, str] | None = None) -> subprocess.CompletedProcess[str]:
        with tempfile.NamedTemporaryFile("w", suffix=".sh", delete=False) as fh:
            fh.write(script)
            helper = Path(fh.name)
        helper.chmod(0o755)
        try:
            merged_env = dict(os.environ)
            merged_env.update(env or {})
            return subprocess.run(
                ["bash", str(CI / "gradle-retry.sh"), "bash", str(helper)],
                capture_output=True,
                text=True,
                timeout=120,
                env=merged_env,
            )
        finally:
            helper.unlink()

    def test_success_is_not_retried(self):
        result = self.run_wrapper("echo ok; exit 0")
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout.count("ok"), 1)

    def test_network_failure_is_retried_once(self):
        # 第一次报依赖下载失败，第二次成功：应当整体成功，且只重试一次
        with tempfile.TemporaryDirectory() as tmp:
            marker = Path(tmp) / "attempt"
            script = textwrap.dedent(
                f"""
                if [ -f "{marker}" ]; then echo ok; exit 0; fi
                touch "{marker}"
                echo "Could not GET 'https://repo.maven.apache.org/launcher.pom'. Read timed out"
                exit 1
                """
            )
            result = self.run_wrapper(
                script, env={"GRADLE_RETRY_NETWORK_BACKOFF": "0"}
            )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("第 1 次失败", result.stdout)

    def test_rate_limit_retries_with_backoff_until_success(self):
        # 429 是限流：默认要跨窗口退避并允许多次重试，这里用 0 秒退避验证次数与文案。
        with tempfile.TemporaryDirectory() as tmp:
            marker = Path(tmp) / "attempt"
            script = textwrap.dedent(
                f"""
                count=$(cat "{marker}" 2>/dev/null || echo 0)
                count=$((count + 1))
                echo "$count" > "{marker}"
                if [ "$count" -ge 3 ]; then echo ok; exit 0; fi
                echo '* What went wrong:'
                echo "   > Could not GET 'https://repo.maven.apache.org/junit.pom'. Received status code 429 from server: Too Many Requests"
                echo '* Try:'
                exit 1
                """
            )
            result = self.run_wrapper(
                script,
                env={
                    "GRADLE_RETRY_RATE_BACKOFF": "0 0 0",
                    "GRADLE_RETRY_RATE_ATTEMPTS": "4",
                },
            )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(result.stdout.count("ok"), 1)
        self.assertIn("Maven 限流(429)", result.stdout)
        self.assertIn("第 2 次失败", result.stdout)

    def test_rate_limit_gives_up_after_attempt_budget(self):
        script = textwrap.dedent(
            """
            echo "Could not GET 'https://repo.maven.apache.org/junit.pom'. Received status code 429 from server: Too Many Requests"
            exit 1
            """
        )
        result = self.run_wrapper(
            script,
            env={
                "GRADLE_RETRY_RATE_BACKOFF": "0 0",
                "GRADLE_RETRY_RATE_ATTEMPTS": "3",
            },
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("重试 3 次后仍无法下载依赖", result.stdout)

    def test_code_failure_fails_fast_without_retry(self):
        script = textwrap.dedent(
            """
            echo "e: file.kt:12: unresolved reference"
            echo "Tests FAILED"
            exit 1
            """
        )
        result = self.run_wrapper(script)
        self.assertEqual(result.returncode, 1)
        self.assertNotIn("重试一次", result.stdout)
        self.assertIn("Gradle 失败", result.stdout)

    def test_missing_dependency_and_plugin_are_not_transient(self):
        failures = (
            "> Could not resolve all files for configuration ':app:debugCompileClasspath'.\n"
            "   > Could not find example:missing:0.1.",
            "Plugin [id: 'example.missing', version: '0.1'] was not found in any of the following sources:",
        )
        for failure in failures:
            with self.subTest(failure=failure):
                result = self.run_wrapper(
                    f"cat <<'EOF'\n* What went wrong:\n{failure}\n* Try:\nEOF\nexit 12\n",
                    env={"GRADLE_RETRY_NETWORK_BACKOFF": "0"},
                )
                self.assertEqual(result.returncode, 12)
                self.assertEqual(result.stdout.count("* What went wrong:"), 1)
                self.assertNotIn("基础设施失败", result.stdout)

    def test_test_output_with_simulated_429_does_not_trigger_retry(self):
        result = self.run_wrapper(
            textwrap.dedent(
                """
                echo "MockWebServer responded with 429 Too Many Requests"
                echo '* What went wrong:'
                echo "Execution failed for task ':app:testGithubDebugUnitTest'."
                echo '> There were failing tests. See the report at: file:///test/index.html'
                echo '* Try:'
                exit 16
                """
            ),
            env={"GRADLE_RETRY_RATE_BACKOFF": "0 0 0"},
        )
        self.assertEqual(result.returncode, 16)
        self.assertEqual(result.stdout.count("MockWebServer"), 1)
        self.assertNotIn("基础设施失败", result.stdout)

    def test_parallel_compile_failure_wins_over_real_dependency_429(self):
        result = self.run_wrapper(
            textwrap.dedent(
                """
                echo 'e: file:///src/Broken.kt:12:11 Unresolved reference.'
                echo '* What went wrong:'
                echo "Execution failed for task ':app:compileGithubDebugKotlin'."
                echo '> Compilation error. See log for more details'
                echo '* Try:'
                echo '* What went wrong:'
                echo "> Could not GET 'https://repo.maven.apache.org/junit.pom'. Received status code 429 from server: Too Many Requests"
                echo '* Try:'
                exit 17
                """
            ),
            env={"GRADLE_RETRY_RATE_BACKOFF": "0 0 0"},
        )
        self.assertEqual(result.returncode, 17)
        self.assertEqual(result.stdout.count("Unresolved reference"), 1)
        self.assertNotIn("基础设施失败", result.stdout)

    def test_corrupted_sdk_component_install_is_infrastructure_not_code(self):
        # 实测 run 47131754709 / job 144343040005：AGP 配置期补装 NDK 时 CDN 返回截断包，
        # 构建以 InstallFailedException 收尾，PR 被判红，但代码完全没问题。
        # 这类失败必须按基础设施重试，并且要把留在 SDK 目录里的坏包清掉再重试。
        with tempfile.TemporaryDirectory() as tmp:
            marker = Path(tmp) / "attempt"
            sdk_root = Path(tmp) / "sdk"
            (sdk_root / "ndk" / "28.2.13676358").mkdir(parents=True)
            script = textwrap.dedent(
                f"""
                if [ -f "{marker}" ]; then echo ok; exit 0; fi
                touch "{marker}"
                echo "* What went wrong:"
                echo "> com.android.builder.sdk.InstallFailedException: Failed to install the following SDK components:"
                echo "      ndk;28.2.13676358 NDK (Side by side) 28.2.13676358"
                echo "* Try:"
                exit 1
                """
            )
            result = self.run_wrapper(
                script,
                env={"GRADLE_RETRY_NETWORK_BACKOFF": "0", "ANDROID_HOME": str(sdk_root)},
            )
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertIn("SDK/NDK 组件下载损坏", result.stdout)
            self.assertFalse(
                (sdk_root / "ndk" / "28.2.13676358").exists(),
                "损坏的组件目录必须在重试前清掉，否则重跑会继续读到同一个坏包",
            )


        result = self.run_wrapper(
            """
            echo 'Exception in thread "main" java.io.IOException: Server returned HTTP response code: 429 for URL: https://services.gradle.org/distributions/gradle.zip'
            exit 19
            """,
            env={"GRADLE_RETRY_RATE_BACKOFF": "0", "GRADLE_RETRY_RATE_ATTEMPTS": "2"},
        )
        self.assertEqual(result.returncode, 19)
        self.assertEqual(result.stdout.count("Exception in thread"), 2)
        self.assertIn("基础设施失败", result.stdout)


class LintSummaryTest(unittest.TestCase):
    def test_counts_by_severity_and_id(self):
        xml = textwrap.dedent(
            """<?xml version="1.0" encoding="UTF-8"?>
            <issues format="6" by="lint 9">
              <issue id="UnusedResources" severity="Warning">
                <location file="app/src/main/res/values/strings.xml" line="3"/>
              </issue>
              <issue id="UnusedResources" severity="Warning">
                <location file="app/src/main/res/values/strings.xml" line="9"/>
              </issue>
              <issue id="NewApi" severity="Error">
                <location file="app/src/main/java/A.kt" line="1"/>
              </issue>
            </issues>
            """
        )
        with tempfile.NamedTemporaryFile("w", suffix=".xml", delete=False) as fh:
            fh.write(xml)
            path = Path(fh.name)
        try:
            result = subprocess.run(
                ["python3", str(CI / "lint_summary.py"), str(path)],
                capture_output=True,
                text=True,
                timeout=60,
            )
        finally:
            path.unlink()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("总计 **3** 条", result.stdout)
        self.assertIn("Warning 2", result.stdout)
        self.assertIn("Error 1", result.stdout)
        self.assertIn("`UnusedResources` | 2", result.stdout)

    def test_missing_report_is_reported_not_crashed(self):
        result = subprocess.run(
            ["python3", str(CI / "lint_summary.py"), "/nonexistent/lint.xml"],
            capture_output=True,
            text=True,
            timeout=60,
        )
        self.assertEqual(result.returncode, 1)
        self.assertIn("读取失败", result.stdout)


class DependencyAuditTreeTest(unittest.TestCase):
    """解析树口径的契约：版本仲裁取 -> 后面的版本，project/占位符不能算依赖。"""

    def test_tree_parsing_resolves_versions_and_skips_non_modules(self):
        import importlib.util

        spec = importlib.util.spec_from_file_location(
            "dependency_audit", CI / "dependency_audit.py"
        )
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)

        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False) as fh:
            fh.write(
                textwrap.dedent(
                    """\
                    +--- project :ai
                    +--- androidx.core:core-ktx:1.13.1
                    |    +--- androidx.annotation:annotation:1.7.0 -> 1.9.1
                    |    \--- org.jetbrains.kotlin:kotlin-stdlib:2.1.0 (*)
                    \--- com.squareup.okhttp3:okhttp:4.12.0 FAILED
                    """
                )
            )
            path = Path(fh.name)
        try:
            deps = dict(module.load_tree(path))
        finally:
            path.unlink()

        self.assertEqual(deps["androidx.annotation:annotation"], "1.9.1")
        self.assertEqual(deps["androidx.core:core-ktx"], "1.13.1")
        self.assertEqual(deps["org.jetbrains.kotlin:kotlin-stdlib"], "2.1.0")
        self.assertNotIn("project:ai", deps)
        self.assertFalse(any(v.startswith("FAILED") for v in deps.values()))


class DestructiveMigrationGateTest(unittest.TestCase):
    def test_gate_rejects_destructive_fallback(self):
        source = (ROOT / "scripts" / "ci" / "check_db_schemas.py").read_text(encoding="utf-8")
        # 门禁自身必须有这条检查，否则"检查破坏性迁移配置"只是文档里的一句话
        self.assertIn("fallbackToDestructiveMigration", source)
        self.assertIn("step_gaps", source)


class RegressionEvidenceGateTest(unittest.TestCase):
    """RM-072：改生产代码必须带测试，或显式 [no-test] 豁免。"""

    @classmethod
    def setUpClass(cls):
        import importlib.util
        import sys

        spec = importlib.util.spec_from_file_location(
            "check_regression_evidence", CI / "check_regression_evidence.py"
        )
        module = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = module  # dataclass 需要能回查到所属模块
        spec.loader.exec_module(module)
        cls.gate = module

    def test_docs_and_ci_only_changes_are_not_applicable(self):
        verdict = self.gate.evaluate(["docs/OPTIMIZATION_PLAN.md", ".github/workflows/ci-fast.yml"])
        self.assertTrue(verdict.ok)
        self.assertIn("不适用", verdict.reason)

    def test_production_change_without_test_fails(self):
        verdict = self.gate.evaluate([
            "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatList.kt",
        ])
        self.assertFalse(verdict.ok)
        self.assertEqual(1, len(verdict.production))

    def test_production_change_with_unit_test_passes(self):
        verdict = self.gate.evaluate([
            "ai/src/main/java/me/rerere/ai/provider/Model.kt",
            "ai/src/test/java/me/rerere/ai/provider/ModelTest.kt",
        ])
        self.assertTrue(verdict.ok)

    def test_flavor_source_also_requires_test_evidence(self):
        """github/play 渠道源码同样进包，不能靠 src/main 之外的路径绕开门禁。"""
        verdict = self.gate.evaluate([
            "app/src/github/java/me/rerere/rikkahub/phoneuse/PhoneUseAccessibilityService.kt",
        ])
        self.assertFalse(verdict.ok)
        self.assertIn("PhoneUseAccessibilityService.kt", " ".join(verdict.production))

    def test_flavor_test_source_set_counts_as_evidence(self):
        verdict = self.gate.evaluate([
            "app/src/github/java/me/rerere/rikkahub/phoneuse/PhoneUseAccessibilityService.kt",
            "app/src/testGithub/java/me/rerere/rikkahub/phoneuse/PhoneUseServiceTest.kt",
        ])
        self.assertTrue(verdict.ok)

    def test_production_change_with_instrumented_test_passes(self):
        verdict = self.gate.evaluate([
            "app/src/main/java/me/rerere/rikkahub/service/ConversationSession.kt",
            "app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/LongChatEditDeleteBranchStressTest.kt",
        ])
        self.assertTrue(verdict.ok)

    def test_explicit_waiver_with_reason_passes(self):
        body = "[no-test] 只把 CI 重试次数从 3 调到 5，行为由 gradle-retry.sh 既有用例覆盖。"
        verdict = self.gate.evaluate([
            "app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt",
        ], body)
        self.assertTrue(verdict.ok)
        self.assertTrue(verdict.waiver)

    def test_short_or_empty_waiver_still_fails(self):
        for body in ("", "[no-test]", "[no-test] ok"):
            verdict = self.gate.evaluate([
                "app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt",
            ], body)
            self.assertFalse(verdict.ok, body)

    def test_resources_and_generated_builds_are_not_production(self):
        verdict = self.gate.evaluate([
            "app/src/main/res/values/strings.xml",
            "app/build/generated/R.java",
        ])
        self.assertTrue(verdict.ok)


if __name__ == "__main__":
    unittest.main()
