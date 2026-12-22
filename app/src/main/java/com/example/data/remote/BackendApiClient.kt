package com.example.data.remote

import com.example.data.model.AiModel
import com.example.data.model.AiProvider
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatConversation
import com.example.data.model.ChatMessage
import com.example.data.model.GroundingSource
import com.example.data.model.LlmSkill
import com.example.data.model.MessageRole
import com.example.data.model.ProviderType
import com.example.data.model.ProviderWithModels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class BackendApiClient(private val okHttpClient: OkHttpClient) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun checkHealth(baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${baseUrl.trimEnd('/')}/health"
            val req = Request.Builder().url(url).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Backend HTTP ${resp.code}")
                val obj = JSONObject(body)
                val db = obj.optString("database", "postgresql")
                "Connected to Node.js + $db"
            }
        }
    }

    suspend fun fetchProviders(baseUrl: String): Result<List<ProviderWithModels>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl.trimEnd('/')}/api/providers").get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Failed to load providers (${resp.code})")
                val root = JSONObject(body)
                val arr = root.optJSONArray("providers") ?: JSONArray()
                (0 until arr.length()).map { i -> parseProviderWithModels(arr.getJSONObject(i)) }
            }
        }
    }

    suspend fun addProvider(
        baseUrl: String,
        name: String,
        providerType: ProviderType,
        providerBaseUrl: String,
        apiKey: String
    ): Result<ProviderWithModels> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("name", name)
                .put("provider_type", providerType.name)
                .put("base_url", providerBaseUrl)
                .put("api_key", apiKey)
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/providers")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching { JSONObject(body).optString("error") }.getOrNull()
                    throw IOException(err?.ifBlank { null } ?: "Backend error ${resp.code}")
                }
                val root = JSONObject(body)
                parseProviderWithModels(root.getJSONObject("provider"), rawApiKey = apiKey)
            }
        }
    }

    suspend fun refreshProviderModels(baseUrl: String, providerId: String): Result<List<AiModel>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/providers/$providerId/refresh-models")
                    .post("{}".toRequestBody(jsonMedia))
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IOException("Refresh failed (${resp.code})")
                    val arr = JSONObject(body).optJSONArray("models") ?: JSONArray()
                    (0 until arr.length()).map { parseModel(arr.getJSONObject(it), providerId) }
                }
            }
        }

    suspend fun deleteProvider(baseUrl: String, providerId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/providers/$providerId")
                .delete()
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) throw IOException("Delete failed (${resp.code})")
            }
        }
    }

    suspend fun fetchConversations(baseUrl: String): Result<List<ChatConversation>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl.trimEnd('/')}/api/chats").get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Load chats failed (${resp.code})")
                val arr = JSONObject(body).optJSONArray("conversations") ?: JSONArray()
                (0 until arr.length()).map { parseConversation(arr.getJSONObject(it)) }
            }
        }
    }

    suspend fun createConversation(
        baseUrl: String,
        title: String,
        providerId: String?,
        modelId: String?,
        thinkMode: Boolean
    ): Result<ChatConversation> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("title", title)
                .put("provider_id", providerId)
                .put("model_id", modelId)
                .put("think_mode_enabled", thinkMode)
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/chats")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Create chat failed (${resp.code})")
                parseConversation(JSONObject(body).getJSONObject("conversation"))
            }
        }
    }

    suspend fun updateConversation(
        baseUrl: String,
        id: String,
        title: String? = null,
        isPinned: Boolean? = null,
        providerId: String? = null,
        modelId: String? = null,
        thinkMode: Boolean? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                title?.let { put("title", it) }
                isPinned?.let { put("is_pinned", it) }
                providerId?.let { put("provider_id", it) }
                modelId?.let { put("model_id", it) }
                thinkMode?.let { put("think_mode_enabled", it) }
            }
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/chats/$id")
                .patch(payload.toString().toRequestBody(jsonMedia))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Update chat failed (${resp.code})")
            }
        }
    }

    suspend fun deleteConversation(baseUrl: String, id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/chats/$id")
                .delete()
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) throw IOException("Delete chat failed (${resp.code})")
            }
        }
    }

    suspend fun fetchMessages(baseUrl: String, conversationId: String): Result<List<ChatMessage>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${baseUrl.trimEnd('/')}/api/chats/$conversationId/messages")
                    .get()
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IOException("Fetch messages failed (${resp.code})")
                    val arr = JSONObject(body).optJSONArray("messages") ?: JSONArray()
                    (0 until arr.length()).map { i ->
                        val obj = arr.getJSONObject(i)
                        val sourcesArr = obj.optJSONArray("grounding_sources_json") ?: JSONArray()
                        val sources = (0 until sourcesArr.length()).mapNotNull { j ->
                            val s = sourcesArr.optJSONObject(j) ?: return@mapNotNull null
                            val url = s.optString("url", "")
                            if (url.isBlank()) null else GroundingSource(s.optString("title", url), url)
                        }
                        ChatMessage(
                            id = obj.optString("id"),
                            conversationId = conversationId,
                            role = if (obj.optString("role") == "user") MessageRole.USER else MessageRole.ASSISTANT,
                            content = obj.optString("content", ""),
                            thinkingContent = obj.optString("thinking_content", ""),
                            modelId = obj.optString("model_id", ""),
                            providerName = obj.optString("provider_name", ""),
                            groundingSources = sources,
                            createdAt = parseTimestamp(obj.optString("created_at"))
                        )
                    }
                }
            }
        }

    fun streamCompletion(
        baseUrl: String,
        conversationId: String,
        providerId: String,
        modelId: String,
        content: String,
        attachments: List<ChatAttachment>,
        thinkMode: Boolean,
        searchGrounding: Boolean = false,
        systemPrompt: String = "",
        maxInputTokens: Int = 128_000
    ): Flow<StreamEvent> = callbackFlow {
        val attArr = JSONArray()
        attachments.forEach { att ->
            val pagesArr = JSONArray()
            att.pageImagesBase64.forEach { pagesArr.put(it) }
            attArr.put(
                JSONObject()
                    .put("fileName", att.fileName)
                    .put("mimeType", att.mimeType)
                    .put("sizeBytes", att.sizeBytes)
                    .put("base64Data", att.base64Data)
                    .put("extractedText", att.extractedText)
                    .put("pageImagesBase64", pagesArr)
            )
        }
        val payload = JSONObject()
            .put("provider_id", providerId)
            .put("model_id", modelId)
            .put("content", content)
            .put("attachments", attArr)
            .put("think_mode", thinkMode)
            .put("search_grounding", searchGrounding)
            .put("system_prompt", systemPrompt)
            .put("max_input_tokens", maxInputTokens)

        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/chats/$conversationId/completions")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        val streamingClient = okHttpClient.newBuilder()
            .connectTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(600, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(300, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
        val call = streamingClient.newCall(req)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    val msg = runCatching { JSONObject(errBody).optString("error").ifBlank { null } }
                        .getOrNull() ?: "Backend HTTP ${resp.code}"
                    trySend(StreamEvent.Error(msg))
                    close()
                    return@callbackFlow
                }
                val source = resp.body?.source() ?: run {
                    trySend(StreamEvent.Error("Empty stream"))
                    close()
                    return@callbackFlow
                }
                var currentEvent = "delta"
                var receivedContent = false
                var receivedThinking = false
                var receivedError = false
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (line.startsWith("event:")) {
                        currentEvent = line.removePrefix("event:").trim()
                    } else if (line.startsWith("data:")) {
                        val dataStr = line.removePrefix("data:").trim()
                        val obj = runCatching { JSONObject(dataStr) }.getOrNull() ?: continue
                        when (currentEvent) {
                            "thinking" -> {
                                val delta = if (obj.isNull("delta")) "" else obj.optString("delta", "")
                                if (delta.isNotEmpty()) {
                                    receivedThinking = true
                                    trySend(StreamEvent.ThinkingDelta(delta))
                                }
                            }
                            "delta" -> {
                                val delta = if (obj.isNull("delta")) "" else obj.optString("delta", "")
                                if (delta.isNotEmpty()) {
                                    receivedContent = true
                                    trySend(StreamEvent.ContentDelta(delta))
                                }
                            }
                            "grounding" -> {
                                val arr = obj.optJSONArray("sources") ?: JSONArray()
                                val sources = (0 until arr.length()).mapNotNull { j ->
                                    val s = arr.optJSONObject(j) ?: return@mapNotNull null
                                    val url = s.optString("url", "")
                                    if (url.isBlank()) null else GroundingSource(s.optString("title", url).ifBlank { url }, url)
                                }
                                if (sources.isNotEmpty()) trySend(StreamEvent.GroundingSources(sources))
                            }
                            "error" -> {
                                receivedError = true
                                val err = if (obj.isNull("error")) "Backend stream error" else obj.optString("error", "Backend stream error")
                                trySend(StreamEvent.Error(err.ifBlank { "Backend stream error" }))
                            }
                            "done" -> {
                                if (receivedThinking && !receivedContent && !receivedError) {
                                    receivedError = true
                                    trySend(
                                        StreamEvent.Error(
                                            "Model stopped after reasoning without generating a final answer (possible output length or time limit). Try regenerating without Think mode or ask it to answer directly."
                                        )
                                    )
                                }
                                trySend(StreamEvent.Completed)
                            }
                        }
                    }
                }
                if (receivedThinking && !receivedContent && !receivedError) {
                    trySend(
                        StreamEvent.Error(
                            "Stream ended during reasoning before a final answer was produced (possible output length or server timeout). Try answering without Think mode or tap Continue."
                        )
                    )
                }
                trySend(StreamEvent.Completed)
            }
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                val msg = when (e) {
                    is java.net.SocketTimeoutException -> "Connection timed out waiting for the model to respond. Large documents can take longer on reasoning models."
                    else -> e.message ?: "Backend streaming failed"
                }
                trySend(StreamEvent.Error(msg))
            }
        } finally {
            close()
        }

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    suspend fun fetchSkills(baseUrl: String): Result<List<LlmSkill>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${baseUrl.trimEnd('/')}/api/skills").get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Load skills failed (${resp.code})")
                val arr = JSONObject(body).optJSONArray("skills") ?: JSONArray()
                (0 until arr.length()).map { i -> parseSkill(arr.getJSONObject(i)) }
            }
        }
    }

    suspend fun upsertSkill(baseUrl: String, skill: LlmSkill): Result<LlmSkill> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("command_name", skill.commandName)
                .put("title", skill.title)
                .put("description", skill.description)
                .put("system_instructions", skill.systemInstructions)
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/skills")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("Save skill failed (${resp.code})")
                parseSkill(JSONObject(body).getJSONObject("skill"))
            }
        }
    }

    suspend fun deleteSkill(baseUrl: String, skillId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/skills/$skillId")
                .delete()
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) throw IOException("Delete skill failed (${resp.code})")
            }
        }
    }

    private fun parseSkill(obj: JSONObject): LlmSkill {
        return LlmSkill(
            id = obj.getString("id"),
            commandName = obj.getString("command_name"),
            title = obj.getString("title"),
            description = obj.optString("description", ""),
            systemInstructions = obj.getString("system_instructions"),
            createdAt = parseTimestamp(obj.optString("created_at")),
            updatedAt = parseTimestamp(obj.optString("updated_at"))
        )
    }

    private fun parseProviderWithModels(obj: JSONObject, rawApiKey: String = ""): ProviderWithModels {
        val providerId = obj.getString("id")
        val provider = AiProvider(
            id = providerId,
            name = obj.getString("name"),
            providerType = ProviderType.fromString(obj.optString("provider_type")),
            baseUrl = obj.getString("base_url"),
            apiKey = rawApiKey,
            apiKeyHint = obj.optString("api_key_hint", "••••••••"),
            isActive = obj.optBoolean("is_active", true),
            createdAt = parseTimestamp(obj.optString("created_at"))
        )
        val modelsArr = obj.optJSONArray("models") ?: JSONArray()
        val models = (0 until modelsArr.length()).map { parseModel(modelsArr.getJSONObject(it), providerId) }
        return ProviderWithModels(provider, models)
    }

    private fun parseModel(obj: JSONObject, providerId: String): AiModel {
        val modelId = obj.getString("model_id")
        return AiModel(
            id = "$providerId:$modelId",
            providerId = providerId,
            modelId = modelId,
            displayName = obj.optString("display_name").ifBlank { modelId },
            supportsThinking = obj.optBoolean("supports_thinking", false),
            supportsVision = obj.optBoolean("supports_vision", false),
            supportsFiles = obj.optBoolean("supports_files", true),
            supportsSearchGrounding = obj.optBoolean("supports_search_grounding", false),
            contextWindow = obj.optInt("context_window", 128000)
        )
    }

    private fun parseConversation(obj: JSONObject): ChatConversation {
        return ChatConversation(
            id = obj.getString("id"),
            title = obj.optString("title", "New Conversation"),
            providerId = obj.optString("provider_id").ifBlank { null },
            modelId = obj.optString("model_id").ifBlank { null },
            thinkModeEnabled = obj.optBoolean("think_mode_enabled", false),
            isPinned = obj.optBoolean("is_pinned", false),
            createdAt = parseTimestamp(obj.optString("created_at")),
            updatedAt = parseTimestamp(obj.optString("updated_at"))
        )
    }

    private fun parseTimestamp(iso: String): Long {
        if (iso.isBlank()) return System.currentTimeMillis()
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in formats) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(iso)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return System.currentTimeMillis()
    }
}
