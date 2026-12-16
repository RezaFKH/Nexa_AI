package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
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
import com.example.data.remote.StreamEvent
import com.example.data.repository.ChatRepository
import com.example.util.AttachmentHelper
import com.example.util.ContextWindowEstimator
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

sealed class ChatToast {
    data class Resource(@StringRes val resId: Int) : ChatToast()
    data class Text(val message: String) : ChatToast()
}

data class ChatUiState(
    val providersWithModels: List<ProviderWithModels> = emptyList(),
    val conversations: List<ChatConversation> = emptyList(),
    val filteredConversations: List<ChatConversation> = emptyList(),
    val matchedSnippets: Map<String, String> = emptyMap(),
    val activeConversationId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val selectedProvider: AiProvider? = null,
    val selectedModel: AiModel? = null,
    val thinkModeEnabled: Boolean = false,
    val searchGroundingEnabled: Boolean = true,
    val researchModeEnabled: Boolean = false,
    val composerText: String = "",
    val pendingAttachments: List<ChatAttachment> = emptyList(),
    val searchQuery: String = "",
    val isGenerating: Boolean = false,
    val backendEnabled: Boolean = false,
    val backendUrl: String = "http://10.0.2.2:3000",
    val skills: List<LlmSkill> = emptyList(),
    val activeSkill: LlmSkill? = null,
    val showSlashMenu: Boolean = false,
    val matchingSlashSkills: List<LlmSkill> = emptyList(),
    val usedContextTokens: Int = 0,
    val maxContextTokens: Int = 128_000,
    val contextUsageFraction: Float = 0f
)

private data class StreamingState(
    val message: ChatMessage? = null,
    val isGenerating: Boolean = false
)

class ChatViewModel(private val repository: ChatRepository) : ViewModel() {

    private val _activeConversationId = MutableStateFlow<String?>(null)
    private val _composerText = MutableStateFlow("")
    private val _pendingAttachments = MutableStateFlow<List<ChatAttachment>>(emptyList())
    private val _searchQuery = MutableStateFlow("")
    private val _streamingState = MutableStateFlow(StreamingState())
    private val _activeSkill = MutableStateFlow<LlmSkill?>(null)

    private val _toastEvents = MutableSharedFlow<ChatToast>()
    val toastEvents: SharedFlow<ChatToast> = _toastEvents.asSharedFlow()

    private var streamingJob: Job? = null

    init {
        viewModelScope.launch {
            repository.seedStarterSkillsIfNeeded()
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val persistedMessagesWithTokens = _activeConversationId.flatMapLatest { id ->
        if (id == null) flowOf(emptyList<ChatMessage>() to 0)
        else repository.observeMessages(id).map { list ->
            list to ContextWindowEstimator.calculateMessagesTokens(list)
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val searchedConversations = _searchQuery.flatMapLatest { q ->
        repository.observeConversationsMatching(q)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val matchedMessageSnippets = _searchQuery.flatMapLatest { q ->
        repository.observeMatchingMessageSnippets(q)
    }

    val uiState: StateFlow<ChatUiState> = combine<Any?, ChatUiState>(
        repository.observeProvidersWithModels(),
        repository.observeConversations(),
        searchedConversations,
        matchedMessageSnippets,
        persistedMessagesWithTokens,
        _activeConversationId,
        _streamingState,
        _composerText,
        _pendingAttachments,
        _searchQuery,
        repository.preferencesStore.activeProviderId,
        repository.preferencesStore.activeModelId,
        repository.preferencesStore.thinkMode,
        repository.preferencesStore.searchGrounding,
        repository.preferencesStore.researchMode,
        repository.preferencesStore.backendEnabled,
        repository.preferencesStore.backendUrl,
        repository.observeSkills(),
        _activeSkill
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val providers = values[0] as List<ProviderWithModels>
        @Suppress("UNCHECKED_CAST")
        val conversations = values[1] as List<ChatConversation>
        @Suppress("UNCHECKED_CAST")
        val filteredConvs = values[2] as List<ChatConversation>
        @Suppress("UNCHECKED_CAST")
        val snippets = values[3] as Map<String, String>
        @Suppress("UNCHECKED_CAST")
        val dbPair = values[4] as Pair<List<ChatMessage>, Int>
        val dbMessages = dbPair.first
        val persistedTokens = dbPair.second
        val activeConvId = values[5] as String?
        val streamingState = values[6] as StreamingState
        val streamingMsg = streamingState.message
        val generating = streamingState.isGenerating
        val composer = values[7] as String
        @Suppress("UNCHECKED_CAST")
        val attachments = values[8] as List<ChatAttachment>
        val query = values[9] as String
        val prefProviderId = values[10] as String?
        val prefModelId = values[11] as String?
        val prefThink = values[12] as Boolean
        val prefSearchGrounding = values[13] as Boolean
        val prefResearchMode = values[14] as Boolean
        val backendEnabled = values[15] as Boolean
        val backendUrl = values[16] as String
        @Suppress("UNCHECKED_CAST")
        val skills = values[17] as List<LlmSkill>
        val activeSkill = values[18] as LlmSkill?

        val activeConv = conversations.firstOrNull { it.id == activeConvId }
        val targetProviderId = activeConv?.providerId ?: prefProviderId
        val targetModelId = activeConv?.modelId ?: prefModelId

        val selectedPwm = providers.firstOrNull { it.provider.id == targetProviderId }
            ?: providers.firstOrNull()
        val selectedModel = selectedPwm?.models?.firstOrNull { it.modelId == targetModelId }
            ?: selectedPwm?.models?.firstOrNull()

        val activeStreamingForConv = if (streamingMsg != null && streamingMsg.conversationId == activeConvId) {
            streamingMsg
        } else {
            null
        }
        val alreadyPersisted = activeStreamingForConv != null &&
            dbMessages.any { it.id == activeStreamingForConv.id }

        val combinedMessages = if (activeStreamingForConv != null) {
            dbMessages.filterNot { it.id == activeStreamingForConv.id } + activeStreamingForConv
        } else {
            dbMessages
        }

        val effectiveThink = (activeConv?.thinkModeEnabled ?: prefThink) &&
            (selectedModel?.supportsThinking == true)
        val effectiveSearch = prefSearchGrounding && (selectedModel != null)

        val trimmedStart = composer.trimStart()
        val slashToken = if (trimmedStart.startsWith("/") && !trimmedStart.contains(" ") && !trimmedStart.contains("\n")) {
            trimmedStart.removePrefix("/")
        } else {
            null
        }
        val showSlash = slashToken != null
        val matchingSkills = if (slashToken != null) {
            if (slashToken.isEmpty()) skills
            else skills.filter {
                it.commandName.contains(slashToken, ignoreCase = true) ||
                    it.title.contains(slashToken, ignoreCase = true)
            }
        } else {
            emptyList()
        }

        val resolvedActiveSkill = activeSkill?.let { current ->
            skills.firstOrNull { it.id == current.id } ?: current
        }

        val contextUsage = ContextWindowEstimator.calculateUsageFromPersisted(
            persistedTokens = persistedTokens,
            streamingMessage = if (alreadyPersisted) null else activeStreamingForConv,
            draftText = composer,
            pendingAttachments = attachments,
            activeSkill = resolvedActiveSkill,
            modelContextWindow = selectedModel?.contextWindow
        )

        ChatUiState(
            providersWithModels = providers,
            conversations = conversations,
            filteredConversations = filteredConvs,
            matchedSnippets = snippets,
            activeConversationId = activeConvId,
            messages = combinedMessages,
            selectedProvider = selectedPwm?.provider,
            selectedModel = selectedModel,
            thinkModeEnabled = effectiveThink,
            searchGroundingEnabled = effectiveSearch,
            researchModeEnabled = prefResearchMode,
            composerText = composer,
            pendingAttachments = attachments,
            searchQuery = query,
            isGenerating = generating,
            backendEnabled = backendEnabled,
            backendUrl = backendUrl,
            skills = skills,
            activeSkill = resolvedActiveSkill,
            showSlashMenu = showSlash,
            matchingSlashSkills = matchingSkills,
            usedContextTokens = contextUsage.usedTokens,
            maxContextTokens = contextUsage.maxTokens,
            contextUsageFraction = contextUsage.fraction
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ChatUiState()
    )

    fun onComposerTextChange(text: String) {
        val trimmedStart = text.trimStart()
        if (trimmedStart.startsWith("/")) {
            val firstSpace = trimmedStart.indexOf(' ')
            if (firstSpace > 1) {
                val cmdCandidate = trimmedStart.substring(1, firstSpace)
                val matched = uiState.value.skills.firstOrNull {
                    it.commandName.equals(cmdCandidate, ignoreCase = true)
                }
                if (matched != null) {
                    _activeSkill.value = matched
                    _composerText.value = trimmedStart.substring(firstSpace + 1)
                    return
                }
            }
        }
        _composerText.value = text
    }

    fun selectSlashSkill(skill: LlmSkill) {
        _activeSkill.value = skill
        val current = _composerText.value.trimStart()
        _composerText.value = if (current.startsWith("/")) {
            val spaceIdx = current.indexOf(' ')
            if (spaceIdx > 0) current.substring(spaceIdx + 1) else ""
        } else {
            current
        }
    }

    fun clearActiveSkill() {
        _activeSkill.value = null
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun startNewChat() {
        stopGeneration()
        _activeConversationId.value = null
        _pendingAttachments.value = emptyList()
        _composerText.value = ""
        _activeSkill.value = null
    }

    fun selectConversation(conversationId: String) {
        if (_activeConversationId.value == conversationId) return
        stopGeneration()
        _activeConversationId.value = conversationId
        _pendingAttachments.value = emptyList()
        _activeSkill.value = null
    }

    fun selectProviderAndModel(providerId: String, model: AiModel) {
        viewModelScope.launch {
            repository.preferencesStore.setActiveSelection(providerId, model.modelId)
            val currentThink = uiState.value.thinkModeEnabled && model.supportsThinking
            if (!model.supportsThinking) {
                repository.preferencesStore.setThinkMode(false)
            }
            _activeConversationId.value?.let { convId ->
                repository.updateConversationModel(convId, providerId, model.modelId, currentThink)
            }
        }
    }

    fun toggleThinkMode() {
        val state = uiState.value
        val model = state.selectedModel
        if (model == null || !model.supportsThinking) {
            viewModelScope.launch {
                _toastEvents.emit(ChatToast.Resource(R.string.think_mode_unsupported))
            }
            return
        }
        val next = !state.thinkModeEnabled
        viewModelScope.launch {
            repository.preferencesStore.setThinkMode(next)
            state.activeConversationId?.let { convId ->
                repository.updateConversationModel(
                    convId,
                    state.selectedProvider?.id,
                    model.modelId,
                    next
                )
            }
        }
    }

    fun toggleSearchGrounding() {
        val state = uiState.value
        if (state.selectedModel == null) {
            viewModelScope.launch {
                _toastEvents.emit(ChatToast.Resource(R.string.error_select_model_first))
            }
            return
        }
        val next = !state.searchGroundingEnabled
        viewModelScope.launch {
            repository.preferencesStore.setSearchGrounding(next)
        }
    }

    fun toggleResearchMode() {
        val state = uiState.value
        if (state.selectedModel == null) {
            viewModelScope.launch {
                _toastEvents.emit(ChatToast.Resource(R.string.error_select_model_first))
            }
            return
        }
        val next = !state.researchModeEnabled
        viewModelScope.launch {
            repository.preferencesStore.setResearchMode(next)
        }
    }

    fun addAttachments(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            uris.forEach { uri ->
                AttachmentHelper.loadAttachment(context, uri)
                    .onSuccess { att ->
                        _pendingAttachments.update { it + att }
                    }
                    .onFailure { err ->
                        val msg = err.message
                        if (msg.isNullOrBlank()) {
                            _toastEvents.emit(ChatToast.Resource(R.string.error_attach_file))
                        } else {
                            _toastEvents.emit(ChatToast.Text(msg))
                        }
                    }
            }
        }
    }

    fun removeAttachment(attachmentId: String) {
        _pendingAttachments.update { list -> list.filterNot { it.id == attachmentId } }
    }

    fun renameConversation(id: String, newTitle: String) {
        viewModelScope.launch {
            repository.renameConversation(id, newTitle)
        }
    }

    fun togglePinConversation(conversation: ChatConversation) {
        viewModelScope.launch {
            repository.setConversationPinned(conversation.id, !conversation.isPinned)
        }
    }

    fun deleteConversation(id: String) {
        viewModelScope.launch {
            if (_activeConversationId.value == id) {
                stopGeneration()
                _activeConversationId.value = null
            }
            repository.deleteConversation(id)
        }
    }

    fun suggestedBackupFileName(selectedIds: Set<String>): String {
        val convs = uiState.value.conversations.filter { it.id in selectedIds }
        val singleTitle = if (convs.size == 1) convs.first().title else null
        return repository.suggestedBackupFileName(selectedIds.size, singleTitle)
    }

    fun exportConversationsToUri(context: Context, uri: Uri, selectedIds: Set<String>) {
        if (selectedIds.isEmpty()) return
        viewModelScope.launch {
            repository.exportBackupToUri(context, uri, selectedIds.toList())
                .onSuccess { count ->
                    _toastEvents.emit(
                        ChatToast.Text(
                            context.resources.getQuantityString(
                                R.plurals.backup_export_success,
                                count,
                                count
                            )
                        )
                    )
                }
                .onFailure { err ->
                    val msg = err.message
                    if (msg.isNullOrBlank()) {
                        _toastEvents.emit(ChatToast.Resource(R.string.backup_export_failed))
                    } else {
                        _toastEvents.emit(ChatToast.Text(msg))
                    }
                }
        }
    }

    fun sendMessage(overrideText: String? = null) {
        val state = uiState.value
        if (state.isGenerating) return

        var text = (overrideText ?: state.composerText).trim()
        val attachments = if (overrideText == null) state.pendingAttachments else emptyList()

        var invokedSkill = if (overrideText == null) state.activeSkill else null
        if (invokedSkill == null && text.startsWith("/")) {
            val parts = text.split(Regex("\\s+"), limit = 2)
            val cmd = parts[0].removePrefix("/")
            val matched = state.skills.firstOrNull { it.commandName.equals(cmd, ignoreCase = true) }
            if (matched != null) {
                invokedSkill = matched
                text = if (parts.size > 1) parts[1].trim() else ""
            }
        }

        if (text.isEmpty() && attachments.isEmpty() && invokedSkill == null) return

        val provider = state.selectedProvider
        val model = state.selectedModel
        if (provider == null || model == null) {
            viewModelScope.launch {
                _toastEvents.emit(ChatToast.Resource(R.string.error_select_model_first))
            }
            return
        }

        val effectiveText = text.ifBlank {
            if (invokedSkill != null) "Apply /${invokedSkill.commandName}." else ""
        }

        if (overrideText == null) {
            _composerText.value = ""
            _pendingAttachments.value = emptyList()
            _activeSkill.value = null
        }

        streamingJob = viewModelScope.launch {
            val isNewConv = state.activeConversationId == null
            val convId = state.activeConversationId ?: run {
                val title = buildConversationTitle(effectiveText, attachments, invokedSkill)
                val created = repository.createConversation(
                    title = title,
                    providerId = provider.id,
                    modelId = model.modelId,
                    thinkMode = state.thinkModeEnabled
                )
                created.id
            }

            val userMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                conversationId = convId,
                role = MessageRole.USER,
                content = effectiveText,
                skillCommand = invokedSkill?.commandName.orEmpty(),
                attachments = attachments,
                createdAt = System.currentTimeMillis()
            )
            repository.saveMessage(userMsg)
            if (isNewConv) {
                _activeConversationId.value = convId
            }

            val historyForCall = state.messages.filter { !it.isStreaming && it.errorMessage == null } + userMsg

            executeStream(
                conversationId = convId,
                provider = provider,
                model = model,
                history = historyForCall,
                latestUserText = effectiveText,
                latestAttachments = attachments,
                thinkMode = state.thinkModeEnabled,
                searchGrounding = state.searchGroundingEnabled,
                researchMode = state.researchModeEnabled,
                systemPrompt = invokedSkill?.systemInstructions.orEmpty()
            )
        }
    }

    fun regenerateLastResponse() {
        val state = uiState.value
        if (state.isGenerating) return
        val convId = state.activeConversationId ?: return
        val provider = state.selectedProvider ?: return
        val model = state.selectedModel ?: return

        val msgs = state.messages
        val lastAssistant = msgs.lastOrNull { it.role == MessageRole.ASSISTANT }
        val historyWithoutLastAssistant = if (lastAssistant != null) {
            msgs.dropLastWhile { it.id == lastAssistant.id }
        } else {
            msgs
        }
        val lastUser = historyWithoutLastAssistant.lastOrNull { it.role == MessageRole.USER } ?: return
        val skillInstructions = if (lastUser.skillCommand.isNotBlank()) {
            state.skills.firstOrNull {
                it.commandName.equals(lastUser.skillCommand, ignoreCase = true)
            }?.systemInstructions.orEmpty()
        } else {
            ""
        }

        streamingJob = viewModelScope.launch {
            if (lastAssistant != null) {
                repository.deleteMessage(lastAssistant.id)
            }
            executeStream(
                conversationId = convId,
                provider = provider,
                model = model,
                history = historyWithoutLastAssistant,
                latestUserText = lastUser.content,
                latestAttachments = lastUser.attachments,
                thinkMode = state.thinkModeEnabled,
                searchGrounding = state.searchGroundingEnabled,
                researchMode = state.researchModeEnabled,
                systemPrompt = skillInstructions
            )
        }
    }

    private suspend fun executeStream(
        conversationId: String,
        provider: AiProvider,
        model: AiModel,
        history: List<ChatMessage>,
        latestUserText: String,
        latestAttachments: List<ChatAttachment>,
        thinkMode: Boolean,
        searchGrounding: Boolean,
        researchMode: Boolean,
        systemPrompt: String = ""
    ) {
        val assistantId = UUID.randomUUID().toString()
        val createdAt = System.currentTimeMillis()
        var accContent = ""
        var accThinking = ""
        val accSources = linkedMapOf<String, GroundingSource>()
        var errorMsg: String? = null

        val shouldWebSearch = searchGrounding &&
            provider.providerType != ProviderType.GEMINI &&
            latestUserText.isNotBlank()

        var isResearching = researchMode
        var isWebSearching = !researchMode && shouldWebSearch
        var isThinkingNow = !researchMode && !shouldWebSearch && thinkMode && model.supportsThinking
        var dirty = false
        var lastEmitMs = 0L

        fun buildSnapshot(stillStreaming: Boolean = true): ChatMessage = ChatMessage(
            id = assistantId,
            conversationId = conversationId,
            role = MessageRole.ASSISTANT,
            content = accContent,
            thinkingContent = accThinking,
            modelId = model.displayName,
            providerName = provider.name,
            groundingSources = accSources.values.toList(),
            isStreaming = stillStreaming,
            isThinkingStreaming = stillStreaming && isThinkingNow,
            isResearchSearching = stillStreaming && isResearching,
            isWebSearching = stillStreaming && isWebSearching,
            errorMessage = if (stillStreaming) null else errorMsg,
            createdAt = createdAt
        )

        fun publishSnapshot(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (force || (now - lastEmitMs >= 45L)) {
                _streamingState.value = StreamingState(
                    message = buildSnapshot(stillStreaming = true),
                    isGenerating = true
                )
                lastEmitMs = now
                dirty = false
            } else {
                dirty = true
            }
        }

        publishSnapshot(force = true)

        var effectiveSystemPrompt = systemPrompt
        try {
            coroutineScope {
                val frameCoalescer = launch {
                    while (isActive) {
                        delay(45L)
                        if (dirty) {
                            publishSnapshot(force = true)
                        }
                    }
                }
                try {
                    if (researchMode && latestUserText.isNotBlank()) {
                        val researchContext = try {
                            repository.searchAcademicResearch(latestUserText)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        if (researchContext != null) {
                            researchContext.groundingSources.forEach { src -> accSources[src.url] = src }
                            if (researchContext.promptBlock.isNotBlank()) {
                                effectiveSystemPrompt = listOf(effectiveSystemPrompt.trim(), researchContext.promptBlock)
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n\n")
                            }
                        }
                        isResearching = false
                        isWebSearching = shouldWebSearch
                        isThinkingNow = !shouldWebSearch && thinkMode && model.supportsThinking
                        publishSnapshot(force = true)
                    }

                    if (shouldWebSearch) {
                        val webContext = try {
                            repository.searchWeb(latestUserText)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        if (webContext != null) {
                            webContext.groundingSources.forEach { src -> accSources[src.url] = src }
                            if (webContext.promptBlock.isNotBlank()) {
                                effectiveSystemPrompt = listOf(effectiveSystemPrompt.trim(), webContext.promptBlock)
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n\n")
                            }
                        }
                        isWebSearching = false
                        isThinkingNow = thinkMode && model.supportsThinking
                        publishSnapshot(force = true)
                    }

                    repository.streamAssistantResponse(
                        conversationId = conversationId,
                        provider = provider,
                        model = model,
                        history = history,
                        latestUserText = latestUserText,
                        latestAttachments = latestAttachments,
                        thinkMode = thinkMode,
                        searchGrounding = searchGrounding,
                        systemPrompt = effectiveSystemPrompt
                    ).collect { event ->
                        when (event) {
                            is StreamEvent.ThinkingDelta -> {
                                val firstThinkDelta = accThinking.isEmpty() || !isThinkingNow
                                accThinking += event.text
                                isThinkingNow = true
                                isResearching = false
                                isWebSearching = false
                                publishSnapshot(force = firstThinkDelta)
                            }
                            is StreamEvent.ContentDelta -> {
                                val firstContentDelta = accContent.isEmpty() || isThinkingNow
                                accContent += event.text
                                isThinkingNow = false
                                isResearching = false
                                isWebSearching = false
                                publishSnapshot(force = firstContentDelta)
                            }
                            is StreamEvent.GroundingSources -> {
                                event.sources.forEach { src -> accSources[src.url] = src }
                                publishSnapshot(force = true)
                            }
                            is StreamEvent.Error -> {
                                errorMsg = event.message
                            }
                            StreamEvent.Completed -> Unit
                        }
                    }
                    if (dirty) {
                        publishSnapshot(force = true)
                    }
                } finally {
                    frameCoalescer.cancel()
                }
            }
        } catch (e: Exception) {
            if (e !is kotlinx.coroutines.CancellationException) {
                errorMsg = e.message ?: "Streaming failed"
            }
        } finally {
            withContext(NonCancellable) {
                val finalMsg = buildSnapshot(stillStreaming = false)
                if (accContent.isNotEmpty() || accThinking.isNotEmpty() || accSources.isNotEmpty() || errorMsg != null) {
                    repository.saveMessage(finalMsg)
                    _streamingState.value = StreamingState(message = finalMsg, isGenerating = false)
                    withTimeoutOrNull(400) {
                        repository.observeMessages(conversationId).first { list ->
                            list.any { it.id == assistantId }
                        }
                    }
                }
                _streamingState.value = StreamingState(message = null, isGenerating = false)
            }
        }
    }

    fun stopGeneration() {
        streamingJob?.cancel()
        streamingJob = null
        _streamingState.update { it.copy(isGenerating = false) }
    }

    private fun buildConversationTitle(
        text: String,
        attachments: List<ChatAttachment>,
        skill: LlmSkill?
    ): String {
        if (text.isNotBlank()) {
            val prefix = if (skill != null) "/${skill.commandName} " else ""
            return (prefix + text.replace("\n", " ").trim()).take(42)
        }
        val firstFile = attachments.firstOrNull()?.fileName
        return if (firstFile != null) "Attachment: $firstFile".take(42) else "New Conversation"
    }

    companion object {
        fun factory(repository: ChatRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ChatViewModel(repository) as T
                }
            }
    }
}
