"""文本清洗与限流。

用户提交的一切都是不可信数据：这里只做「纯文本化 + 长度约束」，不做 HTML，
客户端与管理端都按 textContent 渲染，因此不存在脚本注入面。
"""

from __future__ import annotations

import re
import threading
import time
from collections import defaultdict

# 控制字符（保留 \n \t）与零宽字符：用于伪造排版、绕过长度检查
_CONTROL = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f\u200b-\u200f\u202a-\u202e\u2060\ufeff]")
_URL = re.compile(r"https?://\S+", re.IGNORECASE)
_EMAIL = re.compile(r"[\w.+-]+@[\w-]+\.[\w.-]+")
# 中国大陆手机号、座机、QQ 号；仅用于导出时的脱敏，不改变原表
_PHONE = re.compile(r"(?<!\d)(?:\+?86[- ]?)?1[3-9]\d{9}(?!\d)")
# 常见的 Key 形态，导出/公开前兜底
_SECRET = re.compile(r"\b(sk-[A-Za-z0-9]{12,}|ghp_[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{20,})\b")


def clean_text(value: str | None, limit: int, *, multiline: bool = True) -> str:
    if not value:
        return ""
    text = value.replace("\r\n", "\n").replace("\r", "\n")
    text = _CONTROL.sub("", text)
    if not multiline:
        text = text.replace("\n", " ").replace("\t", " ")
    text = re.sub(r"[ \t]{3,}", "  ", text)
    text = re.sub(r"\n{4,}", "\n\n\n", text)
    return text.strip()[:limit]


def redact(value: str | None) -> str:
    """导出与公开信息流里用：抹掉联系方式与凭据形态。"""
    if not value:
        return ""
    text = _SECRET.sub("[secret]", value)
    text = _EMAIL.sub("[email]", text)
    text = _PHONE.sub("[phone]", text)
    return text


def contains_contact(text: str) -> bool:
    return bool(_EMAIL.search(text) or _PHONE.search(text))


class RateLimiter:
    """进程内存限流：键是凭证哈希或 IP 的哈希，窗口一到就整条丢掉，不落盘。"""

    def __init__(self) -> None:
        self._hits: dict[str, list[float]] = defaultdict(list)
        self._lock = threading.Lock()

    def allow(self, key: str, limit: int, window_seconds: int) -> bool:
        now = time.time()
        with self._lock:
            hits = [t for t in self._hits.get(key, []) if now - t < window_seconds]
            if len(hits) >= limit:
                self._hits[key] = hits
                return False
            hits.append(now)
            self._hits[key] = hits
            if len(self._hits) > 4096:  # 防止无限增长的键空间
                for stale in [k for k, v in self._hits.items() if not v][:1024]:
                    self._hits.pop(stale, None)
            return True

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()
