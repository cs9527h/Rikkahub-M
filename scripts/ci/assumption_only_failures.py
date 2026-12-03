#!/usr/bin/env python3
"""判定一次 connected 运行是不是“只在 opt-in 用例的假设上停下”。

AndroidJUnitRunner 会把 JUnit4 的 Assume.assumeTrue 写成 <failure type="org.junit.AssumptionViolatedException">，
于是整个 connected 任务返回非零。那不是回归，只是本次没有开跑该 opt-in 用例。
"""

import argparse
import sys
from pathlib import Path
from xml.etree import ElementTree
from xml.etree.ElementTree import Element

ASSUMPTION = "AssumptionViolatedException"


def is_assumption(element: Element) -> bool:
    return ASSUMPTION in (element.get("type") or "") or (element.text or "").startswith(
        "org.junit.AssumptionViolatedException"
    )


def real_failures(results: Path) -> tuple[int, int, int]:
    reports = sorted(results.rglob("TEST-*.xml"))
    if not reports:
        raise ValueError(f"no JUnit XML reports under {results}")
    failures = errors = assumptions = 0
    for report in reports:
        try:
            tree = ElementTree.parse(report)
        except (ElementTree.ParseError, OSError) as error:
            raise ValueError(f"cannot read {report}: {error}") from error
        for case in tree.iter("testcase"):
            for child in case:
                if child.tag == "error":
                    errors += 1
                elif child.tag == "failure":
                    if is_assumption(child):
                        assumptions += 1
                    else:
                        failures += 1
    return failures, errors, assumptions


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", type=Path)
    options = parser.parse_args()
    try:
        failures, errors, assumptions = real_failures(options.results)
    except ValueError as error:
        print(f"cannot classify connected results: {error}", file=sys.stderr)
        return 2
    print(f"CONNECTED_TEST_CLASSIFY failed={failures} errors={errors} assumptions={assumptions}")
    return 0 if failures == 0 and errors == 0 and assumptions > 0 else 1


if __name__ == "__main__":
    sys.exit(main())
