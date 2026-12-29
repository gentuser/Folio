package io.github.gentuser.folio.data.model

import java.text.Normalizer
import java.util.Locale

/**
 * Validazione e sanitizzazione dei nomi delle aree di lavoro.
 *
 * Puro e testabile senza Android: non lancia mai eccezioni verso la UI,
 * restituisce sempre un [ValidationResult] con messaggio leggibile.
 */
object WorkspaceNameValidator {

    /** Motivo di rifiuto: la UI lo mappa su una stringa localizzata. */
    enum class ErrorReason { INVALID, DUPLICATE, FOLDER_COLLISION }

    /** Area esistente, per i controlli duplicati / collisione cartella. */
    data class ExistingWorkspace(
        val displayName: String,
        val folderName: String,
        val id: Long? = null
    )

    sealed interface ValidationResult {
        data class Valid(val displayName: String, val folderName: String) : ValidationResult
        data class Invalid(val reason: ErrorReason) : ValidationResult
    }

    private fun isAllowed(c: Char): Boolean =
        c == ' ' || c == '-' || c == '_' || Character.isLetter(c) || Character.isDigit(c)

    /**
     * Nome sicuro della cartella su disco: `trim()` + minuscolo, accenti
     * rimossi (NFD senza diacritici), spazi -> singolo `_`, solo
     * `[a-z0-9_-]` residui. Es. `"Ricette di mamma"` -> `"ricette_di_mamma"`.
     */
    fun folderNameFor(raw: String): String {
        val normalized = Normalizer.normalize(
            raw.trim().lowercase(Locale.ROOT),
            Normalizer.Form.NFD
        )
        return normalized
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex(" +"), "_")
            .filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-' }
    }

    fun validate(raw: String, existing: Collection<ExistingWorkspace>): ValidationResult {
        val displayName = raw.trim()
        if (displayName.isEmpty() || displayName.any { !isAllowed(it) }) {
            return ValidationResult.Invalid(ErrorReason.INVALID)
        }
        if (existing.any { it.displayName.trim().equals(displayName, ignoreCase = true) }) {
            return ValidationResult.Invalid(ErrorReason.DUPLICATE)
        }
        val folderName = folderNameFor(displayName)
        if (folderName.isBlank() || folderName.all { it == '_' || it == '-' }) {
            return ValidationResult.Invalid(ErrorReason.INVALID)
        }
        if (existing.any { it.folderName.equals(folderName, ignoreCase = true) }) {
            return ValidationResult.Invalid(ErrorReason.FOLDER_COLLISION)
        }
        return ValidationResult.Valid(displayName, folderName)
    }
}
