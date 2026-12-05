#!/usr/bin/env python3
"""多语言资源一致性：默认 `values/` 与每个 `values-*` 的 key 集合与占位符必须一致。

为什么要有这个脚本：用户明确要求「所有新增文字补齐全部现有 9 种语言，禁止硬编码中文或
英文」。实际情况是——新增一个 key 只补了 `values/`，编译不会报错，运行时只是静默回退到
英文（或回退到默认语言），只有真机切到那个语言才看得出来。历史上 #745 就一次性补了 9 个
语言 × 9 个 key，而 `values-zh-rTW` 漏了 13 个 key、`mode_rule_system_role` 只存在于译文
里、默认 `values/` 反而没有——这些都不该靠人工发现。

规则（每条都是断言，失败退出码 1）：

  S001  `values-<locale>/strings.xml` 缺默认语言里有的 key
  S002  `values-<locale>/strings.xml` 有默认语言里没有的 key（代码里引用不到，或忘了加到默认）
  S003  同一个 key 在各语言的格式化占位符不一致（`%1$s` / `%2$d` …），翻译后格式化会崩
  S004  同一个 locale 里同一个 key 被两个资源文件重复定义（AAPT 会直接 Duplicate resources）

比较单位是「整个 values 目录」而不是单个 `strings.xml`：`mode_rule_roles.xml` 这类专用
资源文件里的 key 也算已翻译，不再被误判缺失，也不会被人再抄一份进 `strings.xml`。

`values-night` 这类非语言限定目录不参与比较（它和默认目录是同语言的另一套主题资源）。

用法：
    python3 scripts/ci/check_strings_parity.py
    python3 scripts/ci/check_strings_parity.py --format json
    python3 scripts/ci/check_strings_parity.py --res-dir app/src/main/res
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path
from xml.etree import ElementTree

STRING_RE = re.compile(r"<string\b[^>]*\bname=\"([^\"]+)\"[^>]*>(.*?)</string>", re.DOTALL)
PLACEHOLDER_RE = re.compile(r"%(?:\d+\$)?([a-zA-Z])")

# 默认校验范围与 tools/i18n/config.yml 的 modules 一致：编写用 bun 的 i18n CLI，
# CI 用这个脚本，两边看的是同一批模块，避免「工具有一份、门禁查另一份」。
DEFAULT_RES_DIRS = (
    "app/src/main/res",
    "search/src/main/res",
    "oauth/src/main/res",
    "ui/src/main/res",
)

# 非语言限定目录：与默认资源同语言，不参与 key 对齐。
NON_LOCALE_DIRS = frozenset({"values-night", "values-v21", "values-v31"})


@dataclass
class Problem:
    code: str
    locale: str
    detail: str

    def render(self) -> str:
        return f"{self.code} [{self.locale}] {self.detail}"


@dataclass
class Report:
    locales: list[str] = field(default_factory=list)
    base_keys: int = 0
    problems: list[Problem] = field(default_factory=list)

    @property
    def ok(self) -> bool:
        return not self.problems


def parse_strings(path: Path) -> dict[str, str]:
    """读 `<string name="x">值</string>`，返回 key → 原始值。

    用正则而不是 XML 解析：`strings.xml` 里有 `<xliff:g>`、`<b>`、转义引号等写法，
    ElementTree 会把内联标签吃掉，无法还原占位符原文。文件本身是宽字符 UTF-8。
    """
    text = path.read_text(encoding="utf-8")
    return {m.group(1): m.group(2) for m in STRING_RE.finditer(text)}


def resource_files(directory: Path) -> list[Path]:
    """一个 values 目录下的全部字符串资源文件，不只 `strings.xml`。

    历史上有 `mode_rule_roles.xml` 这样的「专用资源文件」：key 不在 `strings.xml` 里，
    如果门禁只读 `strings.xml`，就会把「已经翻译好的 key」误判成缺失，PR 里上次正是因此
    把同一个 key 又抄进 `strings.xml`，编译期直接 Duplicate resources。
    """
    return sorted(p for p in directory.glob("*.xml") if p.is_file())


def parse_strings_dir(directory: Path) -> tuple[dict[str, str], list[str]]:
    """合并目录下所有资源文件，返回 (key → 值, 重复定义的 key)。

    同一个 locale 里同一个 key 出现两次，AAPT 会在资源合并阶段失败，所以这里直接报错，
    而不是让 CI 跑到 packageResources 才炸。
    """
    merged: dict[str, str] = {}
    duplicates: list[str] = []
    for path in resource_files(directory):
        for key, value in parse_strings(path).items():
            if key in merged:
                if key not in duplicates:
                    duplicates.append(key)
                continue
            merged[key] = value
    return merged, sorted(duplicates)


def placeholders(value: str) -> list[str]:
    """取出格式化占位符的类型序列（`%s` / `%1$s` / `%d` …），忽略纯 `%%` 与 `%n`。

    有意只比较「类型 + 个数」而不比较是否带位置序号：`%s` 与 `%1$s` 在只有一个参数时
    完全等价，按原文比较会把合法译文判成错误（`values-ru` 的
    `setting_provider_page_model_count` 就是这样）。真正会崩的是类型或个数不一致。
    """
    kinds = [k for k in PLACEHOLDER_RE.findall(value) if k not in {"n"}]
    return sorted(kinds)


def locale_dirs(res_dir: Path) -> list[Path]:
    return sorted(
        d
        for d in res_dir.iterdir()
        if d.is_dir()
        and d.name.startswith("values")
        and d.name not in NON_LOCALE_DIRS
        and any(parse_strings(p) for p in resource_files(d))
    )


def check(res_dir: Path) -> Report:
    base_dir = res_dir / "values"
    if not (base_dir / "strings.xml").exists():
        raise SystemExit(f"找不到默认语言资源：{base_dir / 'strings.xml'}")
    base, base_duplicates = parse_strings_dir(base_dir)
    report = Report(base_keys=len(base))
    for key in base_duplicates:
        report.problems.append(Problem("S004", "values", f"同一个 key 被重复定义：`{key}`"))
    for directory in locale_dirs(res_dir):
        if directory.name == "values":
            continue
        locale = directory.name.removeprefix("values-")
        report.locales.append(locale)
        current, duplicates = parse_strings_dir(directory)
        for key in duplicates:
            report.problems.append(Problem("S004", locale, f"同一个 key 被重复定义：`{key}`"))
        for key in sorted(set(base) - set(current)):
            report.problems.append(Problem("S001", locale, f"缺少 key `{key}`"))
        for key in sorted(set(current) - set(base)):
            report.problems.append(
                Problem("S002", locale, f"多出默认语言里没有的 key `{key}`（代码引用不到，或忘了加到 values/）")
            )
        for key in sorted(set(base) & set(current)):
            want, got = placeholders(base[key]), placeholders(current[key])
            if want != got:
                report.problems.append(
                    Problem(
                        "S003",
                        locale,
                        f"key `{key}` 占位符不一致：默认 {want or '无'}，本语言 {got or '无'}",
                    )
                )
    return report


def render_text(report: Report, res_dir: Path) -> str:
    lines = [
        f"多语言资源一致性：{res_dir}（默认 {report.base_keys} 个 key，语言 {len(report.locales)} 个：{', '.join(report.locales)}）"
    ]
    if report.ok:
        lines.append("结果: PASS — 各语言 key 集合与占位符完全一致")
        return "\n".join(lines)
    lines.append(f"结果: FAIL — {len(report.problems)} 个问题")
    for problem in report.problems:
        lines.append(f"  {problem.render()}")
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="多语言资源 key/占位符一致性校验")
    parser.add_argument(
        "--res-dir",
        action="append",
        default=None,
        help="Android res 目录，可重复；默认校验 tools/i18n/config.yml 里的全部模块",
    )
    parser.add_argument("--format", choices=("text", "json"), default="text")
    parser.add_argument("--strict", action="store_true", help="有问题时退出 1（默认也退出 1）")
    args = parser.parse_args(argv)

    targets = [Path(d) for d in (args.res_dir or DEFAULT_RES_DIRS)]
    reports = [(d, check(d)) for d in targets if (d / "values" / "strings.xml").exists()]
    if not reports:
        # 找不到任何资源目录时必须报错而不是「0 个模块全部通过」：门禁静默通过比缺门禁更糟。
        print(f"::error::没有找到任何 values/strings.xml（目标：{[str(d) for d in targets]}）", file=sys.stderr)
        return 2
    if len(reports) == 1:
        res_dir, report = reports[0]
    else:
        if args.format == "json":
            print(
                json.dumps(
                    {
                        "ok": all(r.ok for _, r in reports),
                        "modules": [
                            {
                                "res_dir": str(d),
                                "ok": r.ok,
                                "base_keys": r.base_keys,
                                "problems": [p.__dict__ for p in r.problems],
                            }
                            for d, r in reports
                        ],
                    },
                    ensure_ascii=False,
                    indent=2,
                )
            )
        else:
            for d, r in reports:
                print(render_text(r, d))
        failed = [d for d, r in reports if not r.ok]
        if failed:
            print(
                "::error::多语言资源不一致（S001/S002/S003/S004）：" + ", ".join(str(d) for d in failed),
                file=sys.stderr,
            )
            return 1
        return 0
    res_dir, report = reports[0]
    if args.format == "json":
        print(
            json.dumps(
                {
                    "ok": report.ok,
                    "base_keys": report.base_keys,
                    "locales": report.locales,
                    "problems": [p.__dict__ for p in report.problems],
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        print(render_text(report, res_dir))
    if not report.ok:
        # 机器可读输出（--format json）走 stdout，提示行走 stderr，避免把 JSON 弄脏。
        print(
            "::error::多语言资源不一致（S001/S002/S003/S004）：新增文字必须补齐全部现有语言。",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
