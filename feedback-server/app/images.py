"""图片校验与重编码。

规则（#695「上传接口实施容量、类型、实际图片内容验证」）：

- 只认真正能解码的图片；扩展名与 Content-Type 都不作为依据。
- 一律用 Pillow 重新编码为 JPEG，EXIF、ICC、XMP、GPS 全部丢弃。
- 长边压到 2048 px、质量 82：截图里的文字仍然可读，体积可控。
- 落盘用 32 字节随机名，路径不进 API，只能通过鉴权后的读接口拿到。
"""

from __future__ import annotations

import io
import secrets

from PIL import Image, ImageOps

MAX_IMAGES = 9
MAX_IMAGE_BYTES = 2 * 1024 * 1024
MAX_TOTAL_BYTES = 8 * 1024 * 1024
MAX_EDGE = 2048
ALLOWED_FORMATS = {"JPEG", "PNG", "WEBP", "GIF", "BMP", "HEIF", "AVIF"}


class ImageRejected(ValueError):
    """用户可读的拒绝原因，直接回给客户端。"""


def normalize(raw: bytes) -> tuple[bytes, str, int, int]:
    """返回 (jpeg_bytes, mime, width, height)；不合格就抛 ImageRejected。"""
    if not raw:
        raise ImageRejected("图片为空")
    if len(raw) > MAX_IMAGE_BYTES:
        raise ImageRejected("单张图片不能超过 2 MB")
    try:
        with Image.open(io.BytesIO(raw)) as probe:
            fmt = (probe.format or "").upper()
            if fmt not in ALLOWED_FORMATS:
                raise ImageRejected("不支持的图片格式")
            probe.verify()  # 结构校验，截断/伪造文件在这里就会失败
        with Image.open(io.BytesIO(raw)) as image:
            image = ImageOps.exif_transpose(image) or image
            if image.mode in ("RGBA", "LA", "P"):
                background = Image.new("RGB", image.size, (255, 255, 255))
                converted = image.convert("RGBA")
                background.paste(converted, mask=converted.split()[-1])
                image = background
            else:
                image = image.convert("RGB")
            if max(image.size) > MAX_EDGE:
                image.thumbnail((MAX_EDGE, MAX_EDGE), Image.LANCZOS)
            out = io.BytesIO()
            image.save(out, format="JPEG", quality=82, optimize=True, progressive=True)
            data = out.getvalue()
            return data, "image/jpeg", image.width, image.height
    except ImageRejected:
        raise
    except Exception as exc:  # PIL 的各种解析异常统一成一句人话
        raise ImageRejected("图片无法解析") from exc


def new_name() -> str:
    return secrets.token_hex(16) + ".jpg"
