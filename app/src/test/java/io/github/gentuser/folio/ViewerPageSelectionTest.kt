package io.github.gentuser.folio

import io.github.gentuser.folio.ui.screens.VisibleItemRect
import io.github.gentuser.folio.ui.screens.currentPageIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerPageSelectionTest {

    @Test
    fun `top page wins when both small pages are fully visible`() {
        // Il bug segnalato: due pagine piccole sullo schermo -> deve
        // vincere la prima (in alto), non quella di sotto.
        val visible = listOf(
            VisibleItemRect(index = 0, offset = 0, size = 740),
            VisibleItemRect(index = 1, offset = 760, size = 950)
        )
        assertEquals(0, currentPageIndex(visible, viewportHeight = 2000, fallback = 1))
    }

    @Test
    fun `next page becomes current when top drops below half visible`() {
        val visible = listOf(
            VisibleItemRect(index = 0, offset = -500, size = 740),
            VisibleItemRect(index = 1, offset = 260, size = 950)
        )
        assertEquals(1, currentPageIndex(visible, viewportHeight = 2000, fallback = 0))
    }

    @Test
    fun `exactly half visible still counts as current`() {
        val visible = listOf(
            VisibleItemRect(index = 0, offset = -370, size = 740),
            VisibleItemRect(index = 1, offset = 390, size = 950)
        )
        assertEquals(0, currentPageIndex(visible, viewportHeight = 2000, fallback = 1))
    }

    @Test
    fun `falls back to most visible when none reaches half`() {
        val visible = listOf(
            VisibleItemRect(index = 0, offset = -600, size = 740),
            VisibleItemRect(index = 1, offset = 160, size = 950),
            VisibleItemRect(index = 2, offset = 1130, size = 950)
        )
        // Viewport 1000px: pagina 0 visibile 140px, pagina 1 840px, pagina 2 0px.
        assertEquals(1, currentPageIndex(visible, viewportHeight = 1000, fallback = 0))
    }

    @Test
    fun `empty visible list returns fallback`() {
        assertEquals(3, currentPageIndex(emptyList(), viewportHeight = 2000, fallback = 3))
    }

    @Test
    fun `single partially visible page is current`() {
        val visible = listOf(VisibleItemRect(index = 2, offset = 1200, size = 950))
        assertEquals(2, currentPageIndex(visible, viewportHeight = 2000, fallback = 0))
    }
}
