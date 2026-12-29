package io.github.gentuser.folio.ui.screens

import android.app.Application
import android.graphics.Bitmap
import android.util.Log
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.ScanCorner
import io.github.gentuser.folio.data.model.ScanGeometry
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.ImageProcessor
import io.github.gentuser.folio.domain.PdfExporter
import io.github.gentuser.folio.data.model.PdfQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CropUiState(
    val isLoading: Boolean = true,
    // Sorgente preview (1280px max): base del filtro live in editor.
    val sourceBitmap: Bitmap? = null,
    // Sorgente preview + filtro + regolazioni (senza warp): mostrata in
    // editor sotto le maniglie di ritaglio. Il warp avviene al salvataggio.
    val previewBitmap: Bitmap? = null,
    // Default: rettangolo dritto allineato alla cornice vista in fotocamera
    // (proiezione FIT_CENTER via ScanGeometry), mai rilevamento automatico.
    val corners: List<ScanCorner> = ScanGeometry.initialCropCorners(1, 1),
    val format: PageFormat = PageFormat.AUTO,
    // Default Originale: niente Magic aggressivo in anteprima.
    val filter: PageFilter = PageFilter.ORIGINAL,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val exposure: Float = 0f,
    val applyToAll: Boolean = false,
    val isSaving: Boolean = false,
    val isDetecting: Boolean = false,
    val errorMessage: String? = null
)

data class SaveResult(val documentId: Long, val addAnotherPage: Boolean)

/** Destinazione scelta nel popup di salvataggio PDF. */
enum class SaveDestination {
    APP_ARCHIVE,
    SAF
}

/** Eventi emessi dal ViewModel verso la UI (Snackbar + navigazione). */
sealed interface CropEvent {
    /** Pagina processata e aggiunta a [ScanSessionViewModel.pendingPages]. */
    data class PageAdded(val count: Int) : CropEvent

    /** PDF generato con successo; la sessione e' stata svuotata. */
    data class PdfSaved(val message: String) : CropEvent

    /** Salvataggio legacy (singola pagina in Room). */
    data class LegacySaved(val documentId: Long, val addAnotherPage: Boolean) : CropEvent

    /** "Rileva foglio" non ha trovato un contorno affidabile: punti invariati. */
    data object SheetNotDetected : CropEvent
}

class CropEnhanceViewModel(
    private val repository: DocumentRepository,
    private val application: Application,
    private val sourceFile: File,
    private val documentIdArg: Long,
    private val pageIdArg: Long,
    private val scanSession: ScanSessionViewModel? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(CropUiState())
    val uiState: StateFlow<CropUiState> = _uiState.asStateFlow()

    /** Aree di lavoro esistenti, per il dialog di salvataggio. */
    private val _workspaces = MutableStateFlow(
        io.github.gentuser.folio.data.model.WorkspaceUtils.DEFAULT_WORKSPACES
    )
    val workspaces: StateFlow<List<String>> = _workspaces.asStateFlow()

    private val _savedEvents = MutableSharedFlow<SaveResult>()
    val savedEvents: SharedFlow<SaveResult> = _savedEvents.asSharedFlow()

    private val _events = MutableSharedFlow<CropEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<CropEvent> = _events.asSharedFlow()

    // Sorgente preview UNA volta a 1280px max: i filtri/regolazioni
    // girano sempre su questa, mai sulla bitmap a piena risoluzione.
    private var previewSource: Bitmap? = null
    // Job cancellabile: un nuovo filtro/regolazione cancella il lavoro
    // precedente, solo l'ultimo cliccato viene portato a termine.
    private var filterJob: Job? = null
    /** Dimensione del preview al caricamento: fissa i vertici iniziali e "Ripristina". */
    private var initialPreviewSize: Pair<Int, Int>? = null
    /** True se la sorgente e' il foglio A4 gia' composto (fronte/retro): ritaglio a tutto foglio. */
    private var openedComposedA4 = false

    init {
        loadPreviewSource()
        viewModelScope.launch {
            runCatching { repository.getWorkspaces() }.onSuccess { _workspaces.value = it }
        }
    }

    private fun loadPreviewSource() {
        // Consumato subito: un solo caricamento puo' essere "composto".
        openedComposedA4 = scanSession?.lastComposedA4?.value == true
        scanSession?.setLastComposedA4(false)
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                ImageProcessor.decodeSampledBitmapFromFile(sourceFile, ImageProcessor.PREVIEW_MAX_DIMENSION)
            }
            if (bitmap == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Impossibile leggere l'immagine") }
                return@launch
            }
            previewSource = bitmap
            // All'apertura: rettangolo dritto proiettato dalla cornice di
            // CameraScreen (FIT_CENTER sullo stesso ViewPort di ImageCapture,
            // ScanGeometry) se disponibile, senza rilevamento automatico:
            // quello avviene solo su richiesta ("Aggiusta proporzioni").
            // La bitmap e' gia' ruota secondo EXIF in decodeSampledBitmapFromFile.
            initialPreviewSize = scanSession?.lastPreviewSize?.value
            val (previewW, previewH) = initialPreviewSize?.let { it.first.toFloat() to it.second.toFloat() }
                ?: (null to null)
            if (openedComposedA4) {
                // Foglio A4 gia' composto da DocumentComposer: niente
                // doppio bordo — formato A4 Vert. e ritaglio sui bordi
                // completi del foglio, pronto da salvare.
                _uiState.update {
                    it.copy(
                        sourceBitmap = bitmap,
                        corners = listOf(
                            ScanCorner(0f, 0f), ScanCorner(1f, 0f),
                            ScanCorner(1f, 1f), ScanCorner(0f, 1f)
                        ),
                        format = PageFormat.A4_PORTRAIT
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        sourceBitmap = bitmap,
                        // Modalita' fronte/retro: i vertici partono esattamente
                        // dalla cornice tessera vista in fotocamera (auto-ritaglio).
                        corners = ScanGeometry.initialCropCorners(
                            bitmap.width, bitmap.height, previewW, previewH,
                            guideRect = scanSession?.lastIdGuideRect?.value,
                        guideAspect = scanSession?.lastGuideAspect?.value
                        )
                    )
                }
            }
            schedulePreview(initial = true)
        }
    }

    /**
     * Anteprima live: filtro + regolazioni sulla sorgente preview
     * (1280px max), SENZA warp — il riquadro con le maniglie resta in
     * coordinate sorgente sopra l'immagine filtrata. Il warp a piena
     * risoluzione avviene solo al salvataggio. Le bitmap non vengono
     * mai riciclate qui: restano referenziate finche' Compose le mostra.
     */
    private fun schedulePreview(initial: Boolean = false) {
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            if (!initial) delay(70)
            val src = previewSource ?: return@launch
            val state = _uiState.value
            val rendered = withContext(Dispatchers.Default) {
                val filtered = ImageProcessor.applyFilter(src, state.filter)
                ImageProcessor.applyManualAdjustments(
                    filtered, state.brightness, state.contrast, state.exposure
                )
            }
            _uiState.update { it.copy(isLoading = false, previewBitmap = rendered) }
        }
    }

    /**
     * Commit dei vertici: chiamata dall'editor SOLO al rilascio del drag
     * (onDragEnd). Durante il trascinamento l'overlay usa uno stato locale
     * e la prospettiva non viene ricalcolata; qui l'anteprima si aggiorna
     * una sola volta. I vertici non toccati arrivano gia' invariati.
     */
    fun onCornersChanged(corners: List<ScanCorner>) {
        _uiState.update { it.copy(corners = corners) }
        schedulePreview()
    }

    /**
     * "Rileva foglio": rilevamento automatico dei bordi inclinati, solo su
     * richiesta esplicita. Aggiorna i vertici soltanto se viene trovato un
     * quadrilatero valido (area >= 40%, convesso, angoli 65°–115°);
     * altrimenti ripiega sul margine 0.02–0.98 e avvisa con Snackbar
     * via [CropEvent.SheetNotDetected].
     */
    fun adjustProportions() {
        if (_uiState.value.isDetecting || previewSource == null) return
        _uiState.update { it.copy(isDetecting = true, errorMessage = null) }
        viewModelScope.launch {
            val source = previewSource ?: run {
                _uiState.update { it.copy(isDetecting = false) }
                return@launch
            }
            val detected = withContext(Dispatchers.Default) {
                ImageProcessor.detectDocumentCorners(source)
            }
            _uiState.update { it.copy(isDetecting = false) }
            if (detected != null) {
                onCornersChanged(detected)
            } else {
                // Fallback sicuro: riquadro sui bordi della foto con
                // leggero margine (0.02–0.98), mai un quad azzardato.
                _uiState.update {
                    it.copy(corners = ScanGeometry.asymmetricInset(0.02f, 0.02f))
                }
                schedulePreview()
                _events.emit(CropEvent.SheetNotDetected)
            }
        }
    }

    /** Torna istantaneamente alla cornice di guida vista durante lo scatto. */
    fun resetCorners() {
        if (openedComposedA4) {
            // Foglio A4 composto: "Ripristina" = tutto il foglio.
            _uiState.update {
                it.copy(
                    corners = listOf(
                        ScanCorner(0f, 0f), ScanCorner(1f, 0f),
                        ScanCorner(1f, 1f), ScanCorner(0f, 1f)
                    ),
                    format = PageFormat.A4_PORTRAIT,
                    errorMessage = null
                )
            }
            schedulePreview()
            return
        }
        val src = previewSource
        val corners = if (src != null) {
            val (previewW, previewH) = initialPreviewSize?.let { it.first.toFloat() to it.second.toFloat() }
                ?: (null to null)
            ScanGeometry.initialCropCorners(
                src.width, src.height, previewW, previewH,
                guideRect = scanSession?.lastIdGuideRect?.value,
                        guideAspect = scanSession?.lastGuideAspect?.value
            )
        } else {
            ScanGeometry.initialCropCorners(1, 1)
        }
        _uiState.update { it.copy(corners = corners, errorMessage = null) }
        schedulePreview()
    }

    fun onFormatChanged(format: PageFormat) {
        // Il formato riguarda SOLO l'esportazione PDF: i 4 vertici di
        // ritaglio non vengono mai spostati o ridimensionati. Il ritaglio
        // resta libero e controllato solo dall'utente (o da "Rileva foglio").
        _uiState.update { it.copy(format = format) }
        schedulePreview()
    }

    fun onFilterChanged(filter: PageFilter) {
        _uiState.update { it.copy(filter = filter) }
        schedulePreview()
    }

    fun onBrightnessChanged(value: Float) {
        _uiState.update { it.copy(brightness = value) }
        schedulePreview()
    }

    fun onContrastChanged(value: Float) {
        _uiState.update { it.copy(contrast = value) }
        schedulePreview()
    }

    fun onExposureChanged(value: Float) {
        _uiState.update { it.copy(exposure = value) }
        schedulePreview()
    }

    fun onApplyToAllChanged(value: Boolean) {
        _uiState.update { it.copy(applyToAll = value) }
    }

    fun resetAdjustments() {
        _uiState.update { it.copy(brightness = 0f, contrast = 1f, exposure = 0f) }
        schedulePreview()
    }

    /**
     * Processa la pagina corrente a piena risoluzione su Dispatchers.IO
     * (warp prospettico + filtro + regolazioni) e salva il risultato in
     * filesDir/scans/session. Ritorna la [ScannedPage] pronta per la sessione.
     */
    private suspend fun processCurrentPage(): ScannedPage = withContext(Dispatchers.IO) {
        val state = _uiState.value
        val full = ImageProcessor.decodeSampledBitmapFromFile(
            sourceFile, ImageProcessor.FULL_RES_MAX_DIMENSION
        ) ?: error("Impossibile leggere l'immagine sorgente")
        val (warped, orientation) =
            ImageProcessor.warpToFormat(full, state.corners, state.format)
        val filtered = ImageProcessor.applyFilter(warped, state.filter)
        val adjusted = ImageProcessor.applyManualAdjustments(
            filtered, state.brightness, state.contrast, state.exposure
        )
        val dest = repository.newSessionPageFile()
        ImageProcessor.saveBitmapJpeg(adjusted, dest, quality = 95)
        ScannedPage(
            processedPath = dest.absolutePath,
            originalPath = sourceFile.absolutePath,
            format = state.format,
            orientation = orientation,
            filter = state.filter,
            widthPx = adjusted.width,
            heightPx = adjusted.height,
            brightness = state.brightness,
            contrast = state.contrast,
            exposure = state.exposure,
            corners = state.corners
        )
    }

    /**
     * "Salva pagina +": processa la pagina corrente, la accumula in
     * [ScanSessionViewModel.pendingPages] e notifica la UI (Snackbar +
     * ritorno alla fotocamera). La sessione non viene svuotata.
     */
    fun savePagePlus() {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching {
                val session = scanSession ?: error("Sessione di scansione non disponibile")
                val page = processCurrentPage()
                session.addPage(page)
                _uiState.update { it.copy(isSaving = false) }
                _events.emit(CropEvent.PageAdded(session.pendingPages.value.size))
            }.onFailure { error ->
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: "Salvataggio pagina non riuscito")
                }
            }
        }
    }

    /**
     * Salvataggio finale del PDF multipagina: processa la pagina corrente,
     * la unisce alle pagine gia' accumulate in [ScanSessionViewModel]
     * (ordine di acquisizione), genera un unico PDF con [PdfExporter] e
     * svuota la sessione solo dopo il successo.
     *
     * In entrambi i casi le pagine vengono persistite in Room con area di
     * lavoro e tag scelti nel dialog (l'archivio resta la fonte di verita');
     * [SaveDestination.SAF] scrive in piu' una copia PDF sul percorso scelto
     * tramite [outputUri] (CreateDocument).
     */
    fun savePdf(
        fileName: String,
        destination: SaveDestination,
        outputUri: Uri?,
        workspace: String = "Generale",
        tags: List<String> = emptyList(),
        quality: PdfQuality = PdfQuality.MEDIUM
    ) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching {
                val current = processCurrentPage()
                val allPages = (scanSession?.pendingPages?.value ?: emptyList()) + current
                val safeName = ensurePdfName(fileName)
                val exportPages = allPages.map { page ->
                    PdfExporter.ExportPage(
                        file = File(page.processedPath),
                        format = page.format,
                        orientation = page.orientation
                    )
                }
                var pdfFile: File? = null
                when (destination) {
                    SaveDestination.SAF -> {
                        val uri = requireNotNull(outputUri) {
                            "Scegli una cartella di destinazione"
                        }
                        PdfExporter.exportFromFiles(
                            context = application,
                            pages = exportPages,
                            outputFile = null,
                            outputUri = uri,
                            quality = quality
                        )
                        persistToArchive(
                            allPages,
                            title = safeName.removeSuffix(".pdf"),
                            workspace = workspace,
                            tags = tags
                        )
                    }
                    SaveDestination.APP_ARCHIVE -> {
                        val outputFile = repository.exportFileNamed(safeName)
                        PdfExporter.exportFromFiles(
                            context = application,
                            pages = exportPages,
                            outputFile = outputFile,
                            outputUri = null,
                            quality = quality
                        )
                        pdfFile = outputFile
                        persistToArchive(
                            allPages,
                            title = safeName.removeSuffix(".pdf"),
                            workspace = workspace,
                            tags = tags
                        )
                    }
                }
                // Verifica peso reale: PDF vs processed (.jpg) vs originale.
                // totalSizeBytes usa pdfFile.length() quando il PDF esiste
                // (vedi DocumentRepository.refreshDocumentStats).
                Log.d(
                    "FolioSize",
                    "PDF=${pdfFile?.length() ?: -1} B, " +
                        "processed=${File(current.processedPath).length()} B, " +
                        "original=${sourceFile.length()} B"
                )
                scanSession?.clearPendingPages()
                _uiState.update { it.copy(isSaving = false) }
                _events.emit(
                    CropEvent.PdfSaved(
                        "PDF salvato: $safeName (${allPages.size} ${if (allPages.size == 1) "pagina" else "pagine"})"
                    )
                )
            }.onFailure { error ->
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: "Salvataggio PDF non riuscito")
                }
            }
        }
    }

    /**
     * Persiste le pagine processate in Room, copiando i file in
     * `filesDir/workspaces/<area>/documents/<id>/` e memorizzando i percorsi
     * relativi a `filesDir` (validi tra aggiornamenti dell'app).
     */
    private suspend fun persistToArchive(
        pages: List<ScannedPage>,
        title: String,
        workspace: String,
        tags: List<String>
    ) {
        // Editing di una singola pagina esistente, senza pagine accumulate:
        // aggiorna quella pagina invece di crearne di nuove.
        val pendingCount = scanSession?.pendingPages?.value?.size ?: 0
        if (documentIdArg != -1L && pageIdArg != -1L && pendingCount == 0 && pages.size == 1) {
            val page = pages.single()
            val index = pageIndexOf(pageIdArg)
            val existing = repository.getDocumentById(documentIdArg)
            val ws = existing?.workspace?.takeIf { it.isNotBlank() } ?: workspace
            val processedDest = repository.processedFile(documentIdArg, index, ws)
            File(page.processedPath).let { if (it.absolutePath != processedDest.absolutePath) it.copyTo(processedDest, overwrite = true) }
            repository.updatePage(
                PageEntity(
                    id = pageIdArg,
                    documentId = documentIdArg,
                    pageIndex = index,
                    originalPath = repository.storedPath(repository.originalFile(documentIdArg, index, ws)),
                    processedPath = repository.storedPath(processedDest),
                    filter = page.filter,
                    format = page.format,
                    orientation = page.orientation,
                    widthPx = page.widthPx,
                    heightPx = page.heightPx,
                    rotationDegrees = 0,
                    brightness = page.brightness,
                    contrast = page.contrast,
                    exposure = page.exposure
                )
            )
            repository.updateDocumentWorkspaceAndTags(documentIdArg, ws, tags)
            return
        }
        val documentId = if (documentIdArg == -1L) {
            repository.createDocument(title.ifBlank { "Scansione" }, workspace = workspace, tags = io.github.gentuser.folio.data.model.WorkspaceUtils.joinTags(tags))
        } else {
            documentIdArg
        }
        if (documentIdArg != -1L) {
            repository.updateDocumentWorkspaceAndTags(documentId, workspace, tags)
        }
        val ws = repository.getDocumentById(documentId)?.workspace ?: workspace
        var nextIndex = repository.getPages(documentId).size
        pages.forEach { page ->
            val processedDest = repository.processedFile(documentId, nextIndex, ws)
            File(page.processedPath).let {
                if (it.absolutePath != processedDest.absolutePath) it.copyTo(processedDest, overwrite = true)
            }
            val originalDest = repository.originalFile(documentId, nextIndex, ws)
            page.originalPath?.let { path ->
                val original = repository.resolveStoredPath(path)
                if (original.exists() && original.absolutePath != originalDest.absolutePath) {
                    original.copyTo(originalDest, overwrite = true)
                }
            }
            repository.addPage(
                PageEntity(
                    id = 0,
                    documentId = documentId,
                    pageIndex = nextIndex,
                    originalPath = repository.storedPath(originalDest),
                    processedPath = repository.storedPath(processedDest),
                    filter = page.filter,
                    format = page.format,
                    orientation = page.orientation,
                    widthPx = page.widthPx,
                    heightPx = page.heightPx,
                    rotationDegrees = 0,
                    brightness = page.brightness,
                    contrast = page.contrast,
                    exposure = page.exposure
                )
            )
            nextIndex++
        }
    }

    private suspend fun pageIndexOf(pageId: Long): Int =
        repository.getPages(documentIdArg).firstOrNull { it.id == pageId }?.pageIndex
            ?: repository.getPages(documentIdArg).size

    private fun ensurePdfName(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.isBlank() -> "folio-${java.time.LocalDate.now()}.pdf"
            trimmed.endsWith(".pdf", ignoreCase = true) -> trimmed
            else -> "$trimmed.pdf"
        }
    }

    /**
     * Salvataggio a piena risoluzione su Dispatchers.IO: warp + filtro +
     * regolazioni, poi Room. Se [applyToAll] e il documento esiste gia',
     * replica gli stessi parametri su tutte le altre pagine (da originalPath).
     * [addAnotherPage] indica se dopo il salvataggio si torna in fotocamera.
     */
    fun save(addAnotherPage: Boolean) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching {
                val state = _uiState.value
                val documentId = if (documentIdArg == -1L) {
                    val title = SimpleDateFormat("Scansione dd/MM/yy HH:mm", Locale.ITALIAN)
                        .format(Date())
                    repository.createDocument(title)
                } else {
                    documentIdArg
                }
                val existingPages = repository.getPages(documentId)
                val pageIndex = if (pageIdArg != -1L) {
                    existingPages.firstOrNull { it.id == pageIdArg }?.pageIndex ?: existingPages.size
                } else {
                    existingPages.size
                }

                val processed = withContext(Dispatchers.IO) {
                    val full = ImageProcessor.decodeSampledBitmapFromFile(
                        sourceFile, ImageProcessor.FULL_RES_MAX_DIMENSION
                    ) ?: error("Impossibile leggere l'immagine sorgente")
                    val (warped, orientation) =
                        ImageProcessor.warpToFormat(full, state.corners, state.format)
                    val filtered = ImageProcessor.applyFilter(warped, state.filter)
                    val adjusted = ImageProcessor.applyManualAdjustments(
                        filtered, state.brightness, state.contrast, state.exposure
                    )
                    orientation to adjusted
                }
                val (orientation, adjusted) = processed
                val ws = repository.getDocumentById(documentId)?.workspace
                val processedFile = repository.processedFile(documentId, pageIndex, ws)
                ImageProcessor.saveBitmapJpeg(adjusted, processedFile, quality = 95)

                // Conserva l'originale nel percorso del documento (solo per pagine nuove).
                if (pageIdArg == -1L) {
                    val originalDest = repository.originalFile(documentId, pageIndex, ws)
                    if (sourceFile.absolutePath != originalDest.absolutePath) {
                        sourceFile.copyTo(originalDest, overwrite = true)
                    }
                }

                val page = PageEntity(
                    id = pageIdArg.takeIf { it != -1L } ?: 0,
                    documentId = documentId,
                    pageIndex = pageIndex,
                    originalPath = repository.storedPath(repository.originalFile(documentId, pageIndex, ws)),
                    processedPath = repository.storedPath(processedFile),
                    filter = state.filter,
                    format = state.format,
                    orientation = orientation,
                    widthPx = adjusted.width,
                    heightPx = adjusted.height,
                    rotationDegrees = 0,
                    brightness = state.brightness,
                    contrast = state.contrast,
                    exposure = state.exposure
                )
                val savedPageId = if (pageIdArg != -1L) {
                    repository.updatePage(page)
                    pageIdArg
                } else {
                    repository.addPage(page)
                }

                if (state.applyToAll && documentIdArg != -1L) {
                    applyToAllPages(documentId, excludePageId = savedPageId, state = state)
                }
                _savedEvents.emit(SaveResult(documentId, addAnotherPage))
                _events.emit(CropEvent.LegacySaved(documentId, addAnotherPage))
            }.onFailure { error ->
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: "Salvataggio non riuscito")
                }
            }
        }
    }

    private suspend fun applyToAllPages(
        documentId: Long,
        excludePageId: Long,
        state: CropUiState
    ) = withContext(Dispatchers.IO) {
        repository.getPages(documentId).filter { it.id != excludePageId }.forEach { page ->
            val original = repository.resolveStoredPath(page.originalPath)
            if (!original.exists()) return@forEach
            val full = ImageProcessor.decodeSampledBitmapFromFile(
                original, ImageProcessor.FULL_RES_MAX_DIMENSION
            ) ?: return@forEach
            val (warped, orientation) =
                ImageProcessor.warpToFormat(full, ScanCorner.defaultInset(0.02f), state.format)
            val filtered = ImageProcessor.applyFilter(warped, state.filter)
            val adjusted = ImageProcessor.applyManualAdjustments(
                filtered, state.brightness, state.contrast, state.exposure
            )
            val dest = repository.resolveStoredPath(page.processedPath)
            ImageProcessor.saveBitmapJpeg(adjusted, dest, quality = 95)
            repository.updatePage(
                page.copy(
                    processedPath = repository.storedPath(dest),
                    filter = state.filter,
                    format = state.format,
                    orientation = orientation,
                    widthPx = adjusted.width,
                    heightPx = adjusted.height,
                    brightness = state.brightness,
                    contrast = state.contrast,
                    exposure = state.exposure
                )
            )
        }
    }

    companion object {
        fun factory(
            repository: DocumentRepository,
            application: Application,
            sourceFile: File,
            documentId: Long,
            pageId: Long,
            scanSession: ScanSessionViewModel? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CropEnhanceViewModel(
                    repository, application, sourceFile, documentId, pageId, scanSession
                ) as T
        }
    }
}
