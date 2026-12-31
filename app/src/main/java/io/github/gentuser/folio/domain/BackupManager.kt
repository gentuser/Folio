package io.github.gentuser.folio.domain

import android.app.Application
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.local.WorkspaceEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.repository.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

/**
 * Backup cifrato locale `.folio` (vedi [BackupCrypto]): esporta
 * workspaces, documenti, pagine e file in `filesDir` (piu' la firma)
 * come righe JSON + file dentro uno ZIP, poi cifra tutto con la
 * password dell'utente. `allowBackup="false"` resta invariato: questo
 * e' l'unico canale di backup, scelto e cifrato esplicitamente.
 *
 * Il ripristino riassegna id di documenti/pagine (un import su un
 * archivio gia' popolato non deve mai sovrascrivere righe vive) e
 * riscrive il segmento `<documentId>/` dei percorsi con il nuovo id. I file
 * vengono scritti PRIMA delle righe: se una scrittura fallisce, Room
 * resta intatta. Nessuna password viene salvata.
 */
class BackupManager(
    private val repository: DocumentRepository,
    private val application: Application
) {

    data class ImportSummary(
        val workspaces: Int,
        val documents: Int,
        val pages: Int,
        val files: Int
    )

    /** Scrive il backup cifrato su [output] (SAF CreateDocument). */
    suspend fun exportBackup(password: String, output: OutputStream): Unit =
        withContext(Dispatchers.IO) {
            BackupCrypto.requireStrongPassword(password)
            val workspaces = repository.getAllWorkspaceEntities()
            val documents = repository.getAllDocuments()
            val pages = repository.getAllPages()
            val entries = mutableListOf<Pair<String, ByteArray>>()
            entries += "manifest.json" to Json.write(
                Json.obj(
                    "format" to Json.str(FORMAT),
                    "version" to Json.num(FORMAT_VERSION),
                    "createdAt" to Json.num(System.currentTimeMillis()),
                    "appVersionName" to Json.str(
                        runCatching {
                            application.packageManager
                                .getPackageInfo(application.packageName, 0).versionName
                        }.getOrNull() ?: ""
                    ),
                    "workspaceCount" to Json.num(workspaces.size),
                    "documentCount" to Json.num(documents.size),
                    "pageCount" to Json.num(pages.size),
                    "hasSignature" to Json.bool(repository.hasSignature())
                )
            ).toByteArray(Charsets.UTF_8)
            entries += "workspaces.json" to Json.write(
                Json.arr(workspaces.map(::workspaceToJson))
            ).toByteArray(Charsets.UTF_8)
            entries += "documents.json" to Json.write(
                Json.arr(documents.map(::documentToJson))
            ).toByteArray(Charsets.UTF_8)
            entries += "pages.json" to Json.write(
                Json.arr(pages.map(::pageToJson))
            ).toByteArray(Charsets.UTF_8)
            var fileCount = 0
            val seenFiles = HashSet<String>()
            fun addFile(storedPath: String?) {
                if (storedPath.isNullOrBlank() || !seenFiles.add(storedPath)) return
                val file = repository.resolveStoredPath(storedPath)
                if (!file.isFile) return
                runCatching {
                    entries += BackupCrypto.zipEntryNameForStoredPath(storedPath) to file.readBytes()
                    fileCount++
                }
            }
            documents.forEach { doc ->
                addFile(doc.thumbnailPath)
                pages.filter { it.documentId == doc.id }.forEach { page ->
                    addFile(page.originalPath)
                    addFile(page.processedPath)
                }
            }
            if (repository.hasSignature()) {
                runCatching {
                    entries += "signature.png" to repository.signatureFile().readBytes()
                    fileCount++
                }
            }
            output.use { it.write(BackupCrypto.encrypt(BackupCrypto.zip(entries), password)) }
        }

    /**
     * Ripristina un backup da [input] (SAF OpenDocument).
     * Solleva [IllegalArgumentException] su password errata, file
     * alterato o formato non riconosciuto.
     */
    suspend fun importBackup(input: InputStream, password: String): ImportSummary =
        withContext(Dispatchers.IO) {
            val plain = BackupCrypto.decrypt(input.readAllBytes(), password)
            val entries = BackupCrypto.unzip(plain).toMap()
            val manifest = Json.parse(entries["manifest.json"]?.decodeToString()
                ?: error("Backup senza manifest.json")).asObj()
            require(manifest["format"]?.asString() == FORMAT) { "Formato backup non riconosciuto" }
            require(manifest["version"]?.asNum() == FORMAT_VERSION.toLong()) {
                "Versione backup non supportata"
            }
            val workspaces = entries["workspaces.json"]?.decodeToString()?.let { parseArray(it) }
                ?.map(::workspaceFromJson) ?: emptyList()
            val documents = entries["documents.json"]?.decodeToString()?.let { parseArray(it) }
                ?.map(::documentFromJson) ?: emptyList()
            val pages = entries["pages.json"]?.decodeToString()?.let { parseArray(it) }
                ?.map(::pageFromJson) ?: emptyList()

            // Nuovi id riservati in ordine: nessuna collisione con righe vive.
            val nextId = ((repository.getAllDocuments().maxOfOrNull { it.id } ?: 0L) + 1)
            val newIdByOldId = documents.mapIndexed { index, doc ->
                doc.id to (nextId + index)
            }.toMap()
            // Layout reale: `workspaces/<folder>/<documentId>/page_*.jpg`
            // (e legacy `documents/<documentId>/...`): il segmento id e'
            // quello numerico subito prima di page_/original_/thumb.
            val idSegment = Regex("""(?<=/)(\d+)(?=/page_|/original_|/thumb\.jpg$)""")
            fun remapPath(path: String): String {
                val match = idSegment.find(path) ?: return path
                val newId = newIdByOldId[match.groupValues[1].toLongOrNull()] ?: return path
                return path.replaceRange(match.range, newId.toString())
            }

            // 1) File prima di Room: un fallimento qui lascia il DB intatto.
            var filesWritten = 0
            entries.forEach { (name, data) ->
                if (name == "signature.png") {
                    repository.signatureFile().also { it.parentFile?.mkdirs() }
                        .writeBytes(data)
                    filesWritten++
                } else {
                    val stored = BackupCrypto.storedPathForZipEntry(name) ?: return@forEach
                    val file = repository.resolveStoredPath(remapPath(stored))
                    file.parentFile?.mkdirs()
                    file.writeBytes(data)
                    filesWritten++
                }
            }
            // 2) Aree, documenti e pagine con id rimappati.
            workspaces.forEach { repository.restoreWorkspace(it) }
            documents.forEach { doc ->
                val newId = newIdByOldId[doc.id] ?: doc.id
                repository.restoreDocument(
                    doc.copy(
                        id = newId,
                        thumbnailPath = doc.thumbnailPath?.let(::remapPath)
                    ),
                    pages.filter { it.documentId == doc.id }.map { page ->
                        page.copy(
                            id = 0,
                            documentId = newId,
                            originalPath = remapPath(page.originalPath),
                            processedPath = remapPath(page.processedPath)
                        )
                    }
                )
            }
            ImportSummary(
                workspaces = workspaces.size,
                documents = documents.size,
                pages = pages.size,
                files = filesWritten
            )
        }

    // --- Serializzazione righe Room (Json puro, testabile) ---------------

    private fun workspaceToJson(w: WorkspaceEntity): Json.Value = Json.obj(
        "id" to Json.num(w.id),
        "displayName" to Json.str(w.displayName),
        "folderName" to Json.str(w.folderName),
        "isLocked" to Json.bool(w.isLocked),
        "createdAt" to Json.num(w.createdAt)
    )

    private fun documentToJson(d: DocumentEntity): Json.Value = Json.obj(
        "id" to Json.num(d.id),
        "title" to Json.str(d.title),
        "folder" to Json.str(d.folder),
        "workspace" to Json.str(d.workspace),
        "tags" to Json.str(d.tags),
        "ocrText" to Json.str(d.ocrText),
        "ocrIndexed" to Json.bool(d.ocrIndexed),
        "thumbnailPath" to Json.str(d.thumbnailPath),
        "pageCount" to Json.num(d.pageCount),
        "totalSizeBytes" to Json.num(d.totalSizeBytes),
        "createdAt" to Json.num(d.createdAt),
        "updatedAt" to Json.num(d.updatedAt)
    )

    private fun pageToJson(p: PageEntity): Json.Value = Json.obj(
        "id" to Json.num(p.id),
        "documentId" to Json.num(p.documentId),
        "pageIndex" to Json.num(p.pageIndex),
        "originalPath" to Json.str(p.originalPath),
        "processedPath" to Json.str(p.processedPath),
        "filter" to Json.str(p.filter.name),
        "format" to Json.str(p.format.name),
        "orientation" to Json.str(p.orientation.name),
        "widthPx" to Json.num(p.widthPx),
        "heightPx" to Json.num(p.heightPx),
        "rotationDegrees" to Json.num(p.rotationDegrees),
        "brightness" to Json.num(p.brightness),
        "contrast" to Json.num(p.contrast),
        "exposure" to Json.num(p.exposure),
        "createdAt" to Json.num(p.createdAt)
    )

    private fun workspaceFromJson(value: Json.Value): WorkspaceEntity {
        val obj = value.asObj()
        return WorkspaceEntity(
            id = obj["id"]?.asNum() ?: 0L,
            displayName = obj["displayName"]?.asString().orEmpty(),
            folderName = obj["folderName"]?.asString().orEmpty(),
            isLocked = obj["isLocked"]?.asBool() ?: false,
            createdAt = obj["createdAt"]?.asNum() ?: 0L
        )
    }

    private fun documentFromJson(value: Json.Value): DocumentEntity {
        val obj = value.asObj()
        return DocumentEntity(
            id = obj["id"]?.asNum() ?: 0L,
            title = obj["title"]?.asString().orEmpty(),
            folder = obj["folder"]?.asString() ?: "Generale",
            workspace = obj["workspace"]?.asString() ?: "Generale",
            tags = obj["tags"]?.asString().orEmpty(),
            ocrText = obj["ocrText"]?.asString().orEmpty(),
            ocrIndexed = obj["ocrIndexed"]?.asBool() ?: false,
            thumbnailPath = obj["thumbnailPath"]?.asStringOrNull(),
            pageCount = obj["pageCount"]?.asNum()?.toInt() ?: 0,
            totalSizeBytes = obj["totalSizeBytes"]?.asNum() ?: 0L,
            createdAt = obj["createdAt"]?.asNum() ?: 0L,
            updatedAt = obj["updatedAt"]?.asNum() ?: 0L
        )
    }

    private fun pageFromJson(value: Json.Value): PageEntity {
        val obj = value.asObj()
        return PageEntity(
            id = obj["id"]?.asNum() ?: 0L,
            documentId = obj["documentId"]?.asNum() ?: 0L,
            pageIndex = obj["pageIndex"]?.asNum()?.toInt() ?: 0,
            originalPath = obj["originalPath"]?.asString().orEmpty(),
            processedPath = obj["processedPath"]?.asString().orEmpty(),
            filter = runCatching { PageFilter.valueOf(obj["filter"]?.asString().orEmpty()) }
                .getOrDefault(PageFilter.MAGIC),
            format = runCatching { PageFormat.valueOf(obj["format"]?.asString().orEmpty()) }
                .getOrDefault(PageFormat.AUTO),
            orientation = runCatching {
                DocumentOrientation.valueOf(obj["orientation"]?.asString().orEmpty())
            }.getOrDefault(DocumentOrientation.PORTRAIT),
            widthPx = obj["widthPx"]?.asNum()?.toInt() ?: 0,
            heightPx = obj["heightPx"]?.asNum()?.toInt() ?: 0,
            rotationDegrees = obj["rotationDegrees"]?.asNum()?.toInt() ?: 0,
            brightness = obj["brightness"]?.asNum()?.toFloat() ?: 0f,
            contrast = obj["contrast"]?.asNum()?.toFloat() ?: 1f,
            exposure = obj["exposure"]?.asNum()?.toFloat() ?: 0f,
            createdAt = obj["createdAt"]?.asNum() ?: 0L
        )
    }

    private fun parseArray(text: String): List<Json.Value> =
        (Json.parse(text) as? Json.Value.Arr)?.items ?: error("JSON non e' un array")

    private fun Json.Value.asObj(): Json.Value.Obj =
        this as? Json.Value.Obj ?: error("JSON non e' un oggetto")

    private fun Json.Value?.asString(): String = (this as? Json.Value.Str)?.text ?: ""
    private fun Json.Value?.asStringOrNull(): String? = (this as? Json.Value.Str)?.text
    private fun Json.Value?.asNum(): Long? = (this as? Json.Value.Num)?.asLong()
    private fun Json.Value?.asBool(): Boolean? = (this as? Json.Value.Bool)?.value

    companion object {
        const val FORMAT = "folio-backup"
        const val FORMAT_VERSION = 1
    }
}
