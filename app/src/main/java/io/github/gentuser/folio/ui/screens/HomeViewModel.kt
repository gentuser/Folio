package io.github.gentuser.folio.ui.screens

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.model.WorkspaceUtils
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.PdfExporter
import io.github.gentuser.folio.data.model.PdfQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ordinamento della libreria in HomeScreen. */
enum class DocumentSortOrder(val label: String) {
    RECENT("Recenti"),
    ALPHABETICAL("Alfabetico"),
    SIZE("Grandezza")
}

data class HomeUiState(
    val documents: List<DocumentEntity> = emptyList(),
    val isLoading: Boolean = true,
    val query: String = "",
    val selectedFolder: String = HomeViewModel.FOLDER_ALL,
    /** Aree di lavoro disponibili (esclude "Tutti"), default sempre inclusi. */
    val workspaces: List<String> = WorkspaceUtils.DEFAULT_WORKSPACES,
    val sortOrder: DocumentSortOrder = DocumentSortOrder.RECENT,
    val isExporting: Boolean = false,
    val statusMessage: String? = null,
    /** Id dei documenti selezionati in modalita' selezione multipla. */
    val selectedIds: Set<Long> = emptySet()
)

class HomeViewModel(
    private val repository: DocumentRepository,
    private val application: Application
) : ViewModel() {

    companion object {
        const val FOLDER_ALL = "Tutti"
        val FOLDERS = listOf(FOLDER_ALL, "Generale", "Ricevute", "Contratti", "Note")

        fun factory(repository: DocumentRepository, application: Application) =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    HomeViewModel(repository, application) as T
            }
    }

    private val queryFlow = MutableStateFlow("")
    private val folderFlow = MutableStateFlow(FOLDER_ALL)
    private val sortFlow = MutableStateFlow(DocumentSortOrder.RECENT)
    private val exportingFlow = MutableStateFlow(false)
    private val statusFlow = MutableStateFlow<String?>(null)
    private val selectionFlow = MutableStateFlow<Set<Long>>(emptySet())
    private val allDocuments = repository.observeAllDocuments()
    // Fonte di verita': tabella `workspaces` (sincronizzata con Impostazioni).
    private val workspacesFlow = repository.observeWorkspaces()

    init {
        // Controllo di sicurezza all'avvio: niente card fantasma a 0 pagine.
        viewModelScope.launch { runCatching { repository.deleteOrphanDocuments() } }
        viewModelScope.launch { runCatching { repository.ensureDefaultWorkspaces() } }
        // Se l'area selezionata viene eliminata (es. da Impostazioni),
        // torna automaticamente a "Tutti".
        viewModelScope.launch {
            repository.observeWorkspaces().collect { names ->
                if (folderFlow.value != FOLDER_ALL && folderFlow.value !in names) {
                    folderFlow.value = FOLDER_ALL
                }
            }
        }
    }

    // combine con 6 flussi: overload vararg (Array<Any?>), max 5 per la variante tipizzata.
    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<HomeUiState> = combine(
        allDocuments, queryFlow, folderFlow, sortFlow, exportingFlow, statusFlow,
        workspacesFlow, selectionFlow
    ) { args ->
        val documents = args[0] as List<DocumentEntity>
        val query = args[1] as String
        val folder = args[2] as String
        val sortOrder = args[3] as DocumentSortOrder
        val exporting = args[4] as Boolean
        val status = args[5] as String?
        val dbWorkspaces = args[6] as List<String>
        val selected = args[7] as Set<Long>
        val filtered = documents
            .filter { folder == FOLDER_ALL || it.folder == folder || it.workspace == folder }
            .filter {
                query.isBlank() ||
                    it.title.contains(query, ignoreCase = true) ||
                    it.tags.contains(query, ignoreCase = true)
            }
            .sortedBySortOrder(sortOrder)
        HomeUiState(
            documents = filtered,
            isLoading = false,
            query = query,
            selectedFolder = folder,
            workspaces = WorkspaceUtils.allWorkspaces(dbWorkspaces),
            sortOrder = sortOrder,
            isExporting = exporting,
            statusMessage = status,
            // Pruna la selezione dagli id che non esistono piu' (es. dopo
            // un'eliminazione), cosi' il contatore resta sempre coerente.
            selectedIds = selected.intersect(documents.map { it.id }.toSet())
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    private fun List<DocumentEntity>.sortedBySortOrder(order: DocumentSortOrder): List<DocumentEntity> =
        when (order) {
            DocumentSortOrder.RECENT ->
                sortedWith(compareByDescending<DocumentEntity> { it.updatedAt }.thenByDescending { it.createdAt })
            DocumentSortOrder.ALPHABETICAL ->
                sortedWith(compareBy<DocumentEntity> { it.title.lowercase() }.thenByDescending { it.updatedAt })
            DocumentSortOrder.SIZE ->
                sortedWith(compareByDescending<DocumentEntity> { it.totalSizeBytes }.thenByDescending { it.updatedAt })
        }

    fun onQueryChanged(query: String) {
        queryFlow.value = query
        statusFlow.value = null
    }

    fun onFolderSelected(folder: String) {
        folderFlow.value = folder
        statusFlow.value = null
    }

    fun onSortSelected(order: DocumentSortOrder) {
        sortFlow.value = order
        statusFlow.value = null
    }

    fun renameDocument(id: Long, title: String) {
        viewModelScope.launch {
            runCatching { repository.renameDocument(id, title) }
                .onFailure { statusFlow.value = "Rinomina non riuscita" }
        }
    }

    fun toggleSelection(id: Long) {
        selectionFlow.value = if (id in selectionFlow.value) {
            selectionFlow.value - id
        } else {
            selectionFlow.value + id
        }
    }

    fun selectAll(ids: List<Long>) {
        selectionFlow.value = ids.toSet()
    }

    fun clearSelection() {
        selectionFlow.value = emptySet()
    }

    /**
     * Elimina in blocco i documenti selezionati (file + PDF + righe,
     * via [DocumentRepository.deleteDocumentWithPages] su Dispatchers.IO)
     * e svuota la selezione. Richiede la conferma esplicita in UI.
     */
    fun deleteSelected() {
        val ids = selectionFlow.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            var failed = 0
            withContext(Dispatchers.IO) {
                ids.forEach { id ->
                    runCatching { repository.deleteDocumentWithPages(id) }
                        .onFailure { failed++ }
                }
            }
            clearSelection()
            statusFlow.value = if (failed == 0) {
                "${ids.size} ${if (ids.size == 1) "documento eliminato" else "documenti eliminati"}"
            } else {
                "Eliminazione parziale: $failed documenti non eliminati"
            }
        }
    }

    fun deleteDocument(document: DocumentEntity) {
        viewModelScope.launch {
            runCatching { repository.deleteDocumentWithPages(document.id) }
                .onFailure { statusFlow.value = "Eliminazione non riuscita" }
                .onSuccess { statusFlow.value = "\"${document.title}\" eliminato" }
        }
    }

    /** Drag & drop / menu long-press: sposta il documento in un'altra area di lavoro. */
    fun moveDocument(document: DocumentEntity, targetWorkspace: String) {
        viewModelScope.launch {
            runCatching { repository.moveDocumentToWorkspace(document.id, targetWorkspace) }
                .onFailure { statusFlow.value = "Spostamento non riuscito" }
                .onSuccess { moved ->
                    if (moved) statusFlow.value = "Spostato in $targetWorkspace"
                    else statusFlow.value = "Documento non trovato"
                }
        }
    }

    /** Crea un'area validata (tabella + cartella su disco). */
    fun createWorkspace(name: String) {
        viewModelScope.launch {
            when (val result = runCatching { repository.createWorkspace(name) }.getOrNull()) {
                is DocumentRepository.WorkspaceResult.Success ->
                    statusFlow.value = "Area di lavoro \"${result.workspace.displayName}\" creata"
                is DocumentRepository.WorkspaceResult.Error ->
                    statusFlow.value = result.message
                null -> statusFlow.value = "Creazione area di lavoro non riuscita"
            }
        }
    }

    /** Crea un'area e sposta subito il documento scelto in quella nuova. */
    fun createWorkspaceAndMove(document: DocumentEntity, name: String) {
        viewModelScope.launch {
            when (val result = runCatching { repository.createWorkspace(name) }.getOrNull()) {
                is DocumentRepository.WorkspaceResult.Success ->
                    moveDocument(document, result.workspace.displayName)
                is DocumentRepository.WorkspaceResult.Error ->
                    statusFlow.value = result.message
                null -> statusFlow.value = "Creazione area di lavoro non riuscita"
            }
        }
    }

    /** Rinomina un'area (cartella + Room in transazione nel repository). */
    fun renameWorkspaceByDisplayName(oldName: String, newName: String) {
        viewModelScope.launch {
            when (val result = runCatching {
                repository.renameWorkspaceByDisplayName(oldName, newName)
            }.getOrNull()) {
                is DocumentRepository.WorkspaceResult.Success -> {
                    if (folderFlow.value == oldName) folderFlow.value = result.workspace.displayName
                    statusFlow.value = "Area di lavoro rinominata"
                }
                is DocumentRepository.WorkspaceResult.Error ->
                    statusFlow.value = result.message
                null -> statusFlow.value = "Impossibile rinominare la cartella."
            }
        }
    }

    /**
     * "Salva su telefono": genera il PDF in storage interno e lo copia nel
     * percorso scelto con Storage Access Framework ([uri] da CreateDocument).
     */
    fun savePdfToUri(document: DocumentEntity, uri: Uri) {
        viewModelScope.launch {
            if (exportingFlow.value) return@launch
            exportingFlow.value = true
            statusFlow.value = null
            runCatching {
                val pages = repository.getPages(document.id)
                require(pages.isNotEmpty()) { "Documento vuoto" }
                val file = PdfExporter.export(
                    context = application,
                    document = document,
                    pages = pages,
                    quality = PdfQuality.MEDIUM
                )
                withContext(Dispatchers.IO) {
                    application.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("Impossibile scrivere nella destinazione selezionata")
                }
                repository.recomputeDocumentSize(document.id)
                statusFlow.value = "PDF salvato: ${file.name}"
            }.onFailure { statusFlow.value = "Salvataggio PDF non riuscito" }
            exportingFlow.value = false
        }
    }

    /** Genera il PDF (qualita' Media di default) e apre il Share Sheet. */
    fun exportAndShare(document: DocumentEntity) {
        viewModelScope.launch {
            if (exportingFlow.value) return@launch
            exportingFlow.value = true
            statusFlow.value = null
            runCatching {
                val pages = repository.getPages(document.id)
                require(pages.isNotEmpty()) { "Documento vuoto" }
                val file = PdfExporter.export(
                    context = application,
                    document = document,
                    pages = pages,
                    quality = PdfQuality.MEDIUM
                )
                repository.recomputeDocumentSize(document.id)
                PdfExporter.sharePdf(application, file)
            }.onFailure { statusFlow.value = "Esportazione PDF non riuscita" }
            exportingFlow.value = false
        }
    }
}
