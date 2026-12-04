package me.rerere.rikkahub.ui.a11y

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.MutableStateFlow
import me.rerere.asr.ASRState
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.ui.components.ai.ChatInput
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.CustomAsrState
import me.rerere.rikkahub.ui.pages.chat.ChatHistoryTopBarButton
import me.rerere.rikkahub.ui.pages.chat.ConversationItem
import me.rerere.rikkahub.ui.pages.chat.NewChatTopBarButton
import me.rerere.rikkahub.ui.pages.memory.MemoryRow
import me.rerere.ui.toast.rememberToasterState
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.uuid.Uuid

/**
 * RM-021：200% 字号与 48dp 命中区域从「聊天输入区」扩到设置页、会话列表、聊天页、记忆页。
 *
 * 断言口径和 [LargeFontAccessibilityTest] 一致：
 * - 主要控件的**真实命中区域**（不是视觉尺寸）≥ [AccessibilityPolicy.MIN_TOUCH_TARGET_DP]；
 * - 可在读屏里听见的语义：可点整行是 `Role.Button`，图标按钮有 `contentDescription`；
 * - 200% 字号下标题是**换行**而不是被省略号截断——用「同一组件里短标题 vs 长标题的
 *   文字高度比」来判断：长标题若被截成一行，高度与短标题相同；换行后高度成倍增加。
 *
 * 注意：这是自动化语义与字号断言，**不等同于**用 TalkBack 真机人工验收。
 */
@RunWith(AndroidJUnit4::class)
class LargeFontPageCoverageTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val shortTitle = "短标题"
    private val longTitle = "这一条标题很长很长很长很长很长很长，用来验证大字号下会换行而不被省略号吃掉"
    private val shortBody = "短正文第一行"

    @Test
    fun chatTopBarButtonsAnnounceTheLocalizedActionAndDispatchTheRightCallback() {
        val configuration = Configuration(context.resources.configuration).apply {
            setLocale(Locale.SIMPLIFIED_CHINESE)
        }
        val chineseContext = context.createConfigurationContext(configuration)
        var openedHistory = 0
        var createdChat = 0

        setContentAt(2f) {
            CompositionLocalProvider(
                LocalContext provides chineseContext,
                LocalConfiguration provides configuration,
            ) {
                Column {
                    ChatHistoryTopBarButton(onClick = { openedHistory++ })
                    NewChatTopBarButton(onClick = { createdChat++ })
                }
            }
        }

        compose.onNode(hasContentDescription("聊天历史") and hasClickAction())
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle {
            assertEquals(1, openedHistory)
            assertEquals(0, createdChat)
        }

        compose.onNode(hasContentDescription("新聊天") and hasClickAction())
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle {
            assertEquals(1, openedHistory)
            assertEquals(1, createdChat)
        }
    }

    @Test
    fun conversationRowMeetsTheTouchTargetAndAnnouncesItselfAsAButton() {
        setContentAt(1f) { ConversationRow(title = longTitle) }

        val row = compose.onNode(hasText(longTitle) and hasClickAction()).assertIsDisplayed()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val bounds = row.getUnclippedBoundsInRoot()
        assertTrue(
            "会话列表整行点击区域应 ≥48dp，实际 $bounds",
            bounds.right - bounds.left >= minTarget() && bounds.bottom - bounds.top >= minTarget(),
        )
    }

    @Test
    fun conversationTitleWrapsInsteadOfEllipsizingAtTwoHundredPercent() {
        setContentAt(2f) {
            Column {
                ConversationRow(title = shortTitle)
                ConversationRow(title = longTitle)
            }
        }

        assertWrapsInsteadOfEllipsizing(shortTitle, longTitle, "会话列表标题")
    }

    @Test
    fun memoryRowMeetsTheTouchTargetAndWrapsAtTwoHundredPercent() {
        setContentAt(2f) {
            Column {
                MemoryRow(memory = memory("短标题"), onOpen = {})
                MemoryRow(memory = memory(longTitle), onOpen = {})
            }
        }

        val row = compose.onNode(hasText("短标题") and hasClickAction()).assertIsDisplayed()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val bounds = row.getUnclippedBoundsInRoot()
        assertTrue(
            "记忆条目整行点击区域应 ≥48dp，实际 $bounds",
            bounds.right - bounds.left >= minTarget() && bounds.bottom - bounds.top >= minTarget(),
        )

        assertWrapsInsteadOfEllipsizing("短标题", longTitle, "记忆条目标题")
    }

    @Test
    fun settingRowsMeetTheTargetAndWrapLongLabelsAtTwoHundredPercent() {
        setContentAt(2f) {
            Column {
                CardGroup {
                    item(
                        onClick = {},
                        headlineContent = { Text(shortTitle) },
                        supportingContent = { Text(shortBody) },
                    )
                }
                CardGroup {
                    item(
                        onClick = {},
                        headlineContent = { Text(longTitle) },
                        supportingContent = { Text(shortBody) },
                    )
                }
            }
        }

        val row = compose.onNode(hasText(shortTitle) and hasClickAction()).assertIsDisplayed()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val bounds = row.getUnclippedBoundsInRoot()
        assertTrue(
            "设置页整行点击区域应 ≥48dp，实际 $bounds",
            bounds.right - bounds.left >= minTarget() && bounds.bottom - bounds.top >= minTarget(),
        )

        assertWrapsInsteadOfEllipsizing(shortTitle, longTitle, "设置页条目标题")
    }

    @Test
    fun chatComposerActionsStayLabelledAndLargeAtTwoHundredPercent() {
        val settings = Settings.dummy()
        val idleAsr = object : CustomAsrState {
            override val state = MutableStateFlow(ASRState())
            override fun start(onTranscriptChange: (String) -> Unit) = error("No microphone in this fixture")
            override fun stop() = Unit
            override fun cleanup() = Unit
        }
        var sent = 0
        setContentAt(2f) {
            CompositionLocalProvider(
                LocalASRState provides idleAsr,
                LocalSettings provides settings,
                LocalToaster provides rememberToasterState(),
            ) {
                ChatInput(
                    state = ChatInputState(),
                    loading = false,
                    settings = settings,
                    assistant = settings.getCurrentAssistant(),
                    chatModel = null,
                    hazeState = rememberHazeState(),
                    onUpdateChatModel = {},
                    onUpdateAssistant = {},
                    onMoreClick = {},
                    onCancelClick = {},
                    onSendClick = { sent++ },
                    onLongSendClick = {},
                )
            }
        }

        val send = compose.onNodeWithTag("chat_send_button")
        send.assertIsDisplayed()
            .assert(hasContentDescription(context.getString(R.string.send)))
        val more = compose.onNodeWithContentDescription(context.getString(R.string.more_options))
            .assertIsDisplayed()

        listOf("发送" to send, "更多" to more).forEach { (label, node) ->
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "聊天页「$label」按钮在 200% 字号下命中区域应 ≥48dp，实际 $bounds",
                bounds.right - bounds.left >= minTarget() && bounds.bottom - bounds.top >= minTarget(),
            )
        }
        assertEquals(0, sent)
    }

    private fun setContentAt(fontScale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                MaterialExpressiveTheme {
                    Box(Modifier.fillMaxWidth()) { content() }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun assertWrapsInsteadOfEllipsizing(shortText: String, longText: String, what: String) {
        val short = compose.onNodeWithText(shortText, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
            .let { it.bottom - it.top }
        val long = compose.onNodeWithText(longText, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
            .let { it.bottom - it.top }

        assertTrue(
            "200% 字号下$what 应该换行而不是被省略号截成一行：短 $short vs 长 $long",
            long >= short * 1.7f,
        )
    }

    private fun minTarget() = (AccessibilityPolicy.MIN_TOUCH_TARGET_DP - 1f).dp

    private fun conversation(title: String) = Conversation(
        assistantId = Uuid.random(),
        title = title,
        messageNodes = emptyList(),
    )

    private fun memory(title: String) = MemoryFile(
        path = "project/${title.hashCode()}.md",
        content = "---\ntitle: $title\n---\n$shortBody",
        updatedAt = System.currentTimeMillis(),
    )

    @Composable
    private fun ConversationRow(title: String) {
        ConversationItem(
            conversation = conversation(title),
            selected = false,
            loading = false,
            onClick = {},
        )
    }
}
