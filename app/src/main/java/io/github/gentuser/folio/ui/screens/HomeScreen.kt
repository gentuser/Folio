@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.content.ContentValues
import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CallMerge
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Surface
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.gentuser.folio.R
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.model.WorkspaceNameValidator
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.AppLockSession
import io.github.gentuser.folio.ui.components.BiometricUnlockDialog
import io.github.gentuser.folio.ui.components.DocumentThumbnail
import io.github.gentuser.folio.ui.components.WorkspaceNameDialog
import io.github.gentuser.folio.ui.components.formatDate
import io.github.gentuser.folio.ui.components.formatFileSize
import io.github.gentuser.folio.ui.components.pluralStringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Schermata principale: ricerca integrata, filtro cartelle, griglia documenti
 * e FAB doppi (Nuova Scansione / Importa da Galleria).
 */
/**
 * Stato condiviso del drag & drop: la card trascinata e l'area di lavoro
 * sotto il dito. `draggingId` e' valorizzato solo dopo la soglia di
 * movimento (non alla sola pressione prolungata): e' il segnale per
 * banner, feedback visivo e auto-scroll.
 */
/**
 * Rettangolo del chip espanso con hit slop: rende l'aggancio immediato
 * anche quando il dito arriva appena fuori dal bordo del pulsante.
 */
internal fun Rect.expandedBy(horizontalPx: Float, verticalPx: Float): Rect =
    Rect(
        left = left - horizontalPx,
        top = top - verticalPx,
        right = right + horizontalPx,
        bottom = bottom + verticalPx
    )

/**
 * Chip sotto [position] (coordinate Root), dai limiti `boundsInRoot()`:
 * prima prova il rettangolo esatto, poi quello espanso con hit slop,
 * cosi' due chip adiacenti non si contendono la stessa zona di tolleranza.
 */
internal fun hoveredWorkspaceFor(
    position: Offset,
    bounds: Map<String, Rect>,
    horizontalSlopPx: Float,
    verticalSlopPx: Float
): String? =
    bounds.entries.firstOrNull { it.value.contains(position) }?.key
        ?: bounds.entries.firstOrNull {
            it.value.expandedBy(horizontalSlopPx, verticalSlopPx).contains(position)
        }?.key

/** Azione rimandata finche' l'area bloccata non viene sbloccata con biometria/PIN. */
private sealed interface LockedGate {
    data class Folder(val workspace: String) : LockedGate
    data class Document(val documentId: Long, val edit: Boolean) : LockedGate
}

private class HomeDragState {
    var draggingId by mutableStateOf<Long?>(null)
    var dragOffset by mutableStateOf(Offset.Zero)
    /** Posizione globale (root) del dito durante il drag, per hover e auto-scroll. */
    var dragPosition by mutableStateOf(Offset.Zero)
    var hoveredWorkspace by mutableStateOf<String?>(null)
    fun reset() {
        draggingId = null
        dragOffset = Offset.Zero
        dragPosition = Offset.Zero
        hoveredWorkspace = null
    }
}

@Composable
fun HomeScreen(
    onNewScan: () -> Unit,
    onIdCardScan: () -> Unit = {},
    onImport: (File) -> Unit,
    // Click sulla card: lettura (DocumentViewerScreen), non modifica.
    onDocumentClick: (Long) -> Unit,
    // Voce "Modifica" del menu ⋮: apre l'editor/dettaglio multipagina.
    onDocumentEdit: (Long) -> Unit = {},
    viewModel: HomeViewModel,
    onSettings: () -> Unit = {},
    onBarcodeScan: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val dragState = remember { HomeDragState() }
    val chipBounds = remember { mutableStateMapOf<String, Rect>() }
    val chipListState = rememberLazyListState()
    val density = LocalDensity.current
    // Altezza della barra di navigazione di sistema: la griglia deve
    // tenerne conto oltre alla bottom bar, cosi' le card non finiscono
    // mai nascoste sotto i tasti di Android.
    // Getter @Composable in questa versione di Compose: va letto qui,
    // non dentro un lambda non-composable.
    val navigationBars = WindowInsets.navigationBars
    val navBarBottomDp = with(density) { navigationBars.getBottom(this).toDp() }
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val dragEdgeThresholdPx = with(density) { 72.dp.toPx() }
    val dragAutoScrollStepPx = with(density) { 8.dp.toPx() }
    // Hit slop dei chip: 16.dp verticale / 8.dp orizzontale (coordinate Root).
    val chipHitSlopHorizontalPx = with(density) { 8.dp.toPx() }
    val chipHitSlopVerticalPx = with(density) { 16.dp.toPx() }

    // Auto-scroll orizzontale della riga chip mentre si trascina: se il
    // dito resta entro 72.dp dai bordi, la LazyRow scorre lentamente in
    // quella direzione; tornando al centro lo scroll si ferma subito.
    // A ogni passo l'hover viene ricalcolato sui bounds aggiornati dei chip.
    LaunchedEffect(dragState.draggingId) {
        while (dragState.draggingId != null) {
            val fingerX = dragState.dragPosition.x
            val step = when {
                fingerX < dragEdgeThresholdPx -> -dragAutoScrollStepPx
                fingerX > screenWidthPx - dragEdgeThresholdPx -> dragAutoScrollStepPx
                else -> 0f
            }
            if (step != 0f) {
                chipListState.scrollBy(step)
                dragState.hoveredWorkspace = hoveredWorkspaceFor(
                    position = dragState.dragPosition,
                    bounds = chipBounds,
                    horizontalSlopPx = chipHitSlopHorizontalPx,
                    verticalSlopPx = chipHitSlopVerticalPx
                )
            }
            delay(16)
        }
    }

    var selectionMode by remember { mutableStateOf(false) }
    var showDeleteSelected by remember { mutableStateOf(false) }
    val exitSelection = {
        selectionMode = false
        viewModel.clearSelection()
    }
    var documentToRename by remember { mutableStateOf<DocumentEntity?>(null) }
    var documentToDelete by remember { mutableStateOf<DocumentEntity?>(null) }
    var documentForActions by remember { mutableStateOf<DocumentEntity?>(null) }
    var moveTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var newWorkspaceTarget by remember { mutableStateOf<DocumentEntity?>(null) }
    var showCreateWorkspace by remember { mutableStateOf(false) }
    var renameWorkspaceTarget by remember { mutableStateOf<String?>(null) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var pendingSaveDocument by remember { mutableStateOf<DocumentEntity?>(null) }
    var lockedGate by remember { mutableStateOf<LockedGate?>(null) }

    // Aree bloccate ricaricate a ogni ripresa (es. ritorno da Impostazioni,
    // dove i toggle possono essere cambiati).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.refreshLockedWorkspaces()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Se l'area selezionata risulta bloccata (bloccata in Impostazioni
    // mentre eravamo qui, oppure sblocco scaduto in background) i
    // documenti non devono restare visibili senza biometria/PIN:
    // torna a "Tutti" e richiedi lo sblocco.
    LaunchedEffect(uiState.lockedWorkspaces, uiState.selectedFolder) {
        val folder = uiState.selectedFolder
        if (folder != HomeViewModel.FOLDER_ALL &&
            uiState.lockedWorkspaces.any { it.equals(folder, ignoreCase = true) } &&
            !AppLockSession.isWorkspaceUnlocked(folder)
        ) {
            viewModel.onFolderSelected(HomeViewModel.FOLDER_ALL)
            lockedGate = LockedGate.Folder(folder)
        }
    }

    fun isLockedWorkspace(name: String): Boolean =
        name != HomeViewModel.FOLDER_ALL &&
            uiState.lockedWorkspaces.any { it.equals(name, ignoreCase = true) } &&
            !AppLockSession.isWorkspaceUnlocked(name)

    fun openFolder(folder: String) {
        if (isLockedWorkspace(folder)) lockedGate = LockedGate.Folder(folder)
        else viewModel.onFolderSelected(folder)
    }

    fun openDocument(id: Long, edit: Boolean) {
        val document = uiState.documents.firstOrNull { it.id == id }
        val workspace = document?.workspace?.takeIf { it.isNotBlank() } ?: document?.folder
        if (workspace != null && isLockedWorkspace(workspace)) {
            lockedGate = LockedGate.Document(id, edit)
        } else if (edit) {
            onDocumentEdit(id)
        } else {
            onDocumentClick(id)
        }
    }

    val saveToPhoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val document = pendingSaveDocument
        pendingSaveDocument = null
        if (uri != null && document != null) viewModel.savePdfToUri(document, uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val file = withContext(Dispatchers.IO) {
                    copyUriToPendingFile(context, uri, viewModelRepository(context))
                }
                if (file != null) onImport(file) else {
                    snackbarHostState.showSnackbar(context.getString(R.string.cannot_read_image))
                }
            }
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { snackbarHostState.showSnackbar(it) }
    }

    LaunchedEffect(pendingSaveDocument) {
        pendingSaveDocument?.let { saveToPhoneLauncher.launch("${it.title}.pdf") }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.selected_count, uiState.selectedIds.size, uiState.selectedIds.size)) },
                    navigationIcon = {
                        IconButton(onClick = exitSelection) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.exit_selection))
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.selectAll(uiState.documents.map { it.id }) }
                        ) {
                            Icon(Icons.Outlined.SelectAll, contentDescription = stringResource(R.string.select_all))
                        }
                        IconButton(
                            onClick = {
                                // Come per l'eliminazione: flag locale subito,
                                // mergeSelected() legge gli id da selectionFlow
                                // e svuota la selezione solo a successo.
                                selectionMode = false
                                viewModel.mergeSelected()
                            },
                            enabled = uiState.selectedIds.size >= 2
                        ) {
                            Icon(
                                Icons.Outlined.CallMerge,
                                contentDescription = stringResource(R.string.merge_pdf)
                            )
                        }
                        IconButton(
                            onClick = { showDeleteSelected = true },
                            enabled = uiState.selectedIds.isNotEmpty()
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.delete_selected),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold) },
                    actions = {
                        if (uiState.isExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        IconButton(onClick = { selectionMode = true }) {
                            Icon(Icons.Outlined.Checklist, contentDescription = stringResource(R.string.select))
                        }
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                        }
                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(Icons.Filled.Sort, contentDescription = stringResource(R.string.sort))
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                DocumentSortOrder.values().forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(sortLabelRes(order))) },
                                        leadingIcon = {
                                            if (uiState.sortOrder == order) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            } else {
                                                Spacer(Modifier.size(18.dp))
                                            }
                                        },
                                        onClick = {
                                            sortMenuExpanded = false
                                            viewModel.onSortSelected(order)
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            // Barra inferiore compatta (64.dp) al posto dei 3 FAB giganti:
            // la griglia resta completamente libera. Lo sfondo del Surface
            // si estende fino al bordo inferiore dello schermo; solo la
            // Row interna si solleva con navigationBarsPadding(), cosi' i
            // pulsanti restano sopra i tasti di sistema e la striscia
            // sotto resta pulita e opaca.
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                // navigationBarsPadding() PRIMA di height(): il padding
                // dei tasti di sistema resta sotto e i 72.dp della riga
                // con le icone non vengono mai sottraiti.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(72.dp)
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BottomAction(
                        icon = Icons.Outlined.PhotoLibrary,
                        label = R.string.gallery,
                        highlighted = false,
                        onClick = {
                            importLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    BottomAction(
                        icon = Icons.Outlined.DocumentScanner,
                        label = R.string.scan,
                        highlighted = true,
                        onClick = onNewScan,
                        modifier = Modifier.weight(1f)
                    )
                    BottomAction(
                        icon = Icons.Outlined.Badge,
                        label = R.string.id_documents,
                        highlighted = false,
                        onClick = onIdCardScan,
                        modifier = Modifier.weight(1f)
                    )
                    BottomAction(
                        icon = Icons.Outlined.QrCode2,
                        label = R.string.qr_codes,
                        highlighted = false,
                        onClick = onBarcodeScan,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding)
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(
                value = uiState.query,
                onValueChange = viewModel::onQueryChanged,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChanged("") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.clear_search))
                        }
                    }
                },
                placeholder = { Text(stringResource(R.string.search_documents)) },
                shape = RoundedCornerShape(16.dp),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            // Chip di sezione: sono anche i drop target del drag & drop.
            // (Il banner di guida e' un overlay sopra la barra di ricerca:
            // vedi sotto, fuori dalla Column, cosi' i boundsInRoot dei chip
            // non cambiano mai quando il drag inizia o finisce.)
            LazyRow(
                state = chipListState,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(listOf(HomeViewModel.FOLDER_ALL) + uiState.workspaces) { folder ->
                    // Hover solo durante un drag attivo: dragPosition dentro i
                    // boundsInRoot del chip (chipBounds) e draggingId != null.
                    val isHovered = dragState.draggingId != null &&
                        dragState.hoveredWorkspace == folder
                    val animatedScale by animateFloatAsState(
                        targetValue = if (isHovered) 1.08f else 1f,
                        animationSpec = tween(durationMillis = 150),
                        label = "chipHoverScale"
                    )
                    // Long-press su un chip (tranne "Tutti"): rinomina l'area.
                    Box(Modifier.combinedClickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                        onLongClick = {
                            if (folder != HomeViewModel.FOLDER_ALL) {
                                renameWorkspaceTarget = folder
                            }
                        }
                    )) {
                    FilterChip(
                        selected = uiState.selectedFolder == folder || isHovered,
                        onClick = { openFolder(folder) },
                        label = { Text(workspaceDisplayName(folder)) },
                        colors = if (isHovered) {
                            FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                labelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        } else {
                            FilterChipDefaults.filterChipColors()
                        },
                        border = if (isHovered) {
                            // Bordo spesso e luminoso (segui la forma pill del chip).
                            BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        },
                        modifier = Modifier
                            .graphicsLayer {
                                scaleX = animatedScale
                                scaleY = animatedScale
                            }
                            .onGloballyPositioned { coordinates ->
                                if (folder != HomeViewModel.FOLDER_ALL) {
                                    chipBounds[folder] = coordinates.boundsInRoot()
                                }
                            }
                    )
                    }
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = { showCreateWorkspace = true },
                        label = { Text(stringResource(R.string.add_new_workspace)) }
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            if (uiState.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (uiState.documents.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Filled.Image,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (uiState.query.isNotBlank()) stringResource(R.string.empty_no_results, uiState.query)
                            else stringResource(R.string.empty_no_documents),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            stringResource(R.string.empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 84.dp + navBarBottomDp)
                ) {
                    items(uiState.documents, key = { it.id }) { document ->
                        DocumentCard(
                            document = document,
                            dragState = dragState,
                            chipBounds = chipBounds,
                            isSelectionMode = selectionMode,
                            isSelected = document.id in uiState.selectedIds,
                            onToggleSelection = { viewModel.toggleSelection(document.id) },
                            onClick = { openDocument(document.id, edit = false) },
                            onEdit = { openDocument(document.id, edit = true) },
                            onRename = { documentToRename = document },
                            onDelete = { documentToDelete = document },
                            onExport = { viewModel.exportAndShare(document) },
                            onMove = { doc, workspace -> viewModel.moveDocument(doc, workspace) },
                            onMoveRequest = { moveTarget = it },
                            onSaveToPhone = { pendingSaveDocument = it },
                            onLongPress = {
                                selectionMode = true
                                viewModel.toggleSelection(it.id)
                            }
                        )
                    }
                }
            }
        }

        // Banner guida in overlay: visibile SOLO durante il drag
        // (draggingId != null), a riposo non occupa alcuno spazio.
        // Sovrapposto alla barra di ricerca in alto: la Column (e quindi
        // la LazyRow dei chip) resta immobile e i boundsInRoot non cambiano.
        if (dragState.draggingId != null) {
            androidx.compose.material3.Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(40.dp)
            ) {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = dragState.hoveredWorkspace?.let {
                            stringResource(R.string.drop_in, it)
                        } ?: stringResource(R.string.drag_to_workspace),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                    )
                }
            }
        }
        }
    }

    if (showDeleteSelected) {
        val count = uiState.selectedIds.size
        AlertDialog(
            onDismissRequest = { showDeleteSelected = false },
            title = { Text(pluralStringResource(R.plurals.delete_selected_question, count, count)) },
            text = {
                Text(
stringResource(R.string.delete_selected_message)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteSelected = false
                        // Solo la flag locale: deleteSelected() legge gli id
                        // da selectionFlow e li svuota a fine eliminazione.
                        selectionMode = false
                        viewModel.deleteSelected()
                    }
                ) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelected = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    documentToRename?.let { document ->
        var draft by remember(document.id) { mutableStateOf(document.title) }
        AlertDialog(
            onDismissRequest = { documentToRename = null },
            title = { Text(stringResource(R.string.rename_document)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.title)) }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameDocument(document.id, draft)
                    documentToRename = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { documentToRename = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    documentToDelete?.let { document ->
        AlertDialog(
            onDismissRequest = { documentToDelete = null },
            title = { Text(stringResource(R.string.delete_document_title)) },
            text = {
                Text(
                    if (document.pageCount == 1) {
                        stringResource(R.string.delete_document_one_page, document.title)
                    } else {
                        stringResource(R.string.delete_document_many_pages, document.title, document.pageCount)
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteDocument(document)
                        documentToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { documentToDelete = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    // Menu contestuale da pressione prolungata.
    documentForActions?.let { document ->
        ModalBottomSheet(onDismissRequest = { documentForActions = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    document.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                Box(Modifier.clickable {
                    documentForActions = null
                    documentToRename = document
                }.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.edit_rename)) },
                        leadingContent = { Icon(Icons.Filled.Edit, contentDescription = null) }
                    )
                }
                Box(Modifier.clickable {
                    documentForActions = null
                    moveTarget = document
                }.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.move_to_workspace)) },
                        leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) }
                    )
                }
                Box(Modifier.clickable {
                    documentForActions = null
                    viewModel.exportAndShare(document)
                }.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.export_share)) },
                        leadingContent = { Icon(Icons.Filled.Share, contentDescription = null) }
                    )
                }
                Box(Modifier.clickable {
                    documentForActions = null
                    pendingSaveDocument = document
                }.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.save_to_phone)) },
                        leadingContent = { Icon(Icons.Filled.Download, contentDescription = null) }
                    )
                }
                Box(Modifier.clickable {
                    documentForActions = null
                    documentToDelete = document
                }.fillMaxWidth()) {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                        },
                        leadingContent = {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    )
                }
            }
        }
    }

    // Selettore rapido dell'area di lavoro (alternativa al drag & drop).
    moveTarget?.let { document ->
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text(stringResource(R.string.move_to_workspace)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    uiState.workspaces.forEach { workspace ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    moveTarget = null
                                    viewModel.moveDocument(document, workspace)
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            RadioButton(
                                selected = document.workspace == workspace || document.folder == workspace,
                                onClick = null
                            )
                            Text(workspaceDisplayName(workspace))
                        }
                    }
                    TextButton(onClick = { newWorkspaceTarget = document; moveTarget = null }) {
                        Text(stringResource(R.string.add_new_workspace))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveTarget = null }) { Text(stringResource(R.string.cancel)) }
            },
            dismissButton = {}
        )
    }

    val existingWorkspaces = uiState.workspaces.map {
        WorkspaceNameValidator.ExistingWorkspace(
            displayName = it,
            folderName = WorkspaceNameValidator.folderNameFor(it)
        )
    }

    newWorkspaceTarget?.let { document ->
        WorkspaceNameDialog(
            title = stringResource(R.string.new_workspace),
            initialValue = "",
            existing = existingWorkspaces,
            isRename = false,
            confirmLabel = stringResource(R.string.create_and_move),
            onDismiss = { newWorkspaceTarget = null },
            onConfirm = { name ->
                newWorkspaceTarget = null
                viewModel.createWorkspaceAndMove(document, name)
            }
        )
    }

    if (showCreateWorkspace) {
        WorkspaceNameDialog(
            title = stringResource(R.string.new_workspace),
            initialValue = "",
            existing = existingWorkspaces,
            isRename = false,
            confirmLabel = stringResource(R.string.create),
            onDismiss = { showCreateWorkspace = false },
            onConfirm = { name ->
                showCreateWorkspace = false
                viewModel.createWorkspace(name)
            }
        )
    }

    renameWorkspaceTarget?.let { oldName ->
        WorkspaceNameDialog(
            title = stringResource(R.string.rename_workspace),
            initialValue = oldName,
            existing = existingWorkspaces.filter { it.displayName != oldName },
            isRename = true,
            oldFolderName = WorkspaceNameValidator.folderNameFor(oldName),
            onDismiss = { renameWorkspaceTarget = null },
            onConfirm = { newName ->
                renameWorkspaceTarget = null
                viewModel.renameWorkspaceByDisplayName(oldName, newName)
            }
        )
    }

    // Area bloccata: sblocco biometria/PIN prima di mostrare documenti.
    lockedGate?.let { gate ->
        val workspace = when (gate) {
            is LockedGate.Folder -> gate.workspace
            is LockedGate.Document -> uiState.documents.firstOrNull { it.id == gate.documentId }
                ?.workspace?.takeIf { it.isNotBlank() }
                ?: uiState.documents.firstOrNull { it.id == gate.documentId }?.folder
                ?: HomeViewModel.FOLDER_ALL
        }
        BiometricUnlockDialog(
            visible = true,
            title = stringResource(R.string.unlock_workspace, workspaceDisplayName(workspace)),
            onSuccess = {
                AppLockSession.unlockWorkspace(workspace)
                lockedGate = null
                when (gate) {
                    is LockedGate.Folder -> viewModel.onFolderSelected(gate.workspace)
                    is LockedGate.Document ->
                        if (gate.edit) onDocumentEdit(gate.documentId) else onDocumentClick(gate.documentId)
                }
            },
            onDismiss = { lockedGate = null }
        )
    }
}

/** Singola azione della barra inferiore compatta (icona + etichetta). */
@Composable
private fun BottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    @androidx.annotation.StringRes label: Int,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (highlighted) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxHeight()
            .clickable(onClick = onClick)
    ) {
        // Zona icona di altezza FISSA per tutte le voci: prima la pillola
        // evidenziata (icona 26.dp + padding 6.dp = 38.dp) spingeva
        // icona ed etichetta fuori allineamento rispetto alle altre
        // (icona nuda 24.dp). Ora il contenuto e' centrato nello stesso
        // Box e le etichette partono tutte dalla stessa riga.
        Box(
            modifier = Modifier
                .size(38.dp)
                .then(
                    if (highlighted) {
                        Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(6.dp)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            // Stessa dimensione per tutte le voci: prima le non evidenziate
            // erano 24.dp contro i 26.dp di Scansiona e Galleria (glyph gia'
            // piu' "vuoto") sembrava piu' piccola / fuori riga.
            Icon(
                icon, contentDescription = stringResource(label), tint = tint,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DocumentCard(
    document: DocumentEntity,
    dragState: HomeDragState,
    chipBounds: Map<String, Rect>,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelection: () -> Unit = {},
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onMove: (DocumentEntity, String) -> Unit,
    onMoveRequest: (DocumentEntity) -> Unit,
    onSaveToPhone: (DocumentEntity) -> Unit,
    onLongPress: (DocumentEntity) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    // LayoutCoordinates dello stesso nodo del pointerInput (dopo l'.offset):
    // `localToRoot(change.position)` da' sempre la posizione Root del dito,
    // senza sommare offset del contenitore misurati in un altro frame.
    var cardLayoutCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var dragStartRootPosition by remember { mutableStateOf<Offset?>(null) }
    var dragStartLocal by remember { mutableStateOf<Offset?>(null) }
    var localPosition by remember { mutableStateOf<Offset?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    val chipBoundsState = rememberUpdatedState(chipBounds)
    val hapticFeedback = LocalHapticFeedback.current
    val cardDensity = LocalDensity.current
    val chipHitSlopHorizontalPx = with(cardDensity) { 8.dp.toPx() }
    val chipHitSlopVerticalPx = with(cardDensity) { 16.dp.toPx() }
    val isCardDragging = dragState.draggingId == document.id

    Card(
        // In modalita' selezione il click alterna la spunta, non apre il documento.
        onClick = if (isSelectionMode) onToggleSelection else onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = if (isCardDragging) CardDefaults.cardElevation(12.dp)
        else CardDefaults.cardElevation(0.dp),
        border = if (isCardDragging || isSelected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        modifier = Modifier
            .offset {
                if (isCardDragging) {
                    androidx.compose.ui.unit.IntOffset(
                        dragState.dragOffset.x.roundToInt(),
                        dragState.dragOffset.y.roundToInt()
                    )
                } else {
                    androidx.compose.ui.unit.IntOffset.Zero
                }
            }
            // Dopo l'.offset, nello stesso frame del pointerInput sottostante.
            .onGloballyPositioned { coordinates ->
                cardLayoutCoordinates = coordinates
            }
            .graphicsLayer {
                // Card "sollevata" durante il drag: semi-trasparente e ingrandita.
                alpha = if (isCardDragging) 0.65f else 1f
                scaleX = if (isCardDragging) 1.03f else 1f
                scaleY = if (isCardDragging) 1.03f else 1f
            }
            .then(
                if (isSelectionMode) Modifier else Modifier.pointerInput(document.id) {
                    detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        dragStartLocal = offset
                        localPosition = offset
                        isDragging = false
                        // Ancora Root all'inizio del gesto (offset = 0): fallback
                        // se le coordinate non fossero attaccate durante il drag.
                        dragStartRootPosition = cardLayoutCoordinates
                            ?.takeIf { it.isAttached }
                            ?.localToRoot(offset)
                    },
                    onDrag = { change, dragAmount ->
                        val newLocal = (localPosition ?: change.position) + dragAmount
                        localPosition = newLocal
                        val start = dragStartLocal ?: newLocal
                        val total = newLocal - start
                        // Sotto soglia: e' una pressione prolungata, non un drag:
                        // draggingId resta null (niente banner/feedback).
                        if (!isDragging && total.getDistance() < 20f) return@detectDragGesturesAfterLongPress
                        isDragging = true
                        change.consume()
                        dragState.draggingId = document.id
                        dragState.dragOffset = total
                        // Stesso sistema di coordinate dei chip (Root):
                        // localToRoot sulla posizione corrente del puntatore.
                        val fingerGlobal = cardLayoutCoordinates
                            ?.takeIf { it.isAttached }
                            ?.localToRoot(change.position)
                            ?: dragStartRootPosition?.let { it + total }
                            ?: Offset.Zero
                        dragState.dragPosition = fingerGlobal
                        dragState.hoveredWorkspace = hoveredWorkspaceFor(
                            position = fingerGlobal,
                            bounds = chipBoundsState.value,
                            horizontalSlopPx = chipHitSlopHorizontalPx,
                            verticalSlopPx = chipHitSlopVerticalPx
                        )
                    },
                    onDragEnd = {
                        val hovered = dragState.hoveredWorkspace
                        val wasDragging = isDragging
                        dragState.reset()
                        isDragging = false
                        dragStartLocal = null
                        dragStartRootPosition = null
                        localPosition = null
                        if (wasDragging && hovered != null &&
                            hovered != document.workspace && hovered != document.folder
                        ) {
                            // Feedback aptico al rilascio sul chip evidenziato,
                            // oltre alla Snackbar di conferma della Home.
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            onMove(document, hovered)
                        } else if (!wasDragging) {
                            // Pressione prolungata senza movimento: menu contestuale.
                            onLongPress(document)
                        }
                    },
                    onDragCancel = {
                        dragState.reset()
                        isDragging = false
                        dragStartLocal = null
                        dragStartRootPosition = null
                        localPosition = null
                    }
                    )
                }
            )
    ) {
        Column {
            Box {
                DocumentThumbnail(
                    path = document.thumbnailPath,
                    contentDescription = document.title,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isSelectionMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelection() },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                    )
                } else {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.document_actions),
                        tint = Color.White
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    // In cima: modifica (editor/dettaglio multipagina).
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit)) },
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = { menuExpanded = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menuExpanded = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.move_to_workspace)) },
                        leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                        onClick = { menuExpanded = false; onMoveRequest(document) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.export_and_share_pdf)) },
                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                        onClick = { menuExpanded = false; onExport() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.save_to_phone)) },
                        leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                        onClick = { menuExpanded = false; onSaveToPhone(document) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
                }
            }
            Column(Modifier.padding(12.dp)) {
                Text(
                    text = document.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = formatDate(document.updatedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${pluralStringResource(R.plurals.pages_count, document.pageCount, document.pageCount)} · ${workspaceDisplayName(document.workspace.ifBlank { document.folder })}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (document.tags.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = document.tags,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (document.totalSizeBytes > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatFileSize(document.totalSizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Nome mostrato per un'area: "Tutti" + predefinite localizzate. */
@Composable
private fun workspaceDisplayName(folder: String): String =
    if (folder == HomeViewModel.FOLDER_ALL) stringResource(R.string.all)
    else io.github.gentuser.folio.ui.components.workspaceDisplayName(folder)

private fun sortLabelRes(order: DocumentSortOrder): Int = when (order) {
    DocumentSortOrder.RECENT -> R.string.sort_recent
    DocumentSortOrder.ALPHABETICAL -> R.string.sort_alphabetical
    DocumentSortOrder.SIZE -> R.string.sort_size
}

/** Copia l'immagine scelta (content://) in filesDir/scans/pending, pronta per il crop. */
private suspend fun copyUriToPendingFile(
    context: Context,
    uri: android.net.Uri,
    repository: DocumentRepository
): File? = withContext(Dispatchers.IO) {
    val dest = repository.newPendingFile("jpg")
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: return@withContext null
        dest.takeIf { it.length() > 0 }
    } catch (e: Exception) {
        dest.delete()
        null
    }
}

private fun viewModelRepository(context: Context): DocumentRepository =
    DocumentRepository(context.applicationContext)
