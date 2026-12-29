package io.github.gentuser.folio.domain

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.repository.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.min

/**
 * Export PDF multipagina con PdfDocument nativo.
 *
 * Ogni pagina usa le proprie dimensioni in punti PostScript (A4 595x842,
 * Lettera 612x792, ecc.) e il proprio orientamento: un documento puo'
 * quindi contenere A4 verticale e A4 orizzontale mescolati.
 *
 * Ogni pagina viene ridimensionata al lato lungo massimo di
 * [PdfQuality] e ricompressa JPEG a [PdfQuality.jpegQuality] in memoria
 * (poi ri-decodificata) prima di `canvas.drawBitmap`: cosi' il peso del
 * PDF e' controllato dalla qualita' scelta, senza incorporare pixel
 * grezzi non compressi.
 */
object PdfExporter {

    /** Dimensioni pagina in punti (1/72 pollice), come richiesto dalla spec. */
    data class PageSizePoints(val width: Float, val height: Float)

    fun pageSizePoints(
        format: PageFormat,
        orientation: DocumentOrientation,
        bitmapAspect: Float
    ): PageSizePoints = when (format) {
        PageFormat.A4_PORTRAIT -> PageSizePoints(595f, 842f)
        PageFormat.A4_LANDSCAPE -> PageSizePoints(842f, 595f)
        PageFormat.LETTER -> if (orientation == DocumentOrientation.PORTRAIT) {
            PageSizePoints(612f, 792f)
        } else {
            PageSizePoints(792f, 612f)
        }
        // AUTO: proporzioni reali del ritaglio (immagine warpata), entro i
        // margini A4: la pagina PDF segue il quad, non un foglio A4 fisso.
        PageFormat.AUTO -> if (bitmapAspect >= 595f / 842f) {
            PageSizePoints(595f, (595f / bitmapAspect).coerceIn(1f, 842f))
        } else {
            PageSizePoints((842f * bitmapAspect).coerceIn(1f, 595f), 842f)
        }
        PageFormat.RECEIPT -> {
            // 80 mm ~ 226 pt di larghezza; altezza proporzionale, entro A4.
            val width = 226f
            val height = (width * bitmapAspect).coerceIn(300f, 842f)
            PageSizePoints(width, height)
        }
        PageFormat.FREE -> {
            // Massima dimensione A4 che preserva l'aspetto bitmap.
            if (bitmapAspect >= 595f / 842f) {
                PageSizePoints(595f, (595f / bitmapAspect).coerceIn(1f, 842f))
            } else {
                PageSizePoints((842f * bitmapAspect).coerceIn(1f, 595f), 842f)
            }
        }
    }

    suspend fun export(
        context: Context,
        document: DocumentEntity,
        pages: List<PageEntity>,
        quality: PdfQuality = PdfQuality.MEDIUM,
        outputFile: File = DocumentRepository(context).exportFile(document.title)
    ): File = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Nessuna pagina da esportare" }
        val sorted = pages.sortedBy { it.pageIndex }
        val pdf = PdfDocument()
        try {
            sorted.forEachIndexed { index, page ->
                val bitmap = decodePageBitmap(context, page, quality) ?: error(
                    "Impossibile leggere la pagina ${page.pageIndex + 1}"
                )
                try {
                    val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
                    val size = pageSizePoints(page.format, page.orientation, aspect)
                    val info = PdfDocument.PageInfo.Builder(
                        size.width.toInt(),
                        size.height.toInt(),
                        index + 1
                    ).create()
                    val pdfPage = pdf.startPage(info)
                    val canvas = pdfPage.canvas
                    // Sfondo bianco e immagine centrata, scalata per contenere.
                    canvas.drawColor(android.graphics.Color.WHITE)
                    val scale = min(
                        size.width / bitmap.width.toFloat(),
                        size.height / bitmap.height.toFloat()
                    )
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val left = (size.width - drawW) / 2f
                    val top = (size.height - drawH) / 2f
                    canvas.drawBitmap(
                        bitmap,
                        null,
                        android.graphics.RectF(left, top, left + drawW, top + drawH),
                        Paint().apply { isFilterBitmap = true; isAntiAlias = true }
                    )
                    pdf.finishPage(pdfPage)
                } finally {
                    bitmap.recycle()
                }
            }
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { pdf.writeTo(it) }
            outputFile
        } finally {
            pdf.close()
        }
    }

    /** Pagina gia' processata (file su disco) pronta per l'export multipagina. */
    data class ExportPage(
        val file: File,
        val format: PageFormat,
        val orientation: DocumentOrientation
    )

    /**
     * Genera un unico PDF multipagina da file gia' processati, nell'ordine
     * della lista, scrivendolo su [outputFile] (storage interno) oppure su
     * [outputUri] (Storage Access Framework, es. cartella Download scelta
     * dall'utente). Esattamente uno dei due deve essere non-null.
     *
     * Ritorna [outputFile] in modalita' file, `null` in modalita' Uri dopo
     * una scrittura riuscita. Lancia in caso di fallimento: il chiamante non
     * deve svuotare la sessione in quel caso.
     */
    suspend fun exportFromFiles(
        context: Context,
        pages: List<ExportPage>,
        outputFile: File? = null,
        outputUri: Uri? = null,
        quality: PdfQuality = PdfQuality.MEDIUM
    ): File? = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Nessuna pagina da esportare" }
        require((outputFile == null) xor (outputUri == null)) {
            "Specificare esattamente una destinazione: file oppure Uri"
        }
        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { index, page ->
                val bitmap = decodeExportBitmap(page.file, quality) ?: error(
                    "Impossibile leggere la pagina ${index + 1}"
                )
                try {
                    val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
                    val size = pageSizePoints(page.format, page.orientation, aspect)
                    val info = PdfDocument.PageInfo.Builder(
                        size.width.toInt(),
                        size.height.toInt(),
                        index + 1
                    ).create()
                    val pdfPage = pdf.startPage(info)
                    val canvas = pdfPage.canvas
                    canvas.drawColor(android.graphics.Color.WHITE)
                    val scale = min(
                        size.width / bitmap.width.toFloat(),
                        size.height / bitmap.height.toFloat()
                    )
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val left = (size.width - drawW) / 2f
                    val top = (size.height - drawH) / 2f
                    canvas.drawBitmap(
                        bitmap,
                        null,
                        android.graphics.RectF(left, top, left + drawW, top + drawH),
                        Paint().apply { isFilterBitmap = true; isAntiAlias = true }
                    )
                    pdf.finishPage(pdfPage)
                } finally {
                    bitmap.recycle()
                }
            }
            when {
                outputFile != null -> {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { pdf.writeTo(it) }
                    outputFile
                }
                else -> {
                    context.contentResolver.openOutputStream(outputUri!!)?.use { out ->
                        pdf.writeTo(out)
                    } ?: error("Impossibile aprire la destinazione selezionata")
                    null
                }
            }
        } finally {
            pdf.close()
        }
    }

    /** Decodifica un file processato campionata e ricompressa JPEG. */
    private fun decodeExportBitmap(file: File, quality: PdfQuality): Bitmap? =
        if (!file.exists()) null else decodeAndCompress(file, quality)

    /**
     * Legge la pagina processata (fallback: originale), la decodifica
     * campionata entro [PdfQuality.maxDimension] e la ricomprime JPEG al
     * livello di qualita' richiesto, ricaricandola come Bitmap.
     */
    private fun decodePageBitmap(context: Context, page: PageEntity, quality: PdfQuality): Bitmap? {
        // I percorsi persistiti possono essere relativi a filesDir.
        val resolve: (String) -> File = { path ->
            if (File(path).isAbsolute) File(path) else File(context.filesDir, path)
        }
        val source = listOf(page.processedPath, page.originalPath)
            .map(resolve).firstOrNull { it.exists() } ?: return null
        return decodeAndCompress(source, quality)
    }

    /**
     * Decodifica entro [PdfQuality.maxDimension], garantisce il lato lungo
     * massimo anche dopo la rotazione EXIF, ricomprime in JPEG e ri-decodifica
     * i byte: la bitmap passata a `canvas.drawBitmap` e' gia' JPEG-compressa.
     */
    private fun decodeAndCompress(file: File, quality: PdfQuality): Bitmap? {
        val decoded = ImageProcessor.decodeSampledBitmapFromFile(file, quality.maxDimension)
            ?: return null
        val capped = ImageProcessor.downscaleBitmap(decoded, quality.maxDimension)
        return try {
            val bytes = ByteArrayOutputStream().use { out ->
                check(capped.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, out))
                out.toByteArray()
            }
            val recompressed = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (recompressed != null && recompressed !== capped) capped.recycle()
            recompressed ?: capped
        } catch (e: Exception) {
            capped
        }
    }

    /** Apre il Share Sheet Android per il PDF generato via FileProvider. */
    fun sharePdf(context: Context, file: File) {
        require(file.exists()) { "File PDF non trovato: ${file.absolutePath}" }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(intent, "Condividi PDF")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
