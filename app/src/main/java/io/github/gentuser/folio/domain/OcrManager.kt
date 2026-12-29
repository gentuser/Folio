package io.github.gentuser.folio.domain

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR offline con Google ML Kit Text Recognition (modelli on-device,
 * Latin + Devanagari): nessun dato lascia il dispositivo e non serve
 * rete. Ogni errore (modello non pronto, immagine illeggibile) viene
 * trasformato in un risultato vuoto, mai in un'eccezione verso la UI
 * o verso l'export PDF.
 */
object OcrManager {

    /**
     * Riconosce il testo nella [bitmap] (gia' orientata EXIF dal
     * chiamante). Le coordinate delle righe sono normalizzate alla
     * dimensione della bitmap passata.
     */
    suspend fun recognizeBitmap(bitmap: Bitmap): OcrResult = withContext(Dispatchers.Default) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = suspendCancellableCoroutine<Text> { continuation ->
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { continuation.resume(it) }
                    .addOnFailureListener { continuation.resumeWithException(it) }
            }
            OcrResult(result.textBlocks.flatMap { block ->
                block.lines.map { line ->
                    val box = line.boundingBox
                    if (box == null) {
                        OcrLine(line.text, 0f, 0f, 1f, 0.1f)
                    } else {
                        OcrLine(
                            text = line.text,
                            left = (box.left.toFloat() / bitmap.width).coerceIn(0f, 1f),
                            top = (box.top.toFloat() / bitmap.height).coerceIn(0f, 1f),
                            right = (box.right.toFloat() / bitmap.width).coerceIn(0f, 1f),
                            bottom = (box.bottom.toFloat() / bitmap.height).coerceIn(0f, 1f)
                        )
                    }
                }
            }.sanitizedOcrLines())
        } catch (e: Exception) {
            OcrResult(emptyList())
        } finally {
            runCatching { recognizer.close() }
        }
    }

    /**
     * Decodifica il file (EXIF-aware, lato lungo entro [maxDimension])
     * e vi applica l'OCR. Usato per la copia negli appunti e per
     * l'indicizzazione per ricerca; l'export PDF invece riconosce
     * sulla bitmap gia' compressa in JPEG, per allineare il livello
     * di testo esattamente all'immagine incorporata.
     */
    suspend fun recognizeFile(file: File, maxDimension: Int = 2000): OcrResult =
        withContext(Dispatchers.IO) {
            val bitmap = ImageProcessor.decodeSampledBitmapFromFile(file, maxDimension) ?: return@withContext OcrResult(emptyList())
            try {
                recognizeBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }
}
