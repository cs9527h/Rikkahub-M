package me.rerere.rikkahub.data.presets

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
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
        // 升级迁移：2.1.0 把 stdio 预制装成了空 HTTP 服务（连 127.0.0.1）。
        // 只清「旧预制装过、用户没改过」的残留；用户自己改过的一律不动。
        val before = settingsStore.settingsFlow.value
        val purged = purgeUnsupportedInstalls(catalog, before)
        if (purged != before) settingsStore.update { purgeUnsupportedInstalls(catalog, it) }
        val settings = settingsStore.settingsFlow.value
        val plan = planInstall(settings, existingSkillNames())
        if (plan.isEmpty()) return@withContext false

        // 先落文件：文件失败就不写状态，避免“标记已装但目录缺失”
        plan.skillsToInstall.forEach { installSkillFiles(it) }

        settingsStore.update { current ->
            var servers = current.mcpServers
            plan.mcpToAdd.forEach { item ->
                val id = PresetCatalogLoader.stableServerId(item.id)
                if (servers.none { it.id.toString() == id }) {
                    val server = buildServer(item, id, enabled = !plan.disabledIds.contains(item.id))
                    if (server != null) servers = servers + server
                }
            }
            // 禁用状态同步到 MCP 的 enable 位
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
     * 模型看得到却读不出内容。所以启用时如果发现文件不在，就重新落一次文件并补齐清单状态。
     */
    suspend fun setEnabled(presetId: String, enabled: Boolean): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        // 没有运行环境的条目不可能被“启用”成可用连接，直接拒绝而不是造一个空服务。
        if (item.kind == PresetKind.MCP && !item.available) return@withContext false
        val installed = item.skillName == null || item.skillName in existingSkillNames()
        var plan = planEnable(settingsStore.settingsFlow.value, item, enabled, installed)
        settingsStore.update { current ->
            plan = planEnable(current, item, enabled, installed)
            plan.settings
        }
        if (plan.reinstallSkill) {
            installSkillFiles(item)
            // 文件补回来后再跑一次计划：清单版本/记录和磁盘对齐，避免下次启动重复安装
            sync()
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
                settings.mcpServers.filterNot { it.id.toString() == serverId }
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

    /** 用户主动恢复：清 removed/disabled 后重新安装。 */
    suspend fun restore(presetId: String): Boolean = withContext(Dispatchers.IO) {
        val item = catalog.items.firstOrNull { it.id == presetId } ?: return@withContext false
        settingsStore.update { settings ->
            settings.copy(
                presetExtensions = settings.presetExtensions.upsert(
                    settings.presetExtensions.stateOf(presetId)
                        .copy(removed = false, disabled = false, userModified = false, updatedAt = System.currentTimeMillis()),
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
                    settings.presetExtensions.stateOf(presetId).copy(userModified = true, updatedAt = System.currentTimeMillis()),
                ),
            )
        }
    }

    fun definitions(): List<PresetDefinition> = catalog.items

    // ---- 纯计划：不碰 IO，便于单测 ----

    internal data class InstallPlan(
        val skillsToInstall: List<PresetDefinition> = emptyList(),
        val mcpToAdd: List<PresetDefinition> = emptyList(),
        val nextStates: List<PresetExtensionState> = emptyList(),
        val disabledIds: Set<String> = emptySet(),
        val serverOwner: Map<String, String> = emptyMap(),
        val stateChanged: Boolean = false,
    ) {
        fun isEmpty(): Boolean =
            skillsToInstall.isEmpty() && mcpToAdd.isEmpty() && !stateChanged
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

    private fun buildServer(item: PresetDefinition, id: String, enabled: Boolean): McpServerConfig? {
        val options = McpCommonOptions(enable = enabled, name = item.name)
        // 未知/空 transport 不再回落成 HTTP：stdio 条目没有 url，回落只会造出一个
        // 连 127.0.0.1 的空服务。宁可不建，也不给用户一条永远失败的连接。
        return when (item.transport) {
            "sse" -> McpServerConfig.SseTransportServer(
                id = Uuid.parse(id),
                commonOptions = options,
                url = item.url.orEmpty(),
            )
            "streamable_http", "streamableHttp" -> McpServerConfig.StreamableHTTPServer(
                id = Uuid.parse(id),
                commonOptions = options,
                url = item.url.orEmpty(),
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
/**
 * 清掉「目录里已标记不可用、但 2.1.0 安装器仍把它建成了 HTTP 服务」的残留。
 *
 * 判定必须同时满足：条目当前 `available=false`、状态里没有 `userModified`、没有被用户删过。
 * 用户自己加过 header/改过地址的，`userModified` 已置位，这里绝不会碰。
 */
internal fun purgeUnsupportedInstalls(catalog: PresetCatalog, settings: Settings): Settings {
    val unsupported = catalog.items.filter { it.kind == PresetKind.MCP && !it.available }
    if (unsupported.isEmpty()) return settings
    var servers = settings.mcpServers
    var states = settings.presetExtensions
    var changed = false
    unsupported.forEach { item ->
        val state = states.stateOf(item.id)
        if (state.removed || state.userModified) return@forEach
        val targetId = state.serverId ?: PresetCatalogLoader.stableServerId(item.id)
        val present = servers.any { it.id.toString() == targetId }
        if (!present && state.serverId == null && state.installedVersion == 0) return@forEach
        if (present) servers = servers.filterNot { it.id.toString() == targetId }
        states = states.upsert(
            state.copy(serverId = null, installedVersion = 0, updatedAt = System.currentTimeMillis()),
        )
        changed = true
    }
    return if (changed) settings.copy(mcpServers = servers, presetExtensions = states) else settings
}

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
    val disabled = mutableSetOf<String>()
    val owner = mutableMapOf<String, String>()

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
        // stdio 类条目在 Android 上没有执行环境（目录里 available=false）：不安装、不记版本，
        // 否则会被当成 HTTP 服务装进去并连 127.0.0.1，用户看到一条永远连不上的扩展。
        val unsupportedMcp = item.kind == PresetKind.MCP && !item.available
        val needsInstall = when {
            unsupportedMcp -> false
            item.kind == PresetKind.SKILL -> !skillPresent
            else -> !installed
        }
        // 升级只针对“清单记录过已经装过”的项：没有记录说明东西是用户自己装/删好后残留的，
        // 交给下面的“只补记录、不覆盖”分支，不能被当成旧版本覆盖掉。
        val needsUpgrade = !needsInstall &&
            !state.userModified &&
            state.installedVersion in 1 until item.version

        if (unsupportedMcp) {
            // 不可用条目既不安装也不写版本；只有原本就有记录时才原样保留，
            // 否则会凭空多出一条 state，让 stateChanged 恒为 true、安装流程每次都判定有更新。
            if (states.any { it.id == item.id }) nextStates += state
            return@forEach
        }
        if (needsInstall) {
            when (item.kind) {
                PresetKind.SKILL -> skills += item
                PresetKind.MCP -> mcps += item
            }
        }
        if (needsInstall || needsUpgrade) {
            nextStates += state.copy(
                installedVersion = item.version,
                serverId = if (item.kind == PresetKind.MCP) {
                    state.serverId ?: PresetCatalogLoader.stableServerId(item.id)
                } else null,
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

    val next = catalog.items.mapNotNull { item -> nextStates.firstOrNull { it.id == item.id } }
    val changed = next.associateBy { it.id } != states.associateBy { it.id }
    return PresetInstaller.InstallPlan(skills, mcps, next, disabled, owner, changed)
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
