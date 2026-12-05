package me.rerere.rikkahub.data.feedback

import android.content.Context
import me.rerere.rikkahub.utils.CrashReport
import java.io.IOException

/** 上传成功后的回执：编号可在「我的反馈」里继续查看状态或删除。 */
data class CrashReportReceipt(
    val publicId: String,
    val hint: String = "已提交，可在「设置 → 帮助与反馈 → 我的」查看进度",
)

class CrashReportUploadException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * 崩溃报告上传：走**用户主动提交的反馈**通道，而不是匿名技术统计。
 *
 * 1. 报告在设备上已由 [me.rerere.rikkahub.utils.CrashReportSanitizer] 脱敏；
 * 2. 服务端存的是脱敏文本，管理员可在现有反馈后台直接查看；
 * 3. 用户拿到 `public_id`，可在「我的反馈」里看到状态、补充说明或删除。
 *
 * 这条通道不依赖匿名统计开关：用户点「上传崩溃报告」并确认内容，本身就是一次
 * 明确的、可见的提交；而 `/v1/diagnostics` 的匿名批量上报仍严格受统计开关约束。
 */
class CrashReportUploader(
    private val repository: FeedbackRepository,
) {
    constructor(context: Context) : this(FeedbackRepository(context))

    suspend fun upload(report: CrashReport): Result<CrashReportReceipt> {
        val policy = repository.policy().getOrNull()
        val draft = FeedbackDraft(
            category = FeedbackCategory.BUG,
            title = report.title(),
            body = report.body(),
            visibilityPublic = false,
            attachDiagnostics = false,
        )
        return repository.submit(draft, policy).fold(
            onSuccess = { response ->
                Result.success(CrashReportReceipt(publicId = response.publicId))
            },
            onFailure = { error ->
                Result.failure(CrashReportUploadException(describe(error), error))
            },
        )
    }

    private fun describe(error: Throwable): String = when (error) {
        is FeedbackApiException -> when {
            error.status == 413 -> "报告超过服务端大小上限（HTTP 413）"
            error.status == 422 -> "服务端拒绝了报告内容（HTTP 422）：${error.detail.ifBlank { "字段校验未通过" }}"
            error.status == 429 -> "提交过于频繁，请稍后再试（HTTP 429）"
            error.status == 401 || error.status == 403 -> "服务端拒绝写入（HTTP ${error.status}）"
            error.status >= 500 -> "服务端暂时不可用（HTTP ${error.status}）"
            else -> "服务端返回 HTTP ${error.status}"
        }
        is IllegalArgumentException -> "报告内容不合法：${error.message ?: "长度或字段不符"}"
        is IOException -> "网络不可用，请检查网络后重试"
        else -> error.message?.take(160) ?: "未知错误"
    }

    companion object {
        /** 供安全模式展示的固定说明，避免 UI 自己拼隐私口径。 */
        fun privacyNotice(appVersion: String): String =
            "将上传：崩溃阶段、版本 $appVersion、Android 版本、ABI、崩溃分类、指纹与脱敏堆栈。\n" +
                "不会上传：聊天内容、账号、联系方式、文件路径、设备标识或原始日志文件。"
    }
}
