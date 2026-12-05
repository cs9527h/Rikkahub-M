package me.rerere.rikkahub.ui.pages.feedback

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.PublicFeedbackItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.1.0 现场回归：反馈中心「全部」页签只有一条内容时点「加载更多」直接闪退。
 *
 * 这里在真实 Android 组合树上断言三件事：末页不出现按钮、按钮只触发一次、
 * 失败时已有条目仍在且给出重试入口。列表使用真实 LazyColumn —— 只要 key 重复，
 * 组合阶段就会抛 IllegalArgumentException，用例会直接失败而不是「看起来通过」。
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

    private fun show(state: PublicFeedState, onLoadMore: () -> Unit = {}) {
        rule.setContent {
            MaterialExpressiveTheme {
                PublicFeedContent(
                    state = state,
                    announcements = emptyList(),
                    listState = rememberLazyListState(),
                    showAnnouncements = false,
                    onRefresh = {},
                    onLoadMore = onLoadMore,
                    onOpen = {},
                )
            }
        }
    }

    @Test
    fun singleItemWithoutNextPageHidesLoadMore() {
        show(PublicFeedState(items = listOf(item("A")), cursor = 1, hasMore = false))

        rule.onNodeWithText("反馈正文 A").assertIsDisplayed()
        rule.onNodeWithText(loadMore).assertDoesNotExist()
    }

    @Test
    fun nextPageKeepsButtonAndOnlyFiresOncePerTap() {
        var clicks = 0
        show(
            PublicFeedState(items = listOf(item("A")), cursor = 1, hasMore = true),
            onLoadMore = { clicks += 1 },
        )

        rule.onNodeWithText(loadMore).assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals(1, clicks)
    }

    @Test
    fun loadingMoreReplacesButtonWithProgressAndBlocksDuplicateClicks() {
        var clicks = 0
        show(
            PublicFeedState(items = listOf(item("A")), cursor = 1, hasMore = true, loadingMore = true),
            onLoadMore = { clicks += 1 },
        )

        rule.onNodeWithText(loadMore).assertDoesNotExist()
        assertEquals(0, clicks)
    }

    @Test
    fun failedLoadMoreKeepsExistingItemsAndOffersRetry() {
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
