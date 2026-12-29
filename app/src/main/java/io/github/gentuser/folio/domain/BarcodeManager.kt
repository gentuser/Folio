package io.github.gentuser.folio.domain

import android.content.Context
import android.media.Image
import android.net.Uri
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
 * Rilevamento barcode/QR con ML Kit Barcode Scanning (on-device).
 * Ogni errore diventa lista vuota, mai eccezione verso la UI.
 */
object BarcodeManager {

    private suspend fun process(image: InputImage): List<BarcodeHit> {
        val scanner = BarcodeScanning.getClient()
        return try {
            suspendCancellableCoroutine { continuation ->
                scanner.process(image)
                    .addOnSuccessListener { barcodes ->
                        continuation.resume(
                            barcodes.mapNotNull { barcode ->
                                barcode.rawValue?.takeIf { it.isNotBlank() }?.let {
                                    BarcodeHit(it, formatName(barcode.format))
                                }
                            }
                        )
                    }
                    .addOnFailureListener { continuation.resumeWithException(it) }
            }
        } catch (e: Exception) {
            emptyList()
        } finally {
            runCatching { scanner.close() }
        }
    }

    /**
     * Da frame CameraX: l'[Image] va chiusa dal chiamante SOLO dopo il
     * ritorno (ML Kit legge l'Image in differita: chiuderla prima
     * causa `IllegalStateException: Image is already closed`).
     * Se l'Image e' gia' chiusa o non valida, lista vuota, mai crash.
     */
    suspend fun detectFromFrame(image: Image, rotationDegrees: Int): List<BarcodeHit> =
        withContext(Dispatchers.Default) {
            val input = runCatching {
                InputImage.fromMediaImage(image, rotationDegrees)
            }.getOrNull() ?: return@withContext emptyList()
            process(input)
        }

    /** Da immagine della Galleria (Uri di PickVisualMedia). */
    suspend fun detectFromUri(context: Context, uri: Uri): List<BarcodeHit> =
        withContext(Dispatchers.Default) {
            process(InputImage.fromFilePath(context, uri))
        }

    private fun formatName(format: Int): String = when (format) {
        Barcode.FORMAT_QR_CODE -> "QR Code"
        Barcode.FORMAT_CODE_128 -> "Code 128"
        Barcode.FORMAT_CODE_39 -> "Code 39"
        Barcode.FORMAT_CODE_93 -> "Code 93"
        Barcode.FORMAT_CODABAR -> "Codabar"
        Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
        Barcode.FORMAT_EAN_13 -> "EAN-13"
        Barcode.FORMAT_EAN_8 -> "EAN-8"
        Barcode.FORMAT_ITF -> "ITF"
        Barcode.FORMAT_UPC_A -> "UPC-A"
        Barcode.FORMAT_UPC_E -> "UPC-E"
        Barcode.FORMAT_PDF417 -> "PDF417"
        Barcode.FORMAT_AZTEC -> "Aztec"
        else -> "Barcode"
    }
}
