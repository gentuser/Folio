package io.github.gentuser.folio.ocr.extractor

/**
 * Dato strutturato estratto da un testo OCR.
 *
 * @property type categoria del dato.
 * @property value valore normalizzato e pulito, pronto per la copia.
 * @property displayValue versione formattata o mascherata per la UI
 * (es. `SSN •••• 1234`, `IT60 … 3456`); per i tipi non sensibili e
 * non lunghi coincide con [value].
 * @property rawLabel etichetta trovata vicino al match (es. `Totale`,
 * `NIF`, `P.IVA`) o `null`.
 * @property confidence affidabilita' 0f..1f: piu' alta se validata da
 * checksum o da parola chiave contestuale.
 * @property isSensitive `true` per identificativi personali (SSN,
 * NIR, TEAM, ...): la UI puo' mascherarli.
 * @property start indice iniziale nel testo originale passato a
 * `OcrFieldExtractor.extract` (per l'evidenziazione).
 * @property end indice finale esclusivo nel testo originale.
 * @property isLikelyTotal solo per `AMOUNT`: la riga contiene una
 * parola chiave di totale.
 */
data class ExtractedField(
    val type: ExtractedFieldType,
    val value: String,
    val displayValue: String,
    val rawLabel: String? = null,
    val confidence: Float = 1.0f,
    val isSensitive: Boolean = false,
    val start: Int = -1,
    val end: Int = -1,
    val isLikelyTotal: Boolean = false
) {
    /** Chiave stabile per le liste Compose. */
    val id: String get() = "${type.name}@$start"
}
