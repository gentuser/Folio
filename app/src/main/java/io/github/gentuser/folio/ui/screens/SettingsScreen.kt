@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.data.model.WorkspaceNameValidator
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.ui.components.WorkspaceNameDialog
import io.github.gentuser.folio.ui.components.formatFileSize
import kotlinx.coroutines.launch

/**
 * Impostazioni: sezione "Archivio e Aree di Lavoro" con percorso base e,
 * per ogni area, percorso esatto su disco, numero di documenti e dimensione.
 * I dati vivono in `filesDir` (mai `cacheDir`): gli aggiornamenti dell'APK
 * non li cancellano.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var showImportHint by remember { mutableStateOf(false) }
    val importFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.importFromTree(treeUri)
        }
    }
    var showCreateWorkspace by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DocumentRepository.WorkspaceStat?>(null) }
    var deleteTarget by remember { mutableStateOf<DocumentRepository.WorkspaceStat?>(null) }
    var confirmDeleteAllTarget by remember { mutableStateOf<DocumentRepository.WorkspaceStat?>(null) }
    val existingWorkspaces = uiState.workspaces.map {
        WorkspaceNameValidator.ExistingWorkspace(
            displayName = it.displayName,
            folderName = it.folderName,
            id = it.id
        )
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { snackbarHostState.showSnackbar(it) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Impostazioni") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                }
            )
        }
    ) { padding ->
        if (uiState.isLoading) {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Archivio e Aree di Lavoro",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Percorso base sul dispositivo:",
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    uiState.basePath,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "Documenti e PDF sono salvati in filesDir (persistente tra " +
                        "gli aggiornamenti dell'app); cacheDir e' usata solo per " +
                        "i file temporanei della sessione in corso.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = { showCreateWorkspace = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text("Nuova area di lavoro")
                }
                // Importazione in blocco (es. CamScanner): cartella SAF,
                // nessun permesso MANAGE_EXTERNAL_STORAGE richiesto.
                Card(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showImportHint = true }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Icon(
                            Icons.Outlined.DriveFileMove,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Importa da CamScanner",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Importa in blocco PDF e immagini dalla cartella di esportazione",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                uiState.workspaces.forEach { stat ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stat.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { renameTarget = stat }) {
                                    Icon(
                                        Icons.Outlined.Edit,
                                        contentDescription = "Rinomina area di lavoro"
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(stat.directoryPath))
                                        scope.launch { snackbarHostState.showSnackbar("Percorso copiato") }
                                    }
                                ) {
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = "Copia percorso"
                                    )
                                }
                                // "Generale" (predefinita) non e' eliminabile.
                                if (!stat.displayName.equals("Generale", ignoreCase = true)) {
                                    IconButton(onClick = { deleteTarget = stat }) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = "Elimina area di lavoro",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                            Text(
                                stat.directoryPath,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${stat.documentCount} ${if (stat.documentCount == 1) "documento" else "documenti"} · ${formatFileSize(stat.totalSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }

    if (showImportHint) {
        AlertDialog(
            onDismissRequest = { showImportHint = false },
            title = { Text("Importa da CamScanner") },
            text = {
                Text("Seleziona la cartella CamScanner (es. Documenti/CamScanner o Download). Verranno importati PDF e immagini, saltando i duplicati.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showImportHint = false
                        importFolderLauncher.launch(null)
                    }
                ) { Text("Scegli cartella") }
            },
            dismissButton = {
                TextButton(onClick = { showImportHint = false }) { Text("Annulla") }
            }
        )
    }

    // Avanzamento importazione: non chiudibile finche' non finisce.
    importProgress?.let { progress ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Importazione in corso") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(
                        progress = {
                            if (progress.total > 0) progress.done.toFloat() / progress.total else 0f
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        if (progress.total > 0) {
                            "Importazione ${progress.done} / ${progress.total}..."
                        } else {
                            "Scansione cartella..."
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {}
        )
    }

    if (showCreateWorkspace) {
        WorkspaceNameDialog(
            title = "Nuova area di lavoro",
            initialValue = "",
            existing = existingWorkspaces,
            isRename = false,
            confirmLabel = "Crea",
            onDismiss = { showCreateWorkspace = false },
            onConfirm = { name ->
                showCreateWorkspace = false
                viewModel.createWorkspace(name)
            }
        )
    }

    renameTarget?.let { stat ->
        WorkspaceNameDialog(
            title = "Rinomina area di lavoro",
            initialValue = stat.displayName,
            existing = existingWorkspaces.filter { it.id != stat.id },
            isRename = true,
            oldFolderName = stat.folderName,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                viewModel.renameWorkspace(stat.id, name)
            }
        )
    }

    // Caso A: area vuota -> conferma semplice.
    deleteTarget?.takeIf { it.documentCount == 0 }?.let { stat ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Eliminare \"${stat.displayName}\"?") },
            text = {
                Text("L'area di lavoro è vuota. Eliminandola verrà rimossa anche la relativa cartella su disco.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        viewModel.deleteWorkspace(stat.id, moveToGenerale = false)
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Elimina") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Annulla") }
            }
        )
    }

    // Caso B: area non vuota -> scelta (sposta o elimina tutto).
    deleteTarget?.takeIf { it.documentCount > 0 }?.let { stat ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("L'area \"${stat.displayName}\" non è vuota") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Contiene ${stat.documentCount} documenti. Cosa vuoi fare prima di eliminarla?")
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            deleteTarget = null
                            viewModel.deleteWorkspace(stat.id, moveToGenerale = true)
                        }
                    ) { Text("Sposta tutto in Generale") }
                    TextButton(
                        onClick = {
                            // Seconda conferma obbligatoria prima di eliminare i documenti.
                            confirmDeleteAllTarget = stat
                            deleteTarget = null
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) { Text("Elimina tutti i documenti") }
                    TextButton(onClick = { deleteTarget = null }) { Text("Annulla") }
                }
            },
            confirmButton = {},
            dismissButton = {}
        )
    }

    // Conferma finale obbligatoria per l'eliminazione definitiva.
    confirmDeleteAllTarget?.let { stat ->
        AlertDialog(
            onDismissRequest = { confirmDeleteAllTarget = null },
            title = { Text("Conferma eliminazione definitiva") },
            text = {
                Text(
                    "Stai per eliminare definitivamente l'area \"${stat.displayName}\" e tutti i " +
                        "${stat.documentCount} documenti al suo interno. L'operazione non può essere annullata."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteAllTarget = null
                        viewModel.deleteWorkspace(stat.id, moveToGenerale = false)
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Elimina tutto") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAllTarget = null }) { Text("Annulla") }
            }
        )
    }
}
