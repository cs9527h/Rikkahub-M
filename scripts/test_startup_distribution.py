"""Synthetic cases exercise reporting, not the application's performance."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parent / "perf/startup_distribution.py"
SUITE = "me.rerere.baselineprofile.StartupBenchmarks"
NONE = "startupCompilationNone"
PROFILE = "startupCompilationBaselineProfiles"


class StartupDistributionTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.data_path = Path(temp.name) / "test-benchmarkData.json"
        self.apk_path = Path(temp.name) / "output-metadata.json"
        self.data = {
            "context": {"build": {
                "device": "fixture",
                "model": "Fixture phone",
                "fingerprint": "fixture/hardware/device:15/test",
                "version": {"sdk": 35},
            }, "compilationMode": "run-from-apk"},
            "benchmarks": [
                self.bench(NONE, [25, 11, 12, 14, 15, 13, 16, 18, 17, 19]),
                self.bench(PROFILE, list(range(101, 111))),
            ],
        }
        self.apk = {
            "applicationId": "com.rikkahub.mate",
            "variantName": "githubBenchmarkRelease",
            "elements": [{"versionName": "0.0.1-fixture", "versionCode": 2}],
        }

    def bench(self, name, runs):
        return {
            "name": name, "className": SUITE, "repeatIterations": len(runs),
            "metrics": {"timeToInitialDisplayMs": {"median": 999, "runs": runs}},
        }

    def run_report(self, kind="physical"):
        self.data_path.write_text(json.dumps(self.data))
        self.apk_path.write_text(json.dumps(self.apk))
        return subprocess.run(
            [sys.executable, str(SCRIPT), str(self.data_path), "--apk-metadata", str(self.apk_path),
             "--device-kind", kind, "--git-sha", "a" * 40, "--source", "synthetic fixture"],
            text=True, capture_output=True,
        )

    def test_raw_runs_not_saved_median_modes_never_pooled(self):
        process = self.run_report()
        self.assertEqual(process.returncode, 0, process.stderr)
        result = json.loads(process.stdout)
        self.assertEqual(result["purpose"], "physical-sample-set")
        self.assertEqual(result["app"]["versionCode"], 2)
        self.assertEqual(result["device"]["androidSdk"], 35)
        self.assertEqual(len(result["benchmarkDataSha256"]), 64)
        self.assertEqual(result["benchmarks"][NONE]["p50Ms"], 15.5)
        self.assertEqual(result["benchmarks"][NONE]["p95Ms"], 25)
        self.assertEqual(result["benchmarks"][PROFILE]["p50Ms"], 105.5)
        self.assertEqual(result["benchmarks"][PROFILE]["sampleCount"], 10)

    def test_twenty_samples_use_nearest_rank_not_max(self):
        self.data["benchmarks"][0] = self.bench(NONE, list(range(1, 21)))
        result = json.loads(self.run_report().stdout)
        self.assertEqual(result["benchmarks"][NONE]["p95Ms"], 19)

    def test_emulator_cannot_be_relabelled_physical(self):
        self.data["context"]["build"]["model"] = "Android SDK built for x86_64"
        physical = self.run_report()
        self.assertNotEqual(physical.returncode, 0)
        self.assertIn("emulator Build markers", physical.stderr)
        result = json.loads(self.run_report("emulator").stdout)
        self.assertEqual(result["purpose"], "emulator-trend-only")
        self.assertTrue(result["hasMinimumSamplesPerMode"])

    def test_one_sample_explicitly_insufficient(self):
        self.data["benchmarks"][0] = self.bench(NONE, [100])
        result = json.loads(self.run_report().stdout)
        self.assertEqual(result["purpose"], "physical-insufficient-samples")
        self.assertFalse(result["hasMinimumSamplesPerMode"])

    def test_missing_duplicate_or_truncated_run_has_no_output(self):
        none, profile = self.data["benchmarks"]
        for benches, reason in [
            ([none], "missing"),
            ([none, profile, none], "duplicate"),
            ([dict(none, repeatIterations=11), profile], "sample count"),
            ([self.bench(NONE, [True]), profile], "invalid"),
        ]:
            with self.subTest(reason=reason):
                self.data["benchmarks"] = benches
                result = self.run_report()
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(reason, result.stderr)
                self.assertFalse(result.stdout)

    def test_wrong_apk_metadata_cannot_supply_app_version(self):
        self.apk["applicationId"] = "me.rerere.baselineprofile"
        result = self.run_report()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("not the instrumentation APK", result.stderr)


if __name__ == "__main__":
    unittest.main()
