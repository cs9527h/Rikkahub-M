package me.rerere.rikkahub.data.sync.importer

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset

/**
 * 第三方导出包导入侧的统一大小闸门。
 *
 * 旧实现先把整段条目读进内存（`readText()`）或把整个 SAF 流复制成临时文件，之后才做 JSON
 * 解析与大小判断：一个超大/损坏的导出会先把堆或缓存分区耗尽，再由解析层报错。这里在流式
 * 复制过程中按字节计数，超限立即失败，不把超限内容完整物化。
 */
internal object ImportArchiveLimits {
    /** 单个导出 JSON 条目的字节上限（与会话导入既有 JSON 字符上限对齐）。 */
    const val MAX_JSON_BYTES: Long = 64L * 1024 * 1024

    /** 第三方会话导出压缩包落地临时文件的字节上限。 */
    const val MAX_ARCHIVE_BYTES: Long = 256L * 1024 * 1024

    /** 流式读成字符串，超过 [maxBytes] 立即失败，不把超限内容完整物化。 */
    fun readBoundedText(
        input: InputStream,
        charset: Charset,
        maxBytes: Long = MAX_JSON_BYTES,
    ): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= maxBytes) { "导入文件内容超过大小上限" }
            output.write(buffer, 0, read)
        }
        // toString(Charset) 是 API 33，minSdk 26 走字符集名重载
        return output.toString(charset.name())
    }

    /** 流式复制到输出，超过 [maxBytes] 立即失败；返回实际写入字节数。 */
    fun copyBounded(input: InputStream, output: OutputStream, maxBytes: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= maxBytes) { "导入文件超过大小上限" }
            output.write(buffer, 0, read)
        }
        return total
    }
}
