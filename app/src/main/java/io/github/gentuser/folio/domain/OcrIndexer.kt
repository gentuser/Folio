package io.github.gentuser.folio.domain

import io.github.gentuser.folio.data.repository.DocumentRepository

/**
 * Indicizzazione OCR per la ricerca nella Home: estrae il testo dalle
 * pagine processate (`.jpg`) di un documento con Tesseract on-device e lo
 * persiste in [DocumentEntity.ocrText]. Mai bloccante per la UI: i
 * chiamanti la lanciano in background; un fallimento lascia il
 * documento marcato come tentato (ocrIndexed) per non riprovare a
 * ogni apertura.
 *
 * Eccezione: senza modelli `tessdata` l'OCR restituisce sempre vuoto
 * per design, quindi NON si marca il documento come indicizzato:
 * quando i modelli saranno disponibili (estrazione da assets o copia
 * manuale) il documento va riprovato. Per lo stesso motivo un
 * documento gia' marcato ma con `ocrText` vuoto (indicizzato in una
 * build senza modelli) viene riprovato finche' i modelli esistono.
 */
object OcrIndexer {

    /** Indice un documento; no-op se gia' indicizzato con testo. */
    suspend fun indexDocument(repository: DocumentRepository, documentId: Long) {
        val document = repository.getDocumentById(documentId) ?: return
        if (document.ocrIndexed && document.ocrText.isNotBlank()) return
        // Senza modelli il risultato sarebbe vuoto per definizione:
        // non consumare il tentativo (ocrIndexed resterebbe 0).
        if (!OcrManager.hasModels()) return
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
            val suggested = AutoTags.suggestTags(text, java.util.Locale.getDefault().toLanguageTag())
            if (suggested.isNotEmpty()) {
                runCatching { repository.setDocumentTags(documentId, suggested) }
            }
        }
    }

    /** Indice tutti i documenti mai elaborati (es. all'avvio della Home). */
    suspend fun indexUnindexed(repository: DocumentRepository) {
        if (!OcrManager.hasModels()) return
        repository.getDocumentsNeedingOcr().forEach { document ->
            runCatching { indexDocument(repository, document.id) }
        }
    }
}
