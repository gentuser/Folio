package io.github.gentuser.folio.domain

import java.util.Locale

/**
 * Tag automatici da testo OCR: parole chiave (multilingue) -> tag
 * localizzati, applicati solo quando il documento non ha gia' tag
 * scelti dall'utente (vedi `OcrIndexer`). Funzione pura, testabile
 * su JVM: la lingua del tag viene scelta da [languageTag] (BCP 47),
 * fallback EN.
 */
object AutoTags {

    private enum class Tag {
        PAYSLIP, INVOICE, CONTRACT, LICENCE, PASSPORT, ID_CARD,
        RECEIPT, BILL, WARRANTY, TRAVEL
    }

    private val KEYWORDS: List<Pair<Tag, List<String>>> = listOf(
        Tag.PAYSLIP to listOf("busta paga", "payslip", "stipendio", "salary slip"),
        Tag.INVOICE to listOf("fattura", "invoice", "facture", "factura", "fatura", "rechnung"),
        Tag.CONTRACT to listOf("contratto", "contract", "contrato", "contrat", "vertrag"),
        Tag.LICENCE to listOf("patente", "driving licence", "driving license", "permis de conduire", "führerschein"),
        Tag.PASSPORT to listOf("passaporto", "passport", "passeport", "pasaporte", "passaporte", "reisepass"),
        Tag.ID_CARD to listOf("carta di identità", "identità", "identity card", "carte d'identité", "carta de identidad", "identité"),
        Tag.RECEIPT to listOf("ricevuta", "receipt", "scontrino", "reçu", "recibo", "quittung"),
        Tag.BILL to listOf("bolletta", "utility bill", "facture d'énergie", "factura de servicios", "conta de luz", "rechnung"),
        Tag.WARRANTY to listOf("garanzia", "warranty", "garantie", "garantía", "garantia"),
        Tag.TRAVEL to listOf("passaggio", "biglietto", "ticket", "boarding pass", "billete", "passagem")
    )

    private val LABELS: Map<Tag, Map<String, String>> = mapOf(
        Tag.PAYSLIP to mapOf(
            "it" to "Busta paga", "en" to "Payslip", "fr" to "Bulletin de paie",
            "es" to "Nómina", "pt" to "Holerite", "de" to "Lohnabrechnung"
        ),
        Tag.INVOICE to mapOf(
            "it" to "Fattura", "en" to "Invoice", "fr" to "Facture",
            "es" to "Factura", "pt" to "Fatura", "de" to "Rechnung"
        ),
        Tag.CONTRACT to mapOf(
            "it" to "Contratto", "en" to "Contract", "fr" to "Contrat",
            "es" to "Contrato", "pt" to "Contrato", "de" to "Vertrag"
        ),
        Tag.LICENCE to mapOf(
            "it" to "Patente", "en" to "Driving licence", "fr" to "Permis de conduire",
            "es" to "Carnet de conducir", "pt" to "Carta de condução", "de" to "Führerschein"
        ),
        Tag.PASSPORT to mapOf(
            "it" to "Passaporto", "en" to "Passport", "fr" to "Passeport",
            "es" to "Pasaporte", "pt" to "Passaporte", "de" to "Reisepass"
        ),
        Tag.ID_CARD to mapOf(
            "it" to "Documento ID", "en" to "ID document", "fr" to "Carte d'identité",
            "es" to "Documento de identidad", "pt" to "Documento de identidade", "de" to "Personalausweis"
        ),
        Tag.RECEIPT to mapOf(
            "it" to "Ricevuta", "en" to "Receipt", "fr" to "Reçu",
            "es" to "Recibo", "pt" to "Recibo", "de" to "Quittung"
        ),
        Tag.BILL to mapOf(
            "it" to "Bolletta", "en" to "Bill", "fr" to "Facture d'énergie",
            "es" to "Factura de servicios", "pt" to "Conta", "de" to "Rechnung"
        ),
        Tag.WARRANTY to mapOf(
            "it" to "Garanzia", "en" to "Warranty", "fr" to "Garantie",
            "es" to "Garantía", "pt" to "Garantia", "de" to "Garantie"
        ),
        Tag.TRAVEL to mapOf(
            "it" to "Viaggio", "en" to "Travel", "fr" to "Voyage",
            "es" to "Viaje", "pt" to "Viagem", "de" to "Reise"
        )
    )

    /** Tag suggeriti per [ocrText] in [languageTag], nell'ordine della
     *  tabella, senza duplicati. */
    fun suggestTags(ocrText: String, languageTag: String? = null): List<String> {
        if (ocrText.isBlank()) return emptyList()
        val primary = languageTag?.lowercase(Locale.ROOT)
            ?.substringBefore('-')?.substringBefore('_')?.ifBlank { "en" } ?: "en"
        val haystack = ocrText.lowercase(Locale.ROOT)
        return KEYWORDS.filter { (_, keywords) ->
            keywords.any { keyword -> haystack.contains(keyword) }
        }.mapNotNull { (tag, _) ->
            LABELS[tag]?.get(primary) ?: LABELS[tag]?.get("en")
        }.distinct()
    }
}
