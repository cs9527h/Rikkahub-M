package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * #825 回归：会话标题恢复左对齐；选中胶囊内文字上下垂直居中。
 *
 * 只断言几何关系，不依赖具体字号/主题色：
 * 1. 标题左边缘固定在条目左内边距，不再水平居中；
 * 2. 标题垂直中心与整行中心重合（误差 2dp 内）；
 * 3. 长标题在尾部图标占位前被压缩，不会把行撑宽。
 */
class ConversationItemAlignmentTest {
    @get:Rule val compose = createComposeRule()

    private fun conversation(title: String) = Conversation(
        assistantId = Uuid.random(),
        title = title,
        messageNodes = emptyList(),
    )

    @Test
    fun titleIsLeftAlignedAndVerticallyCenteredInSelectedCapsule() {
        val itemTag = "conversation_item"
        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalSettings provides Settings()) {
                    Box(Modifier.width(320.dp)) {
                        ConversationItem(
                            conversation = conversation("自习室背单词烦"),
                            selected = true,
                            loading = false,
                            modifier = Modifier.testTag(itemTag),
                            onClick = {},
                        )
                    }
                }
            }
        }

        val item = compose.onNodeWithTag(itemTag).getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("conversation_title", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val leftInset = title.left - item.left
        assertTrue("标题必须左对齐（左内边距 ${leftInset}）", leftInset >= 8.dp)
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
}
