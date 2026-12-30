package io.github.gentuser.folio

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import io.github.gentuser.folio.domain.BarcodeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Decodifica ZXing su JVM: i codici sono generati con
 * [MultiFormatWriter] (pura Java) e passati come array di luminanza,
 * senza Android. [BarcodeManager.decodeLuminanceArray] non tocca
 * Android, quindi il test copre davvero il percorso di decodifica.
 */
class BarcodeManagerTest {

    private fun luminanceOf(matrix: BitMatrix): ByteArray {
        val data = ByteArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                data[y * matrix.width + x] = if (matrix.get(x, y)) 0 else 255.toByte()
            }
        }
        return data
    }

    private fun encode(
        contents: String,
        format: BarcodeFormat,
        width: Int,
        height: Int
    ): Triple<ByteArray, Int, Int> {
        val matrix = MultiFormatWriter().encode(contents, format, width, height)
        return Triple(luminanceOf(matrix), matrix.width, matrix.height)
    }

    @Test
    fun `decodes a QR code`() {
        val (data, width, height) = encode(
            "https://example.com/doc", BarcodeFormat.QR_CODE, 240, 240
        )
        val hits = BarcodeManager.decodeLuminanceArray(data, width, height)
        assertEquals(1, hits.size)
        assertEquals("https://example.com/doc", hits.single().rawValue)
        assertEquals("QR Code", hits.single().formatName)
    }

    @Test
    fun `decodes Code 128 and EAN-13`() {
        val (code128, w128, h128) = encode(
            "FATTURA-12345", BarcodeFormat.CODE_128, 320, 120
        )
        assertEquals(
            "FATTURA-12345",
            BarcodeManager.decodeLuminanceArray(code128, w128, h128).single().rawValue
        )
        assertEquals("Code 128", BarcodeManager.decodeLuminanceArray(code128, w128, h128).single().formatName)

        val (ean, wEan, hEan) = encode(
            "5901234123457", BarcodeFormat.EAN_13, 320, 120
        )
        val hits = BarcodeManager.decodeLuminanceArray(ean, wEan, hEan)
        assertEquals("5901234123457", hits.single().rawValue)
        assertEquals("EAN-13", hits.single().formatName)
    }

    @Test
    fun `decodes a QR stored rotated 90 degrees clockwise`() {
        val (data, width, height) = encode("https://example.com/rot", BarcodeFormat.QR_CODE, 200, 200)
        // Ruota l'input di 90 gradi orari: (x, y) -> (height - 1 - y, x).
        val rotated = ByteArray(data.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                rotated[x * height + (height - 1 - y)] = data[y * width + x]
            }
        }
        // Una rotazione oraria di 270 gradi riporta l'input in piedi.
        val hits = BarcodeManager.decodeLuminanceArray(rotated, height, width, 270)
        assertEquals("https://example.com/rot", hits.single().rawValue)
    }

    @Test
    fun `blank and all-black luminance decode to empty list`() {
        assertTrue(
            BarcodeManager.decodeLuminanceArray(ByteArray(100 * 100) { 255.toByte() }, 100, 100)
                .isEmpty()
        )
        assertTrue(
            BarcodeManager.decodeLuminanceArray(ByteArray(100 * 100), 100, 100).isEmpty()
        )
        assertTrue(BarcodeManager.decodeLuminanceArray(ByteArray(0), 0, 0).isEmpty())
    }

    @Test
    fun `format names match the previous labels`() {
        assertEquals("QR Code", BarcodeManager.formatName(BarcodeFormat.QR_CODE))
        assertEquals("Code 128", BarcodeManager.formatName(BarcodeFormat.CODE_128))
        assertEquals("EAN-13", BarcodeManager.formatName(BarcodeFormat.EAN_13))
        assertEquals("PDF417", BarcodeManager.formatName(BarcodeFormat.PDF_417))
        assertEquals("Aztec", BarcodeManager.formatName(BarcodeFormat.AZTEC))
    }
}
