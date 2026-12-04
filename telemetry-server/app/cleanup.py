"""保留期清理入口（RM-638）。

用法：
    TELEMETRY_DB=/data/telemetry.db python3 -m app.cleanup --dry-run
    TELEMETRY_DB=/data/telemetry.db python3 -m app.cleanup

两类数据分别有保留期：
- 技术诊断批次：30 天（原始窗口数据，只用于版本对比，不留长期画像）；
- 活跃记录 active_days：90 天（沿用原有口径，安装汇总行保留）。
- 应用内反馈（#695）：默认 180 天，可用 FEEDBACK_RETENTION_DAYS 覆盖；
  到期连同回复与截图一起物理删除。
部署时挂 cron 每天跑一次即可，`--dry-run` 只统计不删除。
"""

from __future__ import annotations

import argparse

from . import db, diagnostics, diagnostics_legacy, feedback, retention

DIAGNOSTICS_RETENTION_DAYS = 30
ACTIVE_RETENTION_DAYS = 90


def run(dry_run: bool = False, path: str | None = None) -> dict[str, int]:
    with db.connect(path) as connection:
        batches = diagnostics.purge_older_than(
            connection, DIAGNOSTICS_RETENTION_DAYS, dry_run=dry_run
        )
        legacy_batches = diagnostics_legacy.purge_older_than(
            connection, DIAGNOSTICS_RETENTION_DAYS, dry_run=dry_run
        )
        feedback_rows = feedback.purge_older_than(
            connection, feedback.retention_days(), dry_run=dry_run
        )
    active = retention.purge_older_than(ACTIVE_RETENTION_DAYS, dry_run=dry_run, path=path)
    return {
        "diagnostics_batches": batches,
        "diagnostics_legacy_batches": legacy_batches,
        "feedback": feedback_rows,
        "active_days": active,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="按保留期清理原始数据")
    parser.add_argument("--dry-run", action="store_true", help="只统计，不删除")
    args = parser.parse_args()
    removed = run(args.dry_run)
    action = "将删除" if args.dry_run else "已删除"
    print(
        f"{action} 诊断批次 {removed['diagnostics_batches']} 行、"
        f"旧诊断体 {removed['diagnostics_legacy_batches']} 行"
        f"（> {DIAGNOSTICS_RETENTION_DAYS} 天）、反馈 {removed['feedback']} 条"
        f"（> {feedback.retention_days()} 天）、活跃记录 {removed['active_days']} 行"
        f"（> {ACTIVE_RETENTION_DAYS} 天）"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
