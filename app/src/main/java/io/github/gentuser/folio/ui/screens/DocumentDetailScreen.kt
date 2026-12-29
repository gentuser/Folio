@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.ui.components.DocumentThumbnail
import io.github.gentuser.folio.ui.components.formatDate

@Composable
fun DocumentDetailScreen(
    documentId: Long,
    onBack: () -> Unit,
    onAddPage: (Long) -> Unit,
    viewModel: DocumentDetailViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showRename by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var pageToDelete by remember { mutableStateOf<PageEntity?>(null) }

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
                        uiState.document?.title ?: "Documento",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    IconButton(onClick = { showRename = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Rinomina")
                    }
                    IconButton(onClick = { showExportMenu = true }) {
                        Icon(Icons.Filled.Share, contentDescription = "Esporta PDF")
                    }
                    DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                        PdfQuality.values().forEach { quality ->
                            DropdownMenuItem(
                                text = { Text("Qualita' ${quality.label}") },
                                onClick = {
                                    showExportMenu = false
                                    viewModel.exportAndShare(quality)
                                }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onAddPage(documentId) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Aggiungi pagina") }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            if (uiState.isExporting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp), strokeWidth = 2.dp
                    )
                    Spacer(Modifier.padding(6.dp))
                    Text("Generazione PDF in corso...")
                }
                Spacer(Modifier.height(12.dp))
            }
            uiState.document?.let { document ->
                Text(
                    "${document.pageCount} ${if (document.pageCount == 1) "pagina" else "pagine"} · ${document.folder}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    formatDate(document.updatedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(16.dp))

            if (uiState.pages.isEmpty() && !uiState.isLoading) {
                Text(
                    "Nessuna pagina. Aggiungi la prima scansione con il pulsante qui sotto.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(uiState.pages, key = { it.id }) { page ->
                    PageRow(
                        page = page,
                        isFirst = page.pageIndex == 0,
                        isLast = page.pageIndex == uiState.pages.lastOrNull()?.pageIndex,
                        onMoveUp = { viewModel.movePage(page, -1) },
                        onMoveDown = { viewModel.movePage(page, 1) },
                        onRotate = { viewModel.rotatePage(page) },
                        // Mai rimozione diretta: prima la conferma.
                        onDelete = { pageToDelete = page }
                    )
                }
            }
        }
    }

    val renameTarget = uiState.document
    if (showRename && renameTarget != null) {
        var draft by remember(renameTarget.id) { mutableStateOf(renameTarget.title) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rinomina documento") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text("Titolo") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameDocument(draft)
                    showRename = false
                }) { Text("Salva") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Annulla") } }
        )
    }

    pageToDelete?.let { page ->
        // Numero visibile (1-based) nella lista ordinata, non pageIndex+1:
        // resta coerente anche dopo eventuali riordini con indici non contigui.
        val pageNumber = uiState.pages.indexOfFirst { it.id == page.id }
            .takeIf { it >= 0 }?.plus(1) ?: page.pageIndex + 1
        AlertDialog(
            onDismissRequest = { pageToDelete = null },
            title = { Text(deletePageDialogTitle(uiState.pages.size)) },
            text = {
                Text(deletePageDialogMessage(uiState.pages.size, pageNumber))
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
                ) { Text("Elimina") }
            },
            dismissButton = { TextButton(onClick = { pageToDelete = null }) { Text("Annulla") } }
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
private fun PageRow(
    page: PageEntity,
    isFirst: Boolean,
    isLast: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRotate: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DocumentThumbnail(
                path = page.processedPath,
                contentDescription = "Pagina ${page.pageIndex + 1}",
                modifier = Modifier.size(width = 72.dp, height = 96.dp)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    "Pagina ${page.pageIndex + 1}",
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${page.filter.label} · ${page.format.label} · ${page.orientation.name.lowercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "${page.widthPx}×${page.heightPx} px",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onMoveUp, enabled = !isFirst) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Sposta su")
                }
                IconButton(onClick = onMoveDown, enabled = !isLast) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Sposta giu'")
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onRotate) {
                    Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Ruota 90 gradi")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Elimina pagina")
                }
            }
        }
    }
}
