package io.github.gentuser.folio.data.repository

import android.content.Context
import android.webkit.MimeTypeMap
import io.github.gentuser.folio.data.local.AppDatabase
import io.github.gentuser.folio.data.local.DocumentDao
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.local.WorkspaceDao
import io.github.gentuser.folio.data.local.WorkspaceEntity
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.model.WorkspaceNameValidator
import io.github.gentuser.folio.data.model.WorkspaceUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import androidx.room.withTransaction
import java.io.File
import java.util.UUID

/**
 * Unico punto di accesso a Room e ai file in app-specific storage.
 * Le operazioni di file (cancellazione, conteggi) girano su Dispatchers.IO.
 */
class DocumentRepository(
    private val database: AppDatabase,
    private val context: Context
) {
    constructor(context: Context) : this(
        AppDatabase.getInstance(context),
        context.applicationContext
    )

    private val dao: DocumentDao = database.documentDao()
    private val workspaceDao: WorkspaceDao = database.workspaceDao()

    /** Esito di creazione/rinomina area di lavoro: mai eccezioni verso la UI. */
    sealed interface WorkspaceResult {
        data class Success(val workspace: WorkspaceEntity) : WorkspaceResult
        data class Error(@androidx.annotation.StringRes val messageRes: Int) : WorkspaceResult
    }

    // --- Flussi reattivi -------------------------------------------------

    fun observeAllDocuments(): Flow<List<DocumentEntity>> = dao.observeAllDocuments()

    fun searchDocuments(query: String): Flow<List<DocumentEntity>> =
        dao.searchDocuments(query.trim())

    fun observeDocumentsByFolder(folder: String): Flow<List<DocumentEntity>> =
        dao.observeDocumentsByFolder(folder)

    fun observeDocumentById(id: Long): Flow<DocumentEntity?> = dao.observeDocumentById(id)

    fun observePages(documentId: Long): Flow<List<PageEntity>> = dao.observePages(documentId)

    suspend fun getDocumentById(id: Long): DocumentEntity? = dao.getDocumentById(id)

    suspend fun getAllDocuments(): List<DocumentEntity> = dao.getAllDocuments()

    /** Crea un documento importato con le date del file sorgente (es. CamScanner). */
    suspend fun insertImportedDocument(
        title: String,
        createdAt: Long,
        updatedAt: Long,
        workspace: String = "Generale"
    ): Long {
        val ws = WorkspaceUtils.normalizeWorkspace(workspace)
        ensureWorkspaceEntity(ws)
        return dao.insertDocument(
            DocumentEntity(
                title = title.trim().ifBlank { context.getString(R.string.untitled_document) },
                folder = ws,
                workspace = ws,
                createdAt = createdAt,
                updatedAt = updatedAt
            )
        )
    }

    /** Imposta solo la miniatura (es. prima pagina 480px) senza toccare le statistiche. */
    suspend fun setDocumentThumbnail(documentId: Long, thumbnailPath: String) {
        val document = dao.getDocumentById(documentId) ?: return
        dao.updateDocument(document.copy(thumbnailPath = thumbnailPath))
    }

    /** Ricalcola pageCount/dimensione/miniatura dopo l'esportazione del PDF. */
    suspend fun refreshStatsAfterExport(documentId: Long) =
        refreshDocumentStats(documentId, null)

    /** File sorgente importato (es. `source.pdf`) nella cartella del documento. */
    fun importSourceFile(documentId: Long, workspace: String?, fileName: String): File =
        File(documentDir(documentId, workspace), fileName)

    /** Miniatura leggera (480px) nella cartella del documento. */
    fun thumbnailFile(documentId: Long, workspace: String?): File =
        File(documentDir(documentId, workspace), "thumb.jpg")

    suspend fun getPages(documentId: Long): List<PageEntity> = dao.getPages(documentId)

    /** Tutte le righe pagine (backup). */
    suspend fun getAllPages(): List<PageEntity> = dao.getAllPages()

    /** Tutte le aree dalla tabella `workspaces` (backup / statistiche), default inclusi. */
    suspend fun getAllWorkspaceEntities(): List<WorkspaceEntity> {
        ensureDefaultWorkspaces()
        return workspaceDao.getAll()
    }

    /** Nomi delle aree bloccate con biometria/PIN. */
    suspend fun getLockedWorkspaceNames(): Set<String> =
        workspaceDao.getLockedDisplayNames().toSet()

    suspend fun setWorkspaceLockedById(workspaceId: Long, locked: Boolean) {
        workspaceDao.setLocked(workspaceId, locked)
    }

    suspend fun setWorkspaceLockedByName(displayName: String, locked: Boolean) {
        workspaceDao.getByDisplayName(displayName.trim())?.let {
            workspaceDao.setLocked(it.id, locked)
        }
    }

    /** Ripristina un'area dal backup: inserimento ignorato se il nome esiste gia'. */
    suspend fun restoreWorkspace(workspace: WorkspaceEntity) {
        workspaceDao.insert(workspace.copy(id = 0))
    }

    /** Ripristina documento + pagine dal backup (id gia' risolti dal chiamante). */
    suspend fun restoreDocument(document: DocumentEntity, pages: List<PageEntity>) {
        dao.insertDocument(document)
        if (pages.isNotEmpty()) dao.insertPages(pages)
    }

    // --- Documenti -------------------------------------------------------

    suspend fun createDocument(
        title: String,
        folder: String = "Generale",
        workspace: String = folder,
        tags: String = ""
    ): Long {
        val ws = WorkspaceUtils.normalizeWorkspace(workspace)
        ensureWorkspaceEntity(ws)
        return dao.insertDocument(
            DocumentEntity(
                title = title.trim().ifBlank { context.getString(R.string.untitled_document) },
                folder = ws,
                workspace = ws,
                tags = WorkspaceUtils.joinTags(WorkspaceUtils.parseTags(tags))
            )
        )
    }

    /**
     * Sposta un documento in un'altra area di lavoro (drag & drop o menu
     * long-press): sposta FISICAMENTE i file delle pagine e della
     * miniatura nella cartella di destinazione, poi aggiorna
     * `folder`/`workspace` e i percorsi relativi in transazione.
     * Prima l'aggiornamento era solo in Room: i file restavano nella
     * vecchia area e l'eliminazione di quest'ultima (per es. "vuota")
     * cancellava le immagini del documento spostato.
     * Ritorna `false` se il documento non esiste o lo spostamento fallisce,
     * senza lasciare modifiche parziali su Room.
     */
    suspend fun moveDocumentToWorkspace(documentId: Long, targetWorkspace: String): Boolean =
        withContext(Dispatchers.IO) {
            val document = dao.getDocumentById(documentId) ?: return@withContext false
            val target = WorkspaceUtils.normalizeWorkspace(targetWorkspace)
            if (target.equals(document.workspace, ignoreCase = true)) return@withContext true
            ensureWorkspaceEntity(target)
            val targetFolderName = folderNameForWorkspace(target)
            val sourceEntity = runCatching { workspaceDao.getByDisplayName(document.workspace) }.getOrNull()
            val oldSegments = listOfNotNull(
                sourceEntity?.folderName,
                folderNameForWorkspace(document.workspace),
                WorkspaceUtils.sanitizeWorkspaceDir(document.workspace)
            ).filter { it.isNotBlank() }.distinct()
            val pages = dao.getPages(documentId)
            val newPathByPageId = mutableMapOf<Long, Pair<String, String>>()
            data class FileMove(val oldFile: File, val newFile: File)
            val moves = mutableListOf<FileMove>()
            fun addMove(oldPath: String, newPath: String) {
                if (newPath != oldPath) {
                    moves += FileMove(resolveStoredPath(oldPath), resolveStoredPath(newPath))
                }
            }
            pages.forEach { page ->
                val newOriginal = rewriteWorkspacePath(page.originalPath, oldSegments, targetFolderName)
                val newProcessed = rewriteWorkspacePath(page.processedPath, oldSegments, targetFolderName)
                newPathByPageId[page.id] = newOriginal to newProcessed
                addMove(page.originalPath, newOriginal)
                addMove(page.processedPath, newProcessed)
            }
            val newThumbnail = document.thumbnailPath?.let {
                rewriteWorkspacePath(it, oldSegments, targetFolderName)
            }
            if (document.thumbnailPath != null && newThumbnail != document.thumbnailPath) {
                addMove(document.thumbnailPath, newThumbnail!!)
            }
            val completed = mutableListOf<FileMove>()
            for (move in moves) {
                if (move.oldFile == move.newFile || !move.oldFile.exists()) continue
                move.newFile.parentFile?.mkdirs()
                move.oldFile.copyTo(move.newFile, overwrite = true)
                if (!move.newFile.exists() || move.newFile.length() != move.oldFile.length()) {
                    completed.reversed().forEach { done ->
                        runCatching {
                            done.newFile.copyTo(done.oldFile, overwrite = true)
                            done.newFile.delete()
                        }
                    }
                    return@withContext false
                }
                move.oldFile.delete()
                completed += move
            }
            try {
                database.withTransaction {
                    newPathByPageId.forEach { (pageId, newPaths) ->
                        pages.firstOrNull { it.id == pageId }?.let {
                            dao.updatePage(it.copy(originalPath = newPaths.first, processedPath = newPaths.second))
                        }
                    }
                    dao.updateWorkspace(documentId, target)
                    if (document.thumbnailPath != null && newThumbnail != document.thumbnailPath) {
                        // Rileggi la riga DOPO updateWorkspace: `document`
                        // e' uno snapshot pre-spostamento e riscriverlo
                        // azzererebbe folder/workspace appena aggiornati.
                        dao.getDocumentById(documentId)?.let {
                            dao.updateDocument(it.copy(thumbnailPath = newThumbnail))
                        }
                    }
                }
            } catch (e: Exception) {
                completed.reversed().forEach { done ->
                    runCatching {
                        done.newFile.copyTo(done.oldFile, overwrite = true)
                        done.newFile.delete()
                    }
                }
                return@withContext false
            }
            true
        }

    suspend fun setDocumentTags(documentId: Long, tags: Collection<String>) {
        dao.updateTags(documentId, WorkspaceUtils.joinTags(tags))
    }

    /** Persiste il testo OCR aggregato (ricerca Home) e segna il documento indicizzato. */
    suspend fun updateOcrText(documentId: Long, ocrText: String) {
        dao.updateOcrText(documentId, ocrText)
    }

    /** Documenti da indicizzare OCR (mai elaborati): vedi [OcrIndexer]. */
    suspend fun getDocumentsNeedingOcr(): List<DocumentEntity> =
        dao.getDocumentsNeedingOcr()

    suspend fun updateDocumentWorkspaceAndTags(
        documentId: Long,
        workspace: String,
        tags: Collection<String>
    ) {
        val target = WorkspaceUtils.normalizeWorkspace(workspace)
        val current = dao.getDocumentById(documentId)
        // Cambio di area: sposta anche i file, non solo i campi Room
        // (vedi moveDocumentToWorkspace). Se lo spostamento fallisce,
        // non si cambia l'area ma si aggiornano comunque i tag.
        if (current != null && !target.equals(current.workspace, ignoreCase = true)) {
            moveDocumentToWorkspace(documentId, target)
        } else if (current == null) {
            dao.updateWorkspace(documentId, target)
        }
        dao.updateTags(documentId, WorkspaceUtils.joinTags(tags))
    }

    // --- Aree di lavoro ---------------------------------------------------

    /** Nomi (display) delle aree dalla tabella `workspaces`, flusso reattivo. */
    fun observeWorkspaces(): Flow<List<String>> =
        workspaceDao.observeAll().map { entities -> entities.map { it.displayName } }

    /** Tutte le aree dalla tabella `workspaces`, default sempre inclusi. */
    suspend fun getWorkspaces(): List<String> = withContext(Dispatchers.IO) {
        ensureDefaultWorkspaces()
        WorkspaceUtils.allWorkspaces(workspaceDao.getAll().map { it.displayName })
    }

    suspend fun getWorkspaceByDisplayName(name: String): WorkspaceEntity? =
        workspaceDao.getByDisplayName(name.trim())

    /** Inserisce i default se mancano (installazioni nuove / dopo migrazione). */
    suspend fun ensureDefaultWorkspaces() = withContext(Dispatchers.IO) {
        val existing = workspaceDao.getAll().map { it.displayName.lowercase() }
        WorkspaceUtils.DEFAULT_WORKSPACES.forEach { name ->
            if (name.lowercase() !in existing) {
                workspaceDao.insert(
                    WorkspaceEntity(
                        displayName = name,
                        folderName = WorkspaceNameValidator.folderNameFor(name).ifBlank { name }
                    )
                )
            }
        }
    }

    /**
     * Garantisce la riga `workspaces` per un nome usato da documenti:
     * creazione senza validazione rigida (i nomi storici non devono mai
     * far fallire il salvataggio), folderName dalla regola corrente.
     */
    suspend fun ensureWorkspaceEntity(displayName: String): WorkspaceEntity = withContext(Dispatchers.IO) {
        val trimmed = displayName.trim().ifBlank { WorkspaceUtils.DEFAULT_WORKSPACE }
        workspaceDao.getByDisplayName(trimmed)?.let { return@withContext it }
        val folderName = folderNameForWorkspace(trimmed)
        val id = workspaceDao.insert(
            WorkspaceEntity(displayName = trimmed, folderName = folderName)
        )
        File(workspacesBaseDir(), folderName).mkdirs()
        if (id > 0) {
            WorkspaceEntity(id = id, displayName = trimmed, folderName = folderName)
        } else {
            workspaceDao.getByDisplayName(trimmed)
                ?: WorkspaceEntity(displayName = trimmed, folderName = folderName)
        }
    }

    /** Crea un'area validata: duplicati, caratteri e collisione cartella. */
    suspend fun createWorkspace(rawName: String): WorkspaceResult = withContext(Dispatchers.IO) {
        val existing = workspaceDao.getAll().map {
            WorkspaceNameValidator.ExistingWorkspace(it.displayName, it.folderName, it.id)
        }
        when (val result = WorkspaceNameValidator.validate(rawName, existing)) {
            is WorkspaceNameValidator.ValidationResult.Invalid ->
                WorkspaceResult.Error(errorReasonRes(result.reason))
            is WorkspaceNameValidator.ValidationResult.Valid -> {
                val id = workspaceDao.insert(
                    WorkspaceEntity(displayName = result.displayName, folderName = result.folderName)
                )
                if (id < 0) {
                    workspaceDao.getByDisplayName(result.displayName)?.let {
                        return@withContext WorkspaceResult.Success(it)
                    }
                    return@withContext WorkspaceResult.Error(errorReasonRes(WorkspaceNameValidator.ErrorReason.DUPLICATE))
                }
                File(workspacesBaseDir(), result.folderName).mkdirs()
                WorkspaceResult.Success(
                    WorkspaceEntity(id = id, displayName = result.displayName, folderName = result.folderName)
                )
            }
        }
    }

    /** Rinomina per id (SettingsScreen). */
    suspend fun renameWorkspace(workspaceId: Long, rawNewName: String): WorkspaceResult {
        val entity = workspaceDao.getById(workspaceId)
            ?: return WorkspaceResult.Error(R.string.err_workspace_not_found)
        return renameWorkspaceEntity(entity, rawNewName)
    }

    /** Rinomina per nome mostrato (long-press del chip in HomeScreen). */
    suspend fun renameWorkspaceByDisplayName(oldDisplayName: String, rawNewName: String): WorkspaceResult {
        val entity = workspaceDao.getByDisplayName(oldDisplayName.trim())
            ?: ensureWorkspaceEntity(oldDisplayName)
        return renameWorkspaceEntity(entity, rawNewName)
    }

    private suspend fun renameWorkspaceEntity(entity: WorkspaceEntity, rawNewName: String): WorkspaceResult =
        withContext(Dispatchers.IO) {
            val existing = workspaceDao.getAll().filter { it.id != entity.id }.map {
                WorkspaceNameValidator.ExistingWorkspace(it.displayName, it.folderName, it.id)
            }
            val validated = when (
                val result = WorkspaceNameValidator.validate(rawNewName, existing)
            ) {
                is WorkspaceNameValidator.ValidationResult.Invalid ->
                    return@withContext WorkspaceResult.Error(errorReasonRes(result.reason))
                is WorkspaceNameValidator.ValidationResult.Valid -> result
            }
            if (validated.displayName.equals(entity.displayName, ignoreCase = true) &&
                validated.folderName.equals(entity.folderName, ignoreCase = true)
            ) {
                return@withContext WorkspaceResult.Success(entity)
            }

            // 1) Sposta la cartella su disco PRIMA di toccare Room: se fallisce,
            //    nessuno stato cambia e la UI vede solo il messaggio.
            val oldDir = File(workspacesBaseDir(), entity.folderName)
            val legacyDir = File(workspacesBaseDir(), WorkspaceUtils.sanitizeWorkspaceDir(entity.displayName))
            val sourceDir = when {
                oldDir.isDirectory -> oldDir
                legacyDir.isDirectory && legacyDir != oldDir -> legacyDir
                else -> null
            }
            val destDir = File(workspacesBaseDir(), validated.folderName)
            if (sourceDir != null && sourceDir != destDir) {
                if (destDir.isDirectory && destDir.listFiles()?.isEmpty() == true) {
                    destDir.deleteRecursively()
                }
                if (destDir.exists() && destDir.listFiles()?.isNotEmpty() == true) {
                    return@withContext WorkspaceResult.Error(errorReasonRes(WorkspaceNameValidator.ErrorReason.FOLDER_COLLISION))
                }
                if (!sourceDir.renameTo(destDir)) {
                    if (!copyRecursively(sourceDir, destDir) || !destDir.isDirectory) {
                        return@withContext WorkspaceResult.Error(R.string.rename_folder_failed)
                    }
                    sourceDir.deleteRecursively()
                }
            }

            // 2) Aggiorna Room in transazione: WorkspaceEntity, DocumentEntity
            //    (folder/workspace) e percorsi relativi delle pagine/miniature.
            val oldSegments = listOf(entity.folderName, WorkspaceUtils.sanitizeWorkspaceDir(entity.displayName))
                .filter { it.isNotBlank() }.distinct()
            try {
                database.withTransaction {
                    workspaceDao.update(
                        entity.copy(displayName = validated.displayName, folderName = validated.folderName)
                    )
                    dao.renameWorkspaceForDocuments(entity.displayName, validated.displayName)
                    dao.getAllPages().forEach { page ->
                        val newOriginal = rewriteWorkspacePath(page.originalPath, oldSegments, validated.folderName)
                        val newProcessed = rewriteWorkspacePath(page.processedPath, oldSegments, validated.folderName)
                        if (newOriginal != page.originalPath || newProcessed != page.processedPath) {
                            dao.updatePage(page.copy(originalPath = newOriginal, processedPath = newProcessed))
                        }
                    }
                    dao.getDocumentsByWorkspace(validated.displayName).forEach { document ->
                        val thumb = document.thumbnailPath
                        if (thumb != null) {
                            val rewritten = rewriteWorkspacePath(thumb, oldSegments, validated.folderName)
                            if (rewritten != thumb) dao.updateDocument(document.copy(thumbnailPath = rewritten))
                        }
                    }
                }
            } catch (e: Exception) {
                // Rollback su disco se Room non ha confermato.
                if (sourceDir != null && sourceDir != destDir && destDir.isDirectory && !sourceDir.exists()) {
                    destDir.renameTo(sourceDir)
                }
                return@withContext WorkspaceResult.Error(R.string.rename_folder_failed)
            }
            WorkspaceResult.Success(entity.copy(displayName = validated.displayName, folderName = validated.folderName))
        }

    /**
     * Elimina un'area di lavoro. Su `Dispatchers.IO`, mai eccezioni verso la UI.
     *
     * - `moveToGenerale = true`: sposta fisicamente i file delle pagine nella
     *   cartella di `Generale`, aggiorna `folder`/`workspace` e i percorsi
     *   relativi, poi rimuove `WorkspaceEntity` e la vecchia directory.
     * - `moveToGenerale = false`: elimina documenti e pagine (file, PDF,
     *   righe Room), la `WorkspaceEntity` e la directory dell'area.
     *
     * `Generale` (predefinita) non e' mai eliminabile. Ritorna `false` se
     * qualcosa fallisce, senza lasciare modifiche parziali su Room.
     */
    suspend fun deleteWorkspace(workspaceId: Long, moveToGenerale: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val entity = workspaceDao.getById(workspaceId) ?: return@withContext false
                if (entity.displayName.equals(WorkspaceUtils.DEFAULT_WORKSPACE, ignoreCase = true)) {
                    return@withContext false
                }
                val documents = dao.getDocumentsByWorkspace(entity.displayName)
                if (moveToGenerale) {
                    ensureWorkspaceEntity(WorkspaceUtils.DEFAULT_WORKSPACE)
                    val targetFolderName = folderNameForWorkspace(WorkspaceUtils.DEFAULT_WORKSPACE)
                    val oldSegments = listOf(entity.folderName, WorkspaceUtils.sanitizeWorkspaceDir(entity.displayName))
                        .filter { it.isNotBlank() }.distinct()
                    // 1) Sposta i file PRIMA di toccare Room, verificando ogni copia.
                    data class FileMove(val oldFile: File, val newFile: File)
                    val moves = mutableListOf<FileMove>()
                    val pageById = mutableMapOf<Long, PageEntity>()
                    val newPathsByPageId = mutableMapOf<Long, Pair<String, String>>()
                    documents.forEach { document ->
                        dao.getPages(document.id).forEach { page ->
                            pageById[page.id] = page
                            val newOriginalPath = rewriteWorkspacePath(page.originalPath, oldSegments, targetFolderName)
                            val newProcessedPath = rewriteWorkspacePath(page.processedPath, oldSegments, targetFolderName)
                            newPathsByPageId[page.id] = newOriginalPath to newProcessedPath
                            if (newOriginalPath != page.originalPath) {
                                moves += FileMove(
                                    resolveStoredPath(page.originalPath),
                                    resolveStoredPath(newOriginalPath)
                                )
                            }
                            if (newProcessedPath != page.processedPath) {
                                moves += FileMove(
                                    resolveStoredPath(page.processedPath),
                                    resolveStoredPath(newProcessedPath)
                                )
                            }
                        }
                        // Miniatura: va spostata come le pagine, altrimenti
                        // la rimozione della directory la cancellerebbe.
                        document.thumbnailPath?.let { thumb ->
                            val newThumb = rewriteWorkspacePath(thumb, oldSegments, targetFolderName)
                            if (newThumb != thumb) {
                                moves += FileMove(resolveStoredPath(thumb), resolveStoredPath(newThumb))
                            }
                        }
                    }
                    val completed = mutableListOf<FileMove>()
                    for (move in moves) {
                        if (move.oldFile == move.newFile || !move.oldFile.exists()) continue
                        move.newFile.parentFile?.mkdirs()
                        move.oldFile.copyTo(move.newFile, overwrite = true)
                        if (!move.newFile.exists() || move.newFile.length() != move.oldFile.length()) {
                            // Ripristina le copie gia' fatte e abortisce senza toccare Room.
                            completed.reversed().forEach { done ->
                                runCatching {
                                    done.newFile.copyTo(done.oldFile, overwrite = true)
                                    done.newFile.delete()
                                }
                            }
                            return@withContext false
                        }
                        move.oldFile.delete()
                        completed += move
                    }
                    // 2) Aggiorna Room in transazione: se fallisce, sposta i file indietro.
                    try {
                        database.withTransaction {
                            newPathsByPageId.forEach { (pageId, newPaths) ->
                                pageById[pageId]?.let {
                                    dao.updatePage(it.copy(originalPath = newPaths.first, processedPath = newPaths.second))
                                }
                            }
                            dao.renameWorkspaceForDocuments(entity.displayName, WorkspaceUtils.DEFAULT_WORKSPACE)
                            dao.getDocumentsByWorkspace(WorkspaceUtils.DEFAULT_WORKSPACE).forEach { document ->
                                val thumb = document.thumbnailPath
                                if (thumb != null) {
                                    val rewritten = rewriteWorkspacePath(thumb, oldSegments, targetFolderName)
                                    if (rewritten != thumb) dao.updateDocument(document.copy(thumbnailPath = rewritten))
                                }
                            }
                            workspaceDao.deleteById(entity.id)
                        }
                    } catch (e: Exception) {
                        completed.reversed().forEach { done ->
                            runCatching {
                                done.newFile.copyTo(done.oldFile, overwrite = true)
                                done.newFile.delete()
                            }
                        }
                        return@withContext false
                    }
                } else {
                    documents.forEach { document -> deleteDocumentWithPages(document.id) }
                    workspaceDao.deleteById(entity.id)
                }
                // Directory dell'area (layout corrente e legacy), ora vuote:
                // rimossa SOLO se nessuna pagina/miniatura residua la
                // referenzia (difesa contro file rimasti in un'area da
                // spostamenti eseguiti prima del fix di moveDocumentToWorkspace).
                val referencedSegments = dao.getAllPages().flatMap {
                    listOf(it.originalPath, it.processedPath)
                } + dao.getAllDocuments().mapNotNull { it.thumbnailPath }
                listOf(entity.folderName, WorkspaceUtils.sanitizeWorkspaceDir(entity.displayName))
                    .distinct()
                    .forEach { segment ->
                        val dir = File(workspacesBaseDir(), segment)
                        if (referencedSegments.none { it.contains("workspaces/$segment/") }) {
                            dir.deleteRecursively()
                        }
                    }
                true
            } catch (e: Exception) {
                false
            }
        }

    private fun rewriteWorkspacePath(path: String, oldSegments: List<String>, newFolderName: String): String {
        var result = path
        oldSegments.forEach { segment ->
            result = result.replace("workspaces/$segment/", "workspaces/$newFolderName/")
        }
        return result
    }

    private fun copyRecursively(source: File, dest: File): Boolean = try {
        if (!source.exists()) true
        else if (source.isFile) {
            dest.parentFile?.mkdirs()
            source.copyTo(dest, overwrite = true)
            true
        } else {
            dest.mkdirs()
            source.listFiles()?.all { copyRecursively(it, File(dest, it.name)) } ?: true
        }
    } catch (e: Exception) {
        false
    }

    /** Crea (se serve) la cartella su disco dell'area di lavoro. */
    fun ensureWorkspace(workspace: String): String {
        val name = WorkspaceUtils.normalizeWorkspace(workspace)
        workspaceDir(name).mkdirs()
        return name
    }

    /** Cartelle `workspaces/<nome>` gia' create su disco, anche se vuote. */
    suspend fun listWorkspaceDirectories(): List<String> = withContext(Dispatchers.IO) {
        val base = workspacesBaseDir()
        if (!base.isDirectory) emptyList()
        else base.listFiles { file -> file.isDirectory }
            ?.map { it.name }
            ?.sortedBy { it.lowercase() }
            ?: emptyList()
    }

    suspend fun renameDocument(id: Long, title: String) {
        val current = dao.getDocumentById(id) ?: return
        dao.updateDocument(current.copy(title = title.trim(), updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateDocument(document: DocumentEntity) = dao.updateDocument(document)

    /** Elimina documento (cascade sulle pagine) e i relativi file da storage. */
    suspend fun deleteDocument(document: DocumentEntity) = deleteDocumentWithPages(document.id)

    /**
     * Elimina un documento per id: tutti i file su disco collegati
     * (originali, processati, miniatura, PDF esportato, cartella del
     * documento), tutte le righe in `pages` (FK CASCADE) e la riga in
     * `documents`. Idempotente se il documento non esiste piu'.
     */
    suspend fun deleteDocumentWithPages(documentId: Long) = withContext(Dispatchers.IO) {
        val document = dao.getDocumentById(documentId) ?: return@withContext
        val pages = dao.getPages(documentId)
        pages.forEach { page ->
            resolveStoredPath(page.originalPath).delete()
            resolveStoredPath(page.processedPath).delete()
        }
        document.thumbnailPath?.let { resolveStoredPath(it).delete() }
        // PDF esportato in storage interno (nome derivato dal titolo).
        runCatching { exportFile(document.title).delete() }
        // Resta solo la riga padre: le pagine figlie cadono in cascata.
        dao.deleteDocument(document)
        // Pulisci eventuali file residui (layout legacy e layout workspaces).
        File(context.filesDir, "documents/$documentId").deleteRecursively()
        workspaceDir(document.workspace).resolve("documents/$documentId").deleteRecursively()
        workspaceDir(document.folder).resolve("documents/$documentId").deleteRecursively()
        // Layout legacy (sanitize con maiuscole/spazi) di eventuali aree vecchie.
        File(workspacesBaseDir(), WorkspaceUtils.sanitizeWorkspaceDir(document.workspace))
            .resolve("documents/$documentId").deleteRecursively()
    }

    /** Ricalcola [DocumentEntity.totalSizeBytes] e le statistiche del documento. */
    suspend fun recomputeDocumentSize(documentId: Long) {
        refreshDocumentStats(documentId, null)
    }

    /**
     * Rimuove i documenti orfani (0 pagine, es. rimasti da crash o da
     * vecchie eliminazioni parziali). Da chiamare all'avvio della libreria.
     * Ritorna il numero di documenti eliminati.
     */
    suspend fun deleteOrphanDocuments(): Int = withContext(Dispatchers.IO) {
        val orphans = dao.findOrphanDocuments()
        orphans.forEach { orphan -> deleteDocumentWithPages(orphan.id) }
        orphans.size
    }

    // --- Pagine ----------------------------------------------------------

    suspend fun addPage(page: PageEntity): Long {
        val id = dao.insertPage(page)
        refreshDocumentStats(page.documentId, page.processedPath)
        return id
    }

    suspend fun updatePage(page: PageEntity) {
        dao.updatePage(page)
        refreshDocumentStats(page.documentId, page.processedPath)
    }

    /**
     * Elimina SOLO la pagina selezionata (file + riga).
     *
     * Il documento padre (con PDF e cartella) viene eliminato e `true`
     * restituito (il chiamante deve tornare alla Home) SOLO se, dopo la
     * rimozione, il conteggio residuo delle pagine per quel `documentId`
     * e' esattamente `0` — cioe' se quella appena eliminata era davvero
     * l'unica rimasta. In ogni altro caso le altre pagine restano invariate.
     */
    suspend fun deletePage(page: PageEntity): Boolean = withContext(Dispatchers.IO) {
        val siblings = dao.getPages(page.documentId)
        // Percorso condiviso da un'altra pagina rimasta: non cancellarlo,
        // altrimenti la pagina sopravvissuta perderebbe la sua immagine.
        val sharedProcessed = siblings.any { it.id != page.id && it.processedPath == page.processedPath }
        if (!sharedProcessed) resolveStoredPath(page.processedPath).delete()
        // originalPath condiviso da un'altra pagina rimasta: non cancellarlo.
        val shared = siblings.any { it.id != page.id && it.originalPath == page.originalPath }
        if (!shared) resolveStoredPath(page.originalPath).delete()
        dao.deletePage(page)
        val remainingPages = dao.countPages(page.documentId)
        if (remainingPages == 0) {
            dao.getDocumentById(page.documentId)?.let { deleteDocumentWithPages(it.id) }
            true
        } else {
            refreshDocumentStats(page.documentId, null)
            false
        }
    }

    /**
     * Sostituisce tutte le pagine del documento con [newPages] (es.
     * aggregazione 2-up / 4-up: una nuova riga per foglio composto).
     * Le nuove righe vengono inserite, le vecchie rimosse e i file
     * (`processedPath`/`originalPath`) non piu' referenziati dalle nuove
     * pagine cancellati; i percorsi condivisi con una pagina nuova sono
     * preservati. Le statistiche del documento vengono ricalcolate.
     */
    suspend fun replaceAllPages(documentId: Long, newPages: List<PageEntity>) =
        withContext(Dispatchers.IO) {
            val oldPages = dao.getPages(documentId)
            dao.insertPages(newPages)
            oldPages.forEach { dao.deletePage(it) }
            val referenced = newPages.flatMap {
                listOf(it.processedPath, it.originalPath)
            }.toSet()
            oldPages.forEach { old ->
                if (old.processedPath !in referenced) {
                    runCatching { resolveStoredPath(old.processedPath).delete() }
                }
                if (old.originalPath !in referenced) {
                    runCatching { resolveStoredPath(old.originalPath).delete() }
                }
            }
            refreshDocumentStats(documentId, null)
        }

    /**
     * Ripristina le righe [snapshotPages] (con i loro id originali),
     * cancellando le righe correnti e i file delle [previousPages] non
     * piu' referenziati dallo snapshot. I file dei percorsi ripristinati
     * devono essere gia' stati ricopiati dal backup dal chiamante: i
     * percorsi presenti nello snapshot non vengono mai toccati qui.
     */
    suspend fun restorePages(
        documentId: Long,
        snapshotPages: List<PageEntity>,
        previousPages: List<PageEntity>
    ) = withContext(Dispatchers.IO) {
        val referenced = snapshotPages.flatMap {
            listOf(it.processedPath, it.originalPath)
        }.toSet()
        dao.deleteAllPages(documentId)
        dao.insertPages(snapshotPages)
        previousPages.forEach { old ->
            if (old.processedPath !in referenced) {
                runCatching { resolveStoredPath(old.processedPath).delete() }
            }
            if (old.originalPath !in referenced) {
                runCatching { resolveStoredPath(old.originalPath).delete() }
            }
        }
        refreshDocumentStats(documentId, null)
    }

    /** Reordina: [orderedIds] deve contenere tutti gli id delle pagine del documento. */
    suspend fun reorderPages(documentId: Long, orderedIds: List<Long>) {
        val byId = dao.getPages(documentId).associateBy { it.id }
        orderedIds.forEachIndexed { index, id ->
            byId[id]?.let { dao.updatePage(it.copy(pageIndex = index)) }
        }
    }

    private suspend fun refreshDocumentStats(documentId: Long, thumbnailPath: String?) {
        val document = dao.getDocumentById(documentId) ?: return
        val count = dao.countPages(documentId)
        val pages = dao.getPages(documentId)
        val firstPage = if (thumbnailPath != null) thumbnailPath else
            pages.firstOrNull()?.processedPath
        // Dimensione mostrata in card / ordinamento "Grandezza": se il
        // documento ha gia' un PDF esportato su disco, quella e' la
        // dimensione reale del file consegnato all'utente; altrimenti la
        // somma dei soli file processati (.jpg). MAI originalPath: la
        // foto grezza da 3-4 MB non deve gonfiare la card.
        val exportedPdf = listOf(
            runCatching { exportFile(document.title) }.getOrNull(),
            runCatching { exportFileNamed("${document.title}.pdf") }.getOrNull()
        ).firstOrNull { it?.exists() == true }
        val totalSize = if (exportedPdf != null) {
            exportedPdf.length()
        } else {
            pages
                .map { it.processedPath }
                .toSet()
                .sumOf { resolveStoredPath(it).length() }
        }
        dao.updateDocument(
            document.copy(
                pageCount = count,
                thumbnailPath = if (count > 0) firstPage else null,
                totalSizeBytes = totalSize,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    // --- Storage ---------------------------------------------------------

    /** Cartella base delle aree di lavoro in `filesDir/workspaces/`. */
    fun workspacesBaseDir(): File = File(context.filesDir, "workspaces")

    fun workspacesBasePath(): String = workspacesBaseDir().absolutePath

    /**
     * Cartella su disco di un'area di lavoro: `filesDir/workspaces/<folderName>/`
     * con la regola di [WorkspaceNameValidator] (minuscolo, accenti rimossi,
     * spazi -> `_`), coerente con `WorkspaceEntity.folderName`.
     */
    fun workspaceDir(workspace: String): File =
        File(workspacesBaseDir(), folderNameForWorkspace(workspace))

    /** folderName per un nome mostrato: regola corrente, fallback legacy se vuota. */
    fun folderNameForWorkspace(workspace: String): String =
        WorkspaceNameValidator.folderNameFor(workspace)
            .ifBlank { WorkspaceUtils.sanitizeWorkspaceDir(workspace) }

    fun workspaceDirectoryPath(workspace: String): String = workspaceDir(workspace).absolutePath

    /**
     * Percorso da persistere in Room per un file in `filesDir`: relativo a
     * `filesDir` quando possibile (cosi' resta valido tra aggiornamenti
     * dell'app), assoluto altrimenti (es. file di sessione in `cacheDir`).
     */
    fun storedPath(file: File): String {
        val base = context.filesDir.absolutePath
        return if (file.absolutePath.startsWith("$base/")) {
            file.absolutePath.removePrefix("$base/")
        } else {
            file.absolutePath
        }
    }

    /** Ricostruisce il [File] da un percorso persistito (relativo o assoluto). */
    fun resolveStoredPath(path: String): File =
        if (File(path).isAbsolute) File(path) else File(context.filesDir, path)

    /** Firma personale salvata (PNG trasparente) in `filesDir`. */
    fun signatureFile(): File = File(context.filesDir, "signature.png")

    fun hasSignature(): Boolean = signatureFile().exists()

    fun deleteSignature(): Boolean = runCatching { signatureFile().delete() }.getOrDefault(false)

    /** File temporaneo per una nuova cattura / import in attesa di crop.
     *  Solo in `cacheDir`: Android puo' svuotarlo, non deve contenere dati salvati. */
    fun newPendingFile(extension: String = "jpg"): File {
        val dir = File(context.cacheDir, "scans/pending").also { it.mkdirs() }
        return File(dir, "${UUID.randomUUID()}.$extension")
    }

    /**
     * File temporaneo per una pagina gia' processata (ritaglio + filtro)
     * accumulata nella sessione multi-pagina, in attesa del salvataggio finale.
     * Solo in `cacheDir`: al salvataggio i file vengono copiati in `filesDir`.
     */
    fun newSessionPageFile(extension: String = "jpg"): File {
        val dir = File(context.cacheDir, "scans/session").also { it.mkdirs() }
        return File(dir, "${UUID.randomUUID()}.$extension")
    }

    private fun documentDir(documentId: Long, workspace: String?): File =
        File(
            if (workspace != null) workspaceDir(workspace)
            else File(context.filesDir, "documents"),
            "$documentId"
        ).also { it.mkdirs() }

    /** File originale (immagine sorgente) di una pagina confermata, in `filesDir`. */
    fun originalFile(documentId: Long, pageIndex: Int): File =
        originalFile(documentId, pageIndex, null)

    fun originalFile(documentId: Long, pageIndex: Int, workspace: String?): File =
        File(documentDir(documentId, workspace), "original_$pageIndex.jpg")

    /** File processato (ritagliato + filtro) di una pagina, in `filesDir`. */
    fun processedFile(documentId: Long, pageIndex: Int): File =
        processedFile(documentId, pageIndex, null)

    fun processedFile(documentId: Long, pageIndex: Int, workspace: String?): File =
        File(documentDir(documentId, workspace), "page_$pageIndex.jpg")

    /**
     * Nuovo file processato con nome UNIVOCO per pagina
     * (`page_<uuid>.jpg`): il nome NON dipende da `pageIndex`, che
     * dopo cancellazioni/riordinamenti puo' collidere con il file di
     * un'altra pagina viva (es. cancellata A, aggiunta pagina ->
     * `page_2.jpg` sovrascriveva C). Ogni scrittura di una pagina
     * nuova deve passare da qui; le modifiche di una pagina esistente
     * devono invece riusare il suo `processedPath` corrente.
     */
    fun newProcessedFile(documentId: Long, workspace: String?): File =
        File(documentDir(documentId, workspace), "page_${UUID.randomUUID()}.jpg")

    /**
     * Nuovo file originale con nome univoco (`original_<uuid>.jpg`),
     * con la stessa ragione di [newProcessedFile].
     */
    fun newOriginalFile(documentId: Long, workspace: String?): File =
        File(documentDir(documentId, workspace), "original_${UUID.randomUUID()}.jpg")

    /** File PDF esportato, pronto per FileProvider / Share Sheet. */
    fun exportFile(title: String): File {
        val dir = File(context.filesDir, "exports").also { it.mkdirs() }
        val safe = title.ifBlank { context.getString(R.string.document_file_fallback) }.replace(Regex("[^A-Za-z0-9 _-]"), "_")
        return File(dir, "$safe.pdf")
    }

    /** File PDF esportato con il nome scelto dall'utente (`.pdf` preservato). */
    fun exportFileNamed(fileName: String): File {
        val dir = File(context.filesDir, "exports").also { it.mkdirs() }
        val withExtension = fileName.trim().ifBlank { "folio.pdf" }
            .let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }
        val safe = withExtension.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .ifBlank { "folio.pdf" }
        return File(dir, safe)
    }

    /** Statistiche di un'area di lavoro, per la schermata Impostazioni. */
    data class WorkspaceStat(
        val id: Long = 0,
        val name: String,
        val displayName: String = name,
        val folderName: String = name,
        val documentCount: Int,
        val totalSizeBytes: Long,
        val directoryPath: String,
        val isLocked: Boolean = false
    )

    /**
     * Statistiche per area di lavoro dalla tabella `workspaces` (fonte di
     * verita', sincronizzata con Home): displayName, percorso reale basato
     * su `folderName`, conteggio documenti e dimensione.
     */
    suspend fun getWorkspaceStats(): List<WorkspaceStat> = withContext(Dispatchers.IO) {
        ensureDefaultWorkspaces()
        workspaceDao.getAll().map { entity ->
            val dir = File(workspacesBaseDir(), entity.folderName).also { it.mkdirs() }
            WorkspaceStat(
                id = entity.id,
                name = entity.displayName,
                displayName = entity.displayName,
                folderName = entity.folderName,
                documentCount = dao.countDocumentsByWorkspace(entity.displayName),
                totalSizeBytes = dao.sumSizeByWorkspace(entity.displayName),
                directoryPath = dir.absolutePath,
                isLocked = entity.isLocked
            )
        }
    }

    companion object {
        /** Mappa un motivo di rifiuto del validatore sulla risorsa localizzata. */
        fun errorReasonRes(reason: WorkspaceNameValidator.ErrorReason): Int = when (reason) {
            WorkspaceNameValidator.ErrorReason.INVALID -> R.string.err_workspace_invalid
            WorkspaceNameValidator.ErrorReason.DUPLICATE -> R.string.err_workspace_duplicate
            WorkspaceNameValidator.ErrorReason.FOLDER_COLLISION -> R.string.err_workspace_folder_collision
        }

        fun mimeTypeFor(file: File): String =
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                ?: "application/octet-stream"
    }
}
