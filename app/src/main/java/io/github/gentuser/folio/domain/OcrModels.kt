package io.github.gentuser.folio.domain

/**
 * Riga di testo riconosciuta da OCR, con bounding box normalizzato
 * (0f..1f, origine in alto a sinistra) rispetto alla bitmap su cui
 * il riconoscimento e' stato eseguito. La stessa normalizzazione
 * serve sia per il livello di testo invisibile nel PDF sia per
 * eventuali evidenziazioni future.
 */
data class OcrLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    /** Altezza della riga in frazione dell'altezza dell'immagine (min 0f). */
    val heightFraction: Float get() = (bottom - top).coerceAtLeast(0f)
    val widthFraction: Float get() = (right - left).coerceAtLeast(0f)
}

/** Risultato OCR di una pagina: righe in ordine di lettura + testo piatto. */
data class OcrResult(val lines: List<OcrLine>) {
    /** Testo piatto, righe unite da newline, senza righe vuote. */
    val plainText: String get() = lines.map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    val isEmpty: Boolean get() = lines.none { it.text.isNotBlank() }
}

/** Estrae solo le righe utili: testo non vuoto e box degenere scartato. */
fun List<OcrLine>.sanitizedOcrLines(): List<OcrLine> =
    filter { it.text.isNotBlank() && it.widthFraction > 0f && it.heightFraction > 0f }
