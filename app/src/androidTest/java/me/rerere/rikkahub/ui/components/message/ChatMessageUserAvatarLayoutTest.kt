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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.ui.toast.rememberToasterState
import org.junit.Rule
import org.junit.Test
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
}
