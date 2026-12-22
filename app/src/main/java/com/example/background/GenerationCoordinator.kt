package com.example.background

import android.content.Context
import com.example.data.model.AiModel
import com.example.data.model.AiProvider
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatMessage
import com.example.data.model.GroundingSource
import com.example.data.model.MessageRole
import com.example.data.model.ProviderType
import com.example.data.remote.StreamEvent
import com.example.data.repository.ChatRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

data class StreamingState(
    val message: ChatMessage? = null,
    val isGenerating: Boolean = false
)

/**
 * Application-scoped streaming coordinator that outlives ViewModel/Activity stops
 * when a response takes longer than usual or the user leaves the app.
 * Promotes to ResponseGenerationService strictly when needed (after a threshold or
 * when leaving the app mid-stream) and shuts down completely the moment streaming ends.
 */
class GenerationCoordinator(
    private val appContext: Context,
    private val repository: ChatRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _streamingState = MutableStateFlow(StreamingState())
    val streamingState: StateFlow<StreamingState> = _streamingState.asStateFlow()

    private var streamingJob: Job? = null
    private var longRunningPromotionJob: Job? = null

    @Volatile
    private var appInForeground: Boolean = true

    @Volatile
    private var activeConversationId: String? = null

    @Volatile
    private var activeModelName: String = ""

    @Volatile
    private var activePhase: GenerationPhase = GenerationPhase.THINKING

    @Volatile
    private var cancelledByUser: Boolean = false

    val isActivelyGenerating: Boolean
        get() = _streamingState.value.isGenerating

    fun onAppForegroundChanged(inForeground: Boolean) {
        appInForeground = inForeground
        if (!inForeground) {
            if (_streamingState.value.isGenerating) {
                promoteToForegroundService()
            }
        } else {
            activeConversationId?.let { convId ->
                GenerationNotifier.cancelCompletionNotification(appContext, convId)
            }
        }
    }

    fun onConversationOpened(conversationId: String) {
        GenerationNotifier.cancelCompletionNotification(appContext, conversationId)
    }

    fun launchGeneration(block: suspend GenerationCoordinator.() -> Unit) {
        streamingJob?.cancel()
        cancelledByUser = false
        streamingJob = scope.launch {
            block()
        }
    }

    fun stopGeneration() {
        cancelledByUser = true
        longRunningPromotionJob?.cancel()
        longRunningPromotionJob = null
        streamingJob?.cancel()
        streamingJob = null
        _streamingState.update { it.copy(isGenerating = false) }
        ResponseGenerationService.stop(appContext)
    }

    suspend fun executeStream(
        conversationId: String,
        provider: AiProvider,
        model: AiModel,
        history: List<ChatMessage>,
        latestUserText: String,
        latestAttachments: List<ChatAttachment>,
        thinkMode: Boolean,
        searchGrounding: Boolean,
        researchMode: Boolean,
        systemPrompt: String = "",
        existingAssistantId: String? = null,
        existingCreatedAt: Long? = null,
        initialContent: String = "",
        initialThinking: String = "",
        initialSources: List<GroundingSource> = emptyList()
    ) {
        val assistantId = existingAssistantId ?: UUID.randomUUID().toString()
        val createdAt = existingCreatedAt ?: System.currentTimeMillis()
        var accContent = initialContent
        var accThinking = initialThinking
        val accSources = linkedMapOf<String, GroundingSource>().apply {
            initialSources.forEach { src -> put(src.url, src) }
        }
        var errorMsg: String? = null

        val shouldWebSearch = searchGrounding &&
            provider.providerType != ProviderType.GEMINI &&
            latestUserText.isNotBlank()

        var isResearching = researchMode
        var isWebSearching = !researchMode && shouldWebSearch
        var isThinkingNow = !researchMode && !shouldWebSearch && thinkMode && model.supportsThinking
        var dirty = false
        var lastEmitMs = 0L

        activeConversationId = conversationId
        activeModelName = model.displayName
        activePhase = resolvePhase(isResearching || isWebSearching, isThinkingNow)
        cancelledByUser = false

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

        fun updatePhaseIfChanged(nextPhase: GenerationPhase) {
            if (activePhase == nextPhase) return
            activePhase = nextPhase
            if (ResponseGenerationService.isRunning) {
                GenerationNotifier.updateProgressNotificationIfAllowed(
                    context = appContext,
                    conversationId = conversationId,
                    modelName = model.displayName,
                    phase = nextPhase
                )
            }
        }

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

        // Only promote to a foreground service while in the app if the reply takes longer than usual.
        // Fast replies incur zero foreground-service overhead or notification churn.
        longRunningPromotionJob?.cancel()
        longRunningPromotionJob = scope.launch {
            delay(LONG_RESPONSE_PROMOTION_MS)
            if (_streamingState.value.isGenerating) {
                promoteToForegroundService()
            }
        }
        if (!appInForeground) {
            promoteToForegroundService()
        }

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
                        updatePhaseIfChanged(GenerationPhase.SEARCHING)
                        val researchContext = try {
                            repository.searchAcademicResearch(latestUserText)
                        } catch (e: CancellationException) {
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
                        updatePhaseIfChanged(resolvePhase(isWebSearching, isThinkingNow))
                        publishSnapshot(force = true)
                    }

                    if (shouldWebSearch) {
                        updatePhaseIfChanged(GenerationPhase.SEARCHING)
                        val webContext = try {
                            repository.searchWeb(latestUserText)
                        } catch (e: CancellationException) {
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
                        updatePhaseIfChanged(resolvePhase(false, isThinkingNow))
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
                                updatePhaseIfChanged(GenerationPhase.THINKING)
                                publishSnapshot(force = firstThinkDelta)
                            }
                            is StreamEvent.ContentDelta -> {
                                val firstContentDelta = accContent.isEmpty() || isThinkingNow
                                accContent += event.text
                                isThinkingNow = false
                                isResearching = false
                                isWebSearching = false
                                updatePhaseIfChanged(GenerationPhase.ANSWERING)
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
            if (e !is CancellationException) {
                errorMsg = e.message ?: "Streaming failed"
            }
        } finally {
            withContext(NonCancellable) {
                longRunningPromotionJob?.cancel()
                longRunningPromotionJob = null

                val wasCancelled = cancelledByUser
                val finalMsg = buildSnapshot(stillStreaming = false)
                val hasPersistableOutput = accContent.isNotEmpty() ||
                    accThinking.isNotEmpty() ||
                    accSources.isNotEmpty() ||
                    errorMsg != null

                if (hasPersistableOutput) {
                    repository.saveMessage(finalMsg)
                    _streamingState.value = StreamingState(message = finalMsg, isGenerating = false)
                    withTimeoutOrNull(400) {
                        repository.observeMessages(conversationId).first { list ->
                            list.any { it.id == assistantId }
                        }
                    }
                }
                _streamingState.value = StreamingState(message = null, isGenerating = false)
                ResponseGenerationService.stop(appContext)

                if (!wasCancelled && !appInForeground && hasPersistableOutput) {
                    GenerationNotifier.showCompletionNotification(
                        context = appContext,
                        conversationId = conversationId,
                        modelName = model.displayName,
                        content = accContent,
                        errorMessage = errorMsg
                    )
                }

                activeConversationId = null
                activeModelName = ""
                cancelledByUser = false
            }
        }
    }

    private fun promoteToForegroundService() {
        val convId = activeConversationId ?: return
        if (!_streamingState.value.isGenerating) return
        if (ResponseGenerationService.isRunning) return
        ResponseGenerationService.start(
            context = appContext,
            conversationId = convId,
            modelName = activeModelName,
            phase = activePhase
        )
    }

    internal fun resolvePhase(searching: Boolean, thinking: Boolean): GenerationPhase = when {
        searching -> GenerationPhase.SEARCHING
        thinking -> GenerationPhase.THINKING
        else -> GenerationPhase.ANSWERING
    }

    companion object {
        const val LONG_RESPONSE_PROMOTION_MS = 12_000L
    }
}
