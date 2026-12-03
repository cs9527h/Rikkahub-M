#!/usr/bin/env python3
"""对 Gradle 版本目录里的依赖做一次 OSV 漏洞查询。

仓库没有开 Dependabot（API 返回 403），所以用公开 OSV 数据库自查：
按 gradle/libs.versions.toml 的 module + version 逐个查询，只报与当前版本相关的漏洞。

用法：
  python3 scripts/ci/dependency_audit.py                    # 打印 markdown
  python3 scripts/ci/dependency_audit.py --json out.json    # 同时落一份原始结果
网络不可达时明确报告「未检查」，不会当成 0 漏洞。
"""
from __future__ import annotations

import argparse
import json
import sys
import tomllib
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
VERSIONS = ROOT / "gradle" / "libs.versions.toml"
OSV_QUERY = "https://api.osv.dev/v1/query"
TIMEOUT = 20


def load_dependencies() -> list[tuple[str, str]]:
    data = tomllib.loads(VERSIONS.read_text(encoding="utf-8"))
    versions = data.get("versions", {})
    deps: list[tuple[str, str]] = []
    for entry in data.get("libraries", {}).values():
        # 两种写法都要支持：module = "g:a" 或 group/name 分开写
        module = entry.get("module")
        if not module and entry.get("group") and entry.get("name"):
            module = f"{entry['group']}:{entry['name']}"
        if not module:
            continue
        raw_version = entry.get("version")
        ref = raw_version.get("ref") if isinstance(raw_version, dict) else None
        inline = raw_version if isinstance(raw_version, str) else None
        version = versions.get(ref or "", "") or (inline or "")
        if version and "$" not in version:
            deps.append((module, version))
    # 去重，保持稳定顺序
    return sorted(set(deps))


def query(module: str, version: str) -> list[dict]:
    payload = json.dumps(
        {"package": {"name": module, "ecosystem": "Maven"}, "version": version}
    ).encode()
    request = urllib.request.Request(
        OSV_QUERY, data=payload, headers={"Content-Type": "application/json"}
    )
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
        body = json.loads(response.read().decode())
    return body.get("vulns", [])


def severity_of(vuln: dict) -> str:
    for item in vuln.get("severity", []):
        score = item.get("score", "")
        if "/" in score:
            return score.rsplit("/", 1)[-1]
    for item in vuln.get("database_specific", {}).get("severity", "")[:1]:
        return str(item)
    return vuln.get("database_specific", {}).get("severity", "UNKNOWN")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--json", help="把原始结果写到这个路径")
    args = parser.parse_args()

    deps = load_dependencies()
    findings: list[dict] = []
    unreachable: list[str] = []

    for module, version in deps:
        try:
            vulns = query(module, version)
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
            unreachable.append(f"{module}:{version} ({exc})")
            continue
        for vuln in vulns:
            findings.append(
                {
                    "module": module,
                    "version": version,
                    "id": vuln.get("id"),
                    "aliases": vuln.get("aliases", []),
                    "summary": (vuln.get("summary") or "").strip(),
                    "severity": severity_of(vuln),
                }
            )

    print("### 依赖漏洞自查（OSV）")
    print()
    print(f"检查 {len(deps)} 个依赖，命中 {len(findings)} 条漏洞记录。")
    if unreachable:
        print()
        print(f"> 未检查成功 {len(unreachable)} 个（网络问题，不代表无漏洞）：")
        for item in unreachable[:10]:
            print(f"> - {item}")
    if findings:
        print()
        print("| 依赖 | 版本 | 漏洞 | 严重度 | 摘要 |")
        print("| --- | --- | --- | --- | --- |")
        for item in sorted(findings, key=lambda f: (f["severity"], f["module"])):
            summary = item["summary"].replace("|", "/")[:80]
            print(
                f"| `{item['module']}` | {item['version']} | {item['id']} | {item['severity']} | {summary} |"
            )

    if args.json:
        Path(args.json).write_text(
            json.dumps({"findings": findings, "unreachable": unreachable}, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
    return 0 if not unreachable else 2


if __name__ == "__main__":
    sys.exit(main())
