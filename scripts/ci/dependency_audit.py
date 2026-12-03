#!/usr/bin/env python3
"""依赖漏洞自查 + SBOM：声明依赖与 Gradle 实际解析树两条口径都要覆盖。

仓库没有开 Dependabot（API 返回 403），所以用公开 OSV 数据库自查。

两种数据来源：
  * 默认：按 gradle/libs.versions.toml 的 module + version 查（只覆盖"声明了什么"，
    看不到传递依赖，本地 4GB 跑不动 Gradle 时用这个兜底）。
  * `--tree deps.txt`：读 `./gradlew :app:dependencies` 的实际解析结果，
    传递依赖与版本仲裁后的真实版本都在里面（CI 里用这个口径）。

输出：
  * markdown 报告（默认 stdout，CI 写进 step summary）
  * `--json out.json` 原始结果
  * `--sbom sbom.cdx.json` CycloneDX 1.5，方便第三方复核

网络不可达的包会明确列成「未检查」，绝不折算成 0 漏洞。
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import time
import tomllib
import urllib.error
import urllib.request
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
VERSIONS = ROOT / "gradle" / "libs.versions.toml"
OSV_QUERY = "https://api.osv.dev/v1/query"
OSV_BATCH = "https://api.osv.dev/v1/querybatch"
TIMEOUT = 30
ATTEMPTS = 3
BATCH_SIZE = 100


def load_declared() -> list[tuple[str, str]]:
    data = tomllib.loads(VERSIONS.read_text(encoding="utf-8"))
    versions = data.get("versions", {})
    deps: list[tuple[str, str]] = []
    for entry in data.get("libraries", {}).values():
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
    return sorted(set(deps))


COORD = re.compile(r"([A-Za-z0-9_.\-]+):([A-Za-z0-9_.\-]+):([^\s()]+)(?:\s*->\s*([^\s()]+))?")


def load_tree(path: Path) -> list[tuple[str, str]]:
    """解析 `gradle dependencies` 的树。

    `a:b:1.0 -> 1.2` 取仲裁后的 1.2；`(*)`、`(c)`、`project :x` 都跳过。
    同一坐标出现多次只留一份。
    """
    deps: set[tuple[str, str]] = set()
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        if "project :" in line or line.strip().startswith("Project"):
            continue
        match = COORD.search(line)
        if not match:
            continue
        group, name, version, resolved = match.groups()
        if group in {"project", "none"}:
            continue
        version = resolved or version
        if version.startswith("{"):
            # Gradle 的富版本约束：{strictly 2.2.20} / {require 2.2.20} / {prefer 2.2.20}
            inner = re.search(r"(?:strictly|require|prefer)\s+([^}\s]+)", version)
            version = inner.group(1) if inner else ""
        if not version or version in {"(*)", "(c)"} or version.startswith("FAILED"):
            continue
        deps.add((f"{group}:{name}", version))
    return sorted(deps)


def _post(url: str, payload: dict) -> dict:
    body = json.dumps(payload).encode()
    last: Exception | None = None
    for attempt in range(ATTEMPTS):
        request = urllib.request.Request(
            url, data=body, headers={"Content-Type": "application/json"}
        )
        try:
            with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
                return json.loads(response.read().decode())
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
            last = exc
            time.sleep(2 * (attempt + 1))
    raise last if last else RuntimeError("OSV 查询失败")


def query(module: str, version: str, ecosystem: str = "Maven") -> list[dict]:
    payload = {"package": {"name": module, "ecosystem": ecosystem}, "version": version}
    return _post(OSV_QUERY, payload).get("vulns", [])


def query_batch(
    deps: list[tuple[str, str]], ecosystem: str = "Maven"
) -> dict[tuple[str, str], list[dict]]:
    """OSV 批量接口，一次最多 100 个；整批失败再退回逐个查，避免一条坏数据带塌全部。"""
    result: dict[tuple[str, str], list[dict]] = {}
    for start in range(0, len(deps), BATCH_SIZE):
        chunk = deps[start : start + BATCH_SIZE]
        payload = {
            "queries": [
                {"package": {"name": module, "ecosystem": ecosystem}, "version": version}
                for module, version in chunk
            ]
        }
        try:
            response = _post(OSV_BATCH, payload)
            entries = response.get("results", [])
            if len(entries) != len(chunk):
                raise ValueError(f"批量结果数量不匹配：{len(entries)} != {len(chunk)}")
            for (module, version), entry in zip(chunk, entries):
                result[(module, version)] = entry.get("vulns", [])
        except (urllib.error.URLError, TimeoutError, ValueError, json.JSONDecodeError):
            for module, version in chunk:
                result[(module, version)] = query(module, version, ecosystem)
    return result


def severity_of(vuln: dict) -> str:
    for item in vuln.get("severity", []):
        score = item.get("score", "")
        if "/" in score:
            return score.rsplit("/", 1)[-1]
    database_specific = vuln.get("database_specific", {})
    severity = database_specific.get("severity")
    if isinstance(severity, str):
        return severity
    return "UNKNOWN"


def load_actions() -> list[tuple[str, str]]:
    seen: dict[tuple[str, str], None] = {}
    for workflow in sorted((ROOT / ".github" / "workflows").glob("*.yml")):
        for line in workflow.read_text(encoding="utf-8").splitlines():
            match = re.search(r"uses:\s*([\w.-]+/[\w.-]+)@([\w.\-/]+)", line)
            if match:
                seen[(match.group(1), match.group(2))] = None
    return sorted(seen)


def scan(
    deps: list[tuple[str, str]], ecosystem: str = "Maven"
) -> tuple[list[dict], list[str]]:
    findings: list[dict] = []
    unreachable: list[str] = []
    try:
        results = query_batch(deps, ecosystem)
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError, ValueError) as exc:
        return [], [f"{m}:{v} ({exc})" for m, v in deps]
    for (module, version), vulns in results.items():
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
    return findings, unreachable


def write_sbom(path: Path, deps: list[tuple[str, str]], app_version: str) -> None:
    components = []
    for module, version in deps:
        group, _, name = module.partition(":")
        components.append(
            {
                "type": "library",
                "group": group,
                "name": name or module,
                "version": version,
                "purl": f"pkg:maven/{group}/{name or module}@{version}",
            }
        )
    sbom = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "serialNumber": f"urn:uuid:{uuid.uuid5(uuid.NAMESPACE_URL, 'rikkahub-m/sbom')}",
        "version": 1,
        "metadata": {
            "component": {
                "type": "application",
                "name": "RikkaHub-M",
                "version": app_version,
            },
            "tools": [{"name": "dependency_audit.py"}],
        },
        "components": components,
    }
    path.write_text(json.dumps(sbom, ensure_ascii=False, indent=2), encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--json", help="把原始结果写到这个路径")
    parser.add_argument("--tree", help="gradle dependencies 输出文件；给了就按实际解析树扫描")
    parser.add_argument("--sbom", help="CycloneDX SBOM 输出路径")
    parser.add_argument("--label", default="", help="报告里的口径说明")
    args = parser.parse_args()

    declared = load_declared()
    if args.tree:
        deps = load_tree(Path(args.tree))
        source = f"Gradle 实际解析树（{args.label or Path(args.tree).name}）"
        if not deps:
            print("### 依赖漏洞自查（OSV）\n\n解析树为空，无法扫描——这不算 0 漏洞。")
            return 2
    else:
        deps = declared
        source = "gradle/libs.versions.toml 声明依赖（不含传递依赖）"

    findings, unreachable = scan(deps)
    actions = load_actions()
    action_findings, action_unreachable = scan(actions, "GitHub Actions")
    unreachable.extend(action_unreachable)
    findings.extend(action_findings)

    print("### 依赖漏洞自查（OSV）")
    print()
    print(f"口径：{source}")
    print(f"扫描 {len(deps)} 个依赖坐标（声明 {len(declared)} 个），命中 {len(findings)} 条漏洞记录。")
    if args.tree and len(deps) <= len(declared):
        print()
        print("> 解析树里的坐标数不多于声明数，传递依赖可能没解析出来，不能当作全覆盖。")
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

    print()
    print(f"GitHub Actions：检查 {len(actions)} 个引用，命中 {len(action_findings)} 条。")

    if args.sbom:
        write_sbom(Path(args.sbom), deps, app_version())
        print()
        print(f"SBOM 已写入 `{args.sbom}`（CycloneDX 1.5，{len(deps)} 个组件）。")
    if args.json:
        Path(args.json).write_text(
            json.dumps(
                {
                    "source": source,
                    "declared_count": len(declared),
                    "scanned": [f"{m}:{v}" for m, v in deps],
                    "findings": findings,
                    "unreachable": unreachable,
                },
                ensure_ascii=False,
                indent=2,
            ),
            encoding="utf-8",
        )
    return 0 if not unreachable else 2


def app_version() -> str:
    """只读 versionName，不为 SBOM 去改版本号。"""
    match = re.search(
        r"versionName\s*=\s*\"([^\"]+)\"",
        (ROOT / "app" / "build.gradle.kts").read_text(encoding="utf-8"),
    )
    return match.group(1) if match else "unknown"


if __name__ == "__main__":
    sys.exit(main())
