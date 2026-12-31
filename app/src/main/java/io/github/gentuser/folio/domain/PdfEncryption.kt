package io.github.gentuser.folio.domain

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Cifratura PDF con lo Standard Security Handler (RC4, chiave 128 bit,
 * R=3): la stessa usata dai lettori comuni. Password utente vuota =
 * nessuna protezione (il chiamante non deve invocare questa classe).
 *
 * Funzioni pure (solo java.security / java.io): testabili su JVM.
 * Spec: ISO 32000-1, appendice B.1 (algoritmi 3.2-3.7).
 */
object PdfEncryption {

    const val KEY_BITS = 128
    const val REVISION = 3
    /** Permessi: apertura richiede la password; tutto il resto consentito. */
    const val PERMISSIONS = -4

    /** Padding standard di 32 byte (ISO 32000-1, tabella B.1). */
    private val PADDING = byteArrayOf(
        0x28, 0xBF.toByte(), 0x4E, 0x5E, 0x4E, 0x75, 0x8A.toByte(), 0x41,
        0x64, 0x00, 0x4E, 0x56, 0xFF.toByte(), 0xFA.toByte(), 0x01, 0x08,
        0x2E, 0x2E, 0x00, 0xB6.toByte(), 0xD0.toByte(), 0x68, 0x3E, 0x80.toByte(),
        0x2F, 0x0C, 0xA9.toByte(), 0xFE.toByte(), 0x64, 0x53, 0x69, 0x7A
    )

    /** Dati derivati dalla password utente: chiave, valori O e U (32 byte ciascuno). */
    data class KeyData(val passwordKey: ByteArray, val oValue: ByteArray, val uValue: ByteArray)

    fun padPassword(password: String): ByteArray {
        val raw = password.toByteArray(Charsets.ISO_8859_1)
        return ByteArray(32) { i -> if (i < raw.size) raw[i] else PADDING[i - raw.size] }
    }

    private fun md5(data: ByteArray): ByteArray =
        MessageDigest.getInstance("MD5").digest(data)

    /**
     * Chiave password (algoritmo 3.2, R=3): MD5 di padding + entry `/O`
     * + P in little-endian + primo elemento di `/ID`, poi 50 iterazioni
     * MD5 sui primi [KEY_BITS]/8 byte del digest.
     */
    fun passwordKey(userPassword: String, oValue: ByteArray, fileId: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        digest.update(padPassword(userPassword))
        digest.update(oValue)
        val pBytes = byteArrayOf(
            (PERMISSIONS and 0xFF).toByte(),
            ((PERMISSIONS shr 8) and 0xFF).toByte(),
            ((PERMISSIONS shr 16) and 0xFF).toByte(),
            ((PERMISSIONS shr 24) and 0xFF).toByte()
        )
        digest.update(pBytes)
        digest.update(fileId)
        var hash = digest.digest()
        repeat(50) {
            hash = MessageDigest.getInstance("MD5").digest(hash.copyOf(KEY_BITS / 8))
        }
        return hash.copyOf(KEY_BITS / 8)
    }

    /** Chiave owner (algoritmo 3.3, R=3): MD5 + 50 iterazioni sui primi 16 byte. */
    fun ownerKey(ownerPassword: String): ByteArray {
        var hash = md5(padPassword(ownerPassword))
        repeat(50) {
            hash = md5(hash.copyOf(KEY_BITS / 8))
        }
        return hash.copyOf(KEY_BITS / 8)
    }

    /** Valore O (algoritmo 3.5): chiave owner, poi RC4 con key XOR i (1..19). */
    fun computeOValue(ownerPassword: String, userPassword: String): ByteArray {
        val ownerKey = ownerKey(ownerPassword)
        var value = rc4(ownerKey, padPassword(userPassword))
        for (i in 1..19) {
            value = rc4(ownerKey.map { (it.toInt() xor i).toByte() }.toByteArray(), value)
        }
        return value
    }

    /**
     * Valore U (algoritmo 3.4, R=3): MD5(padding + primo elemento di `/ID`),
     * RC4 con chiave, poi key XOR i (1..19); i 16 byte finali vengono
     * riempiti a 32 con i primi byte del padding.
     */
    fun computeUValue(passwordKey: ByteArray, fileId: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        digest.update(PADDING)
        digest.update(fileId)
        var value = rc4(passwordKey, digest.digest())
        for (i in 1..19) {
            value = rc4(passwordKey.map { (it.toInt() xor i).toByte() }.toByteArray(), value)
        }
        return ByteArray(32) { i -> if (i < value.size) value[i] else PADDING[i - value.size] }
    }

    fun deriveKeyData(userPassword: String, ownerPassword: String? = null, fileId: ByteArray = ByteArray(16)): KeyData {
        val owner = ownerPassword?.takeIf { it.isNotBlank() } ?: userPassword
        val oValue = computeOValue(owner, userPassword)
        val key = passwordKey(userPassword, oValue, fileId)
        return KeyData(key, oValue, computeUValue(key, fileId))
    }

    /**
     * Chiave specifica di oggetto (algoritmo 3.1, `/V 2` / 128 bit): si
     * usa l'INTERA chiave password (16 byte), più oggetto (3 byte) e
     * generazione (2 byte) in little-endian; MD5 e primi
     * `min(16, n + 5)` byte del digest, dove `n` è la lunghezza della
     * chiave password (per 128 bit: 16 byte). Usare solo i primi 5 byte
     * della chiave e troncare a 10 è la variante `/V 1` (40 bit) e fa
     * rifiutare il file a PDFium, MuPDF e qpdf quando il dizionario
     * dichiara `/Length 128` (verificato on-device e con lettori host).
     */
    fun objectKey(passwordKey: ByteArray, objectNumber: Int, generation: Int = 0): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        digest.update(passwordKey)
        digest.update(byteArrayOf((objectNumber and 0xFF).toByte(), ((objectNumber shr 8) and 0xFF).toByte(), ((objectNumber shr 16) and 0xFF).toByte()))
        digest.update(byteArrayOf((generation and 0xFF).toByte(), ((generation shr 8) and 0xFF).toByte()))
        return digest.digest().copyOf(minOf(16, passwordKey.size + 5))
    }

    /** RC4 (algoritmo 3.6): cifratura e decifratura sono la stessa operazione. */
    fun rc4(key: ByteArray, data: ByteArray): ByteArray {
        require(key.isNotEmpty()) { "Chiave RC4 vuota" }
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val tmp = s[i]; s[i] = s[j]; s[j] = tmp
        }
        val out = ByteArrayOutputStream(data.size)
        var a = 0
        var b = 0
        for (byte in data) {
            a = (a + 1) and 0xFF
            b = (b + s[a]) and 0xFF
            val tmp = s[a]; s[a] = s[b]; s[b] = tmp
            val k = s[(s[a] + s[b]) and 0xFF]
            out.write((byte.toInt() xor k) and 0xFF)
        }
        return out.toByteArray()
    }

    /** Identificatore file casuale (16 byte) per il trailer `/ID`. */
    fun randomFileId(): ByteArray {
        val uuid = UUID.randomUUID()
        val bytes = ByteArray(16)
        val hi = uuid.mostSignificantBits
        val lo = uuid.leastSignificantBits
        for (i in 0 until 8) bytes[i] = (hi shr (56 - 8 * i)).toByte()
        for (i in 0 until 8) bytes[8 + i] = (lo shr (56 - 8 * i)).toByte()
        return bytes
    }

    /** Esadecimale minuscolo per stringhe `/ID`, `/O`, `/U`. */
    fun hexOf(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
