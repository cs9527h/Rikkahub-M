package me.rerere.rikkahub.ui.pages.feedback

import me.rerere.rikkahub.data.feedback.Announcement
import me.rerere.rikkahub.data.feedback.FeedbackItem
import me.rerere.rikkahub.data.feedback.PublicFeedbackItem
import me.rerere.rikkahub.data.feedback.PublicFeedResponse

/** 公开信息流每页条数，与 [me.rerere.rikkahub.data.feedback.FeedbackApi.publicFeed] 默认值一致。 */
internal const val PUBLIC_FEED_PAGE_SIZE = 20

/**
 * 「全部」公开信息流的纯分页状态。
 *
 * 这里刻意不持有协程：所有变更都是纯函数，UI 只负责发请求和赋值，于是
 * 「末页仍显示加载更多」「空页把游标清零后重复拉第一页」「并发请求互相覆盖」
 * 这些曾经直接导致 LazyColumn 重复 key 崩溃的路径都能在 JVM 单测里锁住。
 *
 * 不变量：
 * - [items] 内 `publicId` 唯一；
 * - 只有 [hasMore] 为 true 且 [cursor] 非空时才允许加载下一页；
 * - 任何时候最多一个分页请求在飞（由 [requestId] 判定，旧响应直接丢弃）；
 * - 请求失败不清空已有列表；
 * - 公开流的结果/失败绝不回写「我的」或「公告」切片。
 */
internal data class PublicFeedState(
    val query: String = "",
    val items: List<PublicFeedbackItem> = emptyList(),
    val cursor: Long? = null,
    val cursorPinned: Boolean = false,
    val hasMore: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val refreshFailed: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val requestId: Int = 0,
) {
    val canLoadMore: Boolean
        get() = hasMore && cursor != null && !refreshing && !loadingMore

    /**
     * 搜索词变化时整条流必须换掉：旧结果既不属于新查询，游标也不能复用。
     * 同时自增 [requestId]，让在飞的旧查询响应回来时无法写进新列表。
     */
    fun forQuery(query: String): PublicFeedState =
        if (query == this.query) {
            this
        } else {
            copy(
                query = query,
                items = emptyList(),
                cursor = null,
                cursorPinned = false,
                hasMore = false,
                refreshing = false,
                loadingMore = false,
                refreshFailed = false,
                loadMoreFailed = false,
                requestId = requestId + 1,
            )
        }

    /** 开始一次请求；不满足条件（已在刷新 / 没有下一页）时返回 null，调用方直接放弃。 */
    fun begin(reset: Boolean): PublicFeedState? {
        if (reset) {
            if (refreshing) return null
            return copy(
                refreshing = true,
                loadingMore = false,
                refreshFailed = false,
                loadMoreFailed = false,
                requestId = requestId + 1,
            )
        }
        if (!canLoadMore) return null
        return copy(
            loadingMore = true,
            loadMoreFailed = false,
            requestId = requestId + 1,
        )
    }

    /** 放弃在飞的请求（切页签 / 离开页面）：清掉加载态并让旧响应失效。 */
    fun abandonRequest(): PublicFeedState = copy(
        refreshing = false,
        loadingMore = false,
        requestId = requestId + 1,
    )

    fun applyResult(result: Result<PublicFeedResponse>, reset: Boolean, requestId: Int): PublicFeedState {
        if (requestId != this.requestId) return this
        return result.fold(
            onSuccess = { applyPage(it, reset) },
            onFailure = {
                if (reset) {
                    copy(refreshing = false, refreshFailed = true)
                } else {
                    copy(loadingMore = false, loadMoreFailed = true)
                }
            },
        )
    }

    private fun applyPage(page: PublicFeedResponse, reset: Boolean): PublicFeedState {
        val incoming = page.items.filter { it.publicId.isNotBlank() }
        val merged = dedupeByPublicId(if (reset) incoming else items + incoming)
        val nextCursor = page.nextCursor ?: incoming.lastOrNull()?.cursor
        // 旧服务端不返回 has_more：满页就认为可能还有下一页，空页一定结束。
        val declaredMore = page.hasMore ?: (incoming.size >= PUBLIC_FEED_PAGE_SIZE)
        // 游标必须严格前进（id 单调递减），否则服务端异常时会无限「加载更多」。
        val cursorAdvanced = reset || (nextCursor != null && (cursor == null || nextCursor < cursor))
        return copy(
            items = merged,
            cursor = nextCursor ?: cursor,
            cursorPinned = incoming.lastOrNull()?.pinned ?: cursorPinned,
            hasMore = declaredMore && nextCursor != null && incoming.isNotEmpty() && cursorAdvanced,
            refreshing = false,
            loadingMore = false,
            refreshFailed = false,
            loadMoreFailed = false,
        )
    }
}

/**
 * 反馈中心三个信息流切片的容器：公开流、我的、公告各自独立保存，
 * 切换页签、刷新公开流、公开流失败都不会清空或串写另外两个切片。
 */
internal data class FeedbackCenterState(
    val public: PublicFeedState = PublicFeedState(),
    val mine: List<FeedbackItem> = emptyList(),
    val mineRefreshing: Boolean = false,
    val mineFailed: Boolean = false,
    val announcements: List<Announcement> = emptyList(),
) {
    fun replaceMine(items: List<FeedbackItem>): FeedbackCenterState = copy(
        mine = dedupeMineByPublicId(items),
        mineRefreshing = false,
        mineFailed = false,
    )

    fun setAnnouncements(items: List<Announcement>): FeedbackCenterState = copy(announcements = items)
}

/** 按 `publicId` 去重并保持首次出现的顺序；空编号的脏数据直接丢弃，避免无 key 崩溃。 */
internal fun dedupeByPublicId(items: List<PublicFeedbackItem>): List<PublicFeedbackItem> {
    val seen = HashSet<String>(items.size)
    val result = ArrayList<PublicFeedbackItem>(items.size)
    items.forEach { item ->
        if (item.publicId.isNotBlank() && seen.add(item.publicId)) {
            result += item
        }
    }
    return result
}

/** 「我的」列表同样按编号去重，防止本机凭证历史残留导致重复 key。 */
internal fun dedupeMineByPublicId(items: List<FeedbackItem>): List<FeedbackItem> {
    val seen = HashSet<String>(items.size)
    val result = ArrayList<FeedbackItem>(items.size)
    items.forEach { item ->
        if (item.publicId.isNotBlank() && seen.add(item.publicId)) {
            result += item
        }
    }
    return result
}
