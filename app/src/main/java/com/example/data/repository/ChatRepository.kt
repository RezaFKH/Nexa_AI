package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.backup.BackupConversationEntry
import com.example.data.backup.BackupConversationMetadata
import com.example.data.backup.BackupMessageEntry
import com.example.data.backup.ConversationBackupManager
import com.example.data.backup.NexaConversationBackup
import com.example.data.backup.ParsedBackupPreview
import com.example.data.backup.RestoreConflictMode
import com.example.data.backup.RestoreSummary
import com.example.data.local.ConversationDao
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageDao
import com.example.data.local.MessageEntity
import com.example.data.local.ModelEntity
import com.example.data.local.PreferencesStore
import com.example.data.local.ProviderDao
import com.example.data.local.ProviderEntity
import com.example.data.local.SkillDao
import com.example.data.local.SkillEntity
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
import com.example.data.remote.AcademicResearchClient
import com.example.data.remote.BackendApiClient
import com.example.data.remote.LlmGateway
import com.example.data.remote.ResearchContext
import com.example.data.remote.StreamEvent
import com.example.data.remote.WebSearchClient
import com.example.data.remote.WebSearchContext
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID

class ChatRepository(
    private val providerDao: ProviderDao,
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val skillDao: SkillDao,
    val preferencesStore: PreferencesStore,
    private val llmGateway: LlmGateway,
    private val academicResearchClient: AcademicResearchClient,
    private val backendApiClient: BackendApiClient,
    private val moshi: Moshi,
    private val webSearchClient: WebSearchClient = WebSearchClient(okhttp3.OkHttpClient())
) {
    private val attachmentListType = Types.newParameterizedType(List::class.java, ChatAttachment::class.java)
    private val attachmentAdapter = moshi.adapter<List<ChatAttachment>>(attachmentListType)
    private val groundingListType = Types.newParameterizedType(List::class.java, GroundingSource::class.java)
    private val groundingAdapter = moshi.adapter<List<GroundingSource>>(groundingListType)
    private val backupManager = ConversationBackupManager(moshi)

    fun observeProvidersWithModels(): Flow<List<ProviderWithModels>> =
        providerDao.observeProvidersWithModels().map { list ->
            list.map { item ->
                ProviderWithModels(
                    provider = AiProvider(
                        id = item.provider.id,
                        name = item.provider.name,
                        providerType = ProviderType.fromString(item.provider.providerType),
                        baseUrl = item.provider.baseUrl,
                        apiKey = item.provider.apiKey,
                        apiKeyHint = item.provider.apiKeyHint,
                        isActive = item.provider.isActive,
                        createdAt = item.provider.createdAt
                    ),
                    models = item.models.map { m ->
                        AiModel(
                            id = m.id,
                            providerId = m.providerId,
                            modelId = m.modelId,
                            displayName = m.displayName,
                            supportsThinking = m.supportsThinking,
                            supportsVision = m.supportsVision,
                            supportsFiles = m.supportsFiles,
                            supportsSearchGrounding = m.supportsSearchGrounding,
                            contextWindow = m.contextWindow
                        )
                    }.sortedWith(
                        compareByDescending<AiModel> { it.modelId.equals("gemini-4-hydrogen", ignoreCase = true) }
                            .thenByDescending { it.supportsThinking }
                            .thenBy { it.displayName }
                    )
                )
            }
        }

    fun observeConversations(): Flow<List<ChatConversation>> =
        conversationDao.observeConversations().map { list ->
            list.map { c ->
                ChatConversation(
                    id = c.id,
                    title = c.title,
                    providerId = c.providerId,
                    modelId = c.modelId,
                    thinkModeEnabled = c.thinkModeEnabled,
                    isPinned = c.isPinned,
                    createdAt = c.createdAt,
                    updatedAt = c.updatedAt,
                    previewText = c.previewText
                )
            }
        }

    fun observeConversationsMatching(query: String): Flow<List<ChatConversation>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return observeConversations()
        val escaped = escapeSqlLike(trimmed)
        return conversationDao.searchConversations(escaped).map { list ->
            list.map { c ->
                ChatConversation(
                    id = c.id,
                    title = c.title,
                    providerId = c.providerId,
                    modelId = c.modelId,
                    thinkModeEnabled = c.thinkModeEnabled,
                    isPinned = c.isPinned,
                    createdAt = c.createdAt,
                    updatedAt = c.updatedAt,
                    previewText = c.previewText
                )
            }
        }
    }

    fun observeMatchingMessageSnippets(query: String): Flow<Map<String, String>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return flowOf(emptyMap())
        val escaped = escapeSqlLike(trimmed)
        return messageDao.observeMatchingSnippets(escaped).map { rows ->
            val result = linkedMapOf<String, String>()
            for (row in rows) {
                if (!result.containsKey(row.conversationId)) {
                    result[row.conversationId] = extractMatchSnippet(row.content, trimmed)
                }
            }
            result
        }
    }

    suspend fun searchAcademicResearch(query: String): ResearchContext =
        academicResearchClient.search(query)

    suspend fun searchWeb(query: String): WebSearchContext =
        webSearchClient.search(query)

    private fun escapeSqlLike(raw: String): String =
        raw.replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")

    private fun extractMatchSnippet(content: String, query: String): String {
        val singleLine = content.replace(Regex("\\s+"), " ").trim()
        val idx = singleLine.indexOf(query, ignoreCase = true)
        if (idx < 0) return singleLine.take(90)
        val start = (idx - 28).coerceAtLeast(0)
        val end = (idx + query.length + 52).coerceAtMost(singleLine.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < singleLine.length) "…" else ""
        return prefix + singleLine.substring(start, end) + suffix
    }

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        messageDao.observeMessages(conversationId).map { list ->
            list.map { m ->
                val attachments = runCatching {
                    attachmentAdapter.fromJson(m.attachmentsJson).orEmpty()
                }.getOrDefault(emptyList())
                val groundingSources = runCatching {
                    groundingAdapter.fromJson(m.groundingSourcesJson).orEmpty()
                }.getOrDefault(emptyList())
                ChatMessage(
                    id = m.id,
                    conversationId = m.conversationId,
                    role = if (m.role == "USER") MessageRole.USER else MessageRole.ASSISTANT,
                    content = m.content,
                    thinkingContent = m.thinkingContent,
                    modelId = m.modelId,
                    providerName = m.providerName,
                    skillCommand = m.skillCommand,
                    attachments = attachments,
                    groundingSources = groundingSources,
                    errorMessage = m.errorMessage,
                    createdAt = m.createdAt
                )
            }
        }

    fun observeSkills(): Flow<List<LlmSkill>> =
        skillDao.observeSkills().map { list ->
            list.map { s ->
                LlmSkill(
                    id = s.id,
                    commandName = s.commandName,
                    title = s.title,
                    description = s.description,
                    systemInstructions = s.systemInstructions,
                    createdAt = s.createdAt,
                    updatedAt = s.updatedAt
                )
            }
        }

    suspend fun seedStarterSkillsIfNeeded() {
        if (preferencesStore.skillsSeeded.first()) return
        val existing = skillDao.getSkillsOnce()
        if (existing.isEmpty()) {
            val now = System.currentTimeMillis()
            skillDao.upsertSkills(
                listOf(
                    SkillEntity(
                        id = UUID.randomUUID().toString(),
                        commandName = "summarize",
                        title = "Executive Summarizer",
                        description = "Distill long content into crisp bullet points and action items",
                        systemInstructions = "You are an expert executive summarizer. Produce a concise TL;DR followed by structured key takeaways and actionable next steps.",
                        createdAt = now,
                        updatedAt = now
                    ),
                    SkillEntity(
                        id = UUID.randomUUID().toString(),
                        commandName = "code_review",
                        title = "Senior Code Reviewer",
                        description = "Audit code for bugs, security risks, performance, and clean architecture",
                        systemInstructions = "You are a principal software engineer performing a thorough code review. Identify bugs, edge cases, security issues, and concrete refactoring suggestions with concise examples.",
                        createdAt = now,
                        updatedAt = now
                    ),
                    SkillEntity(
                        id = UUID.randomUUID().toString(),
                        commandName = "persian_pro",
                        title = "Persian Translator & Editor",
                        description = "Translate or polish text into natural, fluent Persian",
                        systemInstructions = "You are an expert Persian (Farsi) translator and editor. Respond in natural, fluent, idiomatic Persian while preserving technical accuracy.",
                        createdAt = now,
                        updatedAt = now
                    )
                )
            )
        }
        preferencesStore.markSkillsSeeded()
    }

    fun sanitizeSkillCommand(raw: String): String {
        return raw.trim()
            .removePrefix("/")
            .replace(Regex("\\s+"), "_")
            .replace(Regex("[^\\p{L}\\p{N}_-]"), "")
    }

    suspend fun saveSkill(
        existingId: String?,
        commandName: String,
        title: String,
        description: String,
        systemInstructions: String
    ): Result<LlmSkill> {
        val cleanCmd = sanitizeSkillCommand(commandName)
        if (cleanCmd.isBlank() || title.isBlank() || systemInstructions.isBlank()) {
            return Result.failure(IllegalArgumentException("Command name, title, and instructions are required."))
        }
        val now = System.currentTimeMillis()
        val skill = LlmSkill(
            id = existingId ?: UUID.randomUUID().toString(),
            commandName = cleanCmd,
            title = title.trim(),
            description = description.trim(),
            systemInstructions = systemInstructions.trim(),
            createdAt = now,
            updatedAt = now
        )
        val backendEnabled = preferencesStore.backendEnabled.first()
        val backendUrl = preferencesStore.backendUrl.first()
        val finalSkill = if (backendEnabled && backendUrl.isNotBlank()) {
            backendApiClient.upsertSkill(backendUrl, skill).getOrDefault(skill)
        } else {
            skill
        }
        skillDao.upsertSkill(
            SkillEntity(
                id = finalSkill.id,
                commandName = finalSkill.commandName,
                title = finalSkill.title,
                description = finalSkill.description,
                systemInstructions = finalSkill.systemInstructions,
                createdAt = finalSkill.createdAt,
                updatedAt = finalSkill.updatedAt
            )
        )
        return Result.success(finalSkill)
    }

    suspend fun deleteSkill(skillId: String) {
        skillDao.deleteSkill(skillId)
        if (preferencesStore.backendEnabled.first()) {
            backendApiClient.deleteSkill(preferencesStore.backendUrl.first(), skillId)
        }
    }

    suspend fun addProviderAndFetchModels(
        name: String,
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String
    ): Result<ProviderWithModels> {
        val backendEnabled = preferencesStore.backendEnabled.first()
        val backendUrl = preferencesStore.backendUrl.first()

        if (backendEnabled && backendUrl.isNotBlank()) {
            val remote = backendApiClient.addProvider(backendUrl, name, providerType, baseUrl, apiKey)
            if (remote.isSuccess) {
                val pwm = remote.getOrThrow()
                saveProviderLocally(pwm.provider, pwm.models)
                ensureActiveSelection(pwm.provider.id, pwm.models)
                return Result.success(pwm)
            }
            return remote
        }

        val discovered = llmGateway.fetchModels(providerType, baseUrl, apiKey)
        if (discovered.isFailure) {
            return Result.failure(discovered.exceptionOrNull() ?: Exception("Failed to verify API key"))
        }

        val providerId = llmGateway.newId()
        val models = llmGateway.buildModelsForProvider(providerId, discovered.getOrThrow())
        val provider = AiProvider(
            id = providerId,
            name = name.ifBlank { providerType.displayName },
            providerType = providerType,
            baseUrl = baseUrl.trim().trimEnd('/'),
            apiKey = apiKey.trim(),
            apiKeyHint = llmGateway.maskKey(apiKey),
            isActive = true,
            createdAt = System.currentTimeMillis()
        )

        saveProviderLocally(provider, models)
        ensureActiveSelection(providerId, models)
        return Result.success(ProviderWithModels(provider, models))
    }

    suspend fun updateProviderAndFetchModels(
        provider: AiProvider,
        name: String,
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String
    ): Result<ProviderWithModels> {
        val cleanName = name.trim().ifBlank { providerType.displayName }
        val cleanBaseUrl = baseUrl.trim().trimEnd('/').ifBlank { providerType.defaultBaseUrl }
        val cleanKey = apiKey.trim()

        val discovered = llmGateway.fetchModels(providerType, cleanBaseUrl, cleanKey)
        if (discovered.isFailure) {
            return Result.failure(discovered.exceptionOrNull() ?: Exception("Failed to verify API key"))
        }

        val models = llmGateway.buildModelsForProvider(provider.id, discovered.getOrThrow())
        val updatedProvider = provider.copy(
            name = cleanName,
            providerType = providerType,
            baseUrl = cleanBaseUrl,
            apiKey = cleanKey,
            apiKeyHint = llmGateway.maskKey(cleanKey),
            isActive = true
        )

        saveProviderLocally(updatedProvider, models)

        val currentProviderId = preferencesStore.activeProviderId.first()
        val currentModelId = preferencesStore.activeModelId.first()
        if (currentProviderId == updatedProvider.id) {
            val stillValid = !currentModelId.isNullOrBlank() &&
                models.any { it.modelId == currentModelId }
            if (!stillValid) {
                val defaultModel = models.firstOrNull { it.modelId.equals("gemini-4-hydrogen", ignoreCase = true) }?.modelId
                    ?: models.firstOrNull()?.modelId
                preferencesStore.setActiveSelection(updatedProvider.id, defaultModel)
            }
        } else {
            ensureActiveSelection(updatedProvider.id, models)
        }

        return Result.success(ProviderWithModels(updatedProvider, models))
    }

    private suspend fun saveProviderLocally(provider: AiProvider, models: List<AiModel>) {
        providerDao.upsertProvider(
            ProviderEntity(
                id = provider.id,
                name = provider.name,
                providerType = provider.providerType.name,
                baseUrl = provider.baseUrl,
                apiKey = provider.apiKey,
                apiKeyHint = provider.apiKeyHint,
                isActive = provider.isActive,
                createdAt = provider.createdAt
            )
        )
        providerDao.replaceProviderModels(
            provider.id,
            models.map { m ->
                ModelEntity(
                    id = m.id,
                    providerId = provider.id,
                    modelId = m.modelId,
                    displayName = m.displayName,
                    supportsThinking = m.supportsThinking,
                    supportsVision = m.supportsVision,
                    supportsFiles = m.supportsFiles,
                    supportsSearchGrounding = m.supportsSearchGrounding,
                    contextWindow = m.contextWindow
                )
            }
        )
    }

    private suspend fun ensureActiveSelection(providerId: String, models: List<AiModel>) {
        val currentProvider = preferencesStore.activeProviderId.first()
        val currentModel = preferencesStore.activeModelId.first()
        if (currentProvider.isNullOrBlank() || currentModel.isNullOrBlank()) {
            val defaultModel = models.firstOrNull { it.modelId.equals("gemini-4-hydrogen", ignoreCase = true) }?.modelId
                ?: models.firstOrNull()?.modelId
            preferencesStore.setActiveSelection(providerId, defaultModel)
        }
    }

    suspend fun refreshModels(provider: AiProvider): Result<List<AiModel>> {
        val backendEnabled = preferencesStore.backendEnabled.first()
        val backendUrl = preferencesStore.backendUrl.first()

        if (backendEnabled && backendUrl.isNotBlank() && provider.apiKey.isBlank()) {
            val remote = backendApiClient.refreshProviderModels(backendUrl, provider.id)
            if (remote.isSuccess) {
                val models = remote.getOrThrow()
                providerDao.replaceProviderModels(
                    provider.id,
                    models.map { m ->
                        ModelEntity(
                            id = m.id,
                            providerId = provider.id,
                            modelId = m.modelId,
                            displayName = m.displayName,
                            supportsThinking = m.supportsThinking,
                            supportsVision = m.supportsVision,
                            supportsFiles = m.supportsFiles,
                            supportsSearchGrounding = m.supportsSearchGrounding,
                            contextWindow = m.contextWindow
                        )
                    }
                )
            }
            return remote
        }

        val discovered = llmGateway.fetchModels(provider.providerType, provider.baseUrl, provider.apiKey)
        if (discovered.isFailure) {
            return Result.failure(discovered.exceptionOrNull() ?: Exception("Refresh failed"))
        }
        val models = llmGateway.buildModelsForProvider(provider.id, discovered.getOrThrow())
        providerDao.replaceProviderModels(
            provider.id,
            models.map { m ->
                ModelEntity(
                    id = m.id,
                    providerId = provider.id,
                    modelId = m.modelId,
                    displayName = m.displayName,
                    supportsThinking = m.supportsThinking,
                    supportsVision = m.supportsVision,
                    supportsFiles = m.supportsFiles,
                    supportsSearchGrounding = m.supportsSearchGrounding,
                    contextWindow = m.contextWindow
                )
            }
        )
        return Result.success(models)
    }

    suspend fun deleteProvider(providerId: String) {
        val backendEnabled = preferencesStore.backendEnabled.first()
        val backendUrl = preferencesStore.backendUrl.first()
        if (backendEnabled && backendUrl.isNotBlank()) {
            backendApiClient.deleteProvider(backendUrl, providerId)
        }
        providerDao.deleteProvider(providerId)

        val currentProvider = preferencesStore.activeProviderId.first()
        if (currentProvider == providerId) {
            val remaining = providerDao.getProvidersWithModelsOnce().firstOrNull()
            preferencesStore.setActiveSelection(
                remaining?.provider?.id,
                remaining?.models?.firstOrNull()?.modelId
            )
        }
    }

    suspend fun createConversation(
        title: String,
        providerId: String?,
        modelId: String?,
        thinkMode: Boolean
    ): ChatConversation {
        val backendEnabled = preferencesStore.backendEnabled.first()
        val backendUrl = preferencesStore.backendUrl.first()
        val now = System.currentTimeMillis()

        val created = if (backendEnabled && backendUrl.isNotBlank()) {
            backendApiClient.createConversation(backendUrl, title, providerId, modelId, thinkMode).getOrNull()
        } else {
            null
        }

        val conv = created ?: ChatConversation(
            id = UUID.randomUUID().toString(),
            title = title,
            providerId = providerId,
            modelId = modelId,
            thinkModeEnabled = thinkMode,
            isPinned = false,
            createdAt = now,
            updatedAt = now
        )

        conversationDao.upsertConversation(
            ConversationEntity(
                id = conv.id,
                title = conv.title,
                providerId = conv.providerId,
                modelId = conv.modelId,
                thinkModeEnabled = conv.thinkModeEnabled,
                isPinned = conv.isPinned,
                createdAt = conv.createdAt,
                updatedAt = conv.updatedAt
            )
        )
        return conv
    }

    suspend fun renameConversation(id: String, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        conversationDao.renameConversation(id, trimmed, System.currentTimeMillis())
        if (preferencesStore.backendEnabled.first()) {
            backendApiClient.updateConversation(preferencesStore.backendUrl.first(), id, title = trimmed)
        }
    }

    suspend fun setConversationPinned(id: String, pinned: Boolean) {
        conversationDao.setPinned(id, pinned)
        if (preferencesStore.backendEnabled.first()) {
            backendApiClient.updateConversation(preferencesStore.backendUrl.first(), id, isPinned = pinned)
        }
    }

    suspend fun updateConversationModel(id: String, providerId: String?, modelId: String?, thinkMode: Boolean) {
        conversationDao.updateModelSelection(id, providerId, modelId, thinkMode, System.currentTimeMillis())
        if (preferencesStore.backendEnabled.first()) {
            backendApiClient.updateConversation(
                preferencesStore.backendUrl.first(),
                id,
                providerId = providerId,
                modelId = modelId,
                thinkMode = thinkMode
            )
        }
    }

    suspend fun deleteConversation(id: String) {
        conversationDao.deleteConversation(id)
        if (preferencesStore.backendEnabled.first()) {
            backendApiClient.deleteConversation(preferencesStore.backendUrl.first(), id)
        }
    }

    suspend fun saveMessage(message: ChatMessage, updateConversationPreview: Boolean = true) {
        // Store extracted text up to SQLite-safe 900 KB UTF-8 bytes so multi-page PDFs remain readable across turns
        val storedAttachments = message.attachments.map {
            it.copy(
                base64Data = null,
                pageImagesBase64 = emptyList(),
                extractedText = truncateTextToUtf8Bytes(it.extractedText, MAX_STORED_ATTACHMENT_UTF8_BYTES)
            )
        }
        messageDao.upsertMessage(
            MessageEntity(
                id = message.id,
                conversationId = message.conversationId,
                role = message.role.name,
                content = message.content,
                thinkingContent = message.thinkingContent,
                modelId = message.modelId,
                providerName = message.providerName,
                skillCommand = message.skillCommand,
                attachmentsJson = attachmentAdapter.toJson(storedAttachments),
                groundingSourcesJson = groundingAdapter.toJson(message.groundingSources),
                errorMessage = message.errorMessage,
                createdAt = message.createdAt
            )
        )
        if (updateConversationPreview) {
            val preview = message.content.replace("\n", " ").trim().take(90)
            conversationDao.updatePreview(
                id = message.conversationId,
                updatedAt = System.currentTimeMillis(),
                previewText = preview
            )
        }
    }

    suspend fun deleteMessage(messageId: String) {
        messageDao.deleteMessage(messageId)
    }

    suspend fun applyEditedMessage(
        editedMessage: ChatMessage,
        followingIdsToDelete: List<String>
    ) {
        val storedAttachments = editedMessage.attachments.map {
            it.copy(
                base64Data = null,
                pageImagesBase64 = emptyList(),
                extractedText = truncateTextToUtf8Bytes(it.extractedText, MAX_STORED_ATTACHMENT_UTF8_BYTES)
            )
        }
        val entity = MessageEntity(
            id = editedMessage.id,
            conversationId = editedMessage.conversationId,
            role = editedMessage.role.name,
            content = editedMessage.content,
            thinkingContent = editedMessage.thinkingContent,
            modelId = editedMessage.modelId,
            providerName = editedMessage.providerName,
            skillCommand = editedMessage.skillCommand,
            attachmentsJson = attachmentAdapter.toJson(storedAttachments),
            groundingSourcesJson = groundingAdapter.toJson(editedMessage.groundingSources),
            errorMessage = editedMessage.errorMessage,
            createdAt = editedMessage.createdAt
        )
        messageDao.replaceMessageAndDeleteFollowing(
            editedMessage = entity,
            followingIdsToDelete = followingIdsToDelete
        )
        val preview = editedMessage.content.replace("\n", " ").trim().take(90)
        conversationDao.updatePreview(
            id = editedMessage.conversationId,
            updatedAt = System.currentTimeMillis(),
            previewText = preview
        )
    }

    suspend fun streamAssistantResponse(
        conversationId: String,
        provider: AiProvider,
        model: AiModel,
        history: List<ChatMessage>,
        latestUserText: String,
        latestAttachments: List<ChatAttachment>,
        thinkMode: Boolean,
        searchGrounding: Boolean = false,
        systemPrompt: String = ""
    ): Flow<StreamEvent> {
        val backendEnabled = preferencesStore.backendEnabled.first()
        val backendUrl = preferencesStore.backendUrl.first()

        // If backend sync mode is active and provider is synced on backend (no local key or user chose backend proxy)
        return if (backendEnabled && backendUrl.isNotBlank() && provider.apiKey.isBlank()) {
            backendApiClient.streamCompletion(
                baseUrl = backendUrl,
                conversationId = conversationId,
                providerId = provider.id,
                modelId = model.modelId,
                content = latestUserText,
                attachments = latestAttachments,
                thinkMode = thinkMode,
                searchGrounding = searchGrounding,
                systemPrompt = systemPrompt,
                maxInputTokens = model.contextWindow
            )
        } else {
            llmGateway.streamChat(
                providerType = provider.providerType,
                baseUrl = provider.baseUrl,
                apiKey = provider.apiKey,
                model = model,
                history = history,
                pendingAttachments = latestAttachments,
                thinkMode = thinkMode,
                searchGrounding = searchGrounding,
                systemPrompt = systemPrompt
            )
        }
    }

    suspend fun testAndSyncBackend(baseUrl: String): Result<String> {
        val health = backendApiClient.checkHealth(baseUrl)
        if (health.isFailure) return health

        val remoteProviders = backendApiClient.fetchProviders(baseUrl).getOrNull().orEmpty()
        for (pwm in remoteProviders) {
            val existingLocal = providerDao.getProviderById(pwm.provider.id)
            val mergedProvider = pwm.provider.copy(apiKey = existingLocal?.apiKey ?: "")
            saveProviderLocally(mergedProvider, pwm.models)
        }

        val remoteChats = backendApiClient.fetchConversations(baseUrl).getOrNull().orEmpty()
        for (chat in remoteChats) {
            conversationDao.upsertConversation(
                ConversationEntity(
                    id = chat.id,
                    title = chat.title,
                    providerId = chat.providerId,
                    modelId = chat.modelId,
                    thinkModeEnabled = chat.thinkModeEnabled,
                    isPinned = chat.isPinned,
                    createdAt = chat.createdAt,
                    updatedAt = chat.updatedAt,
                    previewText = chat.previewText
                )
            )
            val msgs = backendApiClient.fetchMessages(baseUrl, chat.id).getOrNull().orEmpty()
            messageDao.upsertMessages(
                msgs.map { m ->
                    MessageEntity(
                        id = m.id,
                        conversationId = m.conversationId,
                        role = m.role.name,
                        content = m.content,
                        thinkingContent = m.thinkingContent,
                        modelId = m.modelId,
                        providerName = m.providerName,
                        attachmentsJson = "[]",
                        groundingSourcesJson = groundingAdapter.toJson(m.groundingSources),
                        createdAt = m.createdAt
                    )
                }
            )
        }

        val remoteSkills = backendApiClient.fetchSkills(baseUrl).getOrNull().orEmpty()
        if (remoteSkills.isNotEmpty()) {
            skillDao.upsertSkills(
                remoteSkills.map { s ->
                    SkillEntity(
                        id = s.id,
                        commandName = s.commandName,
                        title = s.title,
                        description = s.description,
                        systemInstructions = s.systemInstructions,
                        createdAt = s.createdAt,
                        updatedAt = s.updatedAt
                    )
                }
            )
        }

        return Result.success("${health.getOrThrow()} • Synced ${remoteProviders.size} providers, ${remoteChats.size} chats & ${remoteSkills.size} skills")
    }

    fun observeConversationMessageCounts(): Flow<Map<String, Int>> =
        messageDao.observeMessageCounts().map { rows ->
            rows.associate { it.conversationId to it.messageCount }
        }

    fun suggestedBackupFileName(selectedCount: Int, singleTitle: String? = null): String =
        backupManager.suggestedFileName(selectedCount, singleTitle)

    suspend fun buildBackupForConversations(conversationIds: List<String>): Result<NexaConversationBackup> {
        val uniqueIds = conversationIds.filter { it.isNotBlank() }.distinct()
        if (uniqueIds.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one conversation to back up."))
        }
        val conversations = conversationDao.getConversationsByIds(uniqueIds)
            .sortedWith(
                compareByDescending<ConversationEntity> { it.isPinned }
                    .thenByDescending { it.updatedAt }
            )
        if (conversations.isEmpty()) {
            return Result.failure(IllegalArgumentException("Selected conversations were not found."))
        }
        val messagesByConv = messageDao.getMessagesForConversationsOnce(uniqueIds)
            .groupBy { it.conversationId }

        val entries = conversations.map { conv ->
            val msgs = messagesByConv[conv.id].orEmpty().map { m ->
                val attachments = runCatching {
                    attachmentAdapter.fromJson(m.attachmentsJson).orEmpty()
                }.getOrDefault(emptyList()).map { att ->
                    att.copy(
                        base64Data = null,
                        pageImagesBase64 = emptyList(),
                        extractedText = truncateTextToUtf8Bytes(att.extractedText, MAX_STORED_ATTACHMENT_UTF8_BYTES)
                    )
                }
                val sources = runCatching {
                    groundingAdapter.fromJson(m.groundingSourcesJson).orEmpty()
                }.getOrDefault(emptyList())

                BackupMessageEntry(
                    id = m.id,
                    role = m.role,
                    content = m.content,
                    thinkingContent = m.thinkingContent,
                    modelId = m.modelId,
                    providerName = m.providerName,
                    skillCommand = m.skillCommand,
                    attachments = attachments,
                    groundingSources = sources,
                    errorMessage = m.errorMessage,
                    createdAt = m.createdAt
                )
            }
            BackupConversationEntry(
                conversation = BackupConversationMetadata(
                    id = conv.id,
                    title = conv.title,
                    providerId = conv.providerId,
                    modelId = conv.modelId,
                    thinkModeEnabled = conv.thinkModeEnabled,
                    isPinned = conv.isPinned,
                    createdAt = conv.createdAt,
                    updatedAt = conv.updatedAt,
                    previewText = conv.previewText
                ),
                messages = msgs
            )
        }

        return Result.success(
            NexaConversationBackup(
                exportedAt = System.currentTimeMillis(),
                conversations = entries
            )
        )
    }

    suspend fun exportBackupToUri(
        context: Context,
        uri: Uri,
        conversationIds: List<String>
    ): Result<Int> {
        val backupResult = buildBackupForConversations(conversationIds)
        if (backupResult.isFailure) {
            return Result.failure(backupResult.exceptionOrNull() ?: Exception("Failed to prepare backup"))
        }
        val backup = backupResult.getOrThrow()
        val json = backupManager.encodeBackup(backup)
        return withContext(Dispatchers.IO) {
            runCatching {
                val out = context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Could not open backup destination for writing.")
                out.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                backup.conversations.size
            }
        }
    }

    suspend fun inspectBackupFromUri(
        context: Context,
        uri: Uri
    ): Result<ParsedBackupPreview> {
        val rawJsonResult = withContext(Dispatchers.IO) {
            runCatching {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Could not open selected backup file.")
                input.use { stream ->
                    val bytes = stream.readBytes()
                    if (bytes.size > 50 * 1024 * 1024) {
                        throw IllegalArgumentException("Backup file is too large (max 50 MB).")
                    }
                    bytes.toString(Charsets.UTF_8)
                }
            }
        }
        if (rawJsonResult.isFailure) {
            return Result.failure(rawJsonResult.exceptionOrNull() ?: Exception("Could not read file"))
        }

        val decoded = backupManager.decodeBackup(rawJsonResult.getOrThrow())
        if (decoded.isFailure) {
            return Result.failure(decoded.exceptionOrNull() ?: Exception("Invalid backup file"))
        }
        val backup = decoded.getOrThrow()
        val ids = backup.conversations.map { it.conversation.id }
        val existingIds = if (ids.isEmpty()) emptySet() else conversationDao.getExistingIds(ids).toSet()
        return Result.success(ParsedBackupPreview(backup = backup, existingConversationIds = existingIds))
    }

    suspend fun restoreBackupEntries(
        entries: List<BackupConversationEntry>,
        conflictMode: RestoreConflictMode,
        copyTitleSuffix: String = "(Restored)"
    ): Result<RestoreSummary> {
        if (entries.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one conversation to restore."))
        }
        return runCatching {
            val ids = entries.map { it.conversation.id }.distinct()
            val existingIds = if (ids.isEmpty()) emptySet() else conversationDao.getExistingIds(ids).toSet()

            var restoredCount = 0
            var skippedCount = 0
            var restoredMessages = 0

            for (entry in entries) {
                val meta = entry.conversation
                val exists = meta.id in existingIds
                if (exists && conflictMode == RestoreConflictMode.SKIP_EXISTING) {
                    skippedCount++
                    continue
                }

                val targetConvId: String
                val targetTitle: String
                if (exists && conflictMode == RestoreConflictMode.KEEP_AS_COPY) {
                    targetConvId = UUID.randomUUID().toString()
                    targetTitle = "${meta.title.ifBlank { "Conversation" }} $copyTitleSuffix".trim()
                } else {
                    targetConvId = meta.id
                    targetTitle = meta.title.ifBlank { "Conversation" }
                    if (exists && conflictMode == RestoreConflictMode.OVERWRITE_EXISTING) {
                        messageDao.deleteMessagesForConversation(targetConvId)
                    }
                }

                val fallbackPreview = entry.messages.lastOrNull()?.content
                    ?.replace("\n", " ")
                    ?.trim()
                    ?.take(90)
                    .orEmpty()

                val now = System.currentTimeMillis()
                conversationDao.upsertConversation(
                    ConversationEntity(
                        id = targetConvId,
                        title = targetTitle,
                        providerId = meta.providerId,
                        modelId = meta.modelId,
                        thinkModeEnabled = meta.thinkModeEnabled,
                        isPinned = meta.isPinned,
                        createdAt = if (meta.createdAt > 0L) meta.createdAt else now,
                        updatedAt = if (meta.updatedAt > 0L) meta.updatedAt else now,
                        previewText = meta.previewText.ifBlank { fallbackPreview }
                    )
                )

                val msgEntities = entry.messages.mapIndexed { idx, m ->
                    val normalizedRole = if (m.role.equals("USER", ignoreCase = true)) {
                        MessageRole.USER.name
                    } else {
                        MessageRole.ASSISTANT.name
                    }
                    val targetMsgId = if (exists && conflictMode == RestoreConflictMode.KEEP_AS_COPY) {
                        UUID.randomUUID().toString()
                    } else {
                        m.id.ifBlank { UUID.randomUUID().toString() }
                    }
                    MessageEntity(
                        id = targetMsgId,
                        conversationId = targetConvId,
                        role = normalizedRole,
                        content = m.content,
                        thinkingContent = m.thinkingContent,
                        modelId = m.modelId,
                        providerName = m.providerName,
                        skillCommand = m.skillCommand,
                        attachmentsJson = attachmentAdapter.toJson(
                            m.attachments.map {
                                it.copy(
                                    base64Data = null,
                                    pageImagesBase64 = emptyList(),
                                    extractedText = truncateTextToUtf8Bytes(it.extractedText, MAX_STORED_ATTACHMENT_UTF8_BYTES)
                                )
                            }
                        ),
                        groundingSourcesJson = groundingAdapter.toJson(m.groundingSources),
                        errorMessage = m.errorMessage,
                        createdAt = if (m.createdAt > 0L) m.createdAt else now + idx
                    )
                }
                if (msgEntities.isNotEmpty()) {
                    messageDao.upsertMessages(msgEntities)
                }
                restoredCount++
                restoredMessages += msgEntities.size
            }

            RestoreSummary(
                restoredCount = restoredCount,
                skippedCount = skippedCount,
                messageCount = restoredMessages
            )
        }
    }

    private fun truncateTextToUtf8Bytes(text: String?, maxBytes: Int): String? {
        if (text == null) return null
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        var byteCount = 0
        var endIdx = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val cpBytes = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (byteCount + cpBytes > maxBytes) break
            byteCount += cpBytes
            endIdx = i + charCount
            i += charCount
        }
        return text.substring(0, endIdx) + "\n...[truncated at local storage limit]"
    }

    companion object {
        private const val MAX_STORED_ATTACHMENT_UTF8_BYTES = 900_000
    }
}
