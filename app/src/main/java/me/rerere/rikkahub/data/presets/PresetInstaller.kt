package me.rerere.rikkahub.data.presets

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpPresetAuth
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.serverUrl
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import java.io.File
import kotlin.uuid.Uuid

/**
 * 官方预制扩展的安装器：唯一负责“清单 → 用户配置”的落地。
 *
 * 硬规则（对应产品要求第五节）：
 * - 用户删除过（state.removed）的项，安装器永远跳过；升级、重启、恢复备份都不复活；
 * - 用户禁用（state.disabled）的项保留文件但不可见、不进入模型请求；
 * - 用户改过（state.userModified）的项升级时不覆盖；
 * - 删除只动这一项：不碰其他 MCP、技能目录与聊天记录。
 */
class PresetInstaller(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val catalog: PresetCatalog = loadCatalog(context),
) {
    companion object {
        private const val TAG = "PresetInstaller"

        /**
         * 2.2.2 起从官方目录淘汰的预制项：id 到已安装 Skill 目录名。
         *
         * 保留这张表只用于升级迁移，不再有对应的 assets 文件；新安装、恢复默认都不会重建。
         * 依据见 docs/releases/2.2.2.md：依赖境外网络、与内置能力重复或只是提示词包装。
         */
        internal val RETIRED_PRESETS: Map<String, String?> = mapOf(
            "skill.web-reader" to "web-reader",
            "skill.study-coach" to "study-coach",
            "skill.deep-research" to "deep-research",
            "skill.doc-tools" to "doc-tools",
            "skill.code-review" to "code-review",
            "skill.github-helper" to "github-helper",
            "skill.memory-curator" to "memory-curator",
            "skill.writer" to "writer",
            "mcp.github" to null,
            "mcp.context7" to null,
            "mcp.microsoft-learn" to null,
            "mcp.exa" to null,
            "mcp.tavily" to null,
            "mcp.firecrawl" to null,
            "mcp.notion" to null,
            "mcp.sequential-thinking" to null,
        )
        private const val ASSET_ROOT = "presets"
        private const val CATALOG_ASSET = "$ASSET_ROOT/catalog.json"

        fun loadCatalog(context: Context): PresetCatalog = runCatching {
            PresetCatalogLoader.parse(context.assets.open(CATALOG_ASSET).bufferedReader().use { it.readText() })
        }.getOrElse {
            Log.w(TAG, formatExceptionForLog("presets.catalog", it))
            PresetCatalog()
        }

        fun skillsRoot(context: Context): File =
            context.filesDir.resolve(me.rerere.rikkahub.data.files.FileFolders.SKILLS)

        /**
         * 禁用的预制技能名：SkillManager 用它把技能从“可用列表”里摘掉，
         * 这样模型系统提示与 use_skill 都看不到它，文件仍保留以便恢复。
         */
        fun hiddenSkillNames(settings: Settings, catalog: PresetCatalog): Set<String> {
            val bySkill = catalog.items
                .filter { it.kind == PresetKind.SKILL && !it.skillName.isNullOrBlank() }
                .associateBy { it.id }
            return settings.presetExtensions.mapNotNull { state ->
                val item = bySkill[state.id] ?: return@mapNotNull null
                if (state.removed || state.disabled) item.skillName else null
            }.toSet()
        }
    }

    /** 启动/进入设置时调用：补齐缺失项，跳过用户删过的。返回是否有变更。 */
    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        val retired = retireObsoletePresets()
        val settings = settingsStore.settingsFlow.value
        val plan = planInstall(settings, existingSkillNames())
        if (!retired && plan.isEmpty()) return@withContext false

        // 先落文件：文件失败就不写状态，避免“标记已装但目录缺失”
        plan.skillsToInstall.forEach { installSkillFiles(it) }

        settingsStore.update { current ->
            var servers = current.mcpServers
            // 1) 先隔离不可安装的项（如只有 npx/stdio 的 Sequential Thinking）：
            //    2.1.0 把它建成了空地址的 HTTP 服务，实际会去打 localhost:80。
            if (plan.mcpRemovals.isNotEmpty()) {
                servers = servers.filterNot { it.id.toString() in plan.mcpRemovals }
            }
            // 2) 升级修正：只改仍等于旧版地址、且没有用户自定义标记的服务
            plan.mcpUpgrades.forEach { item ->
                val targetId = stateFor(plan.nextStates, item.id).serverId
                    ?: PresetCatalogLoader.stableServerId(item.id)
                servers = servers.map { server ->
                    if (server.id.toString() == targetId || server.ownsPreset(item.id)) {
                        upgradePresetServer(server, item)
                    } else {
                        server
                    }
                }
            }
            // 3) 补齐缺失项
            plan.mcpToAdd.forEach { item ->
                val id = stateFor(plan.nextStates, item.id).serverId
                    ?: PresetCatalogLoader.stableServerId(item.id)
                if (servers.none { it.id.toString() == id }) {
                    buildServer(item, id, enabled = !plan.disabledIds.contains(item.id))?.let {
                        servers = servers + it
                    }
                }
            }
            // 4) 禁用状态同步到 MCP 的 enable 位
            val disabled = plan.disabledIds
            servers = servers.map { server ->
                val owner = plan.serverOwner[server.id.toString()] ?: return@map server
                if (owner in disabled) server.withEnabled(false) else server
            }
            // 5) 内置工具（如循序思考）不写进助手：本机工具是「每个助手各自授权」的能力，
            //    同步/安装只让它出现在助手的本机工具列表里，是否启用由用户在那个助手里决定。
            //    2.1.0 的旧实现会在首次同步时注入所有助手，等于替用户改了模型可见的工具面。
            current.copy(
                mcpServers = servers,
                presetExtensions = plan.nextStates,
            )
        }
        true
    }

    /**
     * 把已从官方目录淘汰、且用户没有改过的预制项从本机清掉。
     *
     * - 只处理 [RETIRED_PRESETS] 里列出的 id，不碰用户自建 MCP / Skill；
     * - `userModified` 的项保留文件、配置和凭据（用户已经把它当成自己的扩展）；
     * - 同时移除助手的 `enabledSkills` 名字，避免留下读不到正文的幽灵技能；
     * - 文件删除失败只记日志，状态仍然清理，下一次启动会重试，不会把设置写坏。
     */
    private suspend fun retireObsoletePresets(): Boolean = withContext(Dispatchers.IO) {
        val settings = settingsStore.settingsFlow.value
        val targets = settings.presetExtensions.filter { state ->
            state.id in RETIRED_PRESETS && !state.userModified
        }
        if (targets.isEmpty()) return@withContext false
        val targetIds = targets.map { it.id }.toSet()
        val skillNames = targets.mapNotNull { RETIRED_PRESETS[it.id] }.toSet()

        skillNames.forEach { name ->
            runCatching { deleteSkillFiles(name) }
                .onFailure { Log.w(TAG, formatExceptionForLog("presets.retire.$name", it)) }
        }

        settingsStore.update { current ->
            val serverIds = current.presetExtensions
                .filter { it.id in targetIds }
                .mapNotNull { it.serverId }
                .toSet()
            current.copy(
                mcpServers = current.mcpServers.filterNot { server ->
                    server.id.toString() in serverIds || server.commonOptions.presetAuth?.presetId in targetIds
                },
                presetExtensions = current.presetExtensions.filterNot { it.id in targetIds },
                assistants = current.assistants.map { assistant ->
                    val kept = assistant.enabledSkills - skillNames
                    if (kept.size == assistant.enabledSkills.size) assistant
                    else assistant.copy(enabledSkills = kept)
                },
            )
        }
        true
    }

    /**
     * 单项启停。MCP 同步 enable 位；Skill 从所有助手的 enabledSkills 里加/减名字。
     *
     * 关键一致性：用户删过某项（文件也删了）之后再点「启用」，状态里 removed 会被清掉，
     * 但文件名只剩在 enabledSkills 里、磁盘上没有 SKILL.md——那是个「幽灵技能」，
     * 模型看得到却读不出内容。所以启用时如果发现文件不在，就重新落一次文件并补齐清单状态。
     */
    suspend fun setEnabled(presetId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        val installed = item.skillName == null || item.skillName in existingSkillNames()
        var plan = planEnable(settingsStore.settingsFlow.value, item, enabled, installed)
        settingsStore.update { current ->
            plan = planEnable(current, item, enabled, installed)
            applyNativePresetState(plan.settings, item, enabled)
        }
        if (plan.reinstallSkill) {
            installSkillFiles(item)
            // 文件补回来后再跑一次计划：清单版本/记录和磁盘对齐，避免下次启动重复安装
            sync()
        }
        true
    }

    /**
     * 记录内置工具预制项的启停状态。
     *
     * 有意不碰 [Settings.assistants]：本机工具按助手授权，预制页的开关只决定
     * 「这项能力是否可用」，具体哪个助手用得到，由用户在「助手 → 本机工具」里开。
     * 早期实现这里会把 option 加进/移出所有助手，等于一次点击改了全部助手的工具面。
     */

    /**
     * 保存预制项凭据（PAT / API Key）。
     *
     * 凭据不写进 headers/url 文本，单独放在 [McpCommonOptions.presetAuth]：
     * 界面可以区分“预制项要求的凭据”和“用户自己加的头”，也不会在日志/诊断里散落。
     */
    suspend fun setCredential(presetId: String, credential: String?): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        val normalized = credential?.trim()?.takeIf { it.isNotBlank() }
        settingsStore.update { settings ->
            val state = settings.presetExtensions.stateOf(presetId)
            val serverId = state.serverId ?: PresetCatalogLoader.stableServerId(item.id)
            settings.copy(
                mcpServers = settings.mcpServers.map { server ->
                    if (server.id.toString() != serverId) {
                        server
                    } else {
                        val auth = server.commonOptions.presetAuth ?: item.toPresetAuth(null)
                        server.clone(
                            commonOptions = server.commonOptions.copy(
                                presetAuth = auth.copy(credential = normalized),
                                oauth = if (auth.allowsOAuth) server.commonOptions.oauth else null,
                            )
                        )
                    }
                },
            )
        }
        true
    }

    /** 按 server id 找到它对应的预制定义；用户自建的服务返回 null。 */
    fun definitionForServer(serverId: String): PresetDefinition? {
        val settings = settingsStore.settingsFlow.value
        val owningState = settings.presetExtensions.firstOrNull { it.serverId == serverId }
        if (owningState != null) return catalog.items.firstOrNull { it.id == owningState.id }
        val launchedId = settings.mcpServers.firstOrNull { it.id.toString() == serverId }
            ?.commonOptions?.presetAuth?.presetId
        return launchedId?.let { id -> catalog.items.firstOrNull { it.id == id } }
    }

    fun definition(presetId: String): PresetDefinition? = catalog.items.firstOrNull { it.id == presetId }

    /** 用户删除：停止加载、移除配置、删文件、清状态为 removed，之后永不自动恢复。 */
    suspend fun remove(presetId: String): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        if (item.kind == PresetKind.SKILL && item.skillName != null) {
            deleteSkillFiles(item.skillName)
        }
        settingsStore.update { settings ->
            // serverId 要在清空之前读：老版本/自定义安装的 server id 不一定是 stableServerId，
            // 先 copy(serverId = null) 再取就永远只能拿到派生 id，会漏删真正的服务器配置。
            val previous = settings.presetExtensions.stateOf(presetId)
            val state = previous.copy(
                removed = true,
                disabled = false,
                serverId = null,
                updatedAt = System.currentTimeMillis(),
            )
            val servers = if (item.kind == PresetKind.MCP) {
                val serverId = previous.serverId ?: PresetCatalogLoader.stableServerId(item.id)
                settings.mcpServers.filterNot { it.id.toString() == serverId }
            } else {
                settings.mcpServers
            }
            settings.copy(
                mcpServers = servers,
                presetExtensions = settings.presetExtensions.upsert(state),
                assistants = when {
                    item.kind == PresetKind.SKILL && item.skillName != null -> {
                        settings.assistants.map { assistant ->
                            if (item.skillName in assistant.enabledSkills) {
                                assistant.copy(enabledSkills = assistant.enabledSkills - item.skillName)
                            } else {
                                assistant
                            }
                        }
                    }

                    item.nativeToolOption != null -> {
                        val option = item.nativeToolOption!!
                        settings.assistants.map { assistant ->
                            if (option in assistant.localTools) {
                                assistant.copy(localTools = assistant.localTools - option)
                            } else {
                                assistant
                            }
                        }
                    }

                    else -> settings.assistants
                },
            )
        }
        true
    }

    /** 用户主动恢复：清 removed/disabled 后重新安装。 */
    suspend fun restore(presetId: String): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        settingsStore.update { settings ->
            settings.copy(
                presetExtensions = settings.presetExtensions.upsert(
                    settings.presetExtensions.stateOf(presetId)
                        .copy(
                            removed = false,
                            disabled = false,
                            userModified = false,
                            // 恢复时允许 sync 再次把内置工具写回助手
                            nativeApplied = false,
                            updatedAt = System.currentTimeMillis()
                        ),
                ),
            )
        }
        if (item.kind == PresetKind.SKILL) installSkillFiles(item)
        sync()
        true
    }

    /** 批量启用/禁用：一次写入，跳过用户删过的项；已删项不会因为“全部启用”复活。 */
    suspend fun setAllEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        val skillNames = catalog.items
            .filter { it.kind == PresetKind.SKILL && it.skillName != null }
            .associateBy { it.id }
        val allPresetSkillNames = skillNames.values.mapNotNull { it.skillName }.toSet()
        settingsStore.update { current ->
            var servers = current.mcpServers
            val nextStates = bulkToggleStates(catalog, current.presetExtensions, enabled).map { state ->
                val item = catalog.items.first { it.id == state.id }
                if (!state.removed && item.kind == PresetKind.MCP) {
                    val serverId = state.serverId ?: PresetCatalogLoader.stableServerId(item.id)
                    servers = servers.map { server ->
                        if (server.id.toString() == serverId) server.withEnabled(enabled) else server
                    }
                }
                state
            }
            val visibleSkillNames = nextStates
                .filter { !it.removed && !it.disabled }
                .mapNotNull { skillNames[it.id]?.skillName }
                .toSet()
            current.copy(
                mcpServers = servers,
                presetExtensions = nextStates,
                assistants = current.assistants.map { assistant ->
                    val kept = assistant.enabledSkills.filterNot { it in allPresetSkillNames }.toSet()
                    val merged: Set<String> = if (enabled) kept + visibleSkillNames else kept
                    // 内置工具不做批量写入：批量开关只处理预制技能与 MCP，本机工具仍按助手授权。
                    if (merged == assistant.enabledSkills) {
                        assistant
                    } else {
                        assistant.copy(enabledSkills = merged)
                    }
                },
            )
        }
    }

    suspend fun removeAllPresets(): Int = withContext(Dispatchers.IO) {
        var count = 0
        catalog.items.forEach { item ->
            if (remove(item.id)) count++
        }
        count
    }

    suspend fun restoreAll(): Int = withContext(Dispatchers.IO) {
        var count = 0
        catalog.items.forEach { item ->
            if (restore(item.id)) count++
        }
        count
    }

    /** 用户编辑过配置后调用：升级不再覆盖它。 */
    suspend fun markUserModified(presetId: String) = withContext(Dispatchers.IO) {
        settingsStore.update { settings ->
            settings.copy(
                presetExtensions = settings.presetExtensions.upsert(
                    settings.presetExtensions.stateOf(
                        presetId
                    ).copy(userModified = true, updatedAt = System.currentTimeMillis()),
                ),
            )
        }
    }

    fun definitions(): List<PresetDefinition> = catalog.items

    // ---- 纯计划：不碰 IO，便于单测 ----

    internal data class InstallPlan(
        val skillsToInstall: List<PresetDefinition> = emptyList(),
        val mcpToAdd: List<PresetDefinition> = emptyList(),
        /** 需要就地修正的已装服务（版本升级 / 2.1.0 错误预制配置）。 */
        val mcpUpgrades: List<PresetDefinition> = emptyList(),
        /** 必须移除的服务 id：预制项在当前平台根本没有可运行的传输实现。 */
        val mcpRemovals: Set<String> = emptySet(),
        val nextStates: List<PresetExtensionState> = emptyList(),
        val disabledIds: Set<String> = emptySet(),
        val serverOwner: Map<String, String> = emptyMap(),
        val stateChanged: Boolean = false,
    ) {
        fun isEmpty(): Boolean =
            skillsToInstall.isEmpty() &&
                mcpToAdd.isEmpty() &&
                mcpUpgrades.isEmpty() &&
                mcpRemovals.isEmpty() &&
                !stateChanged
    }

    /** 单项启停的纯计算结果：要写回的设置、是否需要补文件、以及被操作的 server id。 */
    internal data class EnablePlan(
        val settings: Settings,
        val reinstallSkill: Boolean,
        val serverId: String?,
    )

    internal fun planEnable(
        settings: Settings,
        item: PresetDefinition,
        enabled: Boolean,
        skillInstalled: Boolean,
    ): EnablePlan = computeEnablePlan(settings, item, enabled, skillInstalled)

    internal fun existingSkillNames(): Set<String> = skillsRoot(context).listFiles()
        ?.filter { it.isDirectory && !it.name.startsWith(".") }
        ?.map { it.name }?.toSet().orEmpty()

    internal fun planInstall(settings: Settings, existingSkills: Set<String>): InstallPlan =
        computeInstallPlan(catalog, settings, existingSkills)

    // ---- 文件与配置 ----

    private fun installSkillFiles(item: PresetDefinition) {
        val skillName = item.skillName ?: return
        val root = skillsRoot(context)
        if (!root.exists()) root.mkdirs()
        val target = root.resolve(skillName)
        // 只在目录不存在时复制：用户改过的技能不覆盖
        if (target.exists()) return
        val staging = root.resolve(".$skillName.staging")
        staging.deleteRecursively()
        staging.mkdirs()
        runCatching {
            context.assets.copyTree("$ASSET_ROOT/skills/$skillName", staging)
            if (!staging.renameTo(target)) error("rename failed")
        }.onFailure {
            staging.deleteRecursively()
            Log.w(TAG, formatExceptionForLog("presets.install-skill:$skillName", it))
        }
    }

    private fun deleteSkillFiles(skillName: String) {
        val root = skillsRoot(context)
        val target = root.resolve(skillName)
        if (target.parentFile?.canonicalFile == root.canonicalFile) target.deleteRecursively()
    }

    /**
     * 只为真的有远端传输实现的条目建服务。
     *
     * 返回 null 表示“当前平台装不了”：绝不能退化成空地址的 Streamable HTTP
     * （2.1.0 的 Sequential Thinking 就是这样被连到 localhost:80 的）。
     */
    private fun buildServer(item: PresetDefinition, id: String, enabled: Boolean): McpServerConfig? {
        val url = item.url?.takeIf { it.isNotBlank() } ?: return null
        val options = McpCommonOptions(
            enable = enabled,
            name = item.name,
            presetAuth = item.toPresetAuth(null),
        )
        return when (item.transport) {
            "sse" -> McpServerConfig.SseTransportServer(
                id = Uuid.parse(id),
                commonOptions = options,
                url = url,
            )

            "streamable_http" -> McpServerConfig.StreamableHTTPServer(
                id = Uuid.parse(id),
                commonOptions = options,
                url = url,
            )

            else -> null
        }
    }

    private fun AssetManager.copyTree(assetPath: String, target: File) {
        val children = list(assetPath).orEmpty()
        if (children.isNotEmpty()) {
            target.mkdirs()
            children.forEach { copyTree("$assetPath/$it", target.resolve(it)) }
            return
        }
        try {
            open(assetPath).use { input -> target.outputStream().use { input.copyTo(it) } }
        } catch (_: Exception) {
            target.mkdirs()
        }
    }
}

internal fun PresetDefinition.toPresetAuth(existing: McpPresetAuth?): McpPresetAuth = McpPresetAuth(
    presetId = id,
    mode = when (auth) {
        PresetAuth.NONE -> McpPresetAuth.MODE_NONE
        PresetAuth.API_KEY -> McpPresetAuth.MODE_API_KEY
        PresetAuth.PAT -> McpPresetAuth.MODE_PAT
        PresetAuth.OAUTH -> McpPresetAuth.MODE_OAUTH
    },
    credential = existing?.credential,
    headerName = authHeader,
    headerPrefix = authPrefix,
    queryParam = authQueryParam,
    urlTemplate = authUrlTemplate,
    credentialRequired = !authOptional,
)

/** 预制项是否由内置工具承担，不建 MCP 服务。 */
internal val PresetDefinition.isNative: Boolean
    get() = kind == PresetKind.MCP && transport == "native"

/** 内置工具 id → 助手本地工具开关。新增映射必须同时加进这里，否则开启预制项不会生效。 */
internal val PresetDefinition.nativeToolOption: LocalToolOption?
    get() = when (coveredByNative) {
        "sequential_thinking" -> LocalToolOption.SequentialThinking
        else -> null
    }

internal fun McpServerConfig.ownsPreset(presetId: String): Boolean =
    commonOptions.presetAuth?.presetId == presetId

internal fun List<PresetExtensionState>.stateOf(id: String): PresetExtensionState =
    firstOrNull { it.id == id } ?: PresetExtensionState(id = id)

internal fun List<PresetExtensionState>.upsert(state: PresetExtensionState): List<PresetExtensionState> =
    map { if (it.id == state.id) state else it } + if (any { it.id == state.id }) emptyList() else listOf(state)

/** 批量启停的状态计算：删过的项原样保留，其余只翻转 disabled。 */
internal fun bulkToggleStates(
    catalog: PresetCatalog,
    states: List<PresetExtensionState>,
    enabled: Boolean,
): List<PresetExtensionState> = catalog.items.map { item ->
    val state = states.stateOf(item.id)
    if (state.removed) state else state.copy(disabled = !enabled)
}

/** 纯计划计算：不碰 Android/IO，单测直接喂 catalog 与已存在的技能目录名。 */
internal fun computeInstallPlan(
    catalog: PresetCatalog,
    settings: Settings,
    existingSkills: Set<String>,
): PresetInstaller.InstallPlan {
    val servers = settings.mcpServers
    val states = settings.presetExtensions
    val nextStates = mutableListOf<PresetExtensionState>()
    val skills = mutableListOf<PresetDefinition>()
    val mcps = mutableListOf<PresetDefinition>()
    val upgrades = mutableListOf<PresetDefinition>()
    val removals = mutableSetOf<String>()
    val disabled = mutableSetOf<String>()
    val owner = mutableMapOf<String, String>()

    // 没有可用传输实现的预制 MCP：把 2.1.0 误建出来的服务清掉，而不是留着空地址假装可用
    catalog.items.filter { it.isNative }.forEach { item ->
        val stableId = PresetCatalogLoader.stableServerId(item.id)
        val recordedId = states.firstOrNull { it.id == item.id }?.serverId
        servers.forEach { server ->
            if (server.id.toString() == stableId ||
                server.id.toString() == recordedId ||
                server.ownsPreset(item.id)
            ) {
                removals += server.id.toString()
            }
        }
    }

    catalog.items.forEach { item ->
        val state = states.stateOf(item.id)
        owner[state.serverId ?: PresetCatalogLoader.stableServerId(item.id)] = item.id
        if (state.removed) {
            nextStates += state
            return@forEach
        }
        if (state.disabled) disabled += item.id

        val installed = state.serverId != null &&
            servers.any { it.id.toString() == state.serverId }
        val skillPresent = item.skillName != null && item.skillName in existingSkills
        val needsInstall = when {
            item.kind == PresetKind.SKILL -> !skillPresent
            item.isNative -> false
            // 没有远端地址的条目永远不“安装”，否则会变成空地址的假服务
            item.kind == PresetKind.MCP -> item.url.isNullOrBlank() || !installed
            else -> false
        }
        // 升级只针对“清单记录过已经装过”的项：没有记录说明东西是用户自己装/删好后残留的，
        // 交给下面的“只补记录、不覆盖”分支，不能被当成旧版本覆盖掉。
        val needsUpgrade = !needsInstall &&
            !state.userModified &&
            state.installedVersion in 1 until item.version

        if (needsInstall) {
            when (item.kind) {
                PresetKind.SKILL -> skills += item
                PresetKind.MCP -> if (item.url.isNullOrBlank()) Unit else mcps += item
            }
        }
        if (needsUpgrade && item.kind == PresetKind.MCP && !item.isNative && installed) {
            upgrades += item
        }
        if (needsInstall || needsUpgrade) {
            nextStates += state.copy(
                installedVersion = item.version,
                serverId = if (item.kind == PresetKind.MCP && !item.isNative) {
                    state.serverId ?: PresetCatalogLoader.stableServerId(item.id)
                } else {
                    null
                },
                updatedAt = System.currentTimeMillis(),
            )
        } else if (state.installedVersion == 0) {
            // 已存在文件但清单里没记录（例如用户自己装过同名技能）：只补记录，不覆盖
            nextStates += state.copy(
                installedVersion = item.version,
                userModified = true,
                updatedAt = System.currentTimeMillis(),
            )
        } else {
            nextStates += state
        }
    }

    val next = catalog.items.map { item -> nextStates.first { it.id == item.id } }
    val changed = next.associateBy { it.id } != states.associateBy { it.id }
    return PresetInstaller.InstallPlan(
        skillsToInstall = skills,
        mcpToAdd = mcps,
        mcpUpgrades = upgrades,
        mcpRemovals = removals,
        nextStates = next,
        disabledIds = disabled,
        serverOwner = owner,
        stateChanged = changed,
    )
}

private fun McpServerConfig.withEnabled(enabled: Boolean): McpServerConfig =
    clone(commonOptions = commonOptions.copy(enable = enabled))

/**
 * 单项启停的纯计算：不碰 IO，JVM 单测直接喂 Settings/清单项。
 *
 * - 启用/禁用都清掉 removed（用户显式操作优先于历史删除记录），并写回 disabled；
 * - MCP 只改对应 server 的 enable 位，不动其它服务器；
 * - Skill 把名字加/减进**每个**助手的 enabledSkills，保证同一技能在哪个助手都一致；
 * - 返回 [reinstallSkill]：被删过（removed）或磁盘上已经没有目录的技能，启用时要补文件。
 */
internal fun computeEnablePlan(
    settings: Settings,
    item: PresetDefinition,
    enabled: Boolean,
    skillInstalled: Boolean,
): PresetInstaller.EnablePlan {
    val previous = settings.presetExtensions.stateOf(item.id)
    val state = previous.copy(
        disabled = !enabled,
        removed = false,
        updatedAt = System.currentTimeMillis(),
    )
    val serverId = if (item.kind == PresetKind.MCP) {
        previous.serverId ?: PresetCatalogLoader.stableServerId(item.id)
    } else {
        null
    }
    val servers = if (item.kind == PresetKind.MCP) {
        settings.mcpServers.map { server ->
            if (server.id.toString() == serverId) server.withEnabled(enabled) else server
        }
    } else {
        settings.mcpServers
    }
    val skillName = item.skillName
    val assistants = if (item.kind == PresetKind.SKILL && skillName != null) {
        settings.assistants.map { assistant ->
            val names = if (enabled) {
                assistant.enabledSkills + skillName
            } else {
                assistant.enabledSkills - skillName
            }
            if (names == assistant.enabledSkills) assistant else assistant.copy(enabledSkills = names)
        }
    } else {
        settings.assistants
    }
    val reinstall = item.kind == PresetKind.SKILL &&
        skillName != null &&
        enabled &&
        (previous.removed || !skillInstalled)
    return PresetInstaller.EnablePlan(
        settings = settings.copy(
            mcpServers = servers,
            presetExtensions = settings.presetExtensions.upsert(state),
            assistants = assistants,
        ),
        reinstallSkill = reinstall,
        serverId = serverId,
    )
}

/** 就地修正旧版预制配置；保留用户改过的地址、请求头、工具开关与启停状态。 */
internal fun upgradePresetServer(server: McpServerConfig, item: PresetDefinition): McpServerConfig {
    // presetAuth 非空说明已经是新版结构，迁移过一次就不再动，避免反复覆盖
    if (server.commonOptions.presetAuth != null) return server

    val currentUrl = server.serverUrl
    val legacy = item.legacyUrls
    val keepUserUrl = currentUrl.isNotBlank() && currentUrl !in legacy &&
        currentUrl != item.url.orEmpty()
    val targetUrl = if (keepUserUrl) currentUrl else item.url ?: currentUrl

    val auth = item.toPresetAuth(null)
    val oauth = when {
        item.auth == PresetAuth.OAUTH -> server.commonOptions.oauth
        // 旧版“点了授权但没拿到令牌”的残留状态会继续触发 OAuth 探测，迁移时清掉
        server.commonOptions.oauth?.accessToken.isNullOrBlank() -> null
        else -> server.commonOptions.oauth
    }
    val options = server.commonOptions.copy(presetAuth = auth, oauth = oauth)
    return when (server) {
        is McpServerConfig.SseTransportServer -> server.copy(url = targetUrl, commonOptions = options)
        is McpServerConfig.StreamableHTTPServer -> server.copy(url = targetUrl, commonOptions = options)
    }
}

internal fun stateFor(states: List<PresetExtensionState>, id: String): PresetExtensionState =
    states.firstOrNull { it.id == id } ?: PresetExtensionState(id = id)

/**
 * 记录内置工具预制项的启停状态（纯函数，便于在 JVM 上直接断言）。
 *
 * 有意不碰 [Settings.assistants]：本机工具按助手授权，预制页的开关只决定
 * 「这项能力是否可用」，具体哪个助手用得到，由用户在「助手 → 本机工具」里开。
 */
internal fun applyNativePresetState(
    settings: Settings,
    item: PresetDefinition,
    enabled: Boolean,
): Settings {
    if (item.nativeToolOption == null) return settings
    val previous = settings.presetExtensions.stateOf(item.id)
    val state = previous.copy(
        nativeApplied = previous.nativeApplied || enabled,
        updatedAt = System.currentTimeMillis(),
    )
    return settings.copy(presetExtensions = settings.presetExtensions.upsert(state))
}
