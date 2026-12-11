package com.example.data.remote

import com.example.data.model.AiModel
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.GroundingSource
import com.example.data.model.MessageRole
import com.example.data.model.ProviderType
import com.example.util.ContextWindowEstimator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

sealed class StreamEvent {
    data class ThinkingDelta(val text: String) : StreamEvent()
    data class ContentDelta(val text: String) : StreamEvent()
    data class GroundingSources(val sources: List<GroundingSource>) : StreamEvent()
    data object Completed : StreamEvent()
    data class Error(val message: String) : StreamEvent()
}

data class DiscoveredModel(
    val modelId: String,
    val displayName: String,
    val supportsThinking: Boolean,
    val supportsVision: Boolean,
    val supportsFiles: Boolean,
    val supportsSearchGrounding: Boolean = false,
    val contextWindow: Int
)

internal data class FittedChatMessage(
    val role: MessageRole,
    val content: String,
    val attachments: List<ChatAttachment>
)

internal data class FittedInputPayload(
    val systemPrompt: String,
    val messages: List<FittedChatMessage>
)

class LlmGateway(private val okHttpClient: OkHttpClient) {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchModels(
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String
    ): Result<List<DiscoveredModel>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotEmpty()) { "API key cannot be empty." }

            when (providerType) {
                ProviderType.GEMINI -> fetchGeminiModels(cleanBase, cleanKey)
                ProviderType.ANTHROPIC -> fetchAnthropicModels(cleanBase, cleanKey)
                else -> fetchOpenAiCompatibleModels(providerType, cleanBase, cleanKey)
            }
        }
    }

    private fun fetchGeminiModels(baseUrl: String, apiKey: String): List<DiscoveredModel> {
        val url = "$baseUrl/v1beta/models?key=${URLEncoder.encode(apiKey, "UTF-8")}"
        val req = Request.Builder().url(url).get().build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException(extractErrorMessage(body, "Gemini API error ${resp.code}"))
            }
            val root = JSONObject(body)
            val arr = root.optJSONArray("models") ?: JSONArray()
            val result = mutableListOf<DiscoveredModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val methods = obj.optJSONArray("supportedGenerationMethods")
                val supportsGen = (0 until (methods?.length() ?: 0)).any {
                    methods?.optString(it) == "generateContent"
                }
                if (!supportsGen) continue
                val rawName = obj.optString("name")
                val modelId = rawName.removePrefix("models/")
                val displayName = obj.optString("displayName").ifBlank { modelId }
                val inputLimit = parseModelContextWindow(obj, ProviderType.GEMINI, modelId)
                val thinkingFlag = obj.optBoolean("thinking", false)
                result += DiscoveredModel(
                    modelId = modelId,
                    displayName = displayName,
                    supportsThinking = thinkingFlag || inferThinking(modelId),
                    supportsVision = true,
                    supportsFiles = true,
                    supportsSearchGrounding = true,
                    contextWindow = inputLimit
                )
            }
            if (result.none { it.modelId.equals("gemini-4-hydrogen", ignoreCase = true) }) {
                result += DiscoveredModel(
                    modelId = "gemini-4-hydrogen",
                    displayName = "Gemini 4 Hydrogen",
                    supportsThinking = true,
                    supportsVision = true,
                    supportsFiles = true,
                    supportsSearchGrounding = true,
                    contextWindow = 1048576
                )
            }
            return result.sortedWith(
                compareByDescending<DiscoveredModel> { it.modelId.equals("gemini-4-hydrogen", ignoreCase = true) }
                    .thenByDescending { it.supportsThinking }
                    .thenBy { it.displayName }
            )
        }
    }

    private fun fetchAnthropicModels(baseUrl: String, apiKey: String): List<DiscoveredModel> {
        val url = "$baseUrl/v1/models"
        val req = Request.Builder()
            .url(url)
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException(extractErrorMessage(body, "Anthropic API error ${resp.code}"))
            }
            val root = JSONObject(body)
            val arr = root.optJSONArray("data") ?: JSONArray()
            val result = mutableListOf<DiscoveredModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id")
                val displayName = obj.optString("display_name").ifBlank { id }
                result += DiscoveredModel(
                    modelId = id,
                    displayName = displayName,
                    supportsThinking = inferThinking(id),
                    supportsVision = true,
                    supportsFiles = true,
                    supportsSearchGrounding = true,
                    contextWindow = parseModelContextWindow(obj, ProviderType.ANTHROPIC, id)
                )
            }
            if (result.isEmpty()) throw IOException("No models returned for this Anthropic key.")
            return result
        }
    }

    private fun fetchOpenAiCompatibleModels(
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String
    ): List<DiscoveredModel> {
        val url = if (baseUrl.endsWith("/v1")) "$baseUrl/models" else "$baseUrl/v1/models"
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException(extractErrorMessage(body, "${providerType.displayName} error ${resp.code}"))
            }
            val root = JSONObject(body)
            val arr = root.optJSONArray("data") ?: JSONArray()
            val result = mutableListOf<DiscoveredModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id")
                val lower = id.lowercase(Locale.ROOT)
                if (lower.contains("embedding") || lower.contains("whisper") || lower.contains("tts") ||
                    lower.contains("dall-e") || lower.contains("moderation")
                ) {
                    continue
                }
                val displayName = obj.optString("name").ifBlank { id }
                val ctx = parseModelContextWindow(obj, providerType, id)
                result += DiscoveredModel(
                    modelId = id,
                    displayName = displayName,
                    supportsThinking = inferThinking(id),
                    supportsVision = inferVision(providerType, id),
                    supportsFiles = true,
                    supportsSearchGrounding = true,
                    contextWindow = ctx
                )
            }
            if (result.isEmpty()) throw IOException("No chat models returned from $url")
            return result.sortedBy { it.displayName }
        }
    }

    internal fun parseModelContextWindow(
        obj: JSONObject,
        providerType: ProviderType,
        modelId: String
    ): Int {
        val directKeys = listOf(
            "inputTokenLimit",
            "input_token_limit",
            "max_input_tokens",
            "max_prompt_tokens",
            "context_length",
            "context_window",
            "max_context_length",
            "max_model_len",
            "n_ctx"
        )
        for (key in directKeys) {
            val value = obj.optInt(key, -1)
            if (value > 0) return value
        }
        val nestedObjects = listOf(
            obj.optJSONObject("top_provider"),
            obj.optJSONObject("limits"),
            obj.optJSONObject("architecture")
        )
        for (nested in nestedObjects) {
            if (nested == null) continue
            for (key in directKeys) {
                val value = nested.optInt(key, -1)
                if (value > 0) return value
            }
        }
        val lower = modelId.lowercase(Locale.ROOT)
        return when {
            providerType == ProviderType.GEMINI || lower.contains("gemini-") -> 1_048_576
            providerType == ProviderType.ANTHROPIC || lower.contains("claude") -> 200_000
            lower.contains("gpt-4.1") -> 1_047_576
            lower.contains("gpt-6") || lower.contains("gpt6") || lower.contains("gpt-5") || lower.contains("gpt5") -> 400_000
            lower.startsWith("o1") || lower.startsWith("o3") || lower.startsWith("o4") -> 200_000
            lower.contains("grok-4") -> 256_000
            lower.contains("grok-3") -> 131_072
            else -> 128_000
        }
    }

    fun streamChat(
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String,
        model: AiModel,
        history: List<ChatMessage>,
        pendingAttachments: List<ChatAttachment>,
        thinkMode: Boolean,
        searchGrounding: Boolean = false,
        systemPrompt: String = ""
    ): Flow<StreamEvent> = callbackFlow {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanKey = apiKey.trim()
        val enableThink = thinkMode && model.supportsThinking
        val enableSearch = searchGrounding && model.supportsSearchGrounding && providerType == ProviderType.GEMINI

        val request: Request = try {
            when (providerType) {
                ProviderType.GEMINI -> buildGeminiRequest(
                    baseUrl = cleanBase,
                    apiKey = cleanKey,
                    modelId = model.modelId,
                    maxInputTokens = model.contextWindow,
                    history = history,
                    latestAttachments = pendingAttachments,
                    supportsThinking = model.supportsThinking,
                    thinkMode = enableThink,
                    searchGrounding = enableSearch,
                    systemPrompt = systemPrompt
                )
                ProviderType.ANTHROPIC -> buildAnthropicRequest(
                    baseUrl = cleanBase,
                    apiKey = cleanKey,
                    modelId = model.modelId,
                    maxInputTokens = model.contextWindow,
                    history = history,
                    latestAttachments = pendingAttachments,
                    thinkMode = enableThink,
                    systemPrompt = systemPrompt
                )
                else -> buildOpenAiRequest(
                    providerType = providerType,
                    baseUrl = cleanBase,
                    apiKey = cleanKey,
                    modelId = model.modelId,
                    maxInputTokens = model.contextWindow,
                    history = history,
                    latestAttachments = pendingAttachments,
                    supportsThinking = model.supportsThinking,
                    thinkMode = enableThink,
                    systemPrompt = systemPrompt
                )
            }
        } catch (e: Exception) {
            trySend(StreamEvent.Error(e.message ?: "Failed to build request"))
            close()
            return@callbackFlow
        }

        val call: Call = okHttpClient.newCall(request)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    trySend(StreamEvent.Error(extractErrorMessage(errBody, "HTTP ${resp.code}")))
                    close()
                    return@callbackFlow
                }
                val source: BufferedSource = resp.body?.source() ?: run {
                    trySend(StreamEvent.Error("Empty response stream"))
                    close()
                    return@callbackFlow
                }

                var insideThinkTag = false
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue

                    when (providerType) {
                        ProviderType.GEMINI -> parseGeminiSse(data) { trySend(it) }
                        ProviderType.ANTHROPIC -> parseAnthropicSse(data) { trySend(it) }
                        else -> {
                            insideThinkTag = parseOpenAiSse(data, insideThinkTag) { trySend(it) }
                        }
                    }
                }
                trySend(StreamEvent.Completed)
            }
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                trySend(StreamEvent.Error(e.message ?: "Streaming interrupted"))
            }
        } finally {
            close()
        }

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    internal fun fitToModelInputBudget(
        maxInputTokens: Int,
        systemPrompt: String,
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>
    ): FittedInputPayload {
        val totalBudget = maxInputTokens.coerceAtLeast(1024)
        var cleanSystem = systemPrompt.trim()
        var systemTokens = 0
        if (cleanSystem.isNotEmpty()) {
            val rawSystemTokens = ContextWindowEstimator.estimateTokens(cleanSystem) +
                ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS
            val maxSystemTokens = (totalBudget / 3).coerceAtLeast(256)
            if (rawSystemTokens > maxSystemTokens) {
                cleanSystem = ContextWindowEstimator.takeUpToTokens(
                    cleanSystem,
                    (maxSystemTokens - ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS).coerceAtLeast(64)
                )
            }
            systemTokens = ContextWindowEstimator.estimateTokens(cleanSystem) +
                ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS
        }

        val validHistory = history.filter { it.errorMessage == null }
        if (validHistory.isEmpty()) {
            return FittedInputPayload(systemPrompt = cleanSystem, messages = emptyList())
        }

        var remainingBudget = (totalBudget - systemTokens).coerceAtLeast(256)
        val lastMsg = validHistory.last()
        val effectiveLastAttachments = if (lastMsg.role == MessageRole.USER && latestAttachments.isNotEmpty()) {
            latestAttachments
        } else {
            lastMsg.attachments
        }

        val fittedLast = fitSingleMessageToBudget(
            message = lastMsg,
            attachments = effectiveLastAttachments,
            budgetTokens = remainingBudget,
            modelMaxInputTokens = totalBudget
        )
        val lastUsedTokens = estimateFittedMessageTokens(fittedLast)
        remainingBudget = (remainingBudget - lastUsedTokens).coerceAtLeast(0)

        val selectedOlder = mutableListOf<FittedChatMessage>()
        for (i in (validHistory.size - 2) downTo 0) {
            if (remainingBudget <= ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS) break
            val msg = validHistory[i]
            val fullMsgTokens = ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS +
                ContextWindowEstimator.estimateTokens(msg.content) +
                ContextWindowEstimator.estimateAttachmentsTokens(msg.attachments)
            if (fullMsgTokens <= remainingBudget) {
                selectedOlder += FittedChatMessage(msg.role, msg.content, msg.attachments)
                remainingBudget -= fullMsgTokens
            } else {
                // Keep conversation turn text if only old heavy attachments caused overflow
                val textOnlyTokens = ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS +
                    ContextWindowEstimator.estimateTokens(msg.content) +
                    (msg.attachments.size * ContextWindowEstimator.FILE_METADATA_TOKENS)
                if (msg.attachments.isNotEmpty() && textOnlyTokens <= remainingBudget) {
                    val lightweightAtts = msg.attachments.map { att ->
                        att.copy(
                            extractedText = null,
                            base64Data = null,
                            pageImagesBase64 = emptyList()
                        )
                    }
                    selectedOlder += FittedChatMessage(msg.role, msg.content, lightweightAtts)
                    remainingBudget -= textOnlyTokens
                } else {
                    break
                }
            }
        }

        return FittedInputPayload(
            systemPrompt = cleanSystem,
            messages = selectedOlder.asReversed() + fittedLast
        )
    }

    private fun fitSingleMessageToBudget(
        message: ChatMessage,
        attachments: List<ChatAttachment>,
        budgetTokens: Int,
        modelMaxInputTokens: Int
    ): FittedChatMessage {
        val available = (budgetTokens - ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS).coerceAtLeast(64)
        val contentTokens = ContextWindowEstimator.estimateTokens(message.content)
        val attachmentsTokens = ContextWindowEstimator.estimateAttachmentsTokens(attachments)
        if (contentTokens + attachmentsTokens <= available) {
            return FittedChatMessage(message.role, message.content, attachments)
        }

        var remaining = available
        val maxContentBudget = if (attachments.isEmpty()) available else maxOf(256, (available * 0.4).toInt())
        val fittedContent = if (contentTokens <= maxContentBudget) {
            message.content
        } else {
            ContextWindowEstimator.takeUpToTokens(message.content, maxContentBudget)
        }
        remaining = (remaining - ContextWindowEstimator.estimateTokens(fittedContent)).coerceAtLeast(0)

        if (attachments.isEmpty()) {
            return FittedChatMessage(message.role, fittedContent, emptyList())
        }

        // First allocate to lightweight attachments (images/small files), then divide remaining across large text attachments
        val estimatedPerAtt = attachments.map { ContextWindowEstimator.estimateSingleAttachmentTokens(it) }
        val fittedAttachments = attachments.toMutableList()
        val textHeavyIndices = attachments.indices.filter { idx ->
            !attachments[idx].extractedText.isNullOrBlank() || attachments[idx].pageImagesBase64.isNotEmpty()
        }

        attachments.forEachIndexed { idx, att ->
            if (idx !in textHeavyIndices) {
                val cost = estimatedPerAtt[idx]
                remaining = (remaining - cost).coerceAtLeast(0)
            }
        }

        var unallocatedIndices = textHeavyIndices
        var budgetPool = remaining
        // Iteratively preserve smaller attachments intact before capping larger ones
        while (unallocatedIndices.isNotEmpty()) {
            val fairShare = (budgetPool / unallocatedIndices.size).coerceAtLeast(0)
            val fitsUnderShare = unallocatedIndices.filter { estimatedPerAtt[it] <= fairShare }
            if (fitsUnderShare.isEmpty()) break
            fitsUnderShare.forEach { idx ->
                budgetPool = (budgetPool - estimatedPerAtt[idx]).coerceAtLeast(0)
            }
            unallocatedIndices = unallocatedIndices.filterNot { it in fitsUnderShare }
        }

        if (unallocatedIndices.isNotEmpty()) {
            val shareEach = (budgetPool / unallocatedIndices.size).coerceAtLeast(0)
            for (idx in unallocatedIndices) {
                val att = attachments[idx]
                val extracted = att.extractedText
                if (!extracted.isNullOrBlank()) {
                    val notice = "\n...[Input fitted to model maximum of $modelMaxInputTokens tokens]"
                    val overhead = ContextWindowEstimator.estimateTokens(att.fileName) +
                        ContextWindowEstimator.estimateTokens(notice) + 16
                    val textBudget = (shareEach - overhead).coerceAtLeast(32)
                    val trimmedText = ContextWindowEstimator.takeUpToTokens(extracted, textBudget) + notice
                    fittedAttachments[idx] = att.copy(extractedText = trimmedText)
                } else if (att.pageImagesBase64.isNotEmpty()) {
                    val overhead = ContextWindowEstimator.estimateTokens(att.fileName) + 16
                    val pagesAllowed = ((shareEach - overhead) / ContextWindowEstimator.IMAGE_ATTACHMENT_TOKENS)
                        .coerceAtLeast(1)
                    fittedAttachments[idx] = att.copy(
                        pageImagesBase64 = att.pageImagesBase64.take(pagesAllowed)
                    )
                }
            }
        }

        return FittedChatMessage(message.role, fittedContent, fittedAttachments)
    }

    private fun estimateFittedMessageTokens(msg: FittedChatMessage): Int {
        return ContextWindowEstimator.MESSAGE_OVERHEAD_TOKENS +
            ContextWindowEstimator.estimateTokens(msg.content) +
            ContextWindowEstimator.estimateAttachmentsTokens(msg.attachments)
    }

    private fun buildGeminiRequest(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        maxInputTokens: Int,
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>,
        supportsThinking: Boolean,
        thinkMode: Boolean,
        searchGrounding: Boolean,
        systemPrompt: String
    ): Request {
        val url = "$baseUrl/v1beta/models/${URLEncoder.encode(modelId, "UTF-8")}:streamGenerateContent?alt=sse&key=${URLEncoder.encode(apiKey, "UTF-8")}"
        val fitted = fitToModelInputBudget(maxInputTokens, systemPrompt, history, latestAttachments)
        val contents = JSONArray()
        fitted.messages.forEach { msg ->
            val parts = JSONArray()
            if (msg.content.isNotBlank()) {
                parts.put(JSONObject().put("text", msg.content))
            }
            msg.attachments.forEach { att ->
                val canInlineBinary = !att.base64Data.isNullOrBlank() &&
                    (att.mimeType != "application/pdf" || att.base64Data.length <= 19_500_000)
                if (canInlineBinary) {
                    parts.put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", att.mimeType)
                                .put("data", att.base64Data)
                        )
                    )
                } else if (!att.extractedText.isNullOrBlank()) {
                    parts.put(
                        JSONObject().put(
                            "text",
                            "[Attached file: ${att.fileName}]\n${att.extractedText}"
                        )
                    )
                } else if (att.pageImagesBase64.isNotEmpty()) {
                    parts.put(JSONObject().put("text", "[Attached PDF pages for ${att.fileName}]"))
                    att.pageImagesBase64.forEach { pageB64 ->
                        parts.put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", "image/jpeg")
                                    .put("data", pageB64)
                            )
                        )
                    }
                }
            }
            if (parts.length() == 0) parts.put(JSONObject().put("text", " "))
            contents.put(
                JSONObject()
                    .put("role", if (msg.role == MessageRole.ASSISTANT) "model" else "user")
                    .put("parts", parts)
            )
        }

        val payload = JSONObject().put("contents", contents)
        if (fitted.systemPrompt.isNotBlank()) {
            payload.put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", fitted.systemPrompt))
                )
            )
        }
        if (supportsThinking) {
            val thinkingConfig = JSONObject()
            if (thinkMode) {
                thinkingConfig
                    .put("thinkingBudget", 4096)
                    .put("includeThoughts", true)
            } else {
                thinkingConfig.put("includeThoughts", false)
                if (modelId.contains("flash", ignoreCase = true)) {
                    thinkingConfig.put("thinkingBudget", 0)
                }
            }
            payload.put(
                "generationConfig",
                JSONObject().put("thinkingConfig", thinkingConfig)
            )
        }
        if (searchGrounding) {
            payload.put(
                "tools",
                JSONArray().put(JSONObject().put("googleSearch", JSONObject()))
            )
        }
        return Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
    }

    private fun buildAnthropicRequest(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        maxInputTokens: Int,
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>,
        thinkMode: Boolean,
        systemPrompt: String
    ): Request {
        val url = "$baseUrl/v1/messages"
        val fitted = fitToModelInputBudget(maxInputTokens, systemPrompt, history, latestAttachments)
        val messages = JSONArray()
        fitted.messages.forEach { msg ->
            val blocks = JSONArray()
            msg.attachments.forEach { att ->
                if (att.isImage && !att.base64Data.isNullOrBlank()) {
                    blocks.put(
                        JSONObject()
                            .put("type", "image")
                            .put(
                                "source",
                                JSONObject()
                                    .put("type", "base64")
                                    .put("media_type", att.mimeType)
                                    .put("data", att.base64Data)
                            )
                    )
                } else if (att.mimeType == "application/pdf" && !att.base64Data.isNullOrBlank() && att.base64Data.length <= 31_000_000) {
                    blocks.put(
                        JSONObject()
                            .put("type", "document")
                            .put(
                                "source",
                                JSONObject()
                                    .put("type", "base64")
                                    .put("media_type", "application/pdf")
                                    .put("data", att.base64Data)
                            )
                    )
                } else if (!att.extractedText.isNullOrBlank()) {
                    blocks.put(
                        JSONObject()
                            .put("type", "text")
                            .put("text", "[Attached file: ${att.fileName}]\n${att.extractedText}")
                    )
                } else if (att.pageImagesBase64.isNotEmpty()) {
                    blocks.put(JSONObject().put("type", "text").put("text", "[Attached PDF pages for ${att.fileName}]"))
                    att.pageImagesBase64.forEach { pageB64 ->
                        blocks.put(
                            JSONObject()
                                .put("type", "image")
                                .put(
                                    "source",
                                    JSONObject()
                                        .put("type", "base64")
                                        .put("media_type", "image/jpeg")
                                        .put("data", pageB64)
                                )
                        )
                    }
                }
            }
            if (msg.content.isNotBlank() || blocks.length() == 0) {
                blocks.put(JSONObject().put("type", "text").put("text", msg.content.ifBlank { " " }))
            }
            messages.put(
                JSONObject()
                    .put("role", if (msg.role == MessageRole.ASSISTANT) "assistant" else "user")
                    .put("content", blocks)
            )
        }

        val payload = JSONObject()
            .put("model", modelId)
            .put("max_tokens", if (thinkMode) 12000 else 8192)
            .put("stream", true)
            .put("messages", messages)

        if (fitted.systemPrompt.isNotBlank()) {
            payload.put("system", fitted.systemPrompt)
        }

        if (thinkMode) {
            payload.put(
                "thinking",
                JSONObject()
                    .put("type", "enabled")
                    .put("budget_tokens", 4096)
            )
        }

        return Request.Builder()
            .url(url)
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
    }

    private fun buildOpenAiRequest(
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String,
        modelId: String,
        maxInputTokens: Int,
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>,
        supportsThinking: Boolean,
        thinkMode: Boolean,
        systemPrompt: String
    ): Request {
        val url = if (baseUrl.endsWith("/v1")) "$baseUrl/chat/completions" else "$baseUrl/v1/chat/completions"
        val fitted = fitToModelInputBudget(maxInputTokens, systemPrompt, history, latestAttachments)
        val messages = JSONArray()
        if (fitted.systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", fitted.systemPrompt))
        }
        fitted.messages.forEach { msg ->
            val role = if (msg.role == MessageRole.ASSISTANT) "assistant" else "user"
            if (msg.attachments.isEmpty()) {
                messages.put(JSONObject().put("role", role).put("content", msg.content))
            } else {
                val parts = JSONArray()
                if (msg.content.isNotBlank()) {
                    parts.put(JSONObject().put("type", "text").put("text", msg.content))
                }
                msg.attachments.forEach { att ->
                    if (att.isImage && !att.base64Data.isNullOrBlank()) {
                        parts.put(
                            JSONObject()
                                .put("type", "image_url")
                                .put(
                                    "image_url",
                                    JSONObject().put("url", "data:${att.mimeType};base64,${att.base64Data}")
                                )
                        )
                    } else {
                        val hasExtracted = !att.extractedText.isNullOrBlank()
                        if (hasExtracted) {
                            parts.put(
                                JSONObject()
                                    .put("type", "text")
                                    .put("text", "[Attached file: ${att.fileName}]\n${att.extractedText}")
                            )
                        }
                        if (att.pageImagesBase64.isNotEmpty()) {
                            if (!hasExtracted) {
                                parts.put(
                                    JSONObject()
                                        .put("type", "text")
                                        .put("text", "[Attached PDF pages for ${att.fileName}]")
                                )
                            }
                            att.pageImagesBase64.forEach { pageB64 ->
                                parts.put(
                                    JSONObject()
                                        .put("type", "image_url")
                                        .put(
                                            "image_url",
                                            JSONObject().put("url", "data:image/jpeg;base64,$pageB64")
                                        )
                                )
                            }
                        } else if (!hasExtracted) {
                            parts.put(
                                JSONObject()
                                    .put("type", "text")
                                    .put("text", "[Attached file: ${att.fileName} (${att.mimeType}) — no extractable text]")
                            )
                        }
                    }
                }
                messages.put(JSONObject().put("role", role).put("content", parts))
            }
        }

        val payload = JSONObject()
            .put("model", modelId)
            .put("stream", true)
            .put("messages", messages)

        if (supportsThinking) {
            val lower = modelId.lowercase(Locale.ROOT)
            val isReasoningEffortModel = lower.startsWith("o1") || lower.startsWith("o3") ||
                lower.startsWith("o4") || lower.contains("gpt-5") || lower.contains("gpt5") ||
                lower.contains("gpt-6") || lower.contains("gpt6")
            if (providerType == ProviderType.OPENROUTER) {
                if (thinkMode) {
                    payload.put("include_reasoning", true)
                    payload.put("reasoning", JSONObject().put("effort", "medium"))
                } else {
                    payload.put("include_reasoning", false)
                    payload.put("reasoning", JSONObject().put("effort", "none").put("exclude", true))
                }
            } else if (isReasoningEffortModel) {
                payload.put("reasoning_effort", if (thinkMode) "medium" else "low")
            }
        }

        return Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
    }

    private fun parseGeminiSse(jsonStr: String, emit: (StreamEvent) -> Unit) {
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return
        val candidates = obj.optJSONArray("candidates") ?: return
        if (candidates.length() == 0) return
        val firstCandidate = candidates.getJSONObject(0)

        val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val text = part.optString("text", "")
                if (text.isEmpty()) continue
                if (part.optBoolean("thought", false)) {
                    emit(StreamEvent.ThinkingDelta(text))
                } else {
                    emit(StreamEvent.ContentDelta(text))
                }
            }
        }

        val groundingMeta = firstCandidate.optJSONObject("groundingMetadata")
        val chunks = groundingMeta?.optJSONArray("groundingChunks")
        if (chunks != null && chunks.length() > 0) {
            val sources = mutableListOf<GroundingSource>()
            for (i in 0 until chunks.length()) {
                val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                val uri = web.optString("uri", "").trim()
                if (uri.isEmpty()) continue
                val title = web.optString("title", "").trim().ifBlank { uri }
                sources += GroundingSource(title = title, url = uri)
            }
            if (sources.isNotEmpty()) {
                emit(StreamEvent.GroundingSources(sources.distinctBy { it.url }))
            }
        }
    }

    private fun parseAnthropicSse(jsonStr: String, emit: (StreamEvent) -> Unit) {
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return
        if (obj.optString("type") == "content_block_delta") {
            val delta = obj.optJSONObject("delta") ?: return
            when (delta.optString("type")) {
                "thinking_delta" -> {
                    val t = delta.optString("thinking", "")
                    if (t.isNotEmpty()) emit(StreamEvent.ThinkingDelta(t))
                }
                "text_delta" -> {
                    val t = delta.optString("text", "")
                    if (t.isNotEmpty()) emit(StreamEvent.ContentDelta(t))
                }
            }
        }
    }

    private fun parseOpenAiSse(
        jsonStr: String,
        initiallyInsideThinkTag: Boolean,
        emit: (StreamEvent) -> Unit
    ): Boolean {
        var insideThink = initiallyInsideThinkTag
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return insideThink
        val choices = obj.optJSONArray("choices") ?: return insideThink
        if (choices.length() == 0) return insideThink
        val delta = choices.getJSONObject(0).optJSONObject("delta") ?: return insideThink

        val reasoning = delta.optString("reasoning_content").ifEmpty { delta.optString("reasoning") }
        if (reasoning.isNotEmpty()) {
            emit(StreamEvent.ThinkingDelta(reasoning))
        }

        val content = delta.optString("content", "")
        if (content.isNotEmpty()) {
            var remaining = content
            while (remaining.isNotEmpty()) {
                if (!insideThink) {
                    val startIdx = remaining.indexOf("<think>")
                    if (startIdx >= 0) {
                        val before = remaining.substring(0, startIdx)
                        if (before.isNotEmpty()) emit(StreamEvent.ContentDelta(before))
                        insideThink = true
                        remaining = remaining.substring(startIdx + "<think>".length)
                    } else {
                        emit(StreamEvent.ContentDelta(remaining))
                        remaining = ""
                    }
                } else {
                    val endIdx = remaining.indexOf("</think>")
                    if (endIdx >= 0) {
                        val thought = remaining.substring(0, endIdx)
                        if (thought.isNotEmpty()) emit(StreamEvent.ThinkingDelta(thought))
                        insideThink = false
                        remaining = remaining.substring(endIdx + "</think>".length)
                    } else {
                        emit(StreamEvent.ThinkingDelta(remaining))
                        remaining = ""
                    }
                }
            }
        }
        return insideThink
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        return runCatching {
            val root = JSONObject(body)
            val errObj = root.optJSONObject("error")
            errObj?.optString("message")?.ifBlank { null }
                ?: root.optString("message").ifBlank { null }
                ?: fallback
        }.getOrDefault(fallback)
    }

    fun inferThinking(modelId: String): Boolean {
        val id = modelId.lowercase(Locale.ROOT)
        return id.contains("thinking") ||
            id.contains("reasoner") ||
            id.contains("-r1") ||
            id.contains("deepseek-r1") ||
            id.contains("qwq") ||
            id.startsWith("o1") ||
            id.startsWith("o3") ||
            id.startsWith("o4") ||
            id.contains("gpt-5") ||
            id.contains("gpt5") ||
            id.contains("gpt-6") ||
            id.contains("gpt6") ||
            id.contains("gemini-2.5") ||
            id.contains("gemini-3") ||
            id.contains("gemini-4") ||
            id.contains("claude-3-7") ||
            id.contains("claude-sonnet-4") ||
            id.contains("claude-opus-4") ||
            id.contains("claude-4")
    }

    private fun inferVision(providerType: ProviderType, modelId: String): Boolean {
        if (providerType == ProviderType.GEMINI || providerType == ProviderType.ANTHROPIC) return true
        val id = modelId.lowercase(Locale.ROOT)
        return id.contains("gpt-4") ||
            id.contains("gpt-5") ||
            id.contains("gpt5") ||
            id.contains("gpt-6") ||
            id.contains("gpt6") ||
            id.contains("luna") ||
            id.startsWith("o1") ||
            id.startsWith("o3") ||
            id.startsWith("o4") ||
            id.contains("vision") ||
            id.contains("vl") ||
            id.contains("pixtral") ||
            id.contains("claude") ||
            id.contains("gemini") ||
            id.contains("qwen") ||
            id.contains("llama-4") ||
            id.contains("llama-3.2-11b") ||
            id.contains("llama-3.2-90b")
    }

    fun buildModelsForProvider(providerId: String, discovered: List<DiscoveredModel>): List<AiModel> =
        discovered.map {
            AiModel(
                id = "${providerId}:${it.modelId}",
                providerId = providerId,
                modelId = it.modelId,
                displayName = it.displayName,
                supportsThinking = it.supportsThinking,
                supportsVision = it.supportsVision,
                supportsFiles = it.supportsFiles,
                supportsSearchGrounding = it.supportsSearchGrounding,
                contextWindow = it.contextWindow
            )
        }

    fun maskKey(apiKey: String): String {
        val trimmed = apiKey.trim()
        if (trimmed.length <= 8) return "••••••••"
        return "${trimmed.take(4)}••••${trimmed.takeLast(4)}"
    }

    fun newId(): String = UUID.randomUUID().toString()
}
