#!/usr/bin/env python3
"""Require completed Android instrumentation cases in Gradle's JUnit XML."""

import argparse
import sys
from pathlib import Path
from xml.etree import ElementTree


def verify(results: Path, required: list[str]) -> list[str]:
    reports = sorted(results.rglob("TEST-*.xml"))
    if not reports:
        raise ValueError(f"no JUnit XML reports under {results}")

    observed = {spec: [] for spec in required}
    for report in reports:
        try:
            tree = ElementTree.parse(report)
        except (ElementTree.ParseError, OSError) as error:
            raise ValueError(f"cannot read {report}: {error}") from error
        for case in tree.iter("testcase"):
            class_name, case_name = case.get("classname"), case.get("name")
            if not class_name or not case_name:
                continue
            key = f"{class_name}#{case_name}"
            outcomes = {"failure", "error", "skipped"}.intersection(child.tag for child in case)
            status = case.get("status")
            if status and status not in {"run", "passed", "success"}:
                outcomes.add(status)
            for spec in (class_name, key):
                if spec in observed:
                    observed[spec].append((key, report, outcomes))

    passes = []
    for spec, matches in observed.items():
        if not matches:
            raise ValueError(f"required case or class not executed: {spec}")
        for key, report, outcomes in matches:
            if outcomes:
                raise ValueError(f"{key}: {', '.join(sorted(outcomes))} in {report}")
            passes.append(key)
    return list(dict.fromkeys(passes))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", type=Path)
    parser.add_argument("required", nargs="+", metavar="CLASS[#METHOD]")
    options = parser.parse_args()
    try:
        for case in verify(options.results, options.required):
            print(f"INSTRUMENTED_TEST_PASSED {case}")
    except ValueError as error:
        print(f"Instrumented test evidence failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
