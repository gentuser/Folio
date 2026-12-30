package io.github.gentuser.folio.domain

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.ScanCorner
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Pipeline di elaborazione immagini, nativa Android (nessuna dipendenza pesante).
 *
 * Flusso canonico: decode sampled -> warp prospettico -> filtro -> regolazioni
 * manuali -> salvataggio JPEG. I filtri girano su bitmap ridimensionata in
 * anteprima (max 1200-1600 px) e a piena risoluzione solo al salvataggio.
 *
 * Le funzioni pure (orientamento, dimensioni target, soglia adattiva, ordinamento
 * vertici) sono separate dal Bitmap per essere testabili su JVM.
 */
object ImageProcessor {

    const val PREVIEW_MAX_DIMENSION = 1280
    const val FULL_RES_MAX_DIMENSION = 4000
    const val DETECTION_MAX_DIMENSION = 600
    private const val DPI = 200
    /** Peso della versione migliorata nel blend finale di [applyMagicEnhance]. */
    private const val MAGIC_BLEND = 0.55f

    // ------------------------------------------------------------------
    // Orientamento e dimensioni target
    // ------------------------------------------------------------------

    /** Auto-orientamento di default: altezza >= larghezza -> verticale (A4 portrait). */
    fun detectDocumentOrientation(width: Int, height: Int): DocumentOrientation =
        DocumentOrientation.fromAspect(width, height)

    /** Risolve il formato selezionato in un orientamento concreto. */
    fun resolveOrientation(format: PageFormat, width: Int, height: Int): DocumentOrientation =
        when (format) {
            PageFormat.A4_PORTRAIT -> DocumentOrientation.PORTRAIT
            PageFormat.A4_LANDSCAPE -> DocumentOrientation.LANDSCAPE
            PageFormat.AUTO, PageFormat.LETTER, PageFormat.FREE, PageFormat.RECEIPT ->
                detectDocumentOrientation(width, height)
        }

    /**
     * Dimensioni target in pixel per il formato risolto, a [DPI] dpi.
     * A4 210x297 mm -> 1654x2339; Lettera 215.9x279.4 mm -> 1700x2200;
     * Ricevuta 80 mm di larghezza; Libero mantiene l'aspetto dell'immagine.
     */
    fun targetPixelSize(
        format: PageFormat,
        orientation: DocumentOrientation,
        bitmapWidth: Int,
        bitmapHeight: Int
    ): Pair<Int, Int> = when (format) {
        PageFormat.A4_PORTRAIT, PageFormat.AUTO -> {
            // AUTO e' gia' stato risolto in orientation dal chiamante;
            // qui AUTO viene trattato come A4 (comportamento documentato).
            if (orientation == DocumentOrientation.PORTRAIT) 1654 to 2339 else 2339 to 1654
        }
        PageFormat.A4_LANDSCAPE -> 2339 to 1654
        PageFormat.LETTER -> if (orientation == DocumentOrientation.PORTRAIT) 1700 to 2200
        else 2200 to 1700
        PageFormat.RECEIPT -> {
            val width = 630 // 80 mm @ 200 dpi
            val aspect = if (bitmapWidth > 0) bitmapHeight.toFloat() / bitmapWidth else 3.7f
            width to (width * aspect).roundToInt().coerceIn(800, 3150)
        }
        PageFormat.FREE -> {
            val maxDim = FULL_RES_MAX_DIMENSION
            val scale = min(1f, maxDim.toFloat() / max(bitmapWidth, bitmapHeight))
            (bitmapWidth * scale).roundToInt().coerceAtLeast(1) to
                (bitmapHeight * scale).roundToInt().coerceAtLeast(1)
        }
    }

    // ------------------------------------------------------------------
    // Trasformazione prospettica
    // ------------------------------------------------------------------

    /**
     * Ordina 4 punti assoluti in tl, tr, br, bl: angolo attorno al
     * centroide (come [ScanCorner.ordered]), poi rotazione al vertice
     * piu' allineato alla diagonale alto-sinistra (-135 deg). Il
     * metodo somma/differenza falliva sui quad inclinati (vertice
     * duplicato, angolo perso).
     */
    fun orderCorners(points: Array<PointF>): Array<PointF> {
        require(points.size == 4) { "Occorrono esattamente 4 vertici" }
        val cx = points.sumOf { it.x.toDouble() } / 4.0
        val cy = points.sumOf { it.y.toDouble() } / 4.0
        val byAngle = points.sortedBy { atan2(it.y.toDouble() - cy, it.x.toDouble() - cx) }
        val start = byAngle.indices.minByOrNull { idx ->
            var d = abs(atan2(byAngle[idx].y.toDouble() - cy, byAngle[idx].x.toDouble() - cx) + 3 * PI / 4.0)
            if (d > PI) d = 2 * PI - d
            d
        } ?: 0
        return (byAngle.drop(start) + byAngle.take(start)).toTypedArray()
    }

    /**
     * Warp prospettico con [Matrix.setPolyToPoly] da quadrilatero arbitrario
     * a rettangolo [outputWidth]x[outputHeight]. I vertici vanno forniti in
     * ordine tl, tr, br, bl (sono riordinati internamente per sicurezza).
     */
    fun applyPerspectiveTransform(
        bitmap: Bitmap,
        corners: Array<PointF>,
        outputWidth: Int,
        outputHeight: Int
    ): Bitmap {
        require(corners.size == 4) { "Occorrono esattamente 4 vertici" }
        val src = orderCorners(corners)
        val dst = arrayOf(
            PointF(0f, 0f),
            PointF(outputWidth.toFloat(), 0f),
            PointF(outputWidth.toFloat(), outputHeight.toFloat()),
            PointF(0f, outputHeight.toFloat())
        )
        // API Android: setPolyToPoly(float[], offset, float[], offset, count)
        fun pointsToFloatArray(points: Array<PointF>): FloatArray =
            FloatArray(points.size * 2) { i ->
                if (i % 2 == 0) points[i / 2].x else points[i / 2].y
            }
        val matrix = Matrix()
        check(matrix.setPolyToPoly(pointsToFloatArray(src), 0, pointsToFloatArray(dst), 0, 4)) {
            "setPolyToPoly fallito"
        }
        val result = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint().apply { isFilterBitmap = true; isAntiAlias = true }
        canvas.drawBitmap(bitmap, matrix, paint)
        return result
    }

    /**
     * Dimensioni di output che preservano l'aspetto del quad di ritaglio
     * (AUTO / LIBERO), lato lungo entro [FULL_RES_MAX_DIMENSION].
     */
    fun autoPixelSize(quadAspect: Float, maxDimension: Int = FULL_RES_MAX_DIMENSION): Pair<Int, Int> {
        val aspect = if (quadAspect > 0f) quadAspect else 1f
        return if (aspect >= 1f) {
            maxDimension to (maxDimension / aspect).roundToInt().coerceAtLeast(1)
        } else {
            (maxDimension * aspect).roundToInt().coerceAtLeast(1) to maxDimension
        }
    }

    /**
     * Warp da vertici normalizzati, preservando SEMPRE le proporzioni
     * del quad di ritaglio (orientamento derivato dal quad, non dal
     * formato). Il formato non stira mai l'immagine: agisce solo in
     * fase di esportazione PDF, dove la pagina viene centrata e
     * adattata (`fit`) all'immagine ritagliata (vedi PdfExporter).
     * Il parametro [format] e' mantenuto per compatibilita' di firma.
     */
    @Suppress("UNUSED_PARAMETER")
    fun warpToFormat(
        bitmap: Bitmap,
        corners: List<ScanCorner>,
        format: PageFormat,
        maxDimension: Int = FULL_RES_MAX_DIMENSION
    ): Pair<Bitmap, DocumentOrientation> {
        // setPolyToPoly richiede un quadrilatero sorgente strettamente
        // convesso: un quad concavo (angolo trascinato "dentro") farebbe
        // fallire il salvataggio. Difesa in profondita': sanare nel
        // rettangolo circoscrivente invece di perdere la pagina.
        val safeCorners = if (isStrictlyConvex(corners)) corners else toBoundingRect(corners)
        val ordered = ScanCorner.ordered(safeCorners)
        val points = ordered.map { it.toPointF(bitmap.width, bitmap.height) }.toTypedArray()
        val quadWidthPx = (points.maxOf { it.x } - points.minOf { it.x }).coerceAtLeast(1f)
        val quadHeightPx = (points.maxOf { it.y } - points.minOf { it.y }).coerceAtLeast(1f)
        val orientation = detectDocumentOrientation(quadWidthPx.roundToInt(), quadHeightPx.roundToInt())
        val (outW, outH) = autoPixelSize(quadWidthPx / quadHeightPx, maxDimension)
        return applyPerspectiveTransform(bitmap, points, outW, outH) to orientation
    }

    /**
     * True se il quad in ordine TL, TR, BR, BL e' strettamente
     * convesso: tutti i prodotti vettoriali tra lati consecutivi
     * hanno lo stesso segno e non sono degeneri (collineari).
     * E' la condizione che `Matrix.setPolyToPoly` richiede.
     */
    fun isStrictlyConvex(corners: List<ScanCorner>): Boolean {
        if (corners.size != 4) return false
        var sign = 0
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            val c = corners[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (kotlin.math.abs(cross) < 1e-6f) return false
            val thisSign = if (cross > 0f) 1 else -1
            if (sign == 0) sign = thisSign else if (thisSign != sign) return false
        }
        return true
    }

    // ------------------------------------------------------------------
    // Drag rigido degli angoli / lati (puri, testabili su JVM)
    // Vertici in ordine TL(0), TR(1), BR(2), BL(3). Lati: 0 Top, 1 Right,
    // 2 Bottom, 3 Left. In modalita' Ritaglio un angolo sposta i due lati
    // adiacenti (rettangolo assiale) e un lato sposta solo i suoi vertici;
    // in modalita' Prospettiva solo i 4 angoli sono liberi ([moveCornerFree]).
    // ------------------------------------------------------------------

    /** Rettangolo assiale circoscrivente del quad (min/max per asse):
     *  usato quando si torna da Prospettiva a Ritaglio e per sanare
     *  rilevamenti inclinati in modalita' rettangolare. */
    fun toBoundingRect(corners: List<ScanCorner>): List<ScanCorner> {
        require(corners.size == 4) { "Occorrono esattamente 4 vertici" }
        val left = minOf(corners[0].x, corners[3].x)
        val right = maxOf(corners[1].x, corners[2].x)
        val top = minOf(corners[0].y, corners[1].y)
        val bottom = maxOf(corners[2].y, corners[3].y)
        return listOf(
            ScanCorner(left, top),
            ScanCorner(right, top),
            ScanCorner(right, bottom),
            ScanCorner(left, bottom)
        )
    }

    /**
     * Modalita' Prospettiva: sposta SOLO il vertice [index] verso
     * [candidate] (gli altri 3 restano fissi), per appoggiare il
     * poligono sui bordi del foglio anche se la fotocamera non era
     * parallela al piano. Clampa in [0,1], mantiene
     * [MIN_OPPOSITE_SIDE_SEPARATION] tra i lati opposti e, soprattutto,
     * rifiuta (restituendo i vertici invariati) ogni posizione che
     * renderebbe il quad non strettamente convesso: `setPolyToPoly`
     * fallirebbe al salvataggio. L'angolo resta quindi all'ultima
     * posizione valida finche' il dito non torna in un'area valida.
     * Il warp prospettico avviene al salvataggio ([warpToFormat]).
     */
    fun moveCornerFree(corners: List<ScanCorner>, index: Int, candidate: ScanCorner): List<ScanCorner> {
        require(corners.size == 4) { "Occorrono esattamente 4 vertici" }
        require(index in 0..3) { "Indice vertice non valido: $index" }
        val updated = corners.toMutableList()
        var x = candidate.x.coerceIn(0f, 1f)
        var y = candidate.y.coerceIn(0f, 1f)
        when (index) {
            0, 3 -> x = min(x, minOf(corners[1].x, corners[2].x) - MIN_OPPOSITE_SIDE_SEPARATION)
            1, 2 -> x = max(x, maxOf(corners[0].x, corners[3].x) + MIN_OPPOSITE_SIDE_SEPARATION)
        }
        when (index) {
            0, 1 -> y = min(y, minOf(corners[2].y, corners[3].y) - MIN_OPPOSITE_SIDE_SEPARATION)
            2, 3 -> y = max(y, maxOf(corners[0].y, corners[1].y) + MIN_OPPOSITE_SIDE_SEPARATION)
        }
        updated[index] = ScanCorner(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
        return if (isStrictlyConvex(updated)) updated else corners
    }

    /** Distanza minima tra lati opposti, in coordinate normalizzate. */
    const val MIN_OPPOSITE_SIDE_SEPARATION = 0.15f

    private val edgeEndpoints = listOf(0 to 1, 1 to 2, 3 to 2, 0 to 3)

    /**
     * Trascina l'angolo [index] verso [candidate] mantenendo un
     * rettangolo assiale: l'angolo sposta ENTRAMBI i lati adiacenti
     * (TL -> lato sinistro e superiore, TR -> destro e superiore,
     * BR -> destro e inferiore, BL -> sinistro e inferiore), quindi
     * gli altri due angoli si muovono di conseguenza e i lati opposti
     * restano paralleli e uguali. Nessuna prospettiva: il ritaglio e'
     * sempre un rettangolo. Se il quad corrente e' inclinato (es. da
     * "Rileva foglio"), viene convertito nel suo rettangolo
     * circoscrivente (min/max) prima di applicare lo spostamento.
     * [MIN_OPPOSITE_SIDE_SEPARATION] tra lati opposti e clamp in [0,1].
     */
    fun moveCorner(corners: List<ScanCorner>, index: Int, candidate: ScanCorner): List<ScanCorner> {
        require(corners.size == 4) { "Occorrono esattamente 4 vertici" }
        require(index in 0..3) { "Indice vertice non valido: $index" }
        var left = minOf(corners[0].x, corners[3].x)
        var right = maxOf(corners[1].x, corners[2].x)
        var top = minOf(corners[0].y, corners[1].y)
        var bottom = maxOf(corners[2].y, corners[3].y)
        fun clampBound(value: Float, lo: Float, hi: Float, fallback: Float): Float =
            if (hi < lo) fallback else value.coerceIn(lo, hi)
        when (index) {
            0 -> { // TL: sinistro + superiore
                left = clampBound(candidate.x, 0f, right - MIN_OPPOSITE_SIDE_SEPARATION, left)
                top = clampBound(candidate.y, 0f, bottom - MIN_OPPOSITE_SIDE_SEPARATION, top)
            }
            1 -> { // TR: destro + superiore
                right = clampBound(candidate.x, left + MIN_OPPOSITE_SIDE_SEPARATION, 1f, right)
                top = clampBound(candidate.y, 0f, bottom - MIN_OPPOSITE_SIDE_SEPARATION, top)
            }
            2 -> { // BR: destro + inferiore
                right = clampBound(candidate.x, left + MIN_OPPOSITE_SIDE_SEPARATION, 1f, right)
                bottom = clampBound(candidate.y, top + MIN_OPPOSITE_SIDE_SEPARATION, 1f, bottom)
            }
            3 -> { // BL: sinistro + inferiore
                left = clampBound(candidate.x, 0f, right - MIN_OPPOSITE_SIDE_SEPARATION, left)
                bottom = clampBound(candidate.y, top + MIN_OPPOSITE_SIDE_SEPARATION, 1f, bottom)
            }
        }
        return listOf(
            ScanCorner(left, top),
            ScanCorner(right, top),
            ScanCorner(right, bottom),
            ScanCorner(left, bottom)
        )
    }

    /**
     * Sposta un intero lato di ([deltaX], [deltaY]) ma in modo rigido:
     * i lati verticali (Left/Right) modificano solo `x`, quelli orizzontali
     * (Top/Bottom) solo `y`. Le coordinate trasversali dei due vertici e
     * gli altri due vertici restano assolutamente identici. Il delta e'
     * clampato in [0,1] e per mantenere [MIN_OPPOSITE_SIDE_SEPARATION]
     * tra i lati opposti.
     */
    fun moveEdge(
        corners: List<ScanCorner>,
        edgeIndex: Int,
        deltaX: Float,
        deltaY: Float
    ): List<ScanCorner> {
        require(corners.size == 4) { "Occorrono esattamente 4 vertici" }
        require(edgeIndex in 0..3) { "Indice lato non valido: $edgeIndex" }
        val (aIndex, bIndex) = edgeEndpoints[edgeIndex]
        val moving = listOf(corners[aIndex], corners[bIndex])
        val opposite = corners.filterIndexed { i, _ -> i != aIndex && i != bIndex }
        val updated = corners.toMutableList()
        if (edgeIndex == 1 || edgeIndex == 3) {
            // Verticale: solo x.
            val lo = if (edgeIndex == 3) {
                -moving.minOf { it.x }
            } else {
                (opposite.maxOf { it.x } + MIN_OPPOSITE_SIDE_SEPARATION) - moving.minOf { it.x }
            }
            val hi = if (edgeIndex == 3) {
                (opposite.minOf { it.x } - MIN_OPPOSITE_SIDE_SEPARATION) - moving.maxOf { it.x }
            } else {
                1f - moving.maxOf { it.x }
            }
            val clamped = if (lo <= hi) deltaX.coerceIn(lo, hi)
            else deltaX.coerceIn(-moving.minOf { it.x }, 1f - moving.maxOf { it.x })
            updated[aIndex] = corners[aIndex].copy(x = (corners[aIndex].x + clamped).coerceIn(0f, 1f))
            updated[bIndex] = corners[bIndex].copy(x = (corners[bIndex].x + clamped).coerceIn(0f, 1f))
        } else {
            // Orizzontale: solo y.
            val lo = if (edgeIndex == 0) {
                -moving.minOf { it.y }
            } else {
                (opposite.maxOf { it.y } + MIN_OPPOSITE_SIDE_SEPARATION) - moving.minOf { it.y }
            }
            val hi = if (edgeIndex == 0) {
                (opposite.minOf { it.y } - MIN_OPPOSITE_SIDE_SEPARATION) - moving.maxOf { it.y }
            } else {
                1f - moving.maxOf { it.y }
            }
            val clamped = if (lo <= hi) deltaY.coerceIn(lo, hi)
            else deltaY.coerceIn(-moving.minOf { it.y }, 1f - moving.maxOf { it.y })
            updated[aIndex] = corners[aIndex].copy(y = (corners[aIndex].y + clamped).coerceIn(0f, 1f))
            updated[bIndex] = corners[bIndex].copy(y = (corners[bIndex].y + clamped).coerceIn(0f, 1f))
        }
        return updated
    }

    /**
     * Rilevamento automatico dei bordi su bitmap ridimensionata
     * (lato lungo <= [DETECTION_MAX_DIMENSION], ~600px):
     * 1. sfocatura box (raggio 3) sui pixel, per fondere scritte e
     *    riquadri interni, poi mappa dei gradienti Sobel combinando
     *    luminanza e crominanza (max-min dei canali): un foglio bianco
     *    su tavolo giallo/legno si distingue anche dove la sola
     *    luminosita' e' simile;
     * 2. soglia di Otsu + chiusura morfologica e sfocatura 3x3 per unire
     *    interruzioni dei bordi da ombre o sovraesposizione;
     * 3. contorno (componente connessa di bordo) piu' grande, hull convesso
     *    e approssimazione a 4 vertici estremi;
     * 4. validazione: area del quadrilatero tra 45% e 96% dell'immagine
     *    (gli interni di testo vengono scartati) e quadrilatero convesso
     *    con lati non degeneri. Fallback: maschera luminosita'/bassa
     *    saturazione (foglio chiaro vs tavolo); vince il candidato di
     *    area maggiore. In caso di fallimento `detectCornersOrNull`
     *    ritorna `null` e `autoDetectCorners` usa un rettangolo rientrato
     *    del 6% rispetto ai bordi.
     */
    /**
     * Rilevamento su richiesta dei 4 angoli inclinati del foglio
     * (pulsante "Rileva foglio"). Ritorna `null` se non viene trovato un
     * quadrilatero valido (convesso, area 45-96%, lati non degeneri):
     * il chiamante deve mantenere i vertici correnti.
     */
    fun detectDocumentCorners(bitmap: Bitmap): List<ScanCorner>? = detectCornersOrNull(bitmap)

    /** Come [detectDocumentCorners], ma con fallback al rettangolo rientrato del 6%. */
    fun autoDetectCorners(bitmap: Bitmap): List<ScanCorner> =
        detectCornersOrNull(bitmap) ?: defaultCorners()

    /**
     * Rilevamento stretto per tessere fronte/retro, da applicare sul
     * SOLO ritaglio della cornice guida: il quadrilatero deve coprire
     * oltre il 65% dell'area e avere angoli quasi retti (75°–105°).
     * Ritorna `null` se non e' sicuro: il chiamante usa il ritaglio
     * dritto con inset, mai un quad azzardato.
     */
    fun detectCardCorners(bitmap: Bitmap): List<ScanCorner>? = detectCornersOrNull(
        bitmap, minAreaFraction = 0.65, maxAreaFraction = 0.96,
        minAngleDegrees = 75.0, maxAngleDegrees = 105.0
    )

    private fun detectCornersOrNull(
        bitmap: Bitmap,
        minAreaFraction: Double = 0.40,
        maxAreaFraction: Double = 0.96,
        minAngleDegrees: Double = 65.0,
        maxAngleDegrees: Double = 115.0
    ): List<ScanCorner>? {
        val scale = min(1f, DETECTION_MAX_DIMENSION.toFloat() / max(bitmap.width, bitmap.height))
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        return try {
            val w = small.width
            val h = small.height
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            // Blur pesante PRIMA dei gradienti (due passate raggio 3):
            // pieghe, ombre e scritte interne si dissolvono, resta solo
            // il forte salto di contrasto al bordo del foglio sul tavolo.
            // Anche la segmentazione per luminosita' usa i pixel sfumati.
            val blurredPixels = boxBlurPixels(
                boxBlurPixels(pixels, w, h, radius = 3), w, h, radius = 3
            )
            val gradient = gradientMagnitudes(blurredPixels, w, h)
            val threshold = otsuThreshold(gradient)
            val candidates = mutableListOf<List<ScanCorner>>()
            if (threshold > 0f) {
                var mask = BooleanArray(w * h) { gradient[it] >= threshold }
                mask = morphologicalClose(mask, w, h, iterations = 2)
                val blurred = boxBlur3x3(mask, w, h)
                mask = morphologicalClose(
                    BooleanArray(w * h) { blurred[it] >= 0.35f }, w, h, iterations = 1
                )
                quadFromMask(mask, w, h, minAreaFraction, maxAreaFraction, minAngleDegrees, maxAngleDegrees)
                    ?.let { candidates += it }
            }
            // Fallback indipendente: il foglio e' chiaro e a bassa
            // saturazione rispetto al tavolo. Chiusura morfologica sulla
            // maschera per cancellare pieghe/ombre interne. Se entrambi
            // i metodi danno un candidato valido vince quello con area
            // maggiore (il bordo esterno, non un riquadro interno).
            val sheet = morphologicalClose(
                sheetMask(blurredPixels, w, h), w, h, iterations = 2
            )
            quadFromMask(sheet, w, h, minAreaFraction, maxAreaFraction, minAngleDegrees, maxAngleDegrees)
                ?.let { candidates += it }
            candidates.maxByOrNull { quadAreaFraction(it, w, h) }
        } catch (e: Exception) {
            null
        } finally {
            if (small !== bitmap) small.recycle()
        }
    }

    /**
     * Quadrilatero normalizzato dal bordo della componente connessa
     * piu' grande di [mask], oppure `null` se non valida: area entro
     * [minAreaFraction]–[maxAreaFraction] dell'immagine, convesso,
     * angoli interni entro [minAngleDegrees]–[maxAngleDegrees], lati
     * non degeneri. Il controllo geometrico scarta fogli "pieni"
     * errati e quad auto-intersecanti quando il foglio riempie
     * l'inquadratura.
     */
    private fun quadFromMask(
        mask: BooleanArray,
        width: Int,
        height: Int,
        minAreaFraction: Double = 0.40,
        maxAreaFraction: Double = 0.96,
        minAngleDegrees: Double = 65.0,
        maxAngleDegrees: Double = 115.0
    ): List<ScanCorner>? {
        val component = largestConnectedComponent(mask, width, height) ?: return null
        if (component.count { it } < 0.003f * width * height) return null
        val boundary = ArrayList<DetectionPoint>()
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (!component[y * width + x]) continue
                val onEdge = x == 0 || !component[y * width + x - 1] ||
                    x == width - 1 || !component[y * width + x + 1] ||
                    y == 0 || !component[(y - 1) * width + x] ||
                    y == height - 1 || !component[(y + 1) * width + x]
                if (onEdge) boundary += DetectionPoint(x.toDouble(), y.toDouble())
            }
        }
        if (boundary.size < 4) return null
        val hull = convexHull(boundary)
        if (hull.size < 4) return null
        val quad = if (hull.size == 4) hull else approxQuadFromHull(hull) ?: return null
        val areaFraction = polygonArea(quad) / (width.toDouble() * height.toDouble())
        if (areaFraction < minAreaFraction || areaFraction > maxAreaFraction) return null
        val orderedByAngle =
            quad.sortedBy { atan2(it.y - quadCentroidY(quad), it.x - quadCentroidX(quad)) }
        if (!isConvex(orderedByAngle)) return null
        if (!quadAnglesPlausible(orderedByAngle, minAngleDegrees, maxAngleDegrees)) return null
        val minEdge = minOf(
            distance(orderedByAngle[0], orderedByAngle[1]),
            distance(orderedByAngle[1], orderedByAngle[2]),
            distance(orderedByAngle[2], orderedByAngle[3]),
            distance(orderedByAngle[3], orderedByAngle[0])
        )
        if (minEdge < min(width, height) * 0.10) return null
        return ScanCorner.ordered(orderedByAngle.map {
            ScanCorner(
                x = (it.x / width).toFloat().coerceIn(0f, 1f),
                y = (it.y / height).toFloat().coerceIn(0f, 1f)
            )
        })
    }

    private fun quadAreaFraction(corners: List<ScanCorner>, width: Int, height: Int): Double =
        polygonArea(corners.map { DetectionPoint(it.x * width.toDouble(), it.y * height.toDouble()) }) /
            (width.toDouble() * height.toDouble())

    private fun defaultCorners(): List<ScanCorner> = ScanCorner.defaultInset(0.06f)

    // ------------------------------------------------------------------
    // Helpers puri per il rilevamento bordi (testabili su JVM)
    // ------------------------------------------------------------------

    data class DetectionPoint(val x: Double, val y: Double)

    /**
     * Magnitudine del gradiente Sobel combinata: gradiente di luminanza
     * piu' gradiente di crominanza (max-min dei canali RGB).
     */
    fun gradientMagnitudes(pixels: IntArray, width: Int, height: Int): FloatArray {
        require(width > 0 && height > 0 && pixels.size == width * height)
        val lum = FloatArray(pixels.size)
        val chroma = FloatArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = Color.red(p).toFloat()
            val g = Color.green(p).toFloat()
            val b = Color.blue(p).toFloat()
            lum[i] = 0.299f * r + 0.587f * g + 0.114f * b
            chroma[i] = max(r, max(g, b)) - min(r, min(g, b))
        }
        fun at(values: FloatArray, x: Int, y: Int): Float =
            values[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]

        fun sobelMagnitude(values: FloatArray, x: Int, y: Int): Float {
            val gx = -at(values, x - 1, y - 1) - 2f * at(values, x - 1, y) - at(values, x - 1, y + 1) +
                at(values, x + 1, y - 1) + 2f * at(values, x + 1, y) + at(values, x + 1, y + 1)
            val gy = -at(values, x - 1, y - 1) - 2f * at(values, x, y - 1) - at(values, x + 1, y - 1) +
                at(values, x - 1, y + 1) + 2f * at(values, x, y + 1) + at(values, x + 1, y + 1)
            return sqrt(gx * gx + gy * gy)
        }
        val out = FloatArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * width + x
                out[idx] = sobelMagnitude(lum, x, y) + 1.25f * sobelMagnitude(chroma, x, y)
            }
        }
        return out
    }

    /** Soglia di Otsu (256 bin su [0, max]) per separare bordi da sfondo. */
    fun otsuThreshold(values: FloatArray): Float {
        if (values.isEmpty()) return 0f
        val maxValue = values.maxOrNull() ?: return 0f
        if (maxValue <= 0f) return 0f
        val histogram = FloatArray(256)
        values.forEach { histogram[((it / maxValue) * 255f).toInt().coerceIn(0, 255)]++ }
        val total = values.size.toFloat()
        var sumTotal = 0f
        histogram.forEachIndexed { i, count -> sumTotal += i * count }
        var sumBackground = 0f
        var weightBackground = 0f
        var maxVariance = -1f
        var thresholdBin = 0
        for (bin in 0 until 255) {
            weightBackground += histogram[bin]
            if (weightBackground == 0f) continue
            val weightForeground = total - weightBackground
            if (weightForeground == 0f) break
            sumBackground += bin * histogram[bin]
            val meanBackground = sumBackground / weightBackground
            val meanForeground = (sumTotal - sumBackground) / weightForeground
            val variance = weightBackground * weightForeground *
                (meanBackground - meanForeground) * (meanBackground - meanForeground)
            if (variance > maxVariance) {
                maxVariance = variance
                thresholdBin = bin
            }
        }
        return (thresholdBin + 0.5f) / 255f * maxValue
    }

    /** Chiusura morfologica 3x3 (dilatazione poi erosione) ripetuta [iterations] volte. */
    fun morphologicalClose(mask: BooleanArray, width: Int, height: Int, iterations: Int): BooleanArray {
        require(width > 0 && height > 0 && mask.size == width * height)
        var current = mask
        repeat(iterations) {
            current = erode3x3(dilate3x3(current, width, height), width, height)
        }
        return current
    }

    private fun dilate3x3(mask: BooleanArray, width: Int, height: Int): BooleanArray {
        val out = BooleanArray(mask.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var found = false
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until height) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx in 0 until width && mask[ny * width + nx]) found = true
                    }
                }
                out[y * width + x] = found
            }
        }
        return out
    }

    private fun erode3x3(mask: BooleanArray, width: Int, height: Int): BooleanArray {
        val out = BooleanArray(mask.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var all = true
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until height) { all = false; break }
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until width || !mask[ny * width + nx]) all = false
                    }
                }
                out[y * width + x] = all
            }
        }
        return out
    }

    /** Media 3x3 di una maschera (sfocatura per unire micro-interruzioni). */
    fun boxBlur3x3(mask: BooleanArray, width: Int, height: Int): FloatArray {
        require(width > 0 && height > 0 && mask.size == width * height)
        val out = FloatArray(mask.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0
                var count = 0
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until height) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until width) continue
                        if (mask[ny * width + nx]) sum++
                        count++
                    }
                }
                out[y * width + x] = if (count > 0) sum.toFloat() / count else 0f
            }
        }
        return out
    }

    /**
     * Sfocatura box separabile (passo orizzontale + verticale) per canale
     * su pixel ARGB. Con raggio 3 le scritte interne si dissolvono prima
     * dei gradienti, mentre il bordo del foglio resta un salto netto.
     */
    fun boxBlurPixels(pixels: IntArray, width: Int, height: Int, radius: Int = 3): IntArray {
        require(width > 0 && height > 0 && pixels.size == width * height && radius > 0)
        fun rOf(p: Int) = (p shr 16) and 0xFF
        fun gOf(p: Int) = (p shr 8) and 0xFF
        fun bOf(p: Int) = p and 0xFF
        fun pack(r: Int, g: Int, b: Int) = -0x1000000 or (r shl 16) or (g shl 8) or b
        val tmp = IntArray(pixels.size)
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0; var g = 0; var b = 0; var count = 0
                for (dx in -radius..radius) {
                    val nx = (x + dx).coerceIn(0, width - 1)
                    val p = pixels[y * width + nx]
                    r += rOf(p); g += gOf(p); b += bOf(p); count++
                }
                tmp[y * width + x] = pack(r / count, g / count, b / count)
            }
        }
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0; var g = 0; var b = 0; var count = 0
                for (dy in -radius..radius) {
                    val ny = (y + dy).coerceIn(0, height - 1)
                    val p = tmp[ny * width + x]
                    r += rOf(p); g += gOf(p); b += bOf(p); count++
                }
                out[y * width + x] = pack(r / count, g / count, b / count)
            }
        }
        return out
    }

    /**
     * Maschera del foglio: pixel chiari e a bassa saturazione
     * (crominanza max-min <= 45). Fallback di rilevamento quando i
     * gradienti sono incerti: il tavolo (legno/giallo) e' piu' scuro
     * e piu' saturo del foglio bianco.
     */
    fun sheetMask(pixels: IntArray, width: Int, height: Int): BooleanArray {
        require(width > 0 && height > 0 && pixels.size == width * height)
        return BooleanArray(pixels.size) { i ->
            val p = pixels[i]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val luminance = 0.299f * r + 0.587f * g + 0.114f * b
            luminance >= 170f && (max(r, max(g, b)) - min(r, min(g, b))) <= 45
        }
    }

    /** Componente connessa (8-connettivita') piu' grande della maschera, o null. */
    fun largestConnectedComponent(mask: BooleanArray, width: Int, height: Int): BooleanArray? {
        require(width > 0 && height > 0 && mask.size == width * height)
        val visited = BooleanArray(mask.size)
        val stack = IntArray(mask.size)
        var best: BooleanArray? = null
        var bestSize = 0
        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            stack[tail++] = start
            visited[start] = true
            val component = BooleanArray(mask.size)
            var size = 0
            while (head < tail) {
                val current = stack[head++]
                component[current] = true
                size++
                val cx = current % width
                val cy = current / width
                for (dy in -1..1) {
                    val ny = cy + dy
                    if (ny !in 0 until height) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = cx + dx
                        if (nx !in 0 until width) continue
                        val neighbor = ny * width + nx
                        if (mask[neighbor] && !visited[neighbor]) {
                            visited[neighbor] = true
                            stack[tail++] = neighbor
                        }
                    }
                }
            }
            if (size > bestSize) {
                bestSize = size
                best = component
            }
        }
        return best
    }

    /** Hull convesso (catena monotona di Andrew), senza ripetere il primo punto. */
    fun convexHull(points: List<DetectionPoint>): List<DetectionPoint> {
        if (points.size < 3) return points.distinct()
        val sorted = points.distinct().sortedWith(compareBy<DetectionPoint> { it.x }.thenBy { it.y })
        fun cross(o: DetectionPoint, a: DetectionPoint, b: DetectionPoint): Double =
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = mutableListOf<DetectionPoint>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), p) <= 0.0) lower.removeAt(lower.size - 1)
            lower += p
        }
        val upper = mutableListOf<DetectionPoint>()
        for (p in sorted.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), p) <= 0.0) upper.removeAt(upper.size - 1)
            upper += p
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /**
     * Approssima un hull convesso a 4 vertici estremi: coppia di punti a
     * distanza massima (diametro) e, su ogni lato della retta che li unisce,
     * il punto piu' distante.
     */
    fun approxQuadFromHull(hull: List<DetectionPoint>): List<DetectionPoint>? {
        if (hull.size < 4) return null
        var a = hull[0]
        var b = hull[1]
        var maxDistSq = -1.0
        for (i in hull.indices) {
            for (j in i + 1 until hull.size) {
                val dx = hull[i].x - hull[j].x
                val dy = hull[i].y - hull[j].y
                val distSq = dx * dx + dy * dy
                if (distSq > maxDistSq) {
                    maxDistSq = distSq
                    a = hull[i]
                    b = hull[j]
                }
            }
        }
        fun signedDistance(p: DetectionPoint): Double =
            (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
        val candidates = hull.filter { it != a && it != b }
        val positive = candidates.filter { signedDistance(it) > 1.0 }
        val negative = candidates.filter { signedDistance(it) < -1.0 }
        if (positive.isEmpty() || negative.isEmpty()) return null
        val c = positive.maxBy { abs(signedDistance(it)) }
        val d = negative.maxBy { abs(signedDistance(it)) }
        if (c == d || distance(c, d) < 2.0) return null
        return listOf(a, c, b, d)
    }

    /** Area (assoluta) di un poligono via formula del lasso (shoelace). */
    fun polygonArea(points: List<DetectionPoint>): Double {
        var sum = 0.0
        for (i in points.indices) {
            val p = points[i]
            val q = points[(i + 1) % points.size]
            sum += p.x * q.y - q.x * p.y
        }
        return abs(sum) / 2.0
    }

    /** Vero se i punti, in ordine, formano un quadrilatero strettamente convesso. */
    fun isConvex(points: List<DetectionPoint>): Boolean {
        if (points.size != 4) return false
        var sign = 0
        for (i in points.indices) {
            val o = points[i]
            val a = points[(i + 1) % 4]
            val b = points[(i + 2) % 4]
            val cross = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
            if (abs(cross) < 1e-9) return false
            val currentSign = if (cross > 0) 1 else -1
            if (sign == 0) sign = currentSign else if (sign != currentSign) return false
        }
        return true
    }

    /**
     * Plausibilita' geometrica: tutti gli angoli interni del quadrilatero
     * (punti ordinati) devono stare tra 65° e 115°. Scarta candidati
     * degeneri (es. foglio che riempie quasi tutto il frame) e pieghe
     * che deformano il contorno.
     */
    fun quadAnglesPlausible(
        points: List<DetectionPoint>,
        minDegrees: Double = 65.0,
        maxDegrees: Double = 115.0
    ): Boolean {
        if (points.size != 4) return false
        for (i in points.indices) {
            val prev = points[(i + 3) % 4]
            val cur = points[i]
            val next = points[(i + 1) % 4]
            val ax = prev.x - cur.x; val ay = prev.y - cur.y
            val bx = next.x - cur.x; val by = next.y - cur.y
            val dot = ax * bx + ay * by
            val len = sqrt(ax * ax + ay * ay) * sqrt(bx * bx + by * by)
            if (len <= 0.0) return false
            val degrees = Math.toDegrees(acos((dot / len).coerceIn(-1.0, 1.0)))
            if (degrees < minDegrees || degrees > maxDegrees) return false
        }
        return true
    }

    private fun distance(p: DetectionPoint, q: DetectionPoint): Double =
        sqrt((p.x - q.x) * (p.x - q.x) + (p.y - q.y) * (p.y - q.y))

    private fun quadCentroidX(points: List<DetectionPoint>): Double =
        points.sumOf { it.x } / points.size

    private fun quadCentroidY(points: List<DetectionPoint>): Double =
        points.sumOf { it.y } / points.size

    // ------------------------------------------------------------------
    // Filtri
    // ------------------------------------------------------------------

    /** Dispatcher unico: warp gia' applicato dal chiamante. */
    fun applyFilter(bitmap: Bitmap, filter: PageFilter): Bitmap = when (filter) {
        PageFilter.ORIGINAL -> bitmap.copy(Bitmap.Config.ARGB_8888, true)
        PageFilter.MAGIC -> applyMagicEnhance(bitmap)
        PageFilter.BLACK_AND_WHITE -> applyBlackAndWhiteAdaptive(bitmap)
        PageFilter.GRAYSCALE -> applyGrayscale(bitmap)
        PageFilter.SHARPEN -> applySharpen(bitmap)
    }

    fun applyOriginal(bitmap: Bitmap): Bitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)

    fun applyGrayscale(bitmap: Bitmap): Bitmap {
        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(result.width * result.height)
        result.getPixels(pixels, 0, result.width, 0, 0, result.width, result.height)
        for (i in pixels.indices) {
            val g = luminance(pixels[i])
            pixels[i] = Color.rgb(g, g, g)
        }
        result.setPixels(pixels, 0, result.width, 0, 0, result.width, result.height)
        return result
    }

    /**
     * Magico / Auto-Enhance delicato (non aggressivo):
     * 1. Rimozione ombre per divisione sullo sfondo stimato (downscale +
     *    upscale bilinear = blur pesante), ma con guadagno limitato:
     *    target 205 (non 255) e fattore clampato a [0.88, 1.15], cosi' i
     *    bianchi non vengono bruciati e il testo non viene sollevato.
     *    Lo sfondo e' stimato a scala grossa: il testo sottile non entra
     *    nella stima, quindi resta scuro.
     * 2. Curva tonale [magicToneCurve]: gamma > 1 che scurisce lievemente
     *    i mezzitoni e le ombre + contrasto lieve attorno a 128.
     * 3. Stretch dell'istogramma per canale con clip ai percentili 1%/99%
     *    (solo se l'intervallo e' >= 32), blendato al 55% con l'immagine
     *    originale: corregge il contrasto globale senza lavare la foto.
     */
    fun applyMagicEnhance(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val smallMax = 160
        val scale = min(1f, smallMax.toFloat() / max(w, h))
        val small = Bitmap.createScaledBitmap(
            bitmap,
            (w * scale).roundToInt().coerceAtLeast(1),
            (h * scale).roundToInt().coerceAtLeast(1),
            true
        )
        val background = Bitmap.createScaledBitmap(small, w, h, true)
        if (small !== bitmap) small.recycle()

        val src = IntArray(w * h)
        val bg = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        background.getPixels(bg, 0, w, 0, 0, w, h)
        background.recycle()

        val enhanced = IntArray(w * h)
        for (i in src.indices) {
            val factor = (205f / luminance(bg[i]).coerceAtLeast(40).toFloat())
                .coerceIn(0.88f, 1.15f)
            enhanced[i] = Color.rgb(
                magicToneCurve(Color.red(src[i]) * factor).roundToInt(),
                magicToneCurve(Color.green(src[i]) * factor).roundToInt(),
                magicToneCurve(Color.blue(src[i]) * factor).roundToInt()
            )
        }

        val histograms = arrayOf(IntArray(256), IntArray(256), IntArray(256))
        for (pixel in enhanced) {
            histograms[0][Color.red(pixel)]++
            histograms[1][Color.green(pixel)]++
            histograms[2][Color.blue(pixel)]++
        }
        val bounds = histograms.map { percentileBounds(it, lowPercentile = 1f, highPercentile = 99f) }

        val out = IntArray(w * h)
        for (i in enhanced.indices) {
            out[i] = Color.rgb(
                blendValues(
                    applyHistogramStretch(Color.red(enhanced[i]), bounds[0].first, bounds[0].second).toFloat(),
                    Color.red(src[i]).toFloat()
                ).roundToInt(),
                blendValues(
                    applyHistogramStretch(Color.green(enhanced[i]), bounds[1].first, bounds[1].second).toFloat(),
                    Color.green(src[i]).toFloat()
                ).roundToInt(),
                blendValues(
                    applyHistogramStretch(Color.blue(enhanced[i]), bounds[2].first, bounds[2].second).toFloat(),
                    Color.blue(src[i]).toFloat()
                ).roundToInt()
            )
        }
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        return result
    }

    /**
     * Curva tonale delicata per [applyMagicEnhance]: gamma 1.15 (scurisce
     * lievemente i toni medi-scuri, preservando testo e linee) + contrasto
     * 1.10 attorno al grigio neutro 128. Gli estremi 0 e 255 restano fissi.
     */
    fun magicToneCurve(value: Float): Float {
        val gammaCorrected = 255f * (value.coerceIn(0f, 255f) / 255f).pow(1.15f)
        return (128f + (gammaCorrected - 128f) * 1.10f).coerceIn(0f, 255f)
    }

    /**
     * Limiti [low, high] di un istogramma a 256 bin ai percentili richiesti.
     * Se l'istogramma e' vuoto ritorna [0, 255] (nessuno stretch).
     */
    fun percentileBounds(histogram: IntArray, lowPercentile: Float = 1f, highPercentile: Float = 99f): Pair<Int, Int> {
        require(histogram.size == 256) { "Istogramma atteso a 256 bin" }
        val total = histogram.sum()
        if (total <= 0) return 0 to 255
        val lowTarget = total * lowPercentile / 100f
        val highTarget = total * highPercentile / 100f
        var cumulative = 0
        var low = 255
        var high = -1
        for (value in 0 until 256) {
            cumulative += histogram[value]
            if (low == 255 && cumulative >= lowTarget) low = value
            if (high < 0 && cumulative >= highTarget) high = value
        }
        return low to high.coerceAtLeast(low)
    }

    /** Stretch lineare [low, high] -> [0, 255]; invariante se l'intervallo e' < 32. */
    fun applyHistogramStretch(value: Int, low: Int, high: Int): Int {
        if (high - low < 32) return value.coerceIn(0, 255)
        return ((value - low) * 255f / (high - low)).roundToInt().coerceIn(0, 255)
    }

    /** Blend lineare: [blend] di [enhanced] + (1 − [blend]) di [original]. */
    fun blendValues(enhanced: Float, original: Float, blend: Float = MAGIC_BLEND): Float =
        (enhanced * blend + original * (1f - blend)).coerceIn(0f, 255f)

    /**
     * B/N documenti con soglia adattiva (algoritmo di Niblack semplificato):
     * un pixel e' nero se e' significativamente piu' scuro della media locale.
     * Funziona con illuminazione non uniforme, a differenza di una soglia globale.
     */
    fun applyBlackAndWhiteAdaptive(
        bitmap: Bitmap,
        radius: Int = 15,
        offset: Int = 8
    ): Bitmap {
        val gray = grayscaleArray(bitmap)
        val binary = adaptiveThreshold(gray, bitmap.width, bitmap.height, radius, offset)
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        result.setPixels(binary, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return result
    }

    /**
     * Soglia adattiva pura su array di luminanze [0,255] tramite immagine
     * integrale (summed-area table): media della finestra in O(1) per pixel.
     */
    fun adaptiveThreshold(
        gray: IntArray,
        width: Int,
        height: Int,
        radius: Int = 15,
        offset: Int = 8
    ): IntArray {
        require(width > 0 && height > 0 && gray.size == width * height)
        val stride = width + 1
        val integral = LongArray(stride * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            for (x in 0 until width) {
                rowSum += gray[y * width + x]
                integral[(y + 1) * stride + (x + 1)] = integral[y * stride + (x + 1)] + rowSum
            }
        }
        fun windowSum(x0: Int, y0: Int, x1: Int, y1: Int): Long =
            integral[(y1 + 1) * stride + (x1 + 1)] - integral[y0 * stride + (x1 + 1)] -
                integral[(y1 + 1) * stride + x0] + integral[y0 * stride + x0]

        val out = IntArray(width * height)
        for (y in 0 until height) {
            val y0 = max(0, y - radius)
            val y1 = min(height - 1, y + radius)
            for (x in 0 until width) {
                val x0 = max(0, x - radius)
                val x1 = min(width - 1, x + radius)
                val count = (x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong()
                val mean = windowSum(x0, y0, x1, y1) / count
                out[y * width + x] = if (gray[y * width + x] < mean - offset) Color.BLACK else Color.WHITE
            }
        }
        return out
    }

    /** Nitidezza / Text Sharpen: convoluzione 3x3 [[0,-1,0],[-1,5,-1],[0,-1,0]]. */
    fun applySharpen(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val src = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                val ym = max(0, y - 1)
                val yp = min(h - 1, y + 1)
                val c = src[y * w + x]
                val sharpR = 5 * Color.red(c) - Color.red(src[ym * w + x]) - Color.red(src[yp * w + x]) -
                    Color.red(src[y * w + xm]) - Color.red(src[y * w + xp])
                val sharpG = 5 * Color.green(c) - Color.green(src[ym * w + x]) - Color.green(src[yp * w + x]) -
                    Color.green(src[y * w + xm]) - Color.green(src[y * w + xp])
                val sharpB = 5 * Color.blue(c) - Color.blue(src[ym * w + x]) - Color.blue(src[yp * w + x]) -
                    Color.blue(src[y * w + xm]) - Color.blue(src[y * w + xp])
                out[y * w + x] = Color.rgb(
                    sharpR.coerceIn(0, 255),
                    sharpG.coerceIn(0, 255),
                    sharpB.coerceIn(0, 255)
                )
            }
        }
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, w, 0, 0, w, h)
        return result
    }

    /**
     * Regolazioni manuali: [brightness] e [exposure] in [-100,100],
     * [contrast] in [0.5, 2.0]. Implementata come ColorMatrix:
     * out = (in - 128) * contrast * 2^(exposure/100) + 128 + brightness.
     */
    fun applyManualAdjustments(
        bitmap: Bitmap,
        brightness: Float,
        contrast: Float,
        exposure: Float
    ): Bitmap {
        if (abs(brightness) < 0.01f && abs(contrast - 1f) < 0.01f && abs(exposure) < 0.01f) {
            return bitmap.copy(Bitmap.Config.ARGB_8888, true)
        }
        val scale = contrast.coerceIn(0.5f, 2f) * 2f.pow(exposure.coerceIn(-100f, 100f) / 100f)
        val translate = (1f - scale) * 128f + brightness.coerceIn(-100f, 100f)
        val matrix = android.graphics.ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, translate,
                0f, scale, 0f, 0f, translate,
                0f, 0f, scale, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val paint = Paint().apply {
            isFilterBitmap = true
            colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return result
    }

    // ------------------------------------------------------------------
    // Utility memoria / IO
    // ------------------------------------------------------------------

    /**
     * Gradi di rotazione da applicare a una bitmap decodificata secondo il
     * tag EXIF `TAG_ORIENTATION`: 6 -> 90, 8 -> 270, 3 -> 180, tutto il
     * resto (normale, flip orizzontale/verticale, trasposte) -> 0.
     * I valori sono letterali: la funzione resta pura e testabile su JVM.
     */
    fun orientationToDegrees(exifOrientation: Int): Int = when (exifOrientation) {
        6 -> 90      // ORIENTATION_ROTATE_90
        3 -> 180     // ORIENTATION_ROTATE_180
        8 -> 270     // ORIENTATION_ROTATE_270
        else -> 0
    }

    /** Gradi EXIF di un JPEG (0 se il file non esiste o il tag manca/errato). */
    fun exifOrientationDegrees(file: File): Int = runCatching {
        val orientation = androidx.exifinterface.media.ExifInterface(file.absolutePath)
            .getAttributeInt(
                androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
            )
        orientationToDegrees(orientation)
    }.getOrDefault(0)

    /**
     * Decodifica con campionamento a potenza di due, mai oltre [maxDimension]:
     * la protezione anti-OOM usata per anteprime, miniature e PDF.
     * Applica SEMPRE la rotazione EXIF: il foglio inquadrato in verticale
     * resta verticale in editor e anteprime, e i vertici normalizzati
     * coincidono con l'immagine ruota. I file processati dall'app non hanno
     * EXIF: per loro la rotazione e' 0 e nulla cambia.
     */
    fun decodeSampledBitmapFromFile(file: File, maxDimension: Int): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimension ||
            bounds.outHeight / sampleSize > maxDimension
        ) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
        val oriented = if (max(decoded.width, decoded.height) <= maxDimension) decoded
        else downscaleBitmap(decoded, maxDimension)
        val degrees = exifOrientationDegrees(file)
        return if (degrees != 0) rotateBitmap(oriented, degrees) else oriented
    }

    fun downscaleBitmap(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDimension) return bitmap
        val scale = maxDimension.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1),
            true
        )
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    fun rotateBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees % 360 == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    fun saveBitmapJpeg(bitmap: Bitmap, file: File, quality: Int = 95) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                "JPEG compress fallita per ${file.absolutePath}"
            }
        }
    }

    /** Dimensioni di un file senza decodificarlo interamente. Null se il file non e' un'immagine. */
    fun imageBounds(file: File): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        return if (options.outWidth > 0 && options.outHeight > 0) {
            options.outWidth to options.outHeight
        } else null
    }

    /** Rettangolo sorgente per la lente di ingrandimento attorno a un punto normalizzato. */
    fun magnifierSourceRect(
        bitmapWidth: Int,
        bitmapHeight: Int,
        normalizedX: Float,
        normalizedY: Float,
        radiusPx: Int = 90
    ): Rect {
        val cx = (normalizedX * bitmapWidth).roundToInt().coerceIn(0, bitmapWidth - 1)
        val cy = (normalizedY * bitmapHeight).roundToInt().coerceIn(0, bitmapHeight - 1)
        return Rect(
            max(0, cx - radiusPx),
            max(0, cy - radiusPx),
            min(bitmapWidth, cx + radiusPx),
            min(bitmapHeight, cy + radiusPx)
        )
    }

    private fun luminance(pixel: Int): Int =
        (0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) + 0.114 * Color.blue(pixel))
            .roundToInt().coerceIn(0, 255)

    private fun grayscaleArray(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return IntArray(pixels.size) { luminance(pixels[it]) }
    }
}
