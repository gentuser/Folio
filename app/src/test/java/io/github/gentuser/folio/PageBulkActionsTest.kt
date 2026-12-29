package io.github.gentuser.folio

import io.github.gentuser.folio.data.model.DocumentOrientation
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.domain.DocumentComposer
import io.github.gentuser.folio.ui.screens.DocumentDetailViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageBulkActionsTest {

    @Test
    fun `upLayout two-up stacks one column of two cells`() {
        val cells = DocumentComposer.upLayout(
            sheetWidthPx = 1654, sheetHeightPx = 2339,
            columns = 1, rows = 2, marginPx = 48, gapPx = 24
        )
        assertEquals(2, cells.size)
        assertEquals(48, cells[0].left)
        assertEquals(48, cells[0].top)
        assertEquals(1558, cells[0].width)
        assertEquals(cells[0].height, cells[1].height)
        assertEquals(48, cells[1].left)
        assertEquals(cells[0].top + cells[0].height + 24, cells[1].top)
        // 2219 px disponibili / 2 = 1109 (1 px di resto dalla divisione).
        assertEquals(1109, cells[0].height)
        assertTrue(cells[1].top + cells[1].height <= 2339 - 48)
    }

    @Test
    fun `upLayout four-up is a two by two grid`() {
        val cells = DocumentComposer.upLayout(
            sheetWidthPx = 1654, sheetHeightPx = 2339,
            columns = 2, rows = 2, marginPx = 48, gapPx = 24
        )
        assertEquals(4, cells.size)
        assertEquals(cells[0].width, cells[1].width)
        assertEquals(cells[0].height, cells[2].height)
        assertEquals(cells[0].left + cells[0].width + 24, cells[1].left)
        assertEquals(cells[0].top + cells[0].height + 24, cells[2].top)
        assertEquals(cells[1].left, cells[3].left)
        assertEquals(cells[2].top, cells[3].top)
    }

    @Test
    fun `aggregateGroups chunks consecutive indices with remainder`() {
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3)),
            DocumentDetailViewModel.aggregateGroups(4, 2)
        )
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3), listOf(4)),
            DocumentDetailViewModel.aggregateGroups(5, 2)
        )
        assertEquals(
            listOf(listOf(0, 1, 2, 3), listOf(4)),
            DocumentDetailViewModel.aggregateGroups(5, 4)
        )
        assertEquals(emptyList<List<Int>>(), DocumentDetailViewModel.aggregateGroups(0, 2))
    }

    @Test
    fun `rotation by 90 swaps orientation and A4 format both ways`() {
        assertEquals(
            DocumentOrientation.LANDSCAPE,
            DocumentDetailViewModel.rotatedOrientation(DocumentOrientation.PORTRAIT, 90)
        )
        assertEquals(
            DocumentOrientation.PORTRAIT,
            DocumentDetailViewModel.rotatedOrientation(DocumentOrientation.LANDSCAPE, -90)
        )
        assertEquals(
            PageFormat.A4_LANDSCAPE,
            DocumentDetailViewModel.rotatedFormat(PageFormat.A4_PORTRAIT, 90)
        )
        assertEquals(
            PageFormat.A4_PORTRAIT,
            DocumentDetailViewModel.rotatedFormat(PageFormat.A4_LANDSCAPE, -90)
        )
    }

    @Test
    fun `sheetLandscapeFor follows majority of page orientations`() {
        val portrait = 2829 to 4000
        val landscape = 4000 to 2829
        assertEquals(false, DocumentComposer.sheetLandscapeFor(listOf(portrait, portrait)))
        assertEquals(false, DocumentComposer.sheetLandscapeFor(listOf(portrait, portrait, landscape)))
        assertEquals(true, DocumentComposer.sheetLandscapeFor(listOf(landscape, landscape)))
        assertEquals(true, DocumentComposer.sheetLandscapeFor(listOf(portrait, landscape, landscape)))
        assertEquals(false, DocumentComposer.sheetLandscapeFor(emptyList()))
        // Parita': decide la prima pagina del gruppo.
        assertEquals(false, DocumentComposer.sheetLandscapeFor(listOf(portrait, landscape)))
        assertEquals(true, DocumentComposer.sheetLandscapeFor(listOf(landscape, portrait)))
    }

    @Test
    fun `aggregateLayout stacks two-up vertically and pairs them horizontally`() {
        assertEquals(1 to 2, DocumentComposer.aggregateLayout(2, landscape = false))
        assertEquals(2 to 1, DocumentComposer.aggregateLayout(2, landscape = true))
        assertEquals(2 to 2, DocumentComposer.aggregateLayout(4, landscape = false))
        assertEquals(2 to 2, DocumentComposer.aggregateLayout(4, landscape = true))
    }

    @Test
    fun `rotation by 180 keeps orientation and format`() {
        assertEquals(
            DocumentOrientation.PORTRAIT,
            DocumentDetailViewModel.rotatedOrientation(DocumentOrientation.PORTRAIT, 180)
        )
        assertEquals(
            PageFormat.A4_PORTRAIT,
            DocumentDetailViewModel.rotatedFormat(PageFormat.A4_PORTRAIT, 180)
        )
        assertEquals(
            PageFormat.AUTO,
            DocumentDetailViewModel.rotatedFormat(PageFormat.AUTO, 90)
        )
    }
}
