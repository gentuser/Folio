package io.github.gentuser.folio.ui.screens

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.repository.DocumentRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val isLoading: Boolean = true,
    val basePath: String = "",
    val workspaces: List<DocumentRepository.WorkspaceStat> = emptyList(),
    val statusMessage: String? = null
)

class SettingsViewModel(
    private val repository: DocumentRepository,
    @Suppress("unused") private val application: Application
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching {
                repository.getWorkspaceStats()
            }.onSuccess { stats ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        basePath = repository.workspacesBasePath(),
                        workspaces = stats,
                        statusMessage = null
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoading = false, statusMessage = "Impossibile leggere le aree di lavoro") }
            }
        }
    }

    fun createWorkspace(name: String) {
        viewModelScope.launch {
            when (val result = runCatching { repository.createWorkspace(name) }.getOrNull()) {
                is DocumentRepository.WorkspaceResult.Success -> {
                    _uiState.update { it.copy(statusMessage = "Area di lavoro \"${result.workspace.displayName}\" creata") }
                    refresh()
                }
                is DocumentRepository.WorkspaceResult.Error ->
                    _uiState.update { it.copy(statusMessage = result.message) }
                null -> _uiState.update { it.copy(statusMessage = "Creazione area di lavoro non riuscita") }
            }
        }
    }

    fun renameWorkspace(workspaceId: Long, name: String) {
        viewModelScope.launch {
            when (val result = runCatching { repository.renameWorkspace(workspaceId, name) }.getOrNull()) {
                is DocumentRepository.WorkspaceResult.Success -> {
                    _uiState.update { it.copy(statusMessage = "Area di lavoro rinominata") }
                    refresh()
                }
                is DocumentRepository.WorkspaceResult.Error ->
                    _uiState.update { it.copy(statusMessage = result.message) }
                null -> _uiState.update { it.copy(statusMessage = "Impossibile rinominare la cartella.") }
            }
        }
    }

    fun deleteWorkspace(workspaceId: Long, moveToGenerale: Boolean) {
        viewModelScope.launch {
            val deleted = runCatching {
                repository.deleteWorkspace(workspaceId, moveToGenerale)
            }.getOrDefault(false)
            if (deleted) {
                _uiState.update {
                    it.copy(
                        statusMessage = if (moveToGenerale) {
                            "Documenti spostati in Generale ed area eliminata."
                        } else {
                            "Area di lavoro e documenti eliminati."
                        }
                    )
                }
                refresh()
            } else {
                _uiState.update { it.copy(statusMessage = "Eliminazione area di lavoro non riuscita") }
            }
        }
    }

    companion object {
        fun factory(repository: DocumentRepository, application: Application) =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SettingsViewModel(repository, application) as T
            }
    }
}
