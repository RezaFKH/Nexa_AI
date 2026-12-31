package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.data.backup.ParsedBackupPreview
import com.example.data.backup.RestoreConflictMode
import com.example.data.model.ChatConversation
import com.example.data.repository.ChatRepository
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import com.example.update.AppUpdateError
import com.example.update.AppUpdateErrorKind
import com.example.update.AppUpdateManager
import com.example.update.GitHubRelease
import com.example.update.UpdateCheckResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

sealed class SettingsStatus {
    data object DirectMode : SettingsStatus()
    data object Connecting : SettingsStatus()
    data class Connected(val summary: String) : SettingsStatus()
    data class Error(val message: String?) : SettingsStatus()
}

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String) : AppUpdateState
    data class Available(val release: GitHubRelease) : AppUpdateState
    data class Downloading(
        val release: GitHubRelease,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progress: Float?
    ) : AppUpdateState
    data class ReadyToInstall(
        val release: GitHubRelease,
        val apkFile: File,
        val needsPermission: Boolean
    ) : AppUpdateState
    data class Error(
        val error: AppUpdateError,
        val retryRelease: GitHubRelease? = null
    ) : AppUpdateState
}

data class SettingsUiState(
    val backendEnabled: Boolean = false,
    val backendUrl: String = "http://10.0.2.2:3000",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val isTestingConnection: Boolean = false,
    val connectionSuccess: Boolean? = null,
    val status: SettingsStatus = SettingsStatus.DirectMode,
    val conversations: List<ChatConversation> = emptyList(),
    val messageCounts: Map<String, Int> = emptyMap(),
    val isBackupBusy: Boolean = false,
    val backupNotice: String? = null,
    val pendingRestorePreview: ParsedBackupPreview? = null,
    val updateState: AppUpdateState = AppUpdateState.Idle
)

class SettingsViewModel(
    private val repository: ChatRepository,
    private val appUpdateManager: AppUpdateManager
) : ViewModel() {
    private val _isTesting = MutableStateFlow(false)
    private val _connectionSuccess = MutableStateFlow<Boolean?>(null)
    private val _status = MutableStateFlow<SettingsStatus>(SettingsStatus.DirectMode)
    private val _isBackupBusy = MutableStateFlow(false)
    private val _backupNotice = MutableStateFlow<String?>(null)
    private val _pendingRestorePreview = MutableStateFlow<ParsedBackupPreview?>(null)
    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    private var updateJob: Job? = null

    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<SettingsUiState> = combine<Any?, SettingsUiState>(
        repository.preferencesStore.backendEnabled,
        repository.preferencesStore.backendUrl,
        repository.preferencesStore.themeMode,
        repository.preferencesStore.appLanguage,
        _isTesting,
        _connectionSuccess,
        _status,
        repository.observeConversations(),
        repository.observeConversationMessageCounts(),
        _isBackupBusy,
        _backupNotice,
        _pendingRestorePreview,
        _updateState
    ) { values ->
        SettingsUiState(
            backendEnabled = values[0] as Boolean,
            backendUrl = values[1] as String,
            themeMode = values[2] as ThemeMode,
            appLanguage = values[3] as AppLanguage,
            isTestingConnection = values[4] as Boolean,
            connectionSuccess = values[5] as Boolean?,
            status = values[6] as SettingsStatus,
            conversations = values[7] as List<ChatConversation>,
            messageCounts = values[8] as Map<String, Int>,
            isBackupBusy = values[9] as Boolean,
            backupNotice = values[10] as String?,
            pendingRestorePreview = values[11] as ParsedBackupPreview?,
            updateState = values[12] as AppUpdateState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState()
    )

    fun saveBackendConfig(enabled: Boolean, url: String) {
        viewModelScope.launch {
            repository.preferencesStore.setBackendConfig(enabled, url)
            if (!enabled) {
                _connectionSuccess.value = null
                _status.value = SettingsStatus.DirectMode
            }
        }
    }

    fun testAndSyncBackend(url: String) {
        viewModelScope.launch {
            _isTesting.value = true
            _connectionSuccess.value = null
            _status.value = SettingsStatus.Connecting
            repository.preferencesStore.setBackendConfig(true, url)
            repository.testAndSyncBackend(url.trim().trimEnd('/'))
                .onSuccess { msg ->
                    _connectionSuccess.value = true
                    _status.value = SettingsStatus.Connected(msg)
                }
                .onFailure { err ->
                    _connectionSuccess.value = false
                    _status.value = SettingsStatus.Error(err.message)
                }
            _isTesting.value = false
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            repository.preferencesStore.setThemeMode(mode)
        }
    }

    fun setAppLanguage(language: AppLanguage) {
        repository.preferencesStore.saveAppLanguageSync(language)
        viewModelScope.launch {
            repository.preferencesStore.setAppLanguage(language)
        }
    }

    fun suggestedBackupFileName(selectedIds: Set<String>): String {
        val convs = uiState.value.conversations.filter { it.id in selectedIds }
        val singleTitle = if (convs.size == 1) convs.first().title else null
        return repository.suggestedBackupFileName(selectedIds.size, singleTitle)
    }

    fun exportSelectedConversations(context: Context, uri: Uri, selectedIds: Set<String>) {
        if (selectedIds.isEmpty()) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            repository.exportBackupToUri(context, uri, selectedIds.toList())
                .onSuccess { count ->
                    _backupNotice.value = context.resources.getQuantityString(
                        R.plurals.backup_export_success,
                        count,
                        count
                    )
                }
                .onFailure { err ->
                    _backupNotice.value = err.message ?: context.getString(R.string.backup_export_failed)
                }
            _isBackupBusy.value = false
        }
    }

    fun inspectBackupFile(context: Context, uri: Uri) {
        viewModelScope.launch {
            _isBackupBusy.value = true
            repository.inspectBackupFromUri(context, uri)
                .onSuccess { preview ->
                    _pendingRestorePreview.value = preview
                }
                .onFailure { err ->
                    _backupNotice.value = err.message ?: context.getString(R.string.restore_invalid_file)
                }
            _isBackupBusy.value = false
        }
    }

    fun confirmRestore(
        context: Context,
        selectedIds: Set<String>,
        conflictMode: RestoreConflictMode
    ) {
        val preview = _pendingRestorePreview.value ?: return
        val entries = preview.backup.conversations.filter { it.conversation.id in selectedIds }
        if (entries.isEmpty()) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            val suffix = context.getString(R.string.restored_title_suffix)
            repository.restoreBackupEntries(entries, conflictMode, copyTitleSuffix = suffix)
                .onSuccess { summary ->
                    _pendingRestorePreview.value = null
                    _backupNotice.value = context.resources.getQuantityString(
                        R.plurals.restore_success_summary,
                        summary.restoredCount,
                        summary.restoredCount,
                        summary.messageCount
                    )
                }
                .onFailure { err ->
                    _backupNotice.value = err.message ?: context.getString(R.string.restore_failed)
                }
            _isBackupBusy.value = false
        }
    }

    fun dismissRestorePreview() {
        _pendingRestorePreview.value = null
    }

    fun clearBackupNotice() {
        _backupNotice.value = null
    }

    fun checkForUpdates() {
        if (_updateState.value is AppUpdateState.Checking ||
            _updateState.value is AppUpdateState.Downloading
        ) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _updateState.value = AppUpdateState.Checking
            when (
                val result = appUpdateManager.checkLatestRelease(
                    currentVersionName = BuildConfig.VERSION_NAME,
                    currentVersionCode = BuildConfig.VERSION_CODE
                )
            ) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _updateState.value = AppUpdateState.Available(result.release)
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateState.value = AppUpdateState.UpToDate(result.currentVersion)
                }
                is UpdateCheckResult.Failure -> {
                    _updateState.value = AppUpdateState.Error(error = result.error)
                }
            }
        }
    }

    fun startUpdateDownload(context: Context, release: GitHubRelease) {
        if (_updateState.value is AppUpdateState.Downloading) return
        val appContext = context.applicationContext
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _updateState.value = AppUpdateState.Downloading(
                release = release,
                bytesDownloaded = 0L,
                totalBytes = release.apkSizeBytes.takeIf { it > 0L } ?: -1L,
                progress = if (release.apkSizeBytes > 0L) 0f else null
            )
            try {
                val result = appUpdateManager.downloadApk(
                    context = appContext,
                    release = release,
                    onProgress = { downloaded, total ->
                        val frac = if (total > 0L) {
                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            null
                        }
                        _updateState.value = AppUpdateState.Downloading(
                            release = release,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            progress = frac
                        )
                    }
                )
                result.onSuccess { apkFile ->
                    val needsPerm = !appUpdateManager.canRequestPackageInstalls(appContext)
                    _updateState.value = AppUpdateState.ReadyToInstall(
                        release = release,
                        apkFile = apkFile,
                        needsPermission = needsPerm
                    )
                }.onFailure { err ->
                    val kind = when (err) {
                        is SecurityException, is IllegalArgumentException -> AppUpdateErrorKind.INVALID_URL
                        is AppUpdateManager.InvalidApkException -> AppUpdateErrorKind.INVALID_APK
                        else -> AppUpdateErrorKind.DOWNLOAD_FAILED
                    }
                    _updateState.value = AppUpdateState.Error(
                        error = AppUpdateError(kind, err.localizedMessage),
                        retryRelease = release
                    )
                }
            } catch (ce: CancellationException) {
                if (_updateState.value is AppUpdateState.Downloading) {
                    _updateState.value = AppUpdateState.Idle
                }
                throw ce
            }
        }
    }

    fun cancelUpdateDownload() {
        updateJob?.cancel()
        updateJob = null
        _updateState.value = AppUpdateState.Idle
    }

    fun dismissUpdateDialog() {
        if (_updateState.value is AppUpdateState.Downloading) return
        _updateState.value = AppUpdateState.Idle
    }

    fun refreshInstallPermissionState(context: Context) {
        val current = _updateState.value
        if (current is AppUpdateState.ReadyToInstall) {
            val needsPerm = !appUpdateManager.canRequestPackageInstalls(context)
            _updateState.value = current.copy(needsPermission = needsPerm)
        }
    }

    companion object {
        fun factory(
            repository: ChatRepository,
            appUpdateManager: AppUpdateManager
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(repository, appUpdateManager) as T
                }
            }
    }
}
