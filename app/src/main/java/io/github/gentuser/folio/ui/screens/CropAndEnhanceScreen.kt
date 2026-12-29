@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.model.ScanCorner
import io.github.gentuser.folio.data.model.ScanGeometry
import io.github.gentuser.folio.domain.ImageProcessor
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class CropMode { CROP, FILTER }

@Composable
fun CropAndEnhanceScreen(
    documentId: Long,
    pageId: Long,
    onBack: () -> Unit,
    onSaved: (Long) -> Unit,
    onSaveAndAddAnother: (Long) -> Unit,
    viewModel: CropEnhanceViewModel,
    scanSessionViewModel: ScanSessionViewModel,
    onPdfSaved: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val workspaces by viewModel.workspaces.collectAsState()
    val pendingPages by scanSessionViewModel.pendingPages.collectAsState()
    var mode by remember { mutableStateOf(CropMode.CROP) }
    var showSaveDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is CropEvent.PageAdded -> {
                    snackbarHostState.showSnackbar("Pagina ${event.count} aggiunta")
                    onSaveAndAddAnother(documentId)
                }
                is CropEvent.PdfSaved -> {
                    snackbarHostState.showSnackbar(event.message)
                    onPdfSaved()
                }
                is CropEvent.LegacySaved -> {
                    if (event.addAnotherPage) onSaveAndAddAnother(event.documentId)
                    else onSaved(event.documentId)
                }
                is CropEvent.SheetNotDetected -> {
                    snackbarHostState.showSnackbar("Foglio non rilevato, regola i bordi manualmente")
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Ritaglio e filtri") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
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
                    // Ritaglio: foto originale intera + maniglie. Filtri: solo
                    // il foglio warpato/filtrato, senza overlay di ritaglio.
                    // Padding interno: i cerchi sugli angoli e le maniglie
                    // laterali non vengono mai tagliati dal bordo del Box.
                    bitmap = if (mode == CropMode.CROP) uiState.sourceBitmap else uiState.previewBitmap,
                    corners = uiState.corners,
                    showHandles = mode == CropMode.CROP,
                    onCornersChanged = viewModel::onCornersChanged,
                    modifier = Modifier.fillMaxSize().padding(16.dp)
                )
            }

            // --- Modalita' ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = mode == CropMode.CROP,
                    onClick = { mode = CropMode.CROP },
                    label = { Text("Ritaglio / Formato") },
                    leadingIcon = {
                        Icon(Icons.Filled.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                )
                FilterChip(
                    selected = mode == CropMode.FILTER,
                    onClick = { mode = CropMode.FILTER },
                    label = { Text("Filtri") },
                    leadingIcon = {
                        Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                )
            }

            // --- Barra inferiore contestuale: altezza limitata e scrollabile,
            // cosi' l'anteprima (weight 1f sopra) resta grande e non viene
            // mai schiacciata dagli slider. La barra Salva resta fuori. ---
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                if (mode == CropMode.CROP) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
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
                            Text("Rileva foglio")
                        }
                        OutlinedButton(
                            onClick = { viewModel.resetCorners() },
                            enabled = !uiState.isDetecting && !uiState.isSaving && uiState.previewBitmap != null
                        ) { Text("Ripristina") }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Formato", style = MaterialTheme.typography.labelLarge)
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
                                label = { Text(format.label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    // Effetto esplicito della scelta sul PDF finale: l'anteprima
                    // warpata e la pagina PdfExporter usano lo stesso formato.
                    Text(
                        formatEffectLabel(uiState.format),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Inizia da un ritaglio dritto: trascina angoli e maniglie laterali per regolare i bordi, " +
                            "oppure premi \"Rileva foglio\" per rilevare automaticamente l'inclinazione del foglio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text("Filtro", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PageFilter.values().forEach { filter ->
                            FilterChip(
                                selected = uiState.filter == filter,
                                onClick = { viewModel.onFilterChanged(filter) },
                                label = { Text(filter.label) }
                            )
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
                                    "Applica a tutte le pagine",
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = uiState.applyToAll,
                                    enabled = documentId != -1L,
                                    onCheckedChange = viewModel::onApplyToAllChanged
                                )
                            }
                            AdjustmentSlider(
                                label = "Luminosità",
                                value = uiState.brightness,
                                range = -100f..100f,
                                onValueChange = viewModel::onBrightnessChanged
                            )
                            AdjustmentSlider(
                                label = "Contrasto",
                                value = uiState.contrast,
                                range = 0.5f..2.0f,
                                onValueChange = viewModel::onContrastChanged
                            )
                            AdjustmentSlider(
                                label = "Esposizione / Ombre",
                                value = uiState.exposure,
                                range = -100f..100f,
                                onValueChange = viewModel::onExposureChanged
                            )
                            OutlinedButton(
                                onClick = viewModel::resetAdjustments,
                                modifier = Modifier.align(Alignment.End)
                            ) { Text("Ripristina") }
                        }
                    }
                }
            }

            if (pendingPages.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text(
                        "${pendingPages.size} ${if (pendingPages.size == 1) "pagina" else "pagine"} in memoria — verranno incluse nel PDF",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.savePagePlus() },
                    enabled = !uiState.isSaving && uiState.previewBitmap != null,
                    modifier = Modifier.weight(1f)
                ) { Text("Salva pagina +") }
                Button(
                    onClick = { showSaveDialog = true },
                    enabled = !uiState.isSaving && uiState.previewBitmap != null,
                    modifier = Modifier.weight(1f)
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Salva")
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        SavePdfDialog(
            pendingPageCount = pendingPages.size,
            workspaces = workspaces,
            onDismiss = { showSaveDialog = false },
            onConfirm = { fileName, destination, uri, workspace, tags, quality ->
                showSaveDialog = false
                viewModel.savePdf(fileName, destination, uri, workspace, tags, quality)
            }
        )
    }
}

/**
 * Popup di salvataggio PDF: nome file precompilato (`folio-YYYY-MM-DD.pdf`)
 * con la parte prima di `.pdf` gia' selezionata e focus attivo, e scelta
 * della destinazione (Archivio App / cartella via Storage Access Framework).
 */
@Composable
fun SavePdfDialog(
    pendingPageCount: Int,
    workspaces: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (
        fileName: String,
        destination: SaveDestination,
        outputUri: Uri?,
        workspace: String,
        tags: List<String>,
        quality: PdfQuality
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
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val name = pendingSafName
        pendingSafName = null
        if (uri != null && name != null) {
            onConfirm(name, SaveDestination.SAF, uri, pendingSafWorkspace, pendingSafTags, pendingSafQuality)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Salva PDF") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Verranno esportate ${pendingPageCount + 1} ${if (pendingPageCount + 1 == 1) "pagina" else "pagine"} in un unico file PDF.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("Nome file") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    )
                )
                Text("Qualita'", style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    PdfQuality.values().forEach { q ->
                        FilterChip(
                            selected = quality == q,
                            onClick = { quality = q },
                            label = { Text(q.label) }
                        )
                    }
                }
                Text("Area di lavoro", style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    localWorkspaces.forEach { workspace ->
                        FilterChip(
                            selected = selectedWorkspace == workspace,
                            onClick = { selectedWorkspace = workspace },
                            label = { Text(workspace) }
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = { showNewWorkspace = true },
                        label = { Text("+ Nuova") }
                    )
                }
                Text("Tag", style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    io.github.gentuser.folio.data.model.WorkspaceUtils.SUGGESTED_TAGS.forEach { tag ->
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
                        label = { Text("Nuovo tag") },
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
                    }) { Text("Aggiungi") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = destination == SaveDestination.APP_ARCHIVE,
                        onClick = { destination = SaveDestination.APP_ARCHIVE }
                    )
                    Text("Archivio App (Folio)", style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = destination == SaveDestination.SAF,
                        onClick = { destination = SaveDestination.SAF }
                    )
                    Text(
                        "Cartella Download / Scegli cartella...",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val name = fileName.text.trim().let {
                    if (it.isBlank()) defaultName
                    else if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf"
                }
                if (destination == SaveDestination.SAF) {
                    pendingSafName = name
                    pendingSafWorkspace = selectedWorkspace
                    pendingSafTags = selectedTags
                    pendingSafQuality = quality
                    createDocumentLauncher.launch(name)
                } else {
                    onConfirm(name, SaveDestination.APP_ARCHIVE, null, selectedWorkspace, selectedTags, quality)
                }
            }) { Text("Salva") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        }
    )

    if (showNewWorkspace) {
        AlertDialog(
            onDismissRequest = { showNewWorkspace = false },
            title = { Text("Nuova area di lavoro") },
            text = {
                OutlinedTextField(
                    value = newWorkspaceName,
                    onValueChange = { newWorkspaceName = it },
                    label = { Text("Nome area di lavoro") },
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
                }) { Text("Crea") }
            },
            dismissButton = {
                TextButton(onClick = { showNewWorkspace = false }) { Text("Annulla") }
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
    if (range.start < 0f) "${value.toInt()}" else "${(value * 100).toInt()}%"

/** Effetto esplicito della scelta Formato sul PDF finale (e sull'anteprima warpata). */
private fun formatEffectLabel(format: PageFormat): String = when (format) {
    PageFormat.A4_PORTRAIT ->
        "Pagina PDF: A4 verticale (210 × 297 mm) — anteprima e PDF adattati a questo foglio."
    PageFormat.A4_LANDSCAPE ->
        "Pagina PDF: A4 orizzontale (297 × 210 mm) — anteprima e PDF adattati a questo foglio."
    PageFormat.LETTER ->
        "Pagina PDF: Lettera (216 × 279 mm) — l'orientamento segue il ritaglio."
    PageFormat.AUTO ->
        "Pagina PDF: proporzioni originali del ritaglio, senza foglio A4 fisso."
    PageFormat.FREE ->
        "Pagina PDF: proporzioni libere del ritaglio."
    PageFormat.RECEIPT ->
        "Pagina PDF: ricevuta stretta, altezza proporzionata al ritaglio."
}

@Composable
private fun CropEditor(
    bitmap: Bitmap?,
    corners: List<ScanCorner>,
    showHandles: Boolean = true,
    onCornersChanged: (List<ScanCorner>) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    // pointerInput e' registrato una sola volta: i vertici devono essere letti
    // da uno stato aggiornato, non dalla lambda catturata alla prima composizione.
    val cornersState = androidx.compose.runtime.rememberUpdatedState(corners)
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

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bitmap, showHandles) {
                    if (!showHandles) return@pointerInput // Tab Filtri: nessun drag.
                    detectDragGestures(
                        onDragStart = { offset ->
                            // Priorita' ai vertici sugli angoli, poi alle maniglie laterali.
                            draggedIndex = nearestCorner(offset)
                            draggedEdge = if (draggedIndex < 0) nearestEdge(offset) else -1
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
                                ImageProcessor.moveCorner(
                                    dragCorners, draggedIndex, viewToNormalized(newPosition)
                                )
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
                // Maniglie laterali a pillola al centro di ogni lato,
                // ruotate lungo il segmento (36dp x 8dp, bordo bianco).
                edgeEndpoints.forEachIndexed { edgeIndex, (aIndex, bIndex) ->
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
                    "Caricamento immagine...",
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
