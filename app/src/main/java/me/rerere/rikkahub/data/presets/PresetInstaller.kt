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
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import java.io.File
import kotlin.uuid.Uuid

/**
 * 官方预制扩展的安装器：唯一负责“清单 → 用户配置”的落地。
 *
 * 2.1.0 的真实反馈是“一次装太多、要授权的全连不上”。因此这里按三层执行：
 * - 默认项：免费、无需账号、已实测可用，随应用补齐；
 * - 可选安装项：需要账号 / 付费 Key / OAuth，默认不落文件、不建服务、不注入工具，只有用户
 *   主动开启（`optedIn`）后才安装；
 * - 不可用项：不再出现在清单里，升级时只清理 2.1.0 误建的空壳服务，且只清没被用户改过的。
 *
 * 硬规则（对应用户要求第 6 条）：
 * - `removed` 项永远跳过，升级、重启、恢复备份都不复活；
 * - `userModified` 项的地址/请求头/工具开关一律不动，升级只推进版本号；
 * - 删除/迁移只动预制项自己的服务与文件，不碰用户自建 MCP、技能目录和聊天记录。
 */
class PresetInstaller(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val catalog: PresetCatalog = loadCatalog(context),
) {
    companion object {
        private const val TAG = "PresetInstaller"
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
         *
         * 可选安装项在用户没主动选择前同样不可见——2.1.0 把 weread 这类需要 Key 的技能
         * 直接摆进列表，用户点开只会得到“未配置”的报错。
         */
        fun hiddenSkillNames(settings: Settings, catalog: PresetCatalog): Set<String> {
            val bySkill = catalog.items
                .filter { it.kind == PresetKind.SKILL && !it.skillName.isNullOrBlank() }
                .associateBy { it.id }
            return settings.presetExtensions.mapNotNull { state ->
                val item = bySkill[state.id] ?: return@mapNotNull null
                val hidden = state.removed || state.disabled || (item.isOptional && !state.optedIn)
                if (hidden) item.skillName else null
            }.toSet()
        }
    }

    /** 启动/进入设置时调用：补齐缺失项，跳过用户删过的与未选择的可选项。返回是否有变更。 */
    suspend fun sync(): Boolean = withContext(Dispatchers.IO) {
        val settings = settingsStore.settingsFlow.value
        val plan = planInstall(settings, existingSkillNames())
        if (plan.isEmpty()) return@withContext false

        // 先落文件：文件失败就不写状态，避免“标记已装但目录缺失”
        plan.skillsToInstall.forEach { installSkillFiles(it) }

        settingsStore.update { current ->
            var servers = current.mcpServers
            // 1) 先隔离不可安装/已下线的项（2.1.0 的 Sequential Thinking 空壳服务）
            if (plan.mcpRemovals.isNotEmpty()) {
                val removals = plan.mcpRemovals
                servers = servers.filterNot { it.id.toString() in removals }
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
            // 3) 补齐缺失项；没有远端地址的条目不会变成空壳服务
            plan.mcpToAdd.forEach { item ->
                val id = stateFor(plan.nextStates, item.id).serverId
                    ?: PresetCatalogLoader.stableServerId(item.id)
                if (servers.none { it.id.toString() == id }) {
                    buildServer(item, id, enabled = !plan.disabledIds.contains(item.id))?.let {
                        servers = servers + it
                    }
                }
            }
            // 4) 禁用 / 可选未启用状态同步到 MCP 的 enable 位
            val disabled = plan.disabledIds
            servers = servers.map { server ->
                val owner = plan.serverOwner[server.id.toString()] ?: return@map server
                if (owner in disabled) server.withEnabled(false) else server
            }
            current.copy(
                mcpServers = servers,
                presetExtensions = plan.nextStates,
            )
        }
        true
    }

    /**
     * 单项启停。MCP 同步 enable 位；Skill 从所有助手的 enabledSkills 里加/减名字。
     *
     * 关键一致性：用户删过某项（文件也删了）之后再点「启用」，状态里 removed 会被清掉，
     * 但文件名只剩在 enabledSkills 里、磁盘上没有 SKILL.md——那是个「幽灵技能」，
     * 模型看得到却读不出内容。所以启用时如果发现文件/服务不在，就重新落一次并补齐清单状态。
     */
    suspend fun setEnabled(presetId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        val installed = item.skillName == null || item.skillName in existingSkillNames()
        var plan = planEnable(settingsStore.settingsFlow.value, item, enabled, installed)
        settingsStore.update { current ->
            plan = planEnable(current, item, enabled, installed)
            plan.settings
        }
        if (enabled) {
            // 可选安装项第一次启用时还没有文件/服务，这里统一补齐；默认项也会顺手完成升级迁移
            sync()
        } else if (plan.reinstallSkill) {
            installSkillFiles(item)
        }
        true
    }

    /**
     * 保存预制项凭据（PAT / API Key）。
     *
     * 凭据不写进 headers/url 文本，单独放在 [McpCommonOptions.presetAuth]：
     * 界面能区分“预制项要求的凭据”和“用户自己加的头”，也不会在日志/诊断里散落。
     * 保存凭据本身视为用户主动选择安装该可选项。
     */
    suspend fun setCredential(presetId: String, credential: String?): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        if (item.kind != PresetKind.MCP) return@withContext false
        val normalized = credential?.trim()?.takeIf { it.isNotBlank() }
        // 先让可选项落地，再写凭据；否则服务不存在时凭据会写到空气里
        settingsStore.update { settings ->
            settings.copy(
                presetExtensions = settings.presetExtensions.upsert(
                    settings.presetExtensions.stateOf(presetId).copy(
                        optedIn = true,
                        removed = false,
                        disabled = false,
                        updatedAt = System.currentTimeMillis(),
                    ),
                ),
            )
        }
        sync()
        settingsStore.update { settings ->
            val state = settings.presetExtensions.stateOf(presetId)
            val serverId = state.serverId ?: PresetCatalogLoader.stableServerId(item.id)
            settings.copy(
                mcpServers = settings.mcpServers.map { server ->
                    if (server.id.toString() != serverId && !server.ownsPreset(item.id)) {
                        server
                    } else {
                        val auth = server.commonOptions.presetAuth ?: item.toPresetAuth(null)
                        server.withCommonOptions(
                            server.commonOptions.copy(
                                presetAuth = auth.copy(credential = normalized),
                            ),
                        )
                    }
                },
            )
        }
        true
    }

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
                settings.mcpServers.filterNot {
                    it.id.toString() == serverId || it.ownsPreset(item.id)
                }
            } else settings.mcpServers
            settings.copy(
                mcpServers = servers,
                presetExtensions = settings.presetExtensions.upsert(state),
                assistants = if (item.kind == PresetKind.SKILL && item.skillName != null) {
                    settings.assistants.map { assistant ->
                        if (item.skillName in assistant.enabledSkills) {
                            assistant.copy(enabledSkills = assistant.enabledSkills - item.skillName)
                        } else assistant
                    }
                } else settings.assistants,
            )
        }
        true
    }

    /** 用户主动恢复：清 removed/disabled 后重新安装（可选项同时视为已选择）。 */
    suspend fun restore(presetId: String): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        settingsStore.update { settings ->
            settings.copy(
                presetExtensions = settings.presetExtensions.upsert(
                    settings.presetExtensions.stateOf(presetId)
                        .copy(
                            removed = false,
                            disabled = false,
                            optedIn = true,
                            userModified = false,
                            updatedAt = System.currentTimeMillis(),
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
                    if (merged == assistant.enabledSkills) assistant else assistant.copy(enabledSkills = merged)
                },
            )
        }
        if (enabled) sync()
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
                    settings.presetExtensions.stateOf(presetId).copy(
                        userModified = true,
                        updatedAt = System.currentTimeMillis(),
                    ),
                ),
            )
        }
    }

    fun definitions(): List<PresetDefinition> = catalog.items

    fun definitionsFor(install: PresetInstall): List<PresetDefinition> =
        catalog.items.filter { it.install == install }

    fun definition(presetId: String): PresetDefinition? = catalog.items.firstOrNull { it.id == presetId }

    /** 按 server id 找到它对应的预制定义；用户自建的服务返回 null。 */
    fun definitionForServer(serverId: String): PresetDefinition? {
        val settings = settingsStore.settingsFlow.value
        val owningState = settings.presetExtensions.firstOrNull { it.serverId == serverId }
        if (owningState != null) return catalog.items.firstOrNull { it.id == owningState.id }
        val launchedId = settings.mcpServers.firstOrNull { it.id.toString() == serverId }
            ?.commonOptions?.presetAuth?.presetId
        return launchedId?.let { id -> catalog.items.firstOrNull { it.id == id } }
    }

    // ---- 纯计划：不碰 IO，便于单测 ----

    internal data class InstallPlan(
        val skillsToInstall: List<PresetDefinition> = emptyList(),
        val mcpToAdd: List<PresetDefinition> = emptyList(),
        /** 需要就地修正的已装服务（版本升级 / 2.1.0 错误预制配置）。 */
        val mcpUpgrades: List<PresetDefinition> = emptyList(),
        /** 必须移除的服务 id：预制项已下线，或在当前平台没有可运行的传输实现。 */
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

/** 2.1.0 发布过、但在 Android 端没有可运行实现、已在 2.2 清单中下线的预制项。 */
internal data class RetiredPreset(
    val id: String,
    /** 2.1.0 建出来的空地址/旧地址；只有仍等于这些值才清理。 */
    val legacyUrls: List<String> = listOf(""),
)

internal val RETIRED_PRESETS: List<RetiredPreset> = listOf(
    // 官方实现只有 STDIO（npx），Android 没有 Node 运行时；2.1.0 误建为地址为空的 HTTP 服务。
    RetiredPreset(id = "mcp.sequential-thinking", legacyUrls = listOf("")),
)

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

/** 服务是否由某个预制项创建（用户自建的服务没有这个标记）。 */
internal fun McpServerConfig.ownsPreset(presetId: String): Boolean =
    commonOptions.presetAuth?.presetId == presetId

internal fun List<PresetExtensionState>.stateOf(id: String): PresetExtensionState =
    firstOrNull { it.id == id } ?: PresetExtensionState(id = id)

internal fun List<PresetExtensionState>.upsert(state: PresetExtensionState): List<PresetExtensionState> =
    map { if (it.id == state.id) state else it } + if (any { it.id == state.id }) emptyList() else listOf(state)

internal fun stateFor(states: List<PresetExtensionState>, id: String): PresetExtensionState =
    states.firstOrNull { it.id == id } ?: PresetExtensionState(id = id)

/** 批量启停的状态计算：删过的项原样保留，其余翻转 disabled；启用可选项等于用户主动安装。 */
internal fun bulkToggleStates(
    catalog: PresetCatalog,
    states: List<PresetExtensionState>,
    enabled: Boolean,
): List<PresetExtensionState> = catalog.items.map { item ->
    val state = states.stateOf(item.id)
    if (state.removed) {
        state
    } else {
        state.copy(
            disabled = !enabled,
            optedIn = state.optedIn || (enabled && item.isOptional),
            updatedAt = System.currentTimeMillis(),
        )
    }
}

/** 找到某个预制项在用户配置里的服务；返回 null 说明还没落地。 */
internal fun findOwnedServer(
    servers: List<McpServerConfig>,
    item: PresetDefinition,
    state: PresetExtensionState,
): McpServerConfig? {
    val ids = setOfNotNull(state.serverId, PresetCatalogLoader.stableServerId(item.id))
    return servers.firstOrNull { it.id.toString() in ids || it.ownsPreset(item.id) }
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
    val referencedIds = mutableSetOf<String>()

    // 下线项：只清理 2.1.0 建出来的空地址/旧地址服务，用户改过地址的一律不动。
    RETIRED_PRESETS.forEach { retired ->
        val retiredState = states.firstOrNull { it.id == retired.id }
        if (retiredState?.userModified == true) return@forEach
        val retiredIds = setOfNotNull(
            retiredState?.serverId,
            PresetCatalogLoader.stableServerId(retired.id),
        )
        servers.forEach { server ->
            val ownedByRetired = server.id.toString() in retiredIds || server.ownsPreset(retired.id)
            val untouchedUrl = server.serverUrl.isBlank() || server.serverUrl in retired.legacyUrls
            val noUserAuth = server.commonOptions.headers.isEmpty()
            if (ownedByRetired && untouchedUrl && noUserAuth) {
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

        // 2.1.0 没有“可选安装”概念，用户可能已经把它显式加进某个助手。
        // 这种明确引用视为用户已经选择，升级时不能因为清单改成可选就把它藏起来/关掉。
        val referencedByUser = when (item.kind) {
            PresetKind.SKILL -> item.skillName != null &&
                settings.assistants.any { item.skillName in it.enabledSkills }

            PresetKind.MCP -> {
                val ids = setOfNotNull(state.serverId, PresetCatalogLoader.stableServerId(item.id))
                settings.assistants.any { assistant -> assistant.mcpServers.any { it.toString() in ids } }
            }
        }
        val optedIn = state.optedIn || referencedByUser
        if (referencedByUser) referencedIds += item.id

        // 可选安装项：用户没主动选择前不落地、不连接。2.1.0 已经装过且没改过的，
        // 只关掉连接（保留配置与文件），用户点「启用」即可恢复，不需要重新填凭据。
        if (item.isOptional && !optedIn) {
            val owned = findOwnedServer(servers, item, state)
            val skillPresent = item.skillName != null && item.skillName in existingSkills
            if (owned != null && !state.userModified) {
                disabled += item.id
                // 顺手把 2.1.0 的错误配置修好，用户之后启用时不会又撞上 401
                if (canUpgradeInPlace(servers, item, state)) upgrades += item
                nextStates += state.copy(
                    disabled = true,
                    serverId = owned.id.toString(),
                    installedVersion = item.version,
                    updatedAt = System.currentTimeMillis(),
                )
            } else if (item.kind == PresetKind.SKILL && skillPresent) {
                // 文件已在（2.1.0 装过），只是默认不启用；补记录但不标成用户修改
                nextStates += state.copy(
                    installedVersion = item.version,
                    updatedAt = System.currentTimeMillis(),
                )
            } else {
                nextStates += state
            }
            return@forEach
        }

        if (state.disabled) disabled += item.id

        val installed = findOwnedServer(servers, item, state) != null
        val skillPresent = item.skillName != null && item.skillName in existingSkills
        val needsInstall = when (item.kind) {
            PresetKind.SKILL -> !skillPresent
            PresetKind.MCP -> !installed && !item.url.isNullOrBlank()
        }
        // 升级只针对“清单记录过已经装过”的项：没有记录说明东西是用户自己装/删好后残留的，
        // 交给下面的“只补记录、不覆盖”分支，不能被当成旧版本覆盖掉。
        val versionBehind = state.installedVersion in 1 until item.version
        val needsUpgrade = !needsInstall && versionBehind &&
            !state.userModified &&
            (item.kind != PresetKind.MCP || canUpgradeInPlace(servers, item, state))

        if (needsInstall) {
            when (item.kind) {
                PresetKind.SKILL -> skills += item
                PresetKind.MCP -> mcps += item
            }
        }
        if (needsUpgrade && item.kind == PresetKind.MCP) {
            upgrades += item
        }
        when {
            needsInstall || needsUpgrade -> nextStates += state.copy(
                installedVersion = item.version,
                serverId = if (item.kind == PresetKind.MCP) {
                    state.serverId ?: PresetCatalogLoader.stableServerId(item.id)
                } else null,
                updatedAt = System.currentTimeMillis(),
            )

            // 用户改过的项一律不覆盖、也不改写记录（与既有语义一致）
            versionBehind && state.userModified -> nextStates += state

            state.installedVersion == 0 -> {
                // 已存在文件但清单里没记录（例如用户自己装过同名技能）：只补记录，不覆盖
                nextStates += state.copy(
                    installedVersion = item.version,
                    userModified = true,
                    updatedAt = System.currentTimeMillis(),
                )
            }

            else -> nextStates += state
        }
    }

    val next = catalog.items.map { item ->
        val state = nextStates.first { it.id == item.id }
        // 用户已在助手里显式引用的可选项，持久化成“已选择”，避免下次又被判成未选择
        if (item.id in referencedIds) state.copy(optedIn = true) else state
    }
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

/**
 * 能否就地升级：只有地址仍是 2.1.0 旧值（或为空）、且用户没有自己加 Authorization 头时才动。
 * 任何用户自定义的地址/请求头都视为「用户改过」，宁可不修也不覆盖。
 */
internal fun canUpgradeInPlace(
    servers: List<McpServerConfig>,
    item: PresetDefinition,
    state: PresetExtensionState,
): Boolean {
    val server = findOwnedServer(servers, item, state) ?: return false
    if (server.commonOptions.presetAuth != null) return false
    val url = server.serverUrl
    val untouchedUrl = url.isBlank() || url == item.url.orEmpty() || url in item.legacyUrls
    val hasUserAuthHeader = server.commonOptions.headers.any { it.first.equals("Authorization", ignoreCase = true) }
    return untouchedUrl && !hasUserAuthHeader
}

/** 就地修正旧版预制配置；保留用户改过的请求头、工具开关与启停状态。 */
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

private fun McpServerConfig.withEnabled(enabled: Boolean): McpServerConfig =
    withCommonOptions(commonOptions.copy(enable = enabled))

private fun McpServerConfig.withCommonOptions(options: McpCommonOptions): McpServerConfig = when (this) {
    is McpServerConfig.SseTransportServer -> copy(commonOptions = options)
    is McpServerConfig.StreamableHTTPServer -> copy(commonOptions = options)
}

/**
 * 单项启停的纯计算：不碰 IO，JVM 单测直接喂 Settings/清单项。
 *
 * - 启用/禁用都清掉 removed（用户显式操作优先于历史删除记录），并写回 disabled；
 * - 可选安装项启用时同时写 `optedIn`，这样下次同步才会真正落文件/建服务；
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
        optedIn = previous.optedIn || enabled,
        updatedAt = System.currentTimeMillis(),
    )
    val serverId = if (item.kind == PresetKind.MCP) {
        previous.serverId ?: PresetCatalogLoader.stableServerId(item.id)
    } else {
        null
    }
    val servers = if (item.kind == PresetKind.MCP) {
        settings.mcpServers.map { server ->
            if (server.id.toString() == serverId || server.ownsPreset(item.id)) {
                server.withEnabled(enabled)
            } else {
                server
            }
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
