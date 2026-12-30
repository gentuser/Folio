package io.github.gentuser.folio

import io.github.gentuser.folio.ui.screens.sanitizedPdfFileName
import org.junit.Assert.assertEquals
import org.junit.Test

class SavePdfNameTest {

    private val default = "folio-2026-12-30.pdf"

    @Test
    fun `keeps a valid name with extension`() {
        assertEquals("mio.pdf", sanitizedPdfFileName("mio.pdf", default))
    }

    @Test
    fun `adds extension when missing`() {
        assertEquals("mio.pdf", sanitizedPdfFileName("mio", default))
    }

    @Test
    fun `blank name falls back to default`() {
        assertEquals(default, sanitizedPdfFileName("   ", default))
        assertEquals(default, sanitizedPdfFileName("", default))
    }

    @Test
    fun `extension only falls back to default`() {
        assertEquals(default, sanitizedPdfFileName(".pdf", default))
        assertEquals(default, sanitizedPdfFileName(".PDF", default))
        assertEquals(default, sanitizedPdfFileName(" .pdf ", default))
    }

    @Test
    fun `trailing dots and spaces are trimmed`() {
        assertEquals("mio.pdf", sanitizedPdfFileName("mio. ", default))
        assertEquals(default, sanitizedPdfFileName("..", default))
    }

    @Test
    fun `single typed character over a preselected name stays valid`() {
        // Caso reale: primo carattere battuto su nome pre-selezionato.
        assertEquals("m.pdf", sanitizedPdfFileName("m.pdf", default))
    }
}
