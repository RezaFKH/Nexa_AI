package com.example.ui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Storage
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.example.ui.components.MessageBubble
import com.example.ui.components.ModelSwitcherSheet
import com.example.ui.theme.EmeraldLive
import com.example.ui.viewmodel.ChatToast
import com.example.ui.viewmodel.ChatUiState
import com.example.ui.viewmodel.ChatViewModel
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
    var inspectedAttachment by remember { mutableStateOf<ChatAttachment?>(null) }

    val listFocusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboard: () -> Unit = {
        listFocusManager.clearFocus(force = true)
        softwareKeyboard?.hide()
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
                onNewChat = {
                    dismissKeyboard()
                    viewModel.startNewChat()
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
                onSend = { viewModel.sendMessage() },
                onStop = viewModel::stopGeneration,
                onRegenerate = viewModel::regenerateLastResponse,
                onQuickPrompt = { prompt -> viewModel.sendMessage(prompt) },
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
    onNewChat: () -> Unit,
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
    onSend: () -> Unit,
    onStop: () -> Unit,
    onRegenerate: () -> Unit,
    onQuickPrompt: (String) -> Unit,
    onOpenProviders: () -> Unit
) {
    val listState = rememberLazyListState()
    val seenMessageIds = remember(state.activeConversationId) {
        if (state.isGenerating && state.messages.size <= 2) {
            mutableSetOf()
        } else {
            state.messages.mapTo(mutableSetOf()) { it.id }
        }
    }

    val currentMessages by rememberUpdatedState(state.messages)
    var autoFollowBottom by remember(state.activeConversationId) { mutableStateOf(true) }

    // Track whether the user has scrolled up away from the bottom edge
    LaunchedEffect(state.activeConversationId) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .distinctUntilChanged()
            .collect { (scrolling, canScrollForward) ->
                if (!canScrollForward) {
                    autoFollowBottom = true
                } else if (scrolling) {
                    autoFollowBottom = false
                }
            }
    }

    LaunchedEffect(state.activeConversationId, state.messages.size) {
        if (state.messages.isNotEmpty() && !listState.isScrollInProgress) {
            autoFollowBottom = true
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    LaunchedEffect(state.activeConversationId, state.isGenerating) {
        if (!state.isGenerating) return@LaunchedEffect
        snapshotFlow {
            val last = currentMessages.lastOrNull()
            Triple(
                currentMessages.size,
                last?.content?.length ?: 0,
                last?.thinkingContent?.length ?: 0
            )
        }
            .distinctUntilChanged()
            .collect {
                val lastIdx = currentMessages.lastIndex
                if (lastIdx >= 0 && autoFollowBottom && !listState.isScrollInProgress) {
                    listState.scrollToItem(lastIdx, 100_000)
                }
            }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ChatTopBar(
                isExpanded = isExpanded,
                providerName = state.selectedProvider?.name,
                providerColor = state.selectedProvider?.providerType?.badgeColor,
                modelName = state.selectedModel?.displayName,
                thinkModeActive = state.thinkModeEnabled,
                searchGroundingActive = state.searchGroundingEnabled && state.selectedModel != null,
                researchModeEnabled = state.researchModeEnabled && state.selectedModel != null,
                backendEnabled = state.backendEnabled,
                onOpenDrawer = onOpenDrawer,
                onOpenModelSheet = onOpenModelSheet,
                onNewChat = onNewChat
            )
        },
        bottomBar = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                ChatComposer(
                    text = state.composerText,
                    activeModelName = state.selectedModel?.displayName,
                    supportsThinking = state.selectedModel?.supportsThinking == true,
                    thinkModeEnabled = state.thinkModeEnabled,
                    supportsSearchGrounding = state.selectedModel?.supportsSearchGrounding == true,
                    searchGroundingEnabled = state.searchGroundingEnabled,
                    researchModeEnabled = state.researchModeEnabled,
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
                        ) { _, msg ->
                            val shouldAnimate = remember(msg.id) { seenMessageIds.add(msg.id) }
                            val itemModifier = if (msg.isStreaming) {
                                Modifier.animateItem(
                                    fadeInSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                                    placementSpec = null,
                                    fadeOutSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                                )
                            } else {
                                Modifier.animateItem(
                                    fadeInSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                    placementSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    ),
                                    fadeOutSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                                )
                            }
                            MessageBubble(
                                message = msg,
                                isLastAssistant = msg.id == lastAssistantId,
                                onRegenerate = onRegenerate,
                                onInspectAttachment = onInspectAttachment,
                                shouldAnimateEnter = shouldAnimate,
                                modifier = itemModifier
                            )
                        }
                    }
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
    backendEnabled: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenModelSheet: () -> Unit,
    onNewChat: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f))
            .statusBarsPadding()
            .padding(horizontal = 10.dp, vertical = 10.dp),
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

        IconButton(
            onClick = onNewChat,
            modifier = Modifier.testTag("top_new_chat_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.EditNote,
                contentDescription = stringResource(R.string.nav_new_chat),
                tint = MaterialTheme.colorScheme.onSurface
            )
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
