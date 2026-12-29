package io.github.gentuser.folio.data.model

/**
 * Aree di lavoro (workspaces) e tag: helper puri, testabili senza Android.
 *
 * Il nome dell'area di lavoro e' conservato in [io.github.gentuser.folio.data.local.DocumentEntity.folder]
 * e, per compatibilita', specchiato in `workspace`. I tag sono una stringa
 * separata da virgole in `DocumentEntity.tags`.
 */
object WorkspaceUtils {
    const val DEFAULT_WORKSPACE = "Generale"

    val DEFAULT_WORKSPACES = listOf("Generale", "Ricevute", "Contratti", "Note")

    /** Tag suggeriti nel dialog di salvataggio. */
    val SUGGESTED_TAGS = listOf("Fiscale", "Garanzia", "Lavoro", "Personale")

    fun normalizeWorkspace(name: String): String =
        name.trim().ifBlank { DEFAULT_WORKSPACE }

    /** Nome sicuro per una cartella su disco: alfanumerico, spazio, `_` e `-`. */
    fun sanitizeWorkspaceDir(name: String): String =
        normalizeWorkspace(name)
            .replace(Regex("[^A-Za-z0-9 _-]"), "_")
            .trim(' ', '_', '-')
            .ifBlank { DEFAULT_WORKSPACE }

    /** `" fiscale , Fiscale, lavoro "` -> `["fiscale", "lavoro"]` (dedupe case-insensitive, primo vince). */
    fun parseTags(raw: String): List<String> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<String>()
        raw.split(',', '\n').forEach { part ->
            val tag = part.trim()
            if (tag.isNotEmpty() && seen.add(tag.lowercase())) result.add(tag)
        }
        return result
    }

    fun joinTags(tags: Collection<String>): String =
        tags.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.joinToString(", ")

    fun mergeTags(existing: Collection<String>, additional: Collection<String>): List<String> =
        (existing + additional).distinctBy { it.lowercase() }

    /** Default prima (ordine canonico), poi le altre in ordine alfabetico, senza duplicati. */
    fun mergeWorkspaces(existing: Collection<String>): List<String> {
        val normalized = existing.map(::normalizeWorkspace).distinctBy { it.lowercase() }
        val defaults = DEFAULT_WORKSPACES.filter { name -> normalized.any { it.equals(name, ignoreCase = true) } }
        val rest = normalized
            .filter { name -> DEFAULT_WORKSPACES.none { it.equals(name, ignoreCase = true) } }
            .sortedBy { it.lowercase() }
        return defaults + rest
    }

    /** Elenco completo per le UI: i default sono sempre offerti, anche se vuoti. */
    fun allWorkspaces(existing: Collection<String>): List<String> =
        mergeWorkspaces(DEFAULT_WORKSPACES + existing)
}
