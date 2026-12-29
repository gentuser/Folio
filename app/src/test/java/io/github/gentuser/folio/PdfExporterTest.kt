package io.github.gentuser.folio

import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.domain.PdfExporter
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfExporterTest {

    @Test
    fun `quality profiles cap long side and JPEG quality`() {
        assertEquals(55 to 1200, PdfQuality.LIGHT.jpegQuality to PdfQuality.LIGHT.maxDimension)
        assertEquals(75 to 1800, PdfQuality.MEDIUM.jpegQuality to PdfQuality.MEDIUM.maxDimension)
        assertEquals(90 to 2600, PdfQuality.ORIGINAL.jpegQuality to PdfQuality.ORIGINAL.maxDimension)
    }

    @Test
    fun `A4 portrait page is 595x842 points`() {
        val size = PdfExporter.pageSizePoints(
            PageFormat.A4_PORTRAIT, DocumentOrientation.PORTRAIT, 0.707f
        )
        assertEquals(595f, size.width, 0.01f)
        assertEquals(842f, size.height, 0.01f)
    }

    @Test
    fun `A4 landscape page is 842x595 points (mixed orientations)`() {
        val size = PdfExporter.pageSizePoints(
            PageFormat.A4_LANDSCAPE, DocumentOrientation.LANDSCAPE, 1.414f
        )
        assertEquals(842f, size.width, 0.01f)
        assertEquals(595f, size.height, 0.01f)
    }

    @Test
    fun `LETTER portrait is 612x792 and landscape swaps`() {
        val portrait = PdfExporter.pageSizePoints(
            PageFormat.LETTER, DocumentOrientation.PORTRAIT, 0.77f
        )
        val landscape = PdfExporter.pageSizePoints(
            PageFormat.LETTER, DocumentOrientation.LANDSCAPE, 1.29f
        )
        assertEquals(612f, portrait.width, 0.01f)
        assertEquals(792f, portrait.height, 0.01f)
        assertEquals(792f, landscape.width, 0.01f)
        assertEquals(612f, landscape.height, 0.01f)
    }

    @Test
    fun `AUTO follows crop aspect instead of fixed A4`() {
        val portrait = PdfExporter.pageSizePoints(
            PageFormat.AUTO, DocumentOrientation.PORTRAIT, 0.5f
        )
        assertEquals(421f, portrait.width, 0.01f)
        assertEquals(842f, portrait.height, 0.01f)
        val landscape = PdfExporter.pageSizePoints(
            PageFormat.AUTO, DocumentOrientation.LANDSCAPE, 1.5f
        )
        assertEquals(595f, landscape.width, 0.01f)
        assertEquals(595f / 1.5f, landscape.height, 0.01f)
    }

    @Test
    fun `RECEIPT keeps 226pt width and scales height by aspect`() {
        val size = PdfExporter.pageSizePoints(
            PageFormat.RECEIPT, DocumentOrientation.PORTRAIT, 3.7f
        )
        assertEquals(226f, size.width, 0.01f)
        assertEquals(226f * 3.7f, size.height, 0.01f)
    }

    @Test
    fun `FREE preserves bitmap aspect within A4 bounds`() {
        val size = PdfExporter.pageSizePoints(
            PageFormat.FREE, DocumentOrientation.PORTRAIT, 1.5f
        )
        assertEquals(595f, size.width, 0.01f)
        assertEquals(595f / 1.5f, size.height, 0.01f)
    }
}
