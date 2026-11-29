package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
    val status: SettingsStatus = SettingsStatus.DirectMode
)

class SettingsViewModel(private val repository: ChatRepository) : ViewModel() {
    private val _isTesting = MutableStateFlow(false)
    private val _connectionSuccess = MutableStateFlow<Boolean?>(null)
    private val _status = MutableStateFlow<SettingsStatus>(SettingsStatus.DirectMode)

    val uiState: StateFlow<SettingsUiState> = combine<Any?, SettingsUiState>(
        repository.preferencesStore.backendEnabled,
        repository.preferencesStore.backendUrl,
        repository.preferencesStore.themeMode,
        repository.preferencesStore.appLanguage,
        _isTesting,
        _connectionSuccess,
        _status
    ) { values ->
        val enabled = values[0] as Boolean
        val url = values[1] as String
        val theme = values[2] as ThemeMode
        val language = values[3] as AppLanguage
        val testing = values[4] as Boolean
        val success = values[5] as Boolean?
        val status = values[6] as SettingsStatus

        SettingsUiState(
            backendEnabled = enabled,
            backendUrl = url,
            themeMode = theme,
            appLanguage = language,
            isTestingConnection = testing,
            connectionSuccess = success,
            status = status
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
