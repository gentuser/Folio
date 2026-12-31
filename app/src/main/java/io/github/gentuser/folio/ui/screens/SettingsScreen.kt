@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.model.WorkspaceNameValidator
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.AppLock
import io.github.gentuser.folio.ui.components.BiometricUnlockDialog
import io.github.gentuser.folio.ui.components.biometricAvailable
import io.github.gentuser.folio.ui.components.DocumentThumbnail
import io.github.gentuser.folio.ui.components.PdfQualitySlider
import io.github.gentuser.folio.ui.components.WorkspaceNameDialog
import io.github.gentuser.folio.ui.components.formatFileSize
import io.github.gentuser.folio.ui.components.pluralStringResource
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
    viewModel: SettingsViewModel,
    scanSessionViewModel: ScanSessionViewModel,
    onScanSignature: () -> Unit = {},
    onImportSignature: (java.io.File) -> Unit = {}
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
    var showSignatureHint by remember { mutableStateOf(false) }
    var showDeleteSignatureConfirm by remember { mutableStateOf(false) }
    // Import firma: copia in pending e apre l'editor in modalita'
    // firma (ritaglio + filtro), non elaborazione alla cieca.
    val signatureImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val file = viewModel.copySignatureImport(uri)
                if (file != null) onImportSignature(file)
                else snackbarHostState.showSnackbar(context.getString(R.string.cannot_read_image))
            }
        }
    }
    val signatureExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri -> if (uri != null) viewModel.exportSignature(uri) }
    // Backup cifrato .folio: esportazione via CreateDocument, ripristino
    // via OpenDocument (password richiesta dopo la scelta del file).
    var showBackupExportDialog by remember { mutableStateOf(false) }
    var showBackupImportDialog by remember { mutableStateOf(false) }
    var pendingExportPassword by remember { mutableStateOf<String?>(null) }
    var pendingImportUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = pendingExportPassword
        pendingExportPassword = null
        if (uri != null && password != null) viewModel.exportBackup(uri, password)
    }
    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
            showBackupImportDialog = true
        }
    }
    // Firma salvata in editor: conferma e stato aggiornato.
    val signatureSaved by scanSessionViewModel.signatureSaved.collectAsState()
    LaunchedEffect(signatureSaved) {
        if (signatureSaved) {
            scanSessionViewModel.setSignatureSaved(false)
            viewModel.refresh()
            snackbarHostState.showSnackbar(context.getString(R.string.signature_saved))
        }
    }
    var showCreateWorkspace by remember { mutableStateOf(false) }
    // Qualita' PDF di default (generale, senza documento specifico):
    // lo slider mostra la stima per singola pagina.
    var pdfQuality by remember { mutableStateOf(PdfQuality.MEDIUM) }
    // Stato Compose locale: il pref da solo non ri-compone lo Switch.
    var appLockEnabled by remember { mutableStateOf(AppLock.isEnabled(context)) }
    // Sbloccare un lock (switch OFF) richiede biometria/PIN: il tap non
    // applica subito, apre il prompt e solo il successo sblocca.
    var pendingUnlockWorkspace by remember {
        mutableStateOf<DocumentRepository.WorkspaceStat?>(null)
    }
    var pendingAppLockDisable by remember { mutableStateOf(false) }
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

    /** Condivisione di `signature.png` (trasparente) via FileProvider. */
    fun shareSignature() {
        val file = viewModel.signatureFile() ?: return
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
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
                    stringResource(R.string.archive_and_workspaces),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.base_path),
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    uiState.basePath,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.storage_persistence_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = { showCreateWorkspace = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.new_workspace))
                }
                // Qualita' PDF predefinita: slider a 5 tacche, stima
                // per pagina (nessun documento specifico in contesto).
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            stringResource(R.string.quality_pdf),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        PdfQualitySlider(
                            quality = pdfQuality,
                            onQualityChange = { pdfQuality = it },
                            pageCount = null
                        )
                    }
                }
                // Blocco app (biometria / PIN): disponibile solo se il
                // dispositivo ha credenziali registrate.
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            stringResource(R.string.app_lock_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.app_lock_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LockSwitchRow(
                            checked = appLockEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    appLockEnabled = true
                                    AppLock.setEnabled(context, true)
                                } else {
                                    // Disattivare il blocco app richiede
                                    // biometria/PIN (vedi dialog sotto).
                                    pendingAppLockDisable = true
                                }
                            },
                            enabled = biometricAvailable(context) || !appLockEnabled,
                            label = stringResource(R.string.app_lock_enabled),
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        if (!biometricAvailable(context)) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.app_lock_unavailable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                // Backup cifrato locale .folio (allowBackup resta false).
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            stringResource(R.string.backup_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.backup_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { showBackupExportDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.backup_export)) }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { backupImportLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.backup_import)) }
                    }
                }
                // Firma personale: scattata/importata qui, applicata in
                // modifica e fusa al salvataggio finale.
                Card(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showSignatureHint = true }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(
                                    if (uiState.hasSignature) R.string.edit_signature
                                    else R.string.add_signature
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.signature_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (uiState.hasSignature) {
                            DocumentThumbnail(
                                path = "signature.png",
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .height(48.dp),
                                contentDescription = null
                            )
                        }
                    }
                    if (uiState.hasSignature) {
                        // Esportazione/condivisione della firma salvata
                        // (PNG con sfondo trasparente).
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(
                                start = 12.dp, end = 12.dp, bottom = 12.dp
                            )
                        ) {
                            OutlinedButton(
                                onClick = { signatureExportLauncher.launch("firma.png") },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.export_signature))
                            }
                            OutlinedButton(
                                onClick = { shareSignature() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.share_signature))
                            }
                        }
                    }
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
                                stringResource(R.string.import_from_folder),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                stringResource(R.string.import_from_folder_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                // Lingua: "" segue il sistema, altrimenti tag BCP 47.
                // La scelta viene applicata da FolioApplication al riavvio
                // dell'Activity (recreate).
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            stringResource(R.string.language),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val prefs = context.getSharedPreferences(
                            io.github.gentuser.folio.FolioApplication.PREFS_NAME,
                            android.content.Context.MODE_PRIVATE
                        )
                        var selectedLanguage by remember {
                            mutableStateOf(prefs.getString(io.github.gentuser.folio.FolioApplication.PREF_LANGUAGE, "") ?: "")
                        }
                        listOf(
                            "" to stringResource(R.string.language_system),
                            "it" to "Italiano",
                            "en" to "English",
                            "fr" to "Français",
                            "es" to "Español",
                            "pt" to "Português",
                            "de" to "Deutsch"
                        ).forEach { (tag, name) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (selectedLanguage != tag) {
                                            selectedLanguage = tag
                                            // commit() sincrono: il recreate() immediato
                                            // deve leggere gia' la nuova preferenza.
                                            prefs.edit()
                                                .putString(
                                                    io.github.gentuser.folio.FolioApplication.PREF_LANGUAGE,
                                                    tag
                                                )
                                                .commit()
                                            (context as? android.app.Activity)?.recreate()
                                        }
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                androidx.compose.material3.RadioButton(
                                    selected = selectedLanguage == tag,
                                    onClick = null
                                )
                                Text(name, style = MaterialTheme.typography.bodyMedium)
                            }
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
                                    io.github.gentuser.folio.ui.components.workspaceDisplayName(stat.displayName),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { renameTarget = stat }) {
                                    Icon(
                                        Icons.Outlined.Edit,
                                        contentDescription = stringResource(R.string.rename_workspace)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(stat.directoryPath))
                                        scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.path_copied)) }
                                    }
                                ) {
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = stringResource(R.string.copy_path)
                                    )
                                }
                                // "Generale" (predefinita) non e' eliminabile.
                                if (!stat.displayName.equals("Generale", ignoreCase = true)) {
                                    IconButton(onClick = { deleteTarget = stat }) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = stringResource(R.string.delete_workspace),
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
                                "${pluralStringResource(R.plurals.documents_count_plural, stat.documentCount, stat.documentCount)} · ${formatFileSize(stat.totalSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            LockSwitchRow(
                                checked = stat.isLocked,
                                onCheckedChange = { locked ->
                                    if (locked) {
                                        viewModel.setWorkspaceLocked(stat.id, true)
                                    } else {
                                        // Sbloccare l'area richiede
                                        // biometria/PIN (vedi dialog sotto).
                                        pendingUnlockWorkspace = stat
                                    }
                                },
                                enabled = biometricAvailable(context) || !stat.isLocked,
                                label = stringResource(R.string.workspace_lock),
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Sblocco di un'area di lavoro: solo dopo biometria/PIN lo switch
    // passa davvero a OFF (se annullato, resta bloccata).
    pendingUnlockWorkspace?.let { stat ->
        BiometricUnlockDialog(
            visible = true,
            title = stringResource(R.string.unlock_workspace, stat.displayName),
            onSuccess = {
                pendingUnlockWorkspace = null
                viewModel.setWorkspaceLocked(stat.id, false)
            },
            onDismiss = { pendingUnlockWorkspace = null },
            autoPrompt = true
        )
    }
    // Disattivazione del blocco app: stessa protezione.
    if (pendingAppLockDisable) {
        BiometricUnlockDialog(
            visible = true,
            title = stringResource(R.string.lock_screen_title),
            onSuccess = {
                pendingAppLockDisable = false
                appLockEnabled = false
                AppLock.setEnabled(context, false)
            },
            onDismiss = { pendingAppLockDisable = false },
            autoPrompt = true
        )
    }

    if (showImportHint) {
        AlertDialog(
            onDismissRequest = { showImportHint = false },
            title = { Text(stringResource(R.string.import_from_folder)) },
            text = {
                Text(stringResource(R.string.import_hint))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showImportHint = false
                        importFolderLauncher.launch(null)
                    }
                ) { Text(stringResource(R.string.choose_folder)) }
            },
            dismissButton = {
                TextButton(onClick = { showImportHint = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Avanzamento importazione: non chiudibile finche' non finisce.
    importProgress?.let { progress ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.import_in_progress)) },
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
                            stringResource(R.string.import_progress, progress.done, progress.total)
                        } else {
                            stringResource(R.string.scanning_folder)
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {}
        )
    }

    if (showSignatureHint) {
        AlertDialog(
            onDismissRequest = { showSignatureHint = false },
            title = {
                Text(
                    stringResource(
                        if (uiState.hasSignature) R.string.edit_signature
                        else R.string.add_signature
                    )
                )
            },
            text = {
                Column {
                    Text(
stringResource(R.string.signature_intro)
                    )
                    if (uiState.hasSignature) {
                        Spacer(Modifier.height(12.dp))
                        TextButton(
                            onClick = {
                                showSignatureHint = false
                                showDeleteSignatureConfirm = true
                            },
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) { Text(stringResource(R.string.delete_signature)) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSignatureHint = false
                    onScanSignature()
                }) { Text(stringResource(R.string.scan_signature)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSignatureHint = false
                    signatureImportLauncher.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.ImageOnly
                        )
                    )
                }) { Text(stringResource(R.string.import_signature)) }
            }
        )
    }

    if (showDeleteSignatureConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteSignatureConfirm = false },
            title = { Text(stringResource(R.string.delete_signature)) },
            text = { Text(stringResource(R.string.signature_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteSignatureConfirm = false
                        viewModel.deleteSignature()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text(stringResource(R.string.delete_signature)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSignatureConfirm = false }) { Text(stringResource(R.string.cancel)) }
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

    renameTarget?.let { stat ->
        WorkspaceNameDialog(
            title = stringResource(R.string.rename_workspace),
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
            title = { Text(stringResource(R.string.delete_workspace_title, io.github.gentuser.folio.ui.components.workspaceDisplayName(stat.displayName))) },
            text = {
                Text(stringResource(R.string.delete_empty_workspace_message))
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
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Caso B: area non vuota -> scelta (sposta o elimina tutto).
    deleteTarget?.takeIf { it.documentCount > 0 }?.let { stat ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.workspace_not_empty_title, io.github.gentuser.folio.ui.components.workspaceDisplayName(stat.displayName))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.workspace_not_empty_message, stat.documentCount))
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            deleteTarget = null
                            viewModel.deleteWorkspace(stat.id, moveToGenerale = true)
                        }
                    ) { Text(stringResource(R.string.move_all_to_general)) }
                    TextButton(
                        onClick = {
                            // Seconda conferma obbligatoria prima di eliminare i documenti.
                            confirmDeleteAllTarget = stat
                            deleteTarget = null
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) { Text(stringResource(R.string.delete_all_documents)) }
                    TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) }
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
            title = { Text(stringResource(R.string.confirm_final_deletion)) },
            text = {
                Text(
stringResource(R.string.confirm_final_deletion_message, io.github.gentuser.folio.ui.components.workspaceDisplayName(stat.displayName), stat.documentCount)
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
                ) { Text(stringResource(R.string.delete_all)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAllTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Esportazione backup: password + conferma (minimo 6 caratteri).
    if (showBackupExportDialog) {
        var password by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showBackupExportDialog = false },
            title = { Text(stringResource(R.string.backup_export)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; error = null },
                        label = { Text(stringResource(R.string.backup_password)) },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                    )
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it; error = null },
                        label = { Text(stringResource(R.string.backup_password_confirm)) },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                    )
                    if (error != null) {
                        Text(error!!, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        password.length < 6 -> error = context.getString(R.string.backup_password_short)
                        password != confirm -> error = context.getString(R.string.backup_password_mismatch)
                        else -> {
                            showBackupExportDialog = false
                            pendingExportPassword = password
                            backupExportLauncher.launch(
                                "folio-backup-${java.time.LocalDate.now()}.folio"
                            )
                        }
                    }
                }) { Text(stringResource(R.string.backup_create)) }
            },
            dismissButton = {
                TextButton(onClick = { showBackupExportDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Ripristino backup: password del file scelto.
    if (showBackupImportDialog) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = {
                showBackupImportDialog = false
                pendingImportUri = null
            },
            title = { Text(stringResource(R.string.backup_import_password_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.backup_import_password_hint))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.backup_password)) },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val uri = pendingImportUri
                    showBackupImportDialog = false
                    pendingImportUri = null
                    if (uri != null && password.isNotBlank()) viewModel.importBackup(uri, password)
                }) { Text(stringResource(R.string.backup_restore)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBackupImportDialog = false
                    pendingImportUri = null
                }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

/**
 * Riga switch per i blocchi (app / area di lavoro): cornice e sfondo
 * distinti dalla card, colori switch ad alto contrasto anche spento
 * e icona lucchetto, cosi' si vede subito se e' attivo o meno.
 */
@Composable
private fun LockSwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean,
    label: String,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape
            )
            .border(
                2.dp,
                MaterialTheme.colorScheme.onSurfaceVariant,
                shape
            )
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedBorderColor = MaterialTheme.colorScheme.primary,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        Spacer(Modifier.width(12.dp))
        Icon(
            imageVector = if (checked) Icons.Filled.Lock else Icons.Filled.LockOpen,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
    }
}
