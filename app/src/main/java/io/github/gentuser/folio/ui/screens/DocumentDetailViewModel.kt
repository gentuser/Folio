package io.github.gentuser.folio.ui.screens

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.ImageProcessor
import io.github.gentuser.folio.domain.PdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class DocumentDetailUiState(
    val document: DocumentEntity? = null,
    val pages: List<PageEntity> = emptyList(),
    val isLoading: Boolean = true,
    val isExporting: Boolean = false,
    val statusMessage: String? = null
)

class DocumentDetailViewModel(
    private val repository: DocumentRepository,
    private val application: Application,
    private val documentId: Long
) : ViewModel() {

    private val exportingFlow = MutableStateFlow(false)
    private val statusFlow = MutableStateFlow<String?>(null)

    /** Emesso quando l'ultima pagina e' stata eliminata e il documento e' sparito. */
    private val _documentDeleted = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val documentDeleted: SharedFlow<Unit> = _documentDeleted.asSharedFlow()

    val uiState: StateFlow<DocumentDetailUiState> = combine(
        repository.observeDocumentById(documentId),
        repository.observePages(documentId),
        exportingFlow,
        statusFlow
    ) { document, pages, exporting, status ->
        DocumentDetailUiState(
            document = document,
            pages = pages,
            isLoading = document == null && pages.isEmpty(),
            isExporting = exporting,
            statusMessage = status
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DocumentDetailUiState()
    )

    fun renameDocument(title: String) {
        viewModelScope.launch {
            runCatching { repository.renameDocument(documentId, title) }
                .onFailure { statusFlow.value = "Rinomina non riuscita" }
        }
    }

    fun movePage(page: PageEntity, direction: Int) {
        viewModelScope.launch {
            val pages = repository.getPages(documentId).sortedBy { it.pageIndex }
            val index = pages.indexOfFirst { it.id == page.id }
            val target = index + direction
            if (index < 0 || target !in pages.indices) return@launch
            val reordered = pages.toMutableList().apply {
                val item = removeAt(index)
                add(target, item)
            }
            repository.reorderPages(documentId, reordered.map { it.id })
        }
    }

    fun deletePage(page: PageEntity) {
        viewModelScope.launch {
            // repository.deletePage ritorna true SOLO se, dopo la rimozione,
            // il conteggio residuo per questo documentId e' 0: in quel caso
            // (e solo in quel caso) il documento e' sparito e si torna in Home.
            runCatching { repository.deletePage(page) }
                .onFailure { statusFlow.value = "Eliminazione pagina non riuscita" }
                .onSuccess { documentDeleted ->
                    if (documentDeleted) {
                        statusFlow.value = "Documento eliminato (ultima pagina)"
                        _documentDeleted.emit(Unit)
                    } else {
                        statusFlow.value = "Pagina eliminata"
                    }
                }
        }
    }

    /** Ruota la pagina processata di 90° e scambia l'orientamento (A4 e Lettera). */
    fun rotatePage(page: PageEntity) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val source = repository.resolveStoredPath(page.processedPath)
                    val bitmap = ImageProcessor.decodeSampledBitmapFromFile(
                        source, ImageProcessor.FULL_RES_MAX_DIMENSION
                    ) ?: error("Impossibile leggere la pagina")
                    val rotated = ImageProcessor.rotateBitmap(bitmap, 90)
                    ImageProcessor.saveBitmapJpeg(rotated, source, quality = 95)
                    val swapped = if (page.orientation == DocumentOrientation.PORTRAIT)
                        DocumentOrientation.LANDSCAPE else DocumentOrientation.PORTRAIT
                    val swappedFormat = when (page.format) {
                        PageFormat.A4_PORTRAIT -> PageFormat.A4_LANDSCAPE
                        PageFormat.A4_LANDSCAPE -> PageFormat.A4_PORTRAIT
                        else -> page.format
                    }
                    repository.updatePage(
                        page.copy(
                            orientation = swapped,
                            format = swappedFormat,
                            widthPx = rotated.width,
                            heightPx = rotated.height,
                            rotationDegrees = (page.rotationDegrees + 90) % 360
                        )
                    )
                }
            }.onFailure { statusFlow.value = "Rotazione non riuscita" }
        }
    }

    fun exportAndShare(quality: PdfQuality) {
        viewModelScope.launch {
            if (exportingFlow.value) return@launch
            exportingFlow.value = true
            statusFlow.value = null
            runCatching {
                val document = repository.getDocumentById(documentId)
                    ?: error("Documento non trovato")
                val pages = repository.getPages(documentId)
                require(pages.isNotEmpty()) { "Documento vuoto" }
                val file = PdfExporter.export(
                    context = application,
                    document = document,
                    pages = pages,
                    quality = quality
                )
                repository.recomputeDocumentSize(documentId)
                PdfExporter.sharePdf(application, file)
            }.onFailure { statusFlow.value = "Esportazione PDF non riuscita" }
            exportingFlow.value = false
        }
    }

    companion object {
        fun factory(
            repository: DocumentRepository,
            application: Application,
            documentId: Long
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DocumentDetailViewModel(repository, application, documentId) as T
        }
    }
}
