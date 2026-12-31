package com.example.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AetherChatApp
import com.example.R
import com.example.data.model.AiProvider
import com.example.ui.components.ApiKeysAndModelsSection
import com.example.ui.components.AppUpdateCard
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.BackupAndRestoreCard
import com.example.ui.components.ProviderEditorBottomSheet
import com.example.ui.components.RestorePreviewBottomSheet
import com.example.ui.components.SelectBackupConversationsSheet
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.AppUpdateState
import com.example.ui.viewmodel.ProvidersViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.util.LocaleHelper
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    providersViewModel: ProvidersViewModel,
    openAddProviderOnLaunch: Boolean = false,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val providersState by providersViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val appUpdateManager = remember(context) {
        (context.applicationContext as AetherChatApp).container.appUpdateManager
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshInstallPermissionState(context)
    }

    // Track which APK path we already auto-launched so recompositions do not re-trigger the installer.
    var autoLaunchedApkPath by remember { mutableStateOf<String?>(null) }

    val launchInstaller: (AppUpdateState.ReadyToInstall) -> Unit = { ready ->
        runCatching {
            context.startActivity(appUpdateManager.createInstallIntent(context, ready.apkFile))
        }
    }

    LaunchedEffect(state.updateState) {
        val current = state.updateState
        if (current is AppUpdateState.ReadyToInstall && !current.needsPermission) {
            val path = current.apkFile.absolutePath
            if (autoLaunchedApkPath != path) {
                autoLaunchedApkPath = path
                launchInstaller(current)
            }
        } else if (current is AppUpdateState.Idle || current is AppUpdateState.Checking) {
            autoLaunchedApkPath = null
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshInstallPermissionState(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showProviderSheet by rememberSaveable { mutableStateOf(false) }
    var editingProviderId by rememberSaveable { mutableStateOf<String?>(null) }
    var handledLaunchAdd by rememberSaveable { mutableStateOf(false) }

    var showBackupPicker by rememberSaveable { mutableStateOf(false) }
    var pendingExportIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val ids = pendingExportIds.toSet()
        pendingExportIds = emptyList()
        if (uri != null && ids.isNotEmpty()) {
            showBackupPicker = false
            viewModel.exportSelectedConversations(context, uri, ids)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.inspectBackupFile(context, uri)
        }
    }

    val editingProvider: AiProvider? = remember(editingProviderId, providersState.providers) {
        editingProviderId?.let { id ->
            providersState.providers.firstOrNull { it.provider.id == id }?.provider
        }
    }

    LaunchedEffect(openAddProviderOnLaunch) {
        if (openAddProviderOnLaunch && !handledLaunchAdd) {
            handledLaunchAdd = true
            editingProviderId = null
            showProviderSheet = true
        }
    }

    LaunchedEffect(providersState.errorMessage, providersState.successMessage) {
        val msg = providersState.errorMessage ?: providersState.successMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            providersViewModel.clearMessages()
        }
    }

    LaunchedEffect(state.backupNotice) {
        val notice = state.backupNotice
        if (notice != null) {
            snackbarHostState.showSnackbar(notice)
            viewModel.clearBackupNotice()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_settings)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back_action)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // API Keys & Models Section
                ApiKeysAndModelsSection(
                    state = providersState,
                    onAddClick = {
                        providersViewModel.clearMessages()
                        editingProviderId = null
                        showProviderSheet = true
                    },
                    onEditClick = { provider ->
                        providersViewModel.clearMessages()
                        editingProviderId = provider.id
                        showProviderSheet = true
                    },
                    onRefreshClick = { provider ->
                        providersViewModel.refreshModels(provider)
                    },
                    onDeleteClick = { providerId ->
                        providersViewModel.deleteProvider(providerId)
                    }
                )

                // Conversation Backup & Restore Card
                BackupAndRestoreCard(
                    conversationsCount = state.conversations.size,
                    isBusy = state.isBackupBusy,
                    onOpenBackupPicker = { showBackupPicker = true },
                    onOpenRestorePicker = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )

                // In-App GitHub Release Updater Card (RezaFKH/Nexa_AI)
                AppUpdateCard(
                    updateState = state.updateState,
                    onCheckForUpdates = { viewModel.checkForUpdates() }
                )

                // Language Selector Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.language_section_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            AppLanguage.SYSTEM to stringResource(R.string.language_system),
                            AppLanguage.ENGLISH to stringResource(R.string.language_english),
                            AppLanguage.PERSIAN to stringResource(R.string.language_persian)
                        ).forEach { (lang, label) ->
                            val selected = state.appLanguage == lang
                            val pillBg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                                animationSpec = tween(220),
                                label = "lang_bg_${lang.name}"
                            )
                            val pillBorder by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                animationSpec = tween(220),
                                label = "lang_border_${lang.name}"
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(pillBg)
                                    .border(1.dp, pillBorder, RoundedCornerShape(14.dp))
                                    .clickable {
                                        if (!selected) {
                                            viewModel.setAppLanguage(lang)
                                            LocaleHelper.applyLanguage(context, lang)
                                        }
                                    }
                                    .testTag("language_${lang.name.lowercase(Locale.ROOT)}")
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Theme Appearance Selector
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.appearance_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Triple(ThemeMode.SYSTEM, stringResource(R.string.theme_system), Icons.Rounded.SettingsSuggest),
                            Triple(ThemeMode.LIGHT, stringResource(R.string.theme_light), Icons.Rounded.LightMode),
                            Triple(ThemeMode.DARK, stringResource(R.string.theme_dark), Icons.Rounded.DarkMode)
                        ).forEach { (mode, label, icon) ->
                            val selected = state.themeMode == mode
                            val pillBg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                                animationSpec = tween(220),
                                label = "theme_bg_${mode.name}"
                            )
                            val pillBorder by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                animationSpec = tween(220),
                                label = "theme_border_${mode.name}"
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(pillBg)
                                    .border(1.dp, pillBorder, RoundedCornerShape(14.dp))
                                    .clickable { viewModel.setThemeMode(mode) }
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProviderSheet) {
        ProviderEditorBottomSheet(
            initialProvider = editingProvider,
            isVerifying = providersState.isVerifying,
            errorMessage = providersState.errorMessage,
            onSave = { name, type, baseUrl, apiKey ->
                val target = editingProvider
                if (target == null) {
                    providersViewModel.addProvider(name, type, baseUrl, apiKey) {
                        showProviderSheet = false
                        editingProviderId = null
                    }
                } else {
                    providersViewModel.updateProvider(target, name, type, baseUrl, apiKey) {
                        showProviderSheet = false
                        editingProviderId = null
                    }
                }
            },
            onDismiss = {
                showProviderSheet = false
                editingProviderId = null
                providersViewModel.clearMessages()
            }
        )
    }

    if (showBackupPicker) {
        SelectBackupConversationsSheet(
            conversations = state.conversations,
            messageCounts = state.messageCounts,
            isBusy = state.isBackupBusy,
            onExportSelected = { selectedIds ->
                pendingExportIds = selectedIds.toList()
                exportBackupLauncher.launch(viewModel.suggestedBackupFileName(selectedIds))
            },
            onDismiss = { showBackupPicker = false }
        )
    }

    state.pendingRestorePreview?.let { preview ->
        RestorePreviewBottomSheet(
            preview = preview,
            isBusy = state.isBackupBusy,
            onConfirmRestore = { selectedIds, conflictMode ->
                viewModel.confirmRestore(context, selectedIds, conflictMode)
            },
            onDismiss = { viewModel.dismissRestorePreview() }
        )
    }

    AppUpdateDialog(
        state = state.updateState,
        onStartDownload = { release -> viewModel.startUpdateDownload(context, release) },
        onCancelDownload = { viewModel.cancelUpdateDownload() },
        onDismiss = { viewModel.dismissUpdateDialog() },
        onOpenPermissionSettings = {
            runCatching {
                unknownSourcesLauncher.launch(appUpdateManager.createUnknownSourcesSettingsIntent(context))
            }
        },
        onInstallNow = launchInstaller
    )
}
