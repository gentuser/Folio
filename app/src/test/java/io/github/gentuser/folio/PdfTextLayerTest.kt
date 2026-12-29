package io.github.gentuser.folio

import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.domain.OcrLine
import io.github.gentuser.folio.domain.PdfExporter
import io.github.gentuser.folio.domain.PdfTextLayer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextLayerTest {

    private val line = OcrLine("Ciao (mondo)", left = 0.1f, top = 0.2f, right = 0.5f, bottom = 0.3f)

    @Test
    fun `buildContent emits invisible text (Tr 3) mapped from image to PDF coords`() {
        // Immagine disegnata a (50, 100), 400x200 pt: riga top 0.2 bottom 0.3
        // -> y baseline = 100 + (1-0.3)*200 = 240, x = 50 + 0.1*400 = 90.
        val content = PdfTextLayer.buildContent(
            lines = listOf(line),
            imageDrawX = 50f, imageDrawY = 100f, imageDrawW = 400f, imageDrawH = 200f
        ).toString(Charsets.ISO_8859_1)
        assertTrue("invisible rendering mode", content.contains("BT 3 Tr /F1"))
        assertTrue("escaped literal", content.contains("(Ciao \\(mondo\\)) Tj ET"))
        assertTrue("x/y mapped", content.contains("1 0 0 1 90.00 240.00 Tm"))
        assertTrue("font size from box height", content.contains("16.00 Tf")) // 0.1*200*0.8
    }

    @Test
    fun `buildContent returns empty for no usable lines`() {
        assertArrayEquals(ByteArray(0), PdfTextLayer.buildContent(emptyList(), 0f, 0f, 100f, 100f))
        assertArrayEquals(
            ByteArray(0),
            PdfTextLayer.buildContent(
                listOf(OcrLine("  ", 0f, 0f, 1f, 1f), OcrLine("x", 0.5f, 0.5f, 0.5f, 0.6f)),
                0f, 0f, 100f, 100f
            )
        )
    }

    @Test
    fun `encodePdfLiteral escapes backslash and keeps latin1 bytes`() {
        val bytes = PdfTextLayer.encodePdfLiteral("a\\b é")
        assertArrayEquals(byteArrayOf('a'.code.toByte(), '\\'.code.toByte(), '\\'.code.toByte(), 'b'.code.toByte(), ' '.code.toByte(), 0xE9.toByte()), bytes)
    }

    @Test
    fun `winAnsiByte maps euro and smart quotes, unknown becomes question mark`() {
        assertEquals(0x80, PdfTextLayer.winAnsiByte('\u20AC'))
        assertEquals(0x92, PdfTextLayer.winAnsiByte('\u2019'))
        assertEquals('?'.code, PdfTextLayer.winAnsiByte('\uD83D'))
        assertEquals('A'.code, PdfTextLayer.winAnsiByte('A'))
    }

    @Test
    fun `writeJpegPdf with OCR lines adds font resource and invisible text layer`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val out = java.io.ByteArrayOutputStream()
        PdfExporter.writeJpegPdf(
            out,
            listOf(PdfExporter.JpegPage(jpeg, 800, 1200, 595f, 842f, ocrLines = listOf(line)))
        )
        val text = out.toByteArray().toString(Charsets.ISO_8859_1)
        assertTrue(text.contains("/Type /Font /Subtype /Type1 /BaseFont /Helvetica"))
        assertTrue(text.contains("/Font << /F1 3 0 R >>"))
        assertTrue(text.contains("3 Tr"))
        assertTrue(text.contains("Ciao"))
        // xref ancora valida dopo l'aggiunta dell'oggetto font.
        val xrefStart = text.indexOf("xref")
        val lines = text.substring(xrefStart).lines()
        val count = lines[1].split(" ")[1].toInt()
        for (i in 1 until count) {
            val offset = lines[2 + i].substring(0, 10).toInt()
            assertTrue("xref[$i]=$offset", Regex("^\\d+ 0 obj").containsMatchIn(text.substring(offset)))
        }
    }

    @Test
    fun `writeJpegPdf without OCR lines has no text layer`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val out = java.io.ByteArrayOutputStream()
        PdfExporter.writeJpegPdf(out, listOf(PdfExporter.JpegPage(jpeg, 100, 100, 595f, 842f)))
        val text = out.toByteArray().toString(Charsets.ISO_8859_1)
        assertFalse(text.contains(" Tj "))
        assertFalse(text.contains("/Font <<"))
    }

    @Test
    fun `quality and format helpers unchanged after OCR integration`() {
        assertEquals(5, PdfQuality.values().size)
        val size = PdfExporter.pageSizePoints(PageFormat.A4_PORTRAIT, DocumentOrientation.PORTRAIT, 0.707f)
        assertEquals(595f, size.width, 0.01f)
        assertEquals(842f, size.height, 0.01f)
    }
}
