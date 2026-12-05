package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.PublicFeedbackItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * RM-695 现场回归：反馈中心「全部」页签只有一条内容时点「加载更多」直接闪退。
 *
 * 在真实 Android 组合树上用真实 LazyColumn 渲染公开流：
 * - 末页不出现加载更多按钮；
 * - 滚动到底部会触发一次续页；
 * - 跨页重复编号经过状态机去重后渲染，组合阶段不抛重复 key 异常；
 * - 加载更多失败时已有条目仍在，并给出重试入口。
 *
 * 只要 key 重复，Compose 在组合阶段就会抛 `IllegalArgumentException`，
 * 用例直接失败而不是「看起来通过」。
 */
@RunWith(AndroidJUnit4::class)
class FeedbackCenterPagingUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val loadMore: String
        get() = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.feedback_load_more)

    private val retry: String
        get() = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.feedback_retry)

    private fun item(id: String, excerpt: String = "反馈正文 $id") =
        PublicFeedbackItem(publicId = id, excerpt = excerpt, cursor = id.hashCode().toLong())

    private fun show(
        state: PublicFeedState,
        onLoadMore: () -> Unit = {},
    ): LazyListState {
        val listStateRef = AtomicReference<LazyListState>()
        rule.setContent {
            val listState = rememberLazyListState()
            listStateRef.set(listState)
            MaterialExpressiveTheme {
                PublicFeedContent(
                    state = state,
                    announcements = emptyList(),
                    listState = listState,
                    showAnnouncements = false,
                    onRefresh = {},
                    onLoadMore = onLoadMore,
                )
            }
        }
        return listStateRef.get()
    }

    @Test
    fun `last page hides load more button`() {
        show(PublicFeedState(items = listOf(item("A")), cursor = 1, hasMore = false))

        rule.onNodeWithText("反馈正文 A").assertIsDisplayed()
        rule.onNodeWithText(loadMore).assertDoesNotExist()
    }

    @Test
    fun `scroll to bottom triggers load more exactly once`() {
        val clicks = AtomicInteger(0)
        val items = (1..30).map { item("P$it") }
        val listState = show(PublicFeedState(items = items, cursor = 30, hasMore = true)) {
            clicks.incrementAndGet()
        }

        rule.waitForIdle()
        rule.runOnUiThread { listState.scrollToItem(items.lastIndex) }
        rule.waitForIdle()
        assertEquals("滚到底部只应触发一次加载更多", 1, clicks.get())
    }

    @Test
    fun `merged feed with repeated pinned id renders without duplicate key crash`() {
        // 模拟服务端跨页把置顶项重复回灌；状态机先去重，再交给 LazyColumn。
        val raw = (1..20).map { item("A$it") } +
            listOf(item("PIN", excerpt = "置顶重复项"), item("B1"))
        val deduped = dedupeByPublicId(raw + listOf(item("PIN", excerpt = "置顶重复项")))
        show(PublicFeedState(items = deduped, cursor = 21, hasMore = false))

        rule.waitForIdle()
        rule.onNodeWithText("置顶重复项").assertIsDisplayed()
        assertEquals(deduped.size, deduped.map { it.publicId }.toSet().size)
    }

    @Test
    fun `failed load more keeps existing items and offers retry`() {
        show(
            PublicFeedState(
                items = listOf(item("A"), item("B")),
                cursor = 1,
                hasMore = true,
                loadMoreFailed = true,
            ),
        )

        rule.onNodeWithText("反馈正文 A").assertIsDisplayed()
        rule.onNodeWithText("反馈正文 B").assertIsDisplayed()
        rule.onNodeWithText(retry).assertIsDisplayed()
    }
}
