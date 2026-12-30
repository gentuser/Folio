package io.github.gentuser.folio

import android.graphics.Color
import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.ScanCorner
import io.github.gentuser.folio.domain.ImageProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class ImageProcessorTest {

    @Test
    fun `detectDocumentOrientation portrait when height exceeds width`() {
        assertEquals(
            DocumentOrientation.PORTRAIT,
            ImageProcessor.detectDocumentOrientation(1654, 2339)
        )
    }

    @Test
    fun `detectDocumentOrientation portrait when square`() {
        assertEquals(
            DocumentOrientation.PORTRAIT,
            ImageProcessor.detectDocumentOrientation(1000, 1000)
        )
    }

    @Test
    fun `detectDocumentOrientation landscape when width greater than height`() {
        assertEquals(
            DocumentOrientation.LANDSCAPE,
            ImageProcessor.detectDocumentOrientation(2339, 1654)
        )
    }

    @Test
    fun `resolveOrientation AUTO follows aspect ratio`() {
        assertEquals(
            DocumentOrientation.PORTRAIT,
            ImageProcessor.resolveOrientation(PageFormat.AUTO, 800, 1200)
        )
        assertEquals(
            DocumentOrientation.LANDSCAPE,
            ImageProcessor.resolveOrientation(PageFormat.AUTO, 1200, 800)
        )
    }

    @Test
    fun `resolveOrientation A4 forced ignores aspect ratio`() {
        assertEquals(
            DocumentOrientation.PORTRAIT,
            ImageProcessor.resolveOrientation(PageFormat.A4_PORTRAIT, 2000, 1000)
        )
        assertEquals(
            DocumentOrientation.LANDSCAPE,
            ImageProcessor.resolveOrientation(PageFormat.A4_LANDSCAPE, 1000, 2000)
        )
    }

    @Test
    fun `targetPixelSize A4 portrait is 1654x2339 at 200 dpi`() {
        assertEquals(
            1654 to 2339,
            ImageProcessor.targetPixelSize(
                PageFormat.A4_PORTRAIT, DocumentOrientation.PORTRAIT, 100, 100
            )
        )
    }

    @Test
    fun `targetPixelSize LETTER landscape swaps dimensions`() {
        assertEquals(
            2200 to 1700,
            ImageProcessor.targetPixelSize(
                PageFormat.LETTER, DocumentOrientation.LANDSCAPE, 2000, 1000
            )
        )
    }

    @Test
    fun `frontBack document types have real dimensions and step labels`() {
        val id1 = io.github.gentuser.folio.data.model.IdDocumentType.CIE_PATENTE_TESSERA
        assertEquals(85.6f / 53.98f, id1.aspectRatio!!, 0.0001f)
        assertTrue(id1.frontBack)
        assertEquals("FRONTE", id1.firstLabel)
        assertEquals("RETRO", id1.secondLabel)
        val paper = io.github.gentuser.folio.data.model.IdDocumentType.CI_CARTACEA
        assertEquals(148f / 105f, paper.aspectRatio!!, 0.0001f)
        assertEquals("ESTERNO", paper.firstLabel)
        assertEquals("INTERNO", paper.secondLabel)
        val passport = io.github.gentuser.folio.data.model.IdDocumentType.PASSPORT
        assertEquals(176f / 125f, passport.aspectRatio!!, 0.0001f)
        assertFalse(passport.frontBack)
        assertEquals(297f / 210f, io.github.gentuser.folio.data.model.IdDocumentType.LIBRETTO_GENERICO.aspectRatio!!, 0.0001f)
    }

    @Test
    fun `quadAnglesPlausible strict card range 75 to 105 rejects 69 degree quad`() {
        fun pt(x: Double, y: Double) = ImageProcessor.DetectionPoint(x, y)
        val skewed = listOf(pt(0.0, 0.0), pt(10.0, 0.0), pt(13.0, 8.0), pt(3.0, 8.0))
        // Angoli ~69°/111°: passano il range foglio 65-115, non il range tessere 75-105.
        assertTrue(ImageProcessor.quadAnglesPlausible(skewed))
        assertFalse(ImageProcessor.quadAnglesPlausible(skewed, 75.0, 105.0))
        assertTrue(
            ImageProcessor.quadAnglesPlausible(
                listOf(pt(0.0, 0.0), pt(10.0, 0.0), pt(10.0, 8.0), pt(0.0, 8.0)), 75.0, 105.0
            )
        )
    }

    @Test
    fun `frontBackLayout sizes ID-1 at true physical scale on A4`() {
        val layout = io.github.gentuser.folio.domain.DocumentComposer.frontBackLayout(
            1654, 2339, 85.6f, 85.6f / 53.98f
        )
        assertEquals((1654 * (85.6f / 210f)).toInt(), layout.cardWidthPx)
        assertEquals((layout.cardWidthPx / (85.6f / 53.98f)).toInt(), layout.cardHeightPx)
        assertEquals((2339 * (18f / 297f)).toInt(), layout.gapPx)
        assertEquals((1654 - layout.cardWidthPx) / 2, layout.startX)
        val ci = io.github.gentuser.folio.domain.DocumentComposer.frontBackLayout(
            1654, 2339, 148f, 148f / 105f
        )
        assertEquals((1654 * (148f / 210f)).toInt(), ci.cardWidthPx)
    }

    @Test
    fun `boxBlurPixels dissolves a single dark pixel`() {
        val pixels = IntArray(9) { -0x1000000 or (255 shl 16) or (255 shl 8) or 255 }
        pixels[4] = 0
        val blurred = ImageProcessor.boxBlurPixels(pixels, 3, 3, radius = 1)
        assertTrue(((blurred[4] shr 16) and 0xFF) > 200)
        assertTrue(((blurred[0] shr 16) and 0xFF) > 200)
    }

    @Test
    fun `quadAnglesPlausible accepts rectangle and rejects skewed quad`() {
        fun pt(x: Double, y: Double) = ImageProcessor.DetectionPoint(x, y)
        assertTrue(
            ImageProcessor.quadAnglesPlausible(
                listOf(pt(0.0, 0.0), pt(10.0, 0.0), pt(10.0, 8.0), pt(0.0, 8.0))
            )
        )
        // Parallelogramma fortemente inclinato: angoli ~56°/124°.
        assertFalse(
            ImageProcessor.quadAnglesPlausible(
                listOf(pt(0.0, 0.0), pt(10.0, 0.0), pt(14.0, 6.0), pt(4.0, 6.0))
            )
        )
        assertFalse(ImageProcessor.quadAnglesPlausible(listOf(pt(0.0, 0.0), pt(1.0, 1.0))))
    }

    @Test
    fun `sheetMask keeps bright low-chroma and rejects dark saturated`() {
        fun argb(r: Int, g: Int, b: Int) = -0x1000000 or (r shl 16) or (g shl 8) or b
        val pixels = intArrayOf(
            argb(250, 250, 248), // foglio
            argb(160, 110, 40),  // legno
            argb(200, 40, 40)    // saturo
        )
        val mask = ImageProcessor.sheetMask(pixels, 3, 1)
        assertTrue(mask[0])
        assertFalse(mask[1])
        assertFalse(mask[2])
    }

    @Test
    fun `PageFormat aspect ratios match paper sizes`() {
        assertEquals(210f / 297f, io.github.gentuser.folio.data.model.PageFormat.A4_PORTRAIT.aspectRatio!!, 0.0001f)
        assertEquals(297f / 210f, io.github.gentuser.folio.data.model.PageFormat.A4_LANDSCAPE.aspectRatio!!, 0.0001f)
        assertEquals(216f / 279f, io.github.gentuser.folio.data.model.PageFormat.LETTER.aspectRatio!!, 0.0001f)
        assertEquals(null, io.github.gentuser.folio.data.model.PageFormat.AUTO.aspectRatio)
    }

    @Test
    fun `autoPixelSize preserves crop aspect with long side at max`() {
        val (w, h) = ImageProcessor.autoPixelSize(1.5f)
        assertEquals(ImageProcessor.FULL_RES_MAX_DIMENSION, w)
        assertEquals((ImageProcessor.FULL_RES_MAX_DIMENSION / 1.5f).roundToInt(), h)
        val (w2, h2) = ImageProcessor.autoPixelSize(0.5f)
        assertEquals((ImageProcessor.FULL_RES_MAX_DIMENSION * 0.5f).roundToInt(), w2)
        assertEquals(ImageProcessor.FULL_RES_MAX_DIMENSION, h2)
    }

    @Test
    fun `ordered corners returns tl tr br bl from shuffled input`() {
        val shuffled = listOf(
            ScanCorner(0.95f, 0.95f), // br
            ScanCorner(0.05f, 0.95f), // bl
            ScanCorner(0.95f, 0.05f), // tr
            ScanCorner(0.05f, 0.05f)  // tl
        )
        assertEquals(
            listOf(
                ScanCorner(0.05f, 0.05f),
                ScanCorner(0.95f, 0.05f),
                ScanCorner(0.95f, 0.95f),
                ScanCorner(0.05f, 0.95f)
            ),
            ScanCorner.ordered(shuffled)
        )
    }

    @Test
    fun `ordered keeps TL TR BR BL for a strongly skewed quad`() {
        // Caso reale del crash setPolyToPoly: TL trascinato a x=0.72,
        // il metodo somma/differenza sceglieva BL come "TL" (duplicato).
        val skewed = listOf(
            ScanCorner(0.72f, 0.33f), ScanCorner(0.85f, 0.12f),
            ScanCorner(0.85f, 0.88f), ScanCorner(0.06f, 0.88f)
        )
        assertEquals(skewed, ScanCorner.ordered(skewed.shuffled(kotlin.random.Random(42))))
        // Nessun vertice duplicato, nessuno perso.
        assertEquals(4, ScanCorner.ordered(skewed).toSet().size)
    }

    @Test
    fun `ordered keeps TL TR BR BL for a thin vertical quad`() {
        val thin = listOf(
            ScanCorner(0.45f, 0.2f), ScanCorner(0.55f, 0.3f),
            ScanCorner(0.5f, 0.8f), ScanCorner(0.42f, 0.7f)
        )
        assertEquals(thin, ScanCorner.ordered(listOf(thin[2], thin[0], thin[3], thin[1])))
    }

    @Test
    fun `adaptiveThreshold dark pixels on bright background become black`() {
        // 5x5: sfondo bianco (255), centro nero (0).
        val gray = IntArray(25) { 255 }
        gray[12] = 0
        val binary = ImageProcessor.adaptiveThreshold(
            gray = gray, width = 5, height = 5, radius = 2, offset = 8
        )
        assertEquals(Color.BLACK, binary[12])
        assertEquals(Color.WHITE, binary[0])
    }

    @Test
    fun `adaptiveThreshold uniform image stays white (no false text)`() {
        val gray = IntArray(9 * 9) { 200 }
        val binary = ImageProcessor.adaptiveThreshold(
            gray = gray, width = 9, height = 9, radius = 2, offset = 8
        )
        assertArrayEquals(IntArray(81) { Color.WHITE }, binary)
    }

    @Test
    fun `convexHull drops interior points and keeps square corners`() {
        val hull = ImageProcessor.convexHull(
            listOf(
                ImageProcessor.DetectionPoint(0.0, 0.0),
                ImageProcessor.DetectionPoint(10.0, 0.0),
                ImageProcessor.DetectionPoint(10.0, 10.0),
                ImageProcessor.DetectionPoint(0.0, 10.0),
                ImageProcessor.DetectionPoint(5.0, 5.0),
                ImageProcessor.DetectionPoint(5.0, 0.0)
            )
        )
        assertEquals(4, hull.size)
        assertTrue(hull.contains(ImageProcessor.DetectionPoint(0.0, 0.0)))
        assertTrue(hull.contains(ImageProcessor.DetectionPoint(10.0, 10.0)))
    }

    @Test
    fun `approxQuadFromHull returns four corners of a rectangle hull`() {
        val hull = ImageProcessor.convexHull(
            listOf(
                ImageProcessor.DetectionPoint(0.0, 0.0),
                ImageProcessor.DetectionPoint(5.0, 0.0),
                ImageProcessor.DetectionPoint(10.0, 0.0),
                ImageProcessor.DetectionPoint(10.0, 10.0),
                ImageProcessor.DetectionPoint(5.0, 10.0),
                ImageProcessor.DetectionPoint(0.0, 10.0)
            )
        )
        val quad = ImageProcessor.approxQuadFromHull(hull)
        assertNotNull(quad)
        assertEquals(4, quad!!.size)
        assertEquals(100.0, ImageProcessor.polygonArea(quad), 0.001)
        val ordered = quad.sortedBy { kotlin.math.atan2(it.y, it.x) }
        assertTrue(ImageProcessor.isConvex(ordered))
    }

    @Test
    fun `isConvex rejects a concave dart`() {
        assertFalse(
            ImageProcessor.isConvex(
                listOf(
                    ImageProcessor.DetectionPoint(0.0, 0.0),
                    ImageProcessor.DetectionPoint(10.0, 0.0),
                    ImageProcessor.DetectionPoint(5.0, 3.0),
                    ImageProcessor.DetectionPoint(0.0, 10.0)
                )
            )
        )
    }

    @Test
    fun `morphologicalClose fills a one-pixel gap in a line`() {
        val mask = BooleanArray(10 * 10)
        for (x in 0 until 10) if (x != 4) mask[2 * 10 + x] = true
        val closed = ImageProcessor.morphologicalClose(mask, 10, 10, iterations = 1)
        assertTrue(closed[2 * 10 + 4])
    }

    @Test
    fun `largestConnectedComponent keeps only the bigger blob`() {
        val mask = BooleanArray(10 * 10)
        mask[0] = true // singleton
        for (x in 5..8) mask[5 * 10 + x] = true // blob of 4
        val largest = ImageProcessor.largestConnectedComponent(mask, 10, 10)!!
        assertEquals(4, largest.count { it })
        assertTrue(largest[5 * 10 + 5])
        assertFalse(largest[0])
    }

    @Test
    fun `otsuThreshold separates bimodal gradient values`() {
        val values = FloatArray(100) { if (it < 80) 5f else 200f }
        val threshold = ImageProcessor.otsuThreshold(values)
        assertTrue("threshold=$threshold", threshold > 5f && threshold < 200f)
    }

    @Test
    fun `magicToneCurve keeps extremes and darkens mid-tones`() {
        assertEquals(0f, ImageProcessor.magicToneCurve(0f), 0.01f)
        assertEquals(255f, ImageProcessor.magicToneCurve(255f), 0.01f)
        // Gamma > 1: il grigio medio scende (testo/linee restano scuri), non viene lavato.
        assertTrue(ImageProcessor.magicToneCurve(128f) < 128f)
        assertTrue(ImageProcessor.magicToneCurve(200f) < 200f)
    }

    @Test
    fun `percentileBounds clips at 1st and 99th percentile`() {
        // 100 pixel: 1 a 10, 97 a 200, 2 a 250 (il 99° percentile cade su 250).
        val histogram = IntArray(256)
        histogram[10] = 1
        histogram[200] = 97
        histogram[250] = 2
        val (low, high) = ImageProcessor.percentileBounds(histogram, 1f, 99f)
        assertEquals(10, low)
        assertEquals(250, high)
    }

    @Test
    fun `applyHistogramStretch maps bounds and skips narrow ranges`() {
        assertEquals(0, ImageProcessor.applyHistogramStretch(10, 10, 250))
        assertEquals(255, ImageProcessor.applyHistogramStretch(250, 10, 250))
        // (130-10)*255/(250-10) = 127.5 -> 128
        assertEquals(128, ImageProcessor.applyHistogramStretch(130, 10, 250))
        // Intervallo < 32: nessun stretch (immagine quasi piatta).
        assertEquals(100, ImageProcessor.applyHistogramStretch(100, 90, 110))
    }

    @Test
    fun `blendValues mixes enhanced with original at 55 percent`() {
        assertEquals(140.25f, ImageProcessor.blendValues(255f, 0f, 0.55f), 0.01f)
        assertEquals(114.75f, ImageProcessor.blendValues(0f, 255f, 0.55f), 0.01f)
        assertEquals(100f, ImageProcessor.blendValues(100f, 100f), 0.01f)
    }

    private fun rect(): List<ScanCorner> = listOf(
        ScanCorner(0.2f, 0.2f), ScanCorner(0.8f, 0.2f),
        ScanCorner(0.8f, 0.8f), ScanCorner(0.2f, 0.8f)
    )

    @Test
    fun `moveEdge Left moves only x of TL and BL, ignoring dy`() {
        val moved = ImageProcessor.moveEdge(rect(), edgeIndex = 3, deltaX = 0.1f, deltaY = 0.05f)
        assertEquals(ScanCorner(0.3f, 0.2f), moved[0])
        assertEquals(ScanCorner(0.3f, 0.8f), moved[3])
        assertEquals(ScanCorner(0.8f, 0.2f), moved[1])
        assertEquals(ScanCorner(0.8f, 0.8f), moved[2])
    }

    @Test
    fun `moveEdge Right moves only x of TR and BR`() {
        val moved = ImageProcessor.moveEdge(rect(), edgeIndex = 1, deltaX = -0.1f, deltaY = 0.2f)
        assertEquals(ScanCorner(0.7f, 0.2f), moved[1])
        assertEquals(ScanCorner(0.7f, 0.8f), moved[2])
        assertEquals(ScanCorner(0.2f, 0.2f), moved[0])
        assertEquals(ScanCorner(0.2f, 0.8f), moved[3])
    }

    @Test
    fun `moveEdge Top and Bottom move only y`() {
        val top = ImageProcessor.moveEdge(rect(), edgeIndex = 0, deltaX = 0.3f, deltaY = 0.1f)
        assertEquals(ScanCorner(0.2f, 0.3f), top[0])
        assertEquals(ScanCorner(0.8f, 0.3f), top[1])
        assertEquals(ScanCorner(0.8f, 0.8f), top[2])
        val bottom = ImageProcessor.moveEdge(rect(), edgeIndex = 2, deltaX = 0.3f, deltaY = -0.1f)
        assertEquals(ScanCorner(0.2f, 0.7f), bottom[3])
        assertEquals(ScanCorner(0.8f, 0.7f), bottom[2])
        assertEquals(ScanCorner(0.2f, 0.2f), bottom[0])
    }

    @Test
    fun `moveEdge keeps 15 percent separation from opposite side`() {
        val moved = ImageProcessor.moveEdge(rect(), edgeIndex = 3, deltaX = 0.6f, deltaY = 0f)
        // 0.8 - 0.15 = 0.65, non 0.8.
        assertEquals(0.65f, moved[0].x, 0.001f)
        assertEquals(0.65f, moved[3].x, 0.001f)
    }

    @Test
    fun `moveEdge clamps to unit bounds`() {
        val moved = ImageProcessor.moveEdge(rect(), edgeIndex = 3, deltaX = -1f, deltaY = 0f)
        assertEquals(0f, moved[0].x, 0.001f)
        assertEquals(0f, moved[3].x, 0.001f)
    }

    @Test
    fun `moveCorner TL moves left and top edges, keeping right and bottom`() {
        val moved = ImageProcessor.moveCorner(rect(), 0, ScanCorner(0.3f, 0.4f))
        assertEquals(ScanCorner(0.3f, 0.4f), moved[0])
        assertEquals(ScanCorner(0.8f, 0.4f), moved[1])
        assertEquals(ScanCorner(0.8f, 0.8f), moved[2])
        assertEquals(ScanCorner(0.3f, 0.8f), moved[3])
    }

    @Test
    fun `moveCorner BR moves right and bottom edges, keeping left and top`() {
        val moved = ImageProcessor.moveCorner(rect(), 2, ScanCorner(0.7f, 0.6f))
        assertEquals(ScanCorner(0.2f, 0.2f), moved[0])
        assertEquals(ScanCorner(0.7f, 0.2f), moved[1])
        assertEquals(ScanCorner(0.7f, 0.6f), moved[2])
        assertEquals(ScanCorner(0.2f, 0.6f), moved[3])
    }

    @Test
    fun `moveCorner clamps to unit bounds`() {
        val moved = ImageProcessor.moveCorner(rect(), 1, ScanCorner(1.5f, -0.2f))
        assertEquals(ScanCorner(1f, 0f), moved[1])
        assertEquals(ScanCorner(0.2f, 0f), moved[0])
        assertEquals(ScanCorner(1f, 0.8f), moved[2])
        assertEquals(0f, moved[0].y, 0.001f)
    }

    @Test
    fun `moveCorner keeps 15 percent separation from opposite side`() {
        val moved = ImageProcessor.moveCorner(rect(), 0, ScanCorner(0.79f, 0.79f))
        // 0.8 - 0.15 = 0.65 per entrambi i lati adiacenti.
        assertEquals(0.65f, moved[0].x, 0.001f)
        assertEquals(0.65f, moved[0].y, 0.001f)
        assertEquals(0.65f, moved[3].x, 0.001f)
        assertEquals(0.65f, moved[1].y, 0.001f)
    }

    @Test
    fun `moveCorner on a skewed quad snaps it to the bounding rectangle`() {
        val skewed = listOf(
            ScanCorner(0.25f, 0.2f), ScanCorner(0.75f, 0.25f),
            ScanCorner(0.8f, 0.75f), ScanCorner(0.2f, 0.7f)
        )
        val moved = ImageProcessor.moveCorner(skewed, 0, ScanCorner(0.3f, 0.3f))
        // Rettangolo circoscrivente (0.2..0.8 x 0.2..0.75), TL spostato a (0.3, 0.3).
        assertEquals(ScanCorner(0.3f, 0.3f), moved[0])
        assertEquals(ScanCorner(0.8f, 0.3f), moved[1])
        assertEquals(ScanCorner(0.8f, 0.75f), moved[2])
        assertEquals(ScanCorner(0.3f, 0.75f), moved[3])
    }

    @Test
    fun `moveCornerFree moves only the chosen vertex, skewing the quad`() {
        val moved = ImageProcessor.moveCornerFree(rect(), 0, ScanCorner(0.3f, 0.35f))
        assertEquals(ScanCorner(0.3f, 0.35f), moved[0])
        assertEquals(ScanCorner(0.8f, 0.2f), moved[1])
        assertEquals(ScanCorner(0.8f, 0.8f), moved[2])
        assertEquals(ScanCorner(0.2f, 0.8f), moved[3])
    }

    @Test
    fun `moveCornerFree clamps to unit bounds and keeps opposite separation`() {
        val moved = ImageProcessor.moveCornerFree(rect(), 1, ScanCorner(1.5f, -0.2f))
        assertEquals(ScanCorner(1f, 0f), moved[1])
        // Non attraversa il lato sinistro: 0.2 + 0.15 = 0.35.
        val blocked = ImageProcessor.moveCornerFree(rect(), 1, ScanCorner(0.1f, 0.2f))
        assertEquals(0.35f, blocked[1].x, 0.001f)
        assertEquals(0.2f, blocked[1].y, 0.001f)
    }

    @Test
    fun `moveCornerFree rejects a concave quad, keeping the previous corners`() {
        // BR trascinato "dentro": il quad diventerebbe concavo e
        // setPolyToPoly fallirebbe al salvataggio.
        val concave = listOf(
            ScanCorner(0.2f, 0.2f), ScanCorner(0.8f, 0.2f),
            ScanCorner(0.5f, 0.35f), ScanCorner(0.2f, 0.8f)
        )
        assertEquals(false, ImageProcessor.isStrictlyConvex(concave))
        assertEquals(rect(), ImageProcessor.moveCornerFree(rect(), 2, ScanCorner(0.5f, 0.35f)))
    }

    @Test
    fun `isStrictlyConvex accepts rectangles and skewed convex quads`() {
        assertEquals(true, ImageProcessor.isStrictlyConvex(rect()))
        assertEquals(
            true,
            ImageProcessor.isStrictlyConvex(
                listOf(
                    ScanCorner(0.25f, 0.2f), ScanCorner(0.75f, 0.25f),
                    ScanCorner(0.8f, 0.75f), ScanCorner(0.2f, 0.7f)
                )
            )
        )
    }

    @Test
    fun `isStrictlyConvex rejects collinear (degenerate) quads`() {
        assertEquals(
            false,
            ImageProcessor.isStrictlyConvex(
                listOf(
                    ScanCorner(0.2f, 0.2f), ScanCorner(0.5f, 0.2f),
                    ScanCorner(0.8f, 0.2f), ScanCorner(0.2f, 0.8f)
                )
            )
        )
    }

    @Test
    fun `toBoundingRect straightens a skewed quad`() {
        val skewed = listOf(
            ScanCorner(0.25f, 0.2f), ScanCorner(0.75f, 0.25f),
            ScanCorner(0.8f, 0.75f), ScanCorner(0.2f, 0.7f)
        )
        assertEquals(
            listOf(
                ScanCorner(0.2f, 0.2f), ScanCorner(0.8f, 0.2f),
                ScanCorner(0.8f, 0.75f), ScanCorner(0.2f, 0.75f)
            ),
            ImageProcessor.toBoundingRect(skewed)
        )
    }

    @Test
    fun `toBoundingRect leaves a rectangle unchanged`() {
        assertEquals(rect(), ImageProcessor.toBoundingRect(rect()))
    }
}
