package me.rerere.ai.util

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 工具失败时交给模型的文案。
 *
 * 旧实现把 `e.message` 和 `e.stackTraceToString()` 原样写进工具结果：异常 message 可能带着
 * 供应商响应体、URL 查询串、设备路径甚至密钥，堆栈又把内部类名/行号整段送进上下文。
 * 这里只保留「可行动的分类 + 异常类型」，细节走 [me.rerere.common.util.formatExceptionForLog] 进日志。
 *
 * 纯函数、不读日志、不依赖 Android，便于单测。
 */
fun toolFailureMessage(toolName: String, error: Throwable): String {
    val safeName = safeToolName(toolName)
    val type = error.javaClass.simpleName.ifBlank { "Exception" }
    val hint = classify(error)
    return "Tool \"$safeName\" failed: ${hint.reason}. ${hint.action} [type=$type]".take(MAX_MESSAGE)
}

/** 工具名不在本轮可用列表里：调用方拼错了或这一轮没有启用，重发同样的调用不会成功。 */
fun toolNotFoundMessage(toolName: String): String =
    "Tool \"${safeToolName(toolName)}\" failed: not found in this turn. Refresh the tool list before calling it again."

/** MCP 连接不可用：会话已断或还没完成握手，重发调用不会成功。 */
fun mcpUnavailableMessage(toolName: String): String =
    "Tool \"${safeToolName(toolName)}\" failed: the MCP server is not connected. Reconnect it in Settings, then retry."

/**
 * 上一次运行在工具执行中途被中断（进程被杀、用户停止），结果没有落盘。
 *
 * 这类工具可能已经生效，重跑一次会把写文件、支付点击或远端调用做两遍，所以只报告、不自动重试。
 */
fun toolInterruptedMessage(toolName: String): String =
    "Tool \"${safeToolName(toolName)}\" did not finish: the previous run was interrupted before its result was saved. " +
        "It may already have taken effect, so check the current state before calling it again."

/** 参数不是合法 JSON：不复制原文（可能含用户数据），只说明要修参数。 */
fun toolArgumentsMessage(toolName: String): String =
    "Tool \"${safeToolName(toolName)}\" failed: arguments are not valid JSON. Fix the arguments and retry."

private fun safeToolName(toolName: String): String =
    toolName.takeIf { it.length in 1..MAX_TOOL_NAME && TOOL_NAME.matches(it) } ?: "tool"

/** 分类：说清楚「哪一类失败」以及用户/模型能做什么，不复制异常正文。 */
private data class FailureHint(val reason: String, val action: String)

private fun classify(error: Throwable): FailureHint = when (error) {
    is HttpException -> when (val code = error.statusCode) {
        401, 403 -> FailureHint(
            "authorization required (HTTP $code)",
            "The credential was rejected; ask the user to re-authorize this server or update its key, then retry.",
        )
        404 -> FailureHint("endpoint or tool not found (HTTP 404)", "Check the tool name and server base URL before retrying.")
        408, 504 -> FailureHint(
            "server timed out (HTTP $code)",
            "Retry once; if it repeats, the server is slow or unreachable.",
        )
        429 -> FailureHint(
            "rate limited (HTTP 429)",
            if (error.retryable) "Wait for the rate limit window, then retry." else "This credential has no quota for this endpoint; retrying will not help.",
        )
        400, 422 -> FailureHint("request rejected as invalid (HTTP $code)", "Fix the tool arguments; repeating the same call will fail again.")
        else -> if (code != null && code in 500..599) {
            FailureHint("server error (HTTP $code)", "Retry later; the remote server is unhealthy.")
        } else {
            FailureHint("request failed${code?.let { " (HTTP $it)" } ?: ""}", "Retry once; if it repeats, check the server configuration.")
        }
    }
    is SocketTimeoutException -> FailureHint("timed out", "Retry once; if it repeats, the network or server is too slow.")
    is UnknownHostException, is ConnectException -> FailureHint("network unreachable", "Check connectivity and the server address, then retry.")
    is IOException -> FailureHint("connection failed", "Check connectivity and the server address, then retry.")
    is IllegalArgumentException, is IllegalStateException -> FailureHint(
        "invalid arguments or state",
        "The call was rejected before execution; fix the arguments or refresh the tool list.",
    )
    is SecurityException -> FailureHint("permission denied", "This tool needs a permission the app does not have; ask the user to grant it.")
    else -> FailureHint("unexpected error", "Report the error type to the user instead of repeating the call.")
}

private const val MAX_TOOL_NAME = 64
private const val MAX_MESSAGE = 320
private val TOOL_NAME = Regex("[A-Za-z0-9_.:-]+")
