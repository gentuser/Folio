package io.github.gentuser.folio.domain

import io.github.gentuser.folio.data.repository.DocumentRepository

/**
 * Indicizzazione OCR per la ricerca nella Home: estrae il testo dalle
 * pagine processate (`.jpg`) di un documento con Tesseract on-device e lo
 * persiste in [DocumentEntity.ocrText]. Mai bloccante per la UI: i
 * chiamanti la lanciano in background; un fallimento lascia il
 * documento marcato come tentato (ocrIndexed) per non riprovare a
 * ogni apertura.
 */
object OcrIndexer {

    /** Indice un documento; no-op se gia' indicizzato. */
    suspend fun indexDocument(repository: DocumentRepository, documentId: Long) {
        val document = repository.getDocumentById(documentId) ?: return
        if (document.ocrIndexed) return
        val text = runCatching {
            repository.getPages(documentId).sortedBy { it.pageIndex }
                .mapNotNull { page ->
                    val file = repository.resolveStoredPath(page.processedPath)
                    if (!file.exists()) null
                    else OcrManager.recognizeFile(file).plainText.takeIf { it.isNotBlank() }
                }
                .joinToString("\n")
        }.getOrDefault("")
        repository.updateOcrText(documentId, text)
        // Tag automatici da OCR, solo se l'utente non ne ha impostati.
        if (document.tags.isBlank()) {
            val suggested = AutoTags.suggestTags(text)
            if (suggested.isNotEmpty()) {
                runCatching { repository.setDocumentTags(documentId, suggested) }
            }
        }
    }

    /** Indice tutti i documenti mai elaborati (es. all'avvio della Home). */
    suspend fun indexUnindexed(repository: DocumentRepository) {
        repository.getDocumentsNeedingOcr().forEach { document ->
            runCatching { indexDocument(repository, document.id) }
        }
    }
}
