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
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Test on-device (adb): ZXing su immagine generata e OCR Tesseract
 * su testo renderizzato. I modelli `tessdata_fast` sono inclusi in
 * `assets/tessdata/` ed estratti in `filesDir/tessdata/` al primo
 * uso: senza modelli l'OCR restituisce vuoto e i test OCR falliscono
 * con `plainText` vuoto.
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

    /** Rende [lines] su fondo bianco con il [Paint] dato. */
    private fun renderText(
        lines: List<String>,
        textSize: Float,
        color: Int = Color.BLACK,
        bold: Boolean = true,
        lineHeight: Float? = null
    ): Bitmap {
        val width = 2000
        val height = (lines.size * (lineHeight ?: textSize * 1.6f) + textSize * 2).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        var y = textSize * 1.6f
        for (line in lines) {
            canvas.drawText(line, 100f, y, paint)
            y += lineHeight ?: textSize * 1.6f
        }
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

    // --- OCR: casi di leggibilità crescente/diminuente -----------------

    /** 1. Testo grande e ben contrastato (il caso facile). */
    @Test
    fun recognizeBitmap_reads_rendered_text() {
        setAppLanguage("en")
        try {
            val result = runBlocking {
                OcrManager.recognizeBitmap(
                    renderText(listOf("FATTURA 12345", "Totale: 42,00 EUR"), textSize = 120f)
                )
            }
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

    /** 2. Da file, italiano: intestazione + importo. */
    @Test
    fun recognizeFile_reads_rendered_text() {
        setAppLanguage("it")
        try {
            val result = runBlocking {
                OcrManager.recognizeFile(
                    writePng(
                        renderText(
                            listOf("SCRITTURA PRIVATA", "Importo: 356.762,00 EUR"),
                            textSize = 100f
                        ),
                        "test-text.png"
                    )
                )
            }
            assertTrue(
                "OCR vuoto (modelli tessdata mancanti?): plainText='${result.plainText}'",
                result.plainText.contains("356.762")
            )
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.uppercase().contains("SCRITTURA")
            )
        } finally {
            setAppLanguage("")
        }
    }

    /** 3. Testo piccolo (48 px su 2000 px di larghezza). */
    @Test
    fun recognizeBitmap_reads_small_text() {
        setAppLanguage("en")
        try {
            val result = runBlocking {
                OcrManager.recognizeBitmap(
                    renderText(listOf("Room 42 - Floor 3"), textSize = 48f, bold = false)
                )
            }
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.contains("42")
            )
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.uppercase().contains("ROOM")
            )
        } finally {
            setAppLanguage("")
        }
    }

    /** 4. Inglese, maiuscolo e cifre miste. */
    @Test
    fun recognizeBitmap_reads_english_mixed_case() {
        setAppLanguage("en")
        try {
            val result = runBlocking {
                OcrManager.recognizeBitmap(
                    renderText(
                        listOf("INVOICE No. 2026-084", "Amount due: USD 1,250.00"),
                        textSize = 90f
                    )
                )
            }
            assertTrue("plainText='${result.plainText}'", result.plainText.contains("2026-084"))
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.uppercase().contains("INVOICE")
            )
        } finally {
            setAppLanguage("")
        }
    }

    /** 5. Basso contrasto: grigio medio su bianco (piu' difficile). */
    @Test
    fun recognizeBitmap_reads_low_contrast_text() {
        setAppLanguage("en")
        try {
            val result = runBlocking {
                OcrManager.recognizeBitmap(
                    renderText(
                        listOf("RECEIPT 98765"),
                        textSize = 110f,
                        color = Color.rgb(110, 110, 110)
                    )
                )
            }
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.contains("98765")
            )
        } finally {
            setAppLanguage("")
        }
    }

    /** 6. Paragrafo multi-riga in italiano, corpo normale. */
    @Test
    fun recognizeBitmap_reads_italian_paragraph() {
        setAppLanguage("it")
        try {
            val result = runBlocking {
                OcrManager.recognizeBitmap(
                    renderText(
                        listOf(
                            "In data 1 marzo 2020 e' iniziato il piano",
                            "di ammortamento relativo al mutuo ipotecario",
                            "numero 44663331 stipulato con la banca."
                        ),
                        textSize = 72f,
                        bold = false
                    )
                )
            }
            assertTrue("plainText='${result.plainText}'", result.plainText.contains("44663331"))
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.lowercase().contains("ammortamento")
            )
        } finally {
            setAppLanguage("")
        }
    }

    /** 7. Francese: verifica che la lingua preferita selezioni il modello giusto. */
    @Test
    fun recognizeBitmap_reads_french_text() {
        setAppLanguage("fr")
        try {
            val result = runBlocking {
                OcrManager.recognizeBitmap(
                    renderText(listOf("FACTURE 777", "Montant total: 88,50 EUR"), textSize = 110f)
                )
            }
            assertTrue("plainText='${result.plainText}'", result.plainText.contains("777"))
            assertTrue(
                "plainText='${result.plainText}'",
                result.plainText.uppercase().contains("FACTURE")
            )
        } finally {
            setAppLanguage("")
        }
    }

    /**
     * 8. La pagina reale salvata dall'utente (scansione foto):
     * se `workspaces/generale/1/page_0.jpg` non esiste il test viene
     * saltato, altrimenti deve riconoscere il numero di mutuo e il
     * nome della via della scrittura privata.
     */
    @Test
    fun recognizeFile_reads_saved_scanned_page() {
        val page = File(context.filesDir, "workspaces/generale/1/page_0.jpg")
        assumeTrue("pagina scansita non presente sul dispositivo", page.isFile)
        setAppLanguage("it")
        try {
            val result = runBlocking { OcrManager.recognizeFile(page) }
            assertTrue(
                "OCR vuoto sulla pagina salvata: plainText='${result.plainText}'",
                result.plainText.isNotBlank()
            )
            assertTrue(
                "plainText='${result.plainText.take(400)}'",
                result.plainText.contains("44663331")
            )
            assertTrue(
                "plainText='${result.plainText.take(400)}'",
                result.plainText.contains("Aniello")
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
