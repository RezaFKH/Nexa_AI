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
import java.io.EOFException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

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

internal data class OpenAiSseState(
    val insideThinkTag: Boolean = false,
    val pendingTagBuffer: String = "",
    val finishReason: String? = null
)

class LlmGateway(private val okHttpClient: OkHttpClient) {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val streamingClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(600, TimeUnit.SECONDS)
            .writeTimeout(300, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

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
            buildStreamRequest(
                providerType = providerType,
                baseUrl = cleanBase,
                apiKey = cleanKey,
                model = model,
                history = history,
                latestAttachments = pendingAttachments,
                thinkMode = enableThink,
                searchGrounding = enableSearch,
                systemPrompt = systemPrompt,
                includeOptionalReasoningParams = true
            )
        } catch (e: Exception) {
            trySend(StreamEvent.Error(e.message ?: "Failed to build request"))
            close()
            return@callbackFlow
        }

        var activeCall: Call = streamingClient.newCall(request)
        try {
            var response = activeCall.execute()
            // Retry once without optional reasoning/max_tokens fields if a strict OpenAI-compatible server rejects them
            if (!response.isSuccessful && response.code == 400 && providerType != ProviderType.GEMINI && providerType != ProviderType.ANTHROPIC) {
                val errBody = response.body?.string().orEmpty()
                val lowerErr = errBody.lowercase(Locale.ROOT)
                val rejectedOptionalParam = lowerErr.contains("reasoning") ||
                    lowerErr.contains("include_reasoning") ||
                    lowerErr.contains("max_tokens") ||
                    lowerErr.contains("thinking")
                if (rejectedOptionalParam) {
                    response.close()
                    val fallbackReq = buildStreamRequest(
                        providerType = providerType,
                        baseUrl = cleanBase,
                        apiKey = cleanKey,
                        model = model,
                        history = history,
                        latestAttachments = pendingAttachments,
                        thinkMode = enableThink,
                        searchGrounding = enableSearch,
                        systemPrompt = systemPrompt,
                        includeOptionalReasoningParams = false
                    )
                    activeCall = streamingClient.newCall(fallbackReq)
                    response = activeCall.execute()
                } else {
                    response.close()
                    trySend(StreamEvent.Error(extractErrorMessage(errBody, "HTTP 400")))
                    close()
                    return@callbackFlow
                }
            }

            response.use { resp ->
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

                var openAiState = OpenAiSseState()
                var finishReason: String? = null
                var receivedContent = false
                var receivedThinking = false
                var receivedError = false
                var sawDone = false

                val trackAndSend: (StreamEvent) -> Unit = { event ->
                    when (event) {
                        is StreamEvent.ContentDelta -> if (event.text.isNotEmpty()) receivedContent = true
                        is StreamEvent.ThinkingDelta -> if (event.text.isNotEmpty()) receivedThinking = true
                        is StreamEvent.Error -> receivedError = true
                        else -> Unit
                    }
                    trySend(event)
                }

                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") {
                        sawDone = true
                        break
                    }

                    when (providerType) {
                        ProviderType.GEMINI -> {
                            val fr = parseGeminiSse(data, trackAndSend)
                            if (fr != null) finishReason = fr
                        }
                        ProviderType.ANTHROPIC -> {
                            val sr = parseAnthropicSse(data, trackAndSend)
                            if (sr != null) finishReason = sr
                        }
                        else -> {
                            openAiState = parseOpenAiSse(data, openAiState, trackAndSend)
                            if (openAiState.finishReason != null) {
                                finishReason = openAiState.finishReason
                            }
                        }
                    }
                }

                // Flush any trailing buffered text that looked like a partial <think> tag
                if (openAiState.pendingTagBuffer.isNotEmpty()) {
                    val trailingEvent = if (openAiState.insideThinkTag) {
                        StreamEvent.ThinkingDelta(openAiState.pendingTagBuffer)
                    } else {
                        StreamEvent.ContentDelta(openAiState.pendingTagBuffer)
                    }
                    trackAndSend(trailingEvent)
                }

                if (!receivedError) {
                    val normalizedFinish = finishReason?.lowercase(Locale.ROOT)
                    val hitLength = normalizedFinish == "length" ||
                        normalizedFinish == "max_tokens" ||
                        normalizedFinish == "max_output_tokens"
                    val hitSafety = normalizedFinish == "content_filter" ||
                        normalizedFinish == "safety" ||
                        normalizedFinish == "recitation" ||
                        normalizedFinish == "refusal" ||
                        normalizedFinish == "prohibited_content"

                    when {
                        receivedThinking && !receivedContent && hitLength -> {
                            trackAndSend(
                                StreamEvent.Error(
                                    "The model reached its output length limit during reasoning before producing a final answer. Tap Answer directly to write the explanation without extended reasoning, or turn off Think mode for very long documents."
                                )
                            )
                        }
                        receivedThinking && !receivedContent && hitSafety -> {
                            trackAndSend(
                                StreamEvent.Error(
                                    "The provider stopped the response due to a content/safety filter ($finishReason) after reasoning."
                                )
                            )
                        }
                        receivedThinking && !receivedContent -> {
                            val detail = if (!sawDone && normalizedFinish == null) {
                                "The connection ended while the model was still reasoning."
                            } else {
                                "The model finished reasoning without returning a final answer${finishReason?.let { " (reason: $it)" }.orEmpty()}."
                            }
                            trackAndSend(
                                StreamEvent.Error(
                                    "$detail Tap Answer directly to generate the final answer without extended reasoning, or turn off Think mode for heavy PDFs."
                                )
                            )
                        }
                        receivedContent && hitLength -> {
                            trackAndSend(
                                StreamEvent.Error(
                                    "Response reached the model's output length limit and was cut off. Tap Continue to finish the rest."
                                )
                            )
                        }
                        !receivedContent && !receivedThinking -> {
                            val reasonHint = finishReason?.let { " (reason: $it)" }.orEmpty()
                            trackAndSend(
                                StreamEvent.Error(
                                    "The model returned an empty response$reasonHint. Please try again or switch to another model."
                                )
                            )
                        }
                    }
                }
                trySend(StreamEvent.Completed)
            }
        } catch (e: Exception) {
            if (!activeCall.isCanceled()) {
                val friendlyMessage = when (e) {
                    is SocketTimeoutException ->
                        "Request timed out waiting for the model. Large multi-page PDFs with formulas can cause long reasoning times—try disabling Think mode or tap Continue."
                    is EOFException ->
                        "The stream closed unexpectedly before the model finished answering. Tap Continue or Retry."
                    else -> e.message ?: "Streaming interrupted"
                }
                trySend(StreamEvent.Error(friendlyMessage))
            }
        } finally {
            close()
        }

        awaitClose { activeCall.cancel() }
    }.flowOn(Dispatchers.IO)

    private fun buildStreamRequest(
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String,
        model: AiModel,
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>,
        thinkMode: Boolean,
        searchGrounding: Boolean,
        systemPrompt: String,
        includeOptionalReasoningParams: Boolean
    ): Request = when (providerType) {
        ProviderType.GEMINI -> buildGeminiRequest(
            baseUrl = baseUrl,
            apiKey = apiKey,
            modelId = model.modelId,
            maxInputTokens = model.contextWindow,
            history = history,
            latestAttachments = latestAttachments,
            supportsThinking = model.supportsThinking,
            thinkMode = thinkMode,
            searchGrounding = searchGrounding,
            systemPrompt = systemPrompt
        )
        ProviderType.ANTHROPIC -> buildAnthropicRequest(
            baseUrl = baseUrl,
            apiKey = apiKey,
            modelId = model.modelId,
            maxInputTokens = model.contextWindow,
            history = history,
            latestAttachments = latestAttachments,
            thinkMode = thinkMode,
            systemPrompt = systemPrompt
        )
        else -> buildOpenAiRequest(
            providerType = providerType,
            baseUrl = baseUrl,
            apiKey = apiKey,
            modelId = model.modelId,
            maxInputTokens = model.contextWindow,
            history = history,
            latestAttachments = latestAttachments,
            supportsThinking = model.supportsThinking,
            thinkMode = thinkMode,
            systemPrompt = systemPrompt,
            includeOptionalReasoningParams = includeOptionalReasoningParams
        )
    }

    internal fun computeReservedOutputTokens(totalContextWindow: Int): Int {
        val total = totalContextWindow.coerceAtLeast(1024)
        return when {
            total >= 64_000 -> 16_384
            total >= 16_000 -> (total * 0.25).toInt()
            total >= 2_048 -> (total * 0.20).toInt()
            else -> 0
        }
    }

    internal fun fitToModelInputBudget(
        maxInputTokens: Int,
        systemPrompt: String,
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>
    ): FittedInputPayload {
        val contextLimit = maxInputTokens.coerceAtLeast(1024)
        val reservedOutput = computeReservedOutputTokens(contextLimit)
        val totalBudget = (contextLimit - reservedOutput).coerceAtLeast(512)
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
            modelMaxInputTokens = contextLimit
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
                val budget = if (maxInputTokens >= 200_000) 8192 else 4096
                thinkingConfig
                    .put("thinkingBudget", budget)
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
            .put("max_tokens", if (thinkMode) 16384 else 8192)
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
                    .put("budget_tokens", 6144)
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
        systemPrompt: String,
        includeOptionalReasoningParams: Boolean = true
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

        if (includeOptionalReasoningParams) {
            val usedInputTokens = ContextWindowEstimator.estimateTokens(fitted.systemPrompt) +
                fitted.messages.sumOf { estimateFittedMessageTokens(it) }
            val remainingForOutput = (maxInputTokens - usedInputTokens).coerceAtLeast(0)
            val safeOutputCap = remainingForOutput.coerceAtMost(16_384)

            if (providerType == ProviderType.OPENROUTER && safeOutputCap >= 2048) {
                payload.put("max_tokens", safeOutputCap)
            }

            if (supportsThinking) {
                val lower = modelId.lowercase(Locale.ROOT)
                val isReasoningEffortModel = lower.startsWith("o1") || lower.startsWith("o3") ||
                    lower.startsWith("o4") || lower.contains("gpt-5") || lower.contains("gpt5") ||
                    lower.contains("gpt-6") || lower.contains("gpt6")
                if (providerType == ProviderType.OPENROUTER) {
                    if (thinkMode) {
                        payload.put("include_reasoning", true)
                        if (safeOutputCap >= 4096) {
                            // Cap reasoning below half of max_tokens so plenty of budget remains for the final answer
                            val reasoningBudget = (safeOutputCap * 0.42).toInt().coerceIn(1024, 6144)
                            payload.put("reasoning", JSONObject().put("max_tokens", reasoningBudget))
                        } else {
                            payload.put("reasoning", JSONObject().put("effort", "medium"))
                        }
                    } else {
                        payload.put("include_reasoning", false)
                        payload.put("reasoning", JSONObject().put("exclude", true))
                    }
                } else if (isReasoningEffortModel) {
                    payload.put("reasoning_effort", if (thinkMode) "medium" else "low")
                }
            }
        }

        return Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
    }

    private fun optNonNullString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        return obj.optString(key, "")
    }

    internal fun parseGeminiSse(jsonStr: String, emit: (StreamEvent) -> Unit): String? {
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        val errObj = obj.optJSONObject("error")
        if (errObj != null) {
            emit(StreamEvent.Error(optNonNullString(errObj, "message").ifBlank { "Gemini stream error" }))
            return "error"
        }

        val promptFeedback = obj.optJSONObject("promptFeedback")
        val blockReason = promptFeedback?.let { optNonNullString(it, "blockReason") }.orEmpty()
        if (blockReason.isNotBlank()) {
            emit(StreamEvent.Error("Prompt blocked by provider ($blockReason)."))
            return blockReason
        }

        val candidates = obj.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null
        val firstCandidate = candidates.getJSONObject(0)

        val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val text = optNonNullString(part, "text")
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
                val uri = optNonNullString(web, "uri").trim()
                if (uri.isEmpty()) continue
                val title = optNonNullString(web, "title").trim().ifBlank { uri }
                sources += GroundingSource(title = title, url = uri)
            }
            if (sources.isNotEmpty()) {
                emit(StreamEvent.GroundingSources(sources.distinctBy { it.url }))
            }
        }

        return optNonNullString(firstCandidate, "finishReason").ifBlank { null }
    }

    internal fun parseAnthropicSse(jsonStr: String, emit: (StreamEvent) -> Unit): String? {
        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null
        return when (optNonNullString(obj, "type")) {
            "error" -> {
                val errObj = obj.optJSONObject("error")
                val msg = errObj?.let { optNonNullString(it, "message") }?.ifBlank { null }
                    ?: "Anthropic stream error"
                emit(StreamEvent.Error(msg))
                "error"
            }
            "content_block_delta" -> {
                val delta = obj.optJSONObject("delta") ?: return null
                when (optNonNullString(delta, "type")) {
                    "thinking_delta" -> {
                        val t = optNonNullString(delta, "thinking")
                        if (t.isNotEmpty()) emit(StreamEvent.ThinkingDelta(t))
                    }
                    "text_delta" -> {
                        val t = optNonNullString(delta, "text")
                        if (t.isNotEmpty()) emit(StreamEvent.ContentDelta(t))
                    }
                }
                null
            }
            "message_delta" -> {
                val delta = obj.optJSONObject("delta") ?: return null
                optNonNullString(delta, "stop_reason").ifBlank { null }
            }
            else -> null
        }
    }

    internal fun parseOpenAiSse(
        jsonStr: String,
        state: OpenAiSseState,
        emit: (StreamEvent) -> Unit
    ): OpenAiSseState {
        var insideThink = state.insideThinkTag
        var pendingTag = state.pendingTagBuffer
        var finishReason = state.finishReason

        val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return state
        val errObj = obj.optJSONObject("error")
        if (errObj != null) {
            val code = optNonNullString(errObj, "code").ifBlank { null }
            val rawMsg = optNonNullString(errObj, "message").ifBlank { "Model stream error" }
            val formatted = if (code != null && !rawMsg.contains(code)) "$rawMsg (code: $code)" else rawMsg
            emit(StreamEvent.Error(formatted))
            return state.copy(finishReason = "error")
        }

        val choices = obj.optJSONArray("choices") ?: return state
        if (choices.length() == 0) return state
        val choice = choices.getJSONObject(0)
        val chunkFinish = optNonNullString(choice, "finish_reason").ifBlank { null }
        if (chunkFinish != null) {
            finishReason = chunkFinish
        }

        val delta = choice.optJSONObject("delta")
            ?: return OpenAiSseState(insideThink, pendingTag, finishReason)

        val reasoning = optNonNullString(delta, "reasoning_content")
            .ifEmpty { optNonNullString(delta, "reasoning") }
            .ifEmpty { optNonNullString(delta, "thought") }
        if (reasoning.isNotEmpty()) {
            emit(StreamEvent.ThinkingDelta(reasoning))
        }

        // OpenRouter structured reasoning_details array
        val reasoningDetails = delta.optJSONArray("reasoning_details")
        if (reasoningDetails != null) {
            for (i in 0 until reasoningDetails.length()) {
                val item = reasoningDetails.optJSONObject(i) ?: continue
                val detailText = optNonNullString(item, "text")
                    .ifEmpty { optNonNullString(item, "summary") }
                if (detailText.isNotEmpty()) {
                    emit(StreamEvent.ThinkingDelta(detailText))
                }
            }
        }

        val content = optNonNullString(delta, "content")
        if (content.isNotEmpty()) {
            var remaining = pendingTag + content
            pendingTag = ""
            while (remaining.isNotEmpty()) {
                val targetTag = if (!insideThink) "<think>" else "</think>"
                val tagIdx = remaining.indexOf(targetTag)
                if (tagIdx >= 0) {
                    val before = remaining.substring(0, tagIdx)
                    if (before.isNotEmpty()) {
                        emit(
                            if (insideThink) StreamEvent.ThinkingDelta(before)
                            else StreamEvent.ContentDelta(before)
                        )
                    }
                    insideThink = !insideThink
                    remaining = remaining.substring(tagIdx + targetTag.length)
                } else {
                    // Hold back a tiny suffix if it is a prefix of <think> or </think> split across chunks
                    val partialLen = longestTagPrefixSuffix(remaining, targetTag)
                    if (partialLen > 0) {
                        val safe = remaining.substring(0, remaining.length - partialLen)
                        if (safe.isNotEmpty()) {
                            emit(
                                if (insideThink) StreamEvent.ThinkingDelta(safe)
                                else StreamEvent.ContentDelta(safe)
                            )
                        }
                        pendingTag = remaining.substring(remaining.length - partialLen)
                        remaining = ""
                    } else {
                        emit(
                            if (insideThink) StreamEvent.ThinkingDelta(remaining)
                            else StreamEvent.ContentDelta(remaining)
                        )
                        remaining = ""
                    }
                }
            }
        }

        return OpenAiSseState(
            insideThinkTag = insideThink,
            pendingTagBuffer = pendingTag,
            finishReason = finishReason
        )
    }

    private fun longestTagPrefixSuffix(text: String, tag: String): Int {
        val maxLen = minOf(text.length, tag.length - 1)
        for (len in maxLen downTo 1) {
            if (text.endsWith(tag.substring(0, len))) {
                return len
            }
        }
        return 0
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        return runCatching {
            val root = JSONObject(body)
            val errObj = root.optJSONObject("error")
            errObj?.let { optNonNullString(it, "message") }?.ifBlank { null }
                ?: optNonNullString(root, "message").ifBlank { null }
                ?: fallback
        }.getOrDefault(fallback)
    }

    fun inferThinking(modelId: String): Boolean {
        val id = modelId.lowercase(Locale.ROOT)
        return id.contains("thinking") ||
            id.contains("reasoner") ||
            id.contains("reasoning") ||
            id.contains("-r1") ||
            id.contains("deepseek-r") ||
            id.contains("qwq") ||
            id.contains("qwen3") ||
            id.contains("qwen-3") ||
            id.contains("qwen4") ||
            id.contains("qwen-4") ||
            id.contains("glm-4.5") ||
            id.contains("glm-4.6") ||
            id.contains("glm-5") ||
            id.contains("kimi-k2") ||
            id.contains("magistral") ||
            id.contains("minimax-m") ||
            id.contains("hermes-4") ||
            id.contains("nemotron-ultra") ||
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
