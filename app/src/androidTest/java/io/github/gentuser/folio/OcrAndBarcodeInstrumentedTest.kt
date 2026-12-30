package io.github.gentuser.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import io.github.gentuser.folio.domain.BarcodeManager
import io.github.gentuser.folio.domain.OcrManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Test on-device (adb): ZXing su immagine generata e OCR Tesseract
 * su testo renderizzato. Richiede i modelli `*.traineddata` in
 * `filesDir/tessdata/` (spinti via `adb`): senza modelli l'OCR
 * restituisce vuoto per design e il test fallisce con `plainText` vuoto.
 */
@RunWith(AndroidJUnit4::class)
class OcrAndBarcodeInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun qrBitmap(contents: String, moduleSize: Int = 8, quietZone: Int = 32): Bitmap {
        val matrix = MultiFormatWriter().encode(contents, BarcodeFormat.QR_CODE, 25, 25)
        val size = matrix.width * moduleSize + quietZone * 2
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLACK }
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) {
                    canvas.drawRect(
                        (quietZone + x * moduleSize).toFloat(),
                        (quietZone + y * moduleSize).toFloat(),
                        (quietZone + (x + 1) * moduleSize).toFloat(),
                        (quietZone + (y + 1) * moduleSize).toFloat(),
                        paint
                    )
                }
            }
        }
        return bitmap
    }

    private fun writePng(bitmap: Bitmap, name: String): File {
        val file = File(context.cacheDir, name)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    private fun textBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(1600, 400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 120f
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText("FATTURA 12345", 100f, 180f, paint)
        canvas.drawText("Totale: 42,00 EUR", 100f, 340f, paint)
        return bitmap
    }

    @Test
    fun detectFromUri_reads_generated_qr_code() {
        val contents = "https://example.com/ocr-test"
        val bitmap = qrBitmap(contents)
        val uri = Uri.fromFile(writePng(bitmap, "test-qr.png"))
        val hits = runBlocking { BarcodeManager.detectFromUri(context, uri) }
        assertEquals(1, hits.size)
        assertEquals(contents, hits.single().rawValue)
        assertEquals("QR Code", hits.single().formatName)
    }

    @Test
    fun recognizeBitmap_reads_rendered_text() {
        setAppLanguage("en")
        try {
            val result = runBlocking { OcrManager.recognizeBitmap(textBitmap()) }
            assertTrue(
                "OCR vuoto (modelli tessdata mancanti?): plainText='${result.plainText}'",
                result.plainText.contains("12345")
            )
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.uppercase().contains("FATTURA")
            )
        } finally {
            setAppLanguage("")
        }
    }

    @Test
    fun recognizeFile_reads_rendered_text() {
        setAppLanguage("en")
        try {
            val result = runBlocking {
                OcrManager.recognizeFile(writePng(textBitmap(), "test-text.png"))
            }
            assertTrue(
                "OCR vuoto (modelli tessdata mancanti?): plainText='${result.plainText}'",
                result.plainText.contains("12345")
            )
        } finally {
            setAppLanguage("")
        }
    }

    private fun setAppLanguage(tag: String) {
        context.getSharedPreferences(
            FolioApplication.PREFS_NAME, Context.MODE_PRIVATE
        ).edit().putString(FolioApplication.PREF_LANGUAGE, tag).commit()
    }
}
