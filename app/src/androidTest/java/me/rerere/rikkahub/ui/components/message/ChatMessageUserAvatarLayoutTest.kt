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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.rememberToasterState
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class ChatMessageUserAvatarLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowHeaderKeepsAvatarVisibleWithAnOversizedNickname() {
        val longName = "Extremely long synthetic nickname for a narrow chat header"
        val nickname = mutableStateOf(longName)
        val avatar = "☀"
        val header = "synthetic-user-header"
        val message = UIMessage.user("Synthetic chat message")
        compose.setContent {
            val density = LocalDensity.current
            MaterialExpressiveTheme {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = 2f),
                    LocalSettings provides Settings(),
                    LocalToaster provides rememberToasterState(),
                ) {
                    Box(Modifier.width(124.dp)) {
                        ChatMessageUserAvatar(
                            message = message,
                            avatar = Avatar.Emoji(avatar),
                            nickname = nickname.value,
                            modifier = Modifier.fillMaxWidth().testTag(header),
                        )
                    }
                }
            }
        }

        val headerBounds = compose.onNodeWithTag(header).getUnclippedBoundsInRoot()
        val avatarNode = compose.onNodeWithText(avatar, useUnmergedTree = true).assertIsDisplayed()
        val longNameNode = compose.onNodeWithText(longName).assertIsDisplayed()
        val avatarBounds = avatarNode.getUnclippedBoundsInRoot()
        val longNameBounds = longNameNode.getUnclippedBoundsInRoot()

        // The full nickname is still exposed to accessibility; only the rendered label is clipped.
        assertTrue((longNameBounds.right - longNameBounds.left) <= (headerBounds.right - headerBounds.left) - 35.dp)
        assertTrue(longNameBounds.right <= avatarBounds.left)
        assertTrue((avatarBounds.right - avatarBounds.left) > 0.dp && avatarBounds.right <= headerBounds.right)
        compose.runOnIdle { nickname.value = "Lin" }
        val shortNameBounds = compose.onNodeWithText("Lin").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue((shortNameBounds.right - shortNameBounds.left) < (longNameBounds.right - longNameBounds.left))
        assertTrue(shortNameBounds.right <= avatarNode.getUnclippedBoundsInRoot().left)
        assertTrue(avatarNode.getUnclippedBoundsInRoot().right == avatarBounds.right)
    }

    @Test fun largeFontDocumentChipWrapsWithoutLosingTheFilenameOrClickAction() {
        val document = UIMessagePart.Document(
            url = "content://synthetic/documents/notes",
            fileName = "Daily Notes.pdf",
            mime = "application/pdf",
        )
        val width = mutableStateOf(172.dp)
        var clicks = 0
        compose.setContent {
            val density = LocalDensity.current
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    Box(Modifier.width(width.value).testTag("document-chip-host")) {
                        ChatMessageDocumentChip(document, onClick = { clicks++ })
                    }
                }
            }
        }

        fun labelLayout(): TextLayoutResult {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(document.fileName, useUnmergedTree = true)
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read ->
                    assertTrue(read(results))
                }
            return results.single()
        }

        val narrow = labelLayout()
        assertEquals(2, narrow.lineCount)
        assertFalse(narrow.hasVisualOverflow)
        assertEquals(document.fileName.length, narrow.getLineEnd(1, visibleEnd = true))
        val host = compose.onNodeWithTag("document-chip-host").getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText(document.fileName, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(label.left >= host.left && label.right <= host.right)
        compose.onNodeWithText(document.fileName).performClick()
        compose.runOnIdle {
            assertEquals(1, clicks)
            width.value = 300.dp
        }

        val wide = labelLayout()
        assertEquals(1, wide.lineCount)
        assertFalse("Wide layout must not ellipsize the filename", wide.isLineEllipsized(0))
        assertEquals(document.fileName.length, wide.getLineEnd(0, visibleEnd = true))
        // Compare the rendered line instead of MultiParagraph's raw float extent against rounded IntSize.
        // Permit one pixel of rounding, not any lost character or hidden line.
        val left = wide.getLineLeft(0)
        val right = wide.getLineRight(0)
        val top = wide.getLineTop(0)
        val bottom = wide.getLineBottom(0)
        assertTrue(
            "Wide line ($left, $top)-($right, $bottom) must fit label ${wide.size}; " +
                "paragraph=${wide.multiParagraph.width}x${wide.multiParagraph.height}",
            left >= -1f && top >= -1f && right <= wide.size.width + 1f && bottom <= wide.size.height + 1f,
        )
        val wideHost = compose.onNodeWithTag("document-chip-host").getUnclippedBoundsInRoot()
        val wideLabel = compose.onNodeWithText(document.fileName, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Wide filename label must fit transcript bounds", wideLabel.left >= wideHost.left && wideLabel.right <= wideHost.right)
    }
}
