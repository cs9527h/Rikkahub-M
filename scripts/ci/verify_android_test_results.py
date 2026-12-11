#!/usr/bin/env python3
"""Require completed Android instrumentation cases in Gradle's JUnit XML.

除了「这个类跑过至少一条用例」，还核对「源码里声明的 @Test 条数都被执行」：
一个类里 5 条 @Test 只跑了 3 条时，旧版校验仍然通过，等于另外两条永远没人跑。
"""

import argparse
import re
import sys
from pathlib import Path
from xml.etree import ElementTree

DEFAULT_SOURCE_ROOT = "app/src/androidTest/java"


def declared_test_count(source_root: Path, class_name: str) -> int | None:
    """按 FQCN 找源码，数这个类体里声明了几条 `@Test`。

    约定路径 `<source_root>/<包名转目录>/<类名>.kt`；找不到文件或找不到类声明时返回
    None，由调用方决定放过（包形态的选择器不走这里）。
    """
    parts = class_name.split(".")
    path = source_root.joinpath(*parts[:-1], f"{parts[-1]}.kt")
    if not path.is_file():
        return None
    text = path.read_text(encoding="utf-8")
    match = re.search(rf"^class\s+{re.escape(parts[-1])}\b", text, re.MULTILINE)
    if match is None:
        return None
    body_start = text.find("{", match.end())
    if body_start < 0:
        return None
    depth = 0
    body_end = len(text)
    for index in range(body_start, len(text)):
        char = text[index]
        if char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                body_end = index
                break
    return text.count("@Test", body_start, body_end)


def verify(
    results: Path,
    required: list[str],
    source_root: Path | None = None,
) -> list[str]:
    reports = sorted(results.rglob("TEST-*.xml"))
    if not reports:
        raise ValueError(f"no JUnit XML reports under {results}")

    observed: dict[str, list[tuple[str, Path, set[str]]]] = {spec: [] for spec in required}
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
        if "#" in spec or source_root is None:
            continue
        declared = declared_test_count(source_root, spec)
        if declared is None:
            continue
        executed = len({key for key, _, _ in matches})
        if executed < declared:
            raise ValueError(
                f"{spec}: 源码声明 {declared} 条 @Test，XML 只记录 {executed} 条执行"
                "（少跑的用例等于没人跑）"
            )
    return list(dict.fromkeys(passes))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", type=Path)
    parser.add_argument("required", nargs="+", metavar="CLASS[#METHOD]")
    parser.add_argument(
        "--source-root",
        default=None,
        help=(
            "仪器化源码根目录；默认使用仓库内的 "
            f"{DEFAULT_SOURCE_ROOT}，传 - 关闭声明数核对"
        ),
    )
    options = parser.parse_args()

    source_root: Path | None
    if options.source_root == "-":
        source_root = None
    elif options.source_root:
        source_root = Path(options.source_root)
    else:
        candidate = Path(__file__).resolve().parent.parent.parent / DEFAULT_SOURCE_ROOT
        source_root = candidate if candidate.is_dir() else None

    try:
        for case in verify(options.results, options.required, source_root=source_root):
            print(f"INSTRUMENTED_TEST_PASSED {case}")
    except ValueError as error:
        print(f"Instrumented test evidence failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
