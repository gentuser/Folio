package io.github.gentuser.folio

import io.github.gentuser.folio.ocr.extractor.ExtractedFieldType
import io.github.gentuser.folio.ocr.extractor.OcrFieldExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrFieldExtractorTest {

    private fun fields(text: String, type: ExtractedFieldType) =
        OcrFieldExtractor.extract(text).filter { it.type == type }

    // --- Italia ---------------------------------------------------------

    @Test
    fun `extracts italian vat with keyword and valid checksum`() {
        val found = fields("Partita IVA 07643590211", ExtractedFieldType.IT_VAT)
        assertEquals(1, found.size)
        assertEquals("07643590211", found.single().value)
        assertEquals(1.0f, found.single().confidence)
    }

    @Test
    fun `rejects italian vat with wrong check digit or without keyword`() {
        assertTrue(fields("Partita IVA 07643590212", ExtractedFieldType.IT_VAT).isEmpty())
        assertTrue(fields("07643590211", ExtractedFieldType.IT_VAT).isEmpty())
    }

    @Test
    fun `extracts real ocr fiscal codes with misread check char when labelled`() {
        val text = """
            Sig. Carlo Francesco Romano, nato a Napoli (NA) il 12 Agosto 1983,
            codice fiscale RMNCLF83M1 2F839P;
            e Sig. Giovanni Marco Romano, nato a Napoli (NA) il 27 Settembre 1985,
            codice fiscale RMNGNN85P27F839R ;
        """.trimIndent()
        val codes = fields(text, ExtractedFieldType.IT_TAX_CODE).map { it.value }
        assertEquals(listOf("RMNCLF83M12F839P", "RMNGNN85P27F839R"), codes)
    }

    @Test
    fun `extracts italian health card`() {
        assertEquals(
            "80380001234567890123",
            fields("Tessera sanitaria 80380001234567890123", ExtractedFieldType.IT_HEALTH_CARD)
                .single().value
        )
    }

    // --- Francia --------------------------------------------------------

    @Test
    fun `extracts french nir and rejects wrong key`() {
        assertEquals(
            "185123456789051",
            fields("NIR 1 85 12 34 567 890 51", ExtractedFieldType.FR_NIR).single().value
        )
        assertTrue(fields("NIR 1 85 12 34 567 890 52", ExtractedFieldType.FR_NIR).isEmpty())
    }

    @Test
    fun `extracts french nir with corsica department 2A`() {
        assertEquals(
            "290012A12345662",
            fields("2 90 01 2A 123 456 62", ExtractedFieldType.FR_NIR).single().value
        )
    }

    @Test
    fun `extracts siren and siret with keyword and luhn`() {
        assertEquals(
            "552100000",
            fields("SIREN 552 100 000", ExtractedFieldType.FR_SIREN).single().value
        )
        assertTrue(fields("SIREN 552 100 001", ExtractedFieldType.FR_SIREN).isEmpty())
        assertEquals(
            "55210000012343",
            fields("SIRET 552 100 000 12343", ExtractedFieldType.FR_SIRET).single().value
        )
        assertTrue(fields("552100000", ExtractedFieldType.FR_SIREN).isEmpty())
    }

    @Test
    fun `extracts french fiscal number only with keyword`() {
        assertEquals(
            "1234567890123",
            fields("n° fiscal 1234567890123", ExtractedFieldType.FR_SPI).single().value
        )
        assertTrue(fields("1234567890123", ExtractedFieldType.FR_SPI).isEmpty())
    }

    // --- Spagna ---------------------------------------------------------

    @Test
    fun `extracts spanish dni nie and cif`() {
        assertEquals(
            "12345678Z",
            fields("DNI 12345678Z", ExtractedFieldType.ES_DNI).single().value
        )
        assertTrue(fields("12345678A", ExtractedFieldType.ES_DNI).isEmpty())
        assertEquals(
            "X1234567L",
            fields("X1234567L", ExtractedFieldType.ES_NIE).single().value
        )
        assertEquals(
            "W1234567B",
            fields("W1234567B", ExtractedFieldType.ES_NIF_CIF).single().value
        )
        assertTrue(fields("W1234567Q", ExtractedFieldType.ES_NIF_CIF).isEmpty())
    }

    @Test
    fun `extracts spanish social security number with keyword`() {
        assertEquals(
            "121234567805",
            fields("Seguridad Social 12 12345678 05", ExtractedFieldType.ES_NUSS).single().value
        )
        assertTrue(fields("12 12345678 05", ExtractedFieldType.ES_NUSS).isEmpty())
        assertTrue(
            fields("Seguridad Social 12 12345678 06", ExtractedFieldType.ES_NUSS).isEmpty()
        )
    }

    // --- Portogallo -----------------------------------------------------

    @Test
    fun `extracts portuguese nif and niss with keyword`() {
        assertEquals(
            "123456789",
            fields("NIF 123456789", ExtractedFieldType.PT_NIF).single().value
        )
        assertTrue(fields("NIF 123456780", ExtractedFieldType.PT_NIF).isEmpty())
        assertTrue(fields("123456789", ExtractedFieldType.PT_NIF).isEmpty())
        assertEquals(
            "12123456784",
            fields("Segurança Social 12123456784", ExtractedFieldType.PT_NISS).single().value
        )
    }

    @Test
    fun `extracts portuguese citizen card`() {
        assertEquals(
            "123456789AB1",
            fields("Cartão de Cidadão 12345678 9 AB1", ExtractedFieldType.PT_CC).single().value
        )
    }

    // --- Regno Unito / Stati Uniti --------------------------------------

    @Test
    fun `extracts uk national insurance number and rejects banned prefix`() {
        assertEquals(
            "AB123456C",
            fields("AB 12 34 56 C", ExtractedFieldType.UK_NINO).single().value
        )
        assertTrue(fields("BG 12 34 56 C", ExtractedFieldType.UK_NINO).isEmpty())
    }

    @Test
    fun `extracts uk utr only with keyword`() {
        assertEquals(
            "1234567890",
            fields("UTR 1234567890", ExtractedFieldType.UK_UTR).single().value
        )
        assertTrue(fields("1234567890", ExtractedFieldType.UK_UTR).isEmpty())
    }

    @Test
    fun `extracts us ssn masked and only with keyword`() {
        val found = fields("SSN: 123-45-6789", ExtractedFieldType.US_SSN)
        assertEquals(1, found.size)
        assertEquals("123456789", found.single().value)
        assertEquals("SSN •••• 6789", found.single().displayValue)
        assertTrue(found.single().isSensitive)
        assertTrue(fields("123-45-6789", ExtractedFieldType.US_SSN).isEmpty())
    }

    @Test
    fun `extracts us ein only with keyword`() {
        assertEquals(
            "12-3456789",
            fields("EIN 12-3456789", ExtractedFieldType.US_EIN).single().value
        )
        assertTrue(fields("12-3456789", ExtractedFieldType.US_EIN).isEmpty())
    }

    // --- Germania -------------------------------------------------------

    @Test
    fun `extracts german tax id with keyword and iso 7064`() {
        assertEquals(
            "12345678900",
            fields("Steuer-ID 12345678900", ExtractedFieldType.DE_STEUER_ID).single().value
        )
        assertTrue(fields("Steuer-ID 12345678901", ExtractedFieldType.DE_STEUER_ID).isEmpty())
        assertTrue(fields("12345678900", ExtractedFieldType.DE_STEUER_ID).isEmpty())
    }

    @Test
    fun `extracts german pension insurance number`() {
        assertEquals(
            "12345678A123",
            fields("12 345678 A 123", ExtractedFieldType.DE_RV_NUMBER).single().value
        )
    }

    // --- Universali -----------------------------------------------------

    @Test
    fun `extracts iban and rejects bad mod 97`() {
        assertEquals(
            "IT60X0542811101000000123456",
            fields(
                "IBAN IT60 X054 2811 1010 0000 0123 456",
                ExtractedFieldType.IBAN
            ).single().value
        )
        assertTrue(
            fields("IBAN IT61 X054 2811 1010 0000 0123 456", ExtractedFieldType.IBAN).isEmpty()
        )
    }

    @Test
    fun `extracts bic only with keyword`() {
        assertEquals(
            "DEUTDEFF",
            fields("SWIFT DEUTDEFF", ExtractedFieldType.BIC).single().value
        )
        assertTrue(fields("DEUTDEFF", ExtractedFieldType.BIC).isEmpty())
    }

    @Test
    fun `receipt picks the total first among several amounts`() {
        val amounts = fields(
            "Articolo 1 10,00\nSconto 2,20\nTotale € 25,00\nCambio 5,00",
            ExtractedFieldType.AMOUNT
        )
        assertTrue(amounts.isNotEmpty())
        assertTrue(amounts.first().isLikelyTotal)
        assertEquals("€ 25,00", amounts.first().value)
    }

    @Test
    fun `percentages are not amounts`() {
        assertTrue(
            fields("TAN 1.25% e TAEG 1,34%", ExtractedFieldType.AMOUNT).isEmpty()
        )
    }

    @Test
    fun `dates must exist on the calendar`() {
        assertTrue(fields("31/02/2026", ExtractedFieldType.DATE).isEmpty())
        assertEquals(
            "12/08/1983",
            fields("nato il 12/08/1983", ExtractedFieldType.DATE).single().value
        )
        assertEquals(
            "12 Agosto 1983",
            fields("nato il 12 Agosto 1983", ExtractedFieldType.DATE).single().value
        )
    }

    @Test
    fun `extracts email phone and invoice numbers`() {
        assertEquals(
            "contatto@example.com",
            fields("contatto@example.com", ExtractedFieldType.EMAIL).single().value
        )
        assertEquals(
            "333 1234567",
            fields("telefono 333 1234567", ExtractedFieldType.PHONE).single().value
        )
        assertEquals(
            "42/2026",
            fields("Fattura n. 42/2026", ExtractedFieldType.INVOICE_NUMBER).single().value
        )
        assertEquals(
            "INV-2026-001",
            fields("Invoice #INV-2026-001", ExtractedFieldType.INVOICE_NUMBER).single().value
        )
    }

    @Test
    fun `no false positives on bare random numbers`() {
        val found = OcrFieldExtractor.extract("I numeri 12345678901, 1234567890 e 123456789 sono casuali.")
        assertFalse(found.any {
            it.type in setOf(
                ExtractedFieldType.IT_VAT,
                ExtractedFieldType.DE_STEUER_ID,
                ExtractedFieldType.FR_SIREN,
                ExtractedFieldType.UK_UTR,
                ExtractedFieldType.FR_SPI
            )
        })
    }

    @Test
    fun `orders amounts then iban then dates and dedupes`() {
        val text = "Data 31/12/2026\nIBAN IT60 X054 2811 1010 0000 0123 456\nTotale 10,00\n31/12/2026"
        val found = OcrFieldExtractor.extract(text)
        assertEquals(
            listOf(
                ExtractedFieldType.AMOUNT,
                ExtractedFieldType.IBAN,
                ExtractedFieldType.DATE
            ),
            found.map { it.type }
        )
    }

    @Test
    fun `blank text yields no fields`() {
        assertTrue(OcrFieldExtractor.extract("").isEmpty())
        assertTrue(OcrFieldExtractor.extract("   \n\t").isEmpty())
    }
}
