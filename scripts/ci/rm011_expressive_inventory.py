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
    python3 scripts/ci/rm011_expressive_inventory.py --check   # 有新增违规即非零退出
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


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="有阻断类违规即非零退出")
    parser.add_argument("--json", action="store_true", help="输出机器可读明细")
    parser.add_argument("--root", type=Path, default=UI_SRC, help="待扫描 UI 源码根目录")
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

    if args.check:
        violations = sum(len(findings[category]) for category in BLOCKING)
        if violations:
            print(f"--check: 发现 {violations} 处阻断类违规（{', '.join(BLOCKING)}）", file=sys.stderr)
            return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
