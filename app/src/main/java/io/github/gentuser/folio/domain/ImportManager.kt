package io.github.gentuser.folio.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.repository.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.min

/**
 * Importazione in blocco da una cartella SAF (es. esportazioni
 * CamScanner): PDF e immagini vengono copiati nello storage interno
 * dell'app e registrati nel DB. Mai `MANAGE_EXTERNAL_STORAGE`: il
 * permesso arriva da [ActivityResultContracts.OpenDocumentTree].
 */
class ImportManager(
    private val context: Context,
    private val repository: DocumentRepository
) {

    data class Result(val imported: Int, val skipped: Int, val failed: Int = 0)

    private val quality: PdfQuality = PdfQuality.MEDIUM
    private val workspace = "Generale"

    /**
     * Scansiona [treeUri] (piu' le sottocartelle di 1° livello) e importa
     * PDF e immagini supportati. [onProgress] e' chiamata dopo ogni file
     * elaborato con (fatti, totali). I duplicati (stesso titolo e
     * dimensione quasi identica) vengono saltati.
     */
    suspend fun importFromTree(
        treeUri: Uri,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Result = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext Result(0, 0)
        val files = (root.listFiles().toList() +
            root.listFiles().filter { it.isDirectory }.flatMap { it.listFiles().toList() })
            .filter { it.isFile && isSupported(it) }
            .sortedBy { it.name?.lowercase() ?: "" }
        if (files.isEmpty()) return@withContext Result(0, 0)

        val existing = repository.getAllDocuments()
        val seenInBatch = mutableSetOf<Pair<String, Long>>()
        fun isDuplicate(title: String, size: Long): Boolean {
            val tolerance = maxOf(1024L, size * 5 / 100)
            if (existing.any {
                    it.title.equals(title, ignoreCase = true) &&
                        abs(it.totalSizeBytes - size) <= tolerance
                }) {
                return true
            }
            // Secondo file con stesso titolo+dimensione dentro il batch.
            return !seenInBatch.add(title.lowercase() to size)
        }

        var imported = 0
        var skipped = 0
        var failed = 0
        var done = 0
        var index = 0
        while (index < files.size) {
            val file = files[index]
            // Immagini con lo stesso prefisso (es. IMG_001, IMG_002):
            // raggruppate in un unico documento multipagina.
            val group = if (isImage(file)) {
                val prefix = imagePrefix(file.name.orEmpty())
                if (prefix != null) {
                    val rest = mutableListOf<DocumentFile>()
                    var j = index + 1
                    while (j < files.size && isImage(files[j]) &&
                        imagePrefix(files[j].name.orEmpty()) == prefix
                    ) {
                        rest += files[j]
                        j++
                    }
                    if (rest.isNotEmpty()) {
                        val grouped = listOf(file) + rest
                        index = j
                        grouped
                    } else {
                        index++
                        listOf(file)
                    }
                } else {
                    index++
                    listOf(file)
                }
            } else {
                index++
                listOf(file)
            }
            val title = groupTitle(group)
            val size = group.sumOf { it.length() }
            if (isDuplicate(title, size)) {
                skipped += group.size
                done += group.size
                onProgress(done, files.size)
                continue
            }
            val ok = runCatching {
                if (isPdf(group.first())) importPdf(group.first(), title) else importImages(group, title)
            }.isSuccess
            if (ok) imported++ else failed++
            done += group.size
            onProgress(done, files.size)
        }
        Result(imported, skipped, failed)
    }

    private fun isSupported(file: DocumentFile): Boolean =
        isPdf(file) || isImage(file)

    private fun mimeOf(file: DocumentFile): String? =
        runCatching { context.contentResolver.getType(file.uri) }.getOrNull()

    private fun isPdf(file: DocumentFile): Boolean =
        mimeOf(file) == "application/pdf" ||
            file.name?.endsWith(".pdf", ignoreCase = true) == true

    private fun isImage(file: DocumentFile): Boolean =
        mimeOf(file) in setOf("image/jpeg", "image/png") ||
            file.name?.let {
                it.endsWith(".jpg", ignoreCase = true) ||
                    it.endsWith(".jpeg", ignoreCase = true) ||
                    it.endsWith(".png", ignoreCase = true)
            } == true

    /** Prefisso comune prima di una coda numerica (IMG_001 -> "IMG_"), null se assente. */
    private fun imagePrefix(fileName: String): String? {
        val base = fileName.substringBeforeLast('.')
        val prefix = base.trimEnd { it.isDigit() }
        return if (prefix.length >= 3 && prefix != base) prefix else null
    }

    private fun groupTitle(group: List<DocumentFile>): String {
        val base = group.first().name?.substringBeforeLast('.')?.trim().orEmpty()
        val prefix = imagePrefix(base)
        return (if (prefix != null && group.size > 1) prefix.trimEnd('_').ifBlank { prefix } else base)
            .ifBlank { "Importato" }
    }

    /** PDF: copia in storage interno, pagine renderizzate in .jpg, miniatura leggera. */
    private suspend fun importPdf(file: DocumentFile, title: String) {
        val temp = repository.newPendingFile("pdf")
        copyDocumentFile(file, temp)
        val pfd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
        val documentId = repository.insertImportedDocument(
            title = title,
            createdAt = file.lastModified(),
            updatedAt = file.lastModified()
        )
        try {
            PdfRenderer(pfd).use { renderer ->
                val sourceDest = repository.importSourceFile(documentId, workspace, "source.pdf")
                temp.copyTo(sourceDest, overwrite = true)
                val storedSource = repository.storedPath(sourceDest)
                for (pageIndex in 0 until renderer.pageCount) {
                    renderer.openPage(pageIndex).use { page ->
                        val rendered = renderPage(page, quality.maxDimension)
                        val dest = repository.processedFile(documentId, pageIndex, workspace)
                        ImageProcessor.saveBitmapJpeg(rendered, dest, quality = 85)
                        rendered.recycle()
                        repository.addPage(
                            PageEntity(
                                documentId = documentId,
                                pageIndex = pageIndex,
                                originalPath = storedSource,
                                processedPath = repository.storedPath(dest),
                                filter = PageFilter.ORIGINAL,
                                format = PageFormat.AUTO,
                                orientation = if (page.width >= page.height) {
                                    DocumentOrientation.LANDSCAPE
                                } else {
                                    DocumentOrientation.PORTRAIT
                                },
                                widthPx = page.width,
                                heightPx = page.height,
                                createdAt = file.lastModified()
                            )
                        )
                    }
                }
                if (renderer.pageCount > 0) {
                    renderer.openPage(0).use { first ->
                        val thumb = renderPage(first, 480)
                        val thumbDest = repository.thumbnailFile(documentId, workspace)
                        ImageProcessor.saveBitmapJpeg(thumb, thumbDest, quality = 85)
                        thumb.recycle()
                        repository.setDocumentThumbnail(documentId, repository.storedPath(thumbDest))
                    }
                }
            }
        } finally {
            pfd.close()
            temp.delete()
        }
        // L'originale e' gia' un PDF: copialo anche nell'export, cosi'
        // la dimensione mostrata e' quella del file consegnato.
        repository.exportFile(title).let { export ->
            repository.importSourceFile(documentId, workspace, "source.pdf")
                .copyTo(export, overwrite = true)
        }
        repository.refreshStatsAfterExport(documentId)
    }

    /** Immagini: decode EXIF-aware, original .jpg + processato a qualita' Media. */
    private suspend fun importImages(group: List<DocumentFile>, title: String) {
        val documentId = repository.insertImportedDocument(
            title = title,
            createdAt = group.first().lastModified(),
            updatedAt = group.first().lastModified()
        )
        group.forEachIndexed { index, file ->
            val temp = repository.newPendingFile("jpg")
            copyDocumentFile(file, temp)
            val decoded = ImageProcessor.decodeSampledBitmapFromFile(temp, quality.maxDimension)
                ?: error("Impossibile leggere ${file.name}")
            val originalDest = repository.originalFile(documentId, index, workspace)
            ImageProcessor.saveBitmapJpeg(decoded, originalDest, quality = 95)
            val processedDest = repository.processedFile(documentId, index, workspace)
            ImageProcessor.saveBitmapJpeg(decoded, processedDest, quality = quality.jpegQuality)
            val orientation = if (decoded.width >= decoded.height) {
                DocumentOrientation.LANDSCAPE
            } else {
                DocumentOrientation.PORTRAIT
            }
            val widthPx = decoded.width
            val heightPx = decoded.height
            var decodedRecycled = false
            if (index == 0) {
                // downscaleBitmap ricicla `decoded` se crea una copia.
                val thumb = ImageProcessor.downscaleBitmap(decoded, 480)
                val thumbDest = repository.thumbnailFile(documentId, workspace)
                ImageProcessor.saveBitmapJpeg(thumb, thumbDest, quality = 85)
                if (thumb !== decoded) {
                    thumb.recycle()
                    decodedRecycled = true
                }
                repository.setDocumentThumbnail(documentId, repository.storedPath(thumbDest))
            }
            if (!decodedRecycled) decoded.recycle()
            temp.delete()
            repository.addPage(
                PageEntity(
                    documentId = documentId,
                    pageIndex = index,
                    originalPath = repository.storedPath(originalDest),
                    processedPath = repository.storedPath(processedDest),
                    filter = PageFilter.ORIGINAL,
                    format = PageFormat.AUTO,
                    orientation = orientation,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    createdAt = file.lastModified()
                )
            )
        }
        // Genera subito il PDF del documento importato (Media).
        val pages = repository.getPages(documentId)
        if (pages.isNotEmpty()) {
            PdfExporter.export(context, repository.getDocumentById(documentId)!!, pages, quality)
            repository.refreshStatsAfterExport(documentId)
        }
    }

    private fun renderPage(page: PdfRenderer.Page, maxDimension: Int): Bitmap {
        val scale = min(
            maxDimension.toFloat() / page.width,
            maxDimension.toFloat() / page.height
        ).coerceAtMost(1f)
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1),
            (page.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        page.render(bitmap, null, Matrix(), PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
        return bitmap
    }

    private fun copyDocumentFile(source: DocumentFile, dest: File) {
        context.contentResolver.openInputStream(source.uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Impossibile aprire ${source.name}")
    }

}
