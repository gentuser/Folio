package io.github.gentuser.folio

import io.github.gentuser.folio.domain.OcrManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Parti pure di OcrManager (mapping lingua, fallback, file assente):
 * nessuna dipendenza dalla libreria nativa Tesseract, quindi
 * eseguibili su JVM come gli altri test unitari.
 */
class OcrManagerTest {

    @Test
    fun `language tags map to tessdata codes`() {
        assertEquals("ita", OcrManager.tessdataCodeForTag("it"))
        assertEquals("ita", OcrManager.tessdataCodeForTag("it-IT"))
        assertEquals("ita", OcrManager.tessdataCodeForTag("ita"))
        assertEquals("eng", OcrManager.tessdataCodeForTag("en"))
        assertEquals("fra", OcrManager.tessdataCodeForTag("fr"))
        assertEquals("spa", OcrManager.tessdataCodeForTag("es-ES"))
        assertEquals("por", OcrManager.tessdataCodeForTag("pt-BR"))
        assertEquals("deu", OcrManager.tessdataCodeForTag("de"))
    }

    @Test
    fun `unknown or blank language falls back to eng`() {
        assertEquals("eng", OcrManager.tessdataCodeForTag(""))
        assertEquals("eng", OcrManager.tessdataCodeForTag(null))
        assertEquals("eng", OcrManager.tessdataCodeForTag("xx"))
    }

    @Test
    fun `resolveLanguage prefers requested then eng then any available`() {
        assertEquals("ita", OcrManager.resolveLanguage(setOf("ita", "eng"), "ita"))
        assertEquals("eng", OcrManager.resolveLanguage(setOf("ita", "eng"), "fra"))
        assertEquals("por", OcrManager.resolveLanguage(setOf("por"), "ita"))
        // Nessun modello: non crasha, l'init fallira' con log e risultato vuoto.
        assertEquals("ita", OcrManager.resolveLanguage(emptySet(), "ita"))
    }

    @Test
    fun `recognizeFile on a missing file returns an empty result without exception`() {
        val result = runBlocking {
            OcrManager.recognizeFile(File("/definitely/not/a/real/file.jpg"))
        }
        assertTrue(result.isEmpty)
        assertEquals("", result.plainText)
        assertTrue(result.lines.isEmpty())
    }
}
