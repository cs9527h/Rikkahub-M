package me.rerere.rikkahub.ui.pages.translator

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TranslatorViewportTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editorKeepsItsDraftWhenViewportWidensAndShortens() {
        val wide = mutableStateOf(false)
        var host = IntSize.Zero
        var viewport = IntSize.Zero
        var compactWidthPx = 0
        var capWidthPx = 0
        compose.setContent {
            MaterialExpressiveTheme {
                with(LocalDensity.current) {
                    compactWidthPx = 320.dp.roundToPx()
                    capWidthPx = 720.dp.roundToPx()
                }
                Box(
                    Modifier
                        .requiredSize(
                            width = if (wide.value) 960.dp else 320.dp,
                            height = if (wide.value) 260.dp else 420.dp,
                        )
                        .onSizeChanged { host = it },
                ) {
                    TranslatorViewport {
                        Box(Modifier.fillMaxSize().onSizeChanged { viewport = it }) {
                            var draft by remember { mutableStateOf("") }
                            InputCard(text = draft, onTextChange = { draft = it }, onPaste = {})
                        }
                    }
                }
            }
        }
        val editor = compose.onNode(hasSetTextAction())
        editor.performTextReplacement("Synthetic retained translation")
        compose.runOnIdle {
            assertEquals("窄屏视口应撑满 320dp，实际 host=$host viewport=$viewport", compactWidthPx, viewport.width)
            assertTrue("视口高度应落在窗口内，实际 host=$host viewport=$viewport", viewport.height in 1..host.height)
            wide.value = true
        }
        editor.assertTextContains("Synthetic retained translation")
        compose.runOnIdle {
            // 宽屏只看两件事：宽度封顶 720dp，且高度随窗口收紧不溢出。
            assertEquals("960dp 窗口下视口宽度应封顶 720dp，实际 host=$host viewport=$viewport", capWidthPx, viewport.width)
            assertTrue("宽屏视口不应超过窗口高度，实际 host=$host viewport=$viewport", viewport.height in 1..host.height)
            wide.value = false
        }
        editor.assertTextContains("Synthetic retained translation")
        compose.runOnIdle {
            assertEquals("回到窄屏后视口宽度应收回 320dp，实际 host=$host viewport=$viewport", compactWidthPx, viewport.width)
        }
    }
}
