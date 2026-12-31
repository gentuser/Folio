package io.github.gentuser.folio

import io.github.gentuser.folio.domain.OcrFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrFieldsTest {

    @Test
    fun extractsDateAmountIbanAndFiscalCode() {
        val text = """
            Ricevuta n. 42
            Data: 31/12/2026
            Totale: € 1.234,56
            Importo: 12,50 EUR
            IBAN IT60 X054 2811 1010 0000 0123 456
            Codice fiscale RSSMRA85T10A456V
        """.trimIndent()
        val fields = OcrFields.extract(text)
        assertTrue(fields.any { it.category == OcrFields.Category.DATE && it.copyValue == "31/12/2026" })
        assertTrue(fields.any { it.category == OcrFields.Category.AMOUNT && it.isLikelyTotal && it.copyValue.contains("1.234,56") })
        assertTrue(fields.any { it.category == OcrFields.Category.AMOUNT && it.copyValue.contains("12,50") })
        val iban = fields.first { it.category == OcrFields.Category.IBAN }
        assertEquals("IT60X0542811101000000123456", iban.copyValue)
        assertTrue(fields.any { it.category == OcrFields.Category.FISCAL_CODE && it.copyValue == "RSSMRA85T10A456V" })
    }

    @Test
    fun rejectsInvalidIbanAndFiscalCode() {
        val text = "IBAN IT61 X054 2811 1010 0000 0123 456\nCF RSSMRA85T10A456X"
        assertTrue(OcrFields.extract(text).isEmpty())
    }

    @Test
    fun parsesIsoAndMonthNameDates() {
        val fields = OcrFields.extract("2026-12-31 e 31 dicembre 2026")
        assertEquals(2, fields.count { it.category == OcrFields.Category.DATE })
    }

    @Test
    fun rejectsInvalidNumericDate() {
        assertTrue(OcrFields.extract("32/13/2026").isEmpty())
    }

    @Test
    fun shortDisplayTruncatesLongValues() {
        val iban = OcrFields.extract("IT60 X054 2811 1010 0000 0123 456").single()
        assertEquals("IT60 … 3456", OcrFields.shortDisplay(iban))
        val cf = OcrFields.extract("RSSMRA85T10A456V").single()
        assertEquals("RSSM … 456V", OcrFields.shortDisplay(cf))
    }

    @Test
    fun blankTextYieldsNoFields() {
        assertTrue(OcrFields.extract("").isEmpty())
        assertTrue(OcrFields.extract("   \n").isEmpty())
    }

    @Test
    fun dedupesRepeatedValues() {
        val fields = OcrFields.extract("31/12/2026\n31/12/2026")
        assertEquals(1, fields.size)
    }

    @Test
    fun extractsFiscalCodeWithSpacesHyphensAndLowercase() {
        assertEquals(
            "RSSMRA85T10A456V",
            OcrFields.extract("Codice fiscale: RSSM RA85 T10A 456V").single().copyValue
        )
        assertEquals(
            "RSSMRA85T10A456V",
            OcrFields.extract("rssmra-85t10-a456-v").single().copyValue
        )
    }

    @Test
    fun extractsFiscalCodeWithOmocodia() {
        // Giorno 10 -> 1A e progressivo 456 -> 45L: il carattere di
        // controllo resta quello calcolato sulle cifre originali.
        assertEquals(
            "RSSMRA85T1AA456V",
            OcrFields.extract("RSSMRA85T1AA456V").single().copyValue
        )
        assertEquals(
            "RSSMRA85T10A45LV",
            OcrFields.extract("RSSMRA85T10A45LV").single().copyValue
        )
    }

    @Test
    fun extractsFiscalCodeWithOcrConfusions() {
        // S per 5 nell'anno, G per 6 nel progressivo, 0 per O nel
        // carattere di controllo: accettati solo se la correzione
        // posizionale rende il codice valido.
        assertEquals(
            "RSSMRA85T10A456V",
            OcrFields.extract("RSSMRA8ST10A456V").single().copyValue
        )
        assertEquals(
            "RSSMRA85T10A456V",
            OcrFields.extract("RSSMRA85T10A45GV").single().copyValue
        )
        assertEquals(
            "RSSMRA85T10A019O",
            OcrFields.extract("RSSMRA85T10A0190").single().copyValue
        )
    }

    @Test
    fun rejectsSpacedOrConfusedFiscalCodeWithWrongCheckChar() {
        assertTrue(OcrFields.extract("RSSM RA85 T10A 456X").isEmpty())
        assertTrue(OcrFields.extract("RSSMRA8ST10A456X").isEmpty())
        assertTrue(OcrFields.extract("ABCDEFGHIJKLMNOP").isEmpty())
        assertFalse(OcrFields.isValidFiscalCode("RSSMRA85T10A456X"))
        assertTrue(OcrFields.isValidFiscalCode("RSSMRA85T1AA456V"))
    }

    @Test
    fun extractsRealOcrFiscalCodesWithWrongCheckCharWhenLabelPresent() {
        // Testo OCR reale del primo documento scansionato: nome, data
        // e comune (F839 = Napoli) corretti, ma Tesseract ha letto
        // male il carattere di controllo in entrambi i codici.
        val text = """
            Sig. Carlo Francesco Romano, nato a Napoli (NA) il 12 Agosto 1983,
            codice fiscale RMNCLF83M1 2F839P;
            e Sig. Giovanni Marco Romano, nato a Napoli (NA) il 27 Settembre 1985,
            codice fiscale RMNGNN85P27F839R ;
        """.trimIndent()
        val codes = OcrFields.extract(text)
            .filter { it.category == OcrFields.Category.FISCAL_CODE }
            .map { it.copyValue }
        assertEquals(listOf("RMNCLF83M12F839P", "RMNGNN85P27F839R"), codes)
    }

    @Test
    fun rejectsStructureValidCodeWithWrongCheckCharWithoutLabel() {
        assertTrue(
            OcrFields.extract("RMNGNN85P27F839R").none {
                it.category == OcrFields.Category.FISCAL_CODE
            }
        )
    }

    @Test
    fun rejectsLabelledCodeWithInvalidStructure() {
        assertTrue(
            OcrFields.extract("codice fiscale RMNGNN85X27F839R").none {
                it.category == OcrFields.Category.FISCAL_CODE
            }
        )
    }

    @Test
    fun isValidIbanKnownExamples() {
        assertTrue(OcrFields.isValidIban("DE89370400440532013000"))
        assertFalse(OcrFields.isValidIban("DE88370400440532013000"))
    }
}
