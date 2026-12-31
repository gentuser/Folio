package io.github.gentuser.folio.ocr.extractor

import java.util.Locale

/**
 * Validazioni matematiche (checksum) dei codici estratti: funzioni
 * pure, senza Android, testabili su JVM. Un valore che non supera il
 * suo checksum non viene mai accettato come campo estratto (salvo
 * il livello "struttura + etichetta" previsto per il Codice Fiscale,
 * gestito in `OcrFieldExtractor`).
 */
object FieldValidators {

    // --- Generici -------------------------------------------------------

    /** Luhn standard su una stringa di cifre. */
    fun luhnCheck(digits: String): Boolean {
        if (digits.isEmpty() || !digits.all { it.isDigit() }) return false
        var sum = 0
        var doubleIt = false
        for (c in digits.reversed()) {
            var d = c - '0'
            if (doubleIt) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleIt = !doubleIt
        }
        return sum % 10 == 0
    }

    /** Controllo IBAN ISO 13616 (mod-97 == 1) su codice senza spazi. */
    fun isValidIban(compact: String): Boolean {
        if (compact.length !in 15..34) return false
        if (!compact.all { it.isDigit() || it in 'A'..'Z' }) return false
        val rearranged = compact.substring(4) + compact.substring(0, 4)
        var remainder = 0
        for (c in rearranged) {
            val numeric = when (c) {
                in '0'..'9' -> c.toString()
                in 'A'..'Z' -> (c - 'A' + 10).toString()
                else -> return false
            }
            for (digit in numeric) remainder = (remainder * 10 + (digit - '0')) % 97
        }
        return remainder == 1
    }

    // --- Italia ---------------------------------------------------------

    /**
     * Partita IVA: 11 cifre, Luhn modificato italiano (doppio sulle
     * posizioni dispari contando da 1, -9 se > 9).
     */
    fun isValidItalianVat(digits: String): Boolean {
        if (digits.length != 11 || !digits.all { it.isDigit() }) return false
        var sum = 0
        for (i in 0 until 10) {
            var d = digits[i] - '0'
            if (i % 2 == 0) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return (10 - sum % 10) % 10 == digits[10] - '0'
    }

    /** Lettere di omocodia -> cifra corrispondente (posizioni numeriche). */
    private val omocodiaDigits = mapOf(
        'A' to '0', 'B' to '1', 'C' to '2', 'D' to '3', 'E' to '4',
        'H' to '5', 'L' to '6', 'M' to '7', 'N' to '8', 'P' to '9'
    )
    private val monthLetters = "ABCDEHLMPRSTV"
    /** Posizioni numeriche del Codice Fiscale: anno, giorno, progressivo. */
    private val digitPositions = setOf(6, 7, 9, 10, 12, 13, 14)

    fun hasFiscalCodeStructure(code: String): Boolean {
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

    /** Carattere di controllo del Codice Fiscale italiano, con omocodia. */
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

    /**
     * Normalizza un candidato OCR (spazi/dividi, minuscole, caratteri
     * confusi) a un Codice Fiscale valido, o `null`. La correzione
     * posizionale e' applicata una sola volta e il risultato deve
     * comunque superare il controllo.
     */
    fun normalizeItalianTaxCode(raw: String): String? {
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

    // --- Francia --------------------------------------------------------

    /**
     * NIR (Sécurité Sociale): chiave = 97 - (prime 13 cifre % 97).
     * [numeric13] deve essere gia' numerico: il chiamante converte
     * `2A` -> `19` e `2B` -> `18` nel segmento dipartimento.
     */
    fun isValidNir(numeric13: String, key: String): Boolean {
        if (numeric13.length != 13 || !numeric13.all { it.isDigit() }) return false
        if (key.length != 2 || !key.all { it.isDigit() }) return false
        return key.toInt() == 97 - (numeric13.toLong() % 97).toInt()
    }

    /** SIREN (9 cifre) e SIRET (14 cifre): Luhn standard. */
    fun isValidSiren(digits: String): Boolean = digits.length == 9 && luhnCheck(digits)
    fun isValidSiret(digits: String): Boolean = digits.length == 14 && luhnCheck(digits)

    // --- Spagna ---------------------------------------------------------

    private val dniLetters = "TRWAGMYFPDXBNJZSQVHLCKE"

    fun isValidDni(number: String, letter: Char): Boolean {
        if (number.length != 8 || !number.all { it.isDigit() }) return false
        return dniLetters[number.toLong().toInt() % 23] == letter.uppercaseChar()
    }

    /** NIE: X/Y/Z valgono 0/1/2, poi controllo come DNI. */
    fun isValidNie(prefix: Char, number: String, letter: Char): Boolean {
        val base = when (prefix.uppercaseChar()) {
            'X' -> '0'; 'Y' -> '1'; 'Z' -> '2'; else -> return false
        }
        if (number.length != 7 || !number.all { it.isDigit() }) return false
        return isValidDni(base.toString() + number, letter)
    }

    /**
     * NIF/CIF: cifra di controllo (mod 11) per tipi A/B/E/H, lettera
     * di controllo per gli altri. Pesi 6,3,2,7,6,3,2.
     */
    fun isValidCif(type: Char, digits: String, control: Char): Boolean {
        if (digits.length != 7 || !digits.all { it.isDigit() }) return false
        val weights = intArrayOf(6, 3, 2, 7, 6, 3, 2)
        val remainder = digits.indices.sumOf { (digits[it] - '0') * weights[it] } % 11
        return when (type.uppercaseChar()) {
            in "ABEH" -> control.isDigit() && control - '0' == when (remainder) {
                0 -> 0; 1 -> 1; else -> 11 - remainder
            }
            // Tabella ufficiale lettera di controllo, indicizzata da r.
            in "CDEFGIJKLMNPQRSTUVW" -> control.uppercaseChar() == "JAWXKGMVTBS"[remainder]
            else -> false
        }
    }

    /** NUSS (Seguridad Social): le ultime 2 cifre valgono le prime 10 % 97. */
    fun isValidNuss(digits12: String): Boolean {
        if (digits12.length != 12 || !digits12.all { it.isDigit() }) return false
        return digits12.substring(10).toInt() == digits12.substring(0, 10).toLong().toInt() % 97
    }

    // --- Portogallo -----------------------------------------------------

    /** NIF: modulo 11, pesi 9..2 sulle prime 8 cifre. */
    fun isValidPtNif(digits: String): Boolean {
        if (digits.length != 9 || !digits.all { it.isDigit() }) return false
        var sum = 0
        for (i in 0 until 8) sum += (digits[i] - '0') * (9 - i)
        val check = 11 - (sum % 11)
        return digits[8] - '0' == if (check >= 10) 0 else check
    }

    /**
     * NISS (Segurança Social): 11 cifre, cifra di controllo con pesi
     * fissi 3,1,3,1,... sulle prime 10 cifre e modulo 11 (risultato
     * >= 10 diventa 0), algoritmo pubblicato per la convalida NISS.
     */
    fun isValidPtNiss(digits: String): Boolean {
        if (digits.length != 11 || !digits.all { it.isDigit() }) return false
        val weights = intArrayOf(3, 1, 3, 1, 3, 1, 3, 1, 3, 1)
        val sum = weights.indices.sumOf { (digits[it] - '0') * weights[it] }
        val check = 11 - (sum % 11)
        return digits[10] - '0' == if (check >= 10) 0 else check
    }

    // --- Regno Unito / Stati Uniti -------------------------------------

    /** National Insurance number: formato e prefissi vietati. */
    fun isValidUkNino(code: String): Boolean {
        if (code.length != 9) return false
        if (!code.all { it.isDigit() || it in 'A'..'Z' }) return false
        val prefix = code.substring(0, 2)
        if (prefix in setOf("BG", "GB", "NK", "KN", "TN", "NT", "ZZ")) return false
        if (code[2] !in '0'..'9' || code[3] !in '0'..'9' || code[4] !in '0'..'9' ||
            code[5] !in '0'..'9' || code[6] !in '0'..'9' || code[7] !in '0'..'9'
        ) return false
        return code[8] in 'A'..'D'
    }

    /** SSN: esclusi gruppo 000/666/900-999, gruppo 00, seriale 0000. */
    fun isValidUsSsn(compact: String): Boolean {
        if (compact.length != 9 || !compact.all { it.isDigit() }) return false
        val area = compact.substring(0, 3).toInt()
        if (area == 0 || area == 666 || area >= 900) return false
        if (compact.substring(3, 5) == "00") return false
        return compact.substring(5) != "0000"
    }

    // --- Germania -------------------------------------------------------

    /**
     * Steuer-ID (11 cifre): ISO/IEC 7064 MOD 11,10, cifre processate
     * da destra a sinistra esclusa l'ultima (cifra di controllo).
     */
    fun isValidDeSteuerId(digits: String): Boolean {
        if (digits.length != 11 || !digits.all { it.isDigit() }) return false
        var p = 0
        for (i in digits.length - 2 downTo 0) {
            p = ((digits[i] - '0' + p) * 2) % 11
            if (p == 10) p = 0
        }
        val check = 11 - p
        return digits[10] - '0' == if (check == 10 || check == 11) 0 else check
    }
}
