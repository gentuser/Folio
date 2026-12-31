package io.github.gentuser.folio

import io.github.gentuser.folio.domain.SmartFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class SmartFileNameTest {
    private val date = LocalDate.of(2026, 12, 31)

    @Test
    fun `italian receipt becomes Ricevute with scan date`() {
        assertEquals(
            "Ricevute_2026-12-31.pdf",
            SmartFileName.suggest("Ricevuta per acquisto presso Bar Centrale", date, "it")
        )
    }

    @Test
    fun `english invoice becomes Invoices`() {
        assertEquals(
            "Invoices_2026-12-31.pdf",
            SmartFileName.suggest("INVOICE #1234 total due", date, "en-US")
        )
    }

    @Test
    fun `contract in italian and english`() {
        assertEquals("Contratti_2026-12-31.pdf", SmartFileName.suggest("Contratto di lavoro", date, "it"))
        assertEquals("Contracts_2026-12-31.pdf", SmartFileName.suggest("Employment contract", date, "en"))
    }

    @Test
    fun `blank or unknown ocr falls back to folio date`() {
        assertEquals("folio_2026-12-31.pdf", SmartFileName.suggest("", date, "it"))
        assertEquals("folio_2026-12-31.pdf", SmartFileName.suggest("   ", date, "en"))
        assertEquals("folio_2026-12-31.pdf", SmartFileName.suggest("Hello world, no keywords", date, "it"))
    }

    @Test
    fun `first matching category wins in table order`() {
        // Receipt appears before invoice in the table.
        assertEquals(SmartFileName.Category.RECEIPT, SmartFileName.detectCategory("receipt invoice"))
        assertNull(SmartFileName.detectCategory(""))
    }

    @Test
    fun `other locales and unknown locale fallbacks`() {
        assertEquals("Factures_2026-12-31.pdf", SmartFileName.suggest("Facture n 42", date, "fr"))
        // No French keyword for "fattura" category? "fattura" is IT/EN keyword set:
        assertEquals("Fatture_2026-12-31.pdf", SmartFileName.suggest("Fattura emessa", date, "it"))
        assertEquals("Invoices_2026-12-31.pdf", SmartFileName.suggest("Fattura emessa", date, "xx"))
    }

    @Test
    fun `payslip and passport`() {
        assertEquals("BustePaga_2026-12-31.pdf", SmartFileName.suggest("Busta paga dicembre", date, "it"))
        assertEquals("Passports_2026-12-31.pdf", SmartFileName.suggest("PASSPORT Republic", date, "en"))
    }
}
