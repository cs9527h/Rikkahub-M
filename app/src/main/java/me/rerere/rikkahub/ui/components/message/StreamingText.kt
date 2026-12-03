package me.rerere.rikkahub.ui.components.message

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.uuid.Uuid

/**
 * 流式输出时把文本更新限到约 20fps，结束后立刻返回完整文本。
 *
 * 模型每个 token 都会推一次状态，如果直接把新字符串交给 Markdown，整段内容会按 token
 * 重新解析、重新排版，长回复时主线程被解析占满。这里只改变「显示节奏」，不丢内容：
 * 最后一次采样之后如果停止生成，[streaming] 变 false 会立即使用完整原文。
 */
@Composable
internal fun rememberThrottledStreamingText(
    text: String,
    streaming: Boolean,
    intervalMillis: Long = 50L,
    messageId: Uuid? = null,
): String {
    if (!streaming) return text
    val latest by rememberUpdatedState(text)
    // Regeneration can change the selected message while its node stays in the same lazy row.
    val sampler = remember(messageId) { StreamingTextSampler(text) }
    var displayed by remember(messageId) { mutableStateOf(text) }
    LaunchedEffect(streaming, messageId) {
        while (isActive) {
            delay(intervalMillis)
            // 定时取最新值：上游停止变化后也能把最后一小段补上，不依赖 Flow 的尾部语义
            sampler.accept(latest, streaming = true)
            if (sampler.tick()) displayed = sampler.current
        }
    }
    return displayed
}
