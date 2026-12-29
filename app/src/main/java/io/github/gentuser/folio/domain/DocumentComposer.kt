package io.github.gentuser.folio.domain

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Composizione su foglio A4 verticale (1654x2339 px a 200 dpi) per la
 * modalita' "Fronte / Retro": sfondo bianco, tessere alle dimensioni
 * fisiche reali (scala 1:1 rispetto ai mm del formato) e centrate.
 * Il risultato e' poi salvato come unico documento PDF a 1 pagina con
 * la compressione JPEG di [PdfExporter].
 */
object DocumentComposer {

    const val A4_WIDTH_PX = 1654
    const val A4_HEIGHT_PX = 2339

    /** Dimensioni fisiche del foglio A4 verticale. */
    const val A4_WIDTH_MM = 210f
    const val A4_HEIGHT_MM = 297f

    /** Layout geometrico puro (testabile su JVM) di fronte+retro su A4. */
    data class FrontBackLayout(
        val cardWidthPx: Int,
        val cardHeightPx: Int,
        val gapPx: Int,
        val startX: Int,
        val startY: Int
    )

    /**
     * Calcola la scala reale 1:1: la larghezza della tessera e'
     * `a4WidthPx * (widthMm / 210f)` e l'altezza deriva dall'[aspect]
     * (larghezza/altezza reale del formato, es. ID-1 85.6/53.98).
     * [gapMm] e' lo spazio fisico tra fronte e retro; il blocco e'
     * centrato sia orizzontalmente sia verticalmente sul foglio.
     */
    fun frontBackLayout(
        a4WidthPx: Int,
        a4HeightPx: Int,
        widthMm: Float,
        aspect: Float,
        gapMm: Float = 18f
    ): FrontBackLayout {
        val cardWidthPx = (a4WidthPx * (widthMm / A4_WIDTH_MM)).toInt().coerceAtLeast(1)
        val cardHeightPx = (cardWidthPx / aspect).toInt().coerceAtLeast(1)
        val gapPx = (a4HeightPx * (gapMm / A4_HEIGHT_MM)).toInt()
        val startX = (a4WidthPx - cardWidthPx) / 2
        val startY = ((a4HeightPx - (cardHeightPx * 2 + gapPx)) / 2f)
            .roundToInt().coerceIn(0, a4HeightPx)
        return FrontBackLayout(cardWidthPx, cardHeightPx, gapPx, startX, startY)
    }

    /**
     * Fronte e retro uno sopra l'altro, in scala reale 1:1 (default
     * ID-1: 85.6 mm, gap 18 mm), centrati orizzontalmente e
     * verticalmente, con sottile cornice grigia di 1 px attorno a
     * ciascuna tessera cosi' il bordo resta visibile su sfondo bianco.
     */
    fun composeFrontBackA4(
        front: Bitmap,
        back: Bitmap,
        aspect: Float,
        widthMm: Float = 85.6f,
        gapMm: Float = 18f
    ): Bitmap {
        val layout = frontBackLayout(A4_WIDTH_PX, A4_HEIGHT_PX, widthMm, aspect, gapMm)
        val result = Bitmap.createBitmap(A4_WIDTH_PX, A4_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        drawCard(canvas, front, layout, top = layout.startY)
        drawCard(canvas, back, layout, top = layout.startY + layout.cardHeightPx + layout.gapPx)
        return result
    }

    /**
     * Singolo scatto (es. passaporto aperto) in scala reale 1:1
     * (default 176 mm di larghezza), centrato sulla meta' superiore
     * del foglio A4, proporzioni originali preservate.
     */
    fun composeSingleA4(image: Bitmap, widthMm: Float = 176f): Bitmap {
        val maxW = (A4_WIDTH_PX * (widthMm / A4_WIDTH_MM)).toInt().coerceAtLeast(1)
        val maxH = (A4_HEIGHT_PX * 0.5f).roundToInt()
        val scale = min(maxW.toFloat() / image.width, maxH.toFloat() / image.height)
        val drawW = (image.width * scale).roundToInt().coerceAtLeast(1)
        val drawH = (image.height * scale).roundToInt().coerceAtLeast(1)
        val result = Bitmap.createBitmap(A4_WIDTH_PX, A4_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        val left = (A4_WIDTH_PX - drawW) / 2
        val top = (A4_HEIGHT_PX / 2 - drawH) / 2
        canvas.drawBitmap(
            image, null, Rect(left, top, left + drawW, top + drawH),
            Paint().apply { isFilterBitmap = true }
        )
        return result
    }

    /** Rettangolo di una cella della griglia di aggregazione (coordinate nel foglio). */
    data class UpCell(val left: Int, val top: Int, val width: Int, val height: Int)

    /**
     * Layout geometrico puro (testabile su JVM) della griglia
     * [columns] x [rows] sul foglio [sheetWidthPx] x [sheetHeightPx]:
     * margine esterno [marginPx] e spazio [gapPx] tra le celle, celle
     * uguali, in ordine riga-per-riga (alto-sinistra -> basso-destra).
     */
    fun upLayout(
        sheetWidthPx: Int,
        sheetHeightPx: Int,
        columns: Int,
        rows: Int,
        marginPx: Int = 48,
        gapPx: Int = 24
    ): List<UpCell> {
        val cols = columns.coerceAtLeast(1)
        val rws = rows.coerceAtLeast(1)
        val availW = (sheetWidthPx - marginPx * 2 - gapPx * (cols - 1)).coerceAtLeast(cols)
        val availH = (sheetHeightPx - marginPx * 2 - gapPx * (rws - 1)).coerceAtLeast(rws)
        val cellW = availW / cols
        val cellH = availH / rws
        return List(rws * cols) { index ->
            val row = index / cols
            val col = index % cols
            UpCell(
                left = marginPx + col * (cellW + gapPx),
                top = marginPx + row * (cellH + gapPx),
                width = cellW,
                height = cellH
            )
        }
    }

    /**
     * Orientamento del foglio per un gruppo di pagine date come
     * (larghezza, altezza) in pixel: orizzontale solo se le pagine
     * orizzontali sono in stretta maggioranza; in caso di parita' decide
     * la prima pagina del gruppo. Gruppo vuoto -> verticale.
     */
    fun sheetLandscapeFor(dimensions: List<Pair<Int, Int>>): Boolean {
        if (dimensions.isEmpty()) return false
        val landscape = dimensions.count { (w, h) -> w > h }
        val portrait = dimensions.count { (w, h) -> h > w }
        return when {
            landscape > portrait -> true
            portrait > landscape -> false
            else -> dimensions.first().first > dimensions.first().second
        }
    }

    /**
     * Disposizione (colonne, righe) per [perSheet] pagine su un foglio
     * dall'orientamento [landscape]: 2-up verticale = 1 x 2 (impilate),
     * 2-up orizzontale = 2 x 1 (fianco a fianco), 4-up = 2 x 2 in entrambi
     * i casi.
     */
    fun aggregateLayout(perSheet: Int, landscape: Boolean): Pair<Int, Int> = when {
        perSheet <= 2 && landscape -> 2 to 1
        perSheet <= 2 -> 1 to 2
        else -> 2 to 2
    }

    /**
     * Aggrega [bitmaps] su un singolo foglio A4: [columns] x [rows] celle
     * (2-up verticale = 1 colonna x 2 righe, 2-up orizzontale = 2 colonne
     * x 1 riga, 4-up = 2 x 2), ciascuna pagina scalata in scala reale
     * (mai stirata) e centrata nella sua cella, su sfondo bianco con
     * sottile cornice grigia. Le bitmap di ingresso restano di proprieta'
     * del chiamante (non vengono riciclate). Se ci sono meno bitmap delle
     * celle, le celle restanti restano vuote.
     */
    fun composePagesUpA4(
        bitmaps: List<Bitmap>,
        columns: Int,
        rows: Int,
        landscape: Boolean = false
    ): Bitmap {
        val sheetWidth = if (landscape) A4_HEIGHT_PX else A4_WIDTH_PX
        val sheetHeight = if (landscape) A4_WIDTH_PX else A4_HEIGHT_PX
        val cells = upLayout(sheetWidth, sheetHeight, columns, rows)
        val result = Bitmap.createBitmap(sheetWidth, sheetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { isFilterBitmap = true }
        val border = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = Color.GRAY
        }
        bitmaps.take(cells.size).forEachIndexed { index, src ->
            val cell = cells[index]
            val scale = min(
                cell.width.toFloat() / src.width,
                cell.height.toFloat() / src.height
            )
            val drawW = (src.width * scale).roundToInt().coerceAtLeast(1)
            val drawH = (src.height * scale).roundToInt().coerceAtLeast(1)
            val rect = Rect(
                cell.left + (cell.width - drawW) / 2,
                cell.top + (cell.height - drawH) / 2,
                cell.left + (cell.width - drawW) / 2 + drawW,
                cell.top + (cell.height - drawH) / 2 + drawH
            )
            canvas.drawBitmap(src, null, rect, paint)
            canvas.drawRect(rect, border)
        }
        return result
    }

    private fun drawCard(canvas: Canvas, src: Bitmap, layout: FrontBackLayout, top: Int) {
        val scale = min(
            layout.cardWidthPx.toFloat() / src.width,
            layout.cardHeightPx.toFloat() / src.height
        )
        val drawW = (src.width * scale).roundToInt().coerceAtLeast(1)
        val drawH = (src.height * scale).roundToInt().coerceAtLeast(1)
        val left = layout.startX + (layout.cardWidthPx - drawW) / 2
        val y = top + (layout.cardHeightPx - drawH) / 2
        val rect = Rect(left, y, left + drawW, y + drawH)
        canvas.drawBitmap(src, null, rect, Paint().apply { isFilterBitmap = true })
        // Cornice grigia 1 px: distingue il bordo della tessera anche
        // quando e' chiara (es. retro) sullo sfondo bianco.
        canvas.drawRect(
            rect, Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = Color.GRAY
            }
        )
    }
}
