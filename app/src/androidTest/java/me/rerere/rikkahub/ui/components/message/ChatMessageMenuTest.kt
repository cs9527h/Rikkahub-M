package me.rerere.rikkahub.ui.components.message

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.CustomTtsState
import me.rerere.tts.model.PlaybackState
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.uuid.Uuid

class ChatMessageMenuTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val deleted = mutableListOf<Uuid>()
    private val quoted = mutableListOf<String>()
    private var regenerateCount = 0

    private fun label(id: Int) = context.getString(id)

    /** 菜单里没有可用的朗读 provider，避免 Speak 项随环境变化 */
    private class SilentTtsState : CustomTtsState {
        override val isAvailable: StateFlow<Boolean> = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
        override val error: StateFlow<String?> = MutableStateFlow(null)
        override val currentChunk: StateFlow<Int> = MutableStateFlow(0)
        override val totalChunks: StateFlow<Int> = MutableStateFlow(0)
        override val playbackState: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
        override fun speak(text: String, flushCalled: Boolean) = Unit
        override fun stop() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun skipNext() = Unit
        override fun fastForward(ms: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun cleanup() = Unit
    }

    private fun show(message: UIMessage) {
        compose.setContent {
            val node = remember { MessageNode(messages = listOf(message)) }
            val settings = remember { Settings() }
            val ttsState = remember { SilentTtsState() }
            MaterialExpressiveTheme {
                CompositionLocalProvider(
                    LocalSettings provides settings,
                    LocalToaster provides rememberToasterState(),
                    LocalNavController provides remember { Navigator(mutableListOf()) },
                    LocalTTSState provides ttsState,
                ) {
                    ChatMessage(
                        node = node,
                        lastMessage = true,
                        onFork = {},
                        onRegenerate = { regenerateCount++ },
                        onEdit = {},
                        onQuote = { quoted += it },
                        onShare = {},
                        onDelete = { deleted += it.id },
                        onUpdate = {},
                    )
                }
            }
        }
    }

    /**
     * 只在 320dp 宽、200% 字号下渲染菜单正文。
     *
     * 弹窗宽度由窗口决定，测试里拿不到「320dp 窄屏」；把正文抽成 [ChatMessageActionsContent]
     * 之后可以直接给定宽度和字号，于是「窄屏 + 无障碍最大字号不截断、不重叠」变成可断言的
     * 布局事实，而不是靠人看截图。
     */
    private fun showContentAt(width: Dp, fontScale: Float, message: UIMessage = UIMessage.user("Synthetic question")) {
        compose.setContent {
            val node = remember { MessageNode(messages = listOf(message)) }
            val settings = remember { Settings() }
            val ttsState = remember { SilentTtsState() }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = density.density, fontScale = fontScale),
            ) {
                MaterialExpressiveTheme {
                    CompositionLocalProvider(
                        LocalSettings provides settings,
                        LocalToaster provides rememberToasterState(),
                        LocalNavController provides remember { Navigator(mutableListOf()) },
                        LocalTTSState provides ttsState,
                    ) {
                        Box(Modifier.size(width = width, height = 640.dp)) {
                            ChatMessageActionsContent(
                                message = message,
                                model = null,
                                onCopy = {},
                                onDelete = { deleted += message.id },
                                onEdit = {},
                                // 菜单的「引用」不带参数：按下的那一段由 ChatMessage 自己捕获
                                onQuote = {},
                                onShare = {},
                                onFork = {},
                                onSelectAndCopy = {},
                                onRegenerate = { regenerateCount++ },
                                onWebViewPreview = {},
                                onDismissRequest = {},
                            )
                        }
                    }
                }
            }
        }
    }

    private fun openMoreMenu() {
        compose.onNodeWithContentDescription(label(R.string.more_options)).performClick()
        compose.onNodeWithText(label(R.string.copy_all)).assertIsDisplayed()
    }

    /**
     * 读语义里的真实排版结果，判断文案有没有被横向挤掉。
     *
     * 只看 `didOverflowWidth`：这是「标签比可用宽度还长、被省略号吃掉」的准确信号；
     * `hasVisualOverflow` 还会因为行高/行数约束置位，在 200% 字号下不代表截断。
     * 顺便把排版数据打到 CI 日志里，下一次回归不用再猜。
     */
    private fun SemanticsNodeInteraction.textOverflowWidth(): Boolean {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val bounds = getUnclippedBoundsInRoot()
        results.forEach {
            println(
                "[menu-layout] text='" + it.layoutInput.text.text.replace('\n', ' ') +
                    "' size=${it.size.width}x${it.size.height}" +
                    " maxWidth=${it.layoutInput.constraints.maxWidth}" +
                    " lines=${it.lineCount}" +
                    " overflowW=${it.didOverflowWidth} overflowH=${it.didOverflowHeight}" +
                    " bounds=${bounds.left}..${bounds.right}",
            )
        }
        return results.any { it.didOverflowWidth }
    }

    private fun assertNoOverlap(vararg nodes: SemanticsNodeInteraction) {
        val bounds = nodes.map { it.getUnclippedBoundsInRoot() }
        bounds.indices.forEach { i ->
            (i + 1 until bounds.size).forEach { j ->
                val first = bounds[i]
                val second = bounds[j]
                val overlaps = first.left < second.right &&
                    second.left < first.right &&
                    first.top < second.bottom &&
                    second.top < first.bottom
                assertFalse("动作按钮互相重叠：$first / $second", overlaps)
            }
        }
    }

    @Test
    fun menuOffersFrequentActionsBeforeDangerousOnes() {
        // 用户反馈的两个硬约束一起验：常用动作直接可见、320dp + 200% 字号下不截断不重叠
        showContentAt(width = 320.dp, fontScale = 2f)

        val copy = compose.onNodeWithText(label(R.string.copy_all))
        val edit = compose.onNodeWithText(label(R.string.edit))
        val delete = compose.onNodeWithText(label(R.string.delete))
        copy.assertIsDisplayed()
        edit.assertIsDisplayed()
        delete.assertIsDisplayed()

        val copyTop = copy.getUnclippedBoundsInRoot().top
        val editTop = edit.getUnclippedBoundsInRoot().top
        val deleteTop = delete.getUnclippedBoundsInRoot().top
        assertTrue("copy must sit above or beside edit: $copyTop / $editTop", copyTop <= editTop)
        assertTrue("delete must sit below the frequent actions", editTop < deleteTop)

        // 紧凑动作行的前提：不重叠、不靠省略号把标签吞掉、不越出 320dp
        assertNoOverlap(copy, edit, delete)
        listOf(copy to R.string.copy_all, edit to R.string.edit, delete to R.string.delete).forEach { (node, id) ->
            assertFalse("${label(id)} 在窄屏大字号下被省略号截断", node.textOverflowWidth())
            val right = node.getUnclippedBoundsInRoot().right
            assertTrue("${label(id)} 越出 320dp 屏幕（right=$right）", right <= 320.dp)
        }

        // 折叠段默认不占屏幕：低频动作要先点「更多」才出现，展开后仍在删除之上
        compose.onNodeWithText(label(R.string.create_fork)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.more_options)).performClick()
        val fork = compose.onNodeWithText(label(R.string.create_fork))
        fork.assertIsDisplayed()
        assertTrue(
            "展开的低频动作必须落在删除之上，删除永远是最后一项",
            fork.getUnclippedBoundsInRoot().top < deleteTop,
        )
    }

    @Test
    fun deleteFromMenuRequiresConfirmationAndCancelKeepsTheMessage() {
        show(UIMessage.assistant("Synthetic answer"))
        openMoreMenu()
        // 删除不在「更多」里：它是常驻的最后一行，不随折叠段一起消失
        compose.onNodeWithText(label(R.string.delete)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.chat_page_delete_message_confirm)).assertIsDisplayed()
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }

        compose.onNodeWithText(label(R.string.cancel)).performClick()
        compose.runOnIdle { assertTrue(deleted.isEmpty()) }
        compose.onNodeWithText("Synthetic answer").assertIsDisplayed()

        openMoreMenu()
        compose.onNodeWithText(label(R.string.delete)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.confirm)).performClick()
        compose.runOnIdle { assertEquals(1, deleted.size) }
    }

    @Test
    fun regenerateOverUserMessageAsksFirstAndCancelRunsNothing() {
        show(UIMessage.user("Synthetic question"))
        openMoreMenu()
        // 重新生成是主操作行里的一项：不用展开「更多」就能点到
        compose.onNodeWithText(label(R.string.regenerate)).assertIsDisplayed().performClick()
        compose.onNodeWithText(label(R.string.regenerate_confirm_message)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, regenerateCount) }

        compose.onNodeWithText(label(R.string.cancel)).performClick()
        compose.runOnIdle { assertEquals(0, regenerateCount) }

        openMoreMenu()
        compose.onNodeWithText(label(R.string.regenerate)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.confirm)).performClick()
        compose.runOnIdle { assertEquals(1, regenerateCount) }
    }

    @Test
    fun longPressOpensTheSameMenuAndQuotesThePressedBubble() {
        show(UIMessage.user("Synthetic question"))
        // 长按气泡本体而不是正文节点：正文由 BetterSelectionContainer 接管长按并进入文本选择，
        // 选择浮层会一直占着 Compose 的空闲检测（实测 ComposeNotIdleException，run 47225012577）。
        compose.onNodeWithTag("chat_message_bubble").performTouchInput {
            longClick(Offset(8f, height / 2f))
        }

        // 长按打开的就是同一份菜单：主操作行、折叠段入口、删除都在
        compose.onNodeWithText(label(R.string.copy_all)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.more_options)).assertIsDisplayed()
        compose.onNodeWithText(label(R.string.delete)).performScrollTo().assertIsDisplayed()

        compose.onNodeWithText(label(R.string.chat_message_quote)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("Synthetic question"), quoted) }
    }
}
