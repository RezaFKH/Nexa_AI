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
import com.example.termux.DeviceResourceProfiler
import com.example.termux.TermuxBridge
import com.example.termux.TermuxCommandProtocol
import com.example.termux.TermuxCommandResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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

data class PendingTermuxCommand(
    val requestId: String,
    val conversationId: String,
    val command: String,
    val step: Int,
    val maxSteps: Int
)

data class StreamingState(
    val message: ChatMessage? = null,
    val isGenerating: Boolean = false,
    val pendingTermuxCommand: PendingTermuxCommand? = null,
    val runningTermuxCommand: String? = null
)

/**
 * Application-scoped streaming coordinator that outlives ViewModel/Activity stops
 * when a response takes longer than usual or the user leaves the app.
 * Promotes to ResponseGenerationService strictly when needed (after a threshold or
 * when leaving the app mid-stream) and shuts down completely the moment streaming ends.
 * Also drives the optional Termux shell tool loop with per-command user approval.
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
    private var pendingApprovalDeferred: Pair<String, CompletableDeferred<Boolean>>? = null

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
        clearPendingApproval(defaultDecision = false)
        cancelledByUser = false
        streamingJob = scope.launch {
            block()
        }
    }

    fun approvePendingTermuxCommand(requestId: String) {
        val current = pendingApprovalDeferred
        if (current != null && current.first == requestId) {
            pendingApprovalDeferred = null
            current.second.complete(true)
        }
    }

    fun denyPendingTermuxCommand(requestId: String) {
        val current = pendingApprovalDeferred
        if (current != null && current.first == requestId) {
            pendingApprovalDeferred = null
            current.second.complete(false)
        }
    }

    private fun clearPendingApproval(defaultDecision: Boolean) {
        val current = pendingApprovalDeferred
        pendingApprovalDeferred = null
        current?.second?.complete(defaultDecision)
        _streamingState.update {
            if (it.pendingTermuxCommand != null || it.runningTermuxCommand != null) {
                it.copy(pendingTermuxCommand = null, runningTermuxCommand = null)
            } else {
                it
            }
        }
    }

    fun stopGeneration() {
        cancelledByUser = true
        longRunningPromotionJob?.cancel()
        longRunningPromotionJob = null
        clearPendingApproval(defaultDecision = false)
        streamingJob?.cancel()
        streamingJob = null
        _streamingState.update {
            it.copy(
                isGenerating = false,
                pendingTermuxCommand = null,
                runningTermuxCommand = null
            )
        }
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
        initialSources: List<GroundingSource> = emptyList(),
        termuxEnabled: Boolean = false,
        termuxWorkDir: String = TermuxBridge.DEFAULT_WORKDIR,
        termuxConfirmBeforeRun: Boolean = true,
        maxTermuxSteps: Int = DEFAULT_MAX_TERMUX_STEPS
    ) {
        var loopHistory = history
        var loopUserText = latestUserText
        var loopAttachments = latestAttachments
        var loopSearchGrounding = searchGrounding
        var loopResearchMode = researchMode
        var currentAssistantId = existingAssistantId ?: UUID.randomUUID().toString()
        var currentCreatedAt = existingCreatedAt ?: System.currentTimeMillis()
        var currentInitialContent = initialContent
        var currentInitialThinking = initialThinking
        var currentInitialSources = initialSources
        var lastFinalContent = ""
        var lastErrorMsg: String? = null
        var anyPersistableOutput = false

        val termuxSystemAddon = if (termuxEnabled) {
            val deviceProfile = withContext(Dispatchers.IO) {
                DeviceResourceProfiler.capture(appContext)
            }
            TermuxCommandProtocol.buildSystemPrompt(termuxWorkDir, deviceProfile)
        } else {
            ""
        }
        val baseSystemPrompt = listOf(systemPrompt.trim(), termuxSystemAddon.trim())
            .filter { it.isNotBlank() }
            .joinToString("\n\n")

        activeConversationId = conversationId
        activeModelName = model.displayName
        cancelledByUser = false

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

        try {
            val totalSteps = if (termuxEnabled) maxTermuxSteps.coerceAtLeast(1) else 1
            for (step in 1..totalSteps) {
                var accContent = currentInitialContent
                var accThinking = currentInitialThinking
                val accSources = linkedMapOf<String, GroundingSource>().apply {
                    currentInitialSources.forEach { src -> put(src.url, src) }
                }
                var errorMsg: String? = null

                val shouldWebSearch = loopSearchGrounding &&
                    provider.providerType != ProviderType.GEMINI &&
                    loopUserText.isNotBlank()

                var isResearching = loopResearchMode
                var isWebSearching = !loopResearchMode && shouldWebSearch
                var isThinkingNow = !loopResearchMode && !shouldWebSearch && thinkMode && model.supportsThinking
                var dirty = false
                var lastEmitMs = 0L

                val assistantId = currentAssistantId
                val createdAt = currentCreatedAt
                activePhase = resolvePhase(isResearching || isWebSearching, isThinkingNow)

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
                            isGenerating = true,
                            pendingTermuxCommand = null,
                            runningTermuxCommand = null
                        )
                        lastEmitMs = now
                        dirty = false
                    } else {
                        dirty = true
                    }
                }

                publishSnapshot(force = true)

                var effectiveSystemPrompt = baseSystemPrompt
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
                            if (loopResearchMode && loopUserText.isNotBlank()) {
                                updatePhaseIfChanged(GenerationPhase.SEARCHING)
                                val researchContext = try {
                                    repository.searchAcademicResearch(loopUserText)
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
                                    repository.searchWeb(loopUserText)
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
                                history = loopHistory,
                                latestUserText = loopUserText,
                                latestAttachments = loopAttachments,
                                thinkMode = thinkMode,
                                searchGrounding = loopSearchGrounding,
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
                } catch (e: CancellationException) {
                    // Save partial output on cancellation inside the NonCancellable block below
                    val finalPartial = buildSnapshot(stillStreaming = false)
                    val hasPartial = accContent.isNotEmpty() ||
                        accThinking.isNotEmpty() ||
                        accSources.isNotEmpty() ||
                        errorMsg != null
                    if (hasPartial) {
                        withContext(NonCancellable) {
                            repository.saveMessage(finalPartial)
                            anyPersistableOutput = true
                        }
                    }
                    throw e
                } catch (e: Exception) {
                    errorMsg = e.message ?: "Streaming failed"
                }

                val finalMsg = buildSnapshot(stillStreaming = false)
                val hasPersistableOutput = accContent.isNotEmpty() ||
                    accThinking.isNotEmpty() ||
                    accSources.isNotEmpty() ||
                    errorMsg != null

                if (hasPersistableOutput) {
                    withContext(NonCancellable) {
                        repository.saveMessage(finalMsg)
                        anyPersistableOutput = true
                        lastFinalContent = accContent
                        lastErrorMsg = errorMsg
                        withTimeoutOrNull(400) {
                            repository.observeMessages(conversationId).first { list ->
                                list.any { it.id == assistantId }
                            }
                        }
                    }
                }

                if (!termuxEnabled || cancelledByUser || errorMsg != null || step >= totalSteps) {
                    break
                }

                val nextCommand = TermuxCommandProtocol.extractCommand(accContent) ?: break

                val requireApproval = runCatching {
                    repository.preferencesStore.termuxConfirmBeforeRun.first()
                }.getOrDefault(termuxConfirmBeforeRun)
                val approved = if (requireApproval) {
                    val reqId = UUID.randomUUID().toString()
                    val deferred = CompletableDeferred<Boolean>()
                    pendingApprovalDeferred = reqId to deferred
                    _streamingState.value = StreamingState(
                        message = null,
                        isGenerating = true,
                        pendingTermuxCommand = PendingTermuxCommand(
                            requestId = reqId,
                            conversationId = conversationId,
                            command = nextCommand,
                            step = step,
                            maxSteps = totalSteps
                        ),
                        runningTermuxCommand = null
                    )
                    val decision = try {
                        deferred.await()
                    } finally {
                        if (pendingApprovalDeferred?.first == reqId) {
                            pendingApprovalDeferred = null
                        }
                    }
                    decision
                } else {
                    true
                }

                if (cancelledByUser) break

                if (!approved) {
                    val deniedResult = TermuxCommandResult(
                        command = nextCommand,
                        exitCode = -1,
                        denied = true
                    )
                    val deniedMsg = ChatMessage(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        role = MessageRole.USER,
                        content = TermuxCommandProtocol.formatResultMessage(deniedResult),
                        createdAt = System.currentTimeMillis()
                    )
                    withContext(NonCancellable) {
                        repository.saveMessage(deniedMsg)
                    }
                    break
                }

                _streamingState.value = StreamingState(
                    message = null,
                    isGenerating = true,
                    pendingTermuxCommand = null,
                    runningTermuxCommand = nextCommand
                )

                val preRunProfile = withContext(Dispatchers.IO) {
                    DeviceResourceProfiler.capture(appContext)
                }

                val result = try {
                    TermuxBridge.executeCommand(
                        context = appContext,
                        command = nextCommand,
                        workDir = termuxWorkDir,
                        budget = preRunProfile.budget
                    )
                } finally {
                    _streamingState.update { it.copy(runningTermuxCommand = null) }
                }

                when {
                    result.hasPluginError -> {
                        repository.preferencesStore.setTermuxConnected(false)
                        repository.preferencesStore.setTermuxMode(false)
                    }
                    !result.denied && !result.timedOut -> {
                        repository.preferencesStore.setTermuxConnected(true)
                    }
                }

                val formattedResult = TermuxCommandProtocol.formatResultMessage(result)
                val resultMsg = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversationId,
                    role = MessageRole.USER,
                    content = formattedResult,
                    createdAt = System.currentTimeMillis()
                )
                withContext(NonCancellable) {
                    repository.saveMessage(resultMsg)
                    withTimeoutOrNull(400) {
                        repository.observeMessages(conversationId).first { list ->
                            list.any { it.id == resultMsg.id }
                        }
                    }
                }

                if (result.hasPluginError) break

                val postRunProfile = withContext(Dispatchers.IO) {
                    DeviceResourceProfiler.capture(appContext)
                }
                loopHistory = loopHistory + finalMsg + resultMsg
                loopUserText = "$formattedResult\n\n${postRunProfile.toLiveStatusLine()}"
                loopAttachments = emptyList()
                loopSearchGrounding = false
                loopResearchMode = false
                currentAssistantId = UUID.randomUUID().toString()
                currentCreatedAt = System.currentTimeMillis()
                currentInitialContent = ""
                currentInitialThinking = ""
                currentInitialSources = emptyList()
            }
        } finally {
            withContext(NonCancellable) {
                longRunningPromotionJob?.cancel()
                longRunningPromotionJob = null
                clearPendingApproval(defaultDecision = false)

                val wasCancelled = cancelledByUser
                _streamingState.value = StreamingState(
                    message = null,
                    isGenerating = false,
                    pendingTermuxCommand = null,
                    runningTermuxCommand = null
                )
                ResponseGenerationService.stop(appContext)

                if (!wasCancelled && !appInForeground && anyPersistableOutput) {
                    GenerationNotifier.showCompletionNotification(
                        context = appContext,
                        conversationId = conversationId,
                        modelName = model.displayName,
                        content = lastFinalContent,
                        errorMessage = lastErrorMsg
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
        const val DEFAULT_MAX_TERMUX_STEPS = 8
    }
}
