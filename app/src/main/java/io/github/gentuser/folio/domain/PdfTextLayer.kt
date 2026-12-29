package io.github.gentuser.folio.domain

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Livello di testo invisibile per PDF: costruisce il content stream
 * con rendering mode `3 Tr` (testo ne riempito ne tratteggiato), cosi'
 * il PDF resta ricercabile e selezionabile senza cambiare aspetto:
 * le pagine continuano a essere solo l'immagine JPEG.
 *
 * Funzione pura (solo java.io/java.util): testabile su JVM.
 * Il font e' Helvetica (Base 14, non da incorporare) con
 * WinAnsiEncoding; i caratteri fuori da Windows-1252 diventano '?'.
 */
object PdfTextLayer {

    /** Font usato nel livello di testo: registrato come `/F1` nelle risorse della pagina. */
    const val FONT_RESOURCE = "/F1"

    /**
     * Contenuto di testo invisibile per una pagina: le [lines] sono
     * normalizzate (0f..1f, origine alto-sinistra) alla bitmap JPEG
     * disegnata a `(imageDrawX, imageDrawY)` di dimensioni
     * `imageDrawW x imageDrawH` punti, origine PDF in basso a sinistra.
     * Ritorna un array vuoto se non c'e' nulla da scrivere.
     */
    fun buildContent(
        lines: List<OcrLine>,
        imageDrawX: Float,
        imageDrawY: Float,
        imageDrawW: Float,
        imageDrawH: Float
    ): ByteArray {
        val usable = lines.sanitizedOcrLines()
        if (usable.isEmpty()) return ByteArray(0)
        val buf = ByteArrayOutputStream()
        fun ascii(s: String) = buf.write(s.toByteArray(Charsets.US_ASCII))
        for (line in usable) {
            val x = imageDrawX + line.left * imageDrawW
            // PDF: origine in basso; la baseline va alla base del box OCR.
            val y = imageDrawY + (1f - line.bottom) * imageDrawH
            val fontSize = (line.heightFraction * imageDrawH * 0.8f).coerceIn(2f, 72f)
            ascii(
                "BT 3 Tr $FONT_RESOURCE ${fmt(fontSize)} Tf " +
                    "1 0 0 1 ${fmt(x)} ${fmt(y)} Tm ("
            )
            buf.write(encodePdfLiteral(line.text.trim()))
            ascii(") Tj ET\n")
        }
        return buf.toByteArray()
    }

    /** Literal PDF (escaped) codificato in Windows-1252; `\`, `(`, `)` sfuggiti. */
    fun encodePdfLiteral(text: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        for (ch in text) {
            when (ch) {
                '\\' -> {
                    bytes.write('\\'.code); bytes.write('\\'.code)
                }
                '(' -> {
                    bytes.write('\\'.code); bytes.write('('.code)
                }
                ')' -> {
                    bytes.write('\\'.code); bytes.write(')'.code)
                }
                '\n', '\r', '\t' -> bytes.write(' '.code)
                else -> bytes.write(winAnsiByte(ch))
            }
        }
        return bytes.toByteArray()
    }

    /** Byte WinAnsiEncoding (cp1252): ASCII + Latin-1 + punteggiatura comune; altrimenti '?'. */
    fun winAnsiByte(ch: Char): Int = when (ch) {
        '\u20AC' -> 0x80
        '\u201A' -> 0x82
        '\u201E' -> 0x84
        '\u2026' -> 0x85
        '\u2020' -> 0x86
        '\u2021' -> 0x87
        '\u2030' -> 0x88
        '\u2018' -> 0x91
        '\u2019' -> 0x92
        '\u201C' -> 0x93
        '\u201D' -> 0x94
        '\u2022' -> 0x95
        '\u2013' -> 0x96
        '\u2014' -> 0x97
        '\u2039' -> 0x8B
        '\u203A' -> 0x9E
        '\u0152' -> 0x8C
        '\u0153' -> 0x9C
        '\u2122' -> 0x99
        else -> if (ch.code in 0x20..0x7E || ch.code in 0xA0..0xFF) ch.code else '?'.code
    }

    private fun fmt(value: Float): String =
        String.format(Locale.US, "%.2f", value)
}
