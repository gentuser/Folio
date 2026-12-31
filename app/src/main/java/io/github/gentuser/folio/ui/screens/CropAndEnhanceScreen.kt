@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.AlertDialog
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.ocr.extractor.ExtractedField
import io.github.gentuser.folio.ocr.extractor.ExtractedFieldType
import io.github.gentuser.folio.ui.components.ExtractedFieldsSheet
import io.github.gentuser.folio.ui.components.PdfQualitySlider
import io.github.gentuser.folio.ui.components.RawOcrDialog
import io.github.gentuser.folio.ui.components.UnsavedChangesDialog
import io.github.gentuser.folio.ui.components.labelRes
import io.github.gentuser.folio.ui.components.pluralStringResource
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.model.ScanCorner
import io.github.gentuser.folio.data.model.ScanGeometry
import io.github.gentuser.folio.domain.ImageProcessor
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Destinazione di uscita dall'editor (freccia / Finito / Ripeti
 *  acquisizione), ricordata mentre si salva dopo il dialog modifiche
 *  non salvate. */
private enum class ExitKind { BACK, FINISH, RETAKE }

@Composable
fun CropAndEnhanceScreen(
    documentId: Long,
    pageId: Long,
    onBack: () -> Unit,
    /** Ripeti acquisizione: scarta la pagina corrente e torna alla
     *  fotocamera (schermata precedente se ne c'e' una, altrimenti
     *  apre la fotocamera). Le pagine gia' accumulate restano. */
    onRetake: () -> Unit = {},
    onSaveAndAddAnother: (Long) -> Unit,
    viewModel: CropEnhanceViewModel,
    scanSessionViewModel: ScanSessionViewModel,
    /** Modalita' firma: UI semplificata (ritaglio + filtri essenziali + Salva firma). */
    isSignatureMode: Boolean = false,
    /** Modalita' firma: uscita diretta a Impostazioni (salva o annulla). */
    onSignatureDone: () -> Unit = {},
    // Torna alla Home: solo su "Finito" esplicito o tasto Indietro
    // dopo un salvataggio completato (mai in automatico).
    onFinished: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val workspaces by viewModel.workspaces.collectAsState()
    val ocrSuggestedFileName by viewModel.ocrSuggestedFileName.collectAsState()
    val pendingPages by scanSessionViewModel.pendingPages.collectAsState()
    var showSaveDialog by remember { mutableStateOf(false) }
    var showExtractSheet by remember { mutableStateOf(false) }
    var showRawOcr by remember { mutableStateOf(false) }
    // Al dialog di salvataggio: OCR della pagina per il nome suggerito.
    LaunchedEffect(showSaveDialog) {
        if (showSaveDialog) viewModel.suggestFileNameFromOcr()
    }
    var showTextDialog by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }
    var textColorDraft by remember { mutableStateOf(android.graphics.Color.BLACK) }
    // Conferma uscita con modifiche non salvate (freccia/tasto Indietro,
    // Finito o Ripeti acquisizione). "Salva" dal dialog avvia il
    // salvataggio normale e, a salvataggio riuscito, completa l'uscita
    // verso la destinazione richiesta (pendingExitAfterSave).
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var pendingExitKind by remember { mutableStateOf<ExitKind>(ExitKind.BACK) }
    var pendingExitAfterSave by remember { mutableStateOf<ExitKind?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    /** Uscita senza salvataggio verso [kind]: BACK torna alla schermata
     *  precedente (fotocamera con lo stato preservato, viewer o dettaglio,
     *  mai forzatamente Home); FINISH (pulsante "Finito") va a Home solo
     *  per i nuovi documenti, altrimenti alla schermata precedente;
     *  RETAKE scarta la pagina corrente e riapre la fotocamera.
     *  Le pagine gia' accumulate in ScanSessionViewModel restano. */
    fun doExit(kind: ExitKind) {
        when (kind) {
            ExitKind.RETAKE -> {
                if (isSignatureMode) {
                    viewModel.cancelSignature()
                    onSignatureDone()
                } else {
                    onRetake()
                }
            }
            ExitKind.BACK -> {
                if (isSignatureMode) {
                    viewModel.cancelSignature()
                    onSignatureDone()
                } else {
                    onBack()
                }
            }
            ExitKind.FINISH -> when {
                isSignatureMode -> {
                    viewModel.cancelSignature()
                    onSignatureDone()
                }
                viewModel.isEditingExistingPage || viewModel.isAddingPageToDocument -> onBack()
                else -> onFinished()
            }
        }
    }

    /** Freccia / tasto Indietro / Finito / Ripeti acquisizione: chiede
     *  conferma ("Salvare le modifiche?") se ci sono modifiche non
     *  salvate oppure se la pagina non e' mai stata salvata in questa
     *  sessione (l'uscita la scarterebbe); altrimenti esce subito
     *  verso [kind]. */
    fun requestExit(kind: ExitKind) {
        if (uiState.isSaving || showSaveDialog || showTextDialog) return
        if (viewModel.hasUnsavedChanges.value || !viewModel.hasSavedOnce.value) {
            pendingExitKind = kind
            showUnsavedDialog = true
        } else {
            doExit(kind)
        }
    }

    /** "Salva" dal dialog modifiche non salvate: salvataggio normale
     *  (dialog PDF per i nuovi documenti, save() diretto altrimenti),
     *  uscita completata dagli eventi PdfSaved/LegacySaved. */
    fun onUnsavedSave() {
        showUnsavedDialog = false
        when {
            isSignatureMode -> viewModel.saveSignature()
            viewModel.isEditingExistingPage || viewModel.isAddingPageToDocument -> {
                pendingExitAfterSave = pendingExitKind
                viewModel.save(addAnotherPage = false)
            }
            else -> {
                pendingExitAfterSave = pendingExitKind
                showSaveDialog = true
            }
        }
    }

    // Indietro (sistema o freccia) passa sempre per requestExit(BACK):
    // con modifiche non salvate mostra il dialog, altrimenti torna
    // alla schermata precedente (mai forzatamente Home).
    BackHandler(enabled = !uiState.isSaving) { requestExit(ExitKind.BACK) }
    val eventContext = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun extractedFieldLabel(type: ExtractedFieldType): String =
        eventContext.getString(type.labelRes())

    fun copyExtractedField(field: ExtractedField) {
        val clipboard = eventContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager
        clipboard?.setPrimaryClip(
            android.content.ClipData.newPlainText(field.value, field.value)
        )
        scope.launch {
            snackbarHostState.showSnackbar(
                eventContext.getString(
                    R.string.ocr_field_copied, extractedFieldLabel(field.type)
                )
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is CropEvent.PageAdded -> {
                    // Snackbar in sotto-routina: showSnackbar sospende
                    // finche' il messaggio sparisce (~4 s) e blocca la
                    // navigazione verso la fotocamera. L'utente deve
                    // vedere la fotocamera subito dopo "Altra pagina".
                    launch {
                        snackbarHostState.showSnackbar(
                            eventContext.getString(R.string.page_added, event.count)
                        )
                    }
                    onSaveAndAddAnother(documentId)
                }
                is CropEvent.PdfSaved -> {
                    launch { snackbarHostState.showSnackbar(event.message) }
                    pendingExitAfterSave?.let { kind ->
                        pendingExitAfterSave = null
                        doExit(kind)
                    }
                }
                is CropEvent.LegacySaved -> {
                    if (event.addAnotherPage) {
                        pendingExitAfterSave = null
                        onSaveAndAddAnother(event.documentId)
                    } else {
                        launch {
                            snackbarHostState.showSnackbar(
                                eventContext.getString(R.string.document_saved)
                            )
                        }
                        pendingExitAfterSave?.let { kind ->
                            pendingExitAfterSave = null
                            doExit(kind)
                        }
                    }
                }
                is CropEvent.SheetNotDetected -> {
                    snackbarHostState.showSnackbar(eventContext.getString(R.string.sheet_not_detected))
                }
                is CropEvent.SignatureMissing -> {
                    snackbarHostState.showSnackbar(eventContext.getString(R.string.signature_missing))
                }
                is CropEvent.SignatureSaved -> {
                    // Firma sovrascritta in signature.png: si torna a
                    // Impostazioni, che mostra la conferma.
                    onSignatureDone()
                }
                is CropEvent.OcrCopied -> {
                    snackbarHostState.showSnackbar(eventContext.getString(R.string.ocr_copied))
                }
                is CropEvent.OcrNoText -> {
                    snackbarHostState.showSnackbar(eventContext.getString(R.string.ocr_no_text))
                }
                is CropEvent.OcrFieldsReady -> {
                    showExtractSheet = true
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (isSignatureMode) R.string.edit_signature
                            else R.string.crop_and_filters
                        )
                    )
                },
                navigationIcon = {
                    // Freccia: torna alla schermata precedente (con
                    // conferma se ci sono modifiche non salvate).
                    IconButton(onClick = { requestExit(ExitKind.BACK) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // Finito sempre visibile (appena importata la foto):
                    // finche' non c'e' un salvataggio (o ci sono modifiche)
                    // chiede conferma, altrimenti esce subito; l'uscita e'
                    // sempre gestita da requestExit(FINISH).
                    if (!isSignatureMode) {
                        Button(onClick = { requestExit(ExitKind.FINISH) }) { Text(stringResource(R.string.finished)) }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (uiState.isSaving) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (uiState.errorMessage != null) {
                Text(
                    uiState.errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            // --- Editor: Canvas con vertici trascinabili + lente ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            ) {
                CropEditor(
                    // Schermata unica: sorgente preview con filtro+regolazioni
                    // applicati in tempo reale, maniglie di ritaglio sempre
                    // visibili e trascinabili sopra di essa. Il warp avviene
                    // solo al salvataggio. Padding interno: cerchi e maniglie
                    // laterali non vengono mai tagliati dal bordo del Box.
                    bitmap = uiState.previewBitmap ?: uiState.sourceBitmap,
                    corners = uiState.corners,
                    showHandles = true,
                    checkerboard = isSignatureMode,
                    cropMode = uiState.cropMode,
                    onCornersChanged = viewModel::onCornersChanged,
                    modifier = Modifier.fillMaxSize().padding(12.dp)
                )
                // Firma/testo: overlay modificabili sopra l'anteprima,
                // in coordinate della pagina warpata (proiettate sul quad).
                // In modalita' firma non hanno senso: si sta editando la
                // firma stessa.
                if (!isSignatureMode) PageOverlays(
                    bitmap = uiState.previewBitmap ?: uiState.sourceBitmap,
                    corners = uiState.corners,
                    signatureBitmap = uiState.signatureBitmap,
                    signatureOverlay = uiState.signatureOverlay,
                    signatureEditing = uiState.signatureEditing,
                    textOverlay = uiState.textOverlay,
                    textEditing = uiState.textEditing,
                    onSignatureTransform = viewModel::updateSignatureTransform,
                    onTextTransform = viewModel::updateTextTransform,
                    modifier = Modifier.fillMaxSize().padding(12.dp)
                )
                // Prospettiva: miniatura della pagina gia' rettificata,
                // aggiornata al rilascio del drag (mai durante). Nessun
                // pointerInput: i tocchi passano all'editor sottostante.
                uiState.perspectivePreview?.let { rectified ->
                    // Nel margine destro (fuori dal rettangolo immagine in
                    // verticale) per non coprire i manichi degli angoli.
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(start = 8.dp, end = 8.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Dimensione fissa: con aspectRatio da solo, un quad
                        // stretto/allungato faceva crescere l'inset in altezza
                        // fin sopra l'immagine principale. Fit dentro il riquadro.
                        Image(
                            bitmap = rectified.asImageBitmap(),
                            contentDescription = stringResource(R.string.perspective_preview),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .width(96.dp)
                                .height(140.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surface)
                        )
                        Text(
                            stringResource(R.string.perspective_preview),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Modalita' di trascinamento: Ritaglio (predefinito, rettangolo
            // assiale) o Prospettiva (4 angoli liberi del poligono, per
            // fogli fotografati non in parallelo al piano). Visibile in
            // tutte le viste di modifica pagina / acquisizione (import,
            // fotocamera, aggiunta pagina, modifica pagina esistente);
            // esclusa dalla firma, dove la cornice resta rettangolare.
            if (!isSignatureMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = uiState.cropMode == CropMode.RECT,
                        onClick = { viewModel.setCropMode(CropMode.RECT) },
                        label = { Text(stringResource(R.string.crop_mode_rect)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = uiState.cropMode == CropMode.PERSPECTIVE,
                        onClick = { viewModel.setCropMode(CropMode.PERSPECTIVE) },
                        label = { Text(stringResource(R.string.crop_mode_perspective)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // --- Controlli unificati: filtri sempre visibili, poi
            // Rileva foglio/Ripristina, Formato e regolazioni. Altezza
            // limitata e scrollabile, cosi' l'anteprima (weight 1f sopra)
            // resta grande e non viene mai schiacciata dagli slider. ---
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 176.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Text(stringResource(R.string.filter), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Modalita' firma: solo i filtri essenziali per rendere
                    // il tratto nitido prima della rimozione dello sfondo.
                    val filters = if (isSignatureMode) {
                        listOf(
                            PageFilter.ORIGINAL,
                            PageFilter.BLACK_AND_WHITE,
                            PageFilter.GRAYSCALE
                        )
                    } else {
                        PageFilter.values().toList()
                    }
                    filters.forEach { filter ->
                        FilterChip(
                            selected = uiState.filter == filter,
                            onClick = { viewModel.onFilterChanged(filter) },
                            label = { Text(stringResource(filter.labelRes())) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isSignatureMode) {
                        Button(
                            onClick = { viewModel.adjustProportions() },
                            enabled = !uiState.isDetecting && !uiState.isSaving && uiState.sourceBitmap != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (uiState.isDetecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.DocumentScanner,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(stringResource(R.string.detect_sheet))
                        }
                    }
                    OutlinedButton(
                        onClick = { viewModel.resetCorners() },
                        enabled = !uiState.isDetecting && !uiState.isSaving && uiState.sourceBitmap != null,
                        modifier = if (isSignatureMode) Modifier.weight(1f) else Modifier
                    ) { Text(stringResource(R.string.reset)) }
                }
                if (!isSignatureMode) {
                    Spacer(Modifier.height(12.dp))
                    // Riga 1: trigger filigrana evidenziato (pulsante
                    // primario quando attiva, tono secondario altrimenti)
                    // a sinistra e Copia testo (OCR) alla sua destra.
                    // Il campo testo della filigrana segue subito sotto,
                    // senza spingere fuori dalla vista la riga azioni.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val watermarkButtonModifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                        if (uiState.watermarkEnabled) {
                            Button(
                                onClick = { viewModel.onWatermarkEnabledChanged(false) },
                                modifier = watermarkButtonModifier,
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.WaterDrop,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.watermark),
                                    maxLines = 1, softWrap = false
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { viewModel.onWatermarkEnabledChanged(true) },
                                modifier = watermarkButtonModifier,
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.WaterDrop,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.watermark),
                                    maxLines = 1, softWrap = false
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.copyRecognizedText() },
                            enabled = !uiState.isOcrRunning && !uiState.isSaving && uiState.sourceBitmap != null,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            if (uiState.isOcrRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp), strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                stringResource(R.string.copy_text_ocr),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    if (uiState.watermarkEnabled) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = uiState.watermarkText.ifBlank {
                                stringResource(
                                    R.string.watermark_default,
                                    java.time.LocalDate.now()
                                        .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                                )
                            },
                            onValueChange = viewModel::onWatermarkTextChanged,
                            label = { Text(stringResource(R.string.watermark_text)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Riga 2: Estrai dati OCR (stessa ModalBottomSheet
                    // del visualizzatore) e Ripeti acquisizione.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.extractOcrFields() },
                            enabled = !uiState.isOcrRunning && !uiState.isSaving && uiState.sourceBitmap != null,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(
                                Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.ocr_extract_fields),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        OutlinedButton(
                            onClick = { requestExit(ExitKind.RETAKE) },
                            enabled = !uiState.isSaving && uiState.sourceBitmap != null,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(
                                Icons.Filled.PhotoCamera,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.retake_capture),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                if (isSignatureMode) {
                    // Regolazioni rapidi firma: anteprima in tempo reale
                    // (filtro + regolazioni sulla sorgente preview), poi
                    // applicati alla bitmap finale al salvataggio.
                    Spacer(Modifier.height(12.dp))
                    AdjustmentSlider(
                        label = stringResource(R.string.brightness),
                        value = uiState.brightness,
                        range = -100f..100f,
                        onValueChange = viewModel::onBrightnessChanged
                    )
                    AdjustmentSlider(
                        label = stringResource(R.string.contrast),
                        value = uiState.contrast,
                        range = 0.5f..2.5f,
                        onValueChange = viewModel::onContrastChanged
                    )
                    AdjustmentSlider(
                        label = stringResource(R.string.transparency_threshold),
                        value = uiState.signatureThreshold,
                        range = 0f..255f,
                        onValueChange = viewModel::onSignatureThresholdChanged
                    )
                    AdjustmentSlider(
                        label = stringResource(R.string.stroke_smoothing),
                        value = uiState.signatureSharpness,
                        range = 0f..100f,
                        onValueChange = viewModel::onSignatureSharpnessChanged
                    )
                }
                if (!isSignatureMode) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.format), style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PageFormat.values().forEach { format ->
                            FilterChip(
                                selected = uiState.format == format,
                                onClick = { viewModel.onFormatChanged(format) },
                                label = { Text(stringResource(format.labelRes())) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    // Effetto esplicito della scelta sul PDF finale: il warp
                    // a piena risoluzione e la pagina PdfExporter usano lo
                    // stesso formato e i vertici adattati all'aspetto.
                    Text(
                        formatEffectLabel(uiState.format),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (!isSignatureMode) {
                // Firma e testo: un solo blocco di testo per pagina; in
                // modifica il pulsante diventa "Conferma" (+ cestino).
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            when {
                                uiState.signatureEditing -> viewModel.confirmSignature()
                                uiState.signatureOverlay != null -> viewModel.startSignatureEditing()
                                else -> viewModel.addSignature()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            stringResource(
                                when {
                                    uiState.signatureEditing -> R.string.confirm_signature
                                    uiState.signatureOverlay != null -> R.string.edit_signature
                                    else -> R.string.add_signature
                                }
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (uiState.signatureEditing) {
                        IconButton(onClick = viewModel::removeSignature) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete_signature))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            when {
                                uiState.textEditing -> viewModel.confirmText()
                                uiState.textOverlay != null -> {
                                    val existing = uiState.textOverlay!!
                                    textDraft = existing.text
                                    textColorDraft = existing.color
                                    showTextDialog = true
                                }
                                else -> {
                                    textDraft = ""
                                    textColorDraft = android.graphics.Color.BLACK
                                    showTextDialog = true
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            stringResource(
                                when {
                                    uiState.textEditing -> R.string.confirm_text
                                    uiState.textOverlay != null -> R.string.edit_text
                                    else -> R.string.add_text
                                }
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (uiState.textEditing) {
                        IconButton(onClick = viewModel::removeText) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete_text))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(R.string.apply_to_all_pages),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = uiState.applyToAll,
                                enabled = documentId != -1L && !viewModel.isEditingExistingPage,
                                onCheckedChange = viewModel::onApplyToAllChanged
                            )
                        }
                        AdjustmentSlider(
                            label = stringResource(R.string.brightness),
                            value = uiState.brightness,
                            range = -100f..100f,
                            onValueChange = viewModel::onBrightnessChanged
                        )
                        AdjustmentSlider(
                            label = stringResource(R.string.contrast),
                            value = uiState.contrast,
                            range = 0.5f..2.0f,
                            onValueChange = viewModel::onContrastChanged
                        )
                        AdjustmentSlider(
                            label = stringResource(R.string.exposure),
                            value = uiState.exposure,
                            range = -100f..100f,
                            onValueChange = viewModel::onExposureChanged
                        )
                        OutlinedButton(
                            onClick = viewModel::resetAdjustments,
                            modifier = Modifier.align(Alignment.End)
                        ) { Text(stringResource(R.string.reset)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.crop_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                }
            }

            // Riga discreta (non un banner): le pagine accumulate restano
            // visibili senza rubare spazio verticale all'anteprima.
            if (pendingPages.isNotEmpty()) {
                Text(
                    stringResource(R.string.pending_included, pluralStringResource(R.plurals.pages_count, pendingPages.size, pendingPages.size)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (isSignatureMode) {
                // Modalita' firma: Annulla (scarta lo scatto, torna a
                // Impostazioni) e Salva (warp + filtro + regolazioni +
                // PNG trasparente) simmetrici, stessa altezza.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.cancelSignature()
                            onSignatureDone()
                        },
                        enabled = !uiState.isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text(
                            stringResource(R.string.cancel),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Button(
                        onClick = { viewModel.saveSignature() },
                        enabled = !uiState.isSaving && uiState.previewBitmap != null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.save),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            } else if (viewModel.isEditingExistingPage) {
            // "Modifica pagina": Salva aggiorna la pagina del documento
            // (save() con pageId esistente), niente dialog PDF e niente
            // "+ Altra pagina".
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { viewModel.save(false) },
                    enabled = !uiState.isSaving && uiState.previewBitmap != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.save),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    // Aggiunta a un documento esistente: salva la pagina
                    // subito nel documento e torna alla fotocamera
                    // (isAddingPage), senza accumulare pagine in pending
                    // ne' mostrare il dialog di nuovo documento.
                    onClick = {
                        if (viewModel.isAddingPageToDocument) {
                            viewModel.save(addAnotherPage = true)
                        } else {
                            viewModel.savePagePlus()
                        }
                    },
                    enabled = !uiState.isSaving && uiState.previewBitmap != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.add_page),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Button(
                    // Aggiunta a un documento esistente: Salva appende
                    // la pagina al documento (save(false)), senza dialog
                    // di nome PDF / area di lavoro / tag.
                    onClick = {
                        if (viewModel.isAddingPageToDocument) {
                            viewModel.save(addAnotherPage = false)
                        } else {
                            showSaveDialog = true
                        }
                    },
                    enabled = !uiState.isSaving && uiState.previewBitmap != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.save))
                    }
                }
            }
            }
        }
    }

    if (showTextDialog) {
        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            title = {
                Text(
                    stringResource(
                        if (uiState.textOverlay != null) R.string.edit_text else R.string.add_text
                    )
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = textDraft,
                        onValueChange = { textDraft = it },
                        label = { Text(stringResource(R.string.text_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = textColorDraft == android.graphics.Color.BLACK,
                            onClick = { textColorDraft = android.graphics.Color.BLACK },
                            label = { Text(stringResource(R.string.black)) }
                        )
                        FilterChip(
                            selected = textColorDraft == android.graphics.Color.parseColor("#1B2A6B"),
                            onClick = { textColorDraft = android.graphics.Color.parseColor("#1B2A6B") },
                            label = { Text(stringResource(R.string.dark_blue)) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showTextDialog = false
                    viewModel.setTextOverlay(textDraft, textColorDraft)
                }) { Text(stringResource(R.string.insert)) }
            },
            dismissButton = {
                TextButton(onClick = { showTextDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showUnsavedDialog) {
        // Tre azioni: "Annulla uscita" resta in modifica, "Scarta" esce
        // senza salvare, "Salva" salva e completa l'uscita.
        UnsavedChangesDialog(
            onDismiss = { showUnsavedDialog = false },
            onSave = { onUnsavedSave() },
            onDiscard = {
                showUnsavedDialog = false
                doExit(pendingExitKind)
            }
        )
    }

    if (showExtractSheet) {
        ExtractedFieldsSheet(
            fields = uiState.ocrExtractedFields,
            onDismiss = { showExtractSheet = false },
            onCopyField = { copyExtractedField(it) },
            onShowRawText = {
                showExtractSheet = false
                showRawOcr = true
            },
            fieldLabel = ::extractedFieldLabel
        )
    }

    if (showRawOcr) {
        RawOcrDialog(
            text = uiState.ocrExtractedText,
            fields = uiState.ocrExtractedFields,
            onDismiss = { showRawOcr = false },
            onCopyFullText = {
                showRawOcr = false
                val clipboard = eventContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                clipboard?.setPrimaryClip(
                    android.content.ClipData.newPlainText(
                        eventContext.getString(R.string.copy_text_ocr),
                        uiState.ocrExtractedText
                    )
                )
                scope.launch {
                    snackbarHostState.showSnackbar(eventContext.getString(R.string.ocr_copied))
                }
            }
        )
    }

    if (showSaveDialog) {
        SavePdfDialog(
            pendingPageCount = pendingPages.size,
            workspaces = workspaces,
            ocrSuggestedFileName = ocrSuggestedFileName,
            onDismiss = { showSaveDialog = false },
            onConfirm = { fileName, destination, uri, workspace, tags, quality, password ->
                showSaveDialog = false
                viewModel.savePdf(fileName, destination, uri, workspace, tags, quality, password)
            }
        )
    }
}

/**
 * Nome PDF sicuro: mai vuoto, mai solo l'estensione (es. ".pdf"), sempre
 * con estensione `.pdf`. Va bene anche per "m.pdf" (primo carattere
 * battuto su un nome pre-selezionato): resta un nome valido, ma un
 * campo svuotato ricade sul nome predefinito invece di salvare ".pdf".
 */
internal fun sanitizedPdfFileName(raw: String, defaultName: String): String {
    val trimmed = raw.trim().trimEnd('.', ' ')
    if (trimmed.isBlank()) return defaultName
    val base = if (trimmed.endsWith(".pdf", ignoreCase = true)) {
        trimmed.dropLast(4).trim()
    } else {
        trimmed
    }
    if (base.isBlank()) return defaultName
    return if (trimmed.endsWith(".pdf", ignoreCase = true)) trimmed else "$trimmed.pdf"
}

/**
 * Popup di salvataggio PDF: nome file precompilato (`folio-YYYY-MM-DD.pdf`)
 * con la parte prima di `.pdf` gia' selezionata, e scelta della
 * destinazione (Archivio App / cartella via Storage Access Framework).
 * Niente auto-focus: l'apertura della tastiera non deve spostare i
 * pulsanti Annulla/Salva dietro la tastiera (prima un tocco sulle loro
 * coordinate pre-tastiera finiva sui tasti e sostituiva il nome).
 */
@Composable
fun SavePdfDialog(
    pendingPageCount: Int,
    workspaces: List<String>,
    ocrSuggestedFileName: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (
        fileName: String,
        destination: SaveDestination,
        outputUri: Uri?,
        workspace: String,
        tags: List<String>,
        quality: PdfQuality,
        password: String?
    ) -> Unit
) {
    val defaultName = "folio-${LocalDate.now()}.pdf"
    var fileName by remember {
        mutableStateOf(
            TextFieldValue(
                text = defaultName,
                selection = TextRange(0, (defaultName.length - 4).coerceAtLeast(0))
            )
        )
    }
    // Suggerimento OCR: applicato solo finche' l'utente non ha toccato
    // il campo (altrimenti si sovrascriverebbe la sua scelta).
    var fileNameEdited by remember { mutableStateOf(false) }
    var suggestionApplied by remember { mutableStateOf(false) }
    LaunchedEffect(ocrSuggestedFileName) {
        val suggested = ocrSuggestedFileName
        if (suggested != null && !fileNameEdited && fileName.text == defaultName) {
            fileName = TextFieldValue(
                text = suggested,
                selection = TextRange(0, (suggested.length - 4).coerceAtLeast(0))
            )
            suggestionApplied = true
        }
    }
    var destination by remember { mutableStateOf(SaveDestination.APP_ARCHIVE) }
    var quality by remember { mutableStateOf(PdfQuality.MEDIUM) }
    var selectedWorkspace by remember { mutableStateOf("Generale") }
    var localWorkspaces by remember(workspaces) { mutableStateOf(workspaces) }
    var showNewWorkspace by remember { mutableStateOf(false) }
    var newWorkspaceName by remember { mutableStateOf("") }
    var selectedTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var customTag by remember { mutableStateOf("") }
    // Stato da riprendere quando il launcher SAF torna con l'Uri scelto.
    var pendingSafName by remember { mutableStateOf<String?>(null) }
    var pendingSafWorkspace by remember { mutableStateOf("Generale") }
    var pendingSafTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingSafQuality by remember { mutableStateOf(PdfQuality.MEDIUM) }
    var pendingSafPassword by remember { mutableStateOf<String?>(null) }
    var protectWithPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val name = pendingSafName
        pendingSafName = null
        if (uri != null && name != null) {
            onConfirm(name, SaveDestination.SAF, uri, pendingSafWorkspace, pendingSafTags, pendingSafQuality, pendingSafPassword)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_pdf)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    pluralStringResource(R.plurals.export_pages, pendingPageCount + 1, pendingPageCount + 1),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it; fileNameEdited = true },
                    label = { Text(stringResource(R.string.file_name)) },
                    supportingText = {
                        if (suggestionApplied) {
                            Text(stringResource(R.string.ocr_suggestion))
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    )
                )
                Text(stringResource(R.string.quality), style = MaterialTheme.typography.labelLarge)
                // Slider a 5 tacche + stima totale su tutte le pagine
                // (pending + pagina corrente).
                PdfQualitySlider(
                    quality = quality,
                    onQualityChange = { quality = it },
                    pageCount = pendingPageCount + 1
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = protectWithPassword,
                        onCheckedChange = { protectWithPassword = it }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.protect_with_password), style = MaterialTheme.typography.bodyMedium)
                }
                if (protectWithPassword) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.pdf_password)) },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(stringResource(R.string.workspace), style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    localWorkspaces.forEach { workspace ->
                        FilterChip(
                            selected = selectedWorkspace == workspace,
                            onClick = { selectedWorkspace = workspace },
                            label = { Text(io.github.gentuser.folio.ui.components.workspaceDisplayName(workspace)) }
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = { showNewWorkspace = true },
                        label = { Text(stringResource(R.string.add_new)) }
                    )
                }
                Text(stringResource(R.string.tags), style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    io.github.gentuser.folio.ui.components.suggestedTagRes.forEach { resId ->
                        val tag = stringResource(resId)
                        FilterChip(
                            selected = selectedTags.any { it.equals(tag, ignoreCase = true) },
                            onClick = {
                                selectedTags = if (selectedTags.any { it.equals(tag, ignoreCase = true) }) {
                                    selectedTags.filterNot { it.equals(tag, ignoreCase = true) }
                                } else {
                                    selectedTags + tag
                                }
                            },
                            label = { Text(tag) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customTag,
                        onValueChange = { customTag = it },
                        label = { Text(stringResource(R.string.new_tag)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onDone = {
                                val tag = customTag.trim()
                                if (tag.isNotEmpty() && selectedTags.none { it.equals(tag, ignoreCase = true) }) {
                                    selectedTags = selectedTags + tag
                                }
                                customTag = ""
                            }
                        )
                    )
                    TextButton(onClick = {
                        val tag = customTag.trim()
                        if (tag.isNotEmpty() && selectedTags.none { it.equals(tag, ignoreCase = true) }) {
                            selectedTags = selectedTags + tag
                        }
                        customTag = ""
                    }) { Text(stringResource(R.string.add)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = destination == SaveDestination.APP_ARCHIVE,
                        onClick = { destination = SaveDestination.APP_ARCHIVE }
                    )
                    Text(stringResource(R.string.archive_app), style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = destination == SaveDestination.SAF,
                        onClick = { destination = SaveDestination.SAF }
                    )
                    Text(
                        stringResource(R.string.choose_download),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val name = sanitizedPdfFileName(fileName.text, defaultName)
                val effectivePassword = if (protectWithPassword) password.trim().takeIf { it.isNotEmpty() } else null
                if (destination == SaveDestination.SAF) {
                    pendingSafName = name
                    pendingSafWorkspace = selectedWorkspace
                    pendingSafTags = selectedTags
                    pendingSafQuality = quality
                    pendingSafPassword = effectivePassword
                    createDocumentLauncher.launch(name)
                } else {
                    onConfirm(name, SaveDestination.APP_ARCHIVE, null, selectedWorkspace, selectedTags, quality, effectivePassword)
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )

    if (showNewWorkspace) {
        AlertDialog(
            onDismissRequest = { showNewWorkspace = false },
            title = { Text(stringResource(R.string.new_workspace)) },
            text = {
                OutlinedTextField(
                    value = newWorkspaceName,
                    onValueChange = { newWorkspaceName = it },
                    label = { Text(stringResource(R.string.workspace_name)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newWorkspaceName.trim()
                    if (name.isNotEmpty() && localWorkspaces.none { it.equals(name, ignoreCase = true) }) {
                        localWorkspaces = localWorkspaces + name
                        selectedWorkspace = name
                    } else if (name.isNotEmpty()) {
                        selectedWorkspace = localWorkspaces.first { it.equals(name, ignoreCase = true) }
                    }
                    newWorkspaceName = ""
                    showNewWorkspace = false
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = {
                TextButton(onClick = { showNewWorkspace = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun AdjustmentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                valueText(value, range),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun valueText(value: Float, range: ClosedFloatingPointRange<Float>): String =
    // Percentuale solo per scale di rapporto (es. contrasto 0.5..2.5):
    // soglia (0..255) e smoothing (0..100) mostrano il valore intero.
    if (range.start < 0f || range.endInclusive > 3f) "${value.toInt()}" else "${(value * 100).toInt()}%"

/**
 * Effetto esplicito della scelta Formato: riguarda SOLO il PDF finale,
 * mai i bordi di ritaglio (che restano liberi e sotto controllo utente).
 */
@Composable
private fun formatEffectLabel(format: PageFormat): String = when (format) {
    PageFormat.A4_PORTRAIT ->
        stringResource(R.string.format_effect_a4_portrait)
    PageFormat.A4_LANDSCAPE ->
        stringResource(R.string.format_effect_a4_landscape)
    PageFormat.LETTER ->
        stringResource(R.string.format_effect_letter)
    PageFormat.AUTO ->
        stringResource(R.string.format_effect_auto)
    PageFormat.FREE ->
        stringResource(R.string.format_effect_free)
    PageFormat.RECEIPT ->
        stringResource(R.string.format_effect_receipt)
}

/**
 * Overlay firma/testo sopra l'anteprima: proietta le coordinate
 * della pagina warpata sul quad di ritaglio (interpolazione
 * bilineare, [ScanGeometry.quadPoint]). In modifica, un solo gesto
 * `detectTransformGestures` sposta (drag), ridimensiona (pinch) e
 * ruota (2 dita); fuori modifica non intercetta i tocchi, cosi' il
 * ritaglio resta trascinabile. Il bordo tratteggiato blu marca lo
 * stato di modifica.
 */
@Composable
private fun PageOverlays(
    bitmap: Bitmap?,
    corners: List<ScanCorner>,
    signatureBitmap: Bitmap?,
    signatureOverlay: io.github.gentuser.folio.data.model.SignatureOverlay?,
    signatureEditing: Boolean,
    textOverlay: io.github.gentuser.folio.data.model.TextOverlay?,
    textEditing: Boolean,
    onSignatureTransform: (io.github.gentuser.folio.data.model.OverlayTransform) -> Unit,
    onTextTransform: (io.github.gentuser.folio.data.model.OverlayTransform) -> Unit,
    modifier: Modifier = Modifier
) {
    if (bitmap == null || (signatureOverlay == null && textOverlay == null)) return
    val density = LocalDensity.current
    val sigOverlayState = androidx.compose.runtime.rememberUpdatedState(signatureOverlay)
    val sigEditingState = androidx.compose.runtime.rememberUpdatedState(signatureEditing)
    val textOverlayState = androidx.compose.runtime.rememberUpdatedState(textOverlay)
    val textEditingState = androidx.compose.runtime.rememberUpdatedState(textEditing)
    val sigCallback = androidx.compose.runtime.rememberUpdatedState(onSignatureTransform)
    val textCallback = androidx.compose.runtime.rememberUpdatedState(onTextTransform)
    val primaryColor = MaterialTheme.colorScheme.primary

    BoxWithConstraints(modifier) {
        val contentRect = remember(bitmap.width, bitmap.height, maxWidth, maxHeight, density) {
            val containerWpx = with(density) { maxWidth.toPx() }
            val containerHpx = with(density) { maxHeight.toPx() }
            ScanGeometry.fitRect(
                containerWidth = containerWpx,
                containerHeight = containerHpx,
                imageWidth = bitmap.width.toFloat(),
                imageHeight = bitmap.height.toFloat()
            )
        }
        val offsetPx = Offset(contentRect.left, contentRect.top)
        fun displayPoint(u: Float, v: Float): Offset {
            val p = ScanGeometry.quadPoint(corners, u, v)
            return Offset(
                offsetPx.x + p.x * contentRect.width,
                offsetPx.y + p.y * contentRect.height
            )
        }
        val ordered = ScanCorner.ordered(corners)
        fun pointPx(c: ScanCorner) = Offset(
            offsetPx.x + c.x * contentRect.width,
            offsetPx.y + c.y * contentRect.height
        )
        fun dist(a: Offset, b: Offset): Float = hypot(a.x - b.x, a.y - b.y)
        val avgPageWidth = (dist(pointPx(ordered[0]), pointPx(ordered[1])) +
            dist(pointPx(ordered[3]), pointPx(ordered[2]))) / 2f
        val avgPageHeight = (dist(pointPx(ordered[0]), pointPx(ordered[3])) +
            dist(pointPx(ordered[1]), pointPx(ordered[2]))) / 2f
        val avgWidthState = androidx.compose.runtime.rememberUpdatedState(avgPageWidth)
        val avgHeightState = androidx.compose.runtime.rememberUpdatedState(avgPageHeight)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, rotation ->
                        val sig = sigOverlayState.value
                        if (sigEditingState.value && sig != null) {
                            var t = sig.transform
                            t = t.movedBy(pan.x / avgWidthState.value.coerceAtLeast(1f), pan.y / avgHeightState.value.coerceAtLeast(1f))
                            t = t.scaledBy(zoom, 0.05f, 1.0f)
                            t = t.rotatedBy(rotation)
                            sigCallback.value(t)
                        } else if (textEditingState.value) {
                            val text = textOverlayState.value ?: return@detectTransformGestures
                            var t = text.transform
                            t = t.movedBy(pan.x / avgWidthState.value.coerceAtLeast(1f), pan.y / avgHeightState.value.coerceAtLeast(1f))
                            t = t.scaledBy(zoom, 0.01f, 0.15f)
                            t = t.rotatedBy(rotation)
                            textCallback.value(t)
                        }
                    }
                }
        ) {
            if (signatureBitmap != null && signatureOverlay != null) {
                val t = signatureOverlay.transform
                val sigW = t.scale * avgPageWidth
                val sigH = sigW * signatureBitmap.height / signatureBitmap.width
                val center = displayPoint(t.centerX, t.centerY)
                // post* pre-moltiplica (M = op * M): ordine inverso per
                // ottenere T(centro) * R * S * T(-meta' sorgente).
                val matrix = android.graphics.Matrix().apply {
                    setTranslate(0f, 0f)
                    postTranslate(-signatureBitmap.width / 2f, -signatureBitmap.height / 2f)
                    postScale(sigW / signatureBitmap.width, sigH / signatureBitmap.height)
                    postRotate(t.rotationDegrees)
                    postTranslate(center.x, center.y)
                }
                drawContext.canvas.nativeCanvas.drawBitmap(
                    signatureBitmap, matrix,
                    android.graphics.Paint().apply { isFilterBitmap = true }
                )
                if (signatureEditing) {
                    drawContext.canvas.nativeCanvas.save()
                    drawContext.canvas.nativeCanvas.translate(center.x, center.y)
                    drawContext.canvas.nativeCanvas.rotate(t.rotationDegrees)
                    drawContext.canvas.nativeCanvas.drawRect(
                        android.graphics.RectF(-sigW / 2f, -sigH / 2f, sigW / 2f, sigH / 2f),
                        android.graphics.Paint().apply {
                            color = primaryColor.toArgb()
                            style = android.graphics.Paint.Style.STROKE
                            strokeWidth = 2f
                            pathEffect = android.graphics.DashPathEffect(
                                floatArrayOf(10f, 6f), 0f
                            )
                        }
                    )
                    drawContext.canvas.nativeCanvas.restore()
                }
            }
            if (textOverlay != null) {
                val t = textOverlay.transform
                val fontSize = t.scale * avgPageHeight
                val paint = android.graphics.Paint().apply {
                    color = textOverlay.color
                    textSize = fontSize
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    textAlign = android.graphics.Paint.Align.CENTER
                    isAntiAlias = true
                }
                val center = displayPoint(t.centerX, t.centerY)
                drawContext.canvas.nativeCanvas.save()
                drawContext.canvas.nativeCanvas.translate(center.x, center.y)
                drawContext.canvas.nativeCanvas.rotate(t.rotationDegrees)
                drawContext.canvas.nativeCanvas.drawText(textOverlay.text, 0f, fontSize * 0.35f, paint)
                if (textEditing) {
                    val w = paint.measureText(textOverlay.text)
                    drawContext.canvas.nativeCanvas.drawRect(
                        android.graphics.RectF(-w / 2f, -fontSize * 0.7f, w / 2f, fontSize * 0.7f),
                        android.graphics.Paint().apply {
                            color = primaryColor.toArgb()
                            style = android.graphics.Paint.Style.STROKE
                            strokeWidth = 2f
                            pathEffect = android.graphics.DashPathEffect(
                                floatArrayOf(10f, 6f), 0f
                            )
                        }
                    )
                }
                drawContext.canvas.nativeCanvas.restore()
            }
        }
    }
}

@Composable
private fun CropEditor(
    bitmap: Bitmap?,
    corners: List<ScanCorner>,
    showHandles: Boolean = true,
    /** Modalita' firma: scacchiera sotto la bitmap, trasparenza reale. */
    checkerboard: Boolean = false,
    /** Ritaglio: angoli in rettangolo + maniglie laterali. Prospettiva:
     *  solo i 4 angoli del poligono, liberi (warp al salvataggio). */
    cropMode: CropMode = CropMode.RECT,
    onCornersChanged: (List<ScanCorner>) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    // pointerInput e' registrato una sola volta: i vertici devono essere letti
    // da uno stato aggiornato, non dalla lambda catturata alla prima composizione.
    val cornersState = androidx.compose.runtime.rememberUpdatedState(corners)
    val cropModeState = androidx.compose.runtime.rememberUpdatedState(cropMode)
    var draggedIndex by remember { mutableIntStateOf(-1) }
    var draggedEdge by remember { mutableIntStateOf(-1) }
    var dragPosition by remember { mutableStateOf<Offset?>(null) }
    // Stato locale di drag: durante il trascinamento solo linee/maniglie
    // (overlay) si muovono; onCornersChanged parte solo al rilascio.
    var dragCorners by remember { mutableStateOf<List<ScanCorner>>(emptyList()) }
    val effectiveCorners =
        if (draggedIndex >= 0 || draggedEdge >= 0) dragCorners.ifEmpty { corners } else corners
    // Lati in ordine TL,TR,BR,BL: Top (TL->TR), Right (TR->BR),
    // Bottom (BL->BR), Left (TL->BL).
    val edgeEndpoints = listOf(0 to 1, 1 to 2, 3 to 2, 0 to 3)
    val containerSize = remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }

    BoxWithConstraints(modifier) {
        // Rettangolo reale (contentRect) occupato dalla bitmap nel Canvas:
        // ContentScale.Fit calcolato UNA volta in pixel (ScanGeometry.fitRect),
        // e usato per disegno, hit-test e conversione coordinate. Niente piu'
        // dimensioni totali del Canvas/Box, che ignorerebbero le bande vuote.
        val contentRect: ScanGeometry.ContentRect = remember(
            bitmap?.width, bitmap?.height, maxWidth, maxHeight, density
        ) {
            val containerWpx = with(density) { maxWidth.toPx() }
            val containerHpx = with(density) { maxHeight.toPx() }
            if (bitmap != null) {
                ScanGeometry.fitRect(
                    containerWidth = containerWpx,
                    containerHeight = containerHpx,
                    imageWidth = bitmap.width.toFloat(),
                    imageHeight = bitmap.height.toFloat()
                )
            } else {
                val width = containerWpx * 0.8f
                val height = containerHpx * 0.8f
                ScanGeometry.ContentRect(
                    left = (containerWpx - width) / 2f,
                    top = (containerHpx - height) / 2f,
                    width = width,
                    height = height,
                    scale = 0f
                )
            }
        }
        val offsetPx = Offset(contentRect.left, contentRect.top)
        val displaySizePx = Size(contentRect.width, contentRect.height)

        fun viewToNormalized(position: Offset): ScanCorner =
            ScanCorner(
                x = ((position.x - offsetPx.x) / contentRect.width).coerceIn(0f, 1f),
                y = ((position.y - offsetPx.y) / contentRect.height).coerceIn(0f, 1f)
            )

        fun nearestCorner(position: Offset): Int {
            val hitRadius = with(density) { 56.dp.toPx() }
            var best = -1
            var bestDist = hitRadius
            cornersState.value.forEachIndexed { index, corner ->
                val cx = offsetPx.x + corner.x * contentRect.width
                val cy = offsetPx.y + corner.y * contentRect.height
                val dist = hypot(cx - position.x, cy - position.y)
                if (dist < bestDist) {
                    bestDist = dist
                    best = index
                }
            }
            return best
        }

        /** Distanza dal punto al segmento a-b (coordinate di vista). */
        fun distanceToSegment(position: Offset, a: Offset, b: Offset): Float {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val lengthSq = dx * dx + dy * dy
            val t = if (lengthSq == 0f) 0f else
                ((position.x - a.x) * dx + (position.y - a.y) * dy) / lengthSq
            val clampedT = t.coerceIn(0f, 1f)
            return hypot(position.x - (a.x + clampedT * dx), position.y - (a.y + clampedT * dy))
        }

        /** Maniglia laterale piu' vicina al punto, o -1 se nessuna. */
        fun nearestEdge(position: Offset): Int {
            if (cornersState.value.size < 4) return -1
            val hitRadius = with(density) { 48.dp.toPx() }
            var best = -1
            var bestDist = hitRadius
            edgeEndpoints.forEachIndexed { edgeIndex, (aIndex, bIndex) ->
                val a = Offset(
                    offsetPx.x + cornersState.value[aIndex].x * contentRect.width,
                    offsetPx.y + cornersState.value[aIndex].y * contentRect.height
                )
                val b = Offset(
                    offsetPx.x + cornersState.value[bIndex].x * contentRect.width,
                    offsetPx.y + cornersState.value[bIndex].y * contentRect.height
                )
                val dist = distanceToSegment(position, a, b)
                if (dist < bestDist) {
                    bestDist = dist
                    best = edgeIndex
                }
            }
            return best
        }

        // Colori e rettangoli calcolati FUORI dal lambda Canvas: DrawScope
        // non puo' invocare @Composable come MaterialTheme.
        val primaryColor = MaterialTheme.colorScheme.primary
        val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
        val displayIntSize = IntSize(
            contentRect.width.roundToInt().coerceAtLeast(1),
            contentRect.height.roundToInt().coerceAtLeast(1)
        )
        val displayIntOffset = IntOffset(
            contentRect.left.roundToInt(),
            contentRect.top.roundToInt()
        )
        val displaySizeFloat = androidx.compose.ui.geometry.Size(
            displayIntSize.width.toFloat(), displayIntSize.height.toFloat()
        )

        val loadingText = stringResource(R.string.loading_image)
    Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bitmap, showHandles, cropMode) {
                    if (!showHandles) return@pointerInput // Tab Filtri: nessun drag.
                    detectDragGestures(
                        onDragStart = { offset ->
                            // Priorita' ai vertici; le maniglie laterali
                            // esistono solo in Ritaglio (in Prospettiva
                            // contano solo i 4 angoli del poligono).
                            draggedIndex = nearestCorner(offset)
                            draggedEdge = if (draggedIndex < 0 && cropModeState.value == CropMode.RECT) {
                                nearestEdge(offset)
                            } else {
                                -1
                            }
                            if (draggedIndex >= 0 || draggedEdge >= 0) {
                                dragCorners = cornersState.value
                                dragPosition = offset
                            } else {
                                dragPosition = null
                            }
                        },
                        onDrag = { change, dragAmount ->
                            if ((draggedIndex < 0 && draggedEdge < 0) || dragCorners.isEmpty()) {
                                return@detectDragGestures
                            }
                            change.consume()
                            val newPosition = (dragPosition ?: change.position) + dragAmount
                            dragPosition = newPosition
                            // Solo stato locale: nessuna prospettiva/filtro
                            // ricalcolata finche' il dito e' sullo schermo.
                            dragCorners = if (draggedIndex >= 0) {
                                if (cropModeState.value == CropMode.PERSPECTIVE) {
                                    ImageProcessor.moveCornerFree(
                                        dragCorners, draggedIndex, viewToNormalized(newPosition)
                                    )
                                } else {
                                    ImageProcessor.moveCorner(
                                        dragCorners, draggedIndex, viewToNormalized(newPosition)
                                    )
                                }
                            } else {
                                // Rigido: verticali solo x, orizzontali solo y.
                                ImageProcessor.moveEdge(
                                    dragCorners,
                                    draggedEdge,
                                    dragAmount.x / displaySizePx.width,
                                    dragAmount.y / displaySizePx.height
                                )
                            }
                        },
                        onDragEnd = {
                            // Commit: salva le coordinate e aggiorna l'anteprima
                            // solo ora, lasciando invariati i vertici non toccati.
                            val finalCorners = dragCorners
                            draggedIndex = -1
                            draggedEdge = -1
                            dragPosition = null
                            dragCorners = emptyList()
                            if (finalCorners.isNotEmpty() && finalCorners != cornersState.value) {
                                onCornersChanged(finalCorners)
                            }
                        },
                        onDragCancel = {
                            // Annulla: scarta il drag locale, anteprima invariata.
                            draggedIndex = -1
                            draggedEdge = -1
                            dragPosition = null
                            dragCorners = emptyList()
                        }
                    )
                }
        ) {
            containerSize.value = size
            if (bitmap != null) {
                if (checkerboard) {
                    // Scacchiera grigio chiaro/bianco sotto la bitmap: i
                    // pixel con alfa 0 della preview firma la lasciano
                    // trasparire, come negli editor grafici.
                    val cell = 24.dp.toPx()
                    val left = displayIntOffset.x.toFloat()
                    val top = displayIntOffset.y.toFloat()
                    var row = 0
                    var cy = top
                    while (cy < top + displaySizeFloat.height) {
                        var col = 0
                        var cx = left
                        while (cx < left + displaySizeFloat.width) {
                            drawRect(
                                color = if ((row + col) % 2 == 0) Color.White
                                else Color(0xFFE8E8E8),
                                topLeft = Offset(cx, cy),
                                size = Size(cell, cell)
                            )
                            cx += cell
                            col++
                        }
                        cy += cell
                        row++
                    }
                }
                drawImage(
                    image = bitmap.asImageBitmap(),
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(bitmap.width, bitmap.height),
                    dstOffset = displayIntOffset,
                    dstSize = displayIntSize,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High
                )
                val px = displayIntOffset.x.toFloat()
                val py = displayIntOffset.y.toFloat()
                val points = effectiveCorners.map {
                    androidx.compose.ui.geometry.Offset(
                        px + it.x * displaySizeFloat.width,
                        py + it.y * displaySizeFloat.height
                    )
                }
                if (checkerboard) {
                    // Modalita' firma: oscura tutto cio' che sta FUORI dal
                    // riquadro (tavolo, ombre attorno al foglio), cosi'
                    // l'attenzione resta sul ritaglio su scacchiera.
                    val dimPath = android.graphics.Path().apply {
                        addRect(
                            android.graphics.RectF(
                                px, py,
                                px + displaySizeFloat.width,
                                py + displaySizeFloat.height
                            ),
                            android.graphics.Path.Direction.CW
                        )
                        if (points.size >= 3) {
                            moveTo(points[0].x, points[0].y)
                            for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
                            close()
                        }
                        fillType = android.graphics.Path.FillType.EVEN_ODD
                    }
                    drawContext.canvas.nativeCanvas.drawPath(
                        dimPath,
                        android.graphics.Paint().apply {
                            color = Color.Black.copy(alpha = 0.65f).toArgb()
                            style = android.graphics.Paint.Style.FILL
                        }
                    )
                }
                val strokeColor = primaryColor
                val handleColor = Color.White
                if (!showHandles) {
                    // Tab Filtri: solo il foglio pulito, niente overlay.
                } else {
                for (i in points.indices) {
                    val next = points[(i + 1) % points.size]
                    drawLine(
                        color = strokeColor,
                        start = points[i],
                        end = next,
                        strokeWidth = 3f,
                        cap = StrokeCap.Round
                    )
                }
                // Maniglie laterali a pillola al centro di ogni lato
                // (solo in Ritaglio): in Prospettiva il poligono si
                // muove dai soli 4 angoli.
                if (cropMode == CropMode.RECT) edgeEndpoints.forEachIndexed { edgeIndex, (aIndex, bIndex) ->
                    val a = points[aIndex]
                    val b = points[bIndex]
                    val midpoint = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                    val angleDeg = Math.toDegrees(atan2(b.y - a.y, b.x - a.x).toDouble()).toFloat()
                    val isDragged = edgeIndex == draggedEdge
                    val handleWidth = if (isDragged) 40.dp.toPx() else 36.dp.toPx()
                    val handleHeight = if (isDragged) 10.dp.toPx() else 8.dp.toPx()
                    drawContext.canvas.nativeCanvas.save()
                    drawContext.canvas.nativeCanvas.translate(midpoint.x, midpoint.y)
                    drawContext.canvas.nativeCanvas.rotate(angleDeg, 0f, 0f)
                    val pillTopLeft = Offset(-handleWidth / 2f, -handleHeight / 2f)
                    val pillSize = Size(handleWidth, handleHeight)
                    val pillRadius = CornerRadius(handleHeight / 2f)
                    drawRoundRect(
                        color = if (isDragged) Color.White else strokeColor,
                        cornerRadius = pillRadius,
                        topLeft = pillTopLeft,
                        size = pillSize
                    )
                    drawRoundRect(
                        color = Color.White,
                        cornerRadius = pillRadius,
                        topLeft = pillTopLeft,
                        size = pillSize,
                        style = Stroke(width = 2f)
                    )
                    drawContext.canvas.nativeCanvas.restore()
                }
                points.forEachIndexed { index, point ->
                    if (index == draggedIndex) {
                        drawCircle(
                            color = strokeColor,
                            radius = 24.dp.toPx(),
                            center = point
                        )
                    }
                    drawCircle(
                        color = handleColor,
                        radius = 14.dp.toPx(),
                        center = point,
                        style = Stroke(width = 4f)
                    )
                    drawCircle(
                        color = strokeColor,
                        radius = 6.dp.toPx(),
                        center = point
                    )
                }
                } // showHandles
            } else {
                drawRoundRect(
                    color = surfaceVariantColor,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(16f),
                    size = displaySizeFloat,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        displayIntOffset.x.toFloat(),
                        displayIntOffset.y.toFloat()
                    )
                )
                drawContext.canvas.nativeCanvas.drawText(
                    loadingText,
                    displaySizeFloat.width / 2f,
                    displaySizeFloat.height / 2f,
                    android.graphics.Paint().apply {
                        color = android.graphics.Color.GRAY
                        textAlign = android.graphics.Paint.Align.CENTER
                        textSize = 36f
                    }
                )
            }
        }

        // Lente di ingrandimento sopra il dito durante il trascinamento.
        val currentDrag = dragPosition
        val magnifierNormalized: ScanCorner? = when {
            draggedIndex >= 0 -> effectiveCorners.getOrNull(draggedIndex)
            draggedEdge >= 0 && effectiveCorners.size >= 4 -> {
                val (aIndex, bIndex) = edgeEndpoints[draggedEdge]
                val a = effectiveCorners[aIndex]
                val b = effectiveCorners[bIndex]
                ScanCorner(x = (a.x + b.x) / 2f, y = (a.y + b.y) / 2f)
            }
            else -> null
        }
        if (showHandles && bitmap != null && magnifierNormalized != null && currentDrag != null) {
            Magnifier(
                bitmap = bitmap,
                normalizedX = magnifierNormalized.x,
                normalizedY = magnifierNormalized.y,
                fingerPosition = currentDrag,
                containerSizePx = containerSize.value,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }
    }
}

@Composable
private fun Magnifier(
    bitmap: Bitmap,
    normalizedX: Float,
    normalizedY: Float,
    fingerPosition: Offset,
    containerSizePx: androidx.compose.ui.geometry.Size,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val sizeDp = 144.dp
    val sizePx = with(density) { sizeDp.toPx() }
    val half = sizePx / 2f
    // Sopra il dito, ma mai fuori dallo schermo.
    val leftPx = (fingerPosition.x - half).coerceIn(8f, (containerSizePx.width - sizePx - 8f).coerceAtLeast(8f))
    val topPx = (fingerPosition.y - half - 90f).coerceIn(8f, (containerSizePx.height - sizePx - 8f).coerceAtLeast(8f))
    val srcRect = ImageProcessor.magnifierSourceRect(bitmap.width, bitmap.height, normalizedX, normalizedY)

    val magnifierPrimary = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
            .size(sizeDp)
            .clip(CircleShape)
            .background(Color.White)
            .border(3.dp, magnifierPrimary, CircleShape)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawImage(
                image = bitmap.asImageBitmap(),
                srcOffset = IntOffset(srcRect.left, srcRect.top),
                srcSize = IntSize(srcRect.width(), srcRect.height()),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(sizePx.roundToInt(), sizePx.roundToInt()),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High
            )
            // Croce al centro, per allineare il vertice.
            drawLine(
                color = magnifierPrimary,
                start = androidx.compose.ui.geometry.Offset(sizePx / 2f - 12f, sizePx / 2f),
                end = androidx.compose.ui.geometry.Offset(sizePx / 2f + 12f, sizePx / 2f),
                strokeWidth = 2f
            )
            drawLine(
                color = magnifierPrimary,
                start = androidx.compose.ui.geometry.Offset(sizePx / 2f, sizePx / 2f - 12f),
                end = androidx.compose.ui.geometry.Offset(sizePx / 2f, sizePx / 2f + 12f),
                strokeWidth = 2f
            )
        }
    }
}
