# 源码清单与静态证据（RM-061）

由 `python3 scripts/ci/source_inventory.py --format markdown` 生成，同一输入必得同一输出。每行是机器可复查的证据，不是人工结论；「结论」只表示有没有测试、有没有引用，不代表代码正确。

- 文件数：891；总行数：175273；模块数：15
- 有顶层声明但缺测试：665；其中同时没有任何引用：0

## 模块统计

| 模块 | 文件 | 行数 | 缺测试 | 无引用且无测试 |
| --- | ---: | ---: | ---: | ---: |
| ai | 60 | 13144 | 42 | 0 |
| app | 624 | 126594 | 463 | 0 |
| build-logic | 2 | 49 | 2 | 0 |
| common | 16 | 1636 | 13 | 0 |
| document | 18 | 4952 | 16 | 0 |
| material3 | 1 | 114 | 1 | 0 |
| mediagen | 24 | 2684 | 16 | 0 |
| oauth | 4 | 991 | 2 | 0 |
| search | 21 | 3900 | 18 | 0 |
| speech | 40 | 5408 | 33 | 0 |
| telemetry | 7 | 693 | 5 | 0 |
| terminal | 15 | 5184 | 3 | 0 |
| ui | 41 | 6399 | 37 | 0 |
| web | 1 | 49 | 1 | 0 |
| workspace | 17 | 3476 | 13 | 0 |

## 无引用且无测试（优先人工确认是否死代码）

无。

## 逐文件清单

| 文件 | 行数 | 顶层声明 | 测试 | 引用 | TODO | 结论 |
| --- | ---: | --- | --- | ---: | ---: | --- |
| ai/src/main/java/me/rerere/ai/agent/Agent.kt | 145 | AgentRequest, FailoverTarget, AgentHooks, StepRequest, AgentEvent, AgentFinishReason… | — | 22 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/agent/AgentLoop.kt | 327 | StreamChunkHandlingException, AgentLoop, UIMessagePart, errorOutput, UIMessage, now | AgentLoopTest.kt | 251 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/agent/Notices.kt | 35 | List | NoticesTest.kt | 342 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/agent/Retry.kt | 120 | RetryPolicy, RetryAttempt, isRetryableFailure | RetryTest.kt | 5 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/core/MessageRole.kt | 25 | MessageRole | — | 42 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/core/Reasoning.kt | 44 | ReasoningLevel | — | 19 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/core/Tool.kt | 29 | Tool, InputSchema | — | 99 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/core/Usage.kt | 78 | TokenUsage | — | 23 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/AccountCredentialProvider.kt | 21 | interface | — | 91 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/Model.kt | 119 | Model, ModelPricing, Currency, List, ModelType, Modality… | — | 452 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/Provider.kt | 129 | Provider, TextGenerationResult, TextGenerationParams, ImageGenerationParams, ImageEditParams, EmbeddingGenerationParams… | — | 83 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/ProviderManager.kt | 70 | ProviderManager | — | 13 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/ProviderQuota.kt | 74 | ProviderQuota, UsageWindow, QuotaQuery, QuotaQueryMethod, ProviderSetting | — | 62 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/ProviderSetting.kt | 333 | OAuthCredential, ClaudePromptCacheTtl, ProviderSetting | — | 51 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/QuotaQueryRunner.kt | 75 | TEMPLATE_VARIABLE, renderQuotaTemplate, formatQuotaValue, OkHttpClient | QuotaQueryRunnerTest.kt | 68 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/provider/providers/AccountAuth.kt | 64 | AccountHeaders, AccountRequestTag, OkHttpClient, Request, AccountTokenAuthenticator | — | 141 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/ProviderMessageUtils.kt | 58 | PartGroup, groupPartsByToolBoundary | — | 10 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/chatgpt/ChatGPTProvider.kt | 199 | CODEX_CAPABILITIES, ChatGPTProvider, parseCodexModels, parseCodexUsage | ChatGPTProviderTest.kt | 1 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/provider/providers/claude/ClaudeProvider.kt | 1000 | generateClaudeWithPauseTurn, streamClaudeWithPauseTurn, UIMessage, StreamChunk, JsonObject, ServerToolMetadata… | — | 873 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/claude/ClaudeStreamDecoder.kt | 206 | ClaudeStreamDecoder | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleLocalMedia.kt | 60 | GoogleLocalMediaKind, GoogleLocalMedia, encodeGoogleLocalMedia | GoogleLocalMediaTest.kt | 3 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt | 949 | GoogleProvider, buildThinkingConfig | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleStreamDecoder.kt | 346 | GoogleStreamDecoder | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsAPI.kt | 594 | VERTEX_INTERACTIONS_LOCATIONS, ProviderSetting, InteractionsAPI, interactionsSignatureMetadata, isInteractionsServerToolCall, isInteractionsServerToolResult… | — | 187 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsStreamDecoder.kt | 293 | InteractionsStreamDecoder | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/google/vertex/ServiceAccountTokenProvider.kt | 150 | ServiceAccountTokenProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/grok/GrokProvider.kt | 260 | NON_CHAT_MODEL, GROK_CAPABILITIES, MODELS_WITHOUT_REASONING_EFFORT, grokEffort, GrokProvider, parseGrokModels… | GrokProviderTest.kt | 138 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/provider/providers/openai/ChatCompletionsAPI.kt | 886 | ChatCompletionsAPI, ReasoningReplayFormat | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/openai/ChatCompletionsContent.kt | 40 | ChatCompletionsContent, parseChatCompletionsContent | — | 2 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/openai/ChatCompletionsStreamDecoder.kt | 289 | ChatCompletionsStreamDecoder | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/openai/OpenAIImpl.kt | 22 | OpenAIImpl | — | 2 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/openai/OpenAIProvider.kt | 413 | OpenAIProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/openai/ResponseAPI.kt | 862 | ResponsesEndpoint, ResponseAPI, JsonObject, isOpenAIServerToolCall, String, ServerToolStatus… | — | 1093 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/providers/openai/ResponseApiStreamDecoder.kt | 421 | ResponseApiStreamDecoder | ResponseApiStreamDecoderTest.kt | 1 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/provider/stream/SseEvent.kt | 17 | SseEvent | — | 15 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/provider/stream/StreamChunkDecoder.kt | 21 | StreamChunkDecoder, DecodeResult | — | 10 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/registry/ModelCapabilities.kt | 170 | ModelCapabilities, ModelProviderKind, Model, inferModelCapabilities, STRONG_VISION_TOKENS, AUDIO_TOKENS… | ModelCapabilitiesTest.kt | 52 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/registry/ModelDsl.kt | 231 | ModelSelector, ModelDefinition, ModelGroup, defineModel, defineGroup, tokenRegex… | — | 12 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/registry/ModelRegistry.kt | 827 | interface, ModelRegistry | ModelRegistryTest.kt | 100 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/registry/ModelsDevCatalog.kt | 155 | ModelInfo, ModelsDevCatalog, json, ModelsDevProvider, ModelsDevModel, ModelsDevModalities… | ModelsDevCatalogTest.kt | 212 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/ui/Image.kt | 23 | ImageGenerationItem, ImageGenSize | — | 7 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/ui/Message.kt | 577 | UIMessage, ModelSnapshot, List | — | 421 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/ui/MessageMetadata.kt | 139 | PartMetadata, ClaudeReasoningMetadata, OpenAIReasoningMetadata, ServerToolProtocol, ServerToolMetadata, OpenRouterReasoningMetadata… | MessageMetadataTest.kt | 25 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/ui/StreamChunk.kt | 164 | StreamChunk | — | 19 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/ui/StreamChunkHandler.kt | 464 | StreamChunkHandler, parseServerToolJson, mergeMetadata, List, UIMessage | StreamChunkHandlerTest.kt | 422 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/ui/UIMessageAnnotation.kt | 14 | UIMessageAnnotation | — | 10 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/ui/UIMessagePart.kt | 238 | ToolApprovalState, ServerToolStatus, ReasoningType, UIMessagePart | UIMessagePartTest.kt | 108 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/ui/UsageEstimation.kt | 136 | TokenUsageSource, MessageUsageSource, UIMessage, estimateTokenCount, weightOf, Char | UsageEstimationTest.kt | 89 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/util/DocumentEncoder.kt | 239 | EncodedDocument, TEXTUAL_MIME_TYPES, TEXT_EXTENSIONS, MIME_BY_EXTENSION, UIMessagePart, decodeFilePath… | — | 95 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/ErrorParser.kt | 79 | HttpException, ZERO_RATE_LIMIT, rateLimitEntitlementException, rateLimitEntitlementMessage, JsonElement | — | 43 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/FileEncoder.kt | 349 | supportedTypes, EncodedImage, ExifTransformType, mapExifOrientationToTransform, UIMessagePart, File… | — | 214 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/HttpFailure.kt | 77 | HttpFailureException, isRetryableHttpStatus, Throwable | — | 53 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/ImageEncodeCache.kt | 79 | ImageEncodeCache | — | 2 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/Json.kt | 10 | json | JsonTest.kt | 210 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/util/KeyRoulette.kt | 102 | KeyRoulette, SPLIT_KEY_REGEX, splitKey, DefaultKeyRoulette, LruFileLock, LruCache… | — | 9 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/Request.kt | 155 | List, ProviderSetting, Request, OkHttpClient, ResponseBody, JsonObject… | — | 665 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/RequestLog.kt | 14 | logRequestBody | — | 6 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/RetryAfter.kt | 61 | RetryAfter | RetryAfterTest.kt | 1 | 0 | 有同名/匹配测试 |
| ai/src/main/java/me/rerere/ai/util/Serializer.kt | 24 | InstantSerializer | — | 1 | 0 | 无测试，被其他代码引用 |
| ai/src/main/java/me/rerere/ai/util/StreamFailure.kt | 43 | streamFailure | StreamFailureTest.kt | 6 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt | 403 | RikkaHubApp, AppScope | — | 24 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/RouteActivity.kt | 921 | conversationIntent, RouteActivity, Screen | — | 53 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/AIRequestInterceptor.kt | 11 | AIRequestInterceptor | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/ChatRequestFactory.kt | 478 | ChatTurnContext, TurnRecall, ChatRequestFactory, defaultInputTransformers, List, UIMessage… | — | 506 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/ConversationMetaGenerator.kt | 109 | ConversationMetaGenerator, localTitleFrom | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/MemoryConsolidationScheduler.kt | 331 | PendingMemoryConversation, MemoryConsolidationRun, MemoryConsolidationStatus, MemoryConsolidationWorker, interface, MemoryConsolidationScheduler | MemoryConsolidationSchedulerTest.kt | 105 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/MemoryConsolidator.kt | 438 | MemoryConsolidator, Batch, List, Settings, MemoryTurn, PendingMemoryTurns… | MemoryConsolidatorTest.kt | 425 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/RequestLoggingInterceptor.kt | 100 | RequestLoggingInterceptor, Headers, PUBLIC_HEADER_VALUES, HttpUrl, RequestBody | RequestLoggingInterceptorTest.kt | 64 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/TranslationHandler.kt | 101 | TranslationHandler | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/UsageCost.kt | 46 | UsageCost | UsageCostTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/UsageRecorder.kt | 110 | UsageSource, UsageTag, UsageRecorder | UsageRecorderTest.kt | 19 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/account/ChatGPTAuth.kt | 96 | ChatGPTAuth | ChatGPTAuthTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/account/GrokAuth.kt | 55 | GrokAuth | GrokAuthTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/account/Jwt.kt | 30 | decodeJwtPayload, JsonObject, OAuthHttpClient | — | 107 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/account/ProviderAccountManager.kt | 301 | AUTHORIZATION_TIMEOUT, AccountLoginStatus, ProviderAccountManager, ProviderSetting | ProviderAccountManagerTest.kt | 48 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/diagnostics/PromptPrefixAudit.kt | 137 | PromptMessageFingerprint, PromptPrefixReport, PromptPrefixAudit | PromptPrefixAuditTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpClientCleanup.kt | 20 | closeMcpClientSafely | McpClientCleanupTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpConfig.kt | 102 | McpCommonOptions, McpOAuthState, McpTool, McpServerConfig | — | 13 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpManager.kt | 164 | McpManager | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpOAuthCoordinator.kt | 298 | OAUTH_CALLBACK_TIMEOUT, McpOAuthCoordinator | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpOAuthDiscoveryClient.kt | 169 | McpOAuthDiscoveryClient | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpSessionRegistry.kt | 514 | McpSession, ConnectResult, McpClientUnavailableException, McpStatusStore, McpSessionRegistry, McpConnectionKey… | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpStatus.kt | 31 | McpStatus | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/mcp/McpToolSchema.kt | 89 | ToolSchema, SCHEMA_KEYWORDS, SCHEMA_MAP_KEYWORDS, inlineSchemaMap, inlineSchema, JsonObject | McpToolSchemaTest.kt | 99 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/HistoryMemoryExtraction.kt | 91 | historyCategories, historyExtractionPrompt, HistorySource, HistoryExcerpt, ExtractedFact, splitHistoryText… | HistoryMemoryExtractionTest.kt | 641 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/HistoryMemoryManager.kt | 1176 | HistoryMemoryManager | — | 10 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/HistoryMemoryWorker.kt | 58 | HistoryMemoryWorker | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryConflictDetector.kt | 147 | MemoryConflictDetector | MemoryConflictDetectorTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryFailure.kt | 266 | MemoryStage, MemoryFailureCode, MemoryFailure, MemoryFailureText, sanitizeFailureDetail, httpStatusOf… | MemoryFailureTest.kt | 61 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryRecall.kt | 106 | words, stopWords, recallTerms, MemoryMatch, memoryMatch, RecallExcerpt… | MemoryRecallTest.kt | 111 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryRecallEngine.kt | 456 | RecallQuery, RecallCandidate, RecallOutcome, RecallDecision, RecallResult, RecallWeights… | MemoryRecallEngineTest.kt | 26 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryRecallInjection.kt | 184 | MemoryRecallStore, RecallInjection, buildRecallInjection, FittedRecallData, fitRecallDataPrompt, List | MemoryRecallInjectionTest.kt | 345 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryTaskLogSummary.kt | 105 | MemoryTaskLogSummary | MemoryTaskLogSummaryTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/memory/MemoryTriage.kt | 195 | MemorySuggestion, MemoryTriage, MemoryTriageEngine | MemoryTriageTest.kt | 5 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/prompts/CompressPrompt.kt | 61 | buildCompressPrompt | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/prompts/LearningMode.kt | 28 | LEARNING_MODE_PROMPT | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/prompts/MemoryPrompts.kt | 231 | MEMORY_FORMAT_PROMPT, MEMORY_CONSOLIDATION_INTRO, MEMORY_CONSOLIDATION_WORKFLOW, MEMORY_FULL_REVIEW_PROMPT, buildMemoryConsolidationPrompt, MemoryConsolidationConversation… | — | 684 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/prompts/OcrPrompt.kt | 18 | DEFAULT_OCR_PROMPT | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/prompts/Suggestion.kt | 18 | DEFAULT_SUGGESTION_PROMPT | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/prompts/TitleSummary.kt | 15 | DEFAULT_TITLE_PROMPT | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/prompts/Translation.kt | 13 | DEFAULT_TRANSLATION_PROMPT | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/ChatToolFactory.kt | 160 | TOOLS_WITHOUT_OUTPUT_TRUNCATION, shouldUseExternalWebSearch, InvalidMcpServerNamesException, ChatToolFactory | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/ConversationTools.kt | 193 | createConversationTools, conversationSearchTool, createMemoryConversationTools, Conversation | — | 42 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/MemoryContentGuard.kt | 39 | chineseIdRegex, paymentCardRegex, ssnRegex, findForbiddenMemoryContent, chineseIdWeights, isValidChineseId… | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/MemoryTools.kt | 342 | MemoryToolNames, buildMemoryTools, UIMessagePart, stringSchema, JsonElement, toolOutput… | MemoryToolsTest.kt | 142 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/SearchTools.kt | 131 | createSearchTools | SearchToolsTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/SkillsTools.kt | 96 | createSkillTools, String | SkillsToolsTest.kt | 634 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/TextReplacers.kt | 194 | TextReplacer, ReplaceTextResult, WorkspaceEditReplacers, replaceText, ExactReplacer, LineWindowReplacer… | TextReplacersTest.kt | 635 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/WorkspaceTools.kt | 481 | WorkspaceToolDefaultApprovals, WorkspaceFileWriteToolNames, resolveWorkspaceToolApproval, createWorkspaceTools, IMAGE_EXTENSIONS, String… | — | 1121 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/AskUserTool.kt | 78 | buildAskUserTool | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/CalendarTool.kt | 438 | buildCalendarQueryTool, buildCalendarCreateTool, hasCalendarReadPermission, hasCalendarWritePermission, getDefaultCalendarId, parseCalendarTime | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/ChartDisplayTool.kt | 252 | CHART_STYLES, AXIS_SCALES, HEX_COLOR_REGEX, buildChartDisplayTool, buildAxisSchema, JsonObject… | — | 101 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/ClipboardTool.kt | 70 | buildClipboardTool | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/JavascriptTool.kt | 143 | buildJavascriptTool, evaluateJavascript | JavascriptToolTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/LocalToolOption.kt | 43 | LocalToolOption | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/LocalTools.kt | 88 | LocalTools | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/PhoneUseTool.kt | 434 | PHONE_USE_BLOCKED_APPS, ACTIONS, phoneUseActionOf, buildPhoneUseTool, isAppInForeground, PhoneUseSession… | PhoneUseToolTest.kt | 519 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/ScreenTimeTool.kt | 276 | buildScreenTimeTool, computeForegroundTime, resolveLauncherPackages, resolveAppName, parseUsageTime | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/TextToSpeechTool.kt | 55 | buildTextToSpeechTool | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/TimeInfoTool.kt | 44 | buildTimeInfoTool | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/Base64ImageToLocalFileTransformer.kt | 17 | Base64ImageToLocalFileTransformer | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/DocumentAsPromptTransformer.kt | 229 | DocumentPayload, buildDocumentPrompts, renderDocumentPrompt, fitDocumentContent, DocumentAsPromptTransformer, DocumentTextCache… | DocumentAsPromptTransformerTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/OcrTransformer.kt | 132 | OcrTransformer | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/PlaceholderTransformer.kt | 191 | PlaceholderCtx, PlaceholderProvider, PlaceholderInfo, PlaceholderBuilder, buildPlaceholders, DefaultPlaceholderProvider… | PlaceholderTransformerTest.kt | 5 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/PromptInjectionTransformer.kt | 257 | PromptInjectionTransformer, transformMessages, collectInjections, applyInjections, createMergedInjectionMessages, findSafeInsertIndex | PromptInjectionTransformerTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/RegexOutputTransformer.kt | 39 | RegexOutputTransformer | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/TemplateTransformer.kt | 86 | TemplateTransformer, AssistantTemplateLoader | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/ThinkTagTransformer.kt | 81 | THINKING_REGEX, ThinkTagTransformer, List | ThinkTagTransformerTest.kt | 343 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/TimeReminderTransformer.kt | 81 | TimeReminderTransformer, applyTimeReminder, buildTimeReminderMessage, formatGap | TimeReminderTransformerTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/Transformer.kt | 118 | TransformerContext, MessageTransformer, InputMessageTransformer, OutputMessageTransformer, List | — | 365 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/ai/transformers/WorkspaceReminderTransformer.kt | 333 | WorkspaceReminderTransformer, RemoteEnvironment, RemoteEnvironmentCache, parseOsReleaseName, buildWorkspacePrompt, buildSshWorkspacePrompt… | WorkspaceReminderTransformerTest.kt | 104 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/chat/ChatDraftSession.kt | 33 | ChatDraftSession | ChatDraftSessionTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/chat/ChatDraftStore.kt | 60 | ChatDraftStore, sanitizeDraft, SharedPreferencesChatDraftStore | ChatDraftStoreTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/CorruptedSettingsRecovery.kt | 13 | recoverCorruptedSettings | CorruptedSettingsRecoveryTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/DefaultProviders.kt | 128 | DEFAULT_AUTO_MODEL_ID, LEGACY_MATE_PROVIDER_ID, LEGACY_MATE_MODEL_ID, DEEPSEEK_PROVIDER_ID, DEFAULT_PROVIDERS | — | 9 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/DefaultSettings.kt | 35 | DEFAULT_ASSISTANT_ID, DEFAULT_ASSISTANTS, DEFAULT_SYSTEM_TTS_ID, DEFAULT_TTS_PROVIDERS, DEFAULT_MODE_INJECTIONS | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/PreferencesStore.kt | 372 | settingsDataStore, Context, createSettingsDataStore, SettingsStore | — | 204 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/Settings.kt | 242 | Settings, NetworkSetting, ChatFontFamily, BackgroundEffectType, ConversationSortOrder, DisplaySetting… | — | 102 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/SettingsExt.kt | 104 | Settings, List, Model | — | 472 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/SettingsFields.kt | 212 | SettingsField, uuid, reasoningLevel, SETTINGS_FIELDS, MISSING_KEY_DEFAULTS, Preferences… | SettingsFieldsTest.kt | 182 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/SettingsNormalization.kt | 186 | LEGACY_PROMOTED_PRESETS, ProviderSetting, Assistant, Settings, AUTO_COMPRESS_THRESHOLD_RANGE | — | 188 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/migration/PreferenceStoreV1Migration.kt | 50 | PreferenceStoreV1Migration, migrateMcpServersJson | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/migration/PreferenceStoreV2Migration.kt | 126 | PreferenceStoreV2Migration, partTypeMapping, migrateAssistantsJson, migratePartsArray | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/migration/PreferenceStoreV3Migration.kt | 108 | PreferenceStoreV3Migration, migrateAssistantsQuickMessages | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/migration/PreferenceStoreV4Migration.kt | 66 | PreferenceStoreV4Migration, migrateAssistantsConversationInjections | PreferenceStoreV4MigrationTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/migration/PreferenceStoreV5Migration.kt | 89 | PreferenceStoreV5Migration, migrateProvidersQuotaQuery, migrateProviderQuotaQuery, JsonObject | PreferenceStoreV5MigrationTest.kt | 102 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/datastore/migration/SettingsJsonMigrator.kt | 85 | SettingsJsonMigrator | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/AppDatabase.kt | 145 | AppDatabase, TokenUsageConverter | — | 10 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/AppDatabaseFactory.kt | 60 | AppDatabaseFactory | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/DatabaseMigrationTracker.kt | 23 | MigrationState, DatabaseMigrationTracker | — | 10 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/SQLiteConfiguration.kt | 22 | SQLiteConfiguration | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/ConversationDAO.kt | 190 | ConversationDAO, ConversationDayCount, AssistantConversationCount, HistoryConversationSource | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/FavoriteDAO.kt | 46 | FavoriteDAO | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/FileReferenceDAO.kt | 29 | FileReferenceDAO | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/FolderDAO.kt | 34 | FolderDAO | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/GenMediaDAO.kt | 22 | GenMediaDAO | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/HistoryMemoryDAO.kt | 223 | HistoryMemoryDAO | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/ManagedFileDAO.kt | 66 | ManagedFileDAO, ManagedFileCatalogReference | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/MediaCreationDAO.kt | 150 | MediaCreationDAO | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/MemoryConsolidationDAO.kt | 36 | MemoryConsolidationDAO | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/MemoryDAO.kt | 71 | MemoryDAO | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/MessageNodeDAO.kt | 85 | MessageNodeDAO, HistorySize | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/TranslationHistoryDAO.kt | 27 | TranslationHistoryDAO | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/UsageRecordDAO.kt | 101 | UsageRecordDAO, UsageTotals, DayCount, UsageBucket, ModelUsage, SourceUsage | UsageRecordDAOTest.kt | 7 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/db/dao/WorkspaceDAO.kt | 32 | WorkspaceDAO | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/ConversationEntity.kt | 37 | ConversationEntity | — | 13 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/FavoriteEntity.kt | 33 | FavoriteEntity | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/FolderEntity.kt | 30 | FolderEntity | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/GenMediaEntity.kt | 28 | GenMediaEntity | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/HistoryMemoryEntities.kt | 191 | HistoryMemoryJob, HistoryMemoryTaskLog, HistoryMemoryCandidate, HistoryMemoryBatch, MemoryScopeState, HistoryMemorySeen… | — | 36 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/ManagedFileEntity.kt | 32 | ManagedFileEntity | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/MediaCreationEntity.kt | 131 | MediaCreationSessionEntity, MediaCreationNodeEntity, MediaCreationRecordEntity, MediaCreationSessionWithStats, MediaCreationRecordWithVersion | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/MemoryConsolidationEntity.kt | 30 | MemoryConsolidationEntity | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/MemoryFileEntity.kt | 19 | MemoryFileEntity | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/MessageNodeEntity.kt | 33 | MessageNodeEntity | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/TranslationHistoryEntity.kt | 29 | TranslationHistoryEntity | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/UsageRecordEntity.kt | 48 | UsageRecordEntity | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/entity/WorkspaceEntity.kt | 103 | WorkspaceEntity | — | 15 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/fts/MessageFtsManager.kt | 266 | MessageSearchResult, MessageSearchSort, createMessageFtsTables, IndexedMessage, MessageFtsManager, QUERY_RUN… | MessageFtsManagerTest.kt | 97 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/MigrationUtils.kt | 111 | partTypeMapping, legacyNodesForMigration, messagesForMigration, migrateMessagesJson, migrateMessagesElement, migratePartsArray | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_11_12.kt | 93 | Migration_11_12 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_13_14.kt | 38 | Migration_13_14 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_14_15.kt | 32 | Migration_14_15 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_15_16.kt | 79 | Migration_15_16 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_16_17.kt | 7 | Migration_16_17 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_22_23.kt | 7 | Migration_22_23 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_27_28.kt | 65 | Migration_27_28, legacyMemoriesToProfile | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_28_29.kt | 15 | Migration_28_29 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_30_31.kt | 69 | Migration_30_31 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_32_33.kt | 33 | Migration_32_33 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_34_35.kt | 15 | Migration_34_35 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_35_36.kt | 40 | Migration_35_36 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_36_37.kt | 61 | Migration_36_37 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_37_38.kt | 22 | Migration_37_38 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_38_39.kt | 19 | Migration_38_39 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_39_40.kt | 38 | Migration_39_40 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_40_41.kt | 28 | Migration_40_41 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_41_42.kt | 15 | Migration_41_42 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_42_43.kt | 16 | Migration_42_43 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_6_7.kt | 102 | Migration_6_7 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/db/migrations/Migration_8_9.kt | 7 | Migration_8_9 | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/event/AppEvent.kt | 29 | AppEvent | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/event/AppEventBus.kt | 20 | AppEventBus | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/export/ExportSerializer.kt | 237 | ExportData, ExportSerializer, ModeInjectionSerializer, LorebookSerializer, SillyTavernLorebook, SillyTavernEntry | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/files/AttachmentCleanup.kt | 164 | AttachmentCleanupDecision, AttachmentCleanupEvidence, AttachmentCleanupEntry, AttachmentReferenceSnapshot, AttachmentCleanupPlan, planAttachmentCleanup… | AttachmentCleanupTest.kt | 6 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/AvatarFileQuarantine.kt | 76 | AvatarFileQuarantine | AvatarFileQuarantineTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/AvatarReferences.kt | 91 | AvatarReferences, LocalFileReferenceMatcher | AvatarReferencesTest.kt | 4 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/AvatarStorage.kt | 360 | AvatarStorage | AvatarStorageTest.kt | 8 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/BackupFileLease.kt | 40 | BackupFileLease | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/files/FileUtils.kt | 175 | FileUtils | FileUtilsTest.kt | 5 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/FilesManager.kt | 565 | FilesManager, SyncResult, FileFolders, ManagedFolderRepairCandidates, planManagedFolderRepair | — | 41 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/files/HttpImageStream.kt | 24 | — | HttpImageStreamTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/data/files/LiveFileReferences.kt | 100 | LiveConversationFileReferences, collectLiveFileReferences | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/files/ManagedFileActions.kt | 87 | exportManagedFile, exportManagedFileToStream, createManagedFileOpenIntent | ManagedFileActionsTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/ManagedFileActionsDocument.kt | 136 | ManagedDocumentFormat, managedDocumentFormat, ManagedDocumentPreviewLimits, tableElement, readManagedFileDocumentPreview, checkManagedDocumentArchive… | ManagedFileActionsDocumentTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/ManagedFileActionsPreview.kt | 155 | ManagedFilePreviewKind, codeExtensions, managedFilePreviewKind, ManagedFileTextPreview, requireReadableManagedFile, readManagedFileTextPreview | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/files/ManagedFileCatalog.kt | 314 | CatalogFile, ManagedFileType, CatalogAssistantFilter, List, managedFileType, documentMimeTypes… | ManagedFileCatalogTest.kt | 360 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/MediaCreationFiles.kt | 138 | MediaCreationFiles | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/files/MessageFileReferences.kt | 328 | normalizePrivateFilePath, normalizeLocalFileReference, MessageFileReferences, scanMessageFileReferences, InvalidReferenceJson, MessageReferenceReader | — | 9 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/files/SettingsFileReferences.kt | 74 | settingsContainFileReference | SettingsFileReferencesTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/files/SharedChatAttachments.kt | 60 | SharedChatAttachmentKind, SharedChatAttachmentMetadata, SharedChatAttachment, SharedChatAttachmentFailureKind, SharedChatAttachmentFailure, SharedChatAttachmentBatch… | SharedChatAttachmentsTest.kt | 4 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/model/Assistant.kt | 268 | Assistant, AssistantSearchDefault, QuickMessage, AssistantAffectScope, AssistantRegex, regexCache… | — | 1068 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/Avatar.kt | 15 | Avatar | — | 15 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/Conversation.kt | 271 | Conversation, MessageNode, UIMessage, List, UIMessagePart | — | 568 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/ConversationConfig.kt | 153 | ConversationConfig, Assistant, Conversation, Settings | ConversationConfigTest.kt | 185 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/model/ConversationFork.kt | 49 | forkTitleSuffixRegex, forkConversationTitle, Conversation | ConversationForkTest.kt | 40 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/model/ConversationMessages.kt | 111 | Conversation, cancelToolByUser | ConversationMessagesTest.kt | 40 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/model/Favorite.kt | 62 | FavoriteType, FavoriteMeta, NodeFavoriteRef, NodeFavoriteTarget, UIMessage, MessageNode | — | 104 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/Folder.kt | 15 | Folder | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/GenerationPhase.kt | 34 | GenerationPhase, UIMessage | GenerationPhaseTest.kt | 79 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/model/MediaCreation.kt | 271 | MediaCreationSession, MediaCreationDraft, MediaCreationAssetType, MediaCreationAsset, MediaCreationParams, MediaCreationOutput… | MediaCreationTest.kt | 393 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/model/MemoryFile.kt | 215 | MemoryFile, MemoryHistorySource, editableKeys, String, statedMarkerRegex, pinnedPathOrder… | MemoryFileTest.kt | 998 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/model/MemoryPaths.kt | 15 | MemoryPaths | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/SshWorkspaceSettings.kt | 69 | SshWorkspaceSettings, SshJumpHostSettings, SshWorkspaceDraft, SshJumpHostDraft | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/Tag.kt | 10 | Tag | — | 22 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/model/WorkspaceStorageMount.kt | 69 | WorkspaceStorageMount, sharedStorageRoot, SHARED_STORAGE_ALIASES, normalizeStorageMountPath, InvalidStorageMountPathException | WorkspaceStorageMountTest.kt | 9 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/remote/ModelsDevUpdater.kt | 122 | REFRESH_INTERVAL, ModelsDevUpdater | ModelsDevUpdaterTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/remote/ProxyConfig.kt | 94 | String, SettingsProxyAuthenticator, SettingsSocks5Authenticator, SettingsProxySelector | ProxyConfigTest.kt | 636 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/remote/RemoteFileStore.kt | 240 | RemoteFileStore, RemoteFile, RemoteObjectStorage, S3ObjectStorage, S3Config, guessContentType… | RemoteFileStoreTest.kt | 135 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/repository/ConversationRepository.kt | 692 | ConversationRepository, MessageNodePage, LightConversationEntity, ConversationPageResult | — | 17 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/FavoriteAdapter.kt | 16 | FavoriteAdapter | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/FavoriteRepository.kt | 45 | FavoriteRepository | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/FilesRepository.kt | 41 | FilesRepository | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/FolderRepository.kt | 62 | FolderRepository, FolderEntity, Folder | — | 19 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/GenMediaRepository.kt | 13 | GenMediaRepository | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/MediaCreationRepository.kt | 291 | MediaCreationRepository | MediaCreationRepositoryTest.kt | 5 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/repository/MemoryRepository.kt | 526 | MemoryWriteResult, MemoryRepository, Assistant, MemoryFileEntity, String | MemoryRepositoryTest.kt | 715 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/repository/MessageNodeWritePlan.kt | 48 | MessageNodeWritePlan, planMessageNodeWrite | MessageNodeWritePlanTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/repository/NodeFavoriteAdapter.kt | 61 | NodeFavoriteAdapter | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/TranslationHistoryRepository.kt | 37 | TranslationHistoryRepository | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/repository/WorkspaceRepository.kt | 598 | WorkspaceRepository | — | 19 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/skills/BuiltinSkillExtraction.kt | 17 | BuiltinSkillExtraction | BuiltinSkillExtractionTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/skills/BuiltinSkills.kt | 87 | BuiltinSkills, mergeWithBuiltinSkills | BuiltinSkillsTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/skills/SkillFrontmatterParser.kt | 96 | SkillFrontmatterParser, SkillFrontmatter | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/skills/SkillManager.kt | 290 | SkillManager, InvalidSkillDir, InvalidSkillReason, InvalidSkillException, SkillMetadata | — | 19 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/skills/SkillPaths.kt | 35 | SkillPaths | SkillPathsTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/skills/SkillValidator.kt | 42 | SkillValidator, SkillValidationError, SkillValidationException | SkillValidatorTest.kt | 6 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/AutoBackupPolicy.kt | 59 | AutoBackupState, AutoBackupPolicy | AutoBackupPolicyTest.kt | 6 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupArchiveFormat.kt | 16 | BackupArchiveFormat | BackupArchiveFormatTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupAssetSnapshots.kt | 98 | BackupAssetSnapshots | BackupAssetSnapshotsTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupFileUris.kt | 43 | BackupFileUris | BackupFileUrisTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupFingerprint.kt | 58 | BackupFingerprint | BackupFingerprintTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupKind.kt | 19 | BackupKind, PreparedBackup | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupListing.kt | 32 | BackupListingPage | BackupListingTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupManager.kt | 623 | BackupManager | BackupManagerTest.kt | 6 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupManifest.kt | 169 | BackupManifestEntry, VerifiedBackupManifest, BackupManifest | BackupManifestTest.kt | 5 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupRetention.kt | 40 | BackupVersion, BackupRetention | BackupRetentionTest.kt | 4 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/BackupSpace.kt | 17 | BackupSpace | BackupSpaceTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/DatabaseBackup.kt | 116 | DatabaseBackup | DatabaseBackupTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/MemoryBackupCodec.kt | 92 | MemoryBackupRecord, MemoryBackupCodec | MemoryBackupCodecTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/PartialMemoryRestore.kt | 98 | PartialMemoryRestore | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/PendingRestore.kt | 182 | PendingRestore, RestoreFailedException | PendingRestoreTest.kt | 5 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/S3Sync.kt | 196 | S3Sync, S3BackupItem | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/TransientRetry.kt | 41 | TransientRetry | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/importer/ChatboxImporter.kt | 871 | ChatboxImporter, ChatboxImportPreview, ChatboxSessionPreviewItem, ChatboxProviderPreviewItem, ChatboxImageResource, ChatboxStreamingImportResult… | ChatboxImporterTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/importer/CherryStudioConversationImporter.kt | 728 | CherryStudioConversationImporter, CherryStudioParsedConversation, CherryStudioConversationImportResult, CherryAssistant, CherryTopicPayload, CherryMessageStats | CherryStudioConversationImporterTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/importer/CherryStudioProviderImporter.kt | 148 | CherryStudioProviderImporter | CherryStudioProviderImporterTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/importer/DeepSeekImporter.kt | 273 | DeepSeekImporter, DeepSeekAttachment, DeepSeekImportResult | DeepSeekImporterTest.kt | 4 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/importer/DeepSeekMigrator.kt | 60 | DeepSeekMigrator | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/s3/AwsSignatureV4.kt | 242 | AwsSignatureV4 | AwsSignatureV4Test.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/s3/S3Client.kt | 471 | S3Client, S3Object, S3ObjectMetadata, S3ListResult, S3Exception | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/s3/S3Config.kt | 45 | S3Config | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/s3/S3Failure.kt | 61 | S3Failure, s3FailureOfStatus, s3FailureOf | S3FailureTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/webdav/WebDavClient.kt | 454 | WebDavClient, WebDavResourceInfo, WebDavException, ensureWebDavCollection, excludeCurrentCollection | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/webdav/WebDavFailure.kt | 107 | WebDavFailure, webDavFailureOfStatus, webDavFailureOf, WebDavRetry | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/data/sync/webdav/WebDavRestoreDownload.kt | 59 | WebDavLocalDownloadException, copyWebDavDownload, withWebDavRestoreDownload | WebDavRestoreDownloadTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/data/sync/webdav/WebDavSync.kt | 184 | WebDavSync, WebDavBackupItem | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/di/AppModule.kt | 209 | appModule | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/di/DataSourceModule.kt | 300 | dataSourceModule | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/di/RepositoryModule.kt | 124 | repositoryModule | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/di/ViewModelModule.kt | 125 | viewModelModule | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/mate/MateAutoBackupWorker.kt | 198 | MateAutoBackupWorker | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/mate/MateChangelogPage.kt | 211 | MateChangelogPage, VersionEntry, SectionBlock, StatusChip | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/phoneuse/PhoneController.kt | 127 | PhoneElement, PhoneScreen, PhoneApp, PhoneKey, PhoneController, isFloatingChatWindowOn… | — | 13 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/BackgroundShellForegroundService.kt | 154 | BackgroundShellForegroundService | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/BackgroundShellManager.kt | 395 | BackgroundShellStatus, BackgroundShellTask, BackgroundShellNoticeEvent, BackgroundShellOutput, BackgroundShellLogTail, BackgroundShellManager… | — | 95 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/ChatFloatingTracker.kt | 150 | FloatingChatWindow, ChatFloatingTracker | ChatFloatingTrackerTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/ChatGenerationForegroundService.kt | 214 | ChatGenerationForegroundService, resolveForegroundAssistant | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/ChatNotificationManager.kt | 212 | ChatNotificationManager | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/ChatSearchPreferences.kt | 120 | ChatSearchChange, Assistant, updateChatSearchPreferences | ChatSearchPreferencesTest.kt | 63 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/ChatService.kt | 1845 | TurnCheckpointInterval, ChatError, ChatErrorSolution, appendRecentChatError, ChatService, UIMessage… | — | 102 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/CompressionInput.kt | 20 | Conversation | CompressionInputTest.kt | 40 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/ConversationInbox.kt | 190 | InboxItem, QueuedMessage, QueuedNotice, InboxState, InboxTurn, unreferencedQueuedAttachmentUrls… | ConversationInboxTest.kt | 18 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/ConversationSession.kt | 553 | ConversationStore, ConversationSession, SessionActivity, afterPreviousGeneration | ConversationSessionTest.kt | 14 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/ConversationSessionManager.kt | 132 | ConversationSessionManager | ConversationSessionManagerTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/FailedStepResume.kt | 77 | FailedStepResume, UIMessage, Conversation | FailedStepResumeTest.kt | 116 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/MediaCreationForegroundService.kt | 164 | MediaCreationForegroundService | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/MediaCreationService.kt | 619 | MediaCreationSubmission, MediaCreationService, MediaGenerationStatus, MediaGenerationTask, Throwable, MediaGenerationOutput… | — | 727 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/MediaCreationTransitions.kt | 37 | MediaCreationTransitions | MediaCreationTransitionsTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/MediaInputCleanup.kt | 29 | — | MediaInputCleanupTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/service/MemoryDreamForegroundService.kt | 162 | MemoryDreamForegroundService, memoryDreamKeepAlive | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/RuntimeAttachmentReferences.kt | 307 | RuntimeConversationAttachmentReferences, RuntimeAttachmentReferences, SessionAttachmentReferences, AttachmentUrlReferences, AttachmentFrame, collectRuntimeAttachmentReferences… | RuntimeAttachmentReferencesTest.kt | 9 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/service/WebServerService.kt | 180 | WebServerService | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/service/WorkspaceDocumentsProvider.kt | 350 | WorkspaceDocumentsProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/a11y/AccessibilityPolicy.kt | 75 | AccessibilityPolicy, Modifier | AccessibilityPolicyTest.kt | 213 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/activity/SafeModeActivity.kt | 536 | SafeModeActivity, storedFieldLabel, AssistantPickerSheet | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/activity/ShortcutHandlerActivity.kt | 99 | ShortcutHandlerActivity | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/activity/UpdateInstallActivity.kt | 85 | UpdateInstallActivity | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/UiOperation.kt | 16 | — | UiOperationTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/AsrButton.kt | 216 | AsrDisplayState, AsrButton, AudioLevelDots | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/AssistantPicker.kt | 252 | AssistantPicker, AssistantPickerSheet, AssistantItem | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/AttachmentChips.kt | 301 | MediaFileInputRow, AttachmentChip, AttachmentLeadingIcon, attachmentNameFromUrl | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/BackgroundTaskElapsedClock.kt | 25 | collectBackgroundTaskElapsedClock | BackgroundTaskElapsedClockTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/BackgroundTasksSheet.kt | 354 | BackgroundTasksSheet, TaskList, ColumnScope, TaskStatusIcon, StopButton, BackgroundTaskLog… | — | 14 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatAttachmentPicker.kt | 202 | ChatAttachmentPickerActions, rememberChatAttachmentPickerActions, FilesManager | — | 28 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInput.kt | 984 | ChatInput, SendButton, BackgroundTasksButton, ActionIconButton, TextInputRow, CompletionPopup… | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInputHaze.kt | 91 | Modifier, GlassStyleScope | — | 210 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatTopBarCapsule.kt | 61 | ChatTopBarCapsule | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/CompressContextDialog.kt | 126 | CompressContextDialog | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/CropLauncher.kt | 88 | useCropLauncher | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/CroppedImageDelivery.kt | 15 | — | CroppedImageDeliveryTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ExtensionContent.kt | 300 | ModeInjectionsContent, LorebooksContent, SkillsContent, QuickMessagesContent, ExtensionListItem, ManageButton… | — | 22 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/FilesPicker.kt | 631 | FilesPickerPage, FilesPicker, WorkspacePickerListItem, ExtensionPickerPage, AttachmentAction, AttachmentGrid… | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/McpPicker.kt | 235 | McpPickerListItem, McpPickerPage, McpPicker | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/MessageQueuePanel.kt | 193 | MessageQueuePanel | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ModelList.kt | 961 | ModelListState, rememberModelListState, ModelSelector, ModelSelectorButton, ModelField, ModelListSheet… | — | 29 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/PastedContentImport.kt | 18 | — | PastedContentImportTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/PickerHeader.kt | 247 | PickerHeader, PickerHero, SheetHeader | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ProviderQuotaText.kt | 159 | cache, rememberProviderQuota, ProviderQuotaText, WindowUnit, Int, UsageWindow | — | 375 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/ReasoningPicker.kt | 227 | levels, levelCount, levelShapes, ReasoningButton, ReasoningPicker, ReasoningLevel… | — | 24 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/SearchPicker.kt | 408 | SearchMode, modeShapes, searchModeOf, SearchPickerListItem, SearchPickerPage, SearchPicker… | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/TranslationLanguages.kt | 35 | TranslationLanguages, translationLanguageName | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/VoiceModeRow.kt | 74 | VoiceModeRow | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/WorkspaceCwdPicker.kt | 196 | WorkspaceCwdPickerSheet, toAbsolutePath, fromAbsolutePath | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/WorkspaceSelectSheet.kt | 162 | WorkspaceSelectSheet, WorkspaceSelectRow | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/completion/ChatCompletionProvider.kt | 32 | ChatCompletionContext, ChatCompletionList, ChatCompletionItem, ChatCompletionProvider | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/completion/WorkspaceCompletionProvider.kt | 302 | WorkspaceCompletionProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ai/completion/WorkspaceIgnoreMatcher.kt | 137 | WorkspaceIgnoreMatcher, String | — | 634 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/file/ManagedFilePreviewDialog.kt | 354 | ManagedPreviewContent, ManagedPreviewState, ManagedFilePreviewDialog, ManagedFilePreviewDialogContent, managedPreviewMarkdownComponents, textPreviewKinds… | ManagedFilePreviewDialogTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/file/ManagedFilePreviewPdf.kt | 152 | ManagedPdfPage, ManagedPdfState, renderManagedPdfPage, managedPdfPreviewDimensions, ManagedFilePreviewPdf | ManagedFilePreviewPdfTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessage.kt | 783 | ChatMessage, MessagePartsBlock, BubbleCorner, BubbleTailCorner, BubblePressedCorner, ChatMessageBubble… | — | 213 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageActions.kt | 321 | ColumnScope, ActionIconSize, ChatMessageActionButton, MessageSheetAction, ChatMessageActionsSheet | — | 10 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageAttachments.kt | 128 | animatePressProgress, Context, ChatMessageMediaTile, ChatMessageFileChip | — | 138 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageAvatar.kt | 122 | ChatMessageUserAvatar, ChatMessageAssistantAvatar | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageBranch.kt | 97 | ChatMessageBranchSelector | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageContextCheckpoint.kt | 124 | ChatMessageContextCheckpoint | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageCopySheet.kt | 147 | ChatMessageCopySheet | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageCot.kt | 102 | ThinkingStep, MessagePartBlock, List, UIMessagePart | — | 437 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageEditedFiles.kt | 226 | WORKSPACE_FILE_TOOL_NAMES, EditedFilesList | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageNerdLine.kt | 365 | ChatMessageNerdLine, UsageDetails, UsageSegment, ContextUsageBar, UsageDetailRow, StatsIcon… | — | 416 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageNotices.kt | 107 | ChatMessageNotices | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageReasoning.kt | 289 | ReasoningCardState, ReasoningState, rememberReasoningState, ReasoningContent, ChainOfThoughtScope, ReasoningTitle | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageTools.kt | 562 | ChainOfThoughtScope, rememberToolDuration, AskUserQuestion, ToolDenyReasonDialog | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessageTranslation.kt | 262 | LanguageSelectionDialog, CollapsibleTranslationText | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/MarkdownParagraphs.kt | 72 | ListMarkerRegex, FenceRegex, ParagraphRange, splitMarkdownParagraphs | MarkdownParagraphsTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/MessageTokenUsage.kt | 25 | RecordedMessageTokenUsage, selectRecordedMessageTokenUsage | MessageTokenUsageTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/SelectedMessageQuote.kt | 13 | selectedMessageQuote | SelectedMessageQuoteTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/StreamingText.kt | 42 | rememberThrottledStreamingText | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/StreamingTextSampler.kt | 35 | StreamingTextSampler | StreamingTextSamplerTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/tools/BuiltinToolUIs.kt | 937 | MemoryFileToolUI, memoryToolTitle, SearchWebToolUI, ScrapeWebToolUI, GetTimeInfoToolUI, ClipboardToolUI… | — | 52 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/tools/PhoneUseToolUI.kt | 123 | PhoneUseToolUI | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/tools/ToolUI.kt | 194 | ToolUIContext, ToolUIRenderer, DefaultToolUIRenderer, ToolUIRegistry, JsonElement, DefaultToolPreview | — | 49 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/message/tools/WorkspaceToolUIs.kt | 531 | EditFileToolUI, ReadFileToolUI, WriteFileToolUI, FileContentSummary, FileContentPreview, shellToolDescription… | — | 42 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/nav/BackButton.kt | 31 | BackButton | — | 58 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/CodeBlockLanguage.kt | 192 | CodeBlockLanguage, PLAIN_TEXT_KEYS, LANGUAGE_DISPLAY_NAMES, LANGUAGE_FILE_EXTENSIONS, normalizeCodeBlockLanguage, codeBlockLanguage… | CodeBlockLanguageTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/CodeHighlightText.kt | 48 | CodeHighlightText | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/CollapsedCodePreview.kt | 82 | CodeBlockFoldState, codeBlockLineCount, codeBlockFoldState, collapsedCodePreviewEnd | CollapsedCodePreviewTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/HighlightCodeBlock.kt | 558 | PREVIEWABLE_LANGUAGES, HighlightCodeBlock, CodeBlockWithLineNumbersWrapped, CodeBlockDefault, codeTextStyle, HighlightCodeActions… | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/HighlightedCodeLines.kt | 21 | splitHighlightedCodeLines | HighlightedCodeLinesTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/Markdown.kt | 453 | MarkdownPreview, MarkdownBlock, rememberWorkspaceImageUrl, citationWidget, ColorSwatch, TEXT_COLOR… | — | 15 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MarkdownWeb.kt | 45 | MarkdownWebAssets, buildMarkdownPreviewHtml, renderMarkdownPreviewHtml | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MaterialMarkdown.kt | 290 | MaterialMarkdown, MaterialMarkdownDefaults, TextAlign, TableCellContent | — | 25 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MathBlock.kt | 28 | MathBlock | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/Mermaid.kt | 324 | Mermaid, MermaidInterface, buildMermaidHtml | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/SelectableContent.kt | 26 | LocalInSelectionContainer, SelectableContent | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/richtext/ZoomableAsyncImage.kt | 71 | ZoomableAsyncImage | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/AIIcon.kt | 126 | MateCloudIconPalette, AIIcon, AutoAIIcon, PreviewAutoAIIcon, SiliconFlowPowerByIcon | — | 17 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/AppLogo.kt | 102 | rememberAppLogoLayers, Modifier, logoMorphShape, logoLayerBounds, LogoShapes, LogoMorphs… | — | 214 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/BackupReminderCard.kt | 85 | BackupReminderCard | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/CardGroup.kt | 394 | CardGroupCorner, CardGroupItemSpacing, CardGroupInnerCorner, CardGroupItem, CardGroupScope, CardGroupScopeImpl… | — | 85 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ChainOfThought.kt | 567 | ChainOfThoughtScope, ChainOfThoughtScopeImpl, ChainOfThoughtPreview | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ConnectedChoiceButtons.kt | 192 | ConnectedChoiceLabel | — | 12 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/Emoji.kt | 319 | EmojiPicker, EmojiItem, EmojiModifierPicker | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ErrorCard.kt | 217 | ErrorCardsDisplay, errorCardRecoveryLinkStyle, ErrorCard | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/Export.kt | 99 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ExtensionSelector.kt | 190 | ExtensionTab, ExtensionSelector | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/Favicon.kt | 95 | Favicon, FaviconRow | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/FloatingWindow.kt | 59 | FloatingWindow, FxControl | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/Greeting.kt | 33 | Greeting | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ImagePreviewDialog.kt | 146 | ImagePreviewDialog | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ImagePreviewRequest.kt | 24 | viewportImagePreviewRequest | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ImagePreviewViewport.kt | 36 | ImagePreviewViewport, imagePreviewViewport, imagePreviewDetailCandidate | ImagePreviewViewportTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ItemActionMenu.kt | 75 | ItemAction, ItemActionMenu | — | 35 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/JsonTextContrast.kt | 6 | hasReadableJsonTextContrast | JsonTextContrastTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/JsonTree.kt | 342 | JsonTreePalette, LocalJsonTreePalette, JsonTree, JsonNode, JsonObjectNode, JsonArrayNode… | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/KeepScreenOn.kt | 19 | KeepScreenOn | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/PagerTabs.kt | 108 | PagerTab, PagerTabs | — | 23 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/QRCode.kt | 46 | QRCode | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/QRCodeScanner.kt | 219 | QRCodeScannerDialog, CameraScanner, ANALYSIS_RESOLUTION, QRCodeAnalyzer, QRCodeDecoder | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ReorderableDrag.kt | 70 | ReorderableCollectionItemScope, ReorderableListItemScope, Modifier, HapticFeedback | — | 210 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/S3ConfigItems.kt | 100 | CardGroupScope | — | 10 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/ShareSheet.kt | 142 | ShareSheet, ProviderSetting, decodeProviderSetting, ShareSheetState, rememberShareSheetState | ShareSheetTest.kt | 47 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/SwipeToDelete.kt | 71 | SwipeToDelete | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/TTSController.kt | 225 | TTSController, FastForwardButton, PlayPauseButton, SpeedButton | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/Tag.kt | 94 | TagType, Tag, TagPreview | — | 33 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/TagList.kt | 209 | TagsInput | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/TextArea.kt | 262 | TextArea, FullScreenTextEditor | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/UIAvatar.kt | 421 | TextAvatar, UIAvatar, ProceduralAvatar, vercelAvatarColors, hslToColor, PreviewUIAvatar | — | 10 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/UpdateCard.kt | 232 | UpdateCard | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/VideoPlayerDialog.kt | 131 | VideoPlayerDialog | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/permission/PermissionCards.kt | 137 | rememberLocalNetworkPermissionState, rememberNotificationPermissionState, LocalNetworkPermissionCard, NotificationPermissionCard, PermissionRequestCard | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/permission/PermissionManager.kt | 44 | PermissionManager | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/permission/PermissionRationaleDialog.kt | 239 | PermissionRationaleDialog, PermissionItem | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/permission/PermissionState.kt | 300 | PermissionState | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/permission/PermissionTypes.kt | 84 | PermissionInfo, PermissionStatus, PermissionResult, MultiplePermissionResult, PermissionCamera, PermissionRecordAudio… | — | 15 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/components/ui/permission/RememberPermissionState.kt | 157 | rememberPermissionState | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/context/LocalASRState.kt | 7 | LocalASRState | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/context/LocalSettings.kt | 8 | LocalSettings | — | 13 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/context/LocalTTSState.kt | 6 | LocalTTSState | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/context/LocalWorkspace.kt | 8 | LocalWorkspaceId | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/context/NavContext.kt | 56 | Navigator, NavigateOptionsBuilder, PopUpToBuilder, LocalNavController | — | 55 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/context/SharedElement.kt | 8 | LocalSharedTransitionScope | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/context/ToasterContext.kt | 6 | LocalToaster | — | 42 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/floating/ChatFloatingContent.kt | 526 | MorphSpring, FloatingChatUiState, ChatFloatingBubble, BubbleShadow, Modifier, BoxScope… | — | 219 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/floating/ChatFloatingWindows.kt | 304 | ChatFloatingWindows, buildFloatingChatUiState | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ASR.kt | 141 | rememberCustomAsrState, CustomAsrState, CustomAsrStateImpl | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/AvatarShape.kt | 29 | rememberAvatarShape | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ChatComposerInsetDelta.kt | 17 | ChatComposerInsetDelta | ChatComposerInsetDeltaTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ChatComposerInsets.kt | 18 | rememberChatComposerInsets | ChatComposerInsetsTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ChatInputState.kt | 237 | ChatInputState | ChatInputStateTest.kt | 7 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ChatQuote.kt | 6 | SourceLineBreak, formatChatQuote | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ColorMode.kt | 42 | rememberColorMode, rememberCurrentColorMode, rememberAmoledDarkMode, String | — | 637 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/Debounce.kt | 49 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ExportHooks.kt | 166 | ExporterState, ImporterState | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/HeroAnimation.kt | 45 | Modifier | — | 210 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/ImeAutoScroller.kt | 37 | imeScrollDelta, ImeLazyListAutoScroller | ImeAutoScrollerTest.kt | 0 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/Settings.kt | 16 | rememberUserSettingsState | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/SharedPreferences.kt | 132 | Context, rememberSharedPreferenceString, rememberSharedPreferenceBoolean, SharedPreferences | — | 145 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/TTS.kt | 177 | rememberCustomTtsState, CustomTtsState, CustomTtsStateImpl | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/UseAssistant.kt | 34 | rememberAssistantState, AssistantState | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/hooks/UseEditState.kt | 71 | EditState | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/modifier/Clickable.kt | 20 | Modifier | — | 210 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/modifier/Shimmer.kt | 121 | Modifier | — | 210 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/AssistantPage.kt | 513 | AssistantPage, AssistantTagsFilterRow, AssistantCreationSheet, AssistantItem | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/AssistantVM.kt | 92 | AssistantVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantBasicPage.kt | 531 | AssistantBasicPage, AssistantBasicContent | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantDetailPage.kt | 263 | AssistantDetailPage, AssistantHeader, HeaderChip | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantDetailUpdate.kt | 22 | mergeAssistantDetailUpdate | AssistantDetailUpdateTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantDetailVM.kt | 254 | AssistantDetailVM | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantExtensionsPage.kt | 183 | AssistantExtensionsPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantImporter.kt | 297 | AssistantImporter, SillyTavernImporter, TavernCardParser, CharaCardV2Parser, CharaCardV3Parser, TAVERN_PARSERS… | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantLocalToolPage.kt | 309 | AssistantLocalToolPage, AssistantLocalToolContent | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantMcpPage.kt | 93 | AssistantMcpPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantPromptPage.kt | 735 | AssistantPromptPage, AssistantPromptContent, AssistantRegexCard | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/AssistantRequestPage.kt | 100 | AssistantRequestPage, AssistantRequestContent | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/BackgroundPicker.kt | 212 | BackgroundPicker | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/HistoryMemoryTab.kt | 90 | HistoryCandidateDialog | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/MemoryReextractPicker.kt | 151 | MemoryReextractPicker, dateBoundary | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/MemoryReviewScreen.kt | 498 | CandidateTab, MemoryReviewScreen, TriFilter, CandidateRow, suggestionLabel, suggestionColor… | — | 9 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/MemorySettingsScreen.kt | 291 | MemoryStatusSwitches, MemoryAdvancedSettings, BudgetKind | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/MemoryTaskHistoryScreen.kt | 281 | MemoryTaskHistoryScreen, copyDiagnostic | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/MemoryUsageScreen.kt | 161 | MemoryUsageScreen, usageHeadline, localDateTime | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/PropertyEditor.kt | 244 | jsonLenient, COMMON_HEADER_NAMES, commonHeaderNames, CustomHeaders, CustomBodies | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/assistant/detail/SectionHeader.kt | 69 | SectionHeader, SectionAddButton | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/backup/BackupPage.kt | 1150 | IntervalOptions, RetentionOptions, RestoreSections, BackupTarget, BackupPage, StorageSheet… | — | 22 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/backup/BackupVM.kt | 414 | awaitLocalBackupItems, BackupVM, chatboxProviderAdditions, ChatboxRestoreResult | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/backup/components/BackupComponents.kt | 35 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/ui/pages/backup/components/BackupDialog.kt | 27 | BackupDialog | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/Background.kt | 51 | AssistantBackground | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatAdaptivePolicy.kt | 81 | ChatAdaptivePolicy | ChatAdaptivePolicyTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawer.kt | 1035 | ChatDrawerContent, DrawerActions, DrawerEntry, DrawerAction, FolderBar, ConversationSortButton… | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawerVM.kt | 185 | ChatDrawerVM | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatLayout.kt | 12 | CHAT_CONTENT_MAX_WIDTH | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatList.kt | 733 | ChatList, Modifier, ChatListNormal, ChatLoadingIndicator | — | 213 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatListOverlays.kt | 186 | ChatSuggestionsRow, BoxScope | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatListPreview.kt | 660 | PreviewRound, List, ChatListPreview, PreviewSearchBarHeight, PreviewSearchBar, PreviewRoundCard… | — | 432 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatListSwipe.kt | 119 | PreviewSwipeSpec, rememberPreviewSwipeProgress, Modifier | — | 211 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatMessageWindow.kt | 141 | ChatMessageWindowState | ChatMessageWindowTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatPage.kt | 939 | ChatPage, ChatPageContent, ChatFilesPickerSheet, TopBar, ChatPageMenu, branchIndexOf | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatPageUiState.kt | 22 | ChatPageUiState | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatScrollAnchor.kt | 239 | ChatScrollAnchorState, MessageNode, Modifier, LazyListLayoutInfo, chatAnchorLastNodeMinHeight | ChatScrollAnchorTest.kt | 231 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatSelection.kt | 109 | ChatSelectionState, rememberChatSelectionState, ChatSelectionToolbar | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatVM.kt | 460 | ChatVM | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ConversationExport.kt | 887 | ChatExportFormat, ChatExportAction, ChatExportSheet, ChatExportButton, exportFileName, Uri… | — | 51 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ConversationList.kt | 401 | ConversationListItem, ColumnScope, DateHeaderItem, PinnedHeader, ConversationItem | — | 12 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ConversationSystemPromptCard.kt | 103 | ConversationSystemPromptButton | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/MeshGradientBackground.kt | 180 | MeshGradientBackground, DrawScope | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/MeshGradientClock.kt | 32 | MeshGradientClock, meshGradientPhase | MeshGradientClockTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/TTSAutoPlay.kt | 43 | TTSAutoPlay | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/VoiceMode.kt | 166 | rememberVoiceModeStarter, createVoiceAsr | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/chat/VoiceSessionController.kt | 209 | VoicePhase, VoiceSessionState, VoiceSessionController | VoiceSessionControllerTest.kt | 6 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/debug/DebugPage.kt | 443 | DebugTab, DebugPage, MainPage, RecoveryPage, ColorsPage, ColorTokenItem… | — | 95 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/debug/DebugVM.kt | 255 | DebugVM, TOKEN_WORDS | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/ExtensionsPage.kt | 94 | ExtensionsPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/PromptPage.kt | 1223 | PromptTab, PromptPage, ModeInjectionTab, ModeInjectionCard, ModeInjectionEditSheet, InjectionPositionSelector… | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/PromptVM.kt | 22 | PromptVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/QuickMessagesPage.kt | 250 | QuickMessagesPage, QuickMessageCard, EditQuickMessageDialog | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/QuickMessagesVM.kt | 59 | QuickMessagesVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/skills/SkillDetailPage.kt | 434 | SkillDetailPage, FileTree, TreeIndent, FileItem, DirItem, EditFileDialog… | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/skills/SkillDetailVM.kt | 122 | SkillFile, SkillFileNode, SkillDetailVM | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/skills/SkillsPage.kt | 603 | SkillsPage, invalidSkillReasonText, SkillValidationError, InvalidSkillDirsGroup, SkillCard, SkillImportSheet… | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/skills/SkillsVM.kt | 374 | SkillsVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/SshTerminalTransport.kt | 100 | SshTerminalTransport | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceDetailPage.kt | 1224 | WorkspaceDetailTab, WorkspaceDetailPage, WorkspaceBasicPage, SshConnectionCard, ShellStatusBadge, WorkspaceToolApprovalCard… | — | 651 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceDetailVM.kt | 433 | WorkspaceDetailVM, WorkspaceDetailState, WorkspaceTerminalState, WorkspaceTerminalEntry | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceFileEditorPage.kt | 206 | WorkspaceFileEditorPage, WorkspaceWebPreview | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceFileType.kt | 34 | WorkspaceFileType, IMAGE_EXTENSIONS, TEXT_EXTENSIONS, WorkspaceFileEntry | — | 15 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspacePage.kt | 284 | WorkspacePage, WorkspaceItem, EditWorkspaceDialog | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceSshEditorPage.kt | 617 | WorkspaceSshEditorPage, rememberPrivateKeyPicker, JumpHostSection, CardGroupScope, SecretTextField, ProbeSection… | — | 40 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceSshEditorVM.kt | 323 | WorkspaceSshEditorVM, WorkspaceSshEditorState, JumpHostForm, SshEditorError, PendingHostKey | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceStorageMountCard.kt | 310 | WorkspaceStorageMountCard, StorageMountDialog, Uri, Context | — | 181 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceTerminalPage.kt | 431 | WorkspaceTerminalPage, WorkspaceTerminalContent, WorkspaceTerminalTabContent, TerminalExtraKeysBar, TerminalExtraKey, TerminalSession | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceTerminalSession.kt | 265 | createWorkspaceTerminalSession, WorkspaceTerminalLaunch, WorkspaceTerminalSessionClient, WorkspaceTerminalViewClient, URL_REGEX, URL_TRAILING_TRIM… | — | 140 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceTerminalSessionManager.kt | 302 | WorkspaceTerminalSessionManager, WorkspaceTerminalTabsState, WorkspaceTerminalTab, WorkspaceTerminalReadiness | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/extensions/workspace/WorkspaceVM.kt | 44 | WorkspaceVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/favorite/FavoritePage.kt | 180 | FavoritePage, SwipeableFavoriteCard, FavoriteCard | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/favorite/FavoriteVM.kt | 58 | NodeFavoriteListItem, FavoriteVM | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/history/HistoryPage.kt | 341 | HistoryPage, HistorySelectionBar, ConversationItem | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/history/HistoryVM.kt | 58 | HistoryVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/imggen/ImgGenPage.kt | 896 | ImageGenPage, CancelDialog, BottomBar, ImageGenScreen, InputBar, ReferenceImagesRow… | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/imggen/ImgGenVM.kt | 392 | GeneratedImage, GenMediaEntity, String, ImgGenVM | — | 640 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/log/LogPage.kt | 475 | LogPage, UnifiedLogList, RequestLoggingSwitchCard, RequestLogCard, RequestLogDetail, DetailSection… | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/GallerySaveTransaction.kt | 51 | reserveLegacyGalleryFile | GallerySaveTransactionTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaComposerState.kt | 74 | SketchRequest, MediaComposerState, MediaComposerActions | MediaComposerStateTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationCommon.kt | 360 | ImageRole, MediaCreationStatus, MediaCreationParams, MediaCreationPresets, MediaGenerationProviderSetting, IMAGE_COUNTS… | — | 60 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationComposer.kt | 400 | MediaCreationComposer, MediaCreationComposerContent | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationComposerControls.kt | 972 | EditingBar, MediaGenerationCapabilities, MediaGenerationModel, ModelButton, ComposerChip, GenerateButton… | — | 39 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationPage.kt | 533 | MediaCreationPage, MediaCreationTimeline, mediaCreationHeroKey, LazyPagingItems, TimelineEmpty, MediaCreationSelectionBar… | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationRecordItem.kt | 787 | MediaPreview, MediaCreationRecordItem, SelectionMark, RecordInput, InputThumbnail, RecordProgress… | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationSessionsPage.kt | 307 | MediaCreationSessionsPage, EmptySessionsState, SessionItemShape, SessionLeadingSize, sessionShapes, SessionItem | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationSessionsVM.kt | 37 | MediaCreationSessionsVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaCreationVM.kt | 632 | MediaCreationModelSelection, MediaCreationRecentOutput, MediaCreationSubmitted, MediaCreationEvent, MediaCreationVM, List | — | 351 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaDiagnostics.kt | 11 | reportMediaFailure | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaDraftController.kt | 74 | MediaDraftController | MediaDraftControllerTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/mediacreation/MediaProgressElapsed.kt | 23 | mediaProgressElapsedSeconds, mediaProgressElapsedTicker | MediaProgressElapsedTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/memory/MemoryAssistantSelection.kt | 79 | Navigator, Settings, Flow | MemoryAssistantSelectionTest.kt | 156 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/memory/MemoryAssistantSelector.kt | 91 | MemoryAssistantSelector, MemoryAssistantUnavailable | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/memory/MemoryCenterPage.kt | 1288 | CenterSection, MemoryGroup, MemoryCenterPage, CenterSectionBack, MemoryCenterHome, SectionTitle… | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/memory/MemoryCenterVM.kt | 317 | MemoryCenterVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/memory/MemoryConsolidationText.kt | 23 | MemoryConsolidationRun, memoryFileTitle | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/memory/MemoryFilePage.kt | 562 | MemoryFilePage, MemoryFileDetail, MemoryFileEditor, List | — | 343 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/memory/MemoryFileVM.kt | 110 | MemoryFileState, MemoryFileVM | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartCard.kt | 43 | QuickStartCard | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartComponents.kt | 188 | StepState, QuickStartHeroCard, StepBadge, StepStatusLabel, StatusPill, CardGroupScope | — | 16 | 4 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartDeepSeekTab.kt | 177 | QuickStartDeepSeekTab | — | 1 | 2 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartGeneralTab.kt | 242 | QuickStartGeneralTab, StepActionButton, CurrentServiceRow, currentSearchServiceName, currentTTSName | — | 1 | 2 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartPage.kt | 86 | QuickStartTab, QuickStartPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/quickstart/QuickStartVM.kt | 71 | QuickStartVM | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/search/LatestMessageSearch.kt | 42 | LatestMessageSearch | LatestMessageSearchTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/search/SearchPage.kt | 360 | SearchPage, SortMenuButton, SearchResultItem | — | 21 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/search/SearchVM.kt | 129 | MessageSearchScope, SearchVM | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/FileCatalogIndex.kt | 165 | FileCatalogIndex | FileCatalogIndexTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/FileManagerFilters.kt | 129 | FileManagerSort, FileCatalogFilters, FileCatalogSelection, filterManagedFiles, fileComparator, cleanupManagedFiles… | FileManagerFiltersTest.kt | 13 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/FileManagerState.kt | 128 | FileDeletionSummary, FileManagerState | FileManagerStateTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/ManagedFileExportContract.kt | 22 | ManagedFileExportRequest, ManagedFileExportContract | ManagedFileExportContractTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/RuntimeCatalogBridge.kt | 17 | RuntimeAttachmentReferences | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingAboutPage.kt | 559 | SettingAboutPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingDeveloperPage.kt | 235 | SettingDeveloperPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingFilesContent.kt | 355 | SettingFilesContent, reportFileDeletionFailure | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingFilesPage.kt | 603 | SettingFilesPage, FileManagerFilters, ownerFilterLabel, avatarOwnerLabel, catalogOwnerLabel, fileTypeLabel… | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingMcpDetailPage.kt | 785 | McpDetailTab, SettingMcpDetailPage, McpBasicSettingsTab, McpCommonOptionsConfigure, McpToolsConfigure, McpToolCard… | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingMcpPage.kt | 473 | SettingMcpPage, McpServerItem, parseMcpServersFromJson, McpImportModal | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingMediaPage.kt | 431 | MediaTab, SettingMediaPage, MediaProviderList, MediaProviderItem, AddMediaProviderButton, MediaUploadS3Tab | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingMediaProviderDetailPage.kt | 233 | MediaProviderDetailTab, SettingMediaProviderDetailPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingModelPage.kt | 309 | ModelSettingTab, SettingModelPage, ModelSettingsPage, CardGroupScope | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingModelPromptPage.kt | 246 | PromptSettingsPage, PromptSlot, Whitespace, CardGroupScope, PromptEditSheet | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPage.kt | 376 | SettingPage, ColorMode, ProviderConfigWarningCard | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesGeneralPage.kt | 308 | SettingPreferencesGeneralPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesNetworkPage.kt | 390 | SettingPreferencesNetworkPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesNotificationPage.kt | 309 | UPDATE_PAUSE_DAY_OPTIONS, SettingPreferencesNotificationPage, isIgnoringBatteryOptimizations, batteryOptimizationSettingsActions, openBatteryOptimizationSettings | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesPage.kt | 96 | SettingPreferencesPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesThemePage.kt | 85 | SettingPreferencesThemePage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt | 477 | SettingPreferencesUIPage, CustomFontMimeTypesUI, CustomFontExtensionsUI, ImportedChatFontUI, ChatFontFamily, importCustomChatFontInternal… | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingProviderDetailPage.kt | 1668 | ProviderDetailTab, ModelFormTab, SettingProviderDetailPage, SettingProviderConfigPage, SettingProviderModelPage, SettingProviderAdvancedPage… | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingProviderPage.kt | 624 | SettingProviderPage, ImportProviderButton, handleScannedQRCode, handleImageQRCode, AddButton, ProviderSetting… | — | 45 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingSearchDetailPage.kt | 1073 | SettingSearchDetailPage, SearchServiceOptionsEditor, SearchTestSection, TavilyOptions, ExaOptions, ZhipuOptions… | — | 37 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingSearchPage.kt | 388 | SettingSearchPage, AddProviderDialog, SearchProviderCard, SearchAbilityTagLine, CommonOptions | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingSpeechPage.kt | 586 | SpeechTab, SettingSpeechPage, TTSProviderList, ASRProviderList, AddTTSProviderButton, AddASRProviderButton… | — | 26 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingTelemetryStatsPage.kt | 571 | TelemetryStats, SettingTelemetryStatsPage, StatusCard, OverviewCard, Metric, DistributionCard… | — | 14 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingThemePage.kt | 743 | themeJson, SettingThemePage, CustomThemeItem, CustomThemeEditSheet, ImportThemeDialog, ColorPickerRow… | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingVM.kt | 36 | SettingVM | — | 20 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingWebPage.kt | 374 | SettingWebPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingsDiagnostics.kt | 12 | reportSettingsFailure | SettingsDiagnosticsTest.kt | 13 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/StorageAreas.kt | 40 | storageAreaFiles, filterAvatarFiles | StorageAreasTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ASRProviderConfigure.kt | 604 | ASRProviderSetting, ASRProviderConfigure, CardGroupScope, DEEPSEEK_ASR_SAMPLE_RATES | — | 24 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/MediaGenerationProviderConfigure.kt | 193 | MediaGenerationProviderSetting, MediaKind, ConfigureColumn, MediaGenerationProviderBasicConfigure, MediaGenerationProviderModelsConfigure | — | 43 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ModelCapabilitySelection.kt | 69 | ModelDraftOverride, Model, ProviderSetting | ModelCapabilitySelectionTest.kt | 94 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ModelPricingSettings.kt | 139 | ModelPricingSettings, PricingBody, PriceField, Double | — | 30 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/PresetThemeButton.kt | 164 | PresetThemeButton, PresetThemeButtonGroup, PresetThemeButtonPreview | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConfigure.kt | 667 | ProviderConfigure, ProviderSetting, resetBaseUrlButton, String, OFFICIAL_PROVIDER_HOSTS, CardGroupScope… | — | 688 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConnectionFailure.kt | 59 | ConnectionFailureKind, ConnectionFailure, EmptyConnectionProbeReply, classifyConnectionFailure, LEGACY_STATUS, MODEL_FAILURE… | ProviderConnectionFailureTest.kt | 3 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConnectionTester.kt | 363 | ProviderConnectionTestDialog, TestResultItem, ConnectionFailureKind | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderSheets.kt | 150 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/QuotaQueryOption.kt | 232 | SettingProviderQuotaQuery, List, ProviderSetting, isQuotaUrlValid | — | 387 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/TTSProviderConfigure.kt | 1379 | TTSProviderConfigure, CardGroupScope | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/share/handler/ShareHandlerPage.kt | 111 | ShareHandlerPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/share/handler/ShareHandlerVM.kt | 22 | ShareHandlerVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/stats/StatsPage.kt | 923 | StatsPage, HeatmapCard, ChatHeatmap, HeatmapCell, StatsGrid, UsageHeader… | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/stats/StatsVM.kt | 226 | AppStats, UsageRange, UsagePoint, ModelUsageItem, CurrencyCost, UsageStats… | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/translator/TranslationHistory.kt | 124 | TranslationHistoryHeader, TranslationHistoryItem | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/translator/TranslatorPage.kt | 476 | TranslatorPage, TranslatorViewport, adaptiveTextStyle, ModelMissingTip, InputCard, ResultCard… | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/translator/TranslatorVM.kt | 153 | TranslatorVM | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/pages/webview/WebViewPage.kt | 221 | WebViewPage | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/ChatFont.kt | 61 | LocalChatFontFamily, ChatFontProvider, rememberChatFontFamily, DisplaySetting, loadCustomFontFamily, resolveFilesDirFile | — | 11 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/CodeColor.kt | 42 | AtomOneDarkPalette, AtomOneLightPalette | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/Color.kt | 197 | ExtendColors, lightExtendColors, darkExtendColors, CustomColors | — | 56 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/Contrast.kt | 92 | Contrast | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/CustomTheme.kt | 69 | CustomTheme | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/GoogleSans.kt | 883 | ExtendedFontVariation, GoogleSansFlex | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/PresetTheme.kt | 49 | PresetTheme, PresetThemes, findPresetTheme, findThemeById | — | 12 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/Theme.kt | 142 | ExtendLightColors, ExtendDarkColors, LocalExtendColors, LocalDarkMode, AMOLED_DARK_BACKGROUND, ColorMode… | — | 192 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/Type.kt | 86 | base, Typography, JetbrainsMono | — | 39 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/presets/AutumnTheme.kt | 168 | AutumnThemePreset, primaryLight, onPrimaryLight, primaryContainerLight, onPrimaryContainerLight, secondaryLight… | — | 433 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/presets/BlackTheme.kt | 168 | BlackThemePreset, primaryLight, onPrimaryLight, primaryContainerLight, onPrimaryContainerLight, secondaryLight… | — | 433 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/presets/ClaudeTheme.kt | 172 | ClaudeThemePreset, primaryLight, onPrimaryLight, primaryContainerLight, onPrimaryContainerLight, secondaryLight… | — | 433 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/presets/MinimalTheme.kt | 172 | MinimalThemePreset, primaryLight, onPrimaryLight, primaryContainerLight, onPrimaryContainerLight, secondaryLight… | — | 433 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/presets/OceanTheme.kt | 168 | OceanThemePreset, primaryLight, onPrimaryLight, primaryContainerLight, onPrimaryContainerLight, secondaryLight… | — | 433 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/presets/SakuraTheme.kt | 169 | SakuraThemePreset, primaryLight, onPrimaryLight, primaryContainerLight, onPrimaryContainerLight, secondaryLight… | — | 433 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/ui/theme/presets/SpringTheme.kt | 168 | SpringThemePreset, primaryLight, onPrimaryLight, primaryContainerLight, onPrimaryContainerLight, secondaryLight… | — | 433 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/AIIconMatcher.kt | 147 | iconCache, cachedAIIconCount, computeAIIconByName, PATTERN_RIKKAHUB, PATTERN_OPENAI, PATTERN_GEMINI… | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/CacheUtil.kt | 89 | SimpleCache | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/CancellableHttpCall.kt | 23 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/utils/ChatUtil.kt | 65 | navigateToChatPage, Context, ALLOWED_MIME_TYPES, ALLOWED_FILE_EXTENSIONS, isAllowedFileType | ChatUtilTest.kt | 142 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/ClipboardUtil.kt | 11 | ClipData | — | 12 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/CollectionUtils.kt | 14 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/utils/ComposeExt.kt | 60 | PaddingValues, Modifier, Color, Dp, TextUnit, TextFieldState | — | 386 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/ContextUtil.kt | 232 | Context, ImageExportResult, writeImageExport | — | 136 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/CrashHandler.kt | 50 | CrashHandler | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/DatabaseUtil.kt | 31 | DatabaseUtil | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/DeveloperOptions.kt | 32 | DeveloperOptions | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/Diagnostics.kt | 285 | Diagnostics, canUploadManually, shouldAutoUpload | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/DiffUtils.kt | 25 | generateUnifiedDiff | DiffUtilsTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/EmojiUtils.kt | 149 | EmojiUtils, EmojiData, EmojiCategory, EmojiSubCategory, Emoji | — | 9 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/ImageExportIo.kt | 22 | copyImageExport | ImageExportIoTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/ImageUtils.kt | 255 | ImageUtils | — | 4 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/Json.kt | 23 | JsonInstant, JsonInstantPretty, JsonElement | JsonTest.kt | 81 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/MarkdownUtils.kt | 81 | String, StringBuilder | MarkdownUtilsTest.kt | 660 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/NotificationAvatar.kt | 75 | NotificationAvatar | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/NotificationUtil.kt | 150 | NotificationConfig, NotificationUtil, Context | — | 134 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/PngTextChunkReader.kt | 140 | PngTextChunkReader | PngTextChunkReaderTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/SecretCipher.kt | 54 | SecretCipher | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/SoundEffectPlayer.kt | 61 | SoundEffectPlayer | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/StringUtils.kt | 163 | guessMimeTypeFromFileName, String, Number, Long, Int, Float… | StringUtilsTest.kt | 1253 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/TimeUtil.kt | 92 | Instant, LocalDateTime, LocalDate, isMonthFirstLocale | — | 71 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/UiState.kt | 29 | UiState | — | 8 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateChecker.kt | 859 | UpdateCheckResult, ReleaseAsset, GitHubRelease, ReleaseNote, MirrorManifest, UpdateDownload… | — | 21 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateDownload.kt | 51 | UpdateDownloadState, formatByteSize | — | 6 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateDownloadEngine.kt | 421 | UpdateRestartException, UpdateSourceFailure, UpdateSourcesException, UpdateStage, isNetworkOnMainThreadError, describeDownloadError… | UpdateDownloadEngineTest.kt | 5 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateDownloadService.kt | 349 | UpdateDownloadService | — | 5 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateInstaller.kt | 178 | InstallPermissionRequiredException, UpdateCancelledException, UpdateSource, UpdateInstaller | — | 10 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateNotes.kt | 141 | NoteSection, UpdateNotes | UpdateNotesTest.kt | 3 | 1 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateNotificationReceiver.kt | 42 | UpdateNotificationReceiver | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateParsing.kt | 113 | UpdateParsing | UpdateParsingTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/UpdateTransferPolicy.kt | 41 | ContentRange, UpdateTransferPolicy | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/utils/Version.kt | 95 | ParsedVersion, String, Version | VersionTest.kt | 641 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/utils/VersionOrder.kt | 42 | compareVersionNames, sortVersionsByVersion, VERSION_TOKEN, versionTokens | VersionOrderTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/web/AssetResponse.kt | 18 | — | AssetResponseTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| app/src/main/java/me/rerere/rikkahub/web/Exceptions.kt | 13 | ApiException, BadRequestException, NotFoundException, UnauthorizedException, ConflictException | — | 17 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/NsdServiceRegistrar.kt | 149 | RegisteredServiceInfo, NsdServiceRegistrar | — | 1 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/UserFileResponse.kt | 45 | UserFileResponse, SCRIPTABLE_CONTENT_TYPES, userFileResponse | UserFileResponseTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/web/WebApiModule.kt | 290 | authAttemptLimiter, Application, createWebJwt, verifyWebJwt, extractBearerToken, extractAccessToken… | — | 21 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/WebJwt.kt | 111 | WebJwt | WebJwtTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/web/WebPathSafety.kt | 46 | WEB_READABLE_FOLDERS, isTraversalSafeRelativePath, isWebReadableFile | WebPathSafetyTest.kt | 2 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/web/WebServerManager.kt | 161 | WebServerState, WebServerManager | — | 3 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/WebSettingsSanitizer.kt | 92 | WebSettingsSanitizer | WebSettingsSanitizerTest.kt | 1 | 0 | 有同名/匹配测试 |
| app/src/main/java/me/rerere/rikkahub/web/dto/WebDto.kt | 384 | SendMessageRequest, RegenerateRequest, ToolApprovalRequest, EditMessageRequest, ForkConversationRequest, SelectMessageNodeRequest… | — | 173 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/AIIconRoutes.kt | 73 | Route, resolveContentType, buildFallbackSvg | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/ConversationDiff.kt | 53 | NodeDiff, ConversationDto | — | 2 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/ConversationRoutes.kt | 504 | Route, ConversationStreamPayload, ConversationInjectionIds, validateConversationInjectionIds, ConversationRepository | — | 23 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/EventsRoutes.kt | 123 | Route, EventPayload | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/FilesRoutes.kt | 271 | Route, readPartBytes, sanitizeDisplayName, ManagedFileEntity, ApplicationCall | — | 19 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/FolderRoutes.kt | 76 | Route | — | 7 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/RouteUtils.kt | 10 | String | — | 633 | 0 | 无测试，被其他代码引用 |
| app/src/main/java/me/rerere/rikkahub/web/routes/SettingsRoutes.kt | 205 | Route, parseBuiltInTool | — | 7 | 0 | 无测试，被其他代码引用 |
| build-logic/src/main/kotlin/AndroidLibraryComposeConventionPlugin.kt | 17 | AndroidLibraryComposeConventionPlugin | — | 1 | 0 | 无测试，被其他代码引用 |
| build-logic/src/main/kotlin/AndroidLibraryConventionPlugin.kt | 32 | AndroidLibraryConventionPlugin | — | 1 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/android/ContextUtil.kt | 13 | Context | — | 134 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/android/Logging.kt | 90 | LogEntry, Logging | — | 9 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/cache/CacheEntry.kt | 56 | CacheEntry | — | 4 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/cache/CacheStore.kt | 11 | CacheStore | — | 2 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/cache/FileIO.kt | 35 | ensureParentDir, atomicWrite | — | 2 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/cache/LruCache.kt | 113 | LruCache, now | — | 84 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/cache/SingleFileCacheStore.kt | 73 | SingleFileCacheStore | — | 1 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/http/AcceptLang.kt | 138 | AcceptLanguageBuilder, main | — | 16 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/http/Json.kt | 19 | JsonElement, JsonObject | JsonTest.kt | 137 | 0 | 有同名/匹配测试 |
| common/src/main/java/me/rerere/common/http/JsonExpression.kt | 403 | ParseResult, parseExpression, isJsonExprValid, evaluateJsonExpr, TokenType, Token… | — | 115 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/http/Request.kt | 28 | Call | — | 13 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/http/SSE.kt | 101 | SseEvent, OkHttpClient | — | 82 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/http/sse/RealEventSource.kt | 197 | Call, RealEventSource, Response, UnreadableResponseBody | RealEventSourceTest.kt | 44 | 0 | 有同名/匹配测试 |
| common/src/main/java/me/rerere/common/http/sse/ServerSentEventReader.kt | 184 | ServerSentEventReader | — | 1 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/js/QuickJSFetch.kt | 119 | json, HttpResponseDto, QuickJs | — | 210 | 0 | 无测试，被其他代码引用 |
| common/src/main/java/me/rerere/common/util/ExceptionDiagnostics.kt | 56 | formatExceptionForLog, codeIdentifier, OPERATION, CODE_IDENTIFIER | ExceptionDiagnosticsTest.kt | 74 | 0 | 有同名/匹配测试 |
| document/src/main/java/me/rerere/document/DocumentLimits.kt | 49 | DocumentLimits, LimitedInputStream | — | 5 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/DocxParser.kt | 361 | ListInfo, ParagraphProperties, DocxParser | — | 3 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/EpubParser.kt | 311 | EpubLimits, EpubBudget, EpubText, ManifestItem, EpubParser | EpubParserTest.kt | 2 | 0 | 有同名/匹配测试 |
| document/src/main/java/me/rerere/document/PdfParser.kt | 27 | PdfParser | PdfParserTest.kt | 1 | 0 | 有同名/匹配测试 |
| document/src/main/java/me/rerere/document/PptxParser.kt | 459 | SlideContent, PptxParser | — | 2 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/CffFont.kt | 233 | CffFont | — | 1 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/CidToUnicode.kt | 80 | CidToUnicode | — | 1 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfCMap.kt | 357 | PdfCMap | — | 1 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfEncodings.kt | 213 | PdfEncodings | — | 3 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfFile.kt | 439 | PdfFile | — | 4 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfFilters.kt | 260 | PdfFilters | — | 2 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfFont.kt | 375 | Glyph, PdfFont, FallbackFont, GbkSimpleFont, SimpleFont, Type0Font… | — | 634 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfLexer.kt | 443 | PdfLexer | — | 4 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfObjects.kt | 51 | PdfObject, PdfNull, PdfBoolean, PdfNumber, PdfString, PdfName… | — | 53 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfSecurity.kt | 241 | PdfSecurity | — | 1 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/PdfTextExtractor.kt | 835 | PdfTextExtractor, Rect, Matrix, interface, LineBuilder | — | 106 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/StandardFontMetrics.kt | 65 | StandardFontMetrics | — | 1 | 0 | 无测试，被其他代码引用 |
| document/src/main/java/me/rerere/document/pdf/TrueTypeCmap.kt | 153 | TrueTypeCmap | — | 1 | 0 | 无测试，被其他代码引用 |
| material3/src/main/java/me/rerere/material3/DynamicSchemeExt.kt | 114 | DynamicScheme | — | 1 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/model/MediaGenerationInput.kt | 75 | MediaGenerationInput, ImageRole | — | 26 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/model/MediaGenerationModel.kt | 22 | MediaKind, MediaGenerationModel | — | 40 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/model/MediaGenerationRequest.kt | 40 | MediaGenerationRequest | — | 18 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/model/MediaGenerationTask.kt | 72 | MediaGenerationTask, MediaGenerationStatus, MediaGenerationOutput, MediaGenerationError, MediaGenerationUsage | — | 52 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/MediaGenerationCapabilities.kt | 217 | MediaGenerationParameter, MediaGenerationCapabilities, MediaGenerationProviderSetting, REFERENCE_ONLY, ALL_IMAGE_ROLES, OPENAI_IMAGE… | MediaGenerationCapabilitiesTest.kt | 34 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/MediaGenerationManager.kt | 120 | MediaGenerationManager | — | 3 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/MediaGenerationProvider.kt | 34 | MediaGenerationProvider | — | 7 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/MediaGenerationProviderSetting.kt | 266 | MediaGenerationProviderSetting | MediaGenerationProviderSettingTest.kt | 26 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/ProviderHttp.kt | 79 | mediaGenerationJson, jsonMediaType, bearerRequest, OkHttpClient, Request, JsonObject… | — | 245 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/ProviderImages.kt | 46 | imageMimeType, String, MediaGenerationInput, REMOTE_PREFIXES, LOCAL_IMAGE_MIME_TYPES | — | 650 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/aliyun/AliyunImageGeneration.kt | 141 | AliyunImageGeneration | — | 1 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/aliyun/AliyunMediaGenerationProvider.kt | 54 | AliyunMediaGenerationProvider, MediaGenerationProviderSetting | AliyunMediaGenerationProviderTest.kt | 29 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/aliyun/AliyunVideoGeneration.kt | 177 | AliyunVideoGeneration | — | 1 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/apimart/ApiMartImageGeneration.kt | 82 | ApiMartImageGeneration, PIXEL_SIZE | — | 3 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/apimart/ApiMartMediaGenerationProvider.kt | 123 | ApiMartMediaGenerationProvider, MediaGenerationProviderSetting | ApiMartMediaGenerationProviderTest.kt | 29 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/apimart/ApiMartVideoGeneration.kt | 90 | ApiMartVideoGeneration | — | 1 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/minimax/MiniMaxMediaGenerationProvider.kt | 189 | MiniMaxMediaGenerationProvider | MiniMaxMediaGenerationProviderTest.kt | 1 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/openai/OpenAIMediaGenerationProvider.kt | 172 | OpenAIMediaGenerationProvider | OpenAIMediaGenerationProviderTest.kt | 1 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/openrouter/OpenRouterImageGeneration.kt | 112 | OpenRouterImageGeneration | — | 1 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/openrouter/OpenRouterMediaGenerationProvider.kt | 72 | OpenRouterMediaGenerationProvider, MediaGenerationProviderSetting, JsonObjectBuilder, imageUrlPart, PIXEL_SIZE | OpenRouterMediaGenerationProviderTest.kt | 36 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/openrouter/OpenRouterVideoGeneration.kt | 155 | OpenRouterVideoGeneration | — | 1 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/volcengine/VolcengineImageGeneration.kt | 130 | VolcengineImageGeneration | — | 1 | 0 | 无测试，被其他代码引用 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/volcengine/VolcengineMediaGenerationProvider.kt | 46 | VolcengineMediaGenerationProvider | VolcengineMediaGenerationProviderTest.kt | 3 | 0 | 有同名/匹配测试 |
| mediagen/src/main/java/me/rerere/mediagen/provider/providers/volcengine/VolcengineVideoGeneration.kt | 170 | VolcengineVideoGeneration | — | 1 | 0 | 无测试，被其他代码引用 |
| oauth/src/main/java/me/rerere/oauth/OAuthAuthorizationLauncher.kt | 21 | interface, CustomTabsOAuthAuthorizationLauncher | — | 94 | 0 | 无测试，被其他代码引用 |
| oauth/src/main/java/me/rerere/oauth/OAuthCallbackForegroundService.kt | 187 | OAuthCallbackForegroundService | — | 2 | 0 | 无测试，被其他代码引用 |
| oauth/src/main/java/me/rerere/oauth/OAuthHttpClient.kt | 330 | OAuthHttpClient | OAuthHttpClientTest.kt | 6 | 0 | 有同名/匹配测试 |
| oauth/src/main/java/me/rerere/oauth/OAuthLoopbackCallbackServer.kt | 453 | OAuthCallback, OAuthLoopbackCallbackServer, OAuthLoopbackCallbackSession | OAuthLoopbackCallbackServerTest.kt | 3 | 0 | 有同名/匹配测试 |
| search/src/main/java/me/rerere/search/BingSearchService.kt | 94 | BingSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/BochaSearchService.kt | 188 | BochaSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/BraveSearchService.kt | 122 | BraveSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/CustomJsSearchService.kt | 108 | CustomJsSearchService | CustomJsSearchServiceTest.kt | 1 | 0 | 有同名/匹配测试 |
| search/src/main/java/me/rerere/search/DeepSeekSearchService.kt | 195 | DeepSeekSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/DoubaoSearchService.kt | 205 | DoubaoSearchService | DoubaoSearchServiceTest.kt | 1 | 0 | 有同名/匹配测试 |
| search/src/main/java/me/rerere/search/ExaSearchService.kt | 364 | ExaSearchService | ExaSearchServiceTest.kt | 1 | 0 | 有同名/匹配测试 |
| search/src/main/java/me/rerere/search/FirecrawlSearchService.kt | 251 | FirecrawlSearchService, FirecrawlSearchResultWebItem, FirecrawlSearchResultNewsItem, FirecrawlSearchResultData | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/GrokSearchService.kt | 179 | GrokSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/JinaSearchService.kt | 193 | JinaSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/LinkUpService.kt | 176 | LinkUpService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/MetasoSearchService.kt | 153 | MetasoSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/OllamaSearchService.kt | 160 | OllamaSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/PerplexitySearchService.kt | 145 | PerplexitySearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/RikkaHubSearchService.kt | 112 | RikkaHubSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/SearXNGService.kt | 144 | SearXNGService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/SearchService.kt | 432 | SearchService, SearchCommonOptions, SearchResult, ScrapedResult, ScrapedResultUrl, ScrapedResultMetadata… | — | 171 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/SerperSearchService.kt | 138 | SerperSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/TavilySearchService.kt | 203 | TavilySearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/TinyfishSearchService.kt | 205 | TinyfishSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| search/src/main/java/me/rerere/search/ZhipuSearchService.kt | 133 | ZhipuSearchService | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/ASRController.kt | 12 | ASRController | — | 9 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/ASRProviderSetting.kt | 214 | ASRProviderSetting | — | 13 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/ASRState.kt | 21 | ASRStatus, ASRState | — | 18 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/ASRVoiceTurn.kt | 21 | ASRVoiceTurn | ASRVoiceTurnTest.kt | 2 | 0 | 有同名/匹配测试 |
| speech/src/main/java/me/rerere/asr/AudioAmplitude.kt | 32 | calculateRmsAmplitude, List | — | 348 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/Wav.kt | 50 | pcm16ToWav, ByteArrayOutputStream | — | 26 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/providers/DashScopeASRController.kt | 404 | DashScopeASRController, sessionFinishEvent, ASRProviderSetting | — | 15 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/providers/DeepSeekASRController.kt | 278 | WAV_MEDIA_TYPE, DeepSeekASRController | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/providers/MiMoASRController.kt | 311 | MiMoASRController | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/providers/OpenAIRealtimeASRController.kt | 412 | PendingTranscription, OpenAIRealtimeASRController, ASRProviderSetting | — | 15 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/providers/StepASRController.kt | 458 | StepASRController | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/providers/StepAsrRequests.kt | 63 | StepAsrRequests | StepAsrRequestsTest.kt | 3 | 0 | 有同名/匹配测试 |
| speech/src/main/java/me/rerere/asr/providers/VolcengineASRController.kt | 279 | VolcengineASRController | — | 2 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/asr/providers/VolcengineASRProtocol.kt | 102 | VolcengineASRProtocol | VolcengineASRProtocolTest.kt | 1 | 0 | 有同名/匹配测试 |
| speech/src/main/java/me/rerere/tts/controller/AudioPlayer.kt | 194 | AudioPlayer | — | 2 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/controller/SynthesisCache.kt | 47 | SynthesisCache | SynthesisCacheTest.kt | 1 | 0 | 有同名/匹配测试 |
| speech/src/main/java/me/rerere/tts/controller/TextChunker.kt | 45 | TextChunker, TtsChunk | — | 4 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/controller/TtsController.kt | 348 | TtsController, Exception | — | 153 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/controller/TtsSynthesizer.kt | 45 | TtsSynthesizer | — | 2 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/model/PlaybackState.kt | 25 | PlaybackStatus, PlaybackState | — | 7 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/model/TTSRequest.kt | 18 | TTSRequest, AudioFormat | — | 38 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/model/TTSResponse.kt | 70 | TTSResponse, AudioChunk | — | 21 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/CancellableSpeechCall.kt | 27 | — | CancellableSpeechCallTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| speech/src/main/java/me/rerere/tts/provider/TTSManager.kt | 78 | TTSManager | — | 6 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/TTSProvider.kt | 28 | TTSProvider | — | 13 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/TTSProviderException.kt | 13 | TTSProviderException | — | 13 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/TTSProviderSetting.kt | 340 | TTSProviderSetting | — | 25 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/DeepSeekTTSProvider.kt | 88 | JSON_MEDIA_TYPE, DeepSeekTTSProvider | — | 7 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/ElevenLabsTTSProvider.kt | 76 | ElevenLabsTTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/FishAudioTTSProvider.kt | 92 | FishAudioTTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/GeminiTTSProvider.kt | 138 | GeminiTTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/GroqTTSProvider.kt | 75 | GroqTTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/MiMoTTSProvider.kt | 188 | JSON_MEDIA_TYPE, mimoJson, MiMoChunk, MiMoChoice, MiMoDelta, MiMoAudio… | MiMoTTSProviderTest.kt | 7 | 0 | 有同名/匹配测试 |
| speech/src/main/java/me/rerere/tts/provider/providers/MiniMaxTTSProvider.kt | 160 | MiniMaxResponseData, MiniMaxResponse, MiniMaxTTSProvider, hexStringToBytes | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/OpenAITTSProvider.kt | 76 | OpenAITTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/QwenTTSProvider.kt | 138 | QwenTTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/StepTTSProvider.kt | 120 | JSON_MEDIA_TYPE, StepTTSProvider | — | 7 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/SystemTTSProvider.kt | 129 | SystemTTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| speech/src/main/java/me/rerere/tts/provider/providers/VolcengineTTSProvider.kt | 120 | volcengineJson, VolcengineResponse, buildVolcengineTTSRequest, VolcengineTTSStreamProcessor, VolcengineTTSProvider | VolcengineTTSProviderTest.kt | 1 | 0 | 有同名/匹配测试 |
| speech/src/main/java/me/rerere/tts/provider/providers/XAITTSProvider.kt | 73 | XAITTSProvider | — | 1 | 0 | 无测试，被其他代码引用 |
| telemetry/src/main/kotlin/me/rerere/telemetry/Telemetry.kt | 67 | Telemetry | TelemetryTest.kt | 3 | 0 | 有同名/匹配测试 |
| telemetry/src/main/kotlin/me/rerere/telemetry/TelemetryConfig.kt | 122 | TelemetryConfig, ConfigDecision, TelemetryConfigParser | — | 6 | 0 | 无测试，被其他代码引用 |
| telemetry/src/main/kotlin/me/rerere/telemetry/TelemetryConfigUpdater.kt | 73 | TelemetryConfigUpdater | — | 1 | 0 | 无测试，被其他代码引用 |
| telemetry/src/main/kotlin/me/rerere/telemetry/TelemetryReporter.kt | 183 | ReportResult, DeleteResult, TelemetryReporter | — | 3 | 0 | 无测试，被其他代码引用 |
| telemetry/src/main/kotlin/me/rerere/telemetry/TelemetrySigningKey.kt | 22 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| telemetry/src/main/kotlin/me/rerere/telemetry/TelemetryStore.kt | 121 | TelemetryStore, InMemoryTelemetryStore, SharedPreferencesTelemetryStore | — | 4 | 0 | 无测试，被其他代码引用 |
| telemetry/src/main/kotlin/me/rerere/telemetry/TelemetryTransport.kt | 105 | PingPayload, DeletePayload, HttpReply, TelemetryTransport, OkHttpTelemetryTransport, NoopTelemetryTransport | — | 5 | 0 | 无测试，被其他代码引用 |
| terminal/src/main/java/com/termux/terminal/ByteQueue.java | 108 | — | ByteQueueTest.java | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/JNI.java | 41 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/KeyHandler.java | 373 | — | KeyHandlerTest.java | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/LocalPtyTransport.java | 170 | — | LocalPtyTransportTest.java | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/TerminalBuffer.java | 494 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/TerminalColorScheme.java | 103 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/TerminalColors.java | 76 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/TerminalEmulator.java | 2447 | — | — | 0 | 9 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/TerminalOutput.java | 32 | TerminalOutput | — | 2 | 0 | 无测试，被其他代码引用 |
| terminal/src/main/java/com/termux/terminal/TerminalRow.java | 247 | — | TerminalRowTest.java | 0 | 2 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/TerminalSession.java | 382 | — | TerminalSessionTest.java | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/TerminalSessionClient.java | 46 | TerminalSessionClient | — | 3 | 0 | 无测试，被其他代码引用 |
| terminal/src/main/java/com/termux/terminal/TerminalTransport.java | 60 | TerminalTransport | — | 5 | 0 | 无测试，被其他代码引用 |
| terminal/src/main/java/com/termux/terminal/TextStyle.java | 90 | — | TextStyleTest.java | 0 | 0 | 无顶层声明（脚本/资源类） |
| terminal/src/main/java/com/termux/terminal/WcWidth.java | 515 | — | WcWidthTest.java | 0 | 0 | 无顶层声明（脚本/资源类） |
| ui/src/main/java/me/rerere/ui/charts/ChartCard.kt | 286 | ChartDisplayMode, ChartCard, LegendItem, ChartModeToggle, ChartModeButton, ChartCardBarPreview… | — | 2 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/charts/ChartPlot.kt | 295 | ChartGeometry, ChartSpec, ChartPlot, DrawScope | — | 11 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/charts/ChartScale.kt | 178 | ChartPalette, ChartSpec, ChartAxisScale, buildAxisScale, buildLinearScale, buildLogScale… | — | 10 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/charts/ChartSpec.kt | 118 | ChartStyle, ChartScaleType, ChartAxis, ChartPoint, ChartSeries, ChartSpec… | — | 113 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/charts/ChartTable.kt | 141 | ChartTableColumn, ChartTableData, ChartSpec, ChartTable | — | 7 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/BitmapComposer.kt | 144 | MAX_HEIGHT, MAX_WIDTH, LocalExportContext, BitmapComposer | — | 2 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/ConfirmDialog.kt | 37 | RikkaConfirmDialog | — | 26 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/DotLoading.kt | 48 | DotLoading | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/Form.kt | 82 | FormItem, FormItemPreview | — | 8 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/Input.kt | 54 | NumberRegex, String | — | 633 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/ListSelectableItem.kt | 39 | ListSelectableItem | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/Select.kt | 184 | — | — | 0 | 0 | 无顶层声明（脚本/资源类） |
| ui/src/main/java/me/rerere/ui/components/Switch.kt | 180 | SwitchSize, Switch, SwitchDimensions, SwitchPreview | — | 18 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/ToggleSurface.kt | 36 | ToggleSurface | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/components/Tooltip.kt | 28 | Tooltip | — | 7 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/crop/ImageCropDialog.kt | 241 | ImageCropDialog, CropTopBar, CropAspectBar | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/crop/ImageCropImage.kt | 95 | CropImage, loadCropImage, decodeWithImageDecoder, decodeWithBitmapFactory | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/crop/ImageCropState.kt | 348 | CropAspect, CropHandle, ImageCropState, rotatedRectToSource, Float | ImageCropStateTest.kt | 68 | 0 | 有同名/匹配测试 |
| ui/src/main/java/me/rerere/ui/crop/ImageCropper.kt | 205 | FramePadding, TouchRadius, MinFrameSize, HandleLength, HandleWidth, ScrimColor… | — | 215 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/easteregg/EmojiBurst.kt | 262 | EmojiBurstHost, EmojiParticle, BurstRequest | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/icons/Heart.kt | 66 | HeartIcon, _heartIcon | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/icons/Reasoning.kt | 308 | ReasoningLow, _reasoningLow, ReasoningMedium, _reasoningMedium, ReasoningHigh, _reasoningHigh | — | 3 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/richtext/DiffView.kt | 123 | DiffAddedColor, DiffRemovedColor, DiffStats, parseDiffStats, DiffView, DiffLine | — | 4 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchBrush.kt | 146 | SketchBrush, size, FlatFamily, CalligraphyFamily | — | 335 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchBrushMenu.kt | 51 | SketchBrushMenu | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchCanvas.kt | 217 | SketchCanvas, LayerPaint, DrawScope | — | 5 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchColorPicker.kt | 145 | ColorSliderThumbRadius, SketchColorPicker, ColorSlider | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchDialog.kt | 220 | SketchDialog, SketchTopBar | — | 4 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchImage.kt | 110 | SketchResult, loadSketchBackground, Bitmap, SketchState | — | 28 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchPaperMenu.kt | 82 | SketchPaperMenu | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchSelection.kt | 149 | HandleReach, SketchPlacement, Rect, AwaitPointerEventScope, DrawScope | — | 13 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchState.kt | 404 | SketchDefaults, SketchTool, SketchStep, SketchState, Size | — | 30 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchTextInput.kt | 53 | SketchTextInput | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/sketch/SketchToolbar.kt | 192 | SketchToolbar, WidthOption, ColorOption | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/table/DataTable.kt | 289 | DataTable, CellBox, DataTablePreview | — | 2 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/toast/Toaster.kt | 207 | Toaster, ToastContent, ToastColors, toastColors | — | 1 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/toast/ToasterState.kt | 96 | ToastType, ToasterState, ToastHandle, ToastItem, rememberToasterState | — | 43 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/util/RecoverableUiOperation.kt | 20 | — | RecoverableUiOperationTest.kt | 0 | 0 | 无顶层声明（脚本/资源类） |
| ui/src/main/java/me/rerere/ui/webview/WebView.kt | 384 | MyWebChromeClient, MyWebViewClient, WebView, WebViewBinding, WebContent, WebViewState… | — | 14 | 0 | 无测试，被其他代码引用 |
| ui/src/main/java/me/rerere/ui/webview/WebViewContentCache.kt | 80 | WebViewContentCache | WebViewContentCacheTest.kt | 4 | 0 | 有同名/匹配测试 |
| ui/src/main/java/me/rerere/ui/webview/WebViewLocalAssets.kt | 56 | WebViewLocalAssets | — | 1 | 0 | 无测试，被其他代码引用 |
| web/src/main/java/me/rerere/rikkahub/web/Entry.kt | 49 | startWebServer | — | 4 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/FileTreeDelete.kt | 49 | deleteTreeNoFollow | FileTreeDeleteTest.kt | 6 | 0 | 有同名/匹配测试 |
| workspace/src/main/java/me/rerere/workspace/LocalWorkspaceBackend.kt | 147 | LocalWorkspaceBackend | LocalWorkspaceBackendTest.kt | 1 | 0 | 有同名/匹配测试 |
| workspace/src/main/java/me/rerere/workspace/ProotShellRunner.kt | 206 | WorkspaceBindMount, ProotShellRunner | — | 7 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/ProotTermination.kt | 78 | terminateProot, readPids, traceesOf, signal | — | 8 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/RootfsInstaller.kt | 418 | RootfsInstaller | RootfsInstallerTest.kt | 2 | 0 | 有同名/匹配测试 |
| workspace/src/main/java/me/rerere/workspace/RootfsPatcher.kt | 190 | RootfsPatcher, RootfsPatchOptions | — | 4 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/Workspace.kt | 108 | Workspace, WorkspaceType, WorkspaceCapabilities, WorkspaceShellStatus, WorkspaceStorageArea, RootfsInstallStage… | — | 63 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/WorkspaceBackend.kt | 118 | WorkspaceBackend, WorkspaceLayout | — | 11 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/WorkspaceBackgroundCommand.kt | 55 | WorkspaceBackgroundCommand, ProotBackgroundCommand | — | 8 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/WorkspaceFileSystem.kt | 233 | WorkspaceFileSystem | — | 1 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/WorkspaceManager.kt | 369 | WorkspaceManager, WorkspaceMountUnavailableException, RootfsLocation | — | 12 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/WorkspaceShellRunner.kt | 176 | WorkspaceShellRunner, WorkspaceTerminalContext, WorkspaceTerminalLaunch, WorkspaceShellContext, HostShellRunner, Process… | — | 653 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/ssh/SshConfig.kt | 96 | SshAuthType, SshHostKey, SshConnectionConfig, SshJumpHostConfig, SshProbeResult, SshUnknownHostKeyException… | — | 407 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/ssh/SshConnection.kt | 630 | SshConnection, SshEndpoint, ConnectedSession, JumpHostProxy, TunnelInputStream, SshChannelOpenException… | — | 688 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/ssh/SshConnectionPool.kt | 215 | SshConnectionPool | — | 3 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/ssh/SshShell.kt | 54 | SshShell | — | 5 | 0 | 无测试，被其他代码引用 |
| workspace/src/main/java/me/rerere/workspace/ssh/SshWorkspaceBackend.kt | 334 | SshWorkspaceBackend, normalizeAbsolute, String | SshWorkspaceBackendTest.kt | 636 | 0 | 有同名/匹配测试 |

