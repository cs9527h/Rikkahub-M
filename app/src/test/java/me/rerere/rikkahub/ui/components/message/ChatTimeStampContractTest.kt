package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 时间戳必须单行的规格契约（2.3.4）。
 *
 * 实机回归的成因很朴素：2.3.2 为了让 200% 字号下的长日期「有地方放」，把 `maxLines` 给了 2，
 * 于是跨天的完整年月日折成两行，操作行从单行高变两行高，图标被挤得上下不齐。
 * 这里把「先保证单行、放不下就降级文案」钉死，防止下次又为了让日期更完整把行数调回去。
 */
class ChatTimeStampContractTest {

    private val sourcesRoot = "src/main/java/me/rerere/rikkahub/ui/components/message"
    private val actions by lazy { File("$sourcesRoot/ChatMessageActions.kt").readText() }
    private val hierarchy by lazy { File("$sourcesRoot/ChatMessageVisualHierarchy.kt").readText() }

    /** 只截时间戳组件本体：同一个文件里别处的按钮文案允许两行，不在守卫范围。 */
    private val timestampBody: String by lazy {
        val start = actions.indexOf("private fun ChatMessageTimeStamp(")
        val end = actions.indexOf("fun pickTimeLabel(")
        require(start in 0 until end) { "找不到 ChatMessageTimeStamp 组件本体" }
        actions.substring(start, end)
    }

    @Test
    fun timestampIsPinnedToOneLineWithoutWrapping() {
        assertTrue(
            "时间戳必须 maxLines = 1",
            timestampBody.contains("maxLines = 1,"),
        )
        assertTrue(
            "时间戳必须 softWrap = false",
            timestampBody.contains("softWrap = false,"),
        )
        assertFalse(
            "时间戳不允许再出现 maxLines = 2（2.3.2 的两行就是这次回归的成因）",
            timestampBody.contains("maxLines = 2"),
        )
    }

    @Test
    fun specRegistersTheSingleLineRuleAndTheTruncationOrder() {
        val assistant = ChatMessageVisualHierarchy.specFor(MessageRole.ASSISTANT)
        val user = ChatMessageVisualHierarchy.specFor(MessageRole.USER)
        assertEquals("时间戳行数上限必须是 1", 1, assistant.timeStampMaxLines)
        assertEquals("时间戳行数上限必须是 1", 1, user.timeStampMaxLines)
        assertEquals(
            "裁剪顺序：先丢年份、再丢日期、最后只留时刻",
            listOf("year", "date", "time"),
            assistant.timeStampTruncationOrder,
        )
        assertTrue(hierarchy.contains("val timeStampMaxLines: Int"))
    }

    @Test
    fun widthShortageFallsBackInsteadOfWrapping() {
        // 降级靠 TextMeasurer 挑候选，而不是靠 Text 自己折行或省略号
        assertTrue(actions.contains("rememberTextMeasurer()"))
        assertTrue(actions.contains("fun pickTimeLabel("))
        assertTrue(
            "候选表全部放不下时退回最后一条（HH:mm）",
            actions.contains("?: labels.last()"),
        )
        assertTrue(
            "时间文本宽度由可用约束决定，不允许无界测量后强行显示",
            actions.contains("constraints.maxWidth"),
        )
    }

    @Test
    fun timeComesFromTheSharedFormatterNotALocalPattern() {
        // 「已存在的时间格式工具能复用就复用」：候选串由 utils/TimeUtil.kt 的 chatTimeLabels 产出
        assertTrue(actions.contains("chatTimeLabels("))
        assertFalse("不要在 UI 里就地写 HH:mm 之类的格式串", actions.contains("ofPattern(\"HH:mm"))
    }
}
