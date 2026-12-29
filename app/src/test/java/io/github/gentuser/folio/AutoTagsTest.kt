package io.github.gentuser.folio

import io.github.gentuser.folio.domain.AutoTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTagsTest {

    @Test
    fun `detects invoice and payslip in italian`() {
        assertEquals(listOf("Busta paga", "Fattura"), AutoTags.suggestTags("Busta paga mensile. Fattura n. 42"))
    }

    @Test
    fun `detects id documents case-insensitively`() {
        assertTrue(AutoTags.suggestTags("PATENTE DI GUIDA").contains("Patente"))
        assertTrue(AutoTags.suggestTags("Carta di identità repubbl.").contains("Documento ID"))
        assertTrue(AutoTags.suggestTags("PASSPORT No 123").contains("Passaporto"))
    }

    @Test
    fun `english keywords work too`() {
        assertEquals(listOf("Fattura", "Ricevuta"), AutoTags.suggestTags("INVOICE total, receipt attached"))
    }

    @Test
    fun `blank or unrelated text suggests nothing`() {
        assertTrue(AutoTags.suggestTags("").isEmpty())
        assertTrue(AutoTags.suggestTags("   ").isEmpty())
        assertTrue(AutoTags.suggestTags("Il gatto dorme sul divano").isEmpty())
    }

    @Test
    fun `no duplicate tags`() {
        assertEquals(listOf("Fattura"), AutoTags.suggestTags("fattura FATTURA invoice"))
    }
}
