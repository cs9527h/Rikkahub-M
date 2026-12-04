package me.rerere.rikkahub.data.feedback

import android.os.Build
import me.rerere.rikkahub.BuildConfig
import java.util.Locale

/**
 * 「可选附带的技术诊断」（#695）。
 *
 * 契约要求 `diagnostics` 是**扁平的白名单标量 map**（服务端会再筛一遍，≤40 项）。
 * 这里只放构建/运行环境常量：不含设备型号、序列号、安装 ID、IP；
 * **不读取**聊天记录、记忆、日志、剪贴板或任何文件。
 *
 * 发送前必须把 [preview] 的结果原样展示给用户确认（见 FeedbackSubmitSection），
 * 用户不勾选就一个字段都不发。
 */
object FeedbackDiagnostics {
    /** 白名单键名。改这里必须同步改 [describe]，单测校验字段与顺序。 */
    val FIELDS: List<String> = listOf(
        "app_version",
        "version_code",
        "android_release",
        "sdk_major",
        "abi",
        "locale",
        "theme",
    )

    /**
     * 当前进程的白名单值。纯数据组装：不碰存储、不碰 Context（[BuildConfig] 是编译期常量）。
     */
    fun describe(darkTheme: Boolean): Map<String, String> = linkedMapOf(
        "app_version" to BuildConfig.VERSION_NAME,
        "version_code" to BuildConfig.VERSION_CODE.toString(),
        "android_release" to Build.VERSION.RELEASE.orEmpty(),
        "sdk_major" to Build.VERSION.SDK_INT.toString(),
        "abi" to Build.SUPPORTED_ABIS.firstOrNull().orEmpty(),
        "locale" to Locale.getDefault().toLanguageTag(),
        "theme" to if (darkTheme) "dark" else "light",
    )

    /**
     * 给用户看的那份预览。就是将要发送的全部内容，逐行展开，不多不少。
     * 纯函数：JVM 单测直接断言，防止以后有人偷偷往白名单里塞设备型号。
     */
    fun preview(values: Map<String, String>): String = buildString {
        append("将附带以下 ${values.size} 项环境信息（无聊天内容、记忆、日志、剪贴板、文件）：\n")
        values.entries.forEachIndexed { index, (key, value) ->
            append(key).append(": ").append(value.ifBlank { "未知" })
            if (index != values.size - 1) append('\n')
        }
    }
}
