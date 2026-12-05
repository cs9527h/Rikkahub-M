package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ChartLineData01
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.Settings03
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 抽屉底部四个入口的契约：**纯图标**，名字只作无障碍名称。
 *
 * 2.1.0 曾要求四个入口常显文字，2.1.1 按仓库所有者要求改回纯图标（整屏信息密度优先）。
 * 可辨识性由三件事兜住，正是本文件要钉住的东西：
 * 1. 不渲染可见文字，也不把名字塞进 Tooltip 之外的地方；
 * 2. `contentDescription` 等于该入口的名字，TalkBack 念得出「统计」「设置」；
 * 3. 整格仍是按钮，命中区至少 48dp，四个入口各自触发自己的动作。
 */
class DrawerActionIconTest {
    @get:Rule val compose = createComposeRule()

    private val clicked = mutableListOf<String>()
    private val labels = listOf("Assistants", "Favorites", "Stats", "Settings")

    private fun content() {
        compose.setContent {
            MaterialExpressiveTheme {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DrawerAction(
                        modifier = Modifier.weight(1f),
                        icon = { Icon(HugeIcons.InLove, contentDescription = null) },
                        label = "Assistants",
                        onClick = { clicked += "assistants" },
                    )
                    DrawerAction(
                        modifier = Modifier.weight(1f),
                        icon = { Icon(HugeIcons.InLove, contentDescription = null) },
                        label = "Favorites",
                        onClick = { clicked += "favorites" },
                    )
                    DrawerAction(
                        modifier = Modifier.weight(1f),
                        icon = { Icon(HugeIcons.ChartLineData01, contentDescription = null) },
                        label = "Stats",
                        onClick = { clicked += "stats" },
                    )
                    DrawerAction(
                        modifier = Modifier.weight(1f),
                        icon = { Icon(HugeIcons.Settings03, contentDescription = null) },
                        label = "Settings",
                        onClick = { clicked += "settings" },
                    )
                }
            }
        }
    }

    @Test
    fun labels_are_not_rendered_as_visible_text() {
        content()
        labels.forEach { label ->
            compose.onNodeWithText(label).assertDoesNotExist()
        }
    }

    @Test
    fun each_cell_exposes_its_label_as_accessible_name() {
        content()
        labels.forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsDisplayed()
        }
    }

    @Test
    fun each_cell_keeps_a_48dp_touch_target_and_fires_its_own_action() {
        content()
        labels.forEach { label ->
            val node = compose.onNodeWithContentDescription(label)
            node.assertHasClickAction()
            val size = node.fetchSemanticsNode().size
            assertTrue("$label 的命中区宽 ${size.width}px 小于 48dp", size.width >= with(compose.density) { 48.dp.roundToPx() })
            assertTrue("$label 的命中区高 ${size.height}px 小于 48dp", size.height >= with(compose.density) { 48.dp.roundToPx() })
            node.performClick()
        }
        assertEquals(listOf("assistants", "favorites", "stats", "settings"), clicked)
    }
}
