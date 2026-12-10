package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.backup.ParsedBackupPreview
import com.example.data.backup.RestoreConflictMode
import com.example.data.model.ChatConversation
import com.example.data.repository.ChatRepository
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed class SettingsStatus {
    data object DirectMode : SettingsStatus()
    data object Connecting : SettingsStatus()
    data class Connected(val summary: String) : SettingsStatus()
    data class Error(val message: String?) : SettingsStatus()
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
    val pendingRestorePreview: ParsedBackupPreview? = null
)

class SettingsViewModel(private val repository: ChatRepository) : ViewModel() {
    private val _isTesting = MutableStateFlow(false)
    private val _connectionSuccess = MutableStateFlow<Boolean?>(null)
    private val _status = MutableStateFlow<SettingsStatus>(SettingsStatus.DirectMode)
    private val _isBackupBusy = MutableStateFlow(false)
    private val _backupNotice = MutableStateFlow<String?>(null)
    private val _pendingRestorePreview = MutableStateFlow<ParsedBackupPreview?>(null)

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
        _pendingRestorePreview
    ) { values ->
        val enabled = values[0] as Boolean
        val url = values[1] as String
        val theme = values[2] as ThemeMode
        val language = values[3] as AppLanguage
        val testing = values[4] as Boolean
        val success = values[5] as Boolean?
        val status = values[6] as SettingsStatus
        val conversations = values[7] as List<ChatConversation>
        val messageCounts = values[8] as Map<String, Int>
        val backupBusy = values[9] as Boolean
        val backupNotice = values[10] as String?
        val restorePreview = values[11] as ParsedBackupPreview?

        SettingsUiState(
            backendEnabled = enabled,
            backendUrl = url,
            themeMode = theme,
            appLanguage = language,
            isTestingConnection = testing,
            connectionSuccess = success,
            status = status,
            conversations = conversations,
            messageCounts = messageCounts,
            isBackupBusy = backupBusy,
            backupNotice = backupNotice,
            pendingRestorePreview = restorePreview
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

    companion object {
        fun factory(repository: ChatRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(repository) as T
                }
            }
    }
}
