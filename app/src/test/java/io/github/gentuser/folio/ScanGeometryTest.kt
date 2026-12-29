package io.github.gentuser.folio

import io.github.gentuser.folio.data.model.ScanCorner
import io.github.gentuser.folio.data.model.ScanGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanGeometryTest {

    @Test
    fun `fitRect letterboxes wide image in square container`() {
        val rect = ScanGeometry.fitRect(1000f, 1000f, 2000f, 1000f)
        assertEquals(0.5f, rect.scale, 0.001f)
        assertEquals(1000f, rect.width, 0.001f)
        assertEquals(500f, rect.height, 0.001f)
        assertEquals(0f, rect.left, 0.001f)
        assertEquals(250f, rect.top, 0.001f)
    }

    @Test
    fun `fitRect letterboxes tall image in wide container`() {
        val rect = ScanGeometry.fitRect(1200f, 800f, 1000f, 2000f)
        assertEquals(0.4f, rect.scale, 0.001f)
        assertEquals(400f, rect.width, 0.001f)
        assertEquals(800f, rect.height, 0.001f)
        assertEquals(400f, rect.left, 0.001f)
        assertEquals(0f, rect.top, 0.001f)
    }

    @Test
    fun `fillRect crops wide image in tall preview`() {
        // Preview 1080x2400, immagine 4000x3000: scale da altezza, offsetX negativo.
        val rect = ScanGeometry.fillRect(1080f, 2400f, 4000f, 3000f)
        assertEquals(0.8f, rect.scale, 0.001f)
        assertEquals(3200f, rect.width, 0.001f)
        assertEquals(2400f, rect.height, 0.001f)
        assertEquals(-1060f, rect.left, 0.001f)
        assertEquals(0f, rect.top, 0.001f)
    }

    @Test
    fun `cornersForAspect fits A4 portrait into square image centered`() {
        // Immagine quadrata, foglio verticale: altezza piena (0.02..0.98),
        // larghezza dx = 0.96 * 0.707... centrata.
        val corners = ScanGeometry.cornersForAspect(1000, 1000, 210f / 297f)
        val dx = 0.96f * (210f / 297f)
        assertEquals(0.02f, corners[0].y, 0.0001f)
        assertEquals(0.98f, corners[2].y, 0.0001f)
        assertEquals((1f - dx) / 2f, corners[0].x, 0.0001f)
        assertEquals((1f - dx) / 2f + dx, corners[1].x, 0.0001f)
    }

    @Test
    fun `cornersForAspect fits landscape aspect into tall image`() {
        // Immagine alta, foglio orizzontale: larghezza piena (0.02..0.98),
        // altezza dy = 0.96 * 0.45 / 1.414... centrata.
        val corners = ScanGeometry.cornersForAspect(900, 2000, 297f / 210f)
        val dy = 0.96f * 0.45f / (297f / 210f)
        assertEquals(0.02f, corners[0].x, 0.0001f)
        assertEquals(0.98f, corners[1].x, 0.0001f)
        assertEquals((1f - dy) / 2f, corners[0].y, 0.0001f)
        assertEquals((1f - dy) / 2f + dy, corners[2].y, 0.0001f)
    }

    @Test
    fun `idGuideRect honors ID-1 aspect and stays inside container`() {
        val rect = ScanGeometry.idGuideRect(1080f, 2400f, 85.6f / 53.98f)
        assertEquals(1080f * 0.88f, rect.width, 0.01f)
        assertEquals(rect.width / (85.6f / 53.98f), rect.height, 0.01f)
        assertEquals(0f + (1080f - rect.width) / 2f, rect.left, 0.01f)
        assertEquals(2400f * 0.32f, rect.top, 0.01f)
    }

    @Test
    fun `idGuideRect caps height at half container for wide aspect`() {
        val rect = ScanGeometry.idGuideRect(2000f, 1000f, 297f / 210f)
        assertEquals(500f, rect.height, 0.01f)
        assertEquals(500f * (297f / 210f), rect.width, 0.01f)
    }

    @Test
    fun `initialCropCorners uses explicit ID guide rect when given`() {
        val guide = ScanGeometry.idGuideRect(1080f, 2400f, 85.6f / 53.98f)
        val corners = ScanGeometry.initialCropCorners(900, 2000, 1080f, 2400f, guideRect = guide)
        assertEquals(guide.left / 1080f, corners[0].x, 0.0001f)
        assertEquals(guide.top / 2400f, corners[0].y, 0.0001f)
        assertEquals(guide.right / 1080f, corners[1].x, 0.0001f)
    }

    @Test
    fun `insetCorners shrinks axis-aligned quad by fraction on each side`() {
        val rect = listOf(
            ScanCorner(0.1f, 0.2f), ScanCorner(0.9f, 0.2f),
            ScanCorner(0.9f, 0.8f), ScanCorner(0.1f, 0.8f)
        )
        val inset = ScanGeometry.insetCorners(rect, 0.025f)
        // 2,5% della larghezza (0.8) = 0.02; 2,5% dell'altezza (0.6) = 0.015.
        assertEquals(0.12f, inset[0].x, 0.0001f)
        assertEquals(0.215f, inset[0].y, 0.0001f)
        assertEquals(0.88f, inset[1].x, 0.0001f)
        assertEquals(0.785f, inset[3].y, 0.0001f)
    }

    @Test
    fun `guideRectForAspect fits A4 portrait inside tall preview with margins`() {
        val rect = ScanGeometry.guideRectForAspect(1080f, 2400f, 210f / 297f)
        assertEquals(1080f * 0.92f, rect.width, 0.01f)
        assertEquals(rect.width / (210f / 297f), rect.height, 0.01f)
        assertEquals((1080f - rect.width) / 2f, rect.left, 0.01f)
        assertTrue(rect.height <= 2400f * 0.88f)
    }

    @Test
    fun `guideRectForAspect is width-limited for wide aspect in tall preview`() {
        val rect = ScanGeometry.guideRectForAspect(1080f, 2400f, 297f / 210f)
        assertEquals(1080f * 0.92f, rect.width, 0.01f)
        assertEquals(rect.width / (297f / 210f), rect.height, 0.01f)
        assertTrue(rect.height <= 2400f * 0.88f)
    }

    @Test
    fun `guideRectForAspect caps height for wide aspect in short preview`() {
        val rect = ScanGeometry.guideRectForAspect(2000f, 1000f, 297f / 210f)
        assertEquals(1000f * 0.88f, rect.height, 0.01f)
        assertEquals(rect.height * (297f / 210f), rect.width, 0.01f)
    }

    @Test
    fun `guideRectForAspect with null aspect falls back to fixed insets`() {
        val free = ScanGeometry.guideRectForAspect(1080f, 2400f, null)
        val fixed = ScanGeometry.guideRect(1080f, 2400f)
        assertEquals(fixed.left, free.left, 0.01f)
        assertEquals(fixed.top, free.top, 0.01f)
        assertEquals(fixed.width, free.width, 0.01f)
        assertEquals(fixed.height, free.height, 0.01f)
    }

    @Test
    fun `initialCropCorners projects A4 guide aspect through FIT_CENTER`() {
        val corners = ScanGeometry.initialCropCorners(900, 2000, 1080f, 2400f, guideAspect = 210f / 297f)
        val guide = ScanGeometry.guideRectForAspect(1080f, 2400f, 210f / 297f)
        assertEquals(guide.left / 1080f, corners[0].x, 0.0001f)
        assertEquals(guide.top / 2400f, corners[0].y, 0.0001f)
        assertEquals(guide.right / 1080f, corners[1].x, 0.0001f)
        assertEquals(guide.bottom / 2400f, corners[2].y, 0.0001f)
    }

    @Test
    fun `initialCropCorners projects camera guide through FIT_CENTER`() {
        // Con lo stesso ViewPort, la foto ha lo stesso rapporto della preview:
        // preview 1080x2400, bitmap ruota EXIF 900x2000 (stesso rapporto).
        // Cornice 6%/12%: left=64.8, top=288, right=1015.2, bottom=2112.
        val corners = ScanGeometry.initialCropCorners(900, 2000, 1080f, 2400f)
        assertEquals(0.06f, corners[0].x, 0.0001f)
        assertEquals(0.12f, corners[0].y, 0.0001f)
        assertEquals(0.94f, corners[1].x, 0.0001f)
        assertEquals(0.12f, corners[1].y, 0.0001f)
        assertEquals(0.94f, corners[2].x, 0.0001f)
        assertEquals(0.88f, corners[2].y, 0.0001f)
        assertEquals(0.06f, corners[3].x, 0.0001f)
        assertEquals(0.88f, corners[3].y, 0.0001f)
    }

    @Test
    fun `initialCropCorners without preview falls back to guide fractions on image`() {
        val corners = ScanGeometry.initialCropCorners(2000, 3000)
        assertEquals(ScanCorner(0.06f, 0.12f), corners[0])
        assertEquals(ScanCorner(0.94f, 0.12f), corners[1])
        assertEquals(ScanCorner(0.94f, 0.88f), corners[2])
        assertEquals(ScanCorner(0.06f, 0.88f), corners[3])
    }

    @Test
    fun `cornersFromContainerRect clamps to unit bounds`() {
        val corners = ScanGeometry.cornersFromContainerRect(
            containerRect = ScanGeometry.ContentRect(left = -50f, top = -50f, width = 1100f, height = 1100f, scale = 1f),
            imageRect = ScanGeometry.ContentRect(left = 100f, top = 100f, width = 800f, height = 800f, scale = 1f)
        )
        assertEquals(ScanCorner(0f, 0f), corners[0])
        assertEquals(ScanCorner(1f, 1f), corners[2])
    }

    @Test
    fun `NormalizedRect corners are TL TR BR BL in order`() {
        val rect = ScanGeometry.NormalizedRect(0.1f, 0.2f, 0.9f, 0.8f)
        assertEquals(
            listOf(
                ScanCorner(0.1f, 0.2f), ScanCorner(0.9f, 0.2f),
                ScanCorner(0.9f, 0.8f), ScanCorner(0.1f, 0.8f)
            ),
            rect.corners()
        )
    }

    @Test
    fun `NormalizedRect scales to pixel ContentRect`() {
        val scaled = ScanGeometry.NormalizedRect(0.25f, 0.5f, 0.75f, 0.75f)
            .toContentRect(400f, 200f)
        assertEquals(100f, scaled.left, 0.0001f)
        assertEquals(100f, scaled.top, 0.0001f)
        assertEquals(200f, scaled.width, 0.0001f)
        assertEquals(50f, scaled.height, 0.0001f)
    }

    @Test
    fun `quadPoint interpolates bilinearly inside the crop quad`() {
        val corners = listOf(
            io.github.gentuser.folio.data.model.ScanCorner(0.1f, 0.2f),
            io.github.gentuser.folio.data.model.ScanCorner(0.9f, 0.2f),
            io.github.gentuser.folio.data.model.ScanCorner(0.9f, 0.8f),
            io.github.gentuser.folio.data.model.ScanCorner(0.1f, 0.8f)
        )
        val center = ScanGeometry.quadPoint(corners, 0.5f, 0.5f)
        assertEquals(0.5f, center.x, 0.0001f)
        assertEquals(0.5f, center.y, 0.0001f)
        val topLeft = ScanGeometry.quadPoint(corners, 0f, 0f)
        assertEquals(0.1f, topLeft.x, 0.0001f)
        assertEquals(0.2f, topLeft.y, 0.0001f)
    }

    @Test
    fun `OverlayTransform clamps position and scale`() {
        val t = io.github.gentuser.folio.data.model.OverlayTransform()
        assertEquals(1f, t.movedBy(2f, 2f).centerX, 0.0001f)
        assertEquals(0f, t.movedBy(-2f, -2f).centerY, 0.0001f)
        assertEquals(1.0f, t.scaledBy(10f, 0.05f, 1.0f).scale, 0.0001f)
        assertEquals(0.05f, t.scaledBy(0.001f, 0.05f, 1.0f).scale, 0.0001f)
        assertEquals(10f, t.rotatedBy(370f).rotationDegrees, 0.0001f)
    }

    @Test
    fun `guideRect uses shared 6 percent x and 12 percent y insets`() {
        val rect = ScanGeometry.guideRect(1000f, 2000f)
        assertEquals(60f, rect.left, 0.001f)
        assertEquals(240f, rect.top, 0.001f)
        assertEquals(880f, rect.width, 0.001f)
        assertEquals(1520f, rect.height, 0.001f)
    }
}
