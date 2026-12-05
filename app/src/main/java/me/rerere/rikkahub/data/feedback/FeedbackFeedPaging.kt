package me.rerere.rikkahub.data.feedback

/**
 * 反馈公开流的分页合并逻辑（纯函数，JVM 可直接测）。
 *
 * 背景：服务端公开流按 `pinned DESC, id DESC` 排序，游标只带 `id`。置顶条目的 id
 * 可能小于上一页的末尾游标，翻页时会再次出现；客户端此前直接 `old + new` 塞进
 * `LazyColumn(key = publicId)`，重复 key 会抛
 * `IllegalArgumentException: Key ... was already used`，表现为点「加载更多」闪退。
 *
 * 这里按 `public_id` 做稳定去重（保留先出现的那条），并且：
 * - 游标取本页最后一条**非置顶**条目的 id（服务端是 `pinned DESC, id DESC`，置顶永远在前，
 *   只有非置顶段才严格按 id 倒序；取置顶条目的 id 会一次跳过一整段）；
 * - 空页、短页、全是重复的页一律判定为到底，防止点击后无限重拉第一页；
 * - 游标没有前进也判定为到底，避免同一页被反复请求。
 */
data class FeedPage(
    val items: List<PublicFeedbackItem>,
    /** 下一次请求要带的 `before`；0 表示服务端没有给出可用游标。 */
    val cursor: Long,
    val hasMore: Boolean,
    /** 本页真正新增的条数；全是重复时为 0。 */
    val added: Int,
)

object FeedbackFeedPaging {
    const val PAGE_SIZE = 20

    fun merge(
        existing: List<PublicFeedbackItem>,
        incoming: List<PublicFeedbackItem>,
        requestedBefore: Long?,
        pageSize: Int = PAGE_SIZE,
    ): FeedPage {
        val byId = LinkedHashMap<String, PublicFeedbackItem>()
        existing.forEach { item ->
            if (item.publicId.isNotBlank()) byId.putIfAbsent(item.publicId, item)
        }
        var added = 0
        incoming.forEach { item ->
            if (item.publicId.isBlank()) return@forEach
            if (byId.putIfAbsent(item.publicId, item) == null) added++
        }

        val cursors = incoming.mapNotNull { it.cursor }
        // 置顶条目永远排在最前，不能拿它当下一页边界；否则会跳过一整段普通条目。
        val lastRegular = incoming.lastOrNull { !it.pinned && it.cursor != null }
        val nextCursor = lastRegular?.cursor ?: cursors.maxOrNull() ?: requestedBefore ?: 0L
        val progressed = requestedBefore == null || nextCursor < requestedBefore
        val pageFull = incoming.size >= pageSize
        val hasMore = incoming.isNotEmpty() &&
            lastRegular != null &&
            cursors.isNotEmpty() &&
            pageFull &&
            progressed &&
            added > 0

        return FeedPage(
            items = byId.values.toList(),
            cursor = nextCursor,
            hasMore = hasMore,
            added = added,
        )
    }

    /** 首次加载/换搜索词：只信任本次响应，旧列表整体丢弃。 */
    fun reset(incoming: List<PublicFeedbackItem>, pageSize: Int = PAGE_SIZE): FeedPage =
        merge(existing = emptyList(), incoming = incoming, requestedBefore = null, pageSize = pageSize)
}

/**
 * 列表请求闸门：重置请求可以随时发起并让旧响应作废；追加请求同一时刻只允许一个，
 * 且只要还有重置在飞就不允许追加（否则会把旧搜索词的结果拼到新列表上）。
 *
 * Compose 里 `if (loading) return` 只挡得住主线程顺序调用；用户快速改搜索词时，
 * 前一个请求的响应仍可能在 reset 之后回来，把旧结果追加到新列表里（又制造重复 key）。
 */
internal class FeedRequestGate {
    internal class Ticket(val generation: Int, val reset: Boolean)

    private var generation = 0
    private var resetsInFlight = 0
    private var appendInFlight = false

    /** @return 本次请求的票据；追加请求在已有请求未结束时返回 null，调用方直接放弃。 */
    fun begin(reset: Boolean): Ticket? {
        if (reset) {
            generation++
            resetsInFlight++
            return Ticket(generation, reset = true)
        }
        if (appendInFlight || resetsInFlight > 0) return null
        appendInFlight = true
        return Ticket(generation, reset = false)
    }

    /** 响应回来时是否还属于当前这一代；换过搜索词/页签的旧响应一律丢弃。 */
    fun isCurrent(ticket: Ticket): Boolean = ticket.generation == generation

    fun finish(ticket: Ticket) {
        if (ticket.reset) {
            resetsInFlight = (resetsInFlight - 1).coerceAtLeast(0)
        } else {
            appendInFlight = false
        }
    }
}
