package com.example.ui.screen

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.ChatAttachment
import com.example.data.model.LlmSkill
import com.example.data.model.MessageRole
import com.example.ui.components.ChatComposer
import com.example.ui.components.ChatDrawerContent
import com.example.ui.components.DocumentViewerDialog
import com.example.ui.components.InChatSearchBar
import com.example.ui.components.MessageBubble
import com.example.ui.components.ModelSwitcherSheet
import com.example.ui.components.TermuxApprovalCard
import com.example.ui.components.TermuxRunningCard
import com.example.ui.components.TermuxSetupSheet
import com.example.termux.TermuxBridge
import com.example.ui.theme.EmeraldLive
import com.example.ui.viewmodel.ChatToast
import com.example.ui.viewmodel.ChatUiState
import com.example.ui.viewmodel.ChatViewModel
import com.example.util.InChatSearchHelper
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenSkills: () -> Unit,
    onOpenSettings: (openAddProvider: Boolean) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    var showModelSheet by remember { mutableStateOf(false) }
    var showTermuxSetupSheet by remember { mutableStateOf(false) }
    var inspectedAttachment by remember { mutableStateOf<ChatAttachment?>(null) }
    val continuePromptText = stringResource(R.string.continue_prompt_text)
    val answerDirectlyHint = stringResource(R.string.answer_directly_system_hint)

    val listFocusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboard: () -> Unit = {
        listFocusManager.clearFocus(force = true)
        softwareKeyboard?.hide()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state.termuxConnected, state.termuxModeEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME &&
                (state.termuxConnected || state.termuxModeEnabled) &&
                !TermuxBridge.checkStatus(context).isReadyForCommands
            ) {
                viewModel.handleTermuxConnectionLost()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { toast ->
            val msg = when (toast) {
                is ChatToast.Resource -> context.getString(toast.resId)
                is ChatToast.Text -> toast.message
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.addAttachments(context, uris)
    }

    var pendingBackupIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val drawerBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val ids = pendingBackupIds
        pendingBackupIds = emptySet()
        if (uri != null && ids.isNotEmpty()) {
            viewModel.exportConversationsToUri(context, uri, ids)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Continue gracefully whether granted or denied.
    }

    var termuxPermissionResultNonce by remember { mutableStateOf(0) }
    var termuxPermissionDenied by remember { mutableStateOf(false) }

    val termuxPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val actuallyGranted = granted || TermuxBridge.hasRunCommandPermission(context)
        termuxPermissionDenied = !actuallyGranted
        termuxPermissionResultNonce++
        if (!actuallyGranted) {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.termux_perm_blocked_toast),
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    val maybeRequestNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                scope.launch {
                    if (viewModel.shouldPromptForNotifications()) {
                        viewModel.markNotificationPrompted()
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp
        var drawerWidthPx by remember { mutableFloatStateOf(0f) }
        val layoutDirection = LocalLayoutDirection.current

        BackHandler(enabled = !isExpanded && drawerState.isOpen) {
            scope.launch { drawerState.close() }
        }

        val navigateAfterDrawer: (() -> Unit) -> Unit = { navigate ->
            dismissKeyboard()
            if (!isExpanded && drawerState.isOpen) {
                scope.launch {
                    drawerState.close()
                    navigate()
                }
            } else {
                navigate()
            }
        }

        val drawerContent: @Composable () -> Unit = {
            ChatDrawerContent(
                conversations = state.filteredConversations,
                matchedSnippets = state.matchedSnippets,
                activeConversationId = state.activeConversationId,
                searchQuery = state.searchQuery,
                skillsCount = state.skills.size,
                backendEnabled = state.backendEnabled,
                isDrawerVisible = isExpanded || drawerState.isOpen || drawerState.targetValue == DrawerValue.Open,
                onSearchChange = viewModel::onSearchQueryChange,
                onNewChat = {
                    dismissKeyboard()
                    if (!isExpanded) {
                        scope.launch {
                            drawerState.close()
                            viewModel.startNewChat()
                        }
                    } else {
                        viewModel.startNewChat()
                    }
                },
                onSelectConversation = { id ->
                    dismissKeyboard()
                    if (!isExpanded) {
                        scope.launch {
                            drawerState.close()
                            viewModel.selectConversation(id)
                        }
                    } else {
                        viewModel.selectConversation(id)
                    }
                },
                onRenameConversation = viewModel::renameConversation,
                onTogglePin = viewModel::togglePinConversation,
                onDeleteConversation = viewModel::deleteConversation,
                onBackupConversations = { selectedIds ->
                    dismissKeyboard()
                    if (selectedIds.isNotEmpty()) {
                        pendingBackupIds = selectedIds
                        drawerBackupLauncher.launch(viewModel.suggestedBackupFileName(selectedIds))
                    }
                },
                onOpenSkills = { navigateAfterDrawer(onOpenSkills) },
                onOpenSettings = { navigateAfterDrawer { onOpenSettings(false) } },
                onDrawerWidthMeasured = { measured ->
                    if (measured > 0f) drawerWidthPx = measured
                }
            )
        }

        val mainContent: @Composable () -> Unit = {
            ChatWorkspace(
                state = state,
                isExpanded = isExpanded,
                snackbarHostState = snackbarHostState,
                onClearFocus = dismissKeyboard,
                onOpenDrawer = {
                    dismissKeyboard()
                    scope.launch { drawerState.open() }
                },
                onOpenModelSheet = {
                    dismissKeyboard()
                    showModelSheet = true
                },
                onComposerTextChange = viewModel::onComposerTextChange,
                onSelectSlashSkill = viewModel::selectSlashSkill,
                onClearActiveSkill = viewModel::clearActiveSkill,
                onOpenSkills = {
                    dismissKeyboard()
                    onOpenSkills()
                },
                onPickFile = {
                    filePickerLauncher.launch(
                        arrayOf(
                            "image/*",
                            "application/pdf",
                            "text/*",
                            "application/json",
                            "application/xml",
                            "*/*"
                        )
                    )
                },
                onRemoveAttachment = viewModel::removeAttachment,
                onInspectAttachment = { attachment ->
                    dismissKeyboard()
                    inspectedAttachment = attachment
                },
                onToggleThinkMode = viewModel::toggleThinkMode,
                onToggleSearchGrounding = viewModel::toggleSearchGrounding,
                onToggleResearchMode = viewModel::toggleResearchMode,
                onToggleTermuxMode = {
                    if (state.termuxModeEnabled) {
                        viewModel.setTermuxMode(false)
                    } else {
                        val envStatus = TermuxBridge.checkStatus(context)
                        if (envStatus.isReadyForCommands && state.termuxConnected) {
                            viewModel.setTermuxMode(true)
                        } else {
                            if (!envStatus.isReadyForCommands && state.termuxConnected) {
                                viewModel.setTermuxConnected(false)
                            }
                            dismissKeyboard()
                            showTermuxSetupSheet = true
                        }
                    }
                },
                onSetTermuxConfirmBeforeRun = viewModel::setTermuxConfirmBeforeRun,
                onDisableTermuxMode = { viewModel.setTermuxMode(false) },
                onApproveTermuxCommand = viewModel::approveTermuxCommand,
                onDenyTermuxCommand = viewModel::denyTermuxCommand,
                onSend = {
                    maybeRequestNotificationPermission()
                    viewModel.sendMessage()
                },
                onStop = viewModel::stopGeneration,
                onRegenerate = {
                    maybeRequestNotificationPermission()
                    viewModel.regenerateLastResponse()
                },
                onContinue = {
                    maybeRequestNotificationPermission()
                    viewModel.continueLastResponse(
                        continuePrompt = continuePromptText,
                        answerDirectlyHint = answerDirectlyHint
                    )
                },
                onEditAndResend = { messageId, newContent ->
                    maybeRequestNotificationPermission()
                    viewModel.editAndResendMessage(messageId, newContent)
                },
                onQuickPrompt = { prompt ->
                    maybeRequestNotificationPermission()
                    viewModel.sendMessage(prompt)
                },
                onOpenProviders = { onOpenSettings(true) }
            )
        }

        if (isExpanded) {
            PermanentNavigationDrawer(drawerContent = drawerContent) {
                mainContent()
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = drawerContent
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val offset = drawerState.currentOffset
                            val progress = if (!offset.isNaN() && drawerWidthPx > 0f) {
                                (1f - (abs(offset) / drawerWidthPx)).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            val dirSign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                            val scale = 1f - (0.03f * progress)
                            scaleX = scale
                            scaleY = scale
                            translationX = dirSign * drawerWidthPx * 0.12f * progress
                            if (progress > 0.01f) {
                                clip = true
                                shape = RoundedCornerShape((20f * progress).dp)
                            }
                        }
                ) {
                    mainContent()
                }
            }
        }
    }

    if (showModelSheet) {
        ModelSwitcherSheet(
            providersWithModels = state.providersWithModels,
            selectedProviderId = state.selectedProvider?.id,
            selectedModelId = state.selectedModel?.modelId,
            onSelectModel = viewModel::selectProviderAndModel,
            onManageProviders = { onOpenSettings(state.providersWithModels.isEmpty()) },
            onDismiss = { showModelSheet = false }
        )
    }

    if (showTermuxSetupSheet) {
        TermuxSetupSheet(
            workDir = state.termuxWorkDir,
            initiallyConnected = state.termuxConnected,
            onWorkDirChange = viewModel::setTermuxWorkDir,
            onConnectionChanged = viewModel::setTermuxConnected,
            onRequestPermission = {
                termuxPermissionDenied = false
                termuxPermissionLauncher.launch(TermuxBridge.PERMISSION_RUN_COMMAND)
            },
            permissionResultNonce = termuxPermissionResultNonce,
            permissionDenied = termuxPermissionDenied,
            onEnableAndClose = {
                viewModel.setTermuxConnected(true)
                viewModel.setTermuxMode(true)
                showTermuxSetupSheet = false
            },
            onDismiss = { showTermuxSetupSheet = false }
        )
    }

    inspectedAttachment?.let { attachment ->
        DocumentViewerDialog(
            attachment = attachment,
            onDismiss = { inspectedAttachment = null }
        )
    }
}

@Composable
private fun ChatWorkspace(
    state: ChatUiState,
    isExpanded: Boolean,
    snackbarHostState: SnackbarHostState,
    onClearFocus: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenModelSheet: () -> Unit,
    onComposerTextChange: (String) -> Unit,
    onSelectSlashSkill: (LlmSkill) -> Unit,
    onClearActiveSkill: () -> Unit,
    onOpenSkills: () -> Unit,
    onPickFile: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onInspectAttachment: (ChatAttachment) -> Unit,
    onToggleThinkMode: () -> Unit,
    onToggleSearchGrounding: () -> Unit,
    onToggleResearchMode: () -> Unit,
    onToggleTermuxMode: () -> Unit,
    onSetTermuxConfirmBeforeRun: (Boolean) -> Unit,
    onDisableTermuxMode: () -> Unit,
    onApproveTermuxCommand: (String) -> Unit,
    onDenyTermuxCommand: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit,
    onEditAndResend: (String, String) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onOpenProviders: () -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var searchVisible by remember(state.activeConversationId) { mutableStateOf(false) }
    var inChatSearchQuery by remember(state.activeConversationId) { mutableStateOf("") }
    var activeSearchMatchIndex by remember(state.activeConversationId) { mutableIntStateOf(0) }
    var editingMessageId by remember(state.activeConversationId) { mutableStateOf<String?>(null) }

    LaunchedEffect(state.isGenerating) {
        if (state.isGenerating) {
            editingMessageId = null
        }
    }

    LaunchedEffect(state.messages.isEmpty()) {
        if (state.messages.isEmpty()) {
            searchVisible = false
            inChatSearchQuery = ""
            activeSearchMatchIndex = 0
        }
    }

    val searchMatches = remember(state.messages, inChatSearchQuery) {
        if (searchVisible && inChatSearchQuery.isNotBlank()) {
            InChatSearchHelper.findMatches(state.messages, inChatSearchQuery)
        } else {
            emptyList()
        }
    }
    val clampedMatchIndex = if (searchMatches.isEmpty()) {
        -1
    } else {
        activeSearchMatchIndex.coerceIn(0, searchMatches.lastIndex)
    }
    val activeSearchMatch = if (clampedMatchIndex >= 0) searchMatches[clampedMatchIndex] else null

    LaunchedEffect(inChatSearchQuery, searchVisible) {
        // Default to the newest match when a user types a query
        if (searchVisible && searchMatches.isNotEmpty()) {
            activeSearchMatchIndex = searchMatches.lastIndex
        } else {
            activeSearchMatchIndex = 0
        }
    }

    LaunchedEffect(activeSearchMatch?.messageId, searchVisible) {
        val target = activeSearchMatch
        if (searchVisible && target != null && target.messageIndex in state.messages.indices) {
            listState.animateScrollToItem(target.messageIndex)
        }
    }

    BackHandler(enabled = editingMessageId != null) {
        editingMessageId = null
    }
    BackHandler(enabled = searchVisible && editingMessageId == null) {
        searchVisible = false
        inChatSearchQuery = ""
        activeSearchMatchIndex = 0
        onClearFocus()
    }

    val seenMessageIds = remember(state.activeConversationId) {
        if (state.isGenerating && state.messages.size <= 2) {
            mutableSetOf()
        } else {
            state.messages.mapTo(mutableSetOf()) { it.id }
        }
    }

    val currentMessages by rememberUpdatedState(state.messages)
    var autoFollowBottom by remember(state.activeConversationId) { mutableStateOf(true) }
    var isAutoScrolling by remember(state.activeConversationId) { mutableStateOf(false) }

    // Track whether the user has scrolled up away from the bottom edge
    LaunchedEffect(state.activeConversationId) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .distinctUntilChanged()
            .collect { (scrolling, canScrollForward) ->
                if (!canScrollForward) {
                    autoFollowBottom = true
                } else if (scrolling && !isAutoScrolling) {
                    autoFollowBottom = false
                }
            }
    }

    LaunchedEffect(state.activeConversationId, state.messages.size) {
        if (state.messages.isNotEmpty() && !listState.isScrollInProgress && !searchVisible) {
            autoFollowBottom = true
            isAutoScrolling = true
            try {
                listState.animateScrollToItem(state.messages.lastIndex)
                val info = listState.layoutInfo
                val lastItem = info.visibleItemsInfo.lastOrNull { it.index == state.messages.lastIndex }
                if (lastItem != null) {
                    val viewportBottom = info.viewportEndOffset - info.afterContentPadding
                    val overflow = (lastItem.offset + lastItem.size) - viewportBottom
                    if (overflow > 0) {
                        listState.scrollBy(overflow.toFloat())
                    }
                }
            } finally {
                isAutoScrolling = false
            }
        }
    }

    // Auto-follow strictly by real viewport overflow so collapsed thinking updates never trigger
    // redundant scroll calls or LazyColumn item-animator resets.
    LaunchedEffect(state.activeConversationId, state.isGenerating) {
        if (!state.isGenerating) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val lastIdx = currentMessages.lastIndex
            val lastItem = info.visibleItemsInfo.lastOrNull { it.index == lastIdx }
            val viewportBottom = info.viewportEndOffset - info.afterContentPadding
            val overflow = if (lastItem != null) {
                (lastItem.offset + lastItem.size) - viewportBottom
            } else if (lastIdx >= 0 && listState.canScrollForward) {
                Int.MIN_VALUE
            } else {
                0
            }
            Triple(lastIdx, info.totalItemsCount, overflow)
        }
            .distinctUntilChanged()
            .collect { (lastIdx, totalItems, overflow) ->
                if (lastIdx < 0 || totalItems == 0 || !autoFollowBottom || searchVisible) return@collect
                if (listState.isScrollInProgress && !isAutoScrolling) return@collect
                if (overflow == Int.MIN_VALUE) {
                    isAutoScrolling = true
                    try {
                        listState.scrollToItem(lastIdx)
                    } finally {
                        isAutoScrolling = false
                    }
                } else if (overflow > 0) {
                    isAutoScrolling = true
                    try {
                        listState.scrollBy(overflow.toFloat())
                    } finally {
                        isAutoScrolling = false
                    }
                }
            }
    }

    val showScrollToBottom by remember {
        derivedStateOf {
            state.messages.isNotEmpty() && listState.canScrollForward
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
            ) {
                ChatTopBar(
                    isExpanded = isExpanded,
                    providerName = state.selectedProvider?.name,
                    providerColor = state.selectedProvider?.providerType?.badgeColor,
                    modelName = state.selectedModel?.displayName,
                    thinkModeActive = state.thinkModeEnabled,
                    searchGroundingActive = state.searchGroundingEnabled && state.selectedModel != null,
                    researchModeEnabled = state.researchModeEnabled && state.selectedModel != null,
                    termuxModeEnabled = state.termuxModeEnabled && state.selectedModel != null,
                    backendEnabled = state.backendEnabled,
                    canSearchMessages = state.messages.isNotEmpty(),
                    searchActive = searchVisible,
                    onOpenDrawer = onOpenDrawer,
                    onOpenModelSheet = onOpenModelSheet,
                    onToggleSearch = {
                        if (searchVisible) {
                            searchVisible = false
                            inChatSearchQuery = ""
                            activeSearchMatchIndex = 0
                            onClearFocus()
                        } else {
                            searchVisible = true
                        }
                    }
                )
                InChatSearchBar(
                    visible = searchVisible,
                    query = inChatSearchQuery,
                    activeMatchIndex = clampedMatchIndex,
                    matchCount = searchMatches.size,
                    onQueryChange = { inChatSearchQuery = it },
                    onPreviousMatch = {
                        if (searchMatches.isNotEmpty()) {
                            activeSearchMatchIndex = InChatSearchHelper.wrapMatchIndex(
                                currentIndex = clampedMatchIndex,
                                delta = -1,
                                total = searchMatches.size
                            )
                        }
                    },
                    onNextMatch = {
                        if (searchMatches.isNotEmpty()) {
                            activeSearchMatchIndex = InChatSearchHelper.wrapMatchIndex(
                                currentIndex = clampedMatchIndex,
                                delta = 1,
                                total = searchMatches.size
                            )
                        }
                    },
                    onClose = {
                        searchVisible = false
                        inChatSearchQuery = ""
                        activeSearchMatchIndex = 0
                        onClearFocus()
                    },
                    modifier = Modifier
                        .widthIn(max = 820.dp)
                        .align(Alignment.CenterHorizontally)
                )
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                state.pendingTermuxCommand?.let { pending ->
                    TermuxApprovalCard(
                        pending = pending,
                        onApprove = { onApproveTermuxCommand(pending.requestId) },
                        onDeny = { onDenyTermuxCommand(pending.requestId) },
                        modifier = Modifier
                            .widthIn(max = 820.dp)
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }
                state.runningTermuxCommand?.let { runningCmd ->
                    TermuxRunningCard(
                        command = runningCmd,
                        modifier = Modifier
                            .widthIn(max = 820.dp)
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }
                ChatComposer(
                    text = state.composerText,
                    activeModelName = state.selectedModel?.displayName,
                    supportsThinking = state.selectedModel?.supportsThinking == true,
                    thinkModeEnabled = state.thinkModeEnabled,
                    supportsSearchGrounding = state.selectedModel?.supportsSearchGrounding == true,
                    searchGroundingEnabled = state.searchGroundingEnabled,
                    researchModeEnabled = state.researchModeEnabled,
                    termuxModeEnabled = state.termuxModeEnabled,
                    termuxConfirmBeforeRun = state.termuxConfirmBeforeRun,
                    pendingAttachments = state.pendingAttachments,
                    isGenerating = state.isGenerating,
                    activeSkill = state.activeSkill,
                    showSlashMenu = state.showSlashMenu,
                    matchingSlashSkills = state.matchingSlashSkills,
                    usedContextTokens = state.usedContextTokens,
                    maxContextTokens = state.maxContextTokens,
                    contextUsageFraction = state.contextUsageFraction,
                    onTextChange = onComposerTextChange,
                    onSelectSlashSkill = onSelectSlashSkill,
                    onClearActiveSkill = onClearActiveSkill,
                    onOpenSkills = onOpenSkills,
                    onPickFile = onPickFile,
                    onRemoveAttachment = onRemoveAttachment,
                    onInspectAttachment = onInspectAttachment,
                    onToggleThinkMode = onToggleThinkMode,
                    onToggleSearchGrounding = onToggleSearchGrounding,
                    onToggleResearchMode = onToggleResearchMode,
                    onToggleTermuxMode = onToggleTermuxMode,
                    onSetTermuxConfirmBeforeRun = onSetTermuxConfirmBeforeRun,
                    onDisableTermuxMode = onDisableTermuxMode,
                    onSend = onSend,
                    onStop = onStop,
                    modifier = Modifier.widthIn(max = 820.dp)
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onClearFocus() })
                },
            contentAlignment = Alignment.TopCenter
        ) {
            AnimatedContent(
                targetState = state.messages.isEmpty(),
                transitionSpec = {
                    val softEase = CubicBezierEasing(0.28f, 0.0f, 0.20f, 1.0f)
                    (fadeIn(tween(380, easing = softEase)) + scaleIn(
                        initialScale = 0.98f,
                        animationSpec = tween(400, easing = softEase)
                    )) togetherWith (fadeOut(tween(300, easing = softEase)) + scaleOut(
                        targetScale = 0.985f,
                        animationSpec = tween(320, easing = softEase)
                    ))
                },
                label = "chat_empty_vs_list",
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 820.dp)
            ) { isEmpty ->
                if (isEmpty) {
                    ChatWelcomeCanvas(
                        hasModel = state.selectedModel != null,
                        providerName = state.selectedProvider?.name,
                        modelName = state.selectedModel?.displayName,
                        supportsThinking = state.selectedModel?.supportsThinking == true,
                        backendEnabled = state.backendEnabled,
                        skills = state.skills,
                        onOpenProviders = onOpenProviders,
                        onSelectSkill = onSelectSlashSkill,
                        onQuickPrompt = onQuickPrompt
                    )
                } else {
                    val lastAssistantId = state.messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.id
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        itemsIndexed(
                            items = state.messages,
                            key = { _, msg -> msg.id }
                        ) { index, msg ->
                            val shouldAnimate = remember(msg.id) { seenMessageIds.add(msg.id) }
                            MessageBubble(
                                message = msg,
                                isLastAssistant = msg.id == lastAssistantId,
                                onRegenerate = onRegenerate,
                                onContinue = onContinue,
                                onInspectAttachment = onInspectAttachment,
                                isGenerating = state.isGenerating,
                                isEditing = editingMessageId == msg.id,
                                hasMessagesAfter = index < state.messages.lastIndex,
                                onStartEdit = {
                                    if (!state.isGenerating) {
                                        editingMessageId = msg.id
                                    }
                                },
                                onCancelEdit = {
                                    editingMessageId = null
                                    onClearFocus()
                                },
                                onConfirmEdit = { newText ->
                                    editingMessageId = null
                                    onClearFocus()
                                    onEditAndResend(msg.id, newText)
                                },
                                highlightQuery = if (searchVisible) inChatSearchQuery else "",
                                isActiveSearchMatch = searchVisible && activeSearchMatch?.messageId == msg.id,
                                shouldAnimateEnter = shouldAnimate
                            )
                        }
                    }
                }
            }

            // Floating Scroll-to-Bottom Button
            AnimatedVisibility(
                visible = showScrollToBottom && editingMessageId == null,
                enter = fadeIn(tween(180)) +
                    scaleIn(initialScale = 0.8f, animationSpec = spring(stiffness = Spring.StiffnessMedium)) +
                    slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut(tween(150)) +
                    scaleOut(targetScale = 0.8f, animationSpec = tween(150)) +
                    slideOutVertically(targetOffsetY = { it / 2 }),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            ) {
                ScrollToBottomButton(
                    isStreaming = state.isGenerating,
                    onClick = {
                        autoFollowBottom = true
                        val lastIdx = state.messages.lastIndex
                        if (lastIdx >= 0) {
                            scope.launch {
                                isAutoScrolling = true
                                try {
                                    listState.animateScrollToItem(lastIdx)
                                    val info = listState.layoutInfo
                                    val lastItem = info.visibleItemsInfo.lastOrNull { it.index == lastIdx }
                                    if (lastItem != null) {
                                        val viewportBottom = info.viewportEndOffset - info.afterContentPadding
                                        val extra = (lastItem.offset + lastItem.size) - viewportBottom
                                        if (extra > 0) {
                                            listState.animateScrollBy(extra.toFloat())
                                        }
                                    }
                                } finally {
                                    isAutoScrolling = false
                                }
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun ScrollToBottomButton(
    isStreaming: Boolean,
    onClick: () -> Unit
) {
    val pulseAlpha = if (isStreaming) {
        val transition = rememberInfiniteTransition(label = "scroll_btn_pulse")
        val anim by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(680, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scroll_btn_alpha"
        )
        anim
    } else {
        0f
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.minimumInteractiveComponentSize()
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp,
            shadowElevation = 6.dp,
            border = androidx.compose.foundation.BorderStroke(
                width = 1.dp,
                color = if (isStreaming) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.4f + 0.45f * pulseAlpha)
                } else {
                    MaterialTheme.colorScheme.outline
                }
            ),
            modifier = Modifier
                .size(48.dp)
                .testTag("scroll_to_bottom_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.scroll_to_bottom_desc),
                    tint = if (isStreaming) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.size(24.dp)
                )
                if (isStreaming) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(9.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha))
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatTopBar(
    isExpanded: Boolean,
    providerName: String?,
    providerColor: Color?,
    modelName: String?,
    thinkModeActive: Boolean,
    searchGroundingActive: Boolean,
    researchModeEnabled: Boolean,
    termuxModeEnabled: Boolean,
    backendEnabled: Boolean,
    canSearchMessages: Boolean,
    searchActive: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenModelSheet: () -> Unit,
    onToggleSearch: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (!isExpanded) {
            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.testTag("open_drawer_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = stringResource(R.string.open_history_desc),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        } else {
            Spacer(modifier = Modifier.size(12.dp))
        }

        // Provider + Model Selector Pill
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
                .clickable(onClick = onOpenModelSheet)
                .testTag("model_switcher_pill")
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(providerColor ?: MaterialTheme.colorScheme.primary)
            )
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = modelName ?: stringResource(R.string.select_provider_model_fallback),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (providerName != null) {
                    Text(
                        text = providerName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (thinkModeActive) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = stringResource(R.string.think_mode_label),
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp)
                )
            }
            if (searchGroundingActive) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = stringResource(R.string.search_grounding_label),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (researchModeEnabled) {
                Icon(
                    imageVector = Icons.Rounded.School,
                    contentDescription = stringResource(R.string.research_mode_label),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (termuxModeEnabled) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = stringResource(R.string.termux_mode_label),
                    tint = EmeraldLive,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (backendEnabled) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(EmeraldLive)
                )
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = stringResource(R.string.switch_model_action),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        Box(
            modifier = Modifier.size(if (isExpanded && !canSearchMessages) 12.dp else 48.dp),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = canSearchMessages,
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.8f),
                exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.8f)
            ) {
                IconButton(
                    onClick = onToggleSearch,
                    modifier = Modifier.testTag("in_chat_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.in_chat_search_action),
                        tint = if (searchActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatWelcomeCanvas(
    hasModel: Boolean,
    providerName: String?,
    modelName: String?,
    supportsThinking: Boolean,
    backendEnabled: Boolean,
    skills: List<LlmSkill>,
    onOpenProviders: () -> Unit,
    onSelectSkill: (LlmSkill) -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Hero Banner Art
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .clip(RoundedCornerShape(26.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(26.dp))
        ) {
            val heroContext = LocalContext.current
            AsyncImage(
                model = ImageRequest.Builder(heroContext)
                    .data(R.drawable.img_chat_hero)
                    .crossfade(220)
                    .build(),
                contentDescription = stringResource(R.string.hero_banner_desc),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.background.copy(alpha = 0.88f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = if (hasModel) {
                        "\u2066$modelName ($providerName)\u2069${if (supportsThinking) " • ${stringResource(R.string.think_mode_label)}" else ""}"
                    } else {
                        stringResource(R.string.composer_placeholder_no_model)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Backend Mode Status Pill
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Storage,
                contentDescription = null,
                tint = if (backendEnabled) EmeraldLive else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(
                    if (backendEnabled) R.string.backend_active_pill else R.string.local_mode_pill
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!hasModel) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.add_first_key_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.add_first_key_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onOpenProviders,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("welcome_add_api_key_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(stringResource(R.string.add_provider_cta))
                }
            }
        } else {
            if (skills.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.skills_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        skills.take(6).forEach { skill ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                                        RoundedCornerShape(50)
                                    )
                                    .clickable { onSelectSkill(skill) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "/${skill.commandName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }

            val starters = listOf(
                stringResource(R.string.starter_prompt_1),
                stringResource(R.string.starter_prompt_2),
                stringResource(R.string.starter_prompt_3),
                stringResource(R.string.starter_prompt_4)
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.quick_prompts_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    starters.forEach { prompt ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                                .clickable { onQuickPrompt(prompt) }
                                .padding(horizontal = 14.dp, vertical = 11.dp)
                        ) {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}
