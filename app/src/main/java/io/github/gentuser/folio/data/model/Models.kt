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

/**
 * Formato selezionato dall'utente (AUTO = dedotto dalle proporzioni).
 * [aspectRatio] (larghezza/altezza in mm) e' non-null solo per i fogli
 * carta fissi: e' lui a guidare il riquadro centrato in editor.
 */
enum class PageFormat(val label: String, val aspectRatio: Float?) {
    AUTO("Auto", null),
    A4_PORTRAIT("A4 Vert.", 210f / 297f),
    A4_LANDSCAPE("A4 Orizz.", 297f / 210f),
    LETTER("Lettera", 216f / 279f),
    FREE("Libero", null),
    RECEIPT("Ricevuta", null)
}

/** Filtri della pipeline di enhancement, applicati in anteprima e in alta risoluzione. */
enum class PageFilter(val label: String) {
    ORIGINAL("Originale"),
    MAGIC("Magico"),
    BLACK_AND_WHITE("B/N"),
    GRAYSCALE("Grigio"),
    SHARPEN("Nitidezza")
}

/**
 * Livelli di compressione JPEG per l'export PDF: lato lungo massimo in
 * pixel e qualita' JPEG. Il PDF incorpora i byte JPEG gia' compressi
 * (stream DCTDecode, vedi PdfExporter), quindi il peso finale e' pari
 * al peso del JPEG: Bassa ~100-180 KB/pagina, Media ~220-400 KB,
 * Alta ~600 KB-1 MB.
 */
enum class PdfQuality(val label: String, val jpegQuality: Int, val maxDimension: Int) {
    LIGHT("Bassa", 60, 1280),
    MEDIUM("Media", 78, 2000),
    ORIGINAL("Alta", 90, 2800)
}

/**
 * Tipo di documento per la modalita' "Fronte / Retro": [aspectRatio] e'
 * larghezza/altezza reale del formato (cornice guida e composizione
 * A4), [frontBack] indica due scatti (fronte/retro, esterno/interno),
 * [firstLabel]/[secondLabel] sono le istruzioni del flusso guidato.
 */
enum class IdDocumentType(
    val label: String,
    val dimensionsLabel: String,
    val aspectRatio: Float?,
    val frontBack: Boolean,
    val firstLabel: String,
    val secondLabel: String?
) {
    CIE_PATENTE_TESSERA(
        "CIE / Patente / Tessera", "85.6 × 53.98 mm (ID-1)", 85.6f / 53.98f, true,
        "FRONTE", "RETRO"
    ),
    CI_CARTACEA(
        "CI Cartacea", "148 × 105 mm (aperta)", 148f / 105f, true,
        "ESTERNO", "INTERNO"
    ),
    PASSPORT(
        "Passaporto", "176 × 125 mm (aperto)", 176f / 125f, false,
        "pagina con foto", null
    ),
    LIBRETTO_GENERICO(
        "Libretto / Generico", "ratio 1.414:1", 297f / 210f, true,
        "FRONTE", "RETRO"
    ),
    GENERALE("Generale", "", null, false, "", null)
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
