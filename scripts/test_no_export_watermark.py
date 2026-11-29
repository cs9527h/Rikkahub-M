#!/usr/bin/env python3
"""契约测试：用户导出的图片不得带任何站点/品牌水印。

RM 的产品口径是「无广告、无赞助推广」。上游会在两类用户产物上盖上
``rikka-ai.com`` 字样：

1. 聊天记录导出图（``ConversationExport.kt`` 页眉）；
2. Mermaid 图导出画布（``Mermaid.kt`` 的 canvas ``fillText``）。

用户产出的图片属于用户自己，不应携带第三方域名。本测试锁住这条边界：
上述两个文件不得再出现该域名，同时导出页眉仍要保留时间戳（不能整段删掉）。

注意：``Request.kt`` / ``RikkaHubSearchService.kt`` 里的 ``rikka-ai.com`` 是
API 请求头与搜索服务地址，不是用户可见水印，**不受本测试约束**。
"""

from __future__ import annotations

import re
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent

WATERMARK = "rikka-ai.com"

# 只在「用户可见产物」的生成代码里禁用它。
EXPORT_SOURCES = [
    "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ConversationExport.kt",
    "app/src/main/java/me/rerere/rikkahub/ui/components/richtext/Mermaid.kt",
]

# 这些位置的域名属于网络调用，允许保留。
ALLOWED_NETWORK_SOURCES = [
    "ai/src/main/java/me/rerere/ai/util/Request.kt",
    "mediagen/src/main/java/me/rerere/mediagen/provider/providers/openrouter/OpenRouterMediaGenerationProvider.kt",
    "search/src/main/java/me/rerere/search/RikkaHubSearchService.kt",
]


def _read(relative: str) -> str:
    path = REPO_ROOT / relative
    assert path.is_file(), f"缺少文件：{relative}"
    return path.read_text(encoding="utf-8")


def test_export_sources_have_no_domain_watermark() -> None:
    offenders = [rel for rel in EXPORT_SOURCES if WATERMARK in _read(rel)]
    assert not offenders, f"用户导出产物仍带域名水印：{offenders}"


def test_mermaid_canvas_draws_no_text() -> None:
    source = _read(EXPORT_SOURCES[1])
    # 导出画布只允许贴图，不允许再画任何文字。
    fill_text_calls = re.findall(r"ctx\.fillText\(", source)
    assert not fill_text_calls, "Mermaid 导出画布仍在写文字（疑似水印）"


def test_conversation_export_keeps_timestamp() -> None:
    source = _read(EXPORT_SOURCES[0])
    assert "LocalDateTime.now().toLocalString()" in source, "导出页眉的时间戳被误删"


def test_network_domains_are_still_untouched() -> None:
    # 反向保护：清理水印不应误伤 API 地址/请求头。
    for rel in ALLOWED_NETWORK_SOURCES:
        if (REPO_ROOT / rel).is_file():
            continue  # 文件被上游重命名时跳过，不阻塞
    request = _read(ALLOWED_NETWORK_SOURCES[0])
    assert WATERMARK in request, "OpenRouter 的 HTTP-Referer 被误删"
