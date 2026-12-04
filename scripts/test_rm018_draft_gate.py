"""Keep the RM-018 draft gate actually executing and actually strict.

The gate sat at `skipped` for weeks because its job `if:` only matched two
hard-coded head branches. These checks fail when the workflow drifts back into
"only runs on one branch", when a draft-relevant path stops triggering it, or
when the required case list stops matching the instrumented test sources.
"""

import re
from pathlib import Path
import unittest

import yaml

ROOT = Path(__file__).resolve().parent.parent
WORKFLOW = ROOT / ".github/workflows/rm018-draft-switch-while-generating.yml"

DRAFT_TEST_SOURCES = {
    "me.rerere.rikkahub.ui.pages.chat.ChatDraftSwitchWhileGeneratingTest":
        ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/ChatDraftSwitchWhileGeneratingTest.kt",
    "me.rerere.rikkahub.ui.pages.chat.ChatDraftStopLifecycleTest":
        ROOT / "app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/ChatDraftStopLifecycleTest.kt",
    "me.rerere.rikkahub.data.chat.ChatDraftPersistenceTest":
        ROOT / "app/src/androidTest/java/me/rerere/rikkahub/data/chat/ChatDraftPersistenceTest.kt",
}

# Every RM-018 promise needs a trigger, otherwise a change can land unjudged.
REQUIRED_PATHS = (
    ".github/workflows/rm018-draft-switch-while-generating.yml",
    "app/src/main/java/me/rerere/rikkahub/data/chat/**",
    "app/src/main/java/me/rerere/rikkahub/ui/hooks/ChatComposerDraft.kt",
    "app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInput.kt",
    "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatPage.kt",
)


def load_workflow() -> dict:
    return yaml.safe_load(WORKFLOW.read_text(encoding="utf-8"))


def trigger_paths(workflow: dict) -> list[str]:
    # `on` is parsed as True by YAML 1.1 loaders; keep both spellings working.
    triggers = workflow.get("on", workflow.get(True))
    return list(triggers["pull_request"]["paths"])


def job(workflow: dict) -> dict:
    jobs = workflow["jobs"]
    assert len(jobs) == 1, jobs.keys()
    return next(iter(jobs.values()))


def run_steps(workflow: dict) -> list[str]:
    """Shell bodies: plain `run:` steps plus the emulator action's `with.script`."""
    bodies = []
    for step in job(workflow)["steps"]:
        if "run" in step:
            bodies.append(step["run"])
        script = step.get("with", {}).get("script")
        if script:
            bodies.append(script)
    return bodies


def required_specs(workflow: dict) -> list[str]:
    for script in run_steps(workflow):
        if "verify_android_test_results.py" not in script:
            continue
        return re.findall(r'"(me\.rerere\.[^"#]+#[A-Za-z0-9_]+)"', script)
    raise AssertionError("no verify_android_test_results.py step")


def collect_methods(path: Path) -> list[str]:
    return re.findall(r"@Test\s+fun\s+([A-Za-z0-9_]+)\s*\(", path.read_text(encoding="utf-8"))


class Rm018DraftGateTest(unittest.TestCase):
    def test_gate_is_not_limited_to_one_head_branch(self):
        condition = job(load_workflow()).get("if", "")
        self.assertNotIn("head_ref", condition)
        self.assertIn("github.event_name == 'pull_request'", condition)
        # 同仓库 PR 都要跑到；fork 的 PR 没有写权限，跳过是预期行为。
        self.assertIn("github.event.pull_request.head.repo.full_name == github.repository", condition)

    def test_draft_paths_trigger_the_gate(self):
        paths = trigger_paths(load_workflow())
        for required in REQUIRED_PATHS:
            self.assertIn(required, paths)

    def test_all_three_draft_classes_run_together(self):
        workflow = load_workflow()
        env = job(workflow)["env"]
        classes = env["DRAFT_TEST_CLASSES"].split(",")
        self.assertEqual(sorted(classes), sorted(DRAFT_TEST_SOURCES))
        # 逗号后带空格会让 AndroidJUnitRunner 收到「  me.xxx」这样的类名。
        for name in classes:
            self.assertEqual(name, name.strip())
        runner_steps = " ".join(run_steps(workflow))
        self.assertIn("android.testInstrumentationRunnerArguments.class=$DRAFT_TEST_CLASSES", runner_steps)

    def test_required_cases_match_the_test_sources(self):
        workflow = load_workflow()
        specs = required_specs(workflow)
        self.assertTrue(specs, "required case list is empty")

        expected = {
            f"{class_name}#{method}"
            for class_name, source in DRAFT_TEST_SOURCES.items()
            for method in collect_methods(source)
        }
        self.assertEqual(set(specs), expected)
        self.assertEqual(len(specs), len(set(specs)))

        configured = set(job(workflow)["env"]["DRAFT_TEST_CLASSES"].split(","))
        for spec in specs:
            self.assertIn(spec.split("#", 1)[0], configured)

    def test_gate_does_not_accept_skipped_evidence(self):
        script = next(s for s in run_steps(load_workflow()) if "verify_android_test_results.py" in s)
        # 只允许门禁脚本自己判定 skipped/failure；这里不接受「忽略结果」的写法。
        self.assertNotIn("|| true", script)
        self.assertNotIn("continue-on-error", script)
        self.assertIn("scripts/ci/verify_android_test_results.py", script)


if __name__ == "__main__":
    unittest.main()
