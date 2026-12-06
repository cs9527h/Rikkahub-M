package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * #825 回归：会话标题恢复左对齐；选中胶囊内文字上下垂直居中。
 *
 * 只断言几何关系，不依赖具体字号/主题色，覆盖 Issue 验收清单的每一条：
 * 1. 选中与未选中标题都左对齐、左侧内边距一致，不水平居中；
 * 2. 选中胶囊内标题文本块垂直居中（不是水平居中）；
 * 3. 置顶 / 生成中图标真实占位，长标题在到达图标前截断，不与图标重叠；
 * 4. 320dp 窄屏、200% 字号换行后标题仍在条目边界内且垂直居中；
 * 5. RTL 下标题贴着起始边、尾部图标落在另一侧，不越界。
 */
@ChatWindowGate
class ConversationItemAlignmentTest {
    @get:Rule val compose = createComposeRule()

    private fun conversation(
        title: String,
        pinned: Boolean = false,
    ) = Conversation(
        assistantId = Uuid.random(),
        title = title,
        messageNodes = emptyList(),
        isPinned = pinned,
    )

    @Composable
    private fun ConversationRow(
        title: String,
        selected: Boolean,
        pinned: Boolean = false,
        loading: Boolean = false,
        width: Int = 320,
        fontScale: Float = 1f,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        itemTag: String = "conversation_item",
    ) {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalSettings provides Settings(),
            LocalDensity provides Density(density.density, fontScale = fontScale),
            LocalLayoutDirection provides layoutDirection,
        ) {
            MaterialExpressiveTheme {
                Box(Modifier.width(width.dp).testTag(itemTag)) {
                    ConversationItem(
                        conversation = conversation(title, pinned = pinned),
                        selected = selected,
                        loading = loading,
                        modifier = Modifier,
                        onClick = {},
                    )
                }
            }
        }
    }

    @Test
    fun titleIsLeftAlignedAndVerticallyCenteredInSelectedCapsule() {
        compose.setContent {
            ConversationRow(title = "自习室背单词烦", selected = true)
        }

        val item = compose.onNodeWithTag("conversation_item").getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("conversation_title", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val leftInset = title.left - item.left
        assertTrue("标题必须左对齐（左内边距 $leftInset）", leftInset >= 8.dp)
        assertTrue("标题不能水平居中到整行中间", title.left < item.left + (item.right - item.left) / 2)

        val titleCenter = (title.top + title.bottom) / 2
        val itemCenter = (item.top + item.bottom) / 2
        val offset = titleCenter - itemCenter
        assertTrue(
            "标题垂直中心应与胶囊中心重合（偏差 $offset）",
            offset.value in -2f..2f,
        )
        assertTrue("标题右边缘不能越过条目", title.right <= item.right)
    }

    @Test
    fun unselectedRowSharesTheSameLeftInsetAndStaysLeftAligned() {
        // 同一 setContent 内并排放两行（Activity 只允许 setContent 一次），
        // 按布局顺序取第 0 / 1 个标题节点比较左侧内边距。
        compose.setContent {
            Column {
                ConversationRow(
                    title = "未选中会话标题",
                    selected = true,
                    itemTag = "conversation_item_selected",
                )
                ConversationRow(
                    title = "未选中会话标题",
                    selected = false,
                    itemTag = "conversation_item_unselected",
                )
            }
        }

        fun leftInset(itemTag: String, titleIndex: Int): Float {
            val item = compose.onNodeWithTag(itemTag).getUnclippedBoundsInRoot()
            val title = compose.onAllNodesWithTag("conversation_title", useUnmergedTree = true)[titleIndex]
                .getUnclippedBoundsInRoot()
            return (title.left - item.left).value
        }

        val selectedInset = leftInset("conversation_item_selected", 0)
        val unselectedInset = leftInset("conversation_item_unselected", 1)

        assertEquals(
            "选中与未选中行的左侧内边距必须一致",
            selectedInset,
            unselectedInset,
            0.5f,
        )

        val unselectedItem = compose.onNodeWithTag("conversation_item_unselected").getUnclippedBoundsInRoot()
        val unselectedTitle = compose.onAllNodesWithTag("conversation_title", useUnmergedTree = true)[1]
            .getUnclippedBoundsInRoot()
        assertTrue("未选中标题也必须左对齐", unselectedTitle.left < unselectedItem.left +
            (unselectedItem.right - unselectedItem.left) / 2)
    }

    @Test
    fun pinnedAndLoadingTailDoesNotOverlapLongTitle() {
        val longTitle = "这是一个故意写得很长的会话标题用来验证尾部置顶图标和生成中状态点不会把文字挤重叠"
        compose.setContent {
            ConversationRow(title = longTitle, selected = false, pinned = true, loading = true)
        }

        val item = compose.onNodeWithTag("conversation_item").getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("conversation_title", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val tail = compose.onNodeWithTag("conversation_tail", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        assertTrue("尾部状态图标必须真实占位", tail.right > tail.left)
        assertTrue("长标题右边缘不能越过条目", title.right <= item.right + 0.5.dp)
        assertTrue("标题不能压到尾部图标上", title.right <= tail.left + 1.dp)
        assertTrue("尾部图标不能越出条目", tail.right <= item.right + 0.5.dp)
    }

    @Test
    fun twoHundredPercentFontTitleStaysCenteredAndInsideBounds() {
        val longTitle = "200% 字号下这个长标题应该换成两行显示并且仍然垂直居中不越界"
        compose.setContent {
            ConversationRow(title = longTitle, selected = true, fontScale = 2f)
        }

        val item = compose.onNodeWithTag("conversation_item").getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("conversation_title", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        assertTrue("200% 字号标题左边缘不出界", title.left >= item.left - 0.5.dp)
        assertTrue("200% 字号标题右边缘不出界", title.right <= item.right + 0.5.dp)
        val offset = (title.top + title.bottom) / 2 - (item.top + item.bottom) / 2
        assertTrue(
            "200% 字号换行后标题仍应垂直居中（偏差 $offset）",
            offset.value in -2f..2f,
        )
    }

    @Test
    fun rtlTitleAlignsToLeadingEdgeWithoutOverflow() {
        val longTitle = "RTL 布局下长标题应当贴着右侧起始边尾部状态图标落在左侧且不越界"
        compose.setContent {
            ConversationRow(
                title = longTitle,
                selected = false,
                pinned = true,
                layoutDirection = LayoutDirection.Rtl,
            )
        }

        val item = compose.onNodeWithTag("conversation_item").getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("conversation_title", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val tail = compose.onNodeWithTag("conversation_tail", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        // RTL 起始边在右侧：标题右边缘对齐条目右侧内边距，标题不能跑到条目中线左边去。
        assertTrue("RTL 标题必须贴着右侧起始边", title.right > item.right - (item.right - item.left) / 2)
        assertTrue("RTL 标题右边缘不出界", title.right <= item.right + 0.5.dp)
        assertTrue("RTL 标题不能压到左侧尾部图标", title.left >= tail.right - 1.dp)
        assertTrue("尾部图标不能越出条目", tail.left >= item.left - 0.5.dp)
    }
}
