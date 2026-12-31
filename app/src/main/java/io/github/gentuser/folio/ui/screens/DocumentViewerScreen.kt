@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import io.github.gentuser.folio.FolioApplication
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.OverlayTransform
import io.github.gentuser.folio.data.model.PageOverlaysState
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.model.SignatureOverlay
import io.github.gentuser.folio.data.model.TextOverlay
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.ImageProcessor
import io.github.gentuser.folio.ocr.extractor.ExtractedField
import io.github.gentuser.folio.ocr.extractor.ExtractedFieldType
import io.github.gentuser.folio.ocr.extractor.OcrFieldExtractor
import io.github.gentuser.folio.ui.components.labelRes
import io.github.gentuser.folio.domain.OcrIndexer
import io.github.gentuser.folio.domain.OcrManager
import io.github.gentuser.folio.ui.components.UnsavedChangesDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lettura del documento con barra di modifica inferiore: firme e testi
 * vengono posizionati in memoria sulle pagine (overlay modificabili) e
 * fusi definitivamente (flatten) solo al click su "Finito". "Modifica
 * pagina" apre l'editor sulla pagina corrente, gia' appiattita;
 * "Modifica" (icona) apre il dettaglio multipagina.
 */
@Composable
fun DocumentViewerScreen(
    documentId: Long,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onEditPage: (PageEntity) -> Unit,
    viewModel: DocumentDetailViewModel,
    repository: DocumentRepository,
    // Torna alla Home ripulendo lo stack: usato dal pulsante "Finito"
    // e dal tasto Indietro (esportazione/salvataggio inclusi).
    onFinished: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Overlay non ancora fusi, per pagina: stato nel ViewModel (sopravvive
    // a "Modifica pagina" e ritorno; in `remember` verrebbe azzerato).
    // Mai persistiti finche' "Finito" non fonde tutto sulla bitmap
    // salvata. Sessione sempre fresca a ogni apertura: nessuna traccia
    // di sessioni di firma precedenti (il flatten e' permanente nella
    // bitmap, ma la possibilita' di firmare di nuovo non ha limiti).
    val overlays by viewModel.overlays.collectAsState()
    var signatureBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Al ritorno da "Modifica pagina" lo schermo lascia la composizione
    // e `signatureBitmap` (remember) si azzererebbe, nascondendo firme
    // ancora presenti negli overlay del ViewModel: ricaricala da disco
    // se ce n'e' una da mostrare.
    val hasSignatureOverlay = overlays.values.any { it.signature != null }
    LaunchedEffect(hasSignatureOverlay) {
        if (hasSignatureOverlay && signatureBitmap == null && repository.hasSignature()) {
            signatureBitmap = withContext(Dispatchers.IO) {
                ImageProcessor.decodeSampledBitmapFromFile(repository.signatureFile(), 800)
            }
        }
    }
    var showTextDialog by remember { mutableStateOf(false) }
    var textDraft by remember { mutableStateOf("") }
    var textColorDraft by remember { mutableStateOf(android.graphics.Color.BLACK) }
    var isFinishing by remember { mutableStateOf(false) }
    var showGestureHint by remember { mutableStateOf(false) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var discardAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    /** Indietro (sistema o freccia): con firme/testi non ancora fusi
     *  chiede conferma; "Salva" fonde e va alla destinazione, "Scarta"
     *  azzera gli overlay e va alla destinazione senza salvare. */
    fun requestExit(discard: () -> Unit) {
        if (isFinishing) return
        if (overlays.values.any { it.hasContent }) {
            discardAction = discard
            showUnsavedDialog = true
        } else {
            discard()
        }
    }

    // Indietro va sempre direttamente alla Home, senza ricadere in
    // schermate di scatto/ritaglio gia' completate.
    BackHandler(enabled = !isFinishing) { requestExit { onFinished() } }

    // Pop-up gesture mostrato una sola volta, alla prima firma.
    fun maybeShowGestureHint() {
        val shown = context.getSharedPreferences(
            FolioApplication.PREFS_NAME, android.content.Context.MODE_PRIVATE
        ).getBoolean(FolioApplication.PREF_SIGNATURE_GESTURE_HINT, false)
        if (!shown) showGestureHint = true
    }

    // Pagina "corrente" = la prima (in alto) con almeno la meta' del
    // corpo visibile nel viewport: con pagine piccole che stanno
    // insieme sullo schermo la piu' visibile in pixel poteva essere
    // sempre quella di sotto, e la barra agiva sulla pagina sbagliata.
    // Solo se nessuna supera la meta' si ricade sulla piu' visibile.
    val currentPageIndex by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            currentPageIndex(
                info.visibleItemsInfo.map { VisibleItemRect(it.index, it.offset, it.size) },
                info.viewportSize.height,
                listState.firstVisibleItemIndex
            )
        }
    }
    val currentPage = uiState.pages.getOrNull(
        currentPageIndex.coerceIn(0, (uiState.pages.size - 1).coerceAtLeast(0))
    )
    val currentOverlay = overlays[currentPageIndex]

    // --- OCR: testo indicizzato (Flow Room, aggiornato quando
    // l'indicizzazione in background finisce) e campi strutturati
    // estratti offline via regex. La strip compare solo se c'e'
    // almeno un campo. ---
    val ocrText = uiState.document?.ocrText.orEmpty()
    // Estrazione offline su Dispatchers.Default: il testo indicizzato
    // non viene mai alterato, l'estrattore lavora su una copia.
    var ocrFields by remember { mutableStateOf<List<ExtractedField>>(emptyList()) }
    LaunchedEffect(ocrText) {
        ocrFields = withContext(Dispatchers.Default) { OcrFieldExtractor.extract(ocrText) }
    }
    var showFieldsSheet by remember { mutableStateOf(false) }
    var showRawOcr by remember { mutableStateOf(false) }
    var copiedFieldId by remember { mutableStateOf<String?>(null) }
    var isCopyingOcr by remember { mutableStateOf(false) }
    // Spunta verde per 1,5 s dopo la copia di un chip.
    LaunchedEffect(copiedFieldId) {
        if (copiedFieldId != null) {
            delay(1500)
            copiedFieldId = null
        }
    }

    fun fieldLabel(type: ExtractedFieldType): String = context.getString(type.labelRes())

    fun copyToClipboard(text: String, snackbarMessage: String) {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText(text, text))
        scope.launch { snackbarHostState.showSnackbar(snackbarMessage) }
    }

    fun copyField(field: ExtractedField) {
        copiedFieldId = field.id
        copyToClipboard(
            field.value,
            context.getString(R.string.ocr_field_copied, fieldLabel(field.type))
        )
    }

    /** Bottone OCR della barra inferiore: copia il testo indicizzato,
     *  altrimenti riconosce la pagina corrente on-demand e indica
     *  l'indicizzazione completa in background per popolare i campi. */
    fun copyViewerOcrText() {
        if (isCopyingOcr) return
        if (ocrText.isNotBlank()) {
            copyToClipboard(ocrText, context.getString(R.string.ocr_copied))
            return
        }
        val page = currentPage ?: return
        isCopyingOcr = true
        scope.launch {
            val file = repository.resolveStoredPath(page.processedPath)
            val text = if (file.exists()) {
                runCatching { OcrManager.recognizeFile(file).plainText }.getOrDefault("")
            } else {
                ""
            }
            isCopyingOcr = false
            if (text.isBlank()) {
                snackbarHostState.showSnackbar(context.getString(R.string.ocr_no_text))
            } else {
                copyToClipboard(text, context.getString(R.string.ocr_copied))
                launch { runCatching { OcrIndexer.indexDocument(repository, documentId) } }
            }
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { snackbarHostState.showSnackbar(it) }
    }

    fun updateOverlay(pageIndex: Int, transform: PageOverlaysState.() -> PageOverlaysState) {
        viewModel.updateOverlay(pageIndex, transform)
    }

    fun finish() {
        if (isFinishing) return
        if (overlays.values.any { it.hasContent }) {
            isFinishing = true
            scope.launch {
                // Flatten asincrono su Dispatchers.IO (nel ViewModel):
                // solo in caso di successo si va in Home; in caso di
                // errore si resta qui con Snackbar e overlay intatti.
                val ok = viewModel.applyPageOverlays(overlays)
                if (ok) {
                    viewModel.clearOverlays()
                    onFinished()
                } else {
                    isFinishing = false
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.flatten_failed)
                    )
                }
            }
        } else {
            onFinished()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            uiState.document?.title ?: stringResource(R.string.document_fallback),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (uiState.pages.isNotEmpty()) {
                            Text(
                                stringResource(R.string.page_indicator, currentPageIndex + 1, uiState.pages.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { requestExit { onBack() } }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (uiState.isExporting || isFinishing) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 8.dp).size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    if (ocrFields.isNotEmpty()) {
                        IconButton(onClick = { showFieldsSheet = true }) {
                            Icon(
                                Icons.Filled.AutoAwesome,
                                contentDescription = stringResource(R.string.ocr_fields_sheet_title)
                            )
                        }
                    }
                    IconButton(onClick = { viewModel.exportAndShare(PdfQuality.MEDIUM) }) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share))
                    }
                    IconButton(onClick = { onEdit(documentId) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.edit_document))
                    }
                    TextButton(onClick = { finish() }, enabled = !isFinishing) {
                        Text(stringResource(R.string.finished))
                    }
                }
            )
        },
        bottomBar = {
            Column {
                // Riga di conferma sopra la barra: visibile solo mentre
                // firma o testo della pagina corrente sono in modifica.
                when {
                    currentPage != null && currentOverlay?.signatureEditing == true -> {
                        Text(
                            stringResource(R.string.signature_gesture_hint_caption),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { updateOverlay(currentPageIndex) { copy(signatureEditing = false) } },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.confirm_signature), maxLines = 1, softWrap = false)
                            }
                            TextButton(onClick = {
                                updateOverlay(currentPageIndex) { copy(signature = null, signatureEditing = false) }
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.delete))
                            }
                        }
                    }
                    currentPage != null && currentOverlay?.textEditing == true -> {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { updateOverlay(currentPageIndex) { copy(textEditing = false) } },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.confirm_text), maxLines = 1, softWrap = false)
                            }
                            TextButton(onClick = {
                                updateOverlay(currentPageIndex) { copy(text = null, textEditing = false) }
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.delete))
                            }
                        }
                    }
                }
                // Strip OCR: solo se l'OCR ha estratto campi strutturati.
                // Sotto l'anteprima e sopra la barra delle azioni.
                if (ocrFields.isNotEmpty()) {
                    LazyRow(
                        state = rememberLazyListState(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(end = 8.dp)
                    ) {
                        items(ocrFields, key = { it.id }) { field ->
                            OcrFieldChip(
                                field = field,
                                label = fieldLabel(field.type),
                                copied = copiedFieldId == field.id,
                                onClick = { copyField(field) }
                            )
                        }
                        item(key = "view_all") {
                            OcrFieldChip(
                                field = null,
                                label = stringResource(
                                    R.string.ocr_fields_view_all, ocrFields.size
                                ),
                                copied = false,
                                onClick = { showFieldsSheet = true }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(72.dp)
                        .padding(horizontal = 4.dp)
                ) {
                    ViewerBottomAction(
                        icon = { Icon(Icons.Outlined.Draw, contentDescription = null) },
                        label = stringResource(R.string.signature),
                        enabled = currentPage != null,
                        onClick = {
                            val page = currentPage ?: return@ViewerBottomAction
                            when {
                                currentOverlay?.signature != null -> {
                                    maybeShowGestureHint()
                                    updateOverlay(currentPageIndex) { copy(signatureEditing = true) }
                                }
                                !repository.hasSignature() ->
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.signature_missing)
                                        )
                                    }
                                else -> scope.launch {
                                    val decoded = withContext(Dispatchers.IO) {
                                        ImageProcessor.decodeSampledBitmapFromFile(
                                            repository.signatureFile(), 800
                                        )
                                    }
                                    if (decoded == null) {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.signature_missing)
                                        )
                                    } else {
                                        signatureBitmap = decoded
                                        maybeShowGestureHint()
                                        updateOverlay(currentPageIndex) {
                                            copy(
                                                signature = SignatureOverlay(
                                                    OverlayTransform(
                                                        // Sempre una nuova istanza pulita,
                                                        // mai residui di sessioni precedenti.
                                                        centerX = 0.5f, centerY = 0.75f, scale = 0.35f
                                                    )
                                                ),
                                                signatureEditing = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    )
                    ViewerBottomAction(
                        icon = { Icon(Icons.Outlined.TextFields, contentDescription = null) },
                        label = stringResource(R.string.text),
                        enabled = currentPage != null,
                        onClick = {
                            val existing = currentOverlay?.text
                            textDraft = existing?.text.orEmpty()
                            textColorDraft = existing?.color ?: android.graphics.Color.BLACK
                            showTextDialog = true
                        }
                    )
                    ViewerBottomAction(
                        icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        label = stringResource(R.string.edit_page),
                        enabled = currentPage != null,
                        onClick = { currentPage?.let(onEditPage) }
                    )
                    ViewerBottomAction(
                        icon = {
                            if (isCopyingOcr) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp), strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                            }
                        },
                        label = stringResource(R.string.ocr),
                        enabled = currentPage != null && !isCopyingOcr,
                        onClick = { copyViewerOcrText() }
                    )
                }
            }
        }
    ) { padding ->
        if (uiState.isLoading) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
        } else if (uiState.pages.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.no_pages),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
            ) {
                itemsIndexed(uiState.pages, key = { _, page -> page.id }) { index, page ->
                    val overlay = overlays[index]
                    ViewerPage(
                        page = page,
                        pageNumber = index + 1,
                        totalPages = uiState.pages.size,
                        signatureBitmap = signatureBitmap,
                        signatureOverlay = overlay?.signature,
                        signatureEditing = overlay?.signatureEditing == true,
                        textOverlay = overlay?.text,
                        textEditing = overlay?.textEditing == true,
                        onSignatureTransform = {
                            updateOverlay(index) { copy(signature = signature?.copy(transform = it)) }
                        },
                        onTextTransform = {
                            updateOverlay(index) { copy(text = text?.copy(transform = it)) }
                        }
                    )
                }
            }
        }
    }

    if (showTextDialog && currentPage != null) {
        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            title = {
                Text(
                    stringResource(
                        if (currentOverlay?.text != null) R.string.edit_text else R.string.add_text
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
                    val page = currentPage
                    val trimmed = textDraft.trim()
                    showTextDialog = false
                    if (page != null && trimmed.isNotBlank()) {
                        updateOverlay(currentPageIndex) {
                            copy(
                                text = TextOverlay(
                                    text = trimmed,
                                    color = textColorDraft,
                                    transform = text?.transform
                                        ?: OverlayTransform(centerX = 0.5f, centerY = 0.9f, scale = 0.04f)
                                ),
                                textEditing = true
                            )
                        }
                    }
                }) { Text(stringResource(R.string.insert)) }
            },
            dismissButton = {
                TextButton(onClick = { showTextDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showGestureHint) {
        AlertDialog(
            onDismissRequest = { showGestureHint = false },
            title = { Text(stringResource(R.string.signature_gesture_hint_title)) },
            text = { Text(stringResource(R.string.signature_gesture_hint_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showGestureHint = false
                    context.getSharedPreferences(
                        FolioApplication.PREFS_NAME, android.content.Context.MODE_PRIVATE
                    ).edit()
                        .putBoolean(FolioApplication.PREF_SIGNATURE_GESTURE_HINT, true)
                        .apply()
                }) { Text(stringResource(R.string.got_it)) }
            }
        )
    }

    if (showUnsavedDialog) {
        // Tre azioni: "Annulla uscita" resta nella lettura, "Scarta"
        // azzera gli overlay ed esce, "Salva" fonde (finish) ed esce.
        UnsavedChangesDialog(
            onDismiss = { showUnsavedDialog = false },
            onSave = {
                showUnsavedDialog = false
                finish()
            },
            onDiscard = {
                showUnsavedDialog = false
                viewModel.clearOverlays()
                discardAction?.invoke()
            }
        )
    }

    if (showFieldsSheet) {
        OcrFieldsSheet(
            fields = ocrFields,
            onDismiss = { showFieldsSheet = false },
            onCopyField = { copyField(it) },
            onShowRawText = {
                showFieldsSheet = false
                showRawOcr = true
            },
            fieldLabel = ::fieldLabel
        )
    }

    if (showRawOcr) {
        RawOcrDialog(
            text = ocrText,
            fields = ocrFields,
            onDismiss = { showRawOcr = false },
            onCopyFullText = {
                copyToClipboard(ocrText, context.getString(R.string.ocr_copied))
            }
        )
    }
}

@Composable
private fun RowScope.ViewerBottomAction(
    icon: @Composable () -> Unit,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 2.dp),
        contentPadding = PaddingValues(0.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            icon()
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ViewerPage(
    page: PageEntity,
    pageNumber: Int,
    totalPages: Int,
    signatureBitmap: Bitmap?,
    signatureOverlay: SignatureOverlay?,
    signatureEditing: Boolean,
    textOverlay: TextOverlay?,
    textEditing: Boolean,
    onSignatureTransform: (OverlayTransform) -> Unit,
    onTextTransform: (OverlayTransform) -> Unit
) {
    var bitmap by remember(page.id) { mutableStateOf<Bitmap?>(null) }
    var loadFailed by remember(page.id) { mutableStateOf(false) }
    val context = LocalContext.current

    // Percorsi persistiti possono essere relativi a filesDir.
    val pageFile = if (File(page.processedPath).isAbsolute) {
        File(page.processedPath)
    } else {
        File(context.filesDir, page.processedPath)
    }
    // Chiave cache: lastModified del file su disco. Dopo un flatten il
    // file viene sostituito (nuovo timestamp) e la bitmap si ricarica
    // anche se processedPath resta identico e la composizione sopravvive.
    val pageFileStamp = pageFile.lastModified()

    LaunchedEffect(page.id, page.processedPath, pageFileStamp) {
        bitmap = null
        loadFailed = false
        bitmap = withContext(Dispatchers.IO) {
            ImageProcessor.decodeSampledBitmapFromFile(pageFile, 1600)
        }
        if (bitmap == null) loadFailed = true
    }

    // Aspect dalla bitmap caricata (fonte di verita'): se il Box avesse
    // un altro aspect, l'Image con ContentScale.Fit lascerebbe bande e
    // le coordinate normalizzate dell'overlay non corrisponderebbero
    // piu' alla pagina nel flatten.
    val loadedBitmap = bitmap
    val aspect = when {
        loadedBitmap != null -> loadedBitmap.width.toFloat() / loadedBitmap.height
        page.widthPx > 0 && page.heightPx > 0 -> page.widthPx.toFloat() / page.heightPx.toFloat()
        else -> 0.72f
    }

    Column {
        ZoomableImage(
            bitmap = bitmap,
            aspectRatio = aspect,
            contentDescription = stringResource(R.string.page_indicator, pageNumber, totalPages),
            signatureBitmap = signatureBitmap,
            signatureOverlay = signatureOverlay,
            signatureEditing = signatureEditing,
            textOverlay = textOverlay,
            textEditing = textEditing,
            onSignatureTransform = onSignatureTransform,
            onTextTransform = onTextTransform
        )
        if (loadFailed) {
            Text(
                stringResource(R.string.page_unavailable, pageNumber),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun ZoomableImage(
    bitmap: Bitmap?,
    aspectRatio: Float,
    contentDescription: String,
    signatureBitmap: Bitmap? = null,
    signatureOverlay: SignatureOverlay? = null,
    signatureEditing: Boolean = false,
    textOverlay: TextOverlay? = null,
    textEditing: Boolean = false,
    onSignatureTransform: (OverlayTransform) -> Unit = {},
    onTextTransform: (OverlayTransform) -> Unit = {}
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val overlayEditing = signatureEditing || textEditing

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (overlayEditing) Modifier else Modifier.pointerInput(Unit) {
                    // Gesture personalizzata (PRIMA del tap detector, cosi'
                    // i tap senza movimento restano non-consumati e il
                    // doppio tap sotto continua a funzionare anche a zoom
                    // attivo):
                    // - 1 dito a scale <= 1.01f: NON consuma nulla -> il
                    //   LazyColumn puo' scorrere tra le pagine liberamente.
                    // - 2+ dita: pinch-to-zoom (consuma), offset clamping.
                    // - 1 dito a scale > 1.01f: pan (consuma), offset clamping.
                    // - ritorno a 1x: offsetX/offsetY azzerati.
                    // In modifica overlay il pinch/drag e' dell'overlay
                    // (Canvas interno), qui non si installa nulla.
                    fun clampOffset(x: Float, y: Float) {
                        val maxX = (size.width * (scale - 1f) / 2f).coerceAtLeast(0f)
                        val maxY = (size.height * (scale - 1f) / 2f).coerceAtLeast(0f)
                        offsetX = x.coerceIn(-maxX, maxX)
                        offsetY = y.coerceIn(-maxY, maxY)
                    }
                    awaitEachGesture {
                        // requireUnconsumed = false: il tap detector interno
                        // puo' aver consumato il down, la gesture va comunque vista.
                        awaitFirstDown(requireUnconsumed = false)
                        var previousCentroid: Offset? = null
                        var previousDistance = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                val centroid = Offset(
                                    pressed.fold(0f) { acc, c -> acc + c.position.x } / pressed.size,
                                    pressed.fold(0f) { acc, c -> acc + c.position.y } / pressed.size
                                )
                                val distance = (pressed[0].position - pressed[1].position).getDistance()
                                val prevCentroid = previousCentroid
                                if (prevCentroid != null && previousDistance > 0f) {
                                    val newScale = (scale * (distance / previousDistance))
                                        .coerceIn(1f, 5f)
                                    scale = newScale
                                    if (scale <= 1.01f) {
                                        scale = 1f
                                        offsetX = 0f
                                        offsetY = 0f
                                    } else {
                                        clampOffset(
                                            offsetX + (centroid.x - prevCentroid.x),
                                            offsetY + (centroid.y - prevCentroid.y)
                                        )
                                    }
                                }
                                previousCentroid = centroid
                                previousDistance = distance
                                event.changes.forEach { it.consume() }
                            } else {
                                val change: PointerInputChange = pressed.single()
                                val dragDelta = change.position - change.previousPosition
                                if (scale > 1.01f && dragDelta != Offset.Zero) {
                                    clampOffset(offsetX + dragDelta.x, offsetY + dragDelta.y)
                                    change.consume()
                                }
                                // A scale <= 1.01f niente consumo: lo scroll
                                // verticale della LazyColumn prende il gesto.
                            }
                        }
                    }
                }
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .graphicsLayer {
                translationX = offsetX
                translationY = offsetY
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center
    ) {
        val current = bitmap
        if (current != null) {
            // FillBounds sicuro: l'aspectRatio del Box e' quello esatto
            // della bitmap caricata (EXIF gia' applicato in decodifica),
            // quindi nessuna banda vuota e nessun letterbox: il
            // rettangolo del Box E' il rettangolo reale della pagina.
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            // Overlay firma/testo nello stesso Box (stessa grafica
            // scalata/pannata): le coordinate normalizzate sono quelle
            // della pagina, identiche tra anteprima e flatten.
            // Mai renderizzare l'overlay prima del caricamento: con
            // l'aspect di fallback le coordinate sarebbero sbagliate.
            ViewerPageOverlays(
                signatureBitmap = signatureBitmap,
                signatureOverlay = signatureOverlay,
                signatureEditing = signatureEditing,
                textOverlay = textOverlay,
                textEditing = textEditing,
                onSignatureTransform = onSignatureTransform,
                onTextTransform = onTextTransform,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator()
        }
    }
}

/**
 * Firma/testo sopra la pagina visualizzata.
 *
 * La FIRMA e' un UNICO `Box` condiviso: immagine, bordo tratteggiato e
 * maniglie vivono dentro lo stesso contenitore (offset/size/rotazione
 * sul Box), quindi sono matematicamente impossibilitati a scollarsi
 * durante drag, pinch o rotazione. Le dimensioni partono dall'aspect
 * ratio reale di `signature.png` (larghezza = [OverlayTransform.scale]
 * della larghezza pagina, altezza = larghezza / aspect, min 48.dp) e
 * il centro e' (centerX, centerY) normalizzato sulla pagina: lo stesso
 * modello normalizzato usato da `OverlayRenderer.flatten`, cosi' il
 * flatten su `Finito` coincide con l'anteprima. Il testo usa la stessa
 * cornice: un Canvas sul contenitore con le stesse coordinate.
 *
 * `detectTransformGestures` sposta (drag), ridimensiona (pinch) e ruota
 * (2 dita); fuori modifica non intercetta i tocchi.
 */
@Composable
private fun ViewerPageOverlays(
    signatureBitmap: Bitmap?,
    signatureOverlay: SignatureOverlay?,
    signatureEditing: Boolean,
    textOverlay: TextOverlay?,
    textEditing: Boolean,
    onSignatureTransform: (OverlayTransform) -> Unit,
    onTextTransform: (OverlayTransform) -> Unit,
    modifier: Modifier = Modifier
) {
    if (signatureOverlay == null && textOverlay == null) return
    val density = LocalDensity.current
    val sigOverlayState = rememberUpdatedState(signatureOverlay)
    val sigEditingState = rememberUpdatedState(signatureEditing)
    val textOverlayState = rememberUpdatedState(textOverlay)
    val textEditingState = rememberUpdatedState(textEditing)
    val sigCallback = rememberUpdatedState(onSignatureTransform)
    val textCallback = rememberUpdatedState(onTextTransform)
    val primaryColor = MaterialTheme.colorScheme.primary

    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val containerWpx = with(density) { maxWidth.toPx() }
        val containerHpx = with(density) { maxHeight.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, rotation ->
                        val sig = sigOverlayState.value
                        if (sigEditingState.value && sig != null) {
                            var t = sig.transform
                            t = t.movedBy(pan.x / size.width, pan.y / size.height)
                            t = t.scaledBy(zoom, 0.05f, 1.0f)
                            t = t.rotatedBy(rotation)
                            sigCallback.value(t)
                        } else if (textEditingState.value) {
                            val text = textOverlayState.value ?: return@detectTransformGestures
                            var t = text.transform
                            t = t.movedBy(pan.x / size.width, pan.y / size.height)
                            t = t.scaledBy(zoom, 0.01f, 0.15f)
                            t = t.rotatedBy(rotation)
                            textCallback.value(t)
                        }
                    }
                }
        ) {
            if (signatureBitmap != null && signatureOverlay != null) {
                val t = signatureOverlay.transform
                val aspect = signatureBitmap.width.toFloat() / signatureBitmap.height
                val boxWidthPx = t.scale * containerWpx
                // Altezza strettamente da aspect ratio: nessun clamp min,
                // altrimenti l'anteprima sarebbe piu' alta della firma fusa
                // (che usa sempre larghezza/aspect).
                val boxHeightPx = boxWidthPx / aspect
                val offsetX = t.centerX * containerWpx - boxWidthPx / 2f
                val offsetY = t.centerY * containerHpx - boxHeightPx / 2f
                Box(
                    Modifier
                        .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                        .size(
                            width = with(density) { boxWidthPx.toDp() },
                            height = with(density) { boxHeightPx.toDp() }
                        )
                        .graphicsLayer {
                            rotationZ = t.rotationDegrees
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
                        }
                ) {
                    Image(
                        bitmap = signatureBitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (signatureEditing) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(
                                color = primaryColor,
                                topLeft = Offset.Zero,
                                size = Size(size.width, size.height),
                                style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(
                                    floatArrayOf(10f, 6f), 0f
                                ))
                            )
                        }
                        SignatureHandle(Modifier.align(Alignment.TopStart))
                        SignatureHandle(Modifier.align(Alignment.TopEnd))
                        SignatureHandle(Modifier.align(Alignment.BottomStart))
                        SignatureHandle(Modifier.align(Alignment.BottomEnd))
                    }
                }
            }
            if (textOverlay != null) {
                val t = textOverlay.transform
                Canvas(Modifier.fillMaxSize()) {
                    val fontSize = t.scale * size.height
                    val paint = android.graphics.Paint().apply {
                        color = textOverlay.color
                        textSize = fontSize
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        textAlign = android.graphics.Paint.Align.CENTER
                        isAntiAlias = true
                    }
                    val center = Offset(t.centerX * size.width, t.centerY * size.height)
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
}

/** Rettangolo visibile di un elemento LazyColumn, in coordinate pure (testabile su JVM). */
internal data class VisibleItemRect(val index: Int, val offset: Int, val size: Int) {
    /** Porzione in pixel visibile nel viewport (offset negativo = tagliato in alto). */
    fun visiblePixels(viewportHeight: Int): Int =
        (minOf(offset + size, viewportHeight) - maxOf(offset, 0)).coerceAtLeast(0)

    /** Frazione visibile rispetto alla dimensione totale dell'elemento. */
    fun visibleFraction(viewportHeight: Int): Float =
        if (size <= 0) 0f else visiblePixels(viewportHeight).toFloat() / size.toFloat()
}

/**
 * Pagina "corrente" per la barra inferiore: la prima (in alto) con
 * almeno la meta' del corpo visibile; se nessuna la supera, quella
 * con la porzione visibile piu' grande; altrimenti [fallback].
 * La regola "piu' visibile in pixel" sceglieva sempre la pagina di
 * sotto quando due pagine piccole stavano insieme sullo schermo.
 */
internal fun currentPageIndex(
    visible: List<VisibleItemRect>,
    viewportHeight: Int,
    fallback: Int
): Int {
    if (visible.isEmpty()) return fallback
    return visible.firstOrNull { it.visibleFraction(viewportHeight) >= 0.5f }?.index
        ?: visible.maxByOrNull { it.visiblePixels(viewportHeight) }?.index
        ?: fallback
}

/** Icona per tipo di campo estratto dall'OCR. */
private fun ocrFieldIcon(type: ExtractedFieldType): androidx.compose.ui.graphics.vector.ImageVector =
    when (type) {
        ExtractedFieldType.AMOUNT -> Icons.Filled.Euro
        ExtractedFieldType.DATE -> Icons.Filled.CalendarToday
        ExtractedFieldType.IBAN, ExtractedFieldType.BIC -> Icons.Filled.AccountBalance
        ExtractedFieldType.EMAIL -> Icons.Filled.Email
        ExtractedFieldType.PHONE -> Icons.Filled.Phone
        ExtractedFieldType.INVOICE_NUMBER -> Icons.Filled.Receipt
        ExtractedFieldType.IT_TAX_CODE, ExtractedFieldType.IT_VAT,
        ExtractedFieldType.ES_DNI, ExtractedFieldType.ES_NIE,
        ExtractedFieldType.ES_NIF_CIF, ExtractedFieldType.PT_NIF,
        ExtractedFieldType.UK_NINO, ExtractedFieldType.UK_UTR,
        ExtractedFieldType.DE_STEUER_ID -> Icons.Filled.Badge
        ExtractedFieldType.IT_HEALTH_CARD, ExtractedFieldType.FR_NIR,
        ExtractedFieldType.PT_NISS, ExtractedFieldType.ES_NUSS,
        ExtractedFieldType.DE_RV_NUMBER, ExtractedFieldType.US_SSN,
        ExtractedFieldType.US_EIN -> Icons.Filled.HealthAndSafety
        ExtractedFieldType.FR_SIREN, ExtractedFieldType.FR_SIRET,
        ExtractedFieldType.FR_SPI -> Icons.Filled.Business
        ExtractedFieldType.PT_CC -> Icons.Filled.CreditCard
    }

/**
 * Chip compatto della strip OCR (Material 3 semantici:
 * secondaryContainer / onSecondaryContainer, leggibili in chiaro
 * e scuro). Dopo la copia l'icona diventa una spunta verde per
 * 1,5 s. [field] null = chip "Vedi tutti" finale.
 */
@Composable
private fun OcrFieldChip(
    field: ExtractedField?,
    label: String,
    copied: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (copied) colors.onSecondaryContainer else colors.onSecondaryContainer
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = colors.secondaryContainer,
        contentColor = contentColor,
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (copied && field != null) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = androidx.compose.ui.graphics.Color(0xFF2E7D32),
                    modifier = Modifier.size(20.dp)
                )
            } else if (field != null) {
                Icon(
                    ocrFieldIcon(field.type),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (field != null) {
                    Text(
                        field.displayValue,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (field.isLikelyTotal) {
                        Text(
                            stringResource(R.string.ocr_fields_likely_total),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Elenco verticale dei campi estratti, raggruppato per categoria.
 * Pulsanti Copia minHeight 48 dp e ben distanziati.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun OcrFieldsSheet(
    fields: List<ExtractedField>,
    onDismiss: () -> Unit,
    onCopyField: (ExtractedField) -> Unit,
    onShowRawText: () -> Unit,
    fieldLabel: (ExtractedFieldType) -> String
) {
    // skipPartiallyExpanded: il foglio si apre quasi a tutto schermo
    // cosi' l'elenco (weight 1f) e' scorrevole e il bottone testo
    // grezzo resta sempre visibile, senza righe tagliate sotto la
    // barra di sistema.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Raggruppamento per tipo, nell'ordine di priorita' dei risultati.
    val grouped = fields.groupBy { it.type }.entries.toList()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .navigationBarsPadding()
                .padding(PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp))
        ) {
            Text(
                stringResource(R.string.ocr_fields_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                grouped.forEach { (type, typeFields) ->
                    item(key = "header-$type") {
                        Text(
                            fieldLabel(type),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                        )
                    }
                    items(typeFields, key = { it.id }) { field ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(end = 4.dp)
                        ) {
                            Icon(
                                ocrFieldIcon(type),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    field.displayValue,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (field.isLikelyTotal) {
                                    Text(
                                        stringResource(R.string.ocr_fields_likely_total),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            TextButton(
                                onClick = { onCopyField(field) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(start = 16.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.copy))
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onShowRawText,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(vertical = 12.dp)
            ) {
                Text(stringResource(R.string.ocr_fields_raw_text), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Testo OCR grezzo con i campi estratti evidenziati in giallo chiaro. */
@Composable
private fun RawOcrDialog(
    text: String,
    fields: List<ExtractedField>,
    onDismiss: () -> Unit,
    onCopyFullText: () -> Unit
) {
    val annotated = buildAnnotatedString {
        var cursor = 0
        fields.sortedBy { it.start }
            .filter { it.start >= cursor && it.end <= text.length }
            .forEach { field ->
                if (field.start > cursor) append(text.substring(cursor, field.start))
                withStyle(
                    SpanStyle(
                        background = Color(0xFFFFF59D),
                        color = Color.Black
                    )
                ) { append(text.substring(field.start, field.end)) }
                cursor = field.end
            }
        if (cursor < text.length) append(text.substring(cursor))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ocr_fields_raw_text)) },
        text = {
            Text(
                annotated,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(onClick = onCopyFullText) {
                Text(stringResource(R.string.ocr_fields_copy_full_text))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** Maniglia circolare agli angoli del Box firma, dentro lo stesso Box. */
@Composable
private fun SignatureHandle(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(Color.White)
            .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
    )
}
