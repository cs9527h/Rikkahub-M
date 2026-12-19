package me.rerere.rikkahub.data.sync.importer

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.ui.ModelSnapshot
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.JsonInstantPretty
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.zip.ZipFile
import kotlin.time.Instant as KotlinInstant
import kotlin.uuid.Uuid

/**
 * Imports Cherry Studio conversations from its export JSON.
 *
 * Cherry Studio writes topics (its word for conversations) and messages either into the
 * `data.json` of a backup zip or into a plain JSON dump. The backup wraps everything in
 * `localStorage` / `indexedDB` layers, so the reader walks those containers instead of assuming a
 * single layout:
 *
 * - `topics`: one entry per conversation, usually with embedded `messages`;
 * - `messages`: a flat message list linked back through `topicId` (newer exports);
 * - `assistants`: provider/model defaults, also the source of per-assistant topics;
 * - `conversations`: some third-party dumps rename topics this way.
 *
 * Every message keeps its role, timestamp, model name and multi-part content. Fields that have no
 * RM counterpart (citations, error blocks, unknown roles, unusable attachments) are degraded into
 * a text part or a counter instead of dropping the message.
 */
object CherryStudioConversationImporter {
    private const val MAX_JSON_CHARS = 64 * 1024 * 1024
    private const val MAX_TITLE_LENGTH = 80
    private val TIMESTAMP_KEYS = arrayOf("createdAt", "created_at", "inserted_at", "timestamp", "time")
    private val UPDATED_AT_KEYS = arrayOf("updatedAt", "updated_at")

    /**
     * Reads [file] and emits one [Conversation] per Cherry Studio topic.
     *
     * [shouldImportConversation] is queried with a deterministic conversation id derived from the
     * source topic id (or a content/time fingerprint when the export has no topic id), so
     * re-importing the same export skips what is already stored instead of duplicating it.
     * Invalid JSON never throws: the returned result carries [CherryStudioConversationImportResult.invalidReason].
     */
    suspend fun importStreaming(
        file: File,
        assistantId: Uuid,
        resolveModelId: (modelId: String?, modelName: String?) -> Uuid? = { _, _ -> null },
        shouldImportConversation: suspend (Uuid) -> Boolean = { true },
        onConversation: suspend (Conversation) -> Unit,
    ): CherryStudioConversationImportResult {
        val root = readExportRoot(file).getOrElse { error ->
            return CherryStudioConversationImportResult(
                invalidReason = "Invalid Cherry Studio export: ${error.message ?: error.javaClass.simpleName}",
            )
        }
        val parsed = parseConversations(root, assistantId, resolveModelId)

        var imported = 0
        var skippedExisting = 0
        var skippedDuplicate = 0
        var skippedEmpty = 0
        var skippedMessages = 0
        var skippedParts = 0
        var unknownRoles = 0
        val seen = HashSet<Uuid>()
        parsed.forEach { item ->
            // A cancelled import must not keep writing conversations after the caller stopped it.
            currentCoroutineContext().ensureActive()
            skippedMessages += item.skippedMessages
            skippedParts += item.skippedParts
            unknownRoles += item.unknownRoleMessages
            val conversationId = item.conversation.id
            if (!seen.add(conversationId)) {
                skippedDuplicate++
                return@forEach
            }
            if (item.conversation.messageNodes.isEmpty()) {
                skippedEmpty++
                return@forEach
            }
            if (!shouldImportConversation(conversationId)) {
                skippedExisting++
                return@forEach
            }
            onConversation(item.conversation)
            imported++
        }

        return CherryStudioConversationImportResult(
            importedConversations = imported,
            skippedExistingConversations = skippedExisting,
            skippedDuplicateConversations = skippedDuplicate,
            skippedEmptyConversations = skippedEmpty,
            skippedMessages = skippedMessages,
            skippedParts = skippedParts,
            unknownRoleMessages = unknownRoles,
        )
    }

    /**
     * Pure mapping step, exposed for tests and for callers that already hold the export JSON.
     * Topics without any usable message are still returned (with an empty [Conversation.messageNodes]),
     * so the import summary can report them instead of hiding them.
     */
    fun parseConversations(
        root: JsonObject,
        assistantId: Uuid,
        resolveModelId: (modelId: String?, modelName: String?) -> Uuid? = { _, _ -> null },
    ): List<CherryStudioParsedConversation> {
        val containers = unwrapContainers(root)
        val assistants = collectObjects(containers, "assistants")
            .mapNotNull(::parseAssistant)
            .associateBy { it.id }
        val flatMessages = collectObjects(containers, "messages")

        val topicCandidates = ArrayList<Pair<JsonObject, String?>>()
        collectObjects(containers, "topics").forEach { topicCandidates += it to null }
        collectObjects(containers, "conversations").forEach { topicCandidates += it to null }
        assistants.values.forEach { assistant ->
            assistant.topics.forEach { topic -> topicCandidates += topic to assistant.id }
        }

        val payloads = topicCandidates
            .map { (raw, embeddedAssistantId) -> parseTopicPayload(raw, embeddedAssistantId) }
            .filter { it.id != null || it.messages.isNotEmpty() }

        val orphanPayloads = if (payloads.isEmpty()) {
            groupOrphanMessages(flatMessages)
        } else {
            emptyList()
        }

        return (payloads + orphanPayloads).map { payload ->
            parseTopic(
                payload = payload,
                assistant = payload.assistantId?.let(assistants::get),
                flatMessages = flatMessages,
                assistantId = assistantId,
                resolveModelId = resolveModelId,
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Export layout
    // ---------------------------------------------------------------------------------------------

    private fun readExportRoot(file: File): Result<JsonObject> = runCatching {
        val text = readExportText(file)
        require(text.length <= MAX_JSON_CHARS) { "export is too large" }
        val element = JsonInstant.parseToJsonElement(text)
        element as? JsonObject ?: throw IllegalArgumentException("export root is not a JSON object")
    }

    private fun readExportText(file: File): String {
        val header = ByteArray(4)
        val read = file.inputStream().use { input -> input.read(header) }
        val isZip = read == header.size && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()
        if (!isZip) {
            return file.inputStream().use {
                ImportArchiveLimits.readBoundedText(it, StandardCharsets.UTF_8)
            }
        }
        return ZipFile(file).use { zip ->
            val entry = zip.getEntry("data.json")
                ?: zip.getEntry("cherry-studio.json")
                ?: zip.entries().asSequence()
                    .firstOrNull { !it.isDirectory && it.name.endsWith("data.json") }
                ?: throw IllegalArgumentException("data.json not found in Cherry Studio backup")
            zip.getInputStream(entry).use {
                ImportArchiveLimits.readBoundedText(it, StandardCharsets.UTF_8)
            }
        }
    }

    /**
     * Containers that may hold topics/messages/assistants, in lookup priority order.
     * Cherry Studio's own backup nests the payload as JSON strings inside `localStorage`.
     */
    private fun unwrapContainers(root: JsonObject): List<JsonObject> {
        val containers = ArrayList<JsonObject>()
        fun add(candidate: JsonObject?) {
            if (candidate != null && containers.none { it === candidate }) containers += candidate
        }

        add(root)
        add(root.obj("indexedDB"))
        add(root.obj("db"))
        add(root.obj("data"))
        val localStorage = root.obj("localStorage")
        add(localStorage)
        add(parseObjectOrNull(localStorage?.str("persist:cherry-studio")))
        add(parseObjectOrNull(root.str("persist:cherry-studio")))
        return containers
    }

    private fun collectObjects(containers: List<JsonObject>, key: String): List<JsonObject> {
        for (container in containers) {
            val value = container[key] ?: continue
            val objects = when (value) {
                is JsonArray -> value.mapNotNull { it as? JsonObject }
                is JsonPrimitive -> parseArrayOrNull(value.contentOrNull)
                    ?.mapNotNull { it as? JsonObject }
                    .orEmpty()

                else -> emptyList()
            }
            if (objects.isNotEmpty()) return objects
        }
        return emptyList()
    }

    private fun parseAssistant(raw: JsonObject): CherryAssistant? {
        val id = raw.str("id")?.takeIf { it.isNotBlank() } ?: return null
        return CherryAssistant(
            id = id,
            name = raw.str("name")?.takeIf { it.isNotBlank() },
            model = raw.modelObject(),
            topics = raw.arr("topics").orEmpty().mapNotNull { it as? JsonObject },
        )
    }

    private fun parseTopicPayload(raw: JsonObject, embeddedAssistantId: String?): CherryTopicPayload {
        return CherryTopicPayload(
            id = raw.str("id")?.takeIf { it.isNotBlank() },
            assistantId = raw.str("assistantId") ?: raw.str("assistant_id") ?: embeddedAssistantId,
            title = raw.str("name")?.takeIf { it.isNotBlank() }
                ?: raw.str("title")?.takeIf { it.isNotBlank() },
            prompt = raw.str("prompt")?.takeIf { it.isNotBlank() },
            createdAt = raw.timeMillis(*TIMESTAMP_KEYS),
            updatedAt = raw.timeMillis(*UPDATED_AT_KEYS),
            pinned = raw.boolean("pinned") ?: raw.boolean("starred") ?: false,
            messages = raw.arr("messages").orEmpty().mapNotNull { it as? JsonObject },
        )
    }

    /** Exports without a topic container still group their flat messages by `topicId`. */
    private fun groupOrphanMessages(flatMessages: List<JsonObject>): List<CherryTopicPayload> {
        if (flatMessages.isEmpty()) return emptyList()
        return flatMessages
            .groupBy { it.str("topicId") ?: it.str("topic_id") ?: "" }
            .map { (topicId, messages) ->
                CherryTopicPayload(
                    id = topicId.takeIf { it.isNotBlank() },
                    assistantId = messages.firstNotNullOfOrNull { it.str("assistantId") },
                    title = null,
                    prompt = null,
                    createdAt = null,
                    updatedAt = null,
                    pinned = false,
                    messages = messages,
                )
            }
    }

    private fun mergedMessages(topic: CherryTopicPayload, flatMessages: List<JsonObject>): List<JsonObject> {
        val topicId = topic.id
        val related = if (topicId == null) {
            emptyList()
        } else {
            flatMessages.filter { message ->
                message.str("topicId") == topicId || message.str("topic_id") == topicId
            }
        }
        val seen = HashSet<String>()
        val merged = ArrayList<JsonObject>()
        (topic.messages + related).forEach { message ->
            val id = message.str("id")
            if (id == null) {
                merged += message
            } else if (seen.add(id)) {
                merged += message
            }
        }
        // Cherry Studio stores messages append-only; sorting by time also repairs flat lists
        // that come back from IndexedDB in key order. Ties keep input order, and a message
        // without a timestamp inherits the previous message's time (or the topic's creation
        // time for the first one) instead of being pushed to the end — otherwise a leading
        // system prompt without `createdAt` would be treated as a visible message and lose
        // the topic prompt.
        var lastMillis = topic.createdAt ?: 0L
        return merged
            .map { message ->
                val explicit = message.timeMillis(*TIMESTAMP_KEYS)
                if (explicit != null) lastMillis = explicit
                message to (explicit ?: lastMillis)
            }
            .sortedBy { it.second }
            .map { it.first }
    }

    // ---------------------------------------------------------------------------------------------
    // Topic -> Conversation
    // ---------------------------------------------------------------------------------------------

    private fun parseTopic(
        payload: CherryTopicPayload,
        assistant: CherryAssistant?,
        flatMessages: List<JsonObject>,
        assistantId: Uuid,
        resolveModelId: (modelId: String?, modelName: String?) -> Uuid?,
    ): CherryStudioParsedConversation {
        val stats = CherryMessageStats()
        val ordered = mergedMessages(payload, flatMessages)

        // Source id first: a re-export of an unchanged topic keeps the same conversation id.
        // Exports that lost the id fall back to a fingerprint of message ids, times and text.
        val identity = payload.id?.let { "cherry:topic:$it" }
            ?: "cherry:topic-fingerprint:${messageFingerprint(ordered)}"
        val conversationId = stableUuid(identity)

        var customSystemPrompt = payload.prompt
        var reachedConversationMessages = false
        var fallbackTimestamp = payload.createdAt ?: 0L
        val messageTimes = ArrayList<Long>(ordered.size)
        val nodes = ArrayList<MessageNode>(ordered.size)

        ordered.forEachIndexed { index, raw ->
            val rawTimestamp = raw.timeMillis(*TIMESTAMP_KEYS)
            val timestamp = rawTimestamp ?: fallbackTimestamp
            if (rawTimestamp != null) fallbackTimestamp = rawTimestamp

            val role = raw.str("role").toMessageRole() ?: run {
                // Unknown role: keep the content as a user turn instead of dropping the message.
                stats.unknownRoleMessages++
                MessageRole.USER
            }
            if (role == MessageRole.SYSTEM && !reachedConversationMessages) {
                // Leading system turns are Cherry Studio's per-topic prompt; RM stores them as
                // the conversation system prompt rather than a visible message.
                val systemPrompt = extractText(raw).trim()
                if (systemPrompt.isNotBlank()) {
                    customSystemPrompt = listOfNotNull(customSystemPrompt, systemPrompt)
                        .filter { it.isNotBlank() }
                        .joinToString("\n\n")
                }
                return@forEachIndexed
            }
            reachedConversationMessages = true

            val message = parseMessage(
                raw = raw,
                identity = identity,
                index = index,
                role = role,
                timestamp = timestamp,
                fallbackModel = assistant?.model,
                resolveModelId = resolveModelId,
                stats = stats,
            ) ?: return@forEachIndexed

            messageTimes += timestamp
            nodes += MessageNode(
                id = stableUuid("$identity:node:${raw.str("id") ?: index}"),
                messages = listOf(message),
            )
        }

        val createMillis = payload.createdAt ?: messageTimes.minOrNull() ?: System.currentTimeMillis()
        val updateMillis = maxOf(
            createMillis,
            payload.updatedAt ?: messageTimes.maxOrNull() ?: createMillis,
        )
        return CherryStudioParsedConversation(
            conversation = Conversation(
                id = conversationId,
                assistantId = assistantId,
                title = resolveTitle(payload, assistant, nodes),
                messageNodes = nodes,
                isPinned = payload.pinned,
                createAt = Instant.ofEpochMilli(createMillis),
                updateAt = Instant.ofEpochMilli(updateMillis),
                customSystemPrompt = customSystemPrompt?.takeIf { it.isNotBlank() },
            ),
            sourceTopicId = payload.id,
            fingerprint = identity,
            skippedMessages = stats.skippedMessages,
            skippedParts = stats.skippedParts,
            unknownRoleMessages = stats.unknownRoleMessages,
        )
    }

    private fun resolveTitle(
        payload: CherryTopicPayload,
        assistant: CherryAssistant?,
        nodes: List<MessageNode>,
    ): String {
        payload.title?.let { return it }
        assistant?.name?.let { if (it.isNotBlank()) return it }
        val firstUserText = nodes.asSequence()
            .flatMap { it.messages.asSequence() }
            .firstOrNull { it.role == MessageRole.USER }
            ?.toText()
            ?.trim()
            ?.take(MAX_TITLE_LENGTH)
        if (!firstUserText.isNullOrBlank()) return firstUserText
        return "Cherry Studio"
    }

    // ---------------------------------------------------------------------------------------------
    // Message
    // ---------------------------------------------------------------------------------------------

    private fun parseMessage(
        raw: JsonObject,
        identity: String,
        index: Int,
        role: MessageRole,
        timestamp: Long,
        fallbackModel: JsonObject?,
        resolveModelId: (modelId: String?, modelName: String?) -> Uuid?,
        stats: CherryMessageStats,
    ): UIMessage? {
        val rawId = raw.str("id")?.takeIf { it.isNotBlank() } ?: index.toString()
        val parts = parseParts(raw, rawId, timestamp, stats)
        if (parts.isEmpty()) {
            stats.skippedMessages++
            return null
        }
        val model = raw.modelObject() ?: fallbackModel
        val modelName = model?.str("id")?.takeIf { it.isNotBlank() }
            ?: model?.str("name")?.takeIf { it.isNotBlank() }
        val displayName = model?.str("name")?.takeIf { it.isNotBlank() }
        return UIMessage(
            id = stableUuid("$identity:message:$rawId"),
            role = role,
            parts = parts,
            createdAt = millisToLocalDateTime(timestamp),
            modelId = resolveModelId(modelName, displayName ?: modelName),
            modelSnapshot = modelSnapshot(modelName, displayName),
            usage = parseUsage(raw.obj("usage") ?: raw.obj("metrics")),
        )
    }

    private fun modelSnapshot(modelId: String?, displayName: String?): ModelSnapshot? {
        val id = modelId ?: return null
        return ModelSnapshot(modelId = id, displayName = displayName ?: id)
    }

    private fun parseParts(
        message: JsonObject,
        messageId: String,
        messageTimestamp: Long,
        stats: CherryMessageStats,
    ): List<UIMessagePart> {
        val parts = ArrayList<UIMessagePart>()
        var hasInlineText = false

        blockElements(message["blocks"]).forEachIndexed { index, element ->
            val block = element as? JsonObject
            if (block == null) {
                val text = (element as? JsonPrimitive)?.contentOrNull
                if (!text.isNullOrBlank()) {
                    hasInlineText = true
                    parts += UIMessagePart.Text(text)
                }
                return@forEachIndexed
            }
            when (val type = block.str("type")?.trim()?.lowercase()) {
                "text" -> {
                    val text = block.str("content") ?: block.str("text")
                    if (!text.isNullOrBlank()) {
                        hasInlineText = true
                        parts += UIMessagePart.Text(text)
                    }
                }

                "thinking", "reasoning", "reasoning_content" -> {
                    val reasoning = block.str("content") ?: block.str("text") ?: block.str("thinking")
                    if (!reasoning.isNullOrBlank()) {
                        val start = block.timeMillis(*TIMESTAMP_KEYS) ?: messageTimestamp
                        parts += UIMessagePart.Reasoning(
                            reasoning = reasoning,
                            createdAt = KotlinInstant.fromEpochMilliseconds(start),
                            finishedAt = block.timeMillis(*UPDATED_AT_KEYS)
                                ?.let { KotlinInstant.fromEpochMilliseconds(it) },
                        )
                    }
                }

                "image", "video" -> {
                    val url = block.str("url")?.takeIf { it.isNotBlank() }
                        ?: block.obj("file")?.str("url")?.takeIf { it.isNotBlank() }
                        ?: block.obj("file")?.str("path")?.takeIf { it.isNotBlank() }
                    if (url == null) {
                        stats.skippedParts++
                    } else if (type == "video") {
                        parts += UIMessagePart.Video(url)
                    } else {
                        parts += UIMessagePart.Image(url)
                    }
                }

                "tool", "tool_call" -> parts += parseToolPart(block, messageId, index)

                "file", "document" -> {
                    val file = block.obj("file") ?: block
                    val url = file.str("url")?.takeIf { it.isNotBlank() }
                    if (url == null) {
                        stats.skippedParts++
                    } else {
                        parts += UIMessagePart.Document(
                            url = url,
                            fileName = file.str("name")?.takeIf { it.isNotBlank() }
                                ?: file.str("fileName")?.takeIf { it.isNotBlank() }
                                ?: "attachment",
                            mime = file.str("mime")?.takeIf { it.isNotBlank() } ?: "application/octet-stream",
                        )
                    }
                }

                else -> {
                    // Citations, translations, error blocks and future block types: keep whatever
                    // text they carry, otherwise keep the raw block so nothing disappears.
                    val fallbackText = block.str("content") ?: block.str("text")
                    parts += if (!fallbackText.isNullOrBlank()) {
                        UIMessagePart.Text(fallbackText)
                    } else {
                        UIMessagePart.Text(JsonInstantPretty.encodeToString(block))
                    }
                }
            }
        }

        if (!hasInlineText) {
            // Legacy exports only have a `content` string; do not duplicate text that was already
            // taken from a text block.
            message.str("content")?.takeIf { it.isNotBlank() }?.let { content ->
                if (parts.none { it is UIMessagePart.Text && it.text == content }) {
                    parts += UIMessagePart.Text(content)
                }
            }
        }
        return parts
    }

    private fun parseToolPart(block: JsonObject, messageId: String, index: Int): UIMessagePart.Tool {
        val toolName = block.str("toolName")?.takeIf { it.isNotBlank() }
            ?: block.str("tool_name")?.takeIf { it.isNotBlank() }
            ?: block.str("toolId")?.takeIf { it.isNotBlank() }
            ?: block.str("name")?.takeIf { it.isNotBlank() }
            ?: "tool"
        val toolCallId = block.str("id")?.takeIf { it.isNotBlank() }
            ?: block.str("toolCallId")?.takeIf { it.isNotBlank() }
            ?: "cherry:$messageId:$index"
        val input = block["arguments"] ?: block["input"] ?: JsonObject(emptyMap())
        val output = block["response"] ?: block["output"] ?: block["result"]
        return UIMessagePart.Tool(
            toolCallId = toolCallId,
            toolName = toolName,
            input = jsonText(input),
            output = output?.let { listOf(UIMessagePart.Text(jsonText(it))) }.orEmpty(),
        )
    }

    private fun extractText(message: JsonObject): String {
        val fromBlocks = blockElements(message["blocks"])
            .mapNotNull { element ->
                (element as? JsonObject)
                    ?.takeIf { it.str("type")?.trim()?.lowercase() == "text" }
                    ?.let { it.str("content") ?: it.str("text") }
            }
            .filter { it.isNotBlank() }
        if (fromBlocks.isNotEmpty()) return fromBlocks.joinToString("\n")
        return message.str("content").orEmpty()
    }

    private fun parseUsage(usage: JsonObject?): TokenUsage? {
        usage ?: return null
        val promptTokens = usage.int("prompt_tokens") ?: usage.int("promptTokens") ?: 0
        val completionTokens = usage.int("completion_tokens") ?: usage.int("completionTokens") ?: 0
        val totalTokens = usage.int("total_tokens") ?: usage.int("totalTokens")
            ?: (promptTokens + completionTokens)
        if (promptTokens == 0 && completionTokens == 0 && totalTokens == 0) return null
        return TokenUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = totalTokens,
        )
    }

    private fun messageFingerprint(messages: List<JsonObject>): String {
        val signature = messages.joinToString("|") { message ->
            listOf(
                message.str("id").orEmpty(),
                message.timeMillis(*TIMESTAMP_KEYS)?.toString().orEmpty(),
                message.str("content").orEmpty().take(MAX_TITLE_LENGTH),
            ).joinToString(":")
        }
        return UUID.nameUUIDFromBytes(signature.toByteArray(StandardCharsets.UTF_8)).toString()
    }

    // ---------------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------------

    private fun blockElements(element: JsonElement?): List<JsonElement> = when (element) {
        is JsonArray -> element.toList()
        is JsonPrimitive -> parseArrayOrNull(element.contentOrNull).orEmpty().toList()
        else -> emptyList()
    }

    private fun parseArrayOrNull(text: String?): JsonArray? {
        if (text.isNullOrBlank()) return null
        return runCatching { JsonInstant.parseToJsonElement(text) as? JsonArray }.getOrNull()
    }

    private fun parseObjectOrNull(text: String?): JsonObject? {
        if (text.isNullOrBlank()) return null
        return runCatching { JsonInstant.parseToJsonElement(text) as? JsonObject }.getOrNull()
    }

    private fun jsonText(element: JsonElement): String = when (element) {
        is JsonPrimitive -> element.contentOrNull ?: element.toString()
        else -> JsonInstantPretty.encodeToString(element)
    }

    private fun millisToLocalDateTime(timestamp: Long) =
        KotlinInstant.fromEpochMilliseconds(timestamp).toLocalDateTime(TimeZone.currentSystemDefault())

    private fun stableUuid(value: String): Uuid =
        Uuid.parse(UUID.nameUUIDFromBytes(value.toByteArray(StandardCharsets.UTF_8)).toString())

    private fun String?.toMessageRole(): MessageRole? = when (this?.trim()?.lowercase()) {
        "user", "human" -> MessageRole.USER
        "assistant", "bot", "ai", "model" -> MessageRole.ASSISTANT
        "system" -> MessageRole.SYSTEM
        "tool", "function" -> MessageRole.TOOL
        else -> null
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.boolean(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private fun JsonObject.modelObject(): JsonObject? = when (val element = this["model"]) {
        is JsonObject -> element
        is JsonPrimitive -> element.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?.let { JsonObject(mapOf("id" to JsonPrimitive(it))) }

        else -> null
    }

    private fun JsonObject.timeMillis(vararg keys: String): Long? {
        keys.forEach { key ->
            this[key]?.epochMillisOrNull()?.let { return it }
        }
        return null
    }

    private fun JsonElement.epochMillisOrNull(): Long? {
        val primitive = this as? JsonPrimitive ?: return null
        val text = primitive.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) return null
        text.toLongOrNull()?.let { numeric ->
            // Cherry Studio writes millisecond epochs; tolerate second-precision numbers too.
            return if (numeric in 1L..99_999_999_999L) numeric * 1000 else numeric
        }
        text.toDoubleOrNull()?.let { seconds -> return (seconds * 1000.0).toLong() }
        runCatching { Instant.parse(text) }.getOrNull()?.let { return it.toEpochMilli() }
        runCatching {
            LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()?.let { return it }
        return null
    }
}

/** One topic mapped to an RM conversation plus the degradation counters of its messages. */
data class CherryStudioParsedConversation(
    val conversation: Conversation,
    val sourceTopicId: String?,
    val fingerprint: String,
    val skippedMessages: Int = 0,
    val skippedParts: Int = 0,
    val unknownRoleMessages: Int = 0,
)

data class CherryStudioConversationImportResult(
    val importedConversations: Int = 0,
    val skippedExistingConversations: Int = 0,
    val skippedDuplicateConversations: Int = 0,
    val skippedEmptyConversations: Int = 0,
    val skippedMessages: Int = 0,
    val skippedParts: Int = 0,
    val unknownRoleMessages: Int = 0,
    val invalidReason: String? = null,
)

private data class CherryAssistant(
    val id: String,
    val name: String?,
    val model: JsonObject?,
    val topics: List<JsonObject>,
)

private data class CherryTopicPayload(
    val id: String?,
    val assistantId: String?,
    val title: String?,
    val prompt: String?,
    val createdAt: Long?,
    val updatedAt: Long?,
    val pinned: Boolean,
    val messages: List<JsonObject>,
)

private data class CherryMessageStats(
    var skippedMessages: Int = 0,
    var skippedParts: Int = 0,
    var unknownRoleMessages: Int = 0,
)
