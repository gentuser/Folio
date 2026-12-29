package io.github.gentuser.folio

import io.github.gentuser.folio.ui.screens.DocumentDetailViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageReorderTest {

    private val ids = listOf(10L, 20L, 30L, 40L)

    @Test
    fun `moving first page to end rotates order`() {
        assertEquals(listOf(20L, 30L, 40L, 10L), DocumentDetailViewModel.reorderedIds(ids, 10L, 3))
    }

    @Test
    fun `moving last page to front rotates order`() {
        assertEquals(listOf(40L, 10L, 20L, 30L), DocumentDetailViewModel.reorderedIds(ids, 40L, 0))
    }

    @Test
    fun `moving middle page one step swaps neighbors`() {
        assertEquals(listOf(10L, 30L, 20L, 40L), DocumentDetailViewModel.reorderedIds(ids, 20L, 2))
        assertEquals(listOf(30L, 10L, 20L, 40L), DocumentDetailViewModel.reorderedIds(ids, 30L, 0))
    }

    @Test
    fun `same position, unknown id and out of range are no-ops`() {
        assertNull(DocumentDetailViewModel.reorderedIds(ids, 20L, 1))
        assertNull(DocumentDetailViewModel.reorderedIds(ids, 99L, 0))
        assertNull(DocumentDetailViewModel.reorderedIds(ids, 10L, -1))
        assertNull(DocumentDetailViewModel.reorderedIds(ids, 10L, 4))
        assertNull(DocumentDetailViewModel.reorderedIds(emptyList(), 10L, 0))
    }
}
