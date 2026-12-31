@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.ui.components.DocumentThumbnail
import io.github.gentuser.folio.ui.components.UnsavedChangesDialog
import io.github.gentuser.folio.ui.components.formatDate
import io.github.gentuser.folio.ui.components.labelRes
import io.github.gentuser.folio.ui.components.pluralStringResource
import kotlin.math.roundToInt

/**
 * Vista a griglia delle pagine di un documento gia' salvato:
 * - riordino con long-press + drag & drop (persistito via [DocumentDetailViewModel.reorderPageTo]);
 * - rotazione di 90° e eliminazione singola (con conferma) da icone overlay;
 * - card "Aggiungi pagina" in coda che apre la fotocamera per la prossima pagina.
 */
@Composable
fun DocumentDetailScreen(
    documentId: Long,
    onBack: () -> Unit,
    onAddPage: (Long) -> Unit,
    viewModel: DocumentDetailViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showRename by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showBulkMenu by remember { mutableStateOf(false) }
    var pageToDelete by remember { mutableStateOf<PageEntity?>(null) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var passwordDraft by remember { mutableStateOf("") }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var pendingDiscardExit by remember { mutableStateOf(false) }

    /** Indietro (sistema o freccia): con rotazioni/aggregazioni non
     *  ancora confermate ("Fatto") chiede conferma; "Salva" conferma,
     *  "Scarta" annulla l'ultima modifica e poi esce. */
    fun requestExit() {
        if (viewModel.canUndo.value) {
            showUnsavedDialog = true
        } else {
            onBack()
        }
    }

    BackHandler { requestExit() }

    // Dopo uno scarto riuscito (canUndo torna false) completa l'uscita.
    LaunchedEffect(canUndo) {
        if (pendingDiscardExit && !canUndo) {
            pendingDiscardExit = false
            onBack()
        }
    }

    // Stato del drag & drop sulla griglia: rettangoli delle card in root
    // (per calcolare la destinazione dal puntatore) e offset corrente.
    val pagesState = rememberUpdatedState(uiState.pages)
    val boundsMap = remember { mutableStateMapOf<Long, androidx.compose.ui.geometry.Rect>() }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var dragStartOffset by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var hoveredIndex by remember { mutableStateOf<Int?>(null) }

    fun resetDrag() {
        draggingId = null
        dragOffset = androidx.compose.ui.geometry.Offset.Zero
        dragStartOffset = androidx.compose.ui.geometry.Offset.Zero
        hoveredIndex = null
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { snackbarHostState.showSnackbar(it) }
    }

    // Ultima pagina eliminata: il documento non esiste piu', torna alla Home.
    LaunchedEffect(viewModel) {
        viewModel.documentDeleted.collect { onBack() }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        uiState.document?.title ?: stringResource(R.string.document_fallback),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { requestExit() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { showRename = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.rename))
                    }
                    IconButton(onClick = { showExportMenu = true }) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.export_pdf))
                    }
                    DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                        PdfQuality.values().forEach { quality ->
                            DropdownMenuItem(
                                text = { Text(stringResource(quality.labelRes())) },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportAndShare(quality)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.export_protected)) },
                            onClick = {
                                showExportMenu = false
                                passwordDraft = ""
                                showPasswordDialog = true
                            }
                        )
                    }
                    // Fine: conferma le modifiche (scarta lo snapshot di
                    // annullamento, cosi' diventano definitive) ed esce.
                    TextButton(
                        onClick = {
                            viewModel.commitChanges()
                            onBack()
                        }
                    ) {
                        Text(
                            stringResource(R.string.done),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    // Menu azioni di massa: rotazione globale e aggregazione
                    // a due a due / a quattro a quattro pagine per foglio.
                    IconButton(onClick = { showBulkMenu = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.more_actions)
                        )
                    }
                    DropdownMenu(
                        expanded = showBulkMenu,
                        onDismissRequest = { showBulkMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rotate_all_clockwise)) },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.RotateRight,
                                    contentDescription = null
                                )
                            },
                            enabled = uiState.pages.isNotEmpty(),
                            onClick = {
                                showBulkMenu = false
                                viewModel.rotateAllPages(90)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rotate_all_counterclockwise)) },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.RotateRight,
                                    contentDescription = null,
                                    modifier = Modifier.graphicsLayer(rotationZ = 180f)
                                )
                            },
                            enabled = uiState.pages.isNotEmpty(),
                            onClick = {
                                showBulkMenu = false
                                viewModel.rotateAllPages(-90)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.aggregate_two)) },
                            enabled = uiState.pages.size >= 2,
                            onClick = {
                                showBulkMenu = false
                                viewModel.aggregatePages(2)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.aggregate_four)) },
                            enabled = uiState.pages.size >= 4,
                            onClick = {
                                showBulkMenu = false
                                viewModel.aggregatePages(4)
                            }
                        )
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
            if (uiState.isExporting) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp), strokeWidth = 2.dp
                    )
                    Spacer(Modifier.padding(6.dp))
                    Text(stringResource(R.string.generating_pdf))
                }
            }
            uiState.document?.let { document ->
                Text(
                    "${pluralStringResource(R.plurals.pages_count, document.pageCount, document.pageCount)} · ${io.github.gentuser.folio.ui.components.workspaceDisplayName(document.folder)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Text(
                    formatDate(document.updatedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            if (canUndo) {
                OutlinedButton(
                    onClick = { viewModel.undoLastChange() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Icon(
                        Icons.Outlined.Undo,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.padding(4.dp))
                    Text(
                        stringResource(R.string.undo_changes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (uiState.pages.isNotEmpty()) {
                Text(
                    stringResource(R.string.drag_to_reorder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(8.dp))
            }
            if (uiState.pages.isEmpty() && !uiState.isLoading) {
                Text(
                    stringResource(R.string.empty_document_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, bottom = 16.dp
                ),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(uiState.pages, key = { _, page -> page.id }) { index, page ->
                    PageGridCard(
                        page = page,
                        pageNumber = index + 1,
                        isDragging = draggingId == page.id,
                        isHoveredTarget = draggingId != null && hoveredIndex == index && draggingId != page.id,
                        dragOffset = if (draggingId == page.id) dragOffset else androidx.compose.ui.geometry.Offset.Zero,
                        onBounds = { rect -> boundsMap[page.id] = rect },
                        onDragStart = { initialOffset ->
                            draggingId = page.id
                            dragOffset = androidx.compose.ui.geometry.Offset.Zero
                            dragStartOffset = initialOffset
                            hoveredIndex = null
                        },
                        onDrag = { amount ->
                            dragOffset += amount
                            val bounds = boundsMap[page.id]
                            if (bounds != null) {
                                val pointer = bounds.topLeft + dragStartOffset + dragOffset
                                hoveredIndex = boundsMap.entries
                                    .firstOrNull { (_, rect) -> pointer in rect }
                                    ?.key?.let { id -> pagesState.value.indexOfFirst { it.id == id } }
                                    ?.takeIf { it >= 0 }
                            }
                        },
                        onDragEnd = {
                            val dragged = draggingId
                            val target = hoveredIndex
                            resetDrag()
                            if (dragged != null && target != null) {
                                viewModel.reorderPageTo(dragged, target)
                            }
                        },
                        onDragCancel = { resetDrag() },
                        onRotate = { viewModel.rotatePage(page) },
                        // Mai rimozione diretta: prima la conferma.
                        onDelete = { pageToDelete = page }
                    )
                }
                // Card in coda: nuova pagina (fotocamera -> editor -> append).
                item(key = "add-page") {
                    Card(
                        modifier = Modifier.fillMaxWidth().aspectRatio(0.72f),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        ),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                        onClick = { onAddPage(documentId) }
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.add_page_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    val renameTarget = uiState.document
    if (showRename && renameTarget != null) {
        var draft by remember(renameTarget.id) { mutableStateOf(renameTarget.title) }
        AlertDialog(
            onDismissRequest = { showRename = false },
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
                    viewModel.renameDocument(draft)
                    showRename = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (showPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showPasswordDialog = false },
            title = { Text(stringResource(R.string.protect_with_password)) },
            text = {
                OutlinedTextField(
                    value = passwordDraft,
                    onValueChange = { passwordDraft = it },
                    label = { Text(stringResource(R.string.pdf_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val pwd = passwordDraft.trim().takeIf { it.isNotEmpty() }
                    showPasswordDialog = false
                    if (pwd != null) viewModel.exportAndShare(PdfQuality.MEDIUM, password = pwd)
                }) { Text(stringResource(R.string.export_pdf)) }
            },
            dismissButton = { TextButton(onClick = { showPasswordDialog = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (showUnsavedDialog) {
        // Tre azioni: "Annulla uscita" resta nel dettaglio, "Scarta"
        // annulla l'ultima modifica ed esce, "Salva" conferma ed esce.
        UnsavedChangesDialog(
            onDismiss = { showUnsavedDialog = false },
            onSave = {
                showUnsavedDialog = false
                viewModel.commitChanges()
                onBack()
            },
            onDiscard = {
                showUnsavedDialog = false
                pendingDiscardExit = true
                viewModel.undoLastChange()
            }
        )
    }

    pageToDelete?.let { page ->
        // Numero visibile (1-based) nella lista ordinata, non pageIndex+1:
        // resta coerente anche dopo eventuali riordini con indici non contigui.
        val pageNumber = uiState.pages.indexOfFirst { it.id == page.id }
            .takeIf { it >= 0 }?.plus(1) ?: page.pageIndex + 1
        AlertDialog(
            onDismissRequest = { pageToDelete = null },
            title = { Text(stringResource(if (uiState.pages.size == 1) R.string.delete_only_page_title else R.string.delete_page_title)) },
            text = {
                Text(if (uiState.pages.size == 1) stringResource(R.string.delete_only_page_message) else stringResource(R.string.delete_page_message, pageNumber))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deletePage(page)
                        pageToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { pageToDelete = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

/**
 * Testi del dialog di conferma eliminazione pagina, in base al numero
 * totale di pagine del documento (`pages.size`): con un'unica pagina
 * l'eliminazione rimuove anche il documento padre; con piu' pagine
 * le altre restano invariate.
 */
fun deletePageDialogTitle(pageCount: Int): String =
    if (pageCount == 1) "Eliminare l'unica pagina?" else "Eliminare questa pagina?"

fun deletePageDialogMessage(pageCount: Int, pageNumber: Int): String =
    if (pageCount == 1) {
        "Questa è l'unica pagina del documento. Eliminandola verrà eliminato l'intero documento."
    } else {
        "Eliminare la pagina $pageNumber? Le altre pagine del documento resteranno invariate."
    }

@Composable
private fun PageGridCard(
    page: PageEntity,
    pageNumber: Int,
    isDragging: Boolean,
    isHoveredTarget: Boolean,
    dragOffset: androidx.compose.ui.geometry.Offset,
    onBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    onDragStart: (androidx.compose.ui.geometry.Offset) -> Unit,
    onDrag: (androidx.compose.ui.geometry.Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onRotate: () -> Unit,
    onDelete: () -> Unit
) {
    val aspect = if (page.widthPx > 0 && page.heightPx > 0) {
        page.widthPx.toFloat() / page.heightPx.toFloat()
    } else {
        0.72f
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                onBounds(coordinates.boundsInRoot())
            }
            .pointerInput(page.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset -> onDragStart(offset) },
                    onDrag = { change, amount ->
                        change.consume()
                        onDrag(amount)
                    },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragCancel
                )
            }
            .graphicsLayer {
                translationX = dragOffset.x
                translationY = dragOffset.y
                if (isDragging) {
                    alpha = 0.85f
                    scaleX = 1.03f
                    scaleY = 1.03f
                }
            }
            .zIndex(if (isDragging) 10f else 0f),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isHoveredTarget) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface
        ),
        border = if (isHoveredTarget) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        else if (isDragging) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        else null
    ) {
        Box {
            // key() sulle dimensioni: dopo una rotazione lo stesso percorso
            // va ricaricato, altrimenti la miniatura resta quella precedente.
            key(page.widthPx to page.heightPx to page.rotationDegrees) {
                DocumentThumbnail(
                    path = page.processedPath,
                    contentDescription = stringResource(R.string.page_number, pageNumber),
                    aspectRatio = aspect,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Text(
                    pageNumber.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // IconButton ha minimo 48dp: Surface cliccabile per cerchi da 36dp.
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    modifier = Modifier.size(36.dp).clickable(onClick = onRotate)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Filled.RotateRight,
                            contentDescription = stringResource(R.string.rotate_90),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    modifier = Modifier.size(36.dp).clickable(onClick = onDelete)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.delete_page),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
        Text(
            "${stringResource(page.filter.labelRes())} · ${stringResource(page.format.labelRes())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
