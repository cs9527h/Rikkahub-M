#!/usr/bin/env python3
"""Summarize one device's AndroidX StartupBenchmarks TTID runs, without pooling."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import re
import statistics

SUITE = "me.rerere.baselineprofile.StartupBenchmarks"
METRIC = "timeToInitialDisplayMs"
MIN_SAMPLES = 10
MODES = {
    "startupCompilationNone": "None",
    "startupCompilationBaselineProfiles": "Partial(BaselineProfileMode.Require)",
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def text_field(obj, key):
    value = obj.get(key)
    require(isinstance(value, str) and bool(value.strip()), f"missing {key}")
    return value


def positive_int(value):
    return type(value) is int and value > 0


def load(path):
    content = path.read_bytes()
    return json.loads(content), hashlib.sha256(content).hexdigest()


def report(data, apk, kind, git_sha, source):
    context = data["context"]
    build = context["build"]
    model = text_field(build, "model")
    device = text_field(build, "device")
    fingerprint = text_field(build, "fingerprint")
    sdk = build["version"]["sdk"]
    require(positive_int(sdk), "invalid Android SDK")
    tags = f"{model} {device} {fingerprint}".lower()
    emulator_markers = r"android sdk built for|sdk_(?:gphone|phone)|\bemu64|\bgoldfish\b|\branchu\b|\bemulator\b"
    require(
        kind != "physical" or not re.search(emulator_markers, tags),
        "artifact has emulator Build markers; use --device-kind emulator",
    )

    require(re.fullmatch(r"[0-9a-f]{40}", git_sha), "expected complete Git commit SHA")
    require(bool(source.strip()), "missing source reference")
    variant = text_field(apk, "variantName")
    require(variant.lower().endswith("benchmarkrelease"), "metadata must be for target benchmarkRelease APK")
    package = text_field(apk, "applicationId")
    require(package == "com.rikkahub.mate", "metadata must be for the RM app, not the instrumentation APK")
    versions = set()
    for entry in apk["elements"]:
        code = entry["versionCode"]
        require(positive_int(code), "invalid APK versionCode")
        versions.add((text_field(entry, "versionName"), code))
    require(len(versions) == 1, "expected one consistent APK version")
    version_name, version_code = versions.pop()

    modes = {}
    for bench in data["benchmarks"]:
        name = bench["name"]
        if bench["className"] != SUITE or name not in MODES:
            continue
        require(name not in modes, f"duplicate {name}; use a single device/run artifact")
        samples = bench["metrics"][METRIC]["runs"]
        count = bench["repeatIterations"]
        require(
            isinstance(samples, list) and positive_int(count) and len(samples) == count,
            f"{name}: {METRIC} sample count does not match repeatIterations",
        )
        require(
            all(type(value) in (int, float) and math.isfinite(value) and value > 0 for value in samples),
            f"{name}: invalid {METRIC} raw sample",
        )
        ordered = sorted(samples)
        modes[name] = {
            "compilationMode": MODES[name],
            "sampleCount": count,
            "runsMs": samples,
            "p50Ms": statistics.median(ordered),
            "p95Ms": ordered[math.ceil(0.95 * count) - 1],
        }
    require(set(modes) == set(MODES), "missing StartupBenchmarks compilation mode")
    enough = all(mode["sampleCount"] >= MIN_SAMPLES for mode in modes.values())
    purpose = (
        "emulator-trend-only" if kind == "emulator"
        else "physical-sample-set" if enough
        else "physical-insufficient-samples"
    )
    runtime_mode = context.get("compilationMode")
    require(runtime_mode is None or isinstance(runtime_mode, str), "invalid runtime compilation mode")
    return {
        "source": source,
        "gitSha": git_sha,
        "device": {"kind": kind, "model": model, "device": device, "fingerprint": fingerprint, "androidSdk": sdk},
        "app": {"applicationId": package, "variant": variant, "versionName": version_name, "versionCode": version_code},
        "runtimeCompilationMode": runtime_mode,
        "startupMode": "COLD",
        "metric": METRIC,
        "purpose": purpose,
        "minimumSamplesPerMode": MIN_SAMPLES,
        "hasMinimumSamplesPerMode": enough,
        "percentileMethod": {"p50": "median", "p95": "nearest-rank"},
        "benchmarks": modes,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("benchmark_data", type=Path)
    parser.add_argument("--apk-metadata", type=Path, required=True, help="target app's Gradle output-metadata.json")
    parser.add_argument("--device-kind", choices=("physical", "emulator"), required=True)
    parser.add_argument("--git-sha", required=True, help="tested commit (not the report generator's commit)")
    parser.add_argument("--source", required=True, help="run/artifact link or local collection record")
    args = parser.parse_args()
    try:
        data, artifact_hash = load(args.benchmark_data)
        apk, apk_metadata_hash = load(args.apk_metadata)
        result = report(data, apk, args.device_kind, args.git_sha, args.source)
    except (OSError, AttributeError, KeyError, TypeError, ValueError, OverflowError) as error:
        parser.error(f"invalid startup evidence: {error}")
    result.update(benchmarkDataSha256=artifact_hash, apkMetadataSha256=apk_metadata_hash)
    print(json.dumps(result, ensure_ascii=False, sort_keys=True, indent=2, allow_nan=False))


if __name__ == "__main__":
    main()
