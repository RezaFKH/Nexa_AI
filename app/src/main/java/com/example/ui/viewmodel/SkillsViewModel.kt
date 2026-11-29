package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.LlmSkill
import com.example.data.repository.ChatRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SkillsUiState(
    val skills: List<LlmSkill> = emptyList(),
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

class SkillsViewModel(private val repository: ChatRepository) : ViewModel() {
    private val _isSaving = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    private val _success = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            repository.seedStarterSkillsIfNeeded()
        }
    }

    val uiState: StateFlow<SkillsUiState> = combine(
        repository.observeSkills(),
        _isSaving,
        _error,
        _success
    ) { skills, saving, error, success ->
        SkillsUiState(
            skills = skills,
            isSaving = saving,
            errorMessage = error,
            successMessage = success
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SkillsUiState()
    )

    fun saveSkill(
        existingId: String?,
        commandName: String,
        title: String,
        description: String,
        systemInstructions: String,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            _error.value = null
            repository.saveSkill(
                existingId = existingId,
                commandName = commandName,
                title = title,
                description = description,
                systemInstructions = systemInstructions
            ).onSuccess { saved ->
                _success.value = "Saved /${saved.commandName}"
                onSuccess()
            }.onFailure { err ->
                _error.value = err.message ?: "Failed to save skill."
            }
            _isSaving.value = false
        }
    }

    fun deleteSkill(skillId: String) {
        viewModelScope.launch {
            repository.deleteSkill(skillId)
            _success.value = "Skill deleted."
        }
    }

    fun sanitizeCommandPreview(raw: String): String = repository.sanitizeSkillCommand(raw)

    fun clearMessages() {
        _error.value = null
        _success.value = null
    }

    companion object {
        fun factory(repository: ChatRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SkillsViewModel(repository) as T
                }
            }
    }
}
