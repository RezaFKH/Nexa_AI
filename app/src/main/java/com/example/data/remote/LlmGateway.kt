package com.example.data.remote

import com.example.data.model.AiModel
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.GroundingSource
import com.example.data.model.MessageRole
import com.example.data.model.ProviderType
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
                val inputLimit = obj.optInt("inputTokenLimit", 1048576)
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
                    contextWindow = 200000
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
                val ctx = obj.optInt("context_length", obj.optInt("context_window", 128000))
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
                    history = history,
                    latestAttachments = pendingAttachments,
                    supportsThinking = model.supportsThinking,
                    thinkMode = enableThink,
                    searchGrounding = enableSearch,
                    systemPrompt = systemPrompt
                )
                ProviderType.ANTHROPIC -> buildAnthropicRequest(cleanBase, cleanKey, model.modelId, history, pendingAttachments, enableThink, systemPrompt)
                else -> buildOpenAiRequest(
                    providerType = providerType,
                    baseUrl = cleanBase,
                    apiKey = cleanKey,
                    modelId = model.modelId,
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

    private fun buildGeminiRequest(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>,
        supportsThinking: Boolean,
        thinkMode: Boolean,
        searchGrounding: Boolean,
        systemPrompt: String
    ): Request {
        val url = "$baseUrl/v1beta/models/${URLEncoder.encode(modelId, "UTF-8")}:streamGenerateContent?alt=sse&key=${URLEncoder.encode(apiKey, "UTF-8")}"
        val contents = JSONArray()
        history.forEachIndexed { idx, msg ->
            val isLastUser = idx == history.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && latestAttachments.isNotEmpty()) latestAttachments else msg.attachments
            val parts = JSONArray()
            if (msg.content.isNotBlank()) {
                parts.put(JSONObject().put("text", msg.content))
            }
            atts.forEach { att ->
                if (!att.base64Data.isNullOrBlank()) {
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
        if (systemPrompt.isNotBlank()) {
            payload.put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemPrompt.trim()))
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
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>,
        thinkMode: Boolean,
        systemPrompt: String
    ): Request {
        val url = "$baseUrl/v1/messages"
        val messages = JSONArray()
        history.forEachIndexed { idx, msg ->
            val isLastUser = idx == history.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && latestAttachments.isNotEmpty()) latestAttachments else msg.attachments
            val blocks = JSONArray()
            atts.forEach { att ->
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
                } else if (att.mimeType == "application/pdf" && !att.base64Data.isNullOrBlank()) {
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
            .put("max_tokens", if (thinkMode) 12000 else 4096)
            .put("stream", true)
            .put("messages", messages)

        if (systemPrompt.isNotBlank()) {
            payload.put("system", systemPrompt.trim())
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
        history: List<ChatMessage>,
        latestAttachments: List<ChatAttachment>,
        supportsThinking: Boolean,
        thinkMode: Boolean,
        systemPrompt: String
    ): Request {
        val url = if (baseUrl.endsWith("/v1")) "$baseUrl/chat/completions" else "$baseUrl/v1/chat/completions"
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt.trim()))
        }
        history.forEachIndexed { idx, msg ->
            val isLastUser = idx == history.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && latestAttachments.isNotEmpty()) latestAttachments else msg.attachments
            val role = if (msg.role == MessageRole.ASSISTANT) "assistant" else "user"
            if (atts.isEmpty()) {
                messages.put(JSONObject().put("role", role).put("content", msg.content))
            } else {
                val parts = JSONArray()
                if (msg.content.isNotBlank()) {
                    parts.put(JSONObject().put("type", "text").put("text", msg.content))
                }
                atts.forEach { att ->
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
                lower.startsWith("o4") || lower.contains("gpt-5") || lower.contains("gpt-6")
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
            id.contains("gpt-6") ||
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
