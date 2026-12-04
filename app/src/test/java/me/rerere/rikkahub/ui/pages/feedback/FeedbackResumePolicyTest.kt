package me.rerere.rikkahub.ui.pages.feedback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 从提交页/详情页返回要刷新列表，但进页面那一次不行：
 * 否则打开反馈中心就会立刻多打一次同样的列表请求。
 */
class FeedbackResumePolicyTest {
    @Test
    fun `first resume only marks the page as entered`() {
        assertFalse(shouldRefreshOnResume(firstResume = true))
    }

    @Test
    fun `coming back from another screen refreshes`() {
        assertTrue(shouldRefreshOnResume(firstResume = false))
    }
}
