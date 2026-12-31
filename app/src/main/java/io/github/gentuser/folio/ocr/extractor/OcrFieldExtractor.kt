package io.github.gentuser.folio.ocr.extractor

import java.time.LocalDate
import java.util.Locale

/**
 * Estrazione offline di dati strutturati dal testo OCR, senza
 * dipendenze e senza toccare il testo originale conservato in Room.
 *
 * Pipeline: pre-processing non distruttivo (tab e spazi multipli
 * compattati, a capo conservati, con mappa degli indici verso il
 * testo sorgente) -> regex per tipo -> validazione (checksum dove
 * previsto, parola chiave vicina per i tipi puramente numerici)
 * -> deduplica per `(type, value)` -> ordinamento per priorita'.
 *
 * I numeri facilmente confondibili (Partita IVA, SIREN/SIRET, SPI,
 * NISS, UTR, SSN, EIN, Steuer-ID, BIC) sono accettati solo con una
 * parola chiave contestuale vicina, per ridurre i falsi positivi.
 *
 * L'estrazione e' pura e veloce: i chiamanti la eseguono in
 * `Dispatchers.Default` (vedi `DocumentViewerScreen`).
 */
object OcrFieldExtractor {

    /** Testo normalizzato + mappa `indice normalizzato -> indice originale`. */
    private class PreparedText(val text: String, val indexMap: IntArray) {
        fun originalStart(preparedIndex: Int): Int = indexMap[preparedIndex]
        fun originalEnd(preparedEndExclusive: Int): Int =
            if (preparedEndExclusive <= 0) 0
            else indexMap[preparedEndExclusive - 1] + 1
    }

    private fun prepare(text: String): PreparedText {
        val out = StringBuilder(text.length)
        val map = ArrayList<Int>(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == ' ' || c == '\t') {
                var j = i + 1
                while (j < text.length && (text[j] == ' ' || text[j] == '\t')) j++
                out.append(' ')
                map.add(i)
                i = j
            } else {
                out.append(c)
                map.add(i)
                i++
            }
        }
        return PreparedText(out.toString(), map.toIntArray())
    }

    /**
     * Cerca una parola chiave nella stessa riga del match e fino a
     * [windowChars] caratteri prima/dopo il match (case-insensitive).
     * Restituisce la parola chiave trovata, o `null`.
     */
    fun findKeywordNear(
        text: String,
        matchRange: IntRange,
        keywords: List<String>,
        windowChars: Int = 35
    ): String? {
        if (matchRange.first > text.length || matchRange.last < 0) return null
        val start = (matchRange.first - windowChars).coerceAtLeast(0)
        val end = (matchRange.last + 1 + windowChars).coerceAtMost(text.length)
        val region = text.substring(start, end).lowercase(Locale.ROOT)
        return keywords.firstOrNull { region.contains(it.lowercase(Locale.ROOT)) }
    }

    /** Come [findKeywordNear], ma solo nella finestra prima di [index]. */
    fun findKeywordBefore(
        text: String,
        index: Int,
        keywords: List<String>,
        windowChars: Int = 48
    ): String? {
        val start = (index - windowChars).coerceAtLeast(0)
        val region = text.substring(start, index.coerceAtMost(text.length))
            .lowercase(Locale.ROOT)
        return keywords.firstOrNull { region.contains(it.lowercase(Locale.ROOT)) }
    }

    fun hasKeywordNear(
        text: String,
        matchRange: IntRange,
        keywords: List<String>,
        windowChars: Int = 35
    ): Boolean = findKeywordNear(text, matchRange, keywords, windowChars) != null

    // --- Keyword lists --------------------------------------------------

    private val totalKeywords = listOf(
        "totale", "total", "totaux", "total a pagar", "total geral",
        "montant total", "importo totale", "amount due", "saldo",
        "summe", "gesamtbetrag", "endbetrag", "gesamt", "betrag gesamt",
        "da pagare", "to pay", "payable", "importe total", "importo"
    )
    private val vatKeywords = listOf(
        "p.iva", "partita iva", "vat", "tva", "numero iva", "iva"
    )
    private val sirenKeywords = listOf("siren")
    private val siretKeywords = listOf("siret")
    private val spiKeywords = listOf("n° fiscal", "numéro fiscal", "numero fiscale", "spi")
    private val nussKeywords = listOf("seguridad social", "nuss")
    private val ptNifKeywords = listOf("nif", "contribuinte", "número de identificação fiscal")
    private val ptNissKeywords = listOf("niss", "segurança social", "seguranca social", "segurança")
    private val utrKeywords = listOf("utr", "tax reference", "unique taxpayer reference")
    private val ssnKeywords = listOf("ssn", "social security")
    private val einKeywords = listOf("ein", "tax id", "employer identification")
    private val steuerKeywords = listOf(
        "steuer-id", "steuer id", "idnr", "id-nr", "steueridentifikationsnummer"
    )
    private val bicKeywords = listOf("bic", "swift")
    private val telKeywords = listOf(
        "tel", "telefono", "téléphone", "telefone", "phone", "contatto"
    )

    // --- Regex ----------------------------------------------------------

    private val amountRegex = Regex(
        """(?:€|EUR|\$|CHF|£)?\s?\d{1,3}(?:[.,\s]\d{3})*[.,]\d{2}\s?(?:€|EUR|\$|CHF|£)?"""
    )
    private val numericDateRegex = Regex(
        """\b(0?[1-9]|[12]\d|3[01])[\/\-\.](0?[1-9]|1[0-2])[\/\-\.](\d{2}|\d{4})\b"""
    )
    private val monthNames = mapOf(
        "gennaio" to 1, "january" to 1, "janvier" to 1, "enero" to 1, "janeiro" to 1, "januar" to 1,
        "febbraio" to 2, "february" to 2, "février" to 2, "fevrier" to 2, "febrero" to 2, "fevereiro" to 2, "februar" to 2,
        "marzo" to 3, "march" to 3, "mars" to 3, "março" to 3, "marco" to 3, "märz" to 3, "maerz" to 3,
        "aprile" to 4, "april" to 4, "avril" to 4, "abril" to 4, "mai" to 5, "may" to 5, "maggio" to 5,
        "mayo" to 5, "maio" to 5, "giugno" to 6, "june" to 6, "juin" to 6, "junio" to 6, "junho" to 6, "juni" to 6,
        "luglio" to 7, "july" to 7, "juillet" to 7, "julio" to 7, "julho" to 7, "juli" to 7,
        "agosto" to 8, "august" to 8, "août" to 8, "aout" to 8, "agosto" to 8, "august" to 8,
        "settembre" to 9, "september" to 9, "septembre" to 9, "septiembre" to 9, "setembro" to 9,
        "ottobre" to 10, "october" to 10, "octobre" to 10, "octubre" to 10, "outubro" to 10, "oktober" to 10,
        "novembre" to 11, "november" to 11, "novembre" to 11, "noviembre" to 11, "novembro" to 11,
        "dicembre" to 12, "december" to 12, "décembre" to 12, "decembre" to 12, "diciembre" to 12,
        "dezembro" to 12, "dezember" to 12
    )
    private val monthNameRegex = Regex(
        """\b(\d{1,2})\s+(${monthNames.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }})\s+(\d{4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val ibanRegex = Regex("""\b[A-Z]{2}\d{2}(?:\s?[A-Z0-9]){11,30}\b""")
    private val bicRegex = Regex("""\b[A-Z]{4}[A-Z]{2}[A-Z0-9]{2}(?:[A-Z0-9]{3})?\b""")
    private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val phoneRegex = Regex("""\+?\d[\d\s.\-()]{5,}\d""")
    private val invoiceNumberRegex = Regex(
        """(?i)\b(Fattura|Invoice|Facture|Factura|Fatura|Rechnung)\s*(?:n\.?|nº|n°|num\.?|no\.?|nr\.?|#)?\s*:?\s*([A-Za-z0-9][A-Za-z0-9\-_/]{0,19})"""
    )

    private val fiscalCodeCandidateRegex = Regex(
        """(?i)(?<![A-Za-z0-9|])[A-Za-z0-9|](?:[ .\-]?[A-Za-z0-9|]){15}(?![A-Za-z0-9|])"""
    )
    private val itVatRegex = Regex("""\b\d{3}(?:\s?\d{3}){2}\s?\d{2}\b""")
    private val itHealthCardRegex = Regex("""\b8038000\d{13}\b""")
    private val frNirRegex = Regex(
        """(?i)\b([12])\s?(\d{2})\s?((?:0[1-9]|1[0-2]|[2-9]\d))\s?(\d{2}|2[AB])\s?(\d{3})\s?(\d{3})\s?(\d{2})\b"""
    )
    private val frSirenRegex = Regex("""\b\d{3}\s?\d{3}\s?\d{3}\b""")
    private val frSiretRegex = Regex("""\b\d{3}\s?\d{3}\s?\d{3}\s?\d{5}\b""")
    private val frSpiRegex = Regex("""\b[0-3]\d{12}\b""")
    private val esDniRegex = Regex("""\b(\d{8})[-\s]?([A-HJ-NP-TV-Z])\b""")
    private val esNieRegex = Regex("""(?i)\b([XYZ])[-\s]?(\d{7})[-\s]?([A-HJ-NP-TV-Z])\b""")
    private val esCifRegex = Regex(
        """(?i)\b([ABCDEFGHJNPQRSUVW])[-\s]?(\d{7})[-\s]?([0-9A-Z])\b"""
    )
    private val esNussRegex = Regex("""\b\d{2}[\s\/\-]?\d{8}[\s\/\-]?\d{2}\b""")
    private val ptNifRegex = Regex("""\b[1235689]\d{8}\b""")
    private val ptNissRegex = Regex("""\b[12]\d{10}\b""")
    private val ptCcRegex = Regex("""(?i)\b(\d{8})\s?(\d)\s?([A-Z0-9]{2})(\d)\b""")
    // Prima lettera: escluse B, D, F, I, K, L, M, N, O, Q, S, U, V.
    // Seconda lettera: escluse I, O, U, V.
    private val ukNinoRegex = Regex(
        """(?i)\b((?!BG|GB|NK|KN|TN|NT|ZZ)[ACEGHJPRTWXYZ][A-HJ-NPQRSTW-Z])\s?(\d{2})\s?(\d{2})\s?(\d{2})\s?([A-D])\b"""
    )
    private val ukUtrRegex = Regex("""\b\d{10}\b""")
    private val usSsnRegex = Regex("""\b(?!000|666|9\d{2})\d{3}[-\s](?!00)\d{2}[-\s](?!0000)\d{4}\b""")
    private val usEinRegex = Regex("""\b\d{2}-\d{7}\b""")
    private val deSteuerIdRegex = Regex("""\b\d{11}\b""")
    private val deRvRegex = Regex("""(?i)\b(\d{2})\s?(\d{6})\s?([A-Z])\s?(\d{3})\b""")

    // --- Entry point ----------------------------------------------------

    fun extract(text: String): List<ExtractedField> {
        if (text.isBlank()) return emptyList()
        val prepared = prepare(text)
        val found = mutableListOf<ExtractedField>()

        extractAmounts(prepared, found)
        extractDates(prepared, found)
        extractIban(prepared, found)
        extractBic(prepared, found)
        extractEmails(prepared, found)
        extractPhones(prepared, found)
        extractInvoiceNumbers(prepared, found)

        extractItalianTaxCode(prepared, found)
        extractItVat(prepared, found)
        extractItHealthCard(prepared, found)

        extractFrNir(prepared, found)
        extractFrSiren(prepared, found)
        extractFrSiret(prepared, found)
        extractFrSpi(prepared, found)

        extractEsDni(prepared, found)
        extractEsNie(prepared, found)
        extractEsCif(prepared, found)
        extractEsNuss(prepared, found)

        extractPtNif(prepared, found)
        extractPtNiss(prepared, found)
        extractPtCc(prepared, found)

        extractUkNino(prepared, found)
        extractUkUtr(prepared, found)
        extractUsSsn(prepared, found)
        extractUsEin(prepared, found)

        extractDeSteuerId(prepared, found)
        extractDeRv(prepared, found)

        return found
            .distinctBy { it.type to it.value }
            .sortedWith(Comparator { a, b ->
                val byPriority = priority(a.type).compareTo(priority(b.type))
                if (byPriority != 0) return@Comparator byPriority
                if (a.type == ExtractedFieldType.AMOUNT && b.type == ExtractedFieldType.AMOUNT) {
                    val byTotal = (b.isLikelyTotal).compareTo(a.isLikelyTotal)
                    if (byTotal != 0) return@Comparator byTotal
                    val byValue = (amountNumericValue(b.value) ?: 0.0)
                        .compareTo(amountNumericValue(a.value) ?: 0.0)
                    if (byValue != 0) return@Comparator byValue
                }
                a.start.compareTo(b.start)
            })
    }

    private fun priority(type: ExtractedFieldType): Int = when (type) {
        ExtractedFieldType.AMOUNT -> 0
        ExtractedFieldType.IBAN -> 1
        ExtractedFieldType.BIC -> 2
        ExtractedFieldType.IT_TAX_CODE, ExtractedFieldType.IT_VAT,
        ExtractedFieldType.IT_HEALTH_CARD, ExtractedFieldType.FR_NIR,
        ExtractedFieldType.FR_SIREN, ExtractedFieldType.FR_SIRET,
        ExtractedFieldType.FR_SPI, ExtractedFieldType.ES_DNI,
        ExtractedFieldType.ES_NIE, ExtractedFieldType.ES_NIF_CIF,
        ExtractedFieldType.ES_NUSS, ExtractedFieldType.PT_NIF,
        ExtractedFieldType.PT_NISS, ExtractedFieldType.PT_CC,
        ExtractedFieldType.UK_NINO, ExtractedFieldType.UK_UTR,
        ExtractedFieldType.US_SSN, ExtractedFieldType.US_EIN,
        ExtractedFieldType.DE_STEUER_ID, ExtractedFieldType.DE_RV_NUMBER -> 3
        ExtractedFieldType.DATE -> 4
        ExtractedFieldType.INVOICE_NUMBER -> 5
        ExtractedFieldType.EMAIL -> 6
        ExtractedFieldType.PHONE -> 7
    }

    // --- Helpers ---------------------------------------------------------

    private fun PreparedText.add(
        found: MutableList<ExtractedField>,
        type: ExtractedFieldType,
        value: String,
        match: MatchResult,
        displayValue: String = value,
        rawLabel: String? = null,
        confidence: Float = 1.0f,
        isSensitive: Boolean = false,
        isLikelyTotal: Boolean = false
    ) {
        found += ExtractedField(
            type = type,
            value = value,
            displayValue = displayValue,
            rawLabel = rawLabel,
            confidence = confidence,
            isSensitive = isSensitive,
            start = originalStart(match.range.first),
            end = originalEnd(match.range.last + 1),
            isLikelyTotal = isLikelyTotal
        )
    }

    private fun String.lineOf(index: Int): String {
        val start = lastIndexOf('\n', (index - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val end = indexOf('\n', index).let { if (it < 0) length else it }
        return substring(start.coerceAtMost(end).coerceAtLeast(0), end.coerceAtLeast(0))
    }

    private fun amountNumericValue(raw: String): Double? {
        val cleaned = raw.filter { it.isDigit() || it == '.' || it == ',' }
        val normalized = when {
            cleaned.contains('.') && cleaned.contains(',') ->
                cleaned.replace(".", "").replace(',', '.')
            cleaned.contains(',') -> cleaned.replace(',', '.')
            else -> cleaned
        }
        return normalized.toDoubleOrNull()
    }

    /** Mascheramento per campi sensitivi: prime 2 e ultime 4 cifre. */
    private fun maskedDisplay(value: String): String =
        if (value.length <= 6) value
        else value.take(2) + " •••• " + value.takeLast(4)

    private fun ibanDisplay(compact: String): String =
        if (compact.length > 8) compact.take(4) + " … " + compact.takeLast(4) else compact

    // --- Universali ------------------------------------------------------

    private fun extractAmounts(prepared: PreparedText, found: MutableList<ExtractedField>) {
        amountRegex.findAll(prepared.text).forEach { m ->
            val prev = if (m.range.first > 0) prepared.text[m.range.first - 1] else ' '
            if (prev.isDigit() || prev == '/') return@forEach
            // Percentuali (TAN 1.25%, TAEG 1,34%): non sono importi.
            if (prepared.text.getOrNull(m.range.last + 1) == '%') return@forEach
            val line = prepared.text.lineOf(m.range.first)
            val totalKeyword = totalKeywords.firstOrNull {
                line.lowercase(Locale.ROOT).contains(it)
            }
            val value = m.value.trim()
            prepared.add(
                found,
                ExtractedFieldType.AMOUNT,
                value,
                m,
                rawLabel = totalKeyword,
                confidence = if (totalKeyword != null) 1.0f else 0.7f,
                isLikelyTotal = totalKeyword != null
            )
        }
    }

    private fun extractDates(prepared: PreparedText, found: MutableList<ExtractedField>) {
        numericDateRegex.findAll(prepared.text).forEach { m ->
            var y = m.groupValues[3].toInt()
            if (y < 100) y += if (y < 70) 2000 else 1900
            val day = m.groupValues[1].toInt()
            val month = m.groupValues[2].toInt()
            if (isRealDate(y, month, day)) {
                prepared.add(found, ExtractedFieldType.DATE, m.value, m, confidence = 0.9f)
            }
        }
        monthNameRegex.findAll(prepared.text).forEach { m ->
            val month = monthNames[m.groupValues[2].lowercase(Locale.ROOT)] ?: return@forEach
            if (isRealDate(m.groupValues[3].toInt(), month, m.groupValues[1].toInt())) {
                prepared.add(found, ExtractedFieldType.DATE, m.value, m, confidence = 0.9f)
            }
        }
    }

    private fun isRealDate(year: Int, month: Int, day: Int): Boolean =
        runCatching { LocalDate.of(year, month, day) }.isSuccess

    private fun extractIban(prepared: PreparedText, found: MutableList<ExtractedField>) {
        ibanRegex.findAll(prepared.text).forEach { m ->
            val compact = m.value.replace(" ", "").uppercase(Locale.ROOT)
            if (FieldValidators.isValidIban(compact)) {
                prepared.add(
                    found, ExtractedFieldType.IBAN, compact, m,
                    displayValue = ibanDisplay(compact)
                )
            }
        }
    }

    private fun extractBic(prepared: PreparedText, found: MutableList<ExtractedField>) {
        bicRegex.findAll(prepared.text).forEach { m ->
            val label = findKeywordNear(prepared.text, m.range, bicKeywords) ?: return@forEach
            prepared.add(
                found, ExtractedFieldType.BIC, m.value, m,
                rawLabel = label, confidence = 0.9f
            )
        }
    }

    private fun extractEmails(prepared: PreparedText, found: MutableList<ExtractedField>) {
        emailRegex.findAll(prepared.text).forEach { m ->
            prepared.add(found, ExtractedFieldType.EMAIL, m.value, m, confidence = 0.9f)
        }
    }

    private fun extractPhones(prepared: PreparedText, found: MutableList<ExtractedField>) {
        phoneRegex.findAll(prepared.text).forEach { m ->
            val digits = m.value.filter { it.isDigit() }
            if (digits.length !in 7..15) return@forEach
            val hasSeparator = m.value.any { it == ' ' || it == '(' || it == '-' || it == '.' }
            if (!m.value.startsWith('+') && !hasSeparator) return@forEach
            val label = findKeywordNear(prepared.text, m.range, telKeywords)
            prepared.add(
                found, ExtractedFieldType.PHONE, m.value, m,
                rawLabel = label, confidence = 0.8f
            )
        }
    }

    private fun extractInvoiceNumbers(prepared: PreparedText, found: MutableList<ExtractedField>) {
        invoiceNumberRegex.findAll(prepared.text).forEach { m ->
            val number = m.groupValues[2]
            if (!number.any { it.isDigit() }) return@forEach
            val label = m.value.substringBefore(number).trim().ifEmpty { m.groupValues[1] }
            prepared.add(
                found, ExtractedFieldType.INVOICE_NUMBER, number, m,
                rawLabel = label, confidence = 0.8f
            )
        }
    }

    // --- Italia ----------------------------------------------------------

    private fun extractItalianTaxCode(prepared: PreparedText, found: MutableList<ExtractedField>) {
        fiscalCodeCandidateRegex.findAll(prepared.text).forEach { m ->
            val normalized = FieldValidators.normalizeItalianTaxCode(m.value)
            if (normalized != null) {
                prepared.add(
                    found, ExtractedFieldType.IT_TAX_CODE, normalized, m,
                    displayValue = maskedDisplay(normalized),
                    isSensitive = true
                )
            } else {
                // Secondo livello: struttura perfetta ma carattere di
                // controllo non tornante (Tesseract sbaglia spesso
                // l'ultima lettera). Accettato solo con l'etichetta
                // "codice fiscale" nelle vicinanze.
                val compact = m.value.filter { it != ' ' && it != '\t' && it != '.' && it != '-' }
                    .uppercase(Locale.ROOT)
                if (FieldValidators.hasFiscalCodeStructure(compact) &&
                    findKeywordBefore(prepared.text, m.range.first, listOf("codice fiscale"), 48) != null
                ) {
                    prepared.add(
                        found, ExtractedFieldType.IT_TAX_CODE, compact, m,
                        displayValue = maskedDisplay(compact),
                        rawLabel = "codice fiscale",
                        confidence = 0.85f,
                        isSensitive = true
                    )
                }
            }
        }
    }

    private fun extractItVat(prepared: PreparedText, found: MutableList<ExtractedField>) {
        itVatRegex.findAll(prepared.text).forEach { m ->
            val digits = m.value.filter { it.isDigit() }
            val label = findKeywordNear(prepared.text, m.range, vatKeywords) ?: return@forEach
            if (FieldValidators.isValidItalianVat(digits)) {
                prepared.add(
                    found, ExtractedFieldType.IT_VAT, digits, m,
                    rawLabel = label, confidence = 1.0f
                )
            }
        }
    }

    private fun extractItHealthCard(prepared: PreparedText, found: MutableList<ExtractedField>) {
        itHealthCardRegex.findAll(prepared.text).forEach { m ->
            prepared.add(
                found, ExtractedFieldType.IT_HEALTH_CARD, m.value, m,
                displayValue = maskedDisplay(m.value),
                isSensitive = true, confidence = 0.9f
            )
        }
    }

    // --- Francia ---------------------------------------------------------

    private fun extractFrNir(prepared: PreparedText, found: MutableList<ExtractedField>) {
        frNirRegex.findAll(prepared.text).forEach { m ->
            val sex = m.groupValues[1]
            val yy = m.groupValues[2]
            val month = m.groupValues[3]
            val dept = m.groupValues[4]
            val seq1 = m.groupValues[5]
            val seq2 = m.groupValues[6]
            val key = m.groupValues[7]
            val deptNumeric = when (dept.uppercase(Locale.ROOT)) {
                "2A" -> "19"; "2B" -> "18"; else -> dept
            }
            val numeric13 = sex + yy + month + deptNumeric + seq1 + seq2
            if (FieldValidators.isValidNir(numeric13, key)) {
                val value = m.value.replace(" ", "").uppercase(Locale.ROOT)
                prepared.add(
                    found, ExtractedFieldType.FR_NIR, value, m,
                    displayValue = maskedDisplay(value),
                    isSensitive = true
                )
            }
        }
    }

    private fun extractFrSiren(prepared: PreparedText, found: MutableList<ExtractedField>) {
        frSirenRegex.findAll(prepared.text).forEach { m ->
            val digits = m.value.filter { it.isDigit() }
            val label = findKeywordNear(prepared.text, m.range, sirenKeywords) ?: return@forEach
            if (FieldValidators.isValidSiren(digits)) {
                prepared.add(
                    found, ExtractedFieldType.FR_SIREN, digits, m,
                    rawLabel = label, confidence = 1.0f
                )
            }
        }
    }

    private fun extractFrSiret(prepared: PreparedText, found: MutableList<ExtractedField>) {
        frSiretRegex.findAll(prepared.text).forEach { m ->
            val digits = m.value.filter { it.isDigit() }
            val label = findKeywordNear(prepared.text, m.range, siretKeywords) ?: return@forEach
            if (FieldValidators.isValidSiret(digits)) {
                prepared.add(
                    found, ExtractedFieldType.FR_SIRET, digits, m,
                    rawLabel = label, confidence = 1.0f
                )
            }
        }
    }

    private fun extractFrSpi(prepared: PreparedText, found: MutableList<ExtractedField>) {
        frSpiRegex.findAll(prepared.text).forEach { m ->
            val label = findKeywordNear(prepared.text, m.range, spiKeywords) ?: return@forEach
            prepared.add(
                found, ExtractedFieldType.FR_SPI, m.value, m,
                rawLabel = label, confidence = 0.9f
            )
        }
    }

    // --- Spagna ----------------------------------------------------------

    private fun extractEsDni(prepared: PreparedText, found: MutableList<ExtractedField>) {
        esDniRegex.findAll(prepared.text).forEach { m ->
            val number = m.groupValues[1]
            val letter = m.groupValues[2][0]
            if (FieldValidators.isValidDni(number, letter)) {
                val value = number + letter.uppercaseChar()
                prepared.add(
                    found, ExtractedFieldType.ES_DNI, value, m,
                    displayValue = maskedDisplay(value),
                    isSensitive = true
                )
            }
        }
    }

    private fun extractEsNie(prepared: PreparedText, found: MutableList<ExtractedField>) {
        esNieRegex.findAll(prepared.text).forEach { m ->
            val prefix = m.groupValues[1][0]
            val number = m.groupValues[2]
            val letter = m.groupValues[3][0]
            if (FieldValidators.isValidNie(prefix, number, letter)) {
                val value = prefix.uppercaseChar().toString() + number + letter.uppercaseChar()
                prepared.add(
                    found, ExtractedFieldType.ES_NIE, value, m,
                    displayValue = maskedDisplay(value),
                    isSensitive = true
                )
            }
        }
    }

    private fun extractEsCif(prepared: PreparedText, found: MutableList<ExtractedField>) {
        esCifRegex.findAll(prepared.text).forEach { m ->
            val type = m.groupValues[1][0]
            val digits = m.groupValues[2]
            val control = m.groupValues[3][0]
            if (FieldValidators.isValidCif(type, digits, control)) {
                val value = type.uppercaseChar().toString() + digits + control.uppercaseChar()
                prepared.add(
                    found, ExtractedFieldType.ES_NIF_CIF, value, m,
                    confidence = 1.0f
                )
            }
        }
    }

    private fun extractEsNuss(prepared: PreparedText, found: MutableList<ExtractedField>) {
        esNussRegex.findAll(prepared.text).forEach { m ->
            val digits = m.value.filter { it.isDigit() }
            val label = findKeywordNear(prepared.text, m.range, nussKeywords) ?: return@forEach
            if (FieldValidators.isValidNuss(digits)) {
                prepared.add(
                    found, ExtractedFieldType.ES_NUSS, digits, m,
                    displayValue = maskedDisplay(digits),
                    rawLabel = label, confidence = 1.0f, isSensitive = true
                )
            }
        }
    }

    // --- Portogallo ------------------------------------------------------

    private fun extractPtNif(prepared: PreparedText, found: MutableList<ExtractedField>) {
        ptNifRegex.findAll(prepared.text).forEach { m ->
            val label = findKeywordNear(prepared.text, m.range, ptNifKeywords) ?: return@forEach
            if (FieldValidators.isValidPtNif(m.value)) {
                prepared.add(
                    found, ExtractedFieldType.PT_NIF, m.value, m,
                    rawLabel = label, confidence = 1.0f
                )
            }
        }
    }

    private fun extractPtNiss(prepared: PreparedText, found: MutableList<ExtractedField>) {
        ptNissRegex.findAll(prepared.text).forEach { m ->
            val label = findKeywordNear(prepared.text, m.range, ptNissKeywords) ?: return@forEach
            if (FieldValidators.isValidPtNiss(m.value)) {
                prepared.add(
                    found, ExtractedFieldType.PT_NISS, m.value, m,
                    displayValue = maskedDisplay(m.value),
                    rawLabel = label, confidence = 1.0f, isSensitive = true
                )
            }
        }
    }

    private fun extractPtCc(prepared: PreparedText, found: MutableList<ExtractedField>) {
        ptCcRegex.findAll(prepared.text).forEach { m ->
            val value = m.value.replace(" ", "").uppercase(Locale.ROOT)
            prepared.add(
                found, ExtractedFieldType.PT_CC, value, m,
                displayValue = maskedDisplay(value),
                confidence = 0.8f, isSensitive = true
            )
        }
    }

    // --- Regno Unito / Stati Uniti ---------------------------------------

    private fun extractUkNino(prepared: PreparedText, found: MutableList<ExtractedField>) {
        ukNinoRegex.findAll(prepared.text).forEach { m ->
            val value = m.value.replace(" ", "").uppercase(Locale.ROOT)
            if (FieldValidators.isValidUkNino(value)) {
                prepared.add(
                    found, ExtractedFieldType.UK_NINO, value, m,
                    displayValue = maskedDisplay(value),
                    confidence = 0.95f, isSensitive = true
                )
            }
        }
    }

    private fun extractUkUtr(prepared: PreparedText, found: MutableList<ExtractedField>) {
        ukUtrRegex.findAll(prepared.text).forEach { m ->
            val label = findKeywordNear(prepared.text, m.range, utrKeywords) ?: return@forEach
            prepared.add(
                found, ExtractedFieldType.UK_UTR, m.value, m,
                rawLabel = label, confidence = 0.9f
            )
        }
    }

    private fun extractUsSsn(prepared: PreparedText, found: MutableList<ExtractedField>) {
        usSsnRegex.findAll(prepared.text).forEach { m ->
            val compact = m.value.filter { it.isDigit() }
            val label = findKeywordNear(prepared.text, m.range, ssnKeywords) ?: return@forEach
            if (FieldValidators.isValidUsSsn(compact)) {
                prepared.add(
                    found, ExtractedFieldType.US_SSN, compact, m,
                    displayValue = "SSN •••• " + compact.takeLast(4),
                    rawLabel = label, confidence = 1.0f, isSensitive = true
                )
            }
        }
    }

    private fun extractUsEin(prepared: PreparedText, found: MutableList<ExtractedField>) {
        usEinRegex.findAll(prepared.text).forEach { m ->
            val label = findKeywordNear(prepared.text, m.range, einKeywords) ?: return@forEach
            prepared.add(
                found, ExtractedFieldType.US_EIN, m.value, m,
                rawLabel = label, confidence = 0.9f
            )
        }
    }

    // --- Germania --------------------------------------------------------

    private fun extractDeSteuerId(prepared: PreparedText, found: MutableList<ExtractedField>) {
        deSteuerIdRegex.findAll(prepared.text).forEach { m ->
            val label = findKeywordNear(prepared.text, m.range, steuerKeywords) ?: return@forEach
            if (FieldValidators.isValidDeSteuerId(m.value)) {
                prepared.add(
                    found, ExtractedFieldType.DE_STEUER_ID, m.value, m,
                    rawLabel = label, confidence = 1.0f
                )
            }
        }
    }

    private fun extractDeRv(prepared: PreparedText, found: MutableList<ExtractedField>) {
        deRvRegex.findAll(prepared.text).forEach { m ->
            val value = m.value.replace(" ", "").uppercase(Locale.ROOT)
            prepared.add(
                found, ExtractedFieldType.DE_RV_NUMBER, value, m,
                displayValue = maskedDisplay(value),
                confidence = 0.8f, isSensitive = true
            )
        }
    }
}
