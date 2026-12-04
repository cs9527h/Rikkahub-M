"""RM-011/RM-013：Expressive 收敛度盘点脚本。

统计 UI 源码里绕过主题 token 的写法，供「改动前后命中数」对比与回归门禁：

- ``hardcoded_color``：源码里直接写死的 ``Color(0xFF......)``。语法高亮配色、品牌渐变、
  装饰性网格背景、AMOLED 纯黑、语义状态色属于有意保留，放在 ``COLOR_ALLOWLIST`` 里；
  其余文件再出现写死颜色，说明新写法绕过了 colorScheme，需要收敛。
- ``legacy_card``：Material 3 裸 ``Card(``。CardGroup 是 Expressive 分组容器，裸 Card 是
  待收敛backlog，只计数不阻断（逐个迁移需要排版/截图回归，不能一次性盲改）。
- ``legacy_divider``：裸 ``Divider(``。Expressive 分组用 CardGroup 缝隙，不再另起分隔线。
- ``hardcoded_fontsize``：写死的 ``fontSize = N.sp``，应走 emphasized typography。
- ``literal_spacing``：padding / Arrangement.spacedBy 里写死的 dp，应走 RmSpace 标度。
- ``literal_shape``：写死的 ``RoundedCornerShape(N.dp)``，应走 RmShapeTokens。

用法：
    python3 scripts/ci/rm011_expressive_inventory.py            # 打印分类计数与命中明细
    python3 scripts/ci/rm011_expressive_inventory.py --check   # 有阻断类违规即非零退出
    python3 scripts/ci/rm011_expressive_inventory.py --baseline docs/perf/rm011-expressive-baseline.json
                                                               # 只许降不许升（迁移棘轮）

棘轮的意义：RM-011/RM-013 的「收敛」是一件件迁移出来的，迁移进度不能靠人记。
基线里每个类别记一个数，改动后计数变大就说明这一轮又新写了绕过 token 的代码，直接红；
变小说明有人真的迁移了，输出提示让人把基线改小（改小必须跟同一次改动一起提交，避免
「数字悄悄变好看」）。
"""
from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
UI_SRC = ROOT / "app" / "src" / "main" / "java" / "me" / "rerere" / "rikkahub" / "ui"

# 有意保留写死色值的文件（相对 ui 目录的子串匹配）：
#  - CodeColor：代码高亮语法配色，本身就是一套独立色板；
#  - Theme.kt：AMOLED 纯黑背景；
#  - MeshGradientBackground：装饰性渐变网格；
#  - AIIcon：品牌头像渐变；
#  - SettingTelemetryStatsPage：暂停/运行的语义状态色（暂无 scheme success token）。
COLOR_ALLOWLIST = (
    "theme/CodeColor.kt",
    "theme/Theme.kt",
    "pages/chat/MeshGradientBackground.kt",
    "components/ui/AIIcon.kt",
    "SettingTelemetryStatsPage.kt",
)

PATTERNS = {
    "hardcoded_color": re.compile(r"Color\(0x[0-9A-Fa-f]{8}\)"),
    "legacy_card": re.compile(r"(?<![\w.])Card\("),
    "legacy_divider": re.compile(r"(?<![\w.])Divider\("),
    "hardcoded_fontsize": re.compile(r"fontSize\s*=\s*[0-9.]+sp"),
    "literal_spacing": re.compile(
        r"(padding\(\s*[0-9.]+dp|Arrangement\.(?:spacedBy|spaceBetween)\(\s*[0-9.]+dp)"
    ),
    "literal_shape": re.compile(r"RoundedCornerShape\(\s*[0-9.]+dp"),
}

# --check 模式下会阻断的类别；legacy_card 属于分批迁移 backlog，只报告不阻断。
BLOCKING = ("hardcoded_color", "legacy_divider")


def _rel(path: Path) -> str:
    return path.relative_to(UI_SRC).as_posix()


# 主题 token 定义文件本身就是色板来源，不算「绕过 token 的写死色值」。
TOKEN_DEF_TOKENS = (
    "theme/presets/",
    "theme/Color.kt",
    "theme/CustomTheme.kt",
    "theme/RmTokens.kt",
    "theme/ChatFont.kt",
)


def _is_token_def(rel: str) -> bool:
    return any(token in rel for token in TOKEN_DEF_TOKENS)


def _allowed_color(rel: str) -> bool:
    return _is_token_def(rel) or any(token in rel for token in COLOR_ALLOWLIST)


def scan(root: Path = UI_SRC) -> dict[str, list[tuple[str, int, str]]]:
    """返回 {类别: [(相对路径, 行号, 命中文本), ...]}。"""
    findings: dict[str, list[tuple[str, int, str]]] = {key: [] for key in PATTERNS}
    if not root.exists():
        return findings
    for path in sorted(root.rglob("*.kt")):
        rel = path.relative_to(root).as_posix()
        lines = path.read_text(encoding="utf-8").splitlines()
        for category, pattern in PATTERNS.items():
            for lineno, line in enumerate(lines, start=1):
                for match in pattern.finditer(line):
                    if category == "hardcoded_color" and _allowed_color(rel):
                        continue
                    findings[category].append((rel, lineno, match.group(0)))
    return findings


def summarize(findings: dict[str, list[tuple[str, int, str]]]) -> dict[str, int]:
    return {key: len(values) for key, values in findings.items()}


def compare_baseline(totals: dict[str, int], baseline: dict) -> tuple[list[str], list[str]]:
    """返回 (变差的描述, 变好的描述)。只按基线里出现过的类别比较。"""
    worse: list[str] = []
    better: list[str] = []
    for key, before in (baseline.get("totals") or {}).items():
        after = totals.get(key)
        if after is None:
            continue
        if after > before:
            worse.append(f"{key}: {before} → {after}（+{after - before}）")
        elif after < before:
            better.append(f"{key}: {before} → {after}（-{before - after}）")
    return worse, better


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="有阻断类违规即非零退出")
    parser.add_argument("--json", action="store_true", help="输出机器可读明细")
    parser.add_argument("--root", type=Path, default=UI_SRC, help="待扫描 UI 源码根目录")
    parser.add_argument("--baseline", type=Path, default=None, help="棘轮基线 JSON；计数变大即失败")
    args = parser.parse_args(argv)

    findings = scan(args.root)
    totals = summarize(findings)

    if args.json:
        import json

        print(json.dumps({"totals": totals, "findings": findings}, ensure_ascii=False, indent=2))
    else:
        print("RM-011/RM-013 Expressive 盘点（ui 主源码）")
        for key, count in totals.items():
            print(f"  {key}: {count}")
        for category in BLOCKING:
            for rel, lineno, hit in findings[category]:
                print(f"  ! {category} {rel}:{lineno} {hit}")

    worse: list[str] = []
    better: list[str] = []
    if args.baseline is not None:
        import json

        baseline = json.loads(args.baseline.read_text(encoding="utf-8"))
        worse, better = compare_baseline(totals, baseline)
        if worse:
            print(f"棘轮失败：相对 {args.baseline} 有类别变差", file=sys.stderr)
            for line in worse:
                print(f"  + {line}", file=sys.stderr)
        for line in better:
            print(f"棘轮（变好，记得同步基线）：{line}")

    if args.check:
        violations = sum(len(findings[category]) for category in BLOCKING)
        if violations:
            print(f"--check: 发现 {violations} 处阻断类违规（{', '.join(BLOCKING)}）", file=sys.stderr)
            return 1
    if worse:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
