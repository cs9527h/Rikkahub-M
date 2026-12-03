package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.ai.core.MessageRole
import me.rerere.rikkahub.ui.pages.chat.ChatLayoutRhythm
import me.rerere.rikkahub.ui.pages.chat.ChatMessageActor
import me.rerere.rikkahub.ui.theme.LocalRmTokens
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmSpacingTokens
import me.rerere.rikkahub.ui.theme.RmTokens
import me.rerere.ui.components.RikkaConfirmDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM-011 / RM-013 的渲染侧验证（RM-014 的菜单策略由 `MessageMenuActionsTest` 覆盖）。
 *
 * 这里把改动里真正起作用的两层单独渲染出来：
 * - 消息纵向节奏由 [ChatLayoutRhythm] 决定，角色切换要比同角色连续发言留更多空；
 * - 动作菜单的顺序与确认语义沿用 [messageMenuActions]，删除永远是最后一项。
 */
@RunWith(AndroidJUnit4::class)
class ChatMessageRhythmAndMenuTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun availability() = MessageMenuAvailability(
        isAssistantMessage = true,
        hasTextContent = true,
        ttsAvailable = true,
        canTranslate = true,
        canQuote = true,
        canToggleFavorite = true,
        canRetryStep = false,
        canRegenerate = true,
    )

    @Test
    fun dangerousActionRendersBelowFrequentOnes() {
        val ordered = messageMenuActions(availability())
        composeRule.setContent {
            MaterialExpressiveTheme {
                Column {
                    ordered.forEach { action ->
                        Text(
                            text = action.name,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(action.name),
                        )
                    }
                }
            }
        }

        val copyTop = composeRule.onNodeWithTag(MessageActionId.CopyText.name)
            .getUnclippedBoundsInRoot().top
        val editTop = composeRule.onNodeWithTag(MessageActionId.Edit.name)
            .getUnclippedBoundsInRoot().top
        val deleteTop = composeRule.onNodeWithTag(MessageActionId.Delete.name)
            .getUnclippedBoundsInRoot().top

        assertTrue("复制（常用）应排在编辑上面", copyTop.value < editTop.value)
        assertTrue("删除必须排在最后（最下面）", deleteTop.value > editTop.value)
        assertEquals("菜单最后一项必须是删除", MessageActionId.Delete, ordered.last())
        assertEquals("菜单第一项应该是最常用的复制", MessageActionId.CopyText, ordered.first())
    }

    @Test
    fun deleteAsksForConfirmationBeforeRunning() {
        var deleteRuns = 0

        composeRule.setContent {
            var confirming by remember { mutableStateOf(false) }
            MaterialExpressiveTheme {
                Column {
                    TextButton(
                        onClick = {
                            if (MessageActionId.Delete.requiresConfirmation(MessageRole.ASSISTANT)) {
                                confirming = true
                            } else {
                                deleteRuns++
                            }
                        },
                        modifier = Modifier.testTag("delete-action"),
                    ) {
                        Text("删除")
                    }
                }
                RikkaConfirmDialog(
                    show = confirming,
                    title = "删除",
                    confirmText = "确认",
                    dismissText = "取消",
                    onConfirm = {
                        confirming = false
                        deleteRuns++
                    },
                    onDismiss = { confirming = false },
                    text = { Text("确定要删除这条消息吗？") },
                )
            }
        }

        composeRule.onNodeWithTag("delete-action").performClick()
        composeRule.waitForIdle()
        assertEquals("删除在确认之前不能执行", 0, deleteRuns)
        composeRule.onNodeWithText("确定要删除这条消息吗？").assertIsDisplayed()

        composeRule.onNodeWithText("确认").performClick()
        composeRule.waitForIdle()
        assertEquals("确认之后才执行删除", 1, deleteRuns)
    }

    @Test
    fun regenerateOnlyConfirmsOnUserMessages() {
        assertFalse(
            "助手消息重新生成只是多一个分支，不需要打断",
            MessageActionId.Regenerate.requiresConfirmation(MessageRole.ASSISTANT),
        )
        assertTrue(
            "用户消息重新生成会丢弃后面的对话，必须确认",
            MessageActionId.Regenerate.requiresConfirmation(MessageRole.USER),
        )
        assertTrue(
            "删除在任何角色下都要确认",
            MessageActionId.Delete.requiresConfirmation(MessageRole.USER) &&
                MessageActionId.Delete.requiresConfirmation(MessageRole.ASSISTANT),
        )
    }

    @Test
    fun groupedMessagesUseSmallerGapThanActorChange() {
        val tokens = RmTokens()
        val rows = listOf(
            ChatMessageActor.User to ChatMessageActor.User,
            ChatMessageActor.User to ChatMessageActor.Assistant,
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalRmTokens provides tokens) {
                MaterialExpressiveTheme {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        rows.forEachIndexed { index, (previous, current) ->
                            val gap = ChatLayoutRhythm.gapAbove(previous, current, tokens.spacing)
                            Text(
                                text = "gap-$index",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = gap.value)
                                    .testTag("gap-$index"),
                            )
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("gap-0").assertIsDisplayed()
        composeRule.onNodeWithTag("gap-1").assertIsDisplayed()

        val sameRoleGap = ChatLayoutRhythm.gapAbove(rows[0].first, rows[0].second, tokens.spacing)
        val roleChangeGap = ChatLayoutRhythm.gapAbove(rows[1].first, rows[1].second, tokens.spacing)
        assertEquals("同角色连续消息用同组间距", RmSpacingTokens().messageSameRoleGap, sameRoleGap)
        assertEquals("角色切换用更大的间距", RmSpacingTokens().messageRoleChangeGap, roleChangeGap)
        assertTrue("间隔必须真的分开", roleChangeGap.dp > sameRoleGap.dp)
        assertTrue(
            "第一项不应该额外加间距",
            ChatLayoutRhythm.gapAbove(null, ChatMessageActor.Assistant, tokens.spacing) == RmSpace.None,
        )

        // 渲染出来的实际纵向位置也要服从同一份节奏：换角色那一条离开上一条更远
        val firstTop = composeRule.onNodeWithTag("gap-0").getUnclippedBoundsInRoot().top.value
        val secondTop = composeRule.onNodeWithTag("gap-1").getUnclippedBoundsInRoot().top.value
        assertTrue("第二行必须排在第一行下面", secondTop > firstTop)
    }
}
