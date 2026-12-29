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
    fun `moveCorner moves only the chosen vertex`() {
        val moved = ImageProcessor.moveCorner(rect(), 0, ScanCorner(0.3f, 0.4f))
        assertEquals(ScanCorner(0.3f, 0.4f), moved[0])
        assertEquals(ScanCorner(0.8f, 0.2f), moved[1])
        assertEquals(ScanCorner(0.8f, 0.8f), moved[2])
        assertEquals(ScanCorner(0.2f, 0.8f), moved[3])
    }

    @Test
    fun `moveCorner clamps to unit bounds`() {
        val moved = ImageProcessor.moveCorner(rect(), 1, ScanCorner(1.5f, -0.2f))
        assertEquals(1f, moved[1].x, 0.001f)
        assertEquals(0f, moved[1].y, 0.001f)
    }
}
