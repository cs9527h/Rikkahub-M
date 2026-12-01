package me.rerere.rikkahub.ui.components.message

/**
 * 流式文本的纯状态机：上游到得再快，显示值每次 tick 只追到最新完整字符串，
 * 不会截断、不会丢尾部；停止流式时直接对齐最终文本。
 *
 * 单独抽出来是为了能在 JVM 上压测“高速 chunk、慢 tick、最后一段在 tick 之间结束”这些边界，
 * 而不是只靠肉眼看界面。
 */
internal class StreamingTextSampler(initial: String = "") {
    var current: String = initial
        private set
    private var latest: String = initial

    /** 收到上游新文本；[streaming] 为 false 时立即完成，返回完整文本。 */
    fun accept(text: String, streaming: Boolean): String {
        latest = text
        if (!streaming) current = text
        return current
    }

    /** 到显示节拍；返回是否发生了变化。 */
    fun tick(): Boolean {
        if (current == latest) return false
        current = latest
        return true
    }

    /** 停止流式或切换到另一条消息时强制对齐。 */
    fun finish(text: String = latest): String {
        latest = text
        current = text
        return current
    }
}
