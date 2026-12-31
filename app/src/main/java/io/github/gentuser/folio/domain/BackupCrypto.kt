package io.github.gentuser.folio.domain

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Formato `.folio`: un ZIP (manifest + righe Room + file) cifrato in
 * un unico blob con AES-256-GCM, chiave derivata dalla password con
 * PBKDF2-HMAC-SHA256. Header in chiaro: magic `FOLIO1` + salt + IV;
 * tutto il resto (incluso il nome dei file) e' cifrato, cosi' una
 * password errata o un byte alterato falliscono sempre alla verifica
 * del tag GCM, mai silenziosamente.
 *
 * Solo `javax.crypto` / `java.util.zip`: testabile su JVM. La
 * password non viene mai salvata né registrata.
 */
object BackupCrypto {

    /** Iterazioni PBKDF2 (OWASP, HMAC-SHA256). */
    const val PBKDF2_ITERATIONS = 310_000
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val GCM_TAG_BITS = 128
    const val KEY_BITS = 256

    private const val MAGIC = "FOLIO1"
    private val HEADER_SIZE = MAGIC.toByteArray(Charsets.UTF_8).size + SALT_BYTES + IV_BYTES
    private val random = SecureRandom()

    /** Solleva [IllegalArgumentException] se la password non cifra/decifra. */
    fun requireStrongPassword(password: String) {
        require(password.length >= 6) { "La password deve avere almeno 6 caratteri" }
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(
            password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS
        )
        val hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec)
        spec.clearPassword()
        return SecretKeySpec(hash.encoded, "AES")
    }

    /** Cifra [plainZip] con [password]: magic + salt + IV + ciphertext. */
    fun encrypt(plainZip: ByteArray, password: String): ByteArray {
        requireStrongPassword(password)
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plainZip)
        return ByteArrayOutputStream().also {
            it.write(MAGIC.toByteArray(Charsets.UTF_8))
            it.write(salt)
            it.write(iv)
            it.write(ciphertext)
        }.toByteArray()
    }

    /** Decifra un blob `.folio`; solleva se header, password o tag non sono validi. */
    fun decrypt(blob: ByteArray, password: String): ByteArray {
        requireStrongPassword(password)
        require(blob.size > HEADER_SIZE) { "Backup non valido: file troppo corto" }
        val header = blob.copyOfRange(0, MAGIC.length)
        require(header.contentEquals(MAGIC.toByteArray(Charsets.UTF_8))) {
            "Backup non valido: intestazione FOLIO1 assente"
        }
        val salt = blob.copyOfRange(MAGIC.length, MAGIC.length + SALT_BYTES)
        val iv = blob.copyOfRange(MAGIC.length + SALT_BYTES, HEADER_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(GCM_TAG_BITS, iv))
        // AEADBadTagException (password errata / file alterato) -> IllegalArgumentException.
        return runCatching { cipher.doFinal(blob.copyOfRange(HEADER_SIZE, blob.size)) }
            .getOrElse { throw IllegalArgumentException("Password errata o backup danneggiato", it) }
    }

    /** Crea lo ZIP in memoria da [entries] (nome -> contenuto). */
    fun zip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Legge lo ZIP [zipBytes] in memoria; solleva su ZIP malformato. */
    fun unzip(zipBytes: ByteArray): List<Pair<String, ByteArray>> {
        val result = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    result += entry.name to zip.readAllBytes()
                }
                zip.closeEntry()
            }
        }
        return result
    }

    /**
     * Percorso ZIP sicuro per un percorso relativo di `filesDir`:
     * rifiuta percorsi assoluti e `..` (zip-slip). Solleva su input
     * pericoloso: mai scrivere fuori da `filesDir` durante l'import.
     */
    fun zipEntryNameForStoredPath(storedPath: String): String {
        require(!storedPath.startsWith("/")) { "Percorso assoluto non ammesso nel backup: $storedPath" }
        val segments = storedPath.split('/')
        require(segments.none { it.isEmpty() || it == ".." || it == "." }) {
            "Percorso non sicuro nel backup: $storedPath"
        }
        return "files/$storedPath"
    }

    /** Inverso di [zipEntryNameForStoredPath]; null se non e' un file di archivio. */
    fun storedPathForZipEntry(entryName: String): String? =
        entryName.takeIf { it.startsWith("files/") }?.removePrefix("files/")
            ?.takeIf { path ->
                path.isNotBlank() && !path.startsWith("/") &&
                    path.split('/').none { it.isEmpty() || it == ".." || it == "." }
            }
}
