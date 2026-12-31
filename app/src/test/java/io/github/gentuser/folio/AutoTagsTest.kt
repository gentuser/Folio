package io.github.gentuser.folio

import io.github.gentuser.folio.domain.AutoTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTagsTest {

    @Test
    fun `detects invoice and payslip in italian`() {
        assertEquals(
            listOf("Busta paga", "Fattura"),
            AutoTags.suggestTags("Busta paga mensile. Fattura n. 42", "it")
        )
    }

    @Test
    fun `detects id documents case-insensitively`() {
        assertTrue(AutoTags.suggestTags("PATENTE DI GUIDA", "it").contains("Patente"))
        assertTrue(AutoTags.suggestTags("Carta di identità repubbl.", "it").contains("Documento ID"))
        assertTrue(AutoTags.suggestTags("PASSPORT No 123", "it").contains("Passaporto"))
    }

    @Test
    fun `english keywords produce english tags`() {
        assertEquals(
            listOf("Invoice", "Receipt"),
            AutoTags.suggestTags("INVOICE total, receipt attached", "en")
        )
    }

    @Test
    fun `french keywords produce french tags`() {
        assertEquals(
            listOf("Facture"),
            AutoTags.suggestTags("Facture n. 7", "fr-FR")
        )
    }

    @Test
    fun `blank or unrelated text suggests nothing`() {
        assertTrue(AutoTags.suggestTags("").isEmpty())
        assertTrue(AutoTags.suggestTags("   ").isEmpty())
        assertTrue(AutoTags.suggestTags("Il gatto dorme sul divano", "it").isEmpty())
    }

    @Test
    fun `no duplicate tags`() {
        assertEquals(listOf("Fattura"), AutoTags.suggestTags("fattura FATTURA invoice", "it"))
    }
}
