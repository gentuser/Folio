package io.github.gentuser.folio.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Nome file PDF suggerito da OCR: `<Categoria>_<data>.pdf`
 * (es. `Ricevute_2026-12-31.pdf`), invece del generico
 * `folio-<data>.pdf`. Funzione pura, testabile su JVM.
 *
 * La categoria viene riconosciuta da parole chiave (IT/EN, come
 * [AutoTags]); la data e' quella della scansione (il chiamante passa
 * [LocalDate.now()] se non ha un'altra data), non una data estratta
 * dal testo: una data OCR (fattura emessa, scadenza, ...) non e' la
 * data del documento e usarla produrrebbe nomi fuorvianti. Senza
 * riconoscimento resta il fallback storico `folio-<data>.pdf`.
 */
object SmartFileName {

    /** Categoria riconosciuta nel testo OCR, con etichette localizzate. */
    enum class Category(val keywords: List<String>) {
        RECEIPT(listOf("ricevuta", "receipt", "scontrino", "ticket de compra")),
        INVOICE(listOf("fattura", "invoice", "facture", "factura", "fatura", "rechnung", "n° fattura", "invoice no")),
        PAYSLIP(listOf("busta paga", "payslip", "stipendio", "salary slip", "payslip")),
        CONTRACT(listOf("contratto", "contract", "contratto di lavoro", "employment contract")),
        BILL(listOf("bolletta", "utility bill", "fattura telefonica", "electricity bill")),
        LICENCE(listOf("patente", "driving licence", "driving license", "permis de conduire")),
        PASSPORT(listOf("passaporto", "passport")),
        ID_CARD(listOf("carta di identità", "identity card", "carta d'identità", "identità")),
        WARRANTY(listOf("garanzia", "warranty")),
        TRAVEL(listOf("passaggio", "biglietto aereo", "boarding pass", "airline ticket", "prenotazione"))
    }

    private val LABELS: Map<Category, Map<String, String>> = mapOf(
        Category.RECEIPT to mapOf(
            "it" to "Ricevute", "en" to "Receipts", "fr" to "Reçus", "es" to "Recibos",
            "pt" to "Recibos", "de" to "Quittungen"
        ),
        Category.INVOICE to mapOf(
            "it" to "Fatture", "en" to "Invoices", "fr" to "Factures", "es" to "Facturas",
            "pt" to "Faturas", "de" to "Rechnungen"
        ),
        Category.PAYSLIP to mapOf(
            "it" to "BustePaga", "en" to "Payslips", "fr" to "BulletinsPaie", "es" to "Nominas",
            "pt" to "Holerites", "de" to "Lohnabrechnungen"
        ),
        Category.CONTRACT to mapOf(
            "it" to "Contratti", "en" to "Contracts", "fr" to "Contrats", "es" to "Contratos",
            "pt" to "Contratos", "de" to "Vertraege"
        ),
        Category.BILL to mapOf(
            "it" to "Bollette", "en" to "Bills", "fr" to "FacturesEnergie", "es" to "FacturasServicios",
            "pt" to "FaturasServicos", "de" to "Rechnungen"
        ),
        Category.LICENCE to mapOf(
            "it" to "Patenti", "en" to "Licences", "fr" to "Permis", "es" to "CarnetConducir",
            "pt" to "Carnetes", "de" to "Fuehrerscheine"
        ),
        Category.PASSPORT to mapOf(
            "it" to "Passaporti", "en" to "Passports", "fr" to "Passeports", "es" to "Pasaportes",
            "pt" to "Passaportes", "de" to "Reisepasse"
        ),
        Category.ID_CARD to mapOf(
            "it" to "DocumentiID", "en" to "IDDocuments", "fr" to "CartesIdentite", "es" to "DocumentosID",
            "pt" to "DocumentosID", "de" to "Personalausweise"
        ),
        Category.WARRANTY to mapOf(
            "it" to "Garanzia", "en" to "Warranty", "fr" to "Garantie", "es" to "Garantia",
            "pt" to "Garantia", "de" to "Garantie"
        ),
        Category.TRAVEL to mapOf(
            "it" to "Viaggio", "en" to "Travel", "fr" to "Voyage", "es" to "Viaje",
            "pt" to "Viagem", "de" to "Reise"
        )
    )

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** Prima categoria (ordine della tabella) trovata in [ocrText], o null. */
    fun detectCategory(ocrText: String): Category? {
        if (ocrText.isBlank()) return null
        val haystack = ocrText.lowercase(Locale.ROOT)
        return Category.values().firstOrNull { category ->
            category.keywords.any { keyword -> haystack.contains(keyword) }
        }
    }

    /** Etichetta file-safe per [category] nella lingua [languageTag] (BCP 47); fallback EN. */
    fun labelFor(category: Category, languageTag: String?): String {
        val primary = languageTag?.lowercase(Locale.ROOT)
            ?.substringBefore('-')?.substringBefore('_')?.ifBlank { "en" } ?: "en"
        return LABELS[category]?.get(primary) ?: LABELS[category]?.get("en") ?: "Document"
    }

    /** Nome suggerito completo (con `.pdf`) per [ocrText] alla [date]. */
    fun suggest(ocrText: String, date: LocalDate, languageTag: String?): String {
        val category = detectCategory(ocrText)
        val base = category?.let { labelFor(it, languageTag) } ?: "folio"
        return "${base}_${date.format(DATE_FORMAT)}.pdf"
    }

    /** Nome suggerito con la data odierna (fuso di sistema). */
    fun suggest(ocrText: String, languageTag: String?): String =
        suggest(ocrText, LocalDate.now(), languageTag)
}
