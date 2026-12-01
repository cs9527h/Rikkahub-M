package me.rerere.rikkahub.data.repository

import me.rerere.rikkahub.data.model.MessageNode

/**
 * 一次整会话写入对 message_node 表的最小修改计划。
 *
 * 会话编辑/生成绝大多数时候只改尾部节点或追加节点；整表 delete+insert 会把所有历史 JSON
 * 重新序列化并写盘，万条会话每次落库都放大成 O(n)。这里只在节点 id 顺序保持前缀时走增量，
 * 任何删除、重排、分支替换都回退整表替换，宁可慢也不能写坏。
 */
internal sealed interface MessageNodeWritePlan {
    data object ReplaceAll : MessageNodeWritePlan

    /**
     * [updateFrom] 起是已有节点的更新范围（到旧列表末尾）；[appendFrom] 起是新节点。
     * 没有已有节点需要更新时 [updateFrom] 为 null。
     */
    data class Tail(
        val updateFrom: Int?,
        val appendFrom: Int,
    ) : MessageNodeWritePlan {
        /** 节点表和 FTS 从这一位开始需要重建。 */
        val rewriteFrom: Int get() = updateFrom ?: appendFrom
    }
}

internal fun planMessageNodeWrite(
    previous: List<MessageNode>?,
    current: List<MessageNode>,
): MessageNodeWritePlan {
    if (previous == null || previous.isEmpty() || current.isEmpty()) {
        return MessageNodeWritePlan.ReplaceAll
    }
    if (previous.size > current.size) return MessageNodeWritePlan.ReplaceAll

    // 旧节点必须仍是新列表的同位置前缀；一旦重排/替换/删除就整表替换。
    previous.indices.forEach { index ->
        if (previous[index].id != current[index].id) return MessageNodeWritePlan.ReplaceAll
    }

    val firstChanged = previous.indices.firstOrNull { previous[it] != current[it] }
        ?: previous.size
    return MessageNodeWritePlan.Tail(
        updateFrom = firstChanged.takeIf { it <= previous.lastIndex },
        appendFrom = previous.size,
    )
}
