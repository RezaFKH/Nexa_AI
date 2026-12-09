package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.AiProvider
import com.example.data.model.ProviderType
import com.example.data.model.ProviderWithModels
import com.example.data.repository.ChatRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProvidersUiState(
    val providers: List<ProviderWithModels> = emptyList(),
    val isLoaded: Boolean = false,
    val isVerifying: Boolean = false,
    val refreshingProviderId: String? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

class ProvidersViewModel(private val repository: ChatRepository) : ViewModel() {
    private val _isVerifying = MutableStateFlow(false)
    private val _refreshingId = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)
    private val _success = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ProvidersUiState> = combine(
        repository.observeProvidersWithModels(),
        _isVerifying,
        _refreshingId,
        _error,
        _success
    ) { providers, verifying, refreshing, error, success ->
        ProvidersUiState(
            providers = providers,
            isLoaded = true,
            isVerifying = verifying,
            refreshingProviderId = refreshing,
            errorMessage = error,
            successMessage = success
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ProvidersUiState()
    )

    fun addProvider(
        name: String,
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String,
        onSuccess: () -> Unit
    ) {
        if (apiKey.isBlank()) {
            _error.value = "Please enter a valid API key."
            return
        }
        viewModelScope.launch {
            _isVerifying.value = true
            _error.value = null
            _success.value = null
            repository.addProviderAndFetchModels(
                name = name.ifBlank { providerType.displayName },
                providerType = providerType,
                baseUrl = baseUrl.ifBlank { providerType.defaultBaseUrl },
                apiKey = apiKey
            ).onSuccess { pwm ->
                _success.value = "Added ${pwm.provider.name} with ${pwm.models.size} models."
                onSuccess()
            }.onFailure { err ->
                _error.value = err.message ?: "Failed to verify key or fetch models."
            }
            _isVerifying.value = false
        }
    }

    fun updateProvider(
        existingProvider: AiProvider,
        name: String,
        providerType: ProviderType,
        baseUrl: String,
        apiKey: String,
        onSuccess: () -> Unit
    ) {
        if (apiKey.isBlank()) {
            _error.value = "Please enter a valid API key."
            return
        }
        viewModelScope.launch {
            _isVerifying.value = true
            _error.value = null
            _success.value = null
            repository.updateProviderAndFetchModels(
                provider = existingProvider,
                name = name.ifBlank { providerType.displayName },
                providerType = providerType,
                baseUrl = baseUrl.ifBlank { providerType.defaultBaseUrl },
                apiKey = apiKey
            ).onSuccess { pwm ->
                _success.value = "Updated ${pwm.provider.name} with ${pwm.models.size} models."
                onSuccess()
            }.onFailure { err ->
                _error.value = err.message ?: "Failed to verify key or fetch models."
            }
            _isVerifying.value = false
        }
    }

    fun refreshModels(provider: AiProvider) {
        viewModelScope.launch {
            _refreshingId.value = provider.id
            _error.value = null
            _success.value = null
            repository.refreshModels(provider)
                .onSuccess { models ->
                    _success.value = "Refreshed ${models.size} models for ${provider.name}."
                }
                .onFailure { err ->
                    _error.value = err.message ?: "Could not refresh models."
                }
            _refreshingId.value = null
        }
    }

    fun deleteProvider(providerId: String) {
        viewModelScope.launch {
            repository.deleteProvider(providerId)
            _success.value = "Provider removed."
        }
    }

    fun clearMessages() {
        _error.value = null
        _success.value = null
    }

    companion object {
        fun factory(repository: ChatRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ProvidersViewModel(repository) as T
                }
            }
    }
}
