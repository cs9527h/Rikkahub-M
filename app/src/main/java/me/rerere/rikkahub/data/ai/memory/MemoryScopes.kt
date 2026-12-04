package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import kotlin.uuid.Uuid

/**
 * 一条本轮可见的记忆库：[label] 用于诊断与日志，[scope] 是传给 DAO / 检索层的作用域字符串。
 */
internal data class MemoryScopeEntry(val label: String, val scope: String)

/**
 * RM-039 记忆隔离与显式共享的作用域解析。
 *
 * 三级隔离 + 一条显式共享路径：
 * - **助手私有库**：默认隔离，只读写当前 `assistant.id` 对应的库；
 * - **项目库**：同一 `workspaceId`（项目）下的助手共享一条项目库；
 * - **会话库**：只对当前 `conversationId` 可见，绝不跨会话泄露；
 * - **显式共享**：`assistant.sharedMemoryGrants` 列出的库才会被共享进来，未授权的私有库不可见。
 *
 * 全局记忆（`useGlobalMemory`）沿用既有规则：开启后**替换**私有库，而不是把私有库和全局库隐式合并。
 *
 * 作用域字符串用前缀编码，复用 `memory_file.assistant_id` 这一自由文本列，不需要改数据库 schema：
 * - `project:<workspaceId>`、`session:<conversationId>`、`shared:<grantId>`；
 * - 助手私有库仍是 `assistant.id` 原样，全局库仍是 [MemoryRepository.GLOBAL_MEMORY_ID]。
 */
internal object MemoryScopes {
    const val PROJECT_PREFIX = "project:"
    const val SESSION_PREFIX = "session:"
    const val SHARED_PREFIX = "shared:"

    fun projectScope(workspaceId: Uuid): String = PROJECT_PREFIX + workspaceId
    fun sessionScope(conversationId: Uuid): String = SESSION_PREFIX + conversationId
    fun sharedScope(grantId: Uuid): String = SHARED_PREFIX + grantId

    /**
     * 按隔离优先级列出本轮可见的记忆库，顺序即召回优先级：私有 → 显式共享 → 项目 → 会话。
     *
     * @param assistant 当前助手
     * @param conversationId 当前会话；为 null 时不展开会话库（后台整理、无会话上下文的路径）
     */
    fun visibleScopes(assistant: Assistant, conversationId: Uuid? = null): List<MemoryScopeEntry> {
        if (assistant.useGlobalMemory) {
            return listOf(MemoryScopeEntry("global", MemoryRepository.GLOBAL_MEMORY_ID))
        }
        // scope -> label，同一个库只出现一次：授权共享的库恰好也是项目库时不重复扫描。
        val entries = LinkedHashMap<String, String>()
        fun add(label: String, scope: String) {
            if (scope.isNotBlank()) entries.putIfAbsent(scope, label)
        }
        val projectId = assistant.workspaceId?.takeIf { assistant.writeToProjectMemory }
        if (projectId != null) {
            // 项目模式：项目库就是本助手的主库。私有库不再参与召回，避免「写项目、读私有」两套内容。
            add("project", projectScope(projectId))
        } else {
            add("assistant", assistant.id.toString())
        }
        // 显式授权的真实记忆库（助手 id / project: / session: 等），只读不写。
        assistant.sharedMemoryScopeIds.forEach { scope -> add("shared", scope) }
        assistant.sharedMemoryGrants.forEach { grant ->
            add("shared", sharedScope(grant))
        }
        // 助手模式仍可读同工作区的项目库；项目模式下项目库已经在第一位，不重复加入。
        if (projectId == null) {
            assistant.workspaceId?.let { add("project", projectScope(it)) }
        }
        conversationId?.let { add("session", sessionScope(it)) }
        return entries.map { (scope, label) -> MemoryScopeEntry(label, scope) }
    }

    /** 这个作用域属于哪一级，用于诊断「这条记忆从哪个库进来」。 */
    fun labelOf(scope: String): String = when {
        scope == MemoryRepository.GLOBAL_MEMORY_ID -> "global"
        scope.startsWith(PROJECT_PREFIX) -> "project"
        scope.startsWith(SESSION_PREFIX) -> "session"
        scope.startsWith(SHARED_PREFIX) -> "shared"
        else -> "assistant"
    }
}
