package io.github.gentuser.folio.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.Image
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

/** Un codice rilevato: valore grezzo e formato (QR, EAN, Code 128, ...). */
data class BarcodeHit(val rawValue: String, val formatName: String)

/** Azione suggerita per un valore di codice: aprire un collegamento o copiarlo. */
enum class BarcodeAction { OPEN_URL, OPEN_EMAIL, OPEN_PHONE, COPY_TEXT }

/**
 * Cosa fare con un codice rilevato. Funzione pura: URL -> apri browser,
 * `mailto:` / `tel:` -> app dedicata, tutto il resto -> appunti.
 */
object BarcodeActions {
    fun actionFor(rawValue: String): BarcodeAction {
        val value = rawValue.trim()
        return when {
            value.startsWith("https://", ignoreCase = true) ||
                value.startsWith("http://", ignoreCase = true) -> BarcodeAction.OPEN_URL
            value.startsWith("mailto:", ignoreCase = true) -> BarcodeAction.OPEN_EMAIL
            value.startsWith("tel:", ignoreCase = true) -> BarcodeAction.OPEN_PHONE
            else -> BarcodeAction.COPY_TEXT
        }
    }

    /** Uri da aprire per le azioni OPEN_* (null per COPY_TEXT). */
    fun openUriFor(rawValue: String): String? {
        val value = rawValue.trim()
        return when (actionFor(value)) {
            BarcodeAction.OPEN_URL -> value
            BarcodeAction.OPEN_EMAIL -> "mailto:${value.substringAfter(":", "")}"
            BarcodeAction.OPEN_PHONE -> "tel:${value.substringAfter(":", "")}"
            BarcodeAction.COPY_TEXT -> null
        }
    }
}

/**
 * Rilevamento barcode/QR con ZXing Core (on-device, nessuna rete).
 * [MultiFormatReader] decodifica il primo codice presente nel frame:
 * e' cio' che la UI usa (`hits.first()`), quindi il contratto resta
 * `List<BarcodeHit>` ma con al massimo un elemento. Ogni errore
 * diventa lista vuota, mai eccezione verso la UI.
 */
object BarcodeManager {

    /**
     * Da frame CameraX: l'[Image] va chiusa dal chiamante SOLO dopo il
     * ritorno (la decodifica ZXing e' sincrona sulla Y-plane: chiuderla
     * prima leggerebbe un buffer gia' rilasciato). Se l'Image e' gia'
     * chiusa o non valida, lista vuota, mai crash.
     */
    suspend fun detectFromFrame(image: Image, rotationDegrees: Int): List<BarcodeHit> =
        withContext(Dispatchers.Default) {
            runCatching {
                val plane = image.planes.firstOrNull() ?: return@runCatching emptyList()
                val buffer: ByteBuffer = plane.buffer
                val width = image.width
                val height = image.height
                if (width <= 0 || height <= 0) return@runCatching emptyList()
                val data = ByteArray(width * height)
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                for (y in 0 until height) {
                    val rowOffset = y * rowStride
                    for (x in 0 until width) {
                        val index = rowOffset + x * pixelStride
                        if (index < buffer.limit()) {
                            data[y * width + x] = buffer.get(index)
                        }
                    }
                }
                decodeLuminanceArray(data, width, height, rotationDegrees)
            }.getOrDefault(emptyList())
        }

    /** Da immagine della Galleria (Uri di PickVisualMedia). */
    suspend fun detectFromUri(context: Context, uri: Uri): List<BarcodeHit> =
        withContext(Dispatchers.Default) {
            runCatching {
                val bitmap = decodeUriBitmap(context, uri) ?: return@runCatching emptyList()
                try {
                    decodeLuminanceArray(
                        bitmapToLuminance(bitmap), bitmap.width, bitmap.height
                    )
                } finally {
                    bitmap.recycle()
                }
            }.getOrDefault(emptyList())
        }

    /**
     * Decodifica un array di luminanza (0 = nero, 255 = bianco) con
     * ZXing. [rotationDegrees] e' la rotazione oraria da applicare
     * prima della decodifica (orientamento del sensore CameraX): se il
     * tentativo ruotato fallisce, riprova in orientazione originale, in
     * modo da tollerare entrambi i significati della rotazione.
     * `internal` per i test JVM: ZXing Core e' pura Java.
     */
    internal fun decodeLuminanceArray(
        data: ByteArray,
        width: Int,
        height: Int,
        rotationDegrees: Int = 0
    ): List<BarcodeHit> {
        if (width <= 0 || height <= 0 || data.size < width * height) return emptyList()
        val normalized = ((rotationDegrees % 360) + 360) % 360
        if (normalized != 0) {
            val (rotated, rotatedWidth, rotatedHeight) =
                rotateLuminance(data, width, height, normalized)
            val hit = decodeSingle(rotated, rotatedWidth, rotatedHeight).firstOrNull()
            if (hit != null) return listOf(hit)
        }
        return decodeSingle(data, width, height)
    }

    private fun decodeSingle(data: ByteArray, width: Int, height: Int): List<BarcodeHit> =
        runCatching {
            val hints = hashMapOf<DecodeHintType, Any>(
                DecodeHintType.POSSIBLE_FORMATS to BarcodeFormat.values().toList(),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8"
            )
            val result = MultiFormatReader().decode(
                BinaryBitmap(HybridBinarizer(ArrayLuminanceSource(data, width, height))),
                hints
            )
            result.text.takeIf { it.isNotBlank() }?.let {
                BarcodeHit(it, formatName(result.barcodeFormat))
            }?.let { listOf(it) } ?: emptyList()
        }.getOrDefault(emptyList())

    /** Ruota la griglia di luminanza di [degrees] gradi orari. */
    private fun rotateLuminance(
        data: ByteArray,
        width: Int,
        height: Int,
        degrees: Int
    ): Triple<ByteArray, Int, Int> {
        val rotated = ByteArray(data.size)
        when (degrees) {
            90 -> { // (x, y) -> (height - 1 - y, x); nuove dimensioni: height x width
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        rotated[x * height + (height - 1 - y)] = data[y * width + x]
                    }
                }
                return Triple(rotated, height, width)
            }
            180 -> { // (x, y) -> (width - 1 - x, height - 1 - y)
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        rotated[(height - 1 - y) * width + (width - 1 - x)] = data[y * width + x]
                    }
                }
                return Triple(rotated, width, height)
            }
            270 -> { // (x, y) -> (y, width - 1 - x); nuove dimensioni: height x width
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        rotated[(width - 1 - x) * height + y] = data[y * width + x]
                    }
                }
                return Triple(rotated, height, width)
            }
        }
        return Triple(data, width, height)
    }

    private fun decodeUriBitmap(context: Context, uri: Uri): Bitmap? {
        val degrees = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull()?.let(ImageProcessor::orientationToDegrees) ?: 0
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null
        val downscaled = if (maxOf(decoded.width, decoded.height) > 2000) {
            ImageProcessor.downscaleBitmap(decoded, 2000)
        } else {
            decoded
        }
        return if (degrees != 0) ImageProcessor.rotateBitmap(downscaled, degrees) else downscaled
    }

    private fun bitmapToLuminance(bitmap: Bitmap): ByteArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return ByteArray(pixels.size) { index ->
            val pixel = pixels[index]
            val luminance = (299 * ((pixel shr 16) and 0xFF) +
                587 * ((pixel shr 8) and 0xFF) +
                114 * (pixel and 0xFF)) / 1000
            luminance.toByte()
        }
    }

    internal fun formatName(format: BarcodeFormat): String = when (format) {
        BarcodeFormat.QR_CODE -> "QR Code"
        BarcodeFormat.CODE_128 -> "Code 128"
        BarcodeFormat.CODE_39 -> "Code 39"
        BarcodeFormat.CODE_93 -> "Code 93"
        BarcodeFormat.CODABAR -> "Codabar"
        BarcodeFormat.DATA_MATRIX -> "Data Matrix"
        BarcodeFormat.EAN_13 -> "EAN-13"
        BarcodeFormat.EAN_8 -> "EAN-8"
        BarcodeFormat.ITF -> "ITF"
        BarcodeFormat.UPC_A -> "UPC-A"
        BarcodeFormat.UPC_E -> "UPC-E"
        BarcodeFormat.PDF_417 -> "PDF417"
        BarcodeFormat.AZTEC -> "Aztec"
        BarcodeFormat.RSS_14 -> "RSS-14"
        BarcodeFormat.RSS_EXPANDED -> "RSS Expanded"
        BarcodeFormat.UPC_EAN_EXTENSION -> "UPC-EAN Extension"
        BarcodeFormat.MAXICODE -> "MaxiCode"
    }
}

/** [LuminanceSource] su un array di luminanza gia' orientato. */
private class ArrayLuminanceSource(
    private val data: ByteArray,
    width: Int,
    height: Int
) : LuminanceSource(width, height) {

    override fun getRow(y: Int, rowBuffer: ByteArray): ByteArray {
        require(y in 0 until height) { "Riga fuori range: $y" }
        return if (rowBuffer.size >= width) {
            System.arraycopy(data, y * width, rowBuffer, 0, width)
            rowBuffer
        } else {
            data.copyOfRange(y * width, y * width + rowBuffer.size)
        }
    }

    override fun getMatrix(): ByteArray = data.copyOf()
}
