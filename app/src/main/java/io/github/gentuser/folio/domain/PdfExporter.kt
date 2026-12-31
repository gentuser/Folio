package io.github.gentuser.folio.domain

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.gentuser.folio.data.local.DocumentEntity
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.repository.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.min

/**
 * Export PDF multipagina con writer raw minimo.
 *
 * `android.graphics.pdf.PdfDocument` non conserva la compressione JPEG
 * di una Bitmap passata a `canvas.drawBitmap` (la converte e la
 * ri-comprime internamente), quindi qui ogni pagina viene prima
 * ridimensionata al lato lungo di [PdfQuality] e compressa JPEG, e i
 * byte JPEG gia' compressi vengono incorporati direttamente nel PDF
 * come XObject immagine con `/Filter /DCTDecode`: il peso del PDF e'
 * pari al peso dei JPEG (+ pochi KB di struttura).
 *
 * Ogni pagina usa le proprie dimensioni in punti PostScript (A4 595x842,
 * Lettera 612x792, ecc.) e il proprio orientamento.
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
        // Lettera: pagina sempre 612x792 pt; l'immagine ritagliata
        // viene centrata e adattata (fit) senza stirarla (vedi writeJpegPdf).
        PageFormat.LETTER -> PageSizePoints(612f, 792f)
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

    /** Pagina pronta per il PDF: byte JPEG gia' compressi e dimensioni. */
    data class JpegPage(
        val jpegBytes: ByteArray,
        val widthPx: Int,
        val heightPx: Int,
        val pageWidthPt: Float,
        val pageHeightPt: Float,
        /** Righe OCR normalizzate alla bitmap JPEG (vuote = nessun livello di testo). */
        val ocrLines: List<OcrLine> = emptyList()
    )

    suspend fun export(
        context: Context,
        document: DocumentEntity,
        pages: List<PageEntity>,
        quality: PdfQuality = PdfQuality.MEDIUM,
        outputFile: File = DocumentRepository(context).exportFile(document.title),
        /** OCR on-device: livello di testo invisibile (ricercabile) per pagina. */
        includeOcr: Boolean = true,
        /** Password opzionale: se impostata, il PDF viene cifrato (Standard Security Handler). */
        password: String? = null
    ): File = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Nessuna pagina da esportare" }
        val jpegPages = pages.sortedBy { it.pageIndex }.mapNotNull { page ->
            val source = resolvePageSource(context, page)
            if (source != null) encodeJpegPage(source, page.format, page.orientation, quality, includeOcr)
            else null
        }
        require(jpegPages.size == pages.size) { "Impossibile leggere una pagina del documento" }
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { writeJpegPdf(it, jpegPages, password) }
        outputFile
    }

    /**
     * Unione PDF: genera UN singolo PDF multipagina dalle pagine di
     * piu' documenti, nell'ordine della lista (e per documento in
     * ordine di [PageEntity.pageIndex]), scrivendolo su [outputFile].
     * Ogni pagina usa il proprio formato/qualita' come in [export];
     * se una pagina non e' leggibile l'intera unione fallisce senza
     * scrivere file parziali.
     */
    suspend fun merge(
        context: Context,
        documentsWithPages: List<Pair<DocumentEntity, List<PageEntity>>>,
        quality: PdfQuality = PdfQuality.MEDIUM,
        outputFile: File,
        includeOcr: Boolean = true,
        password: String? = null
    ): File = withContext(Dispatchers.IO) {
        require(documentsWithPages.isNotEmpty()) { "Nessun documento da unire" }
        val totalPages = documentsWithPages.sumOf { it.second.size }
        require(totalPages > 0) { "Nessuna pagina da unire" }
        val jpegPages = documentsWithPages.flatMap { (_, pages) ->
            pages.sortedBy { it.pageIndex }.mapNotNull { page ->
                resolvePageSource(context, page)?.let {
                    encodeJpegPage(it, page.format, page.orientation, quality, includeOcr)
                }
            }
        }
        require(jpegPages.size == totalPages) {
            "Impossibile leggere una pagina dei documenti selezionati"
        }
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { writeJpegPdf(it, jpegPages, password) }
        outputFile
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
        quality: PdfQuality = PdfQuality.MEDIUM,
        includeOcr: Boolean = true,
        password: String? = null
    ): File? = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Nessuna pagina da esportare" }
        require((outputFile == null) xor (outputUri == null)) {
            "Specificare esattamente una destinazione: file oppure Uri"
        }
        val jpegPages = pages.mapIndexed { index, page ->
            encodeJpegPage(page.file, page.format, page.orientation, quality, includeOcr)
                ?: error("Impossibile leggere la pagina ${index + 1}")
        }
        when {
            outputFile != null -> {
                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { writeJpegPdf(it, jpegPages, password) }
                outputFile
            }
            else -> {
                context.contentResolver.openOutputStream(outputUri!!)?.use { out ->
                    writeJpegPdf(out, jpegPages, password)
                } ?: error("Impossibile aprire la destinazione selezionata")
                null
            }
        }
    }

    /** File sorgente di una pagina: processata, con fallback all'originale. */
    private fun resolvePageSource(context: Context, page: PageEntity): File? {
        val resolve: (String) -> File = { path ->
            if (File(path).isAbsolute) File(path) else File(context.filesDir, path)
        }
        return listOf(page.processedPath, page.originalPath)
            .map(resolve).firstOrNull { it.exists() }
    }

    /**
     * Decodifica entro [PdfQuality.maxDimension] (garantito anche dopo la
     * rotazione EXIF), comprime JPEG a [PdfQuality.jpegQuality] e ritorna
     * i byte con le dimensioni della bitmap compressa: e' questo JPEG,
     * non una Bitmap, a finire nel PDF.
     */
    private suspend fun encodeJpegPage(
        file: File,
        format: PageFormat,
        orientation: DocumentOrientation,
        quality: PdfQuality,
        includeOcr: Boolean = true
    ): JpegPage? {
        if (!file.exists()) return null
        val decoded = ImageProcessor.decodeSampledBitmapFromFile(file, quality.maxDimension)
            ?: return null
        val capped = ImageProcessor.downscaleBitmap(decoded, quality.maxDimension)
        val jpegBytes = try {
            ByteArrayOutputStream().use { out ->
                check(capped.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, out))
                out.toByteArray()
            }
        } catch (e: Exception) {
            if (capped !== decoded) capped.recycle()
            return null
        }
        val width = capped.width
        val height = capped.height
        // OCR sulla stessa bitmap che finisce nel PDF: il livello di
        // testo invisibile e' allineato pixel-per-pixel all'immagine.
        // Fallimento OCR = export senza livello di testo, mai errore.
        val ocrLines = if (includeOcr) {
            OcrManager.recognizeBitmap(capped).lines
        } else {
            emptyList()
        }
        capped.recycle() // downscaleBitmap ha gia' riciclato decoded se diverso
        val size = pageSizePoints(format, orientation, width.toFloat() / height.toFloat())
        return JpegPage(jpegBytes, width, height, size.width, size.height, ocrLines)
    }

    /**
     * Writer PDF raw: catalogo, albero pagine, font Helvetica per il
     * livello OCR e, per pagina, un oggetto Page, uno stream di
     * contenuto (sfondo bianco + `cm`/`Do` centrato + eventuale
     * livello di testo invisibile `3 Tr`) e un XObject immagine
     * `/Filter /DCTDecode` con i byte JPEG.
     * Funzione pura (solo [java.io]): testabile su JVM.
     */
    fun writeJpegPdf(out: OutputStream, pages: List<JpegPage>, password: String? = null) {
        require(pages.isNotEmpty()) { "Nessuna pagina da scrivere" }
        val fileId = password?.takeIf { it.isNotBlank() }?.let { PdfEncryption.randomFileId() }
        val keyData = if (fileId != null) PdfEncryption.deriveKeyData(password!!.trim(), fileId = fileId) else null
        val encryptObjectNum = 4 + pages.size * 3
        val buf = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun writeString(s: String) = buf.write(s.toByteArray(Charsets.ISO_8859_1))
        fun stageString(stage: ByteArrayOutputStream, s: String) =
            stage.write(s.toByteArray(Charsets.ISO_8859_1))

        /**
         * Scrive un oggetto in staging, poi (se cifrato e oggetto != Encrypt)
         * cifra i dati di ogni stream con la chiave specifica dell'oggetto
         * (algoritmo 3.1/3.6). I dizionari dei nostri oggetti non contengono
         * stringhe letterali fuori dagli stream, quindi cifra solo i dati
         * di stream, come richiede lo Standard Security Handler.
         */
        fun writeObject(number: Int, body: (ByteArrayOutputStream) -> Unit) {
            offsets += buf.size()
            val stage = ByteArrayOutputStream()
            body(stage)
            var bodyBytes = stage.toByteArray()
            if (keyData != null && number != encryptObjectNum) {
                val key = PdfEncryption.objectKey(keyData.passwordKey, number)
                val streamMarker = "\nstream\n".toByteArray(Charsets.US_ASCII)
                val endMarker = "\nendstream".toByteArray(Charsets.US_ASCII)
                fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
                    if (needle.isEmpty() || fromIndex >= haystack.size) return -1
                    outer@ for (i in fromIndex..haystack.size - needle.size) {
                        for (j in needle.indices) {
                            if (haystack[i + j] != needle[j]) continue@outer
                        }
                        return i
                    }
                    return -1
                }
                val encrypted = ByteArrayOutputStream(bodyBytes.size)
                var pos = 0
                while (true) {
                    val markerAt = indexOfBytes(bodyBytes, streamMarker, pos)
                    if (markerAt < 0) break
                    val dataStart = markerAt + streamMarker.size
                    val dataEnd = indexOfBytes(bodyBytes, endMarker, dataStart)
                    if (dataEnd < 0) break
                    encrypted.write(bodyBytes, pos, dataStart - pos)
                    encrypted.write(PdfEncryption.rc4(key, bodyBytes.copyOfRange(dataStart, dataEnd)))
                    pos = dataEnd
                }
                encrypted.write(bodyBytes, pos, bodyBytes.size - pos)
                bodyBytes = encrypted.toByteArray()
            }
            writeString("$number 0 obj\n")
            buf.write(bodyBytes)
            writeString("\nendobj\n")
        }
        writeString("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n")

        // 1 = Catalogo, 2 = albero pagine, 3 = font Helvetica (Base 14);
        // poi per pagina i: Page = 4 + i*3, Contents = 5 + i*3, Image = 6 + i*3;
        // eventuale Encrypt = 4 + pages*3 (solo con password).
        writeObject(1) { stageString(it, "<< /Type /Catalog /Pages 2 0 R >>") }
        val kids = pages.indices.joinToString(" ") { "${4 + it * 3} 0 R" }
        writeObject(2) { stageString(it, "<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>") }
        writeObject(3) {
            stageString(
                it,
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica " +
                    "/Encoding /WinAnsiEncoding >>"
            )
        }
        pages.forEachIndexed { index, page ->
            val pageNum = 4 + index * 3
            val contentNum = 5 + index * 3
            val imageNum = 6 + index * 3
            val scale = min(
                page.pageWidthPt / page.widthPx.toFloat(),
                page.pageHeightPt / page.heightPx.toFloat()
            )
            val drawW = page.widthPx * scale
            val drawH = page.heightPx * scale
            val x = (page.pageWidthPt - drawW) / 2f
            val y = (page.pageHeightPt - drawH) / 2f
            val hasTextLayer = page.ocrLines.isNotEmpty()
            val resources = if (hasTextLayer) {
                "/Resources << /XObject << /Im$index $imageNum 0 R >> " +
                    "/Font << ${PdfTextLayer.FONT_RESOURCE} 3 0 R >> >>"
            } else {
                "/Resources << /XObject << /Im$index $imageNum 0 R >> >>"
            }
            writeObject(pageNum) {
                stageString(
                    it,
                    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " +
                        "${page.pageWidthPt.toInt()} ${page.pageHeightPt.toInt()}] " +
                        "$resources /Contents $contentNum 0 R >>"
                )
            }
            val content = ByteArrayOutputStream()
            content.write(
                ("1 1 1 rg 0 0 ${page.pageWidthPt} ${page.pageHeightPt} re f\n" +
                    "q ${drawW} 0 0 ${drawH} $x $y cm /Im$index Do Q\n")
                    .toByteArray(Charsets.ISO_8859_1)
            )
            if (hasTextLayer) {
                content.write(
                    PdfTextLayer.buildContent(
                        lines = page.ocrLines,
                        imageDrawX = x,
                        imageDrawY = y,
                        imageDrawW = drawW,
                        imageDrawH = drawH
                    )
                )
            }
            val contentBytes = content.toByteArray()
            writeObject(contentNum) {
                stageString(it, "<< /Length ${contentBytes.size} >>\nstream\n")
                it.write(contentBytes)
                stageString(it, "\nendstream")
            }
            writeObject(imageNum) {
                stageString(
                    it,
                    "<< /Type /XObject /Subtype /Image /Width ${page.widthPx} " +
                        "/Height ${page.heightPx} /ColorSpace /DeviceRGB " +
                        "/BitsPerComponent 8 /Filter /DCTDecode /Length ${page.jpegBytes.size} >>\nstream\n"
                )
                it.write(page.jpegBytes)
                stageString(it, "\nendstream")
            }
        }
        if (keyData != null && fileId != null) {
            writeObject(encryptObjectNum) {
                stageString(
                    it,
                    // /V 2 (non /V 1): /Length 128 con R=3 richiede V=2 e
                    // chiave password da 16 byte nelle chiavi di oggetto.
                    "<< /Filter /Standard /V 2 /R ${PdfEncryption.REVISION} " +
                        "/Length ${PdfEncryption.KEY_BITS} /P ${PdfEncryption.PERMISSIONS} " +
                        "/O <${PdfEncryption.hexOf(keyData.oValue)}> /U <${PdfEncryption.hexOf(keyData.uValue)}> " +
                        // Con R=3 (RC4-128) i metadati non sono cifrabili:
                        // /EncryptMetadata true e' rifiutato da PDFium e
                        // Ghostscript pur essendo tollerato da pypdf/MuPDF.
                        "/EncryptMetadata false >>"
                )
            }
        }

        val xrefOffset = buf.size()
        val totalObjects = 3 + pages.size * 3 + if (keyData != null) 1 else 0
        writeString("xref\n0 ${totalObjects + 1}\n")
        writeString("0000000000 65535 f \n")
        offsets.forEach { writeString(String.format("%010d 00000 n \n", it)) }
        val trailerExtra = if (keyData != null && fileId != null) {
            " /Encrypt $encryptObjectNum 0 R /ID [<${PdfEncryption.hexOf(fileId)}> <${PdfEncryption.hexOf(fileId)}>]"
        } else {
            ""
        }
        writeString(
            "trailer\n<< /Size ${totalObjects + 1} /Root 1 0 R$trailerExtra >>\n" +
                "startxref\n$xrefOffset\n%%EOF\n"
        )
        out.write(buf.toByteArray())
        out.flush()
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
            Intent.createChooser(intent, context.getString(R.string.share_pdf))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
