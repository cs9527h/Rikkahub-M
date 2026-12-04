package me.rerere.rikkahub.data.ai.memory

import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.MemoryRepository
import kotlin.uuid.Uuid

/** What kind of library a scope string denotes. Used for diagnostics and access checks. */
internal enum class MemoryScopeKind { GLOBAL, ASSISTANT, PROJECT, SESSION, SHARED }

/**
 * 一条本轮可见的记忆库：[label] 用于诊断与日志，[scope] 是传给 DAO / 检索层的作用域字符串。
 *
 * [writable] 只对「本轮的主库」为 true；显式共享、同工作区项目库和会话库都是只读补充。
 */
internal data class MemoryScopeEntry(
    val label: String,
    val scope: String,
    val kind: MemoryScopeKind = MemoryScopes.kindOf(scope),
    val writable: Boolean = false,
)

/** 项目的稳定身份。项目 id 永远来自持久化的 workspace id，与当前助手 id 无关。 */
internal data class ProjectMemoryIdentity(val workspaceId: Uuid, val name: String? = null) {
    val scope: String get() = MemoryScopes.projectScope(workspaceId)
}

/** 整理历史时，按作用域决定哪些会话可以进入这个记忆库。 */
internal sealed interface MemoryHistoryFilter {
    data object All : MemoryHistoryFilter
    data class Assistant(val assistantId: String) : MemoryHistoryFilter
    data class Project(val workspaceId: Uuid) : MemoryHistoryFilter
    data class Session(val conversationId: Uuid) : MemoryHistoryFilter
}

/**
 * RM-039 记忆隔离与显式共享的作用域解析。
 *
 * 三级隔离 + 一条显式共享路径：
 * - **全局库**：开启 `useGlobalMemory` 后替换所有库，所有助手共用一份；
 * - **项目库**：绑定项目（持久化的 workspace id）后，同项目的所有会话/助手共享一条库；
 * - **会话库**：只对当前 `conversationId` 可见，绝不跨会话泄露；
 * - **助手私有库**：默认隔离，只读写当前 `assistant.id` 对应的库；
 * - **显式共享**：`sharedMemoryGrants` / `sharedMemoryScopeIds` 列出的库才会被共享进来，只读。
 *
 * 作用域字符串用前缀编码，复用 `memory_file.assistant_id` 这一自由文本列：
 * `project:<workspaceId>`、`session:<conversationId>`、`shared:<grantId>`；助手私有库仍是
 * `assistant.id` 原样，全局库仍是 [MemoryRepository.GLOBAL_MEMORY_ID]。
 *
 * **项目不可用（尚未绑定或已被删除）时返回空作用域，绝不回退到助手私有库。** 这是项目记忆
 * 与助手私有记忆之间不能互相串用的硬边界。
 */
internal object MemoryScopes {
    const val PROJECT_PREFIX = "project:"
    const val SESSION_PREFIX = "session:"
    const val SHARED_PREFIX = "shared:"

    /** 开启了项目模式但项目 id 缺失时使用的哨兵作用域；Uuid 不可能等于它，所以不会命中任何真实库。 */
    const val UNAVAILABLE_PROJECT_SCOPE = "project:__unavailable__"

    fun projectScope(workspaceId: Uuid): String = PROJECT_PREFIX + workspaceId
    fun sessionScope(conversationId: Uuid): String = SESSION_PREFIX + conversationId
    fun sharedScope(grantId: Uuid): String = SHARED_PREFIX + grantId

    fun isProjectScope(scope: String): Boolean = scope.startsWith(PROJECT_PREFIX)
    fun isSessionScope(scope: String): Boolean = scope.startsWith(SESSION_PREFIX)

    /** 从 `project:<uuid>` 解析持久化的项目 id；非法/哨兵作用域返回 null。 */
    fun projectIdOf(scope: String): Uuid? = scope
        .takeIf(::isProjectScope)
        ?.removePrefix(PROJECT_PREFIX)
        ?.takeIf { it.isNotBlank() }
        ?.let(Uuid::parseOrNull)

    fun conversationIdOf(scope: String): Uuid? = scope
        .takeIf(::isSessionScope)
        ?.removePrefix(SESSION_PREFIX)
        ?.takeIf { it.isNotBlank() }
        ?.let(Uuid::parseOrNull)

    /**
     * 按隔离优先级列出本轮可见的记忆库，顺序即召回优先级：主库 → 显式共享 → 项目补充 → 会话。
     *
     * @param assistant 当前助手（调用方必须先套用会话级配置，见 `Settings.getAssistantOf`）
     * @param conversationId 当前会话；为 null 时不展开会话库（后台整理、无会话上下文的路径）
     * @param projectAvailable 项目是否仍然存在。项目模式下传 false 会得到空列表；
     *   尚未绑定项目的助手在项目模式下同样得到空列表，不会退回私有库。
     */
    fun visibleScopes(
        assistant: Assistant,
        conversationId: Uuid? = null,
        projectAvailable: Boolean = true,
    ): List<MemoryScopeEntry> {
        // 关掉记忆就不该展开任何库：召回、工具、整理都以此为准，避免“关了还在读”。
        if (!assistant.enableMemory) return emptyList()
        if (assistant.useGlobalMemory) {
            return listOf(
                MemoryScopeEntry(
                    label = "global",
                    scope = MemoryRepository.GLOBAL_MEMORY_ID,
                    kind = MemoryScopeKind.GLOBAL,
                    writable = true,
                )
            )
        }

        val projectId = assistant.workspaceId
        val projectMode = assistant.writeToProjectMemory
        if (projectMode && (projectId == null || !projectAvailable)) {
            // 项目模式没有可用项目：整轮不读也不写。不要拿私有库顶上，否则项目内容会串到个人库。
            return emptyList()
        }

        // scope -> entry，同一个库只出现一次：授权共享的库恰好也是项目库时不重复扫描。
        val entries = LinkedHashMap<String, MemoryScopeEntry>()
        fun add(label: String, scope: String, writable: Boolean = false) {
            if (scope.isBlank()) return
            val existing = entries[scope]
            // 同一作用域先以主库身份出现时，后续只读入口不能把它降级成只读。
            if (existing == null || (writable && !existing.writable)) {
                entries[scope] = MemoryScopeEntry(label, scope, kindOf(scope), writable)
            }
        }

        if (projectMode) {
            // 项目模式：项目库就是本助手的主库。私有库不再参与召回，避免「写项目、读私有」两套内容。
            add("project", projectScope(projectId!!), writable = true)
        } else {
            add("assistant", assistant.id.toString(), writable = true)
        }
        // 显式授权的真实记忆库（助手 id / project: / session: 等），只读不写。
        assistant.sharedMemoryScopeIds.forEach { scope ->
            if (scope != UNAVAILABLE_PROJECT_SCOPE) add("shared", scope)
        }
        assistant.sharedMemoryGrants.forEach { grant -> add("shared", sharedScope(grant)) }
        // 助手模式仍可读同工作区的项目库；项目模式下项目库已经在第一位，不重复加入。
        if (!projectMode && projectId != null && projectAvailable) {
            add("project", projectScope(projectId))
        }
        conversationId?.let { add("session", sessionScope(it)) }
        return entries.values.toList()
    }

    /** 本轮唯一可写的库；全局/助手/项目三级各自解析，项目不可用时为 null。 */
    fun writeScope(
        assistant: Assistant,
        conversationId: Uuid? = null,
        projectAvailable: Boolean = true,
    ): String? = visibleScopes(assistant, conversationId, projectAvailable).firstOrNull { it.writable }?.scope

    /** 整理历史时这个记忆库允许吸收哪些会话。 */
    fun historyFilter(scope: String): MemoryHistoryFilter = when {
        scope == MemoryRepository.GLOBAL_MEMORY_ID -> MemoryHistoryFilter.All
        isProjectScope(scope) -> projectIdOf(scope)?.let(MemoryHistoryFilter::Project)
            ?: MemoryHistoryFilter.Assistant("")
        isSessionScope(scope) -> conversationIdOf(scope)?.let(MemoryHistoryFilter::Session)
            ?: MemoryHistoryFilter.Assistant("")
        scope.startsWith(SHARED_PREFIX) -> MemoryHistoryFilter.Assistant("")
        else -> MemoryHistoryFilter.Assistant(scope)
    }

    /** 这个作用域属于哪一级，用于诊断「这条记忆从哪个库进来」。 */
    fun kindOf(scope: String): MemoryScopeKind = when {
        scope == MemoryRepository.GLOBAL_MEMORY_ID -> MemoryScopeKind.GLOBAL
        scope.startsWith(PROJECT_PREFIX) -> MemoryScopeKind.PROJECT
        scope.startsWith(SESSION_PREFIX) -> MemoryScopeKind.SESSION
        scope.startsWith(SHARED_PREFIX) -> MemoryScopeKind.SHARED
        else -> MemoryScopeKind.ASSISTANT
    }

    fun labelOf(scope: String): String = kindOf(scope).name.lowercase()
}
