package me.rerere.rikkahub.data.ai.memory

import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository

/**
 * 一条本轮可见的记忆库：[label] 用于诊断与日志，[scope] 是传给 DAO / 检索层的作用域字符串。
 */
internal data class MemoryScopeEntry(val label: String, val scope: String)

/**
 * RM-039 记忆隔离与显式共享的作用域解析。
 *
 * 隔离层级：
 * - **助手私有库**：默认隔离，只读写当前 `assistant.id` 对应的库；
 * - **项目库**：`useProjectMemory` 打开且助手属于某个 `workspaceId` 时，写入与召回都以项目库为主库，
 *   同一项目下的助手共用这一份；关掉就回到助手私有库；
 * - **会话库**：只对当前 `conversationId` 可见，绝不跨会话泄露；
 * - **显式共享**：`assistant.sharedMemoryGrants` 里列出的助手库按只读并入，未授权的私有库不可见。
 *
 * 全局记忆（`useGlobalMemory`）沿用既有规则：开启后**替换**项目/私有库，而不是合并。
 *
 * 作用域字符串用前缀编码，复用 `memory_file.assistant_id` 这一自由文本列，不需要改数据库 schema：
 * - `project:<workspaceId>`、`session:<conversationId>`；
 * - 共享项直接使用被共享助手的 `id` 字符串（与它自己的库同键，才能真的读到内容）；
 * - 助手私有库仍是 `assistant.id` 原样，全局库仍是 [MemoryRepository.GLOBAL_MEMORY_ID]。
 */
internal object MemoryScopes {
    const val PROJECT_PREFIX = "project:"
    const val SESSION_PREFIX = "session:"

    fun projectScope(workspaceId: Uuid): String = PROJECT_PREFIX + workspaceId
    fun sessionScope(conversationId: Uuid): String = SESSION_PREFIX + conversationId

    fun isProjectScope(scope: String): Boolean = scope.startsWith(PROJECT_PREFIX)

    /** 项目作用域对应的 workspaceId；不是项目库时返回 null。 */
    fun workspaceOf(scope: String): Uuid? =
        if (isProjectScope(scope)) Uuid.parseOrNull(scope.removePrefix(PROJECT_PREFIX)) else null

    /**
     * 按隔离优先级列出本轮可见的记忆库，顺序即召回优先级：
     * 主库（项目或私有）→ 显式共享 → 会话。
     *
     * 项目记忆打开时项目库排在私有库之前，但自己此前写进私有库的记忆仍然可读，不会因为切换模式就"消失"。
     *
     * @param conversationId 当前会话；为 null 时不展开会话库（后台整理、无会话上下文的路径）
     */
    fun visibleScopes(assistant: Assistant, conversationId: Uuid? = null): List<MemoryScopeEntry> {
        if (assistant.useGlobalMemory) {
            return listOf(MemoryScopeEntry("global", MemoryRepository.GLOBAL_MEMORY_ID))
        }
        val entries = LinkedHashSet<MemoryScopeEntry>()
        val projectId = assistant.workspaceId
        if (assistant.useProjectMemory && projectId != null) {
            entries += MemoryScopeEntry("project", projectScope(projectId))
            entries += MemoryScopeEntry("assistant", assistant.id.toString())
        } else {
            entries += MemoryScopeEntry("assistant", assistant.id.toString())
            projectId?.let { entries += MemoryScopeEntry("project", projectScope(it)) }
        }
        // 显式授权：只有列进 grants 的库才会被读，作用域就是对方助手库的键。
        assistant.sharedMemoryGrants.forEach { grant ->
            entries += MemoryScopeEntry("shared", grant.toString())
        }
        conversationId?.let { entries += MemoryScopeEntry("session", sessionScope(it)) }
        return entries.toList()
    }

    /** 这个作用域属于哪一级，用于诊断「这条记忆从哪个库进来」。 */
    fun labelOf(scope: String): String = when {
        scope == MemoryRepository.GLOBAL_MEMORY_ID -> "global"
        isProjectScope(scope) -> "project"
        scope.startsWith(SESSION_PREFIX) -> "session"
        else -> "assistant"
    }

    /** 作用域是否仍然存在：全局库、仍在某个 workspace 里的项目库、仍存在的助手库。 */
    fun scopeExists(scope: String, assistants: List<Assistant>): Boolean = when {
        scope == MemoryRepository.GLOBAL_MEMORY_ID -> true
        isProjectScope(scope) -> workspaceOf(scope)?.let { id -> assistants.any { it.workspaceId == id } } == true
        else -> assistants.any { it.id.toString() == scope }
    }

    /**
     * 这个记忆库应该吸收哪些助手的聊天。
     *
     * - 全局库：所有助手；
     * - 项目库：同一 workspace 下的所有助手（项目记忆本来就是项目范围内的共享上下文）；
     * - 助手私有库：只有它自己。
     */
    fun assistantsForScope(scope: String, assistants: List<Assistant>): List<Assistant> = when {
        scope == MemoryRepository.GLOBAL_MEMORY_ID -> assistants
        isProjectScope(scope) -> workspaceOf(scope)?.let { id -> assistants.filter { it.workspaceId == id } }.orEmpty()
        else -> assistants.filter { it.id.toString() == scope }
    }

    /** 这些助手里有没有人在用这个项目库；没有人的项目库不该被动整理出内容。 */
    fun projectScopeInUse(workspaceId: Uuid, assistants: List<Assistant>): Boolean =
        assistants.any { it.useProjectMemory && it.workspaceId == workspaceId }
}
