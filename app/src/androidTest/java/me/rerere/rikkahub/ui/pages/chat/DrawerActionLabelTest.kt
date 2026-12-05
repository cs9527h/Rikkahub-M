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
import org.junit.Rule
import org.junit.Test

/**
 * 抽屉底部四个入口的可读性回归：文字必须常显（不能只藏在 Tooltip 里），
 * 图标不再重复播报，整格都是按钮。
 *
 * 对应缺陷：四个圆圈只有图形没有文字，「统计」与「设置」图形区分度低，
 * 设置入口的 contentDescription 还是 null（TalkBack 读不到这个按钮）。
 */
class DrawerActionLabelTest {
    @get:Rule val compose = createComposeRule()

    private val clicked = mutableListOf<String>()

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
    fun four_labels_are_always_visible() {
        content()
        listOf("Assistants", "Favorites", "Stats", "Settings").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun icon_does_not_duplicate_the_visible_label_for_screen_readers() {
        content()
        // 旧实现把名字塞进 Tooltip，并给统计图标写了中文 contentDescription「统计数据」；
        // 现在可读名只由常显文字承担，图标不应再带描述。
        compose.onNodeWithContentDescription("统计数据").assertDoesNotExist()
        compose.onNodeWithText("Stats").assertIsDisplayed()
    }

    @Test
    fun every_cell_is_a_button_and_fires_its_own_action() {
        content()
        listOf("Assistants", "Favorites", "Stats", "Settings").forEach {
            compose.onNodeWithText(it).assertHasClickAction()
            compose.onNodeWithText(it).performClick()
        }
        assertEquals(listOf("assistants", "favorites", "stats", "settings"), clicked)
    }
}
