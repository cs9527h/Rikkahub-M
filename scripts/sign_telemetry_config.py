#!/usr/bin/env python3
"""生成统计配置签名，或生成一对新的签名密钥。

私钥只在发布者本机与 CI secret 里；仓库只提交公钥和签名。

    # 1) 首次：生成密钥对（私钥默认落在仓库外）
    python3 scripts/sign_telemetry_config.py keygen --private-key ~/telemetry-signing.pem

    # 2) 改完 config/telemetry.json 后签名
    python3 scripts/sign_telemetry_config.py sign \
        --config config/telemetry.json \
        --private-key ~/telemetry-signing.pem

    # 3) 校验（CI 与本地都能跑，只需要公钥）
    python3 scripts/sign_telemetry_config.py verify \
        --config config/telemetry.json \
        --public-key config/telemetry-signing-public.pem

签名算法固定 RSA-3072 / SHA-256（PKCS#1 v1.5）：Android 从 API 1 起就有
`SHA256withRSA`，不需要额外密码学库，也不会在低版本设备上悄悄失效。
"""

from __future__ import annotations

import argparse
import base64
import json
import sys
from datetime import datetime, timezone
from pathlib import Path

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa

MAX_VALIDITY_SECONDS = 24 * 60 * 60
KEY_SIZE = 3072
KOTLIN_KEY_FILE = Path("telemetry/src/main/kotlin/me/rerere/telemetry/TelemetrySigningKey.kt")


def _kotlin_key_source(pem: str) -> str:
    return (
        'package me.rerere.telemetry\n'
        '\n'
        '/** 由 scripts/sign_telemetry_config.py keygen 生成。空串表示尚未配置签名公钥，\n'
        ' *  此时客户端把任何远程配置都判为无效，不会上报。 */\n'
        'const val TELEMETRY_SIGNING_PUBLIC_KEY_PEM: String = """' + pem.strip() + '"""\n'
    )


def keygen(private_key_path: Path, public_key_path: Path, kotlin_out: Path) -> int:
    repo_root = Path(__file__).resolve().parent.parent
    if private_key_path.resolve().is_relative_to(repo_root):
        print(f"::error::私钥不能落在仓库内：{private_key_path}", file=sys.stderr)
        return 1
    key = rsa.generate_private_key(public_exponent=65537, key_size=KEY_SIZE)
    private_key_path.parent.mkdir(parents=True, exist_ok=True)
    private_key_path.write_bytes(
        key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption(),
        )
    )
    private_key_path.chmod(0o600)
    public_key_path.parent.mkdir(parents=True, exist_ok=True)
    public_key_path.write_bytes(
        key.public_key().public_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PublicFormat.SubjectPublicKeyInfo,
        )
    )
    pem = public_key_path.read_text(encoding="utf-8")
    kotlin_out.parent.mkdir(parents=True, exist_ok=True)
    kotlin_out.write_text(_kotlin_key_source(pem), encoding="utf-8")
    print(f"私钥：{private_key_path}（不要提交，不要上传）")
    print(f"公钥：{public_key_path}（可提交）")
    print(f"Kotlin 常量：{kotlin_out}（随包内置，用于校验远程配置）")
    return 0


def validate_payload(payload: dict, now: float | None = None) -> list[str]:
    problems: list[str] = []
    now = now if now is not None else datetime.now(timezone.utc).timestamp()
    for field in ("version", "issued_at", "expires_at", "enabled"):
        if field not in payload:
            problems.append(f"缺少字段 {field}")
    if problems:
        return problems
    if not isinstance(payload["version"], int) or payload["version"] < 1:
        problems.append("version 必须是正整数")
    if not isinstance(payload["enabled"], bool):
        problems.append("enabled 必须是布尔值")
    issued, expires = payload["issued_at"], payload["expires_at"]
    if not isinstance(issued, int) or not isinstance(expires, int):
        problems.append("issued_at/expires_at 必须是整数时间戳")
    else:
        if expires <= issued:
            problems.append("expires_at 必须晚于 issued_at")
        if expires - issued > MAX_VALIDITY_SECONDS:
            problems.append("有效期不得超过 24 小时")
        if not (issued <= now < expires):
            problems.append("配置当前不在有效期内")
    for field in ("primary", "backup"):
        value = payload.get(field)
        if value is None:
            continue
        if not isinstance(value, str) or not value.startswith("https://"):
            problems.append(f"{field} 必须是 https 地址")
            continue
        host = value.split("://", 1)[1].split("/", 1)[0]
        if ":" in host and not host.endswith(":443"):
            problems.append(f"{field} 端口必须是 443，收到 {host}")
    if not payload.get("primary") and not payload.get("backup"):
        problems.append("primary 与 backup 不能同时为空")
    return problems


def sign(config_path: Path, private_key_path: Path) -> int:
    raw = config_path.read_bytes()
    payload = json.loads(raw)
    problems = validate_payload(payload)
    if problems:
        for problem in problems:
            print(f"::error::{problem}", file=sys.stderr)
        return 1
    key = serialization.load_pem_private_key(private_key_path.read_bytes(), password=None)
    signature = key.sign(raw, padding.PKCS1v15(), hashes.SHA256())
    sig_path = config_path.with_suffix(config_path.suffix + ".sig")
    sig_path.write_text(base64.b64encode(signature).decode("ascii") + "\n", encoding="utf-8")
    print(f"已签名：{sig_path}（{len(signature)} 字节）")
    return 0


def verify(config_path: Path, public_key_path: Path) -> int:
    raw = config_path.read_bytes()
    sig_path = config_path.with_suffix(config_path.suffix + ".sig")
    if not sig_path.exists():
        print(f"::error::缺少签名文件 {sig_path}", file=sys.stderr)
        return 1
    key = serialization.load_pem_public_key(public_key_path.read_bytes())
    try:
        key.verify(base64.b64decode(sig_path.read_text()), raw, padding.PKCS1v15(), hashes.SHA256())
    except InvalidSignature:
        print("::error::签名校验失败（配置被改过或密钥不匹配）", file=sys.stderr)
        return 1
    problems = validate_payload(json.loads(raw))
    for problem in problems:
        print(f"::error::{problem}", file=sys.stderr)
    return 1 if problems else 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description="统计配置签名工具")
    sub = parser.add_subparsers(dest="command", required=True)

    keygen_parser = sub.add_parser("keygen")
    keygen_parser.add_argument("--private-key", type=Path, default=Path.home() / "telemetry-signing.pem")
    keygen_parser.add_argument(
        "--public-key",
        type=Path,
        default=Path("config/telemetry-signing-public.pem"),
    )
    keygen_parser.add_argument("--kotlin-out", type=Path, default=KOTLIN_KEY_FILE)

    sign_parser = sub.add_parser("sign")
    sign_parser.add_argument("--config", type=Path, default=Path("config/telemetry.json"))
    sign_parser.add_argument("--private-key", type=Path, required=True)

    verify_parser = sub.add_parser("verify")
    verify_parser.add_argument("--config", type=Path, default=Path("config/telemetry.json"))
    verify_parser.add_argument(
        "--public-key",
        type=Path,
        default=Path("config/telemetry-signing-public.pem"),
    )

    args = parser.parse_args(argv)
    if args.command == "keygen":
        return keygen(args.private_key, args.public_key, args.kotlin_out)
    if args.command == "sign":
        return sign(args.config, args.private_key)
    return verify(args.config, args.public_key)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
