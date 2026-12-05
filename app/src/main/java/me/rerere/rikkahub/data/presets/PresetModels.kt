package me.rerere.rikkahub.data.presets

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * 官方预制扩展（MCP / Skill）的声明式清单。
 *
 * 设计约束：
 * - [PresetDefinition.id] 是稳定唯一 ID，删除/禁用状态按它记录，改动 ID 不能绕过用户的删除选择；
 * - 清单只描述“怎么装、从哪来、要不要授权”，不含任何密钥；
 * - 地址与可用性都是实测过的：`available=false` 的条目在界面上明确写依赖，不假装能连。
 */
@Serializable
enum class PresetKind {
    @SerialName("skill")
    SKILL,

    @SerialName("mcp")
    MCP,
}

/** 预制项的授权方式，用来决定配置入口展示什么。 */
@Serializable
enum class PresetAuth {
    @SerialName("none")
    NONE,

    @SerialName("api_key")
    API_KEY,

    @SerialName("oauth")
    OAUTH,

    @SerialName("pat")
    PAT,
}

@Serializable
data class PresetDefinition(
    val id: String,
    val kind: PresetKind,
    val name: String,
    /** 展示用图标（emoji 或短符号），不引额外图片资源。 */
    val icon: String = "",
    val description: String,
    val category: String = "通用",
    /** 官方来源；界面上原样展示，便于用户核对。 */
    val sourceUrl: String = "",
    val version: Int = 1,
    val auth: PresetAuth = PresetAuth.NONE,
    /** 需要用户自己填的凭据名，例如 WEREAD_API_KEY；绝不预置值。 */
    val authField: String? = null,
    /** 凭据注入位置：请求头名称（如 Authorization）。 */
    val authHeader: String? = null,
    /** 请求头值前缀（如 "Bearer "）。 */
    val authPrefix: String = "",
    /** 凭据注入位置：查询参数名（如 exaApiKey / tavilyApiKey）。 */
    val authQueryParam: String? = null,
    /** 凭据注入位置：URL 模板，`{key}` 会被替换（如 Firecrawl 的路径 Key）。 */
    val authUrlTemplate: String? = null,
    /** 无凭据也能用（有额度限制），凭据只是提升额度。 */
    val authOptional: Boolean = false,
    /** SKILL：用户技能目录下的目录名，必须与 SKILL.md 的 name 一致。 */
    val skillName: String? = null,
    /** MCP：传输协议与地址（地址已实测，见 docs/PRESETS.md）；native 表示不建 MCP，走内置工具。 */
    val transport: String? = null,
    val url: String? = null,
    /** 2.1.0 发布过的旧地址；升级时只有仍等于这些值才自动修正，用户改过的一律不动。 */
    val legacyUrls: List<String> = emptyList(),
    /** 需要额外运行时的条目明确标出；不满足时不得启用。 */
    val dependency: String? = null,
    /** 是否当前真实可用（地址可达 / 接口已核实）。false 的只做说明，不默认启用。 */
    val available: Boolean = true,
    /** 该条目由哪个内置能力承担（例如顺序思考由本地工具覆盖，不重复建 MCP）。 */
    val coveredByNative: String? = null,
)

@Serializable
data class PresetCatalog(
    val version: Int = 1,
    val items: List<PresetDefinition> = emptyList(),
)

/**
 * 用户对某个预制项的选择。放在 Settings 里，随备份/恢复一起走，
 * 这样换机恢复后“删过的不会再冒出来”“关掉的还是关着”。
 */
@Serializable
data class PresetExtensionState(
    val id: String,
    /** 用户主动删除；安装器永远跳过，除非用户点“恢复”。 */
    val removed: Boolean = false,
    /** 用户主动禁用；保留文件，但不进入技能列表/模型上下文。 */
    val disabled: Boolean = false,
    /** 用户改过配置（MCP 地址/头、Skill 正文），升级不覆盖。 */
    val userModified: Boolean = false,
    /** 已安装的清单版本，用于提示“有新版本可更新”。 */
    val installedVersion: Int = 0,
    /** MCP 条目的实际 server id；Skill 与内置实现为空。 */
    val serverId: String? = null,
    /** 内置实现是否已经写入助手（只写一次，之后尊重用户在单个助手里的开关）。 */
    val nativeApplied: Boolean = false,
    val updatedAt: Long = 0L,
)

object PresetCatalogLoader {
    private val json = Json { ignoreUnknownKeys = true }

    /** 解析失败返回空清单而不是崩溃：预制库坏了不能拖垮设置页和启动。 */
    fun parse(raw: String): PresetCatalog = runCatching {
        json.decodeFromString(PresetCatalog.serializer(), raw)
    }.getOrDefault(PresetCatalog())

    fun parseOrThrow(raw: String): PresetCatalog = json.decodeFromString(PresetCatalog.serializer(), raw)

    /** 预制 MCP 的 server id 由 preset id 派生，卸载重装/升级都稳定。 */
    fun stableServerId(presetId: String): String =
        UUID.nameUUIDFromBytes("rikkahub-preset:$presetId".toByteArray()).toString()
}
