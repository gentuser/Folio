package io.github.gentuser.folio.data.model

import android.graphics.PointF
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt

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
 * Livelli di compressione JPEG per l'export PDF (5 tacche, slider
 * 0..4): lato lungo massimo in pixel, qualita' JPEG e stima di peso
 * per pagina. Il PDF incorpora i byte JPEG gia' compressi (stream
 * DCTDecode, vedi PdfExporter), quindi il peso finale e' pari al
 * peso dei JPEG: stime indicative su foglio A4 tipico.
 *
 * I nomi storici LIGHT/MEDIUM/ORIGINAL non sono piu' livelli attivi:
 * [fromLegacy] li mappa (LIGHT -> LOW, MEDIUM -> MEDIUM,
 * ORIGINAL -> HIGH) per eventuali valori salvati da versioni
 * precedenti; nessun DataStore/SharedPreferences li persiste oggi.
 */
enum class PdfQuality(
    val label: String,
    val jpegQuality: Int,
    val maxDimension: Int,
    val estimatedBytesPerPage: Long
) {
    LOW("Bassa", 50, 1100, 85L * 1024),
    MEDIUM_LOW("Medio-bassa", 65, 1450, 150L * 1024),
    MEDIUM("Media", 75, 1850, 260L * 1024),
    MEDIUM_HIGH("Medio-alta", 84, 2300, 420L * 1024),
    HIGH("Alta", 92, 2800, 750L * 1024);

    /** Stima del peso totale per [pageCount] pagine (media per pagina x pagine). */
    fun estimatedSizeBytes(pageCount: Int): Long =
        estimatedBytesPerPage * pageCount.coerceAtLeast(1)

    companion object {
        /** Livello per posizione dello slider (0..4), clampato ai bordi. */
        fun fromIndex(index: Int): PdfQuality =
            values().getOrElse(index.coerceIn(0, values().lastIndex)) { MEDIUM }

        /** Mappa nomi legacy (LIGHT/MEDIUM/ORIGINAL) e nuovi nomi; ignoto -> MEDIUM. */
        fun fromLegacy(name: String?): PdfQuality = when (name?.trim()?.uppercase()) {
            "LIGHT" -> LOW
            "ORIGINAL" -> HIGH
            "LOW" -> LOW
            "MEDIUM_LOW", "MEDIUMLOW" -> MEDIUM_LOW
            "MEDIUM" -> MEDIUM
            "MEDIUM_HIGH", "MEDIUMHIGH" -> MEDIUM_HIGH
            "HIGH" -> HIGH
            else -> MEDIUM
        }

        /**
         * Formato leggibile per le stime: sotto 1 MB in KB interi
         * (es. "420 KB"), da 1 MB in su in MB con 1 decimale
         * (es. "1.3 MB").
         */
        fun formatEstimate(bytes: Long): String =
            if (bytes < 1024L * 1024L) {
                "${(bytes / 1024.0).roundToInt()} KB"
            } else {
                String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            }
    }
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

        /**
         * Ordine canonico: alto-sinistra, alto-destra, basso-destra,
         * basso-sinistra. Ordinamento ANGOLARE attorno al centroide
         * (come nel rilevamento), poi rotazione a partire dal vertice
         * piu' allineato alla diagonale alto-sinistra (-135 deg). Il
         * vecchio metodo somma/differenza falliva sui quad inclinati:
         * poteva assegnare lo stesso vertice due volte e perdere un
         * angolo, facendo fallire `setPolyToPoly` al warp. (Anche
         * `min(x+y)` fallisce se TL viene trascinato molto a destra.)
         */
        fun ordered(corners: List<ScanCorner>): List<ScanCorner> {
            require(corners.size == 4) { "Occorrono esattamente 4 vertici" }
            val cx = corners.sumOf { it.x.toDouble() } / 4.0
            val cy = corners.sumOf { it.y.toDouble() } / 4.0
            val byAngle = corners.sortedBy {
                atan2(it.y.toDouble() - cy, it.x.toDouble() - cx)
            }
            val start = byAngle.indices.minByOrNull { idx ->
                var d = kotlin.math.abs(
                    atan2(byAngle[idx].y.toDouble() - cy, byAngle[idx].x.toDouble() - cx) + 3 * PI / 4.0
                )
                if (d > PI) d = 2 * PI - d
                d
            } ?: 0
            return byAngle.drop(start) + byAngle.take(start)
        }
    }
}
