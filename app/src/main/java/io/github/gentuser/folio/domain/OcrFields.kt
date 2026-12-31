package io.github.gentuser.folio.domain

import java.util.Locale

/**
 * Estrazione rapida di campi strutturati dal testo OCR, offline e
 * puramente regex-based (nessuna rete, nessun modello extra).
 *
 * Rileva date, importi (con flag "probabile totale" quando la riga
 * contiene una parola chiave di totale), IBAN (validati con controllo
 * mod-97) e codici fiscali italiani (validati con carattere di
 * controllo). I risultati sono dedupati per categoria + valore
 * normalizzato e conservano le coordinate nel testo sorgente, usate
 * per evidenziare le occorrenze nel testo grezzo.
 */
object OcrFields {

    enum class Category { DATE, AMOUNT, IBAN, FISCAL_CODE }

    data class Field(
        val id: String,
        val category: Category,
        /** Valore da copiare negli appunti (IBAN senza spazi). */
        val copyValue: String,
        /** Valore mostrato in chip / elenco (puo' differire da [copyValue]). */
        val displayValue: String,
        /** True se la riga dell'importo contiene una parola chiave di totale. */
        val isLikelyTotal: Boolean = false,
        /** Indice iniziale / finale (esclusivo) nel testo sorgente. */
        val start: Int,
        val end: Int
    )

    private val ibanRegex = Regex(
        """\b[A-Z]{2}\d{2}(?:[ ]?[A-Z0-9]{4}){3,7}(?:[ ]?[A-Z0-9]{1,3})?\b"""
    )
    // Candidato permissivo per il codice fiscale: Tesseract lo legge
    // spesso con spazi/dividi tra i gruppi, in minuscolo o con
    // caratteri confusi (O/0, I/1, S/5). La forma esatta (struttura,
    // omocodia e carattere di controllo) e' verificata in
    // [normalizeFiscalCodeCandidate]: un candidato che non si
    // normalizza a un codice valido viene scartato.
    private val fiscalCodeCandidateRegex = Regex(
        """(?i)(?<![A-Za-z0-9|])[A-Za-z0-9|](?:[ .\-]?[A-Za-z0-9|]){15}(?![A-Za-z0-9|])"""
    )
    private val isoDateRegex = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val numericDateRegex = Regex(
        """\b(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{4}|\d{2})\b"""
    )
    private val monthNameRegex = Regex(
        """\b(\d{1,2})\s+(gennaio|febbraio|marzo|aprile|maggio|giugno|luglio|agosto|settembre|ottobre|novembre|dicembre|january|february|march|april|may|june|july|august|september|october|november|december|janvier|février|fevrier|mars|avril|juin|juillet|août|aout|septembre|octobre|novembre|décembre|decembre|enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|octubre|noviembre|diciembre|janeiro|fevereiro|março|marco|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro|januar|februar|märz|maerz|april|mai|juni|juli|august|september|oktober|november|dezember)\s+(\d{4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val monthNames = mapOf(
        "gennaio" to 1, "january" to 1, "janvier" to 1, "enero" to 1, "janeiro" to 1, "januar" to 1,
        "febbraio" to 2, "february" to 2, "février" to 2, "fevrier" to 2, "febrero" to 2, "fevereiro" to 2, "februar" to 2,
        "marzo" to 3, "march" to 3, "mars" to 3, "marzo" to 3, "março" to 3, "marco" to 3, "märz" to 3, "maerz" to 3,
        "aprile" to 4, "april" to 4, "avril" to 4, "abril" to 4, "abril" to 4, "april" to 4,
        "maggio" to 5, "may" to 5, "mai" to 5, "mayo" to 5, "maio" to 5,
        "giugno" to 6, "june" to 6, "juin" to 6, "junio" to 6, "junho" to 6, "juni" to 6,
        "luglio" to 7, "july" to 7, "juillet" to 7, "julio" to 7, "julho" to 7, "juli" to 7,
        "agosto" to 8, "august" to 8, "août" to 8, "aout" to 8, "agosto" to 8, "agosto" to 8, "august" to 8,
        "settembre" to 9, "september" to 9, "septembre" to 9, "septiembre" to 9, "setembro" to 9, "september" to 9,
        "ottobre" to 10, "october" to 10, "octobre" to 10, "octubre" to 10, "outubro" to 10, "oktober" to 10,
        "novembre" to 11, "november" to 11, "novembre" to 11, "noviembre" to 11, "novembro" to 11, "november" to 11,
        "dicembre" to 12, "december" to 12, "décembre" to 12, "decembre" to 12, "diciembre" to 12, "dezembro" to 12, "dezember" to 12
    )
    private val amountRegex = Regex(
        """(?i)(?:(€|EUR|EURO)\s*)?(\d{1,3}(?:[.,]\d{3})*[.,]\d{2}|\d+[.,]\d{2})(?:\s*(€|EUR|EURO))?"""
    )
    private val totalKeywords = listOf(
        "totale", "total", "gesamtbetrag", "montant total", "total a pagar",
        "importo totale", "amount due", "summe", "totale da pagare"
    )

    /** Estrae i campi in ordine di apparizione nel testo. */
    fun extract(text: String): List<Field> {
        if (text.isBlank()) return emptyList()
        val found = mutableListOf<Field>()
        val seen = mutableSetOf<String>()

        fun add(category: Category, copyValue: String, displayValue: String, start: Int, end: Int, isLikelyTotal: Boolean = false) {
            val key = category.name + "|" + copyValue.uppercase(Locale.ROOT)
            if (seen.add(key)) {
                found += Field(
                    id = category.name + "-" + found.size,
                    category = category,
                    copyValue = copyValue,
                    displayValue = displayValue,
                    isLikelyTotal = isLikelyTotal,
                    start = start,
                    end = end
                )
            }
        }

        ibanRegex.findAll(text).forEach { m ->
            val compact = m.value.replace(" ", "")
            if (isValidIban(compact)) add(Category.IBAN, compact, m.value, m.range.first, m.range.last + 1)
        }
        fiscalCodeCandidateRegex.findAll(text).forEach { m ->
            val normalized = normalizeFiscalCodeCandidate(m.value)
            if (normalized != null) {
                add(Category.FISCAL_CODE, normalized, normalized, m.range.first, m.range.last + 1)
            } else {
                // Secondo livello: struttura perfetta ma carattere di
                // controllo non tornante. Su documenti reali Tesseract
                // sbaglia spesso proprio l'ultima lettera (verificato
                // su un documento reale: due codici con nome, data e
                // comune corretti ma controllo letto male). Si accetta
                // il codice com'e' stato letto solo se nelle vicinanze
                // precede l'etichetta "codice fiscale", altrimenti un
                // controllo fallito resta un rifiuto.
                val compact = m.value.filter { it != ' ' && it != '\t' && it != '.' && it != '-' }
                    .uppercase(Locale.ROOT)
                if (hasFiscalCodeStructure(compact) && hasFiscalCodeLabelBefore(text, m.range.first)) {
                    add(Category.FISCAL_CODE, compact, compact, m.range.first, m.range.last + 1)
                }
            }
        }
        isoDateRegex.findAll(text).forEach { m ->
            val (y, mo, d) = Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
            if (isValidDate(y, mo, d)) add(Category.DATE, m.value, m.value, m.range.first, m.range.last + 1)
        }
        numericDateRegex.findAll(text).forEach { m ->
            var y = m.groupValues[3].toInt()
            if (y < 100) y += if (y < 70) 2000 else 1900
            val d = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            if (isValidDate(y, mo, d)) add(Category.DATE, m.value, m.value, m.range.first, m.range.last + 1)
        }
        monthNameRegex.findAll(text).forEach { m ->
            val mo = monthNames[m.groupValues[2].lowercase(Locale.ROOT)] ?: return@forEach
            val d = m.groupValues[1].toInt()
            val y = m.groupValues[3].toInt()
            if (isValidDate(y, mo, d)) add(Category.DATE, m.value, m.value, m.range.first, m.range.last + 1)
        }
        amountRegex.findAll(text).forEach { m ->
            // Senza simbolo di valuta serve un separatore decimale con
            // 2 cifre: gia' garantito dalla regex; scarta i casi in cui
            // l'importo e' parte di una data numerica (es. 31/12/2026.00).
            val hasCurrency = m.groupValues[1].isNotBlank() || m.groupValues[3].isNotBlank()
            if (!hasCurrency) {
                val num = m.groupValues[2]
                // "31/12/2026" non matcha perche' richiede cifra dopo il
                // separatore: qui basta accettare il match come importo
                // solo se il carattere precedente non e' una cifra o '/'.
                val prev = if (m.range.first > 0) text[m.range.first - 1] else ' '
                if (prev.isDigit() || prev == '/') return@forEach
            }
            val line = text.lineOf(m.range.first)
            val isTotal = totalKeywords.any { line.lowercase(Locale.ROOT).contains(it) }
            add(Category.AMOUNT, m.value.trim(), m.value.trim(), m.range.first, m.range.last + 1, isTotal)
        }
        return found.sortedBy { it.start }
    }

    /** Valore compatto per chip di valori lunghi: prefisso e coda. */
    fun shortDisplay(field: Field): String = when (field.category) {
        Category.IBAN -> if (field.copyValue.length > 8) {
            field.copyValue.take(4) + " … " + field.copyValue.takeLast(4)
        } else field.copyValue
        Category.FISCAL_CODE -> if (field.copyValue.length > 8) {
            field.copyValue.take(4) + " … " + field.copyValue.takeLast(4)
        } else field.copyValue
        else -> field.displayValue
    }

    private fun String.lineOf(index: Int): String {
        val start = lastIndexOf('\n', (index - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val end = indexOf('\n', index).let { if (it < 0) length else it }
        return substring(start.coerceAtMost(end).coerceAtLeast(0), end.coerceAtLeast(0))
    }

    private fun isValidDate(year: Int, month: Int, day: Int): Boolean =
        year in 1900..2100 && month in 1..12 && day in 1..31

    /** Controllo IBAN ISO 13616 (mod-97 == 1) su codice senza spazi. */
    fun isValidIban(compact: String): Boolean {
        if (compact.length !in 15..34) return false
        val rearranged = compact.substring(4) + compact.substring(0, 4)
        var remainder = 0
        for (c in rearranged) {
            val numeric = when (c) {
                in '0'..'9' -> c.toString()
                in 'A'..'Z' -> ((c - 'A' + 10).toString())
                else -> return false
            }
            for (digit in numeric) remainder = (remainder * 10 + (digit - '0')) % 97
        }
        return remainder == 1
    }

    /** Lettere di omocodia -> cifra corrispondente (posizioni numeriche). */
    private val omocodiaDigits = mapOf(
        'A' to '0', 'B' to '1', 'C' to '2', 'D' to '3', 'E' to '4',
        'H' to '5', 'L' to '6', 'M' to '7', 'N' to '8', 'P' to '9'
    )
    private val monthLetters = "ABCDEHLMPRSTV"
    /** Posizioni numeriche del codice: anno (6, 7), giorno (9, 10), progressivo (12..14). */
    private val digitPositions = setOf(6, 7, 9, 10, 12, 13, 14)

    /**
     * Normalizza un candidato OCR (spazi/dividi, minuscole, caratteri
     * confusi) a un codice fiscale valido, o `null` se non si
     * normalizza. Accetta solo se struttura e carattere di controllo
     * tornano: la correzione posizionale e' applicata una sola volta
     * e il risultato corretto deve comunque validare.
     */
    fun normalizeFiscalCodeCandidate(raw: String): String? {
        val compact = raw.filter { it != ' ' && it != '\t' && it != '.' && it != '-' }
            .uppercase(Locale.ROOT)
        if (compact.length != 16) return null
        if (hasFiscalCodeStructure(compact) && isValidFiscalCode(compact)) return compact
        val corrected = correctFiscalCode(compact)
        if (corrected != compact && hasFiscalCodeStructure(corrected) && isValidFiscalCode(corrected)) {
            return corrected
        }
        return null
    }

    // Solo la frase completa: l'abbreviazione "CF" da sola e' troppo
    // generica e accetterebbe codici con controllo sbagliato.
    private val fiscalCodeLabelRegex = Regex("""(?i)codice\s+fiscale""")

    /** True se entro [LABEL_WINDOW] caratteri prima di [index] c'e' un'etichetta di codice fiscale. */
    private fun hasFiscalCodeLabelBefore(text: String, index: Int): Boolean =
        fiscalCodeLabelRegex.containsMatchIn(text.substring((index - LABEL_WINDOW).coerceAtLeast(0), index))

    private const val LABEL_WINDOW = 48

    /** Correzioni OCR per posizione: cifre in posizioni di lettera e viceversa. */
    private fun correctFiscalCode(code: String): String = buildString(code.length) {
        for ((i, c) in code.withIndex()) {
            append(if (i in digitPositions) {
                when (c) {
                    'O' -> '0'; 'I', 'L', '|' -> '1'; 'S' -> '5'
                    'B' -> '8'; 'Z' -> '2'; 'G' -> '6'
                    else -> c
                }
            } else {
                when (c) {
                    '0' -> 'O'; '1' -> 'I'; '5' -> 'S'; '8' -> 'B'
                    else -> c
                }
            })
        }
    }

    private fun hasFiscalCodeStructure(code: String): Boolean {
        if (code.length != 16) return false
        for ((i, c) in code.withIndex()) {
            val ok = when {
                i in digitPositions -> c.isDigit() || c in omocodiaDigits
                i == 8 -> c in monthLetters
                else -> c in 'A'..'Z'
            }
            if (!ok) return false
        }
        return true
    }

    /**
     * Carattere di controllo del codice fiscale italiano, con
     * supporto omocodia: le lettere di omocodia nelle posizioni
     * numeriche sono sostituite con le cifre corrispondenti prima
     * del calcolo (convenzione ufficiale); si accetta anche il
     * calcolo trattandole come lettere, perche' alcune fonti
     * applicano la sostituzione solo dopo.
     */
    fun isValidFiscalCode(code: String): Boolean {
        if (!hasFiscalCodeStructure(code)) return false
        val evenValues = mapOf(
            '0' to 0, '1' to 1, '2' to 2, '3' to 3, '4' to 4, '5' to 5, '6' to 6, '7' to 7, '8' to 8, '9' to 9,
            'A' to 0, 'B' to 1, 'C' to 2, 'D' to 3, 'E' to 4, 'F' to 5, 'G' to 6, 'H' to 7, 'I' to 8, 'J' to 9,
            'K' to 10, 'L' to 11, 'M' to 12, 'N' to 13, 'O' to 14, 'P' to 15, 'Q' to 16, 'R' to 17, 'S' to 18,
            'T' to 19, 'U' to 20, 'V' to 21, 'W' to 22, 'X' to 23, 'Y' to 24, 'Z' to 25
        )
        val oddValues = mapOf(
            '0' to 1, '1' to 0, '2' to 5, '3' to 7, '4' to 10, '5' to 12, '6' to 15, '7' to 17, '8' to 20, '9' to 21,
            'A' to 1, 'B' to 0, 'C' to 5, 'D' to 7, 'E' to 10, 'F' to 12, 'G' to 15, 'H' to 17, 'I' to 20, 'J' to 21,
            'K' to 2, 'L' to 4, 'M' to 18, 'N' to 20, 'O' to 11, 'P' to 3, 'Q' to 6, 'R' to 8, 'S' to 9,
            'T' to 13, 'U' to 16, 'V' to 19, 'W' to 22, 'X' to 25, 'Y' to 24, 'Z' to 23
        )
        fun checkChar(first15: String): Char {
            var sum = 0
            for (i in 0 until 15) {
                val v = (if (i % 2 == 0) oddValues else evenValues)[first15[i]] ?: return '\u0000'
                sum += v
            }
            return 'A' + (sum % 26)
        }
        if (checkChar(code.substring(0, 15)) == code[15]) return true
        val deOmocodia = buildString(15) {
            for ((i, c) in code.withIndex()) {
                if (i < 15) append(if (i in digitPositions) omocodiaDigits[c] ?: c else c)
            }
        }
        return deOmocodia != code.substring(0, 15) && checkChar(deOmocodia) == code[15]
    }
}
