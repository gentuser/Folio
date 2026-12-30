package io.github.gentuser.folio.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import io.github.gentuser.folio.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PageOverlaysState
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.DocumentComposer
import io.github.gentuser.folio.domain.ImageProcessor
import io.github.gentuser.folio.domain.OverlayRenderer
import io.github.gentuser.folio.domain.PdfExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    /** Evita rotazioni/aggregazioni concorrenti che scrivono sugli stessi file. */
    private var bulkBusy = false

    /** Ultima modifica annullabile (rotazione o aggregazione): righe + backup dei file. */
    private data class DocumentSnapshot(
        val pages: List<PageEntity>,
        val backupDir: File
    )

    private var lastSnapshot: DocumentSnapshot? = null

    private val _canUndo = MutableStateFlow(false)
    /** True finche' esiste una modifica precedente da annullare con il pulsante Annulla. */
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    /**
     * Overlay (firme/testi) non ancora fusi, per pagina, nel viewer.
     * Stato nel ViewModel e NON in `remember` dello schermo: aprendo
     * "Modifica pagina" e tornando indietro, lo schermo lascia la
     * composizione e il `remember` azzererebbe le firme gia'
     * posizionate, facendo perdere a "Finito" il lavoro dell'utente.
     * Il ViewModel e' legato alla NavBackStackEntry del viewer e
     * sopravvive a quelle navigazioni.
     */
    private val _overlays = MutableStateFlow<Map<Int, PageOverlaysState>>(emptyMap())
    val overlays: StateFlow<Map<Int, PageOverlaysState>> = _overlays.asStateFlow()

    fun updateOverlay(
        pageIndex: Int,
        transform: PageOverlaysState.() -> PageOverlaysState
    ) {
        _overlays.value =
            _overlays.value + (pageIndex to (_overlays.value[pageIndex] ?: PageOverlaysState()).transform())
    }

    /** Dopo un flatten riuscito ("Finito"): svuota lo stato overlay. */
    fun clearOverlays() {
        _overlays.value = emptyMap()
    }

    /**
     * Copia di sicurezza delle pagine attuali (righe Room + file
     * `processedPath`/`originalPath` in `cacheDir/undo/<timestamp>`), da
     * prendere PRIMA di ogni rotazione o aggregazione. Senza backup
     * riuscito la modifica non parte. Sostituisce il precedente snapshot.
     */
    private suspend fun takeSnapshot(): Boolean {
        val pages = repository.getPages(documentId).sortedBy { it.pageIndex }
        if (pages.isEmpty()) return false
        val backupDir = File(application.cacheDir, "undo/${System.currentTimeMillis()}")
            .also { it.mkdirs() }
        val ok = runCatching {
            pages.forEachIndexed { index, page ->
                val processed = repository.resolveStoredPath(page.processedPath)
                require(processed.exists()) { "Pagina $index non leggibile" }
                processed.copyTo(
                    File(backupDir, "processed_${page.id}.jpg"), overwrite = true
                )
                runCatching {
                    repository.resolveStoredPath(page.originalPath)
                        .copyTo(File(backupDir, "original_${page.id}.jpg"), overwrite = true)
                }
            }
            true
        }.getOrDefault(false)
        if (!ok) {
            backupDir.deleteRecursively()
            return false
        }
        lastSnapshot?.backupDir?.deleteRecursively()
        lastSnapshot = DocumentSnapshot(pages, backupDir)
        _canUndo.value = true
        return true
    }

    /** Ripristina lo stato precedente all'ultima rotazione/aggregazione. */
    fun undoLastChange() {
        if (bulkBusy || lastSnapshot == null) return
        val snapshot = lastSnapshot!!
        bulkBusy = true
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    snapshot.pages.forEach { page ->
                        runCatching {
                            File(snapshot.backupDir, "processed_${page.id}.jpg")
                                .copyTo(
                                    repository.resolveStoredPath(page.processedPath),
                                    overwrite = true
                                )
                        }
                        runCatching {
                            File(snapshot.backupDir, "original_${page.id}.jpg")
                                .copyTo(
                                    repository.resolveStoredPath(page.originalPath),
                                    overwrite = true
                                )
                        }
                    }
                    repository.restorePages(
                        documentId,
                        snapshot.pages,
                        repository.getPages(documentId)
                    )
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                snapshot.backupDir.deleteRecursively()
                lastSnapshot = null
                _canUndo.value = false
                statusFlow.value = application.getString(R.string.document_reverted)
            } else {
                statusFlow.value = application.getString(R.string.undo_failed)
            }
            bulkBusy = false
        }
    }

    /** Conferma le modifiche: scarta lo snapshot, cosi' non sono piu' annullabili. */
    fun commitChanges() {
        lastSnapshot?.backupDir?.deleteRecursively()
        lastSnapshot = null
        _canUndo.value = false
    }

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
                .onFailure { statusFlow.value = application.getString(R.string.rename_failed) }
        }
    }

    /** Riordina trascinando: sposta la pagina all'indice `targetIndex` (drag & drop nella griglia). */
    fun reorderPageTo(pageId: Long, targetIndex: Int) {
        viewModelScope.launch {
            val pages = repository.getPages(documentId).sortedBy { it.pageIndex }
            val reorderedIds = reorderedIds(pages.map { it.id }, pageId, targetIndex) ?: return@launch
            repository.reorderPages(documentId, reorderedIds)
        }
    }

    fun deletePage(page: PageEntity) {
        viewModelScope.launch {
            // repository.deletePage ritorna true SOLO se, dopo la rimozione,
            // il conteggio residuo per questo documentId e' 0: in quel caso
            // (e solo in quel caso) il documento e' sparito e si torna in Home.
            runCatching { repository.deletePage(page) }
                .onFailure { statusFlow.value = application.getString(R.string.page_delete_failed) }
                .onSuccess { documentDeleted ->
                    if (documentDeleted) {
                        statusFlow.value = application.getString(R.string.document_deleted_last_page)
                        _documentDeleted.emit(Unit)
                    } else {
                        statusFlow.value = application.getString(R.string.page_deleted)
                    }
                }
        }
    }

    /**
     * Ruota SOLO la pagina indicata di 90° e scambia l'orientamento
     * (A4 e Lettera). Se il `processedPath` fosse condiviso con un'altra
     * pagina dello stesso documento (dati storici), prima ne viene fatta
     * una copia in un file unico per questa pagina, cosi' la rotazione
     * non tocca mai le altre pagine.
     */
    fun rotatePage(page: PageEntity) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val current = repository.getPages(documentId)
                        .firstOrNull { it.id == page.id } ?: page
                    takeSnapshot() && rotateOnePage(current, 90)
                }.getOrDefault(false)
            }
            if (!ok) statusFlow.value = application.getString(R.string.rotation_failed)
        }
    }

    /**
     * Ruota TUTTE le pagine del documento di [degrees] (90 orario,
     * -90 antiorario), una alla volta con la stessa protezione dei file
     * condivisi di [rotatePage]: ogni pagina e' elaborata isolatamente
     * e aggiornata solo se la sua rotazione riesce.
     */
    fun rotateAllPages(degrees: Int) {
        if (bulkBusy) return
        bulkBusy = true
        viewModelScope.launch {
            try {
                val pages = withContext(Dispatchers.IO) {
                    repository.getPages(documentId).sortedBy { it.pageIndex }
                }
                if (pages.isEmpty()) return@launch
                // Snapshot unico per l'intera operazione: un solo Annulla
                // riporta tutte le pagine allo stato precedente.
                val snapshotOk = withContext(Dispatchers.IO) { takeSnapshot() }
                if (!snapshotOk) {
                    statusFlow.value = application.getString(R.string.rotation_failed)
                    return@launch
                }
                var allOk = true
                for (page in pages) {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { rotateOnePage(page, degrees) }.getOrDefault(false)
                    }
                    if (!ok) allOk = false
                }
                statusFlow.value = application.getString(
                    if (allOk) R.string.pages_rotated else R.string.rotation_failed
                )
            } finally {
                bulkBusy = false
            }
        }
    }

    /**
     * Aggrega le pagine consecutivamente in gruppi di [perSheet] (2 o 4)
     * e compone ogni gruppo su un singolo foglio A4, sostituendo le
     * pagine sorgenti con le nuove pagine-foglio. L'orientamento di ogni
     * foglio segue la maggioranza delle sue pagine (verticali ->
     * verticale, orizzontali -> orizzontale): 2-up verticale = 1 x 2,
     * 2-up orizzontale = 2 x 1, 4-up = 2 x 2. Un eventuale resto
     * (es. 3 pagine con aggregazione a 4) finisce su un foglio da solo.
     * L'operazione e' annullata senza modifiche se una pagina non e'
     * leggibile o [perSheet] non e' supportato; prima di partire viene
     * preso uno snapshot annullabile con [takeSnapshot].
     */
    fun aggregatePages(perSheet: Int) {
        if (bulkBusy || perSheet !in listOf(2, 4)) return
        bulkBusy = true
        viewModelScope.launch {
            val tempFiles = mutableListOf<java.io.File>()
            try {
                val pages = withContext(Dispatchers.IO) {
                    repository.getPages(documentId).sortedBy { it.pageIndex }
                }
                if (pages.size < perSheet) return@launch
                val workspace = withContext(Dispatchers.IO) {
                    repository.getDocumentById(documentId)?.workspace
                }
                // Snapshot unico per l'intera operazione (un solo Annulla).
                if (!withContext(Dispatchers.IO) { takeSnapshot() }) {
                    statusFlow.value = application.getString(R.string.aggregate_failed)
                    return@launch
                }
                val newPages = mutableListOf<PageEntity>()
                var allOk = true
                for ((groupIndex, group) in pages.chunked(perSheet).withIndex()) {
                    // Orientamento e disposizione decidono per gruppo.
                    val landscape = DocumentComposer.sheetLandscapeFor(
                        group.map { it.widthPx to it.heightPx }
                    )
                    val (columns, rows) = DocumentComposer.aggregateLayout(perSheet, landscape)
                    val bitmaps = mutableListOf<Bitmap>()
                    try {
                        for (sourcePage in group) {
                            val bitmap = ImageProcessor.decodeSampledBitmapFromFile(
                                repository.resolveStoredPath(sourcePage.processedPath),
                                ImageProcessor.FULL_RES_MAX_DIMENSION
                            )
                            if (bitmap == null) {
                                allOk = false
                                break
                            }
                            bitmaps.add(bitmap)
                        }
                        if (!allOk) break
                        val composite = DocumentComposer.composePagesUpA4(
                            bitmaps, columns, rows, landscape = landscape
                        )
                        val destDir = repository.processedFile(documentId, groupIndex, workspace)
                            .parentFile ?: error(application.getString(R.string.read_page_failed))
                        val tempFile = java.io.File(
                            destDir, "aggregate_${groupIndex}_${System.currentTimeMillis()}.jpg"
                        )
                        tempFiles.add(tempFile)
                        ImageProcessor.saveBitmapJpeg(composite, tempFile, quality = 95)
                        composite.recycle()
                        val first = group.first()
                        newPages.add(
                            first.copy(
                                id = 0L,
                                pageIndex = groupIndex,
                                processedPath = repository.storedPath(tempFile),
                                format = if (landscape) PageFormat.A4_LANDSCAPE
                                    else PageFormat.A4_PORTRAIT,
                                orientation = if (landscape) DocumentOrientation.LANDSCAPE
                                    else DocumentOrientation.PORTRAIT,
                                widthPx = if (landscape) DocumentComposer.A4_HEIGHT_PX
                                    else DocumentComposer.A4_WIDTH_PX,
                                heightPx = if (landscape) DocumentComposer.A4_WIDTH_PX
                                    else DocumentComposer.A4_HEIGHT_PX,
                                rotationDegrees = 0
                            )
                        )
                    } finally {
                        bitmaps.forEach { runCatching { it.recycle() } }
                    }
                }
                if (!allOk || newPages.isEmpty()) {
                    tempFiles.forEach { runCatching { it.delete() } }
                    statusFlow.value = application.getString(R.string.aggregate_failed)
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    repository.replaceAllPages(documentId, newPages)
                }
                statusFlow.value = application.getString(R.string.pages_aggregated)
            } catch (e: Exception) {
                tempFiles.forEach { runCatching { it.delete() } }
                statusFlow.value = application.getString(R.string.aggregate_failed)
            } finally {
                bulkBusy = false
            }
        }
    }

    /**
     * Ruota [current] di [degrees] su un file unico per la pagina e
     * aggiorna solo la sua riga. Ritorna false senza modifiche se la
     * pagina non e' leggibile. Esegue la riga fresca da Room prima di
     * decidere il destino, perche' pageIndex/processedPath possono
     * essere cambiati da un riordino avvenuto prima del tap.
     */
    private suspend fun rotateOnePage(current: PageEntity, degrees: Int): Boolean {
        val fresh = repository.getPages(documentId)
            .firstOrNull { it.id == current.id } ?: current
        val ws = repository.getDocumentById(documentId)?.workspace
        val takenByOthers = repository.getPages(documentId)
            .filter { it.id != fresh.id }
            .map { it.processedPath }
            .toSet()
        val source = repository.resolveStoredPath(fresh.processedPath)
        val uniqueDest = uniqueProcessedFile(
            documentId, fresh.pageIndex, ws, takenByOthers
        )
        if (uniqueDest.absolutePath != source.absolutePath) {
            source.copyTo(uniqueDest, overwrite = true)
        }
        val bitmap = ImageProcessor.decodeSampledBitmapFromFile(
            uniqueDest, ImageProcessor.FULL_RES_MAX_DIMENSION
        ) ?: return false
        val rotated = ImageProcessor.rotateBitmap(bitmap, degrees)
        ImageProcessor.saveBitmapJpeg(rotated, uniqueDest, quality = 95)
        repository.updatePage(
            fresh.copy(
                processedPath = repository.storedPath(uniqueDest),
                orientation = rotatedOrientation(fresh.orientation, degrees),
                format = rotatedFormat(fresh.format, degrees),
                widthPx = rotated.width,
                heightPx = rotated.height,
                rotationDegrees = ((fresh.rotationDegrees + degrees) % 360 + 360) % 360
            )
        )
        return true
    }

    /** File `page_<index>.jpg` se libero da altre pagine, altrimenti nome con timestamp. */
    private fun uniqueProcessedFile(
        documentId: Long,
        pageIndex: Int,
        workspace: String?,
        takenStoredPaths: Set<String>
    ): java.io.File {
        val base = repository.processedFile(documentId, pageIndex, workspace)
        return if (repository.storedPath(base) !in takenStoredPaths) {
            base
        } else {
            java.io.File(base.parentFile, "page_${pageIndex}_${System.currentTimeMillis()}.jpg")
        }
    }

    /**
     * Fusione definitiva (flatten) multi-pagina degli overlay del viewer:
     * per ogni `pageIndex` presente nella mappa carica la bitmap ad alta
     * risoluzione della pagina, disegna firma e testo con le coordinate
     * normalizzate (centro/scala/rotazione relative alla bitmap stessa,
     * quindi la conversione schermo->bitmap e' implicita e indipendente
     * dalla viewport), riscrive lo stesso JPEG `processedPath` e, se un
     * PDF esportato del documento esiste gia', rigenera il PDF
     * multipagina finale. Ritorna true se tutte le pagine con overlay
     * sono state elaborate.
     */
    suspend fun applyPageOverlays(overlays: Map<Int, PageOverlaysState>): Boolean =
        withContext(Dispatchers.IO) {
            val pending = overlays.filterValues { it.hasContent }
            if (pending.isEmpty()) return@withContext true
            var signature: Bitmap? = null
            try {
                val pages = repository.getPages(documentId).sortedBy { it.pageIndex }
                for ((pageIndex, overlay) in pending) {
                    val page = pages.firstOrNull { it.pageIndex == pageIndex }
                        ?: error("Pagina $pageIndex non trovata")
                    val destFile = repository.resolveStoredPath(page.processedPath)
                    val srcBitmap = ImageProcessor.decodeSampledBitmapFromFile(
                        destFile, ImageProcessor.FULL_RES_MAX_DIMENSION
                    ) ?: error("Impossibile leggere la pagina $pageIndex")
                    // OBBLIGATORIO: copia mutabile. BitmapFactory.decodeFile
                    // restituisce bitmap immutabili e Canvas su di esse
                    // lancia IllegalStateException (crash su Finito).
                    val mutableBitmap = srcBitmap.copy(Bitmap.Config.ARGB_8888, true)
                    if (mutableBitmap !== srcBitmap) srcBitmap.recycle()
                    try {
                        if (overlay.signature != null && signature == null) {
                            signature = ImageProcessor.decodeSampledBitmapFromFile(
                                repository.signatureFile(),
                                ImageProcessor.FULL_RES_MAX_DIMENSION
                            )
                        }
                        // flatten disegna su mutableBitmap (coordinate
                        // normalizzate alla bitmap stessa) e la restituisce.
                        val flattened = OverlayRenderer.flatten(
                            mutableBitmap, signature, overlay.signature, overlay.text
                        )
                        // Scrittura atomica: JPEG su file temporaneo nella
                        // stessa cartella, poi sostituzione del file originale
                        // (stesso percorso nel DB: niente problemi di cache).
                        // saveBitmapJpeg scrive un JPEG nuovo SENZA tag EXIF
                        // di rotazione: la bitmap e' gia' orientata, quindi
                        // al salvataggio successivo non viene ruotata di
                        // nuovo. dstW/dstH/centro usano solo
                        // mutableBitmap.width/height appena decodificati.
                        // Nome univoco per pagina e istante: mai riusare
                        // un temp precedente (sessioni multiple di firma).
                        val tempFile = File(
                            destFile.parentFile ?: destFile,
                            "page_${pageIndex}_${System.currentTimeMillis()}.jpg"
                        )
                        ImageProcessor.saveBitmapJpeg(flattened, tempFile, quality = 95)
                        if (!tempFile.renameTo(destFile)) {
                            tempFile.copyTo(destFile, overwrite = true)
                            tempFile.delete()
                        }
                    } finally {
                        mutableBitmap.recycle()
                    }
                }
                // PDF gia' esportato: rigenerarlo perche' contenga le firme
                // appena fuse. Senza PDF esistente non se ne crea uno nuovo.
                val document = repository.getDocumentById(documentId)
                val exportedPdfExists = document != null &&
                    (repository.exportFile(document.title).exists() ||
                        repository.exportFileNamed("${document.title}.pdf").exists())
                if (exportedPdfExists && document != null) {
                    PdfExporter.export(
                        context = application,
                        document = document,
                        pages = repository.getPages(documentId),
                        quality = PdfQuality.MEDIUM
                    )
                }
                repository.recomputeDocumentSize(documentId)
                true
            } catch (e: Throwable) {
                Log.e("FolioFlatten", "Errore flatten", e)
                false
            } finally {
                signature?.recycle()
            }
        }

    fun exportAndShare(quality: PdfQuality, password: String? = null) {
        viewModelScope.launch {
            if (exportingFlow.value) return@launch
            exportingFlow.value = true
            statusFlow.value = null
            runCatching {
                val document = repository.getDocumentById(documentId)
                    ?: error(application.getString(R.string.document_not_found))
                val pages = repository.getPages(documentId)
                require(pages.isNotEmpty()) { application.getString(R.string.document_empty) }
                val file = PdfExporter.export(
                    context = application,
                    document = document,
                    pages = pages,
                    quality = quality,
                    password = password
                )
                repository.recomputeDocumentSize(documentId)
                PdfExporter.sharePdf(application, file)
            }.onFailure { statusFlow.value = application.getString(R.string.export_failed) }
            exportingFlow.value = false
        }
    }

    companion object {
        /**
         * Nuovo ordine degli id dopo lo spostamento di [pageId] in
         * [targetIndex], oppure null se id assente, indice fuori range
         * o posizione invariata (niente da persistere).
         */
        /** Orientamento dopo una rotazione: scambio solo a +/-90° (mod 180). */
        fun rotatedOrientation(
            orientation: DocumentOrientation,
            degrees: Int
        ): DocumentOrientation =
            if (Math.floorMod(degrees, 180) == 90) {
                if (orientation == DocumentOrientation.PORTRAIT)
                    DocumentOrientation.LANDSCAPE else DocumentOrientation.PORTRAIT
            } else {
                orientation
            }

        /** Formato A4/Lettera dopo una rotazione: scambio solo a +/-90° (mod 180). */
        fun rotatedFormat(format: PageFormat, degrees: Int): PageFormat =
            if (Math.floorMod(degrees, 180) == 90) {
                when (format) {
                    PageFormat.A4_PORTRAIT -> PageFormat.A4_LANDSCAPE
                    PageFormat.A4_LANDSCAPE -> PageFormat.A4_PORTRAIT
                    else -> format
                }
            } else {
                format
            }

        /** Gruppi di indici consecutivi di [pageCount] pagine con [perSheet] per foglio. */
        fun aggregateGroups(pageCount: Int, perSheet: Int): List<List<Int>> =
            (0 until pageCount.coerceAtLeast(0)).chunked(perSheet.coerceAtLeast(1))

        fun reorderedIds(ids: List<Long>, pageId: Long, targetIndex: Int): List<Long>? {
            val index = ids.indexOf(pageId)
            if (index < 0 || targetIndex !in ids.indices || targetIndex == index) return null
            return ids.toMutableList().apply {
                add(targetIndex, removeAt(index))
            }
        }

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
