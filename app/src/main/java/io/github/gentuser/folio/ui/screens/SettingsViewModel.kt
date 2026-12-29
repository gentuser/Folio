package io.github.gentuser.folio.ui.screens

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.ImportManager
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

/** Avanzamento importazione in corso: null quando non attiva. */
data class ImportProgress(val done: Int, val total: Int)

class SettingsViewModel(
    private val repository: DocumentRepository,
    private val application: Application
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _importProgress = MutableStateFlow<ImportProgress?>(null)
    val importProgress: StateFlow<ImportProgress?> = _importProgress.asStateFlow()

    init {
        refresh()
    }

    fun refresh(keepStatus: Boolean = false) {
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
                        statusMessage = if (keepStatus) it.statusMessage else null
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

    /** Importa in blocco PDF/immagini dalla cartella SAF scelta (es. CamScanner). */
    fun importFromTree(treeUri: Uri) {
        viewModelScope.launch {
            _importProgress.value = ImportProgress(0, 0)
            val result = runCatching {
                ImportManager(application, repository).importFromTree(treeUri) { done, total ->
                    _importProgress.value = ImportProgress(done, total)
                }
            }.getOrElse {
                _importProgress.value = null
                _uiState.update { it.copy(statusMessage = "Importazione non riuscita") }
                return@launch
            }
            _importProgress.value = null
            refresh(keepStatus = true)
            _uiState.update {
                it.copy(
                    statusMessage = buildString {
                        append("Importati ${result.imported} documenti")
                        if (result.skipped > 0) {
                            append(" (${result.skipped} saltati perché già presenti)")
                        }
                        if (result.failed > 0) append(", ${result.failed} non importati")
                    }
                )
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
