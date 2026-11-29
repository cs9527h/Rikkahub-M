#!/usr/bin/env python3
"""签发统计远程配置并发布到静态目录。

在服务端跑，私钥不出机器：

    TELEMETRY_PRIMARY=https://8.133.167.195/telemetry \
    TELEMETRY_OUT_DIR=/var/www/updates/telemetry \
    python3 publish_config.py --enabled false

产出 `config.json` 与 `config.json.sig`（同名 + .sig），由 nginx 静态提供，
客户端按 `docs/TELEMETRY_PROTOCOL.md` 的顺序校验：版本单调、有效期 ≤24h、
仅 https、签名对原始字节有效。

`--enabled true` 之前必须确认隐私说明已公示；否则客户端会把配置当无效处理。
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

DEFAULT_KEY = Path("/opt/rm-telemetry/keys/signing-key.pem")
DEFAULT_OUT = Path("/var/www/updates/telemetry")
VALIDITY_SECONDS = 12 * 60 * 60


def main() -> int:
    parser = argparse.ArgumentParser(description="签发并发布统计远程配置")
    parser.add_argument("--enabled", choices=["true", "false"], required=True)
    parser.add_argument("--key", type=Path, default=DEFAULT_KEY)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument(
        "--primary",
        default=os.environ.get("TELEMETRY_PRIMARY", ""),
        help="上报地址，例如 https://8.133.167.195/telemetry",
    )
    args = parser.parse_args()

    if not args.primary.startswith("https://"):
        print("::error::primary 必须是 https 地址", file=sys.stderr)
        return 1
    if not args.key.exists():
        print(f"::error::找不到私钥 {args.key}", file=sys.stderr)
        return 1

    args.out.mkdir(parents=True, exist_ok=True)
    target = args.out / "config.json"

    previous = 0
    if target.exists():
        try:
            previous = int(json.loads(target.read_text(encoding="utf-8")).get("version", 0))
        except Exception:
            previous = 0

    now = int(datetime.now(timezone.utc).timestamp())
    payload = {
        "version": previous + 1,
        "issued_at": now,
        "expires_at": now + VALIDITY_SECONDS,
        "enabled": args.enabled == "true",
        "primary": args.primary.rstrip("/"),
        "backup": None,
    }
    raw = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")

    # 用 openssl 命令行签：证书工具链本来就有，不必给运行镜像多装一个密码学库
    with tempfile.NamedTemporaryFile(suffix=".json", delete=False) as raw_file:
        raw_file.write(raw)
        raw_path = Path(raw_file.name)
    sig_path = raw_path.with_suffix(".sig.bin")
    try:
        result = subprocess.run(
            [
                "openssl", "dgst", "-sha256", "-sign", str(args.key),
                "-out", str(sig_path), str(raw_path),
            ],
            capture_output=True,
            text=True,
        )
        if result.returncode != 0:
            print(f"::error::openssl 签名失败：{result.stderr.strip()}", file=sys.stderr)
            return 1
        signature = sig_path.read_bytes()
    finally:
        raw_path.unlink(missing_ok=True)
        sig_path.unlink(missing_ok=True)

    target.write_bytes(raw)
    (args.out / "config.json.sig").write_text(
        base64.b64encode(signature).decode("ascii") + "\n", encoding="utf-8"
    )
    (args.out / "config.json").chmod(0o644)
    print(f"已发布 version={payload['version']} enabled={payload['enabled']} "
          f"expires_at={payload['expires_at']} -> {args.out}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
