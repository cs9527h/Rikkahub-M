package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.MutableWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.ui.hooks.rememberChatComposerInsets
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalLayoutApi::class)
class ChatComposerInsetsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun composerAndRealChatFollowerMoveByTheSameInsetAndReturnToBaseline() {
        val keyboard = MutableWindowInsets(WindowInsets(bottom = 0))
        val navigationBars = WindowInsets(bottom = 24)
        val anchor = ChatScrollAnchorState()
        lateinit var list: LazyListState
        lateinit var density: Density
        val rowHeight = 180.dp
        val composer = "composer-edge"

        compose.setContent {
            density = LocalDensity.current
            list = rememberLazyListState(initialFirstVisibleItemIndex = 6)
            val insets = rememberChatComposerInsets(keyboard, navigationBars)
            anchor.ImeAutoScroller(list, insets)
            Box(Modifier.fillMaxSize()) {
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    items(100) { Box(Modifier.fillMaxWidth().height(rowHeight)) }
                }
                Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(insets)) {
                    Box(Modifier.height(8.dp).fillMaxWidth().testTag(composer))
                }
            }
        }

        fun listOffset(): Int {
            val rowPixels = with(density) { rowHeight.roundToPx() }
            return list.firstVisibleItemIndex * rowPixels + list.firstVisibleItemScrollOffset
        }

        fun composerBottom() = with(density) {
            compose.onNodeWithTag(composer).getUnclippedBoundsInRoot().bottom.toPx()
        }

        val startOffset = compose.runOnIdle { listOffset() }
        val startBottom = composerBottom()
        for (keyboardHeight in listOf(10, 180, 320, 0, 320, 0)) {
            val shift = (keyboardHeight - 24).coerceAtLeast(0)
            compose.runOnIdle { keyboard.insets = WindowInsets(bottom = keyboardHeight) }
            compose.waitUntil(timeoutMillis = 3_000) { listOffset() == startOffset + shift }
            assertEquals(shift.toFloat(), startBottom - composerBottom(), 1f)
        }
    }
}
