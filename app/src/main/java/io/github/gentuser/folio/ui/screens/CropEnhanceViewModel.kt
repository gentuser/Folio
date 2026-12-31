package io.github.gentuser.folio.ui.screens

import android.app.Application
import io.github.gentuser.folio.R
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.OverlayTransform
import io.github.gentuser.folio.data.model.SignatureOverlay
import io.github.gentuser.folio.data.model.TextOverlay
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.ScanCorner
import io.github.gentuser.folio.data.model.ScanGeometry
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.FolioApplication
import io.github.gentuser.folio.domain.ImageProcessor
import io.github.gentuser.folio.domain.OcrIndexer
import io.github.gentuser.folio.domain.SmartFileName
import io.github.gentuser.folio.domain.OcrManager
import io.github.gentuser.folio.domain.OcrResult
import io.github.gentuser.folio.domain.WatermarkRenderer
import io.github.gentuser.folio.domain.OverlayRenderer
import io.github.gentuser.folio.domain.PdfExporter
import io.github.gentuser.folio.domain.SignatureProcessor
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

/** Modalita' di trascinamento dei vertici nell'editor di ritaglio:
 *  [RECT] (predefinita) sposta gli angoli in rettangolo assiale e le
 *  maniglie laterali per asse; [PERSPECTIVE] lascia liberi i 4 angoli
 *  del poligono per appoggiarli sui bordi del foglio quando la
 *  fotocamera non era parallela al piano. E' uno strumento di editing,
 *  non un'impostazione salvata: non entra nello snapshot dirty. */
enum class CropMode { RECT, PERSPECTIVE }

data class CropUiState(
    val isLoading: Boolean = true,
    /** Modalita' di trascinamento corrente (Ritaglio / Prospettiva). */
    val cropMode: CropMode = CropMode.RECT,
    /** In Prospettiva: pagina gia' rettificata (warp a risoluzione
     *  preview + filtro/regolazioni/filigrana), ricalcolata solo al
     *  rilascio del drag (o allo switch di modalita'), non durante il
     *  trascinamento. Null fuori da Prospettiva. */
    val perspectivePreview: Bitmap? = null,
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
    /** Modalita' firma: soglia di luminosita' (0..255) per la trasparenza. */
    val signatureThreshold: Float = 185f,
    /** Modalita' firma: nitidezza/smoothing del tratto (0..100). */
    val signatureSharpness: Float = 75f,
    val applyToAll: Boolean = false,
    val isSaving: Boolean = false,
    val isDetecting: Boolean = false,
    val isOcrRunning: Boolean = false,
    /** Campi strutturati estratti dall'ultima OCR (pulsante "Estrai dati OCR"). */
    val ocrExtractedFields: List<io.github.gentuser.folio.ocr.extractor.ExtractedField> = emptyList(),
    /** Testo OCR grezzo dell'ultima estrazione, per il dialog evidenziato. */
    val ocrExtractedText: String = "",
    /** Filigrana diagonale semitrasparente fusa solo al salvataggio (come firma/testo). */
    val watermarkEnabled: Boolean = false,
    val watermarkText: String = "",
    val errorMessage: String? = null,
    // Overlay modificabili in memoria (fusi solo al salvataggio).
    val signatureOverlay: SignatureOverlay? = null,
    val signatureBitmap: Bitmap? = null,
    val signatureEditing: Boolean = false,
    val textOverlay: TextOverlay? = null,
    val textEditing: Boolean = false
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

    /** Nessuna firma salvata in Impostazioni: invitare a crearla. */
    data object SignatureMissing : CropEvent

    /** Firma salvata in modalita' firma: tornare a Impostazioni. */
    data object SignatureSaved : CropEvent

    /** OCR completato: testo riconosciuto copiato negli appunti. */
    data object OcrCopied : CropEvent

    /** OCR completato senza testo leggibile. */
    data object OcrNoText : CropEvent

    /** Estrazione dati OCR completata con almeno un campo: aprire il foglio. */
    data object OcrFieldsReady : CropEvent
}

class CropEnhanceViewModel(
    private val repository: DocumentRepository,
    private val application: Application,
    private val sourceFile: File,
    private val documentIdArg: Long,
    private val pageIdArg: Long,
    private val scanSession: ScanSessionViewModel? = null,
    /** Modalita' firma: ritaglio sulla cornice 3:1 + filtro, poi PNG trasparente. */
    val isSignatureMode: Boolean = false
) : ViewModel() {

    private val _uiState = MutableStateFlow(CropUiState())
    val uiState: StateFlow<CropUiState> = _uiState.asStateFlow()

    /** Aree di lavoro esistenti, per il dialog di salvataggio. */
    private val _workspaces = MutableStateFlow(
        io.github.gentuser.folio.data.model.WorkspaceUtils.DEFAULT_WORKSPACES
    )
    val workspaces: StateFlow<List<String>> = _workspaces.asStateFlow()

    /** Nome file suggerito da OCR (`Ricevute_2026-12-31.pdf`), null finche' non calcolato. */
    private val _ocrSuggestedFileName = MutableStateFlow<String?>(null)
    val ocrSuggestedFileName: StateFlow<String?> = _ocrSuggestedFileName.asStateFlow()
    private var ocrSuggestionJob: Job? = null

    /**
     * OCR sulla pagina corrente per suggerire il nome del PDF
     * ([SmartFileName]). Best effort: senza modelli o senza testo il
     * suggerimento resta null e il dialog mantiene il nome predefinito.
     */
    fun suggestFileNameFromOcr() {
        if (isSignatureMode) return
        ocrSuggestionJob?.cancel()
        ocrSuggestionJob = viewModelScope.launch {
            if (!OcrManager.hasModels()) return@launch
            val text = runCatching {
                OcrManager.recognizeFile(sourceFile).plainText
            }.getOrDefault("")
            if (text.isBlank()) return@launch
            val savedTag = application.getSharedPreferences(
                FolioApplication.PREFS_NAME, Context.MODE_PRIVATE
            ).getString(FolioApplication.PREF_LANGUAGE, "") ?: ""
            val languageTag = if (savedTag.isNotBlank()) savedTag
                else Locale.getDefault().toLanguageTag()
            _ocrSuggestedFileName.value = SmartFileName.suggest(
                text, java.time.LocalDate.now(), languageTag
            )
        }
    }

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
    /** Vertici iniziali in modalita' firma (cornice di scatto o fallback galleria): target di "Ripristina". */
    private var initialSignatureCorners: List<ScanCorner>? = null
    /** Pagina esistente in modalita' "Modifica pagina" dal viewer: target di "Ripristina" e base dei valori iniziali. */
    private var editingPage: PageEntity? = null

    /** Vero quando si modifica una pagina gia' esistente (dal viewer). */
    val isEditingExistingPage: Boolean get() = pageIdArg != -1L

    /** Snapshot delle impostazioni di modifica al caricamento e dopo
     *  ogni salvataggio riuscito: base del confronto per
     *  [hasUnsavedChanges] (Finito/Indietro chiedono conferma solo se
     *  lo stato corrente differisce da questo). */
    private data class EditSnapshot(
        val corners: List<ScanCorner>,
        val format: PageFormat,
        val filter: PageFilter,
        val brightness: Float,
        val contrast: Float,
        val exposure: Float,
        val watermarkEnabled: Boolean,
        val watermarkText: String,
        val applyToAll: Boolean,
        val signatureThreshold: Float,
        val signatureSharpness: Float,
        val signatureOverlay: SignatureOverlay?,
        val textOverlay: TextOverlay?
    )

    private fun snapshotOf(state: CropUiState): EditSnapshot = EditSnapshot(
        corners = state.corners,
        format = state.format,
        filter = state.filter,
        brightness = state.brightness,
        contrast = state.contrast,
        exposure = state.exposure,
        watermarkEnabled = state.watermarkEnabled,
        watermarkText = state.watermarkText,
        applyToAll = state.applyToAll,
        signatureThreshold = state.signatureThreshold,
        signatureSharpness = state.signatureSharpness,
        signatureOverlay = state.signatureOverlay,
        textOverlay = state.textOverlay
    )

    private var baseline: EditSnapshot? = null

    private val _hasUnsavedChanges = MutableStateFlow(false)
    /** True se ritaglio/filtri/regolazioni/filigrana/overlay differiscono
     *  dall'ultimo caricamento o salvataggio riuscito. */
    val hasUnsavedChanges: StateFlow<Boolean> = _hasUnsavedChanges.asStateFlow()

    // Pagina gia' esistente: c'e' gia' una versione salvata su disco, quindi
    // Finito/Indietro chiedono conferma solo per modifiche effettive. Nuove
    // importazioni / nuove pagine / firma non salvata: finche' non avviene
    // un salvataggio in questa sessione, Finito/Indietro chiedono sempre
    // (anche senza modifiche: l'uscita scarterebbe la pagina importata).
    private val _hasSavedOnce = MutableStateFlow(isEditingExistingPage)
    val hasSavedOnce: StateFlow<Boolean> = _hasSavedOnce.asStateFlow()

    /** Dopo un salvataggio riuscito: lo stato corrente diventa la base. */
    private fun markSaved() {
        baseline = snapshotOf(_uiState.value)
        _hasUnsavedChanges.value = false
        _hasSavedOnce.value = true
    }

    /**
     * Nuova pagina per un documento gia' esistente (da "Aggiungi pagina"
     * nella griglia): il salvataggio deve appendere la pagina al
     * documento, senza dialog di nome PDF / area di lavoro / tag.
     */
    val isAddingPageToDocument: Boolean get() = documentIdArg != -1L && pageIdArg == -1L

    init {
        loadPreviewSource()
        viewModelScope.launch {
            runCatching { repository.getWorkspaces() }.onSuccess { _workspaces.value = it }
        }
        // Baseline al primo caricamento completo, poi confronto continuo.
        viewModelScope.launch {
            uiState.collect { state ->
                val base = baseline
                if (base == null) {
                    if (state.sourceBitmap != null && !state.isLoading) {
                        baseline = snapshotOf(state)
                    }
                } else {
                    _hasUnsavedChanges.value = snapshotOf(state) != base
                }
            }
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
                _uiState.update { it.copy(isLoading = false, errorMessage = application.getString(R.string.cannot_read_image)) }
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
            if (isSignatureMode) {
                // Modalita' firma: vertici ESATTAMENTE sulla cornice 3:1
                // vista in fotocamera (NormalizedRect registrato da
                // CameraScreen, proiettato attraverso FIT_CENTER come per
                // le altre guide). Import da galleria (nessun preview):
                // immagine intera se gia' stretta, altrimenti rettangolo
                // centrato con piccolo margine.
                val guideRect = scanSession?.lastSignatureGuideRect?.value
                scanSession?.setLastSignatureGuideRect(null)
                val corners = when {
                    guideRect != null && previewW != null && previewH != null ->
                        ScanGeometry.initialCropCorners(
                            bitmap.width, bitmap.height, previewW, previewH,
                            guideRect = guideRect.toContentRect(previewW, previewH)
                        )
                    bitmap.width.toFloat() / bitmap.height >= SIGNATURE_TIGHT_ASPECT ->
                        listOf(
                            ScanCorner(0f, 0f), ScanCorner(1f, 0f),
                            ScanCorner(1f, 1f), ScanCorner(0f, 1f)
                        )
                    else -> ScanGeometry.asymmetricInset(0.05f, 0.05f)
                }
                initialSignatureCorners = corners
                _uiState.update {
                    it.copy(
                        sourceBitmap = bitmap,
                        corners = corners,
                        // Default firma: contrasto leggermente piu' alto
                        // per far risaltare l'inchiostro sullo sfondo.
                        contrast = 1.2f,
                        signatureThreshold = 185f,
                        signatureSharpness = 75f
                    )
                }
            } else if (isEditingExistingPage) {
                // "Modifica pagina" dal viewer: la sorgente e' la pagina
                // GIA' appiattita (processedPath, firma/testo gia' fusi).
                // Ritaglio a tutto foglio e ripristino di formato, filtro
                // e regolazioni salvati sulla pagina.
                val stored = withContext(Dispatchers.IO) {
                    runCatching {
                        repository.getPages(documentIdArg)
                            .firstOrNull { it.id == pageIdArg }
                    }.getOrNull()
                }
                editingPage = stored
                _uiState.update {
                    it.copy(
                        sourceBitmap = bitmap,
                        corners = listOf(
                            ScanCorner(0f, 0f), ScanCorner(1f, 0f),
                            ScanCorner(1f, 1f), ScanCorner(0f, 1f)
                        ),
                        format = stored?.format ?: it.format,
                        filter = stored?.filter ?: it.filter,
                        brightness = stored?.brightness ?: it.brightness,
                        contrast = stored?.contrast ?: it.contrast,
                        exposure = stored?.exposure ?: it.exposure
                    )
                }
            } else if (openedComposedA4) {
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
                // In Prospettiva, oltre alla preview sorgente con maniglie,
                // ricalcola anche la pagina rettificata: aggiornata solo
                // qui (rilascio del drag / cambio modalita'), mai durante
                // il trascinamento, per non ricalcolare il warp a dita
                // sullo schermo. Warp a risoluzione preview, poi stessi
                // filtro/regolazioni/filigrana della preview principale.
                // runCatching: un warp fallito non deve mai chiudere
                // l'editor; l'inset semplicemente resta assente.
                val rectified = if (!isSignatureMode && state.cropMode == CropMode.PERSPECTIVE) {
                    runCatching {
                        val (warped, _) = ImageProcessor.warpToFormat(
                            src, state.corners, state.format,
                            maxDimension = ImageProcessor.PREVIEW_MAX_DIMENSION
                        )
                        val filtered = ImageProcessor.applyFilter(warped, state.filter)
                        val adjusted = ImageProcessor.applyManualAdjustments(
                            filtered, state.brightness, state.contrast, state.exposure
                        )
                        if (state.watermarkEnabled) {
                            WatermarkRenderer.apply(
                                adjusted,
                                state.watermarkText.ifBlank { defaultWatermarkText() }
                            )
                        } else {
                            adjusted
                        }
                    }.getOrNull()
                } else {
                    null
                }
                val filtered = ImageProcessor.applyFilter(src, state.filter)
                val adjusted = ImageProcessor.applyManualAdjustments(
                    filtered, state.brightness, state.contrast, state.exposure
                )
                when {
                    isSignatureMode -> SignatureProcessor.applyTransparency(
                        adjusted,
                        state.signatureThreshold.toInt(),
                        state.signatureSharpness.toInt()
                    )
                    // Filigrana esposta subito in anteprima (su copia, come
                    // al salvataggio): l'utente vede l'effetto prima di
                    // confermare; al salvataggio viene fusa sulla pagina
                    // warpata a piena risoluzione.
                    state.watermarkEnabled -> WatermarkRenderer.apply(
                        adjusted,
                        state.watermarkText.ifBlank { defaultWatermarkText() }
                    )
                    else -> adjusted
                } to rectified
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    previewBitmap = rendered.first,
                    perspectivePreview = rendered.second
                )
            }
        }
    }

    /**
     * Commit dei vertici: chiamata dall'editor SOLO al rilascio del drag
     * (onDragEnd). Durante il trascinamento l'overlay usa uno stato locale;
     * qui l'anteprima si aggiorna una sola volta. Gli angoli trascinati
     * spostano i due lati adiacenti (rettangolo assiale, niente
     * prospettiva): i vertici arrivano gia' coerenti tra loro.
     */
    fun onCornersChanged(corners: List<ScanCorner>) {
        _uiState.update { it.copy(corners = corners) }
        schedulePreview()
    }

    /** Passa tra Ritaglio e Prospettiva. Al ritorno a Ritaglio il quad
     *  viene ri-sanato nel suo rettangolo circoscrivente, cosi' le
     *  invarianti del drag rettangolare tornano a valere subito. In
     *  modalita' firma la prospettiva non ha senso: resta Ritaglio. */
    fun setCropMode(mode: CropMode) {
        if (isSignatureMode && mode == CropMode.PERSPECTIVE) return
        if (_uiState.value.cropMode == mode) return
        _uiState.update {
            if (mode == CropMode.RECT) {
                it.copy(cropMode = mode, corners = ImageProcessor.toBoundingRect(it.corners))
            } else {
                it.copy(cropMode = mode)
            }
        }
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
                // In Ritaglio il rilevamento inclinato viene sanato nel
                // rettangolo circoscrivente; in Prospettiva resta il quad.
                val finalCorners =
                    if (_uiState.value.cropMode == CropMode.PERSPECTIVE) detected
                    else ImageProcessor.toBoundingRect(detected)
                onCornersChanged(finalCorners)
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

    /**
     * OCR on-device (Tesseract) sulla foto corrente: copia il testo
     * riconosciuto negli appunti. Usa la sorgente preview 1280px
     * (gia' orientata EXIF); in assenza ricade sul file sorgente.
     * Il riconoscimento non modifica ritaglio, filtri o salvataggio.
     */
    /** OCR sulla pagina corrente: sorgente preview 1280px se disponibile, altrimenti file sorgente. */
    private suspend fun recognizeCurrentPage(): OcrResult =
        previewSource?.takeIf { !it.isRecycled }?.let { bitmap ->
            OcrManager.recognizeBitmap(bitmap)
        } ?: OcrManager.recognizeFile(sourceFile)

    fun copyRecognizedText() {
        if (isSignatureMode || _uiState.value.isOcrRunning) return
        _uiState.update { it.copy(isOcrRunning = true, errorMessage = null) }
        viewModelScope.launch {
            val result = recognizeCurrentPage()
            _uiState.update { it.copy(isOcrRunning = false) }
            if (result.isEmpty) {
                _events.emit(CropEvent.OcrNoText)
            } else {
                val clipboard = application.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? ClipboardManager
                clipboard?.setPrimaryClip(
                    android.content.ClipData.newPlainText(
                        application.getString(R.string.copy_text_ocr),
                        result.plainText
                    )
                )
                _events.emit(CropEvent.OcrCopied)
            }
        }
    }

    /**
     * OCR sulla pagina corrente + estrazione offline dei dati
     * strutturati ([OcrFieldExtractor]). Al completamento con almeno
     * un campo la UI apre la stessa ModalBottomSheet del
     * visualizzatore; senza testo o senza campi, Snackbar.
     */
    fun extractOcrFields() {
        if (isSignatureMode || _uiState.value.isOcrRunning) return
        _uiState.update { it.copy(isOcrRunning = true, errorMessage = null) }
        viewModelScope.launch {
            val result = recognizeCurrentPage()
            if (result.isEmpty) {
                _uiState.update { it.copy(isOcrRunning = false) }
                _events.emit(CropEvent.OcrNoText)
                return@launch
            }
            val fields = withContext(Dispatchers.Default) {
                io.github.gentuser.folio.ocr.extractor.OcrFieldExtractor.extract(result.plainText)
            }
            _uiState.update {
                it.copy(
                    isOcrRunning = false,
                    ocrExtractedFields = fields,
                    ocrExtractedText = result.plainText
                )
            }
            _events.emit(if (fields.isEmpty()) CropEvent.OcrNoText else CropEvent.OcrFieldsReady)
        }
    }

    fun onWatermarkEnabledChanged(enabled: Boolean) {
        _uiState.update { it.copy(watermarkEnabled = enabled) }
        schedulePreview()
    }

    fun onWatermarkTextChanged(text: String) {
        _uiState.update { it.copy(watermarkText = text) }
        schedulePreview()
    }

    private fun defaultWatermarkText(): String =
        application.getString(
            R.string.watermark_default,
            java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        )

    /** Torna istantaneamente alla cornice di guida vista durante lo scatto. */
    fun resetCorners() {
        if (isSignatureMode) {
            // Modalita' firma: "Ripristina" riporta i bordi alla cornice
            // di scatto iniziale (o al fallback galleria) e gli slider
            // ai valori iniziali.
            val corners = initialSignatureCorners ?: return
            _uiState.update {
                it.copy(
                    corners = corners,
                    brightness = 0f,
                    contrast = 1.2f,
                    exposure = 0f,
                    signatureThreshold = 185f,
                    signatureSharpness = 75f,
                    errorMessage = null
                )
            }
            schedulePreview()
            return
        }
        if (isEditingExistingPage) {
            // "Modifica pagina": "Ripristina" = tutto il foglio con i
            // valori salvati sulla pagina (formato, filtro, regolazioni).
            val stored = editingPage
            _uiState.update {
                it.copy(
                    corners = listOf(
                        ScanCorner(0f, 0f), ScanCorner(1f, 0f),
                        ScanCorner(1f, 1f), ScanCorner(0f, 1f)
                    ),
                    format = stored?.format ?: it.format,
                    filter = stored?.filter ?: it.filter,
                    brightness = stored?.brightness ?: it.brightness,
                    contrast = stored?.contrast ?: it.contrast,
                    exposure = stored?.exposure ?: it.exposure,
                    errorMessage = null
                )
            }
            schedulePreview()
            return
        }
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

    /**
     * Modalita' firma: warp del ritaglio scelto a piena risoluzione,
     * filtro selezionato e passaggio a [SignatureProcessor] per lo
     * sfondo trasparente + auto-trim. Sovrascrive `signature.png` e
     * segnala la UI (torno a Impostazioni) e SettingsScreen
     * (conferma Snackbar) tramite [CropEvent.SignatureSaved] e la
     * flag di sessione.
     */
    fun saveSignature() {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching {
                val state = _uiState.value
                val full = ImageProcessor.decodeSampledBitmapFromFile(
                    sourceFile, ImageProcessor.FULL_RES_MAX_DIMENSION
                ) ?: error(application.getString(R.string.cannot_read_image))
                val (warped, _) = ImageProcessor.warpToFormat(
                    full, state.corners, PageFormat.FREE
                )
                val filtered = ImageProcessor.applyFilter(warped, state.filter)
                val adjusted = ImageProcessor.applyManualAdjustments(
                    filtered, state.brightness, state.contrast, state.exposure
                )
                val ok = withContext(Dispatchers.IO) {
                    SignatureProcessor.processBitmap(
                        adjusted, repository.signatureFile(),
                        threshold = state.signatureThreshold.toInt(),
                        sharpness = state.signatureSharpness.toInt()
                    )
                }
                if (!ok) error(application.getString(R.string.signature_process_failed))
                scanSession?.setSignatureSaved(true)
                _uiState.update { it.copy(isSaving = false) }
                markSaved()
                _events.emit(CropEvent.SignatureSaved)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = error.message
                            ?: application.getString(R.string.signature_process_failed)
                    )
                }
            }
        }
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

    /** Modalita' firma: soglia di trasparenza, applicata subito in anteprima. */
    fun onSignatureThresholdChanged(value: Float) {
        _uiState.update { it.copy(signatureThreshold = value) }
        schedulePreview()
    }

    /** Modalita' firma: nitidezza/smoothing del tratto, applicata subito in anteprima. */
    fun onSignatureSharpnessChanged(value: Float) {
        _uiState.update { it.copy(signatureSharpness = value) }
        schedulePreview()
    }

    /** Modalita' firma: annulla senza salvare, rimuovendo il file temporaneo dello scatto. */
    fun cancelSignature() {
        runCatching { sourceFile.delete() }
    }

    fun onApplyToAllChanged(value: Boolean) {
        _uiState.update { it.copy(applyToAll = value) }
    }

    fun resetAdjustments() {
        _uiState.update { it.copy(brightness = 0f, contrast = 1f, exposure = 0f) }
        schedulePreview()
    }

    // --- Firma e testo: overlay modificabili, fusi solo al salvataggio ---

    /** Aggiunge la firma salvata in Impostazioni (o avvisa che manca). */
    fun addSignature() {
        if (!repository.hasSignature()) {
            _events.tryEmit(CropEvent.SignatureMissing)
            return
        }
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                ImageProcessor.decodeSampledBitmapFromFile(repository.signatureFile(), 800)
            }
            if (bitmap == null) {
                _events.tryEmit(CropEvent.SignatureMissing)
                return@launch
            }
            _uiState.update {
                it.copy(
                    signatureBitmap = bitmap,
                    signatureOverlay = SignatureOverlay(
                        OverlayTransform(centerX = 0.5f, centerY = 0.85f, scale = 0.35f)
                    ),
                    signatureEditing = true
                )
            }
        }
    }

    fun updateSignatureTransform(transform: OverlayTransform) {
        _uiState.update {
            it.copy(signatureOverlay = it.signatureOverlay?.copy(transform = transform))
        }
    }

    fun confirmSignature() = _uiState.update { it.copy(signatureEditing = false) }

    fun startSignatureEditing() {
        if (_uiState.value.signatureOverlay != null) {
            _uiState.update { it.copy(signatureEditing = true) }
        }
    }

    fun removeSignature() {
        _uiState.value.signatureBitmap?.recycle()
        _uiState.update {
            it.copy(signatureOverlay = null, signatureBitmap = null, signatureEditing = false)
        }
    }

    /** Inserisce (o sostituisce) l'unico blocco di testo della pagina. */
    fun setTextOverlay(text: String, color: Int) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        val existing = _uiState.value.textOverlay
        _uiState.update {
            it.copy(
                textOverlay = TextOverlay(
                    text = trimmed,
                    color = color,
                    transform = existing?.transform
                        ?: OverlayTransform(centerX = 0.5f, centerY = 0.9f, scale = 0.04f)
                ),
                textEditing = true
            )
        }
    }

    fun updateTextTransform(transform: OverlayTransform) {
        _uiState.update { it.copy(textOverlay = it.textOverlay?.copy(transform = transform)) }
    }

    fun confirmText() = _uiState.update { it.copy(textEditing = false) }

    fun startTextEditing() {
        if (_uiState.value.textOverlay != null) {
            _uiState.update { it.copy(textEditing = true) }
        }
    }

    fun removeText() = _uiState.update { it.copy(textOverlay = null, textEditing = false) }

    /**
     * Fonde firma (da `signature.png` a piena risoluzione) e testo nella
     * bitmap gia' warpata/filtrata. Chiamata solo dai percorsi di
     * salvataggio: prima del salvataggio gli overlay restano vettoriali.
     */
    private suspend fun flattenOverlays(page: Bitmap, state: CropUiState): Bitmap =
        withContext(Dispatchers.IO) {
            if (state.signatureOverlay == null && state.textOverlay == null) return@withContext page
            val signature = if (state.signatureOverlay != null) {
                ImageProcessor.decodeSampledBitmapFromFile(
                    repository.signatureFile(), ImageProcessor.FULL_RES_MAX_DIMENSION
                )
            } else null
            val flattened = OverlayRenderer.flatten(page, signature, state.signatureOverlay, state.textOverlay)
            signature?.recycle()
            flattened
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
        ) ?: error(application.getString(R.string.cannot_read_image))
        val (warped, orientation) =
            ImageProcessor.warpToFormat(full, state.corners, state.format)
        val filtered = ImageProcessor.applyFilter(warped, state.filter)
        val adjusted = ImageProcessor.applyManualAdjustments(
            filtered, state.brightness, state.contrast, state.exposure
        )
        // Flatten definitivo: firma + testo fusi nella bitmap finale.
        val flattened = flattenOverlays(adjusted, state)
        val stamped = if (state.watermarkEnabled) {
            WatermarkRenderer.apply(flattened, state.watermarkText.ifBlank { defaultWatermarkText() })
        } else {
            flattened
        }
        val dest = repository.newSessionPageFile()
        ImageProcessor.saveBitmapJpeg(stamped, dest, quality = 95)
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
                val session = scanSession ?: error(application.getString(R.string.session_unavailable))
                val page = processCurrentPage()
                session.addPage(page)
                _uiState.update { it.copy(isSaving = false) }
                markSaved()
                _events.emit(CropEvent.PageAdded(session.pendingPages.value.size))
            }.onFailure { error ->
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: application.getString(R.string.save_page_failed))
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
        quality: PdfQuality = PdfQuality.MEDIUM,
        /** Password opzionale: PDF cifrato con lo Standard Security Handler. */
        password: String? = null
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
                            application.getString(R.string.choose_destination)
                        }
                        PdfExporter.exportFromFiles(
                            context = application,
                            pages = exportPages,
                            outputFile = null,
                            outputUri = uri,
                            quality = quality,
                            password = password
                        )
                        val persistedId = persistToArchive(
                            allPages,
                            title = safeName.removeSuffix(".pdf"),
                            workspace = workspace,
                            tags = tags
                        )
                        // OCR in background: testo cercabile dalla Home.
                        viewModelScope.launch {
                            runCatching { OcrIndexer.indexDocument(repository, persistedId) }
                        }
                    }
                    SaveDestination.APP_ARCHIVE -> {
                        val outputFile = repository.exportFileNamed(safeName)
                        PdfExporter.exportFromFiles(
                            context = application,
                            pages = exportPages,
                            outputFile = outputFile,
                            outputUri = null,
                            quality = quality,
                            password = password
                        )
                        pdfFile = outputFile
                        val persistedId = persistToArchive(
                            allPages,
                            title = safeName.removeSuffix(".pdf"),
                            workspace = workspace,
                            tags = tags
                        )
                        // OCR in background: testo cercabile dalla Home.
                        viewModelScope.launch {
                            runCatching { OcrIndexer.indexDocument(repository, persistedId) }
                        }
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
                markSaved()
                _events.emit(
                    CropEvent.PdfSaved(
                        application.getString(R.string.pdf_saved, safeName, allPages.size)
                    )
                )
            }.onFailure { error ->
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: application.getString(R.string.save_pdf_failed))
                }
            }
        }
    }

    /**
     * Persiste le pagine processate in Room, copiando i file in
     * `filesDir/workspaces/<area>/documents/<id>/` e memorizzando i percorsi
     * relativi a `filesDir` (validi tra aggiornamenti dell'app).
     */
    /** Ritorna l'id del documento persistito, per l'indicizzazione OCR. */
    private suspend fun persistToArchive(
        pages: List<ScannedPage>,
        title: String,
        workspace: String,
        tags: List<String>
    ): Long {
        // Editing di una singola pagina esistente, senza pagine accumulate:
        // aggiorna quella pagina invece di crearne di nuove.
        val pendingCount = scanSession?.pendingPages?.value?.size ?: 0
        if (documentIdArg != -1L && pageIdArg != -1L && pendingCount == 0 && pages.size == 1) {
            val page = pages.single()
            val index = pageIndexOf(pageIdArg)
            val existing = repository.getDocumentById(documentIdArg)
            val ws = existing?.workspace?.takeIf { it.isNotBlank() } ?: workspace
            // Riusa i file della pagina esistente: derivare il nome da
            // `index` sovrascriveva il file di un'altra pagina dopo un
            // riordinamento (es. A spostata dopo B -> salvataggio di A
            // cancellava B). Nome univoco solo se la riga manca.
            val existingPage = repository.getPages(documentIdArg)
                .firstOrNull { it.id == pageIdArg }
            val processedDest = existingPage?.let { repository.resolveStoredPath(it.processedPath) }
                ?: repository.newProcessedFile(documentIdArg, ws)
            File(page.processedPath).let { if (it.absolutePath != processedDest.absolutePath) it.copyTo(processedDest, overwrite = true) }
            repository.updatePage(
                PageEntity(
                    id = pageIdArg,
                    documentId = documentIdArg,
                    pageIndex = index,
                    originalPath = existingPage?.originalPath
                        ?: repository.storedPath(repository.newOriginalFile(documentIdArg, ws)),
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
            return documentIdArg
        }
        val documentId = if (documentIdArg == -1L) {
            repository.createDocument(title.ifBlank { application.getString(R.string.scan_default_title) }, workspace = workspace, tags = io.github.gentuser.folio.data.model.WorkspaceUtils.joinTags(tags))
        } else {
            documentIdArg
        }
        if (documentIdArg != -1L) {
            repository.updateDocumentWorkspaceAndTags(documentId, workspace, tags)
        }
        val ws = repository.getDocumentById(documentId)?.workspace ?: workspace
        // pageIndex: massimo esistente + 1 (non la dimensione: dopo una
        // cancellazione la dimensione ricollide con un indice vivo).
        // I nomi file sono univoci (UUID) e non dipendono dall'indice.
        var nextIndex = (repository.getPages(documentId).maxOfOrNull { it.pageIndex } ?: -1) + 1
        pages.forEach { page ->
            val processedDest = repository.newProcessedFile(documentId, ws)
            File(page.processedPath).let {
                if (it.absolutePath != processedDest.absolutePath) it.copyTo(processedDest, overwrite = true)
            }
            val originalDest = repository.newOriginalFile(documentId, ws)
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
        return documentId
    }

    private suspend fun pageIndexOf(pageId: Long): Int =
        repository.getPages(documentIdArg).firstOrNull { it.id == pageId }?.pageIndex
            ?: repository.getPages(documentIdArg).size

    private fun ensurePdfName(raw: String): String =
        sanitizedPdfFileName(raw, "folio-${java.time.LocalDate.now()}.pdf")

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
                    val title = SimpleDateFormat(application.getString(R.string.scan_title_pattern), Locale.getDefault())
                        .format(Date())
                    repository.createDocument(title)
                } else {
                    documentIdArg
                }
                val existingPages = repository.getPages(documentId)
                val pageIndex = if (pageIdArg != -1L) {
                    existingPages.firstOrNull { it.id == pageIdArg }?.pageIndex
                        ?: (existingPages.maxOfOrNull { it.pageIndex } ?: -1) + 1
                } else {
                    (existingPages.maxOfOrNull { it.pageIndex } ?: -1) + 1
                }

                val processed = withContext(Dispatchers.IO) {
                    val full = ImageProcessor.decodeSampledBitmapFromFile(
                        sourceFile, ImageProcessor.FULL_RES_MAX_DIMENSION
                    ) ?: error(application.getString(R.string.cannot_read_image))
                    val (warped, orientation) =
                        ImageProcessor.warpToFormat(full, state.corners, state.format)
                    val filtered = ImageProcessor.applyFilter(warped, state.filter)
                    val adjusted = ImageProcessor.applyManualAdjustments(
                        filtered, state.brightness, state.contrast, state.exposure
                    )
                    orientation to adjusted
                }
                val (orientation, adjusted) = processed
                val flattened = flattenOverlays(adjusted, state)
                val stamped = if (state.watermarkEnabled) {
                    WatermarkRenderer.apply(flattened, state.watermarkText.ifBlank { defaultWatermarkText() })
                } else {
                    flattened
                }
                val ws = repository.getDocumentById(documentId)?.workspace
                // Pagina esistente: scrivi sul suo file corrente (nome
                // univoco assegnato alla creazione). Pagina nuova: nome
                // univoco UUID, mai derivato da pageIndex (collisione dopo
                // cancellazioni/riordinamenti).
                val existingPage = if (pageIdArg != -1L) {
                    repository.getPages(documentId).firstOrNull { it.id == pageIdArg }
                } else {
                    null
                }
                val processedFile = existingPage?.let { repository.resolveStoredPath(it.processedPath) }
                    ?: repository.newProcessedFile(documentId, ws)
                ImageProcessor.saveBitmapJpeg(stamped, processedFile, quality = 95)

                // Conserva l'originale nel percorso del documento (solo per pagine nuove).
                var originalPath = existingPage?.originalPath
                if (pageIdArg == -1L) {
                    val originalDest = repository.newOriginalFile(documentId, ws)
                    if (sourceFile.absolutePath != originalDest.absolutePath) {
                        sourceFile.copyTo(originalDest, overwrite = true)
                    }
                    originalPath = repository.storedPath(originalDest)
                }

                val page = PageEntity(
                    id = pageIdArg.takeIf { it != -1L } ?: 0,
                    documentId = documentId,
                    pageIndex = pageIndex,
                    originalPath = originalPath
                        ?: repository.storedPath(repository.newOriginalFile(documentId, ws)),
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

                if (state.applyToAll && documentIdArg != -1L && !isEditingExistingPage) {
                    applyToAllPages(documentId, excludePageId = savedPageId, state = state)
                }
                // OCR in background: testo cercabile dalla Home.
                viewModelScope.launch {
                    runCatching { OcrIndexer.indexDocument(repository, documentId) }
                }
                _savedEvents.emit(SaveResult(documentId, addAnotherPage))
                _events.emit(CropEvent.LegacySaved(documentId, addAnotherPage))
                // Senza questo reset il pulsante Salva restava in spinner
                // e la LinearProgressIndicator girava per sempre.
                _uiState.update { it.copy(isSaving = false) }
                markSaved()
            }.onFailure { error ->
                _uiState.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: application.getString(R.string.save_failed))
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
            scanSession: ScanSessionViewModel? = null,
            isSignatureMode: Boolean = false
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CropEnhanceViewModel(
                    repository, application, sourceFile, documentId, pageId, scanSession,
                    isSignatureMode = isSignatureMode
                ) as T
        }

        /** Aspect (larghezza/altezza) oltre il quale un'import firma e' gia' "stretta": ritaglio a tutto schermo. */
        private const val SIGNATURE_TIGHT_ASPECT = 2.5f
    }
}
