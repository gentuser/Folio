package io.github.gentuser.folio.ui.screens

import android.app.Application
import io.github.gentuser.folio.R
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.BackupManager
import io.github.gentuser.folio.domain.ImportManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val isLoading: Boolean = true,
    val basePath: String = "",
    val workspaces: List<DocumentRepository.WorkspaceStat> = emptyList(),
    val statusMessage: String? = null,
    val hasSignature: Boolean = false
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

    /** Primo caricamento completato: i refresh successivi non devono
     *  mostrare lo spinner, altrimenti la schermata si smonta e lo
     *  scroll azzerato a ogni toggle/azione. */
    private var hasLoaded = false

    fun refresh(keepStatus: Boolean = false) {
        viewModelScope.launch {
            if (!hasLoaded) _uiState.update { it.copy(isLoading = true) }
            runCatching {
                repository.getWorkspaceStats()
            }.onSuccess { stats ->
                hasLoaded = true
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        basePath = repository.workspacesBasePath(),
                        workspaces = stats,
                        hasSignature = repository.hasSignature(),
                        statusMessage = if (keepStatus) it.statusMessage else null
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoading = false, statusMessage = application.getString(R.string.cannot_read_workspaces)) }
            }
        }
    }

    fun createWorkspace(name: String) {
        viewModelScope.launch {
            when (val result = runCatching { repository.createWorkspace(name) }.getOrNull()) {
                is DocumentRepository.WorkspaceResult.Success -> {
                    _uiState.update { it.copy(statusMessage = application.getString(R.string.workspace_created, result.workspace.displayName)) }
                    refresh()
                }
                is DocumentRepository.WorkspaceResult.Error ->
                    _uiState.update { it.copy(statusMessage = application.getString(result.messageRes)) }
                null -> _uiState.update { it.copy(statusMessage = application.getString(R.string.workspace_create_failed)) }
            }
        }
    }

    fun renameWorkspace(workspaceId: Long, name: String) {
        viewModelScope.launch {
            when (val result = runCatching { repository.renameWorkspace(workspaceId, name) }.getOrNull()) {
                is DocumentRepository.WorkspaceResult.Success -> {
                    _uiState.update { it.copy(statusMessage = application.getString(R.string.workspace_renamed)) }
                    refresh()
                }
                is DocumentRepository.WorkspaceResult.Error ->
                    _uiState.update { it.copy(statusMessage = application.getString(result.messageRes)) }
                null -> _uiState.update { it.copy(statusMessage = application.getString(R.string.rename_folder_failed)) }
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
                _uiState.update { it.copy(statusMessage = application.getString(R.string.import_failed)) }
                return@launch
            }
            _importProgress.value = null
            refresh(keepStatus = true)
            _uiState.update {
                it.copy(
                    statusMessage = buildString {
                        append(application.getString(R.string.imported_summary, result.imported))
                        if (result.skipped > 0) {
                            append(" (")
                            append(application.getString(R.string.imported_skipped, result.skipped))
                            append(")")
                        }
                        if (result.failed > 0) {
                            append(", ")
                            append(application.getString(R.string.imported_failed, result.failed))
                        }
                    }
                )
            }
        }
    }

    /**
     * Copia l'immagine firma scelta dal picker in un file pending e lo
     * restituisce: l'elaborazione (ritaglio + filtro + PNG trasparente)
     * avviene in CropAndEnhanceScreen in modalita' firma. Null se la
     * copia fallisce.
     */
    suspend fun copySignatureImport(uri: Uri): File? {
        val temp = repository.newPendingFile("jpg")
        val copied = withContext(Dispatchers.IO) {
            runCatching {
                application.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                } ?: error(application.getString(R.string.cannot_read_image))
            }.isSuccess
        }
        return if (copied) temp else {
            withContext(Dispatchers.IO) { temp.delete() }
            null
        }
    }

    /** File della firma salvata (`signature.png`), null se assente. */
    fun signatureFile(): File? = repository.signatureFile().takeIf { it.exists() }

    /** Copia `signature.png` (sfondo trasparente) nella destinazione SAF scelta. */
    fun exportSignature(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    application.contentResolver.openOutputStream(uri)?.use { out ->
                        repository.signatureFile().inputStream().use { it.copyTo(out) }
                    } ?: error("no output stream")
                }.isSuccess
            }
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) application.getString(R.string.signature_exported)
                    else application.getString(R.string.signature_export_failed)
                )
            }
        }
    }

    fun deleteSignature() {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { repository.deleteSignature() }
            _uiState.update {
                it.copy(
                    hasSignature = !deleted,
                    statusMessage = if (deleted) application.getString(R.string.signature_deleted) else application.getString(R.string.signature_delete_failed)
                )
            }
        }
    }

    /** Blocca/sblocca un'area con biometria/PIN (persistito in Room v6). */
    fun setWorkspaceLocked(workspaceId: Long, locked: Boolean) {
        viewModelScope.launch {
            runCatching { repository.setWorkspaceLockedById(workspaceId, locked) }
            refresh()
        }
    }

    /** Esporta il backup cifrato `.folio` nella destinazione SAF scelta. */
    fun exportBackup(uri: Uri, password: String) {
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    application.contentResolver.openOutputStream(uri)?.use { out ->
                        BackupManager(repository, application).exportBackup(password, out)
                    } ?: error("no output stream")
                }
            }.isSuccess
            _uiState.update {
                it.copy(
                    statusMessage = application.getString(
                        if (ok) R.string.backup_export_success else R.string.backup_export_failed
                    )
                )
            }
        }
    }

    /** Ripristina il backup cifrato `.folio` scelto con la password data. */
    fun importBackup(uri: Uri, password: String) {
        viewModelScope.launch {
            val summary = runCatching {
                withContext(Dispatchers.IO) {
                    application.contentResolver.openInputStream(uri)?.use { input ->
                        BackupManager(repository, application).importBackup(input, password)
                    } ?: error("no input stream")
                }
            }.getOrNull()
            if (summary != null) {
                refresh(keepStatus = true)
                _uiState.update {
                    it.copy(
                        statusMessage = application.getString(
                            R.string.backup_import_success,
                            summary.documents, summary.pages
                        )
                    )
                }
            } else {
                _uiState.update {
                    it.copy(statusMessage = application.getString(R.string.backup_import_failed))
                }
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
                            application.getString(R.string.documents_moved)
                        } else {
                            application.getString(R.string.workspaces_and_documents_deleted)
                        }
                    )
                }
                refresh()
            } else {
                _uiState.update { it.copy(statusMessage = application.getString(R.string.workspace_delete_failed)) }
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
