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
 * 抽屉底部四个入口的「纯图标」契约回归（对应 #803 用户最新要求）：
 * 四个入口必须保持纯图标、**不配常显文字**，label 只作为无障碍名称（contentDescription），
 * 整格都是可点击按钮。
 *
 * 历史：581900ffd 曾把它们改成「图标 + 常显文字」并用本测试锁住那个方向；#803 按用户要求
 * 把 DrawerAction 收回纯图标、并同步更新了 ChatDrawerLabelSourceGuardTest，但漏改了本
 * instrumented 测试，导致完整 connectedAndroidTest 在本文件上确定性失败。这里把断言方向
 * 翻转到「纯图标 + 必须有 contentDescription + 无重复可见文字 + 整格可点」，不是放宽，
 * 而是锁用户要的方向（与 #803 对源码守卫测试的处理一致）。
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
    fun four_icons_expose_accessible_labels() {
        content()
        // 纯图标：读屏靠 contentDescription 念出「助手 / 收藏 / 统计 / 设置」，且每个图标都可见。
        listOf("Assistants", "Favorites", "Stats", "Settings").forEach {
            compose.onNodeWithContentDescription(it).assertIsDisplayed()
        }
    }

    @Test
    fun icon_only_has_no_redundant_visible_label() {
        content()
        // 用户要求纯图标：不应再出现常显文字（否则等于把「图标 + 文字」又加回来）。
        listOf("Assistants", "Favorites", "Stats", "Settings").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        // 旧实现曾给统计图标写死中文 contentDescription「统计数据」，不应再残留。
        compose.onNodeWithContentDescription("统计数据").assertDoesNotExist()
    }

    @Test
    fun every_cell_is_a_button_and_fires_its_own_action() {
        content()
        val order = listOf("Assistants", "Favorites", "Stats", "Settings")
        order.forEach {
            compose.onNodeWithContentDescription(it).assertHasClickAction()
            compose.onNodeWithContentDescription(it).performClick()
        }
        assertEquals(listOf("assistants", "favorites", "stats", "settings"), clicked)
    }
}
