"""Keep the RM-021 accessibility gate honest: one class per Gradle invocation.

AGP only forwards the first class name of a comma-separated
`-Pandroid.testInstrumentationRunnerArguments.class` list to
AndroidJUnitRunner, so a "two classes in one property" gate silently runs one
class and the evidence step fails with "required class not executed". These
checks fail if the workflow drifts back to that shape, or if the class list and
the instrumented test sources stop matching.
"""

import re
from pathlib import Path
import unittest

import yaml

ROOT = Path(__file__).resolve().parent.parent
WORKFLOW = ROOT / ".github/workflows/rm021-accessibility.yml"
RUNNER = ROOT / "scripts/ci/run-rm021-accessibility.sh"

TEST_SOURCES = {
    "me.rerere.rikkahub.ui.a11y.LargeFontAccessibilityTest":
        ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/a11y/LargeFontAccessibilityTest.kt",
    "me.rerere.rikkahub.ui.a11y.LargeFontPageCoverageTest":
        ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/a11y/LargeFontPageCoverageTest.kt",
    # RM-014：用量面板在 320dp + 200% 字号下的真实排版（结论不被挤掉、指标不重叠）
    "me.rerere.rikkahub.ui.a11y.MessageUsagePanelLayoutTest":
        ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/a11y/MessageUsagePanelLayoutTest.kt",
}


def workflow() -> dict:
    return yaml.safe_load(WORKFLOW.read_text(encoding="utf-8"))


def job() -> dict:
    jobs = workflow()["jobs"]
    assert len(jobs) == 1, jobs.keys()
    return next(iter(jobs.values()))


def script_bodies() -> list[str]:
    bodies = []
    for step in job()["steps"]:
        if "run" in step:
            bodies.append(step["run"])
        value = step.get("with", {}).get("script")
        if value:
            bodies.append(value)
    return bodies


class Rm021AccessibilityGateTest(unittest.TestCase):
    def test_each_class_runs_in_its_own_gradle_invocation(self):
        bodies = " ".join(script_bodies())
        # 整串类名（含逗号）塞给 -P 会让 runner 只跑第一个类。
        self.assertNotRegex(bodies, r"class=\$?\{?A11Y_TEST_CLASSES")
        emulator_script = next(
            step["with"]["script"]
            for step in job()["steps"]
            if step.get("with", {}).get("script")
        )
        self.assertIn("scripts/ci/run-rm021-accessibility.sh", emulator_script)

    def test_runner_loops_over_the_classes_one_by_one(self):
        text = RUNNER.read_text(encoding="utf-8")
        self.assertIn("for class_name in", text)
        self.assertIn('"-Pandroid.testInstrumentationRunnerArguments.class=$class_name"', text)
        self.assertIn("A11Y_TEST_CLASSES", text)
        # 结果必须先归档再跑下一个类，否则后一次 Gradle 调用会重写 outputs。
        self.assertIn("cp -a", text)

    def test_class_list_matches_the_test_sources(self):
        classes = job()["env"]["A11Y_TEST_CLASSES"].split(",")
        for index, name in enumerate(classes):
            self.assertEqual(name, name.strip(), f"第 {index + 1} 个类名带了空白")
        self.assertEqual(sorted(classes), sorted(TEST_SOURCES))
        for class_name, source in TEST_SOURCES.items():
            self.assertTrue(source.is_file(), f"缺少用例源码：{source}")
            self.assertIn(f"@RunWith(AndroidJUnit4::class)", source.read_text(encoding="utf-8"))
            self.assertIn(f"class {class_name.rsplit('.', 1)[1]}", source.read_text(encoding="utf-8"))

    def test_evidence_step_judges_the_archived_results(self):
        step = next(
            body for body in script_bodies() if "verify_android_test_results.py" in body
        )
        self.assertIn("rm021-evidence/androidTest-results", step)
        for class_name in TEST_SOURCES:
            self.assertIn(f'"{class_name}"', step)
        self.assertNotIn("|| true", step)


if __name__ == "__main__":
    unittest.main()
