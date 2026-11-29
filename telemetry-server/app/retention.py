"""保留期清理：原始活跃记录满 90 天删除，安装汇总行保留。

用法：
    TELEMETRY_DB=/data/telemetry.db python3 -m app.retention --days 90 --dry-run
    TELEMETRY_DB=/data/telemetry.db python3 -m app.retention --days 90
"""

from __future__ import annotations

import argparse
from datetime import datetime, timedelta, timezone

from . import db


def purge_older_than(days: int, dry_run: bool = False, path: str | None = None) -> int:
    cutoff = (datetime.now(timezone.utc).date() - timedelta(days=days)).isoformat()
    with db.connect(path) as connection:
        count = connection.execute(
            "SELECT COUNT(*) AS n FROM active_days WHERE day < ?", (cutoff,)
        ).fetchone()["n"]
        if not dry_run and count:
            connection.execute("DELETE FROM active_days WHERE day < ?", (cutoff,))
    return count


def main() -> int:
    parser = argparse.ArgumentParser(description="删除超出保留期的原始活跃记录")
    parser.add_argument("--days", type=int, default=90)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    removed = purge_older_than(args.days, args.dry_run)
    action = "将删除" if args.dry_run else "已删除"
    print(f"{action} {removed} 条早于 {args.days} 天的活跃记录")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
