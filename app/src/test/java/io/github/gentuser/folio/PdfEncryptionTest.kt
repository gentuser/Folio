package io.github.gentuser.folio

import io.github.gentuser.folio.domain.PdfEncryption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfEncryptionTest {

    @Test
    fun `rc4 matches RFC test vectors`() {
        assertEquals(
            "bbf316e8d940af0ad3",
            PdfEncryption.hexOf(PdfEncryption.rc4("Key".toByteArray(), "Plaintext".toByteArray()))
        )
        assertEquals(
            "1021bf0420",
            PdfEncryption.hexOf(PdfEncryption.rc4("Wiki".toByteArray(), "pedia".toByteArray()))
        )
    }

    @Test
    fun `rc4 is symmetric`() {
        val key = PdfEncryption.passwordKey("s3cr3t", ByteArray(32), ByteArray(16))
        val plain = byteArrayOf(1, 2, 3, 0xFF.toByte(), 42, 0)
        assertArrayEquals(plain, PdfEncryption.rc4(key, PdfEncryption.rc4(key, plain)))
    }

    @Test
    fun `padPassword fills 32 bytes and is deterministic`() {
        val padded = PdfEncryption.padPassword("abc")
        assertEquals(32, padded.size)
        assertArrayEquals(padded, PdfEncryption.padPassword("abc"))
        assertNotEquals(padded, PdfEncryption.padPassword("abd"))
        // Password oltre 32 byte: si usano solo i primi 32.
        assertEquals(
            "abcignored-beyond-32-bytes-paddi",
            PdfEncryption.padPassword("abc" + "ignored-beyond-32-bytes-padding-padding")
                .toString(Charsets.ISO_8859_1)
        )
    }

    @Test
    fun `deriveKeyData produces 16 byte key and 32 byte O and U`() {
        val data = PdfEncryption.deriveKeyData("password123")
        assertEquals(16, data.passwordKey.size)
        assertEquals(32, data.oValue.size)
        assertEquals(32, data.uValue.size)
        val again = PdfEncryption.deriveKeyData("password123")
        assertArrayEquals(data.passwordKey, again.passwordKey)
        assertArrayEquals(data.oValue, again.oValue)
        assertArrayEquals(data.uValue, again.uValue)
        assertNotEquals(data.passwordKey, PdfEncryption.deriveKeyData("password124").passwordKey)
    }

    @Test
    fun `objectKey differs by object and generation and stays 16 bytes`() {
        val key = PdfEncryption.passwordKey("pw", ByteArray(32), ByteArray(16))
        // /V 2 / 128 bit: chiave di oggetto da 16 byte (algoritmo 3.1).
        assertEquals(16, PdfEncryption.objectKey(key, 5).size)
        assertNotEquals(PdfEncryption.objectKey(key, 5), PdfEncryption.objectKey(key, 6))
        assertNotEquals(PdfEncryption.objectKey(key, 5, 0), PdfEncryption.objectKey(key, 5, 1))
        assertArrayEquals(PdfEncryption.objectKey(key, 5), PdfEncryption.objectKey(key, 5))
    }

    @Test
    fun `encrypted pdf has encrypt dict, id and no plaintext stream content`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val out = java.io.ByteArrayOutputStream()
        io.github.gentuser.folio.domain.PdfExporter.writeJpegPdf(
            out,
            listOf(
                io.github.gentuser.folio.domain.PdfExporter.JpegPage(
                    jpeg, 800, 1200, 595f, 842f,
                    ocrLines = listOf(
                        io.github.gentuser.folio.domain.OcrLine("FATTURA 12345", 0.1f, 0.2f, 0.5f, 0.3f)
                    )
                )
            ),
            password = "segreta"
        )
        val text = out.toByteArray().toString(Charsets.ISO_8859_1)
        assertTrue(text.contains("/Filter /Standard /V 2 /R 3"))
        assertTrue(text.contains("/Length 128"))
        assertTrue(text.contains("/Encrypt"))
        assertTrue(text.contains("/ID [<"))
        assertTrue("stream cifrato: testo OCR non in chiaro", !text.contains("FATTURA"))
        assertTrue("stream cifrato: operatori non in chiaro", !text.contains("1 1 1 rg"))
        // xref ancora valida con l'oggetto Encrypt.
        val xrefStart = text.indexOf("xref")
        val lines = text.substring(xrefStart).lines()
        val count = lines[1].split(" ")[1].toInt()
        for (i in 1 until count) {
            val offset = lines[2 + i].substring(0, 10).toInt()
            assertTrue("xref[$i]=$offset", Regex("^\\d+ 0 obj").containsMatchIn(text.substring(offset)))
        }
    }

    @Test
    fun `blank password produces unencrypted pdf`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val out = java.io.ByteArrayOutputStream()
        io.github.gentuser.folio.domain.PdfExporter.writeJpegPdf(
            out, listOf(io.github.gentuser.folio.domain.PdfExporter.JpegPage(jpeg, 100, 100, 595f, 842f)),
            password = "   "
        )
        val text = out.toByteArray().toString(Charsets.ISO_8859_1)
        assertTrue(!text.contains("/Encrypt"))
    }
}
