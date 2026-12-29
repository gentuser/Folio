package io.github.gentuser.folio.domain

/**
 * Tag automatici da testo OCR: parole chiave (IT/EN) -> tag, applicati
 * solo quando il documento non ha gia' tag scelti dall'utente (vedi
 * `OcrIndexer`). Funzione pura, testabile su JVM.
 */
object AutoTags {

    private val KEYWORDS: List<Pair<List<String>, String>> = listOf(
        listOf("busta paga", "payslip", "payslip", "stipendio", "salary slip") to "Busta paga",
        listOf("fattura", "invoice") to "Fattura",
        listOf("contratto", "contract") to "Contratto",
        listOf("patente", "driving licence", "driving license") to "Patente",
        listOf("passaporto", "passport") to "Passaporto",
        listOf("carta di identità", "identità", "identity card") to "Documento ID",
        listOf("ricevuta", "receipt") to "Ricevuta",
        listOf("bolletta", "utility bill") to "Bolletta",
        listOf("garanzia", "warranty") to "Garanzia",
        listOf("passaggio", "biglietto", "ticket") to "Viaggio"
    )

    /** Tag suggeriti per [ocrText], nell'ordine della tabella, senza duplicati. */
    fun suggestTags(ocrText: String): List<String> {
        if (ocrText.isBlank()) return emptyList()
        val haystack = ocrText.lowercase()
        return KEYWORDS.filter { (keywords, _) ->
            keywords.any { keyword -> haystack.contains(keyword) }
        }.map { it.second }.distinct()
    }
}
