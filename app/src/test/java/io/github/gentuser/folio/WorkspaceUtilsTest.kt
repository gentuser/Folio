package io.github.gentuser.folio

import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.data.model.WorkspaceUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceUtilsTest {

    @Test
    fun `parseTags trims, drops blanks and dedupes case-insensitively`() {
        assertEquals(listOf("fiscale", "lavoro"), WorkspaceUtils.parseTags(" fiscale , Fiscale, lavoro, "))
        assertEquals(emptyList<String>(), WorkspaceUtils.parseTags(" , "))
    }

    @Test
    fun `joinTags and mergeTags`() {
        assertEquals("Fiscale, Lavoro", WorkspaceUtils.joinTags(listOf(" Fiscale ", "Lavoro", "fiscale")))
        assertEquals(listOf("A", "B", "C"), WorkspaceUtils.mergeTags(listOf("A", "B"), listOf("b", "C")))
    }

    @Test
    fun `normalize and sanitize workspace names`() {
        assertEquals("Generale", WorkspaceUtils.normalizeWorkspace("  "))
        assertEquals("Generale", WorkspaceUtils.sanitizeWorkspaceDir("///"))
        assertEquals("Ricevute 2024", WorkspaceUtils.sanitizeWorkspaceDir("Ricevute 2024"))
    }

    @Test
    fun `allWorkspaces keeps defaults first then alphabetical extras`() {
        assertEquals(
            listOf("Generale", "Ricevute", "Contratti", "Note", "Fiscale", "Zeta"),
            WorkspaceUtils.allWorkspaces(listOf("Zeta", "Generale", "Fiscale"))
        )
    }

    @Test
    fun `PdfQuality labels are five Italian levels in ascending order`() {
        assertEquals(
            listOf("Bassa", "Medio-bassa", "Media", "Medio-alta", "Alta"),
            PdfQuality.values().map { it.label }
        )
        assertTrue(PdfQuality.LOW.jpegQuality < PdfQuality.MEDIUM_LOW.jpegQuality)
        assertTrue(PdfQuality.MEDIUM_LOW.jpegQuality < PdfQuality.MEDIUM.jpegQuality)
        assertTrue(PdfQuality.MEDIUM.jpegQuality < PdfQuality.MEDIUM_HIGH.jpegQuality)
        assertTrue(PdfQuality.MEDIUM_HIGH.jpegQuality < PdfQuality.HIGH.jpegQuality)
    }
}
