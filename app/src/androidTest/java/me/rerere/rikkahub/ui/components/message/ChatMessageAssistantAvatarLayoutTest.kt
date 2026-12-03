package me.rerere.rikkahub.ui.components.message

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatMessageAssistantAvatarLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowLargeFontHeaderEllipsizesLongAssistantNameAndKeepsAvatar() {
        val longName = "A deliberately long synthetic assistant name for a narrow transcript"
        val assistant = mutableStateOf(
            Assistant(name = longName, useAssistantAvatar = true, avatar = Avatar.Emoji("☀"))
        )
        val headerTag = "synthetic-assistant-header"
        compose.setContent {
            val density = LocalDensity.current
            MaterialExpressiveTheme {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = 2f),
                    LocalSettings provides Settings(),
                    LocalToaster provides rememberToasterState(),
                ) {
                    Box(Modifier.width(124.dp)) {
                        ChatMessageAssistantAvatar(
                            message = UIMessage.assistant("Synthetic chat message"),
                            loading = false,
                            model = null,
                            assistant = assistant.value,
                            modifier = Modifier.fillMaxWidth().testTag(headerTag),
                        )
                    }
                }
            }
        }

        val header = compose.onNodeWithTag(headerTag).getUnclippedBoundsInRoot()
        val avatarNode = compose.onNodeWithText("☀", useUnmergedTree = true).assertIsDisplayed()
        val avatar = avatarNode.getUnclippedBoundsInRoot()
        val nameNode = compose.onNodeWithText(longName).assertIsDisplayed()
        val name = nameNode.getUnclippedBoundsInRoot()
        val layouts = mutableListOf<TextLayoutResult>()
        nameNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read ->
            assertTrue(read(layouts))
        }
        assertEquals(1, layouts.single().lineCount)
        assertTrue(layouts.single().isLineEllipsized(0))
        assertTrue(avatar.left >= header.left && avatar.right <= name.left)
        assertTrue(name.right <= header.right)

        compose.runOnIdle { assistant.value = assistant.value.copy(name = "Lin") }
        layouts.clear()
        compose.onNodeWithText("Lin").assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read ->
                assertTrue(read(layouts))
            }
        assertFalse(layouts.single().isLineEllipsized(0))
        assertEquals(avatar.left, avatarNode.getUnclippedBoundsInRoot().left)
    }
}
