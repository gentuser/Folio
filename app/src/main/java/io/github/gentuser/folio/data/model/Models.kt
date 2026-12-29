package io.github.gentuser.folio.data.model

import android.graphics.PointF

/** Orientamento risolto di una singola pagina (mai assunto dal documento intero). */
enum class DocumentOrientation {
    PORTRAIT,
    LANDSCAPE;

    companion object {
        /** Regola di default: altezza >= larghezza -> verticale, altrimenti orizzontale. */
        fun fromAspect(width: Int, height: Int): DocumentOrientation =
            if (height >= width) PORTRAIT else LANDSCAPE

        fun fromAspect(width: Float, height: Float): DocumentOrientation =
            if (height >= width) PORTRAIT else LANDSCAPE
    }
}

/** Formato selezionato dall'utente (AUTO = dedotto dalle proporzioni). */
enum class PageFormat(val label: String) {
    AUTO("Auto"),
    A4_PORTRAIT("A4 Vert."),
    A4_LANDSCAPE("A4 Orizz."),
    LETTER("Lettera"),
    FREE("Libero"),
    RECEIPT("Ricevuta")
}

/** Filtri della pipeline di enhancement, applicati in anteprima e in alta risoluzione. */
enum class PageFilter(val label: String) {
    ORIGINAL("Originale"),
    MAGIC("Magico"),
    BLACK_AND_WHITE("B/N"),
    GRAYSCALE("Grigio"),
    SHARPEN("Nitidezza")
}

/** Livelli di compressione JPEG per l'export PDF. */
enum class PdfQuality(val label: String, val jpegQuality: Int, val maxDimension: Int?) {
    LIGHT("Bassa", 60, 1400),
    MEDIUM("Media", 85, 2000),
    ORIGINAL("Alta", 100, null)
}

/**
 * Vertice di un quadrilatero in coordinate normalizzate [0,1] rispetto
 * alle dimensioni dell'immagine sorgente. Usato per i drag Compose e per
 * la conversione in PointF assoluti prima della trasformazione prospettica.
 */
data class ScanCorner(val x: Float, val y: Float) {
    fun toPointF(bitmapWidth: Int, bitmapHeight: Int): PointF =
        PointF(x * bitmapWidth, y * bitmapHeight)

    companion object {
        fun defaultInset(inset: Float = 0.05f): List<ScanCorner> = listOf(
            ScanCorner(inset, inset),
            ScanCorner(1f - inset, inset),
            ScanCorner(1f - inset, 1f - inset),
            ScanCorner(inset, 1f - inset)
        )

        /** Ordine canonico: alto-sinistra, alto-destra, basso-destra, basso-sinistra. */
        fun ordered(corners: List<ScanCorner>): List<ScanCorner> {
            require(corners.size == 4) { "Occorrono esattamente 4 vertici" }
            val topLeft = corners.minBy { it.x + it.y }
            val bottomRight = corners.maxBy { it.x + it.y }
            val topRight = corners.maxBy { it.x - it.y }
            val bottomLeft = corners.minBy { it.x - it.y }
            return listOf(topLeft, topRight, bottomRight, bottomLeft)
        }
    }
}
