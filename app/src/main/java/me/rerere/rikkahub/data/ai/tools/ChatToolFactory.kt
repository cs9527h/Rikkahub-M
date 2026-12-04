package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.ai.tools.local.buildWereadTools
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceMemoryAccess
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.repository.projectMemoryUnavailable
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.workspace.WorkspaceShellStatus
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "ChatToolFactory"
private const val MAX_TOOL_OUTPUT_CHARS = 32 * 1024
private const val TOOL_OUTPUT_PREVIEW_CHARS = 4 * 1024

// 搜索结果的体积由用户设置的结果数决定，且结果列表 UI 与引用跳转都依赖完整的 JSON 结构，不参与截断
private val TOOLS_WITHOUT_OUTPUT_TRUNCATION = setOf("search_web")

internal fun shouldUseExternalWebSearch(assistant: Assistant, model: Model): Boolean {
    return assistant.enableWebSearch && BuiltInTools.Search !in model.tools
}

/** Keep the selected library fixed for the life of a tool set. No fallback on revocation. */
internal suspend fun createChatMemoryTools(
    assistant: Assistant,
    memoryRepository: MemoryRepository,
    projectMemoryAccess: WorkspaceMemoryAccess,
): List<Tool> {
    if (!assistant.enableMemory) return emptyList()
    // 项目模式但项目已被删除/未绑定：不注册任何记忆工具，尤其不能拿私有库顶上。
    if (assistant.projectMemoryUnavailable) return emptyList()
    val assignedProject = assistant.workspaceId?.takeUnless { assistant.useGlobalMemory }
    val writeProject = assignedProject?.takeIf { assistant.writeToProjectMemory }?.toString()
    val maxReadChars = 2 * assistant.memoryRecallTokenBudget.coerceIn(500, 4_000)
    return buildList {
        if (writeProject == null || projectMemoryAccess.isLive(writeProject)) {
            val tools = buildMemoryTools(
                memoryRepository,
                assistant.memoryId,
                maxReadChars = maxReadChars,
                maxListedFiles = 40,
            )
            addAll(if (writeProject ==
                null) {
                tools
            } else {
                tools.map { it.whileProjectLive(writeProject, projectMemoryAccess) }
            })
        }
        if (assignedProject != null) {
            buildProjectMemoryReadToolIfAvailable(
                repository = memoryRepository,
                assistant = assistant,
                maxReadChars = maxReadChars,
                workspaceExists = { projectMemoryAccess.isLive(it.toString()) },
            )?.let { add(it.whileProjectLive(assignedProject.toString(), projectMemoryAccess)) }
        }
    }
}

private fun Tool.whileProjectLive(projectId: String, access: WorkspaceMemoryAccess): Tool =
    copy(execute = { args ->
        // Tool sets are frozen across steps and approval resumption. Order the bounded tool
        // operation with local project deletion, without redirecting to a different scope.
        access.whileLive(projectId) { execute(args) }
            ?: listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "This workspace no longer exists. Its memory is unavailable.")
            }.toString()))
    })

class InvalidMcpServerNamesException(val names: List<String>) :
    IllegalStateException("Invalid MCP server names: ${names.joinToString(", ")}")

/** Creates the complete tool set for one generation run, including approval resumption. */
class ChatToolFactory(
    private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val conversationRepository: ConversationRepository,
    private val localTools: LocalTools,
    private val mcpManager: McpManager,
    private val skillManager: SkillManager,
    private val workspaceRepository: WorkspaceRepository,
    private val backgroundShellManager: BackgroundShellManager,
) {
    internal companion object {
        /**
         * 微信读书工具是否进入本次请求。
         *
         * 两个条件缺一不可：助手的技能列表里启用了 weread、设置里有非空 Key。
         * 只满足前者时工具定义会照常进上下文，但每次调用必然 401——既花 Token，
         * 又让模型误判自己「有权限」，属于未授权工具泄漏。
         */
        fun shouldInjectWereadTools(assistant: Assistant, settings: Settings): Boolean =
            "weread" in assistant.enabledSkills && settings.wereadApiKey.isNotBlank()
    }

    suspend fun createTools(
        settings: Settings,
        assistant: Assistant,
        model: Model,
        conversationId: Uuid,
        workspaceCwd: String? = null,
    ): List<Tool> {
        val workspaceTools =
            createWorkspaceToolsIfReady(assistant.workspaceId?.toString(), workspaceCwd, conversationId)
        val tools = buildList {
            addAll(createChatMemoryTools(assistant, memoryRepository, workspaceRepository.memoryAccess))
            if (shouldUseExternalWebSearch(assistant, model)) {
                addAll(createSearchTools(settings))
            }
            addAll(localTools.getTools(assistant.localTools))
            // 微信读书：必须在助手的技能列表里启用 weread **且**填了 Key 才装配。
            // 未启用或未授权时零工具定义进入请求——拿着空白凭据把 5 个工具塞进上下文，
            // 既浪费 Token，也让模型以为自己「有权限」去调一个必然失败的服务。
            if (shouldInjectWereadTools(assistant, settings)) {
                addAll(buildWereadTools { settings.wereadApiKey })
            }
            if (assistant.enableRecentChatsReference) {
                addAll(createConversationTools(conversationRepository, assistant.id))
            }
            addAll(workspaceTools)
            if (assistant.enabledSkills.isNotEmpty()) {
                addAll(
                    createSkillTools(
                        enabledSkills = assistant.enabledSkills,
                        allSkills = skillManager.listSkills(),
                    )
                )
            }

            val mcpTools = mcpManager.getAllAvailableTools(assistant)
            val invalidNames = mcpTools
                .map { it.second }
                .distinct()
                .filter { name -> name.isEmpty() || !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
            if (invalidNames.isNotEmpty()) {
                throw InvalidMcpServerNamesException(invalidNames)
            }
            val orderedMcpTools = McpToolInjectionPolicy.stableOrder(
                tools = mcpTools,
                serverName = { it.second },
                toolName = { it.third.name },
            )
            when (McpToolInjectionPolicy.mode(orderedMcpTools.size)) {
                McpToolInjectionPolicy.Mode.FULL -> orderedMcpTools.forEach { (serverId, serverName, tool) ->
                    add(
                        Tool(
                            name = "mcp__${serverName}__${tool.name}",
                            description = tool.description ?: "",
                            parameters = { tool.inputSchema },
                            needsApproval = { tool.needsApproval },
                            // 远端 MCP 工具可能写库、发消息或改账号；恢复时不能把同一次调用重跑一遍
                            sideEffects = true,
                            execute = { mcpManager.callTool(serverId, tool.name, it.jsonObject) },
                        )
                    )
                }
                // 工具太多时不再把几十份 JSON Schema 塞进请求，改成两个元工具按需发现与调用
                McpToolInjectionPolicy.Mode.ON_DEMAND -> addAll(buildMcpOnDemandTools(mcpManager, assistant))
            }
        }
        // 过长的输出存成文件让模型用 shell 按需读取；没有 shell 时模型读不到文件，只能原样返回。
        // 文件放在本机, 只有本地 Rootfs 挂载了 /tool_outputs, 远程工作区同样读不到
        val canReadToolOutputs = workspaceTools.isNotEmpty() &&
            assistant.workspaceId?.let { workspaceRepository.getById(it.toString()) }?.capabilities()?.rootfs == true
        return if (canReadToolOutputs) tools.map(::withOutputTruncation) else tools
    }

    private fun withOutputTruncation(tool: Tool): Tool {
        if (tool.name in TOOLS_WITHOUT_OUTPUT_TRUNCATION) return tool
        val execute = tool.execute
        return tool.copy(
            execute = { args ->
                // #638 工具执行成功率：只记成功/失败次数，不记工具名、参数与返回内容
                try {
                    truncateOutput(execute(args)).also {
                        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOOL_EXEC_SUCCESS)
                    }
                } catch (t: Throwable) {
                    if (t !is kotlinx.coroutines.CancellationException) {
                        DiagnosticsMetrics.increment(DiagnosticsMetrics.MetricId.TOOL_EXEC_FAILURE)
                        DiagnosticsMetrics.recordError(DiagnosticsMetrics.ErrorCode.TOOL_ERROR)
                    }
                    throw t
                }
            },
        )
    }

    private fun truncateOutput(output: List<UIMessagePart>): List<UIMessagePart> {
        val textParts = output.filterIsInstance<UIMessagePart.Text>()
        val totalChars = textParts.sumOf { it.text.length }
        if (totalChars <= MAX_TOOL_OUTPUT_CHARS) return output

        val fileName = "${Uuid.random()}.txt"
        Log.i(TAG, "truncateOutput: saving $totalChars chars to $fileName")
        val fullText = textParts.joinToString("\n") { it.text }
        val outputDir = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() }
        File(outputDir, fileName).writeText(fullText)

        return listOf(
            UIMessagePart.Text(
                buildString {
                    appendLine("[Tool output truncated: $totalChars characters total]")
                    appendLine("Full output saved to: /tool_outputs/$fileName")
                    appendLine("Use shell to read: `cat /tool_outputs/$fileName`")
                    appendLine("Use shell to search: `grep \"pattern\" /tool_outputs/$fileName`")
                    appendLine()
                    append(fullText.take(TOOL_OUTPUT_PREVIEW_CHARS))
                }
            )
        ) + output.filter { it !is UIMessagePart.Text }
    }

    private suspend fun createWorkspaceToolsIfReady(
        workspaceId: String?,
        cwd: String?,
        conversationId: Uuid,
    ): List<Tool> {
        if (workspaceId.isNullOrBlank()) return emptyList()
        val workspace = workspaceRepository.getById(workspaceId) ?: return emptyList()
        if (workspace.shellStatus != WorkspaceShellStatus.READY.name) {
            Log.d(
                TAG,
                "createWorkspaceToolsIfReady: skip workspace tools, workspace=$workspaceId, status=${workspace.shellStatus}"
            )
            return emptyList()
        }
        return createWorkspaceTools(workspaceId, workspaceRepository, cwd, conversationId, backgroundShellManager)
    }
}
