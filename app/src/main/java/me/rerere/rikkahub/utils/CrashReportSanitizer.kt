package me.rerere.rikkahub.utils

/**
 * 崩溃报告在**设备上**先脱敏，再走「用户主动提交的反馈」通道上传。
 *
 * 为什么不复用 `/v1/diagnostics`：那条通道是匿名技术统计，服务端 `rm-diag-1`
 * 是白名单 + `extra="forbid"`，既没有 `crash` 字段，也不允许空的 `metrics`；
 * 2.1.0 客户端把原始堆栈塞进去，安全模式下必然 400。放宽白名单等于把自由文本
 * 放进匿名统计，隐私边界就没了。
 *
 * 这里只保留排障必需的信息：异常类型、脱敏后的 message、应用自身栈帧、
 * 少量框架帧与指纹；路径、URL、邮箱、长引号内容、线程名一律不出现。
 */
enum class CrashStage(val wire: String, val label: String) {
    STARTUP("startup", "启动阶段（首帧前）"),
    RUNTIME("runtime", "运行期间"),
    UNKNOWN("unknown", "未知阶段"),
}

data class CrashReport(
    val stage: CrashStage,
    val appVersion: String,
    val versionCode: Int,
    val sdkMajor: Int,
    val abi: String,
    val errorCode: String,
    val fingerprint: String,
    val sanitizedStack: String,
) {
    fun title(): String = "崩溃报告 · ${stage.label} · $appVersion ($versionCode)".take(80)

    fun body(): String {
        val header = buildString {
            appendLine("崩溃阶段：${stage.label}")
            appendLine("应用版本：$appVersion ($versionCode) · Android SDK $sdkMajor · $abi")
            appendLine("崩溃分类：$errorCode")
            appendLine("崩溃指纹：$fingerprint")
            appendLine("说明：堆栈已在设备上脱敏，不含聊天内容、账号、文件路径或设备标识。")
            appendLine()
            appendLine("脱敏堆栈：")
        }
        val room = MAX_BODY_CHARS - header.length
        return header + sanitizedStack.take(room.coerceAtLeast(200))
    }

    companion object {
        /** 与服务端 `feedback.max_body_chars` 对齐（默认 4000），留 100 字余量。 */
        const val MAX_BODY_CHARS = 3_900
    }
}

object CrashReportSanitizer {
    private const val MAX_STACK_CHARS = 2_600
    private const val MAX_APP_FRAMES = 12
    private const val MAX_FRAMEWORK_FRAMES = 6

    /** 出现这些片段的一律不进入报告：绝对路径、URI、URL、邮箱。 */
    private val UNSAFE = Regex("(/data/|/storage/|/sdcard/|/system/|content://|file://|https?://|@[A-Za-z0-9.]+)")
    private val QUOTED = Regex("\"([^\"]{9,})\"")
    private val FRAME_LOCATION = Regex("\\(([^)]*)\\)")

    fun build(
        raw: String,
        stage: CrashStage,
        appVersion: String,
        versionCode: Int,
        sdkMajor: Int,
        abi: String,
    ): CrashReport {
        val stack = sanitizeStack(raw)
        return CrashReport(
            stage = stage,
            appVersion = appVersion.take(20),
            versionCode = versionCode,
            sdkMajor = sdkMajor,
            abi = abi.lowercase().take(20),
            errorCode = classifyCrash(raw).wire,
            fingerprint = crashFingerprint(stack),
            sanitizedStack = stack,
        )
    }

    /** 只保留异常头 + 应用栈帧 + 少量框架帧；输出可直接给人看，也可安全落服务端。 */
    internal fun sanitizeStack(raw: String): String {
        val heads = mutableListOf<String>()
        val appFrames = mutableListOf<String>()
        val frameworkFrames = mutableListOf<String>()

        raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            when {
                line.startsWith("Thread:") -> Unit // 线程名可能是业务/用户可写的，不上报
                line.startsWith("Suppressed:") -> Unit
                line.startsWith("at ") -> {
                    val frame = normalizeFrame(line.removePrefix("at ")) ?: return@forEach
                    if (isAppFrame(frame)) {
                        if (appFrames.size < MAX_APP_FRAMES) appFrames += frame
                    } else if (frameworkFrames.size < MAX_FRAMEWORK_FRAMES) {
                        frameworkFrames += frame.substringBefore("(")
                    }
                }
                line.startsWith("Caused by:") -> {
                    val cls = line.removePrefix("Caused by:").substringBefore(':').trim()
                    if (cls.isNotBlank()) heads += "Caused by: ${cls.take(160)}"
                }
                line.startsWith("...") -> heads += line.take(20)
                else -> {
                    val head = normalizeHead(line) ?: return@forEach
                    heads += head
                }
            }
        }

        val text = buildString {
            heads.take(6).forEach { appendLine(it) }
            appFrames.forEach { appendLine("at $it") }
            frameworkFrames.forEach { appendLine("at $it") }
        }.trim()
        return if (text.isBlank()) "none" else text.take(MAX_STACK_CHARS)
    }

    /** 异常头只留类型 + 脱敏后的 message。 */
    private fun normalizeHead(line: String): String? {
        val cls = line.substringBefore(':').trim()
        if (cls.isBlank() || cls.contains(' ')) return null
        val message = line.substringAfter(':', "").trim()
        if (message.isBlank() || UNSAFE.containsMatchIn(message)) return cls.take(160)
        val safe = message.replace(QUOTED, "\"<省略>\"").take(120)
        return "$cls: $safe".take(200)
    }

    /** `Class.method(File.kt:42)`：丢掉目录，只留文件名与行号。 */
    private fun normalizeFrame(frame: String): String? {
        val name = frame.substringBefore('(').trim()
        if (name.isBlank() || name.contains(' ') || UNSAFE.containsMatchIn(name)) return null
        val location = FRAME_LOCATION.find(frame)?.groupValues?.get(1).orEmpty()
            .substringAfterLast('/')
            .trim()
        return if (location.isBlank() || UNSAFE.containsMatchIn(location)) {
            name.take(160)
        } else {
            "$name(${location.take(60)})".take(220)
        }
    }

    private fun isAppFrame(frame: String): Boolean {
        val name = frame.substringBefore('(')
        return name.startsWith("me.rerere.") || name.startsWith("com.termux.")
    }
}
