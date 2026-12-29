package io.github.gentuser.folio

import io.github.gentuser.folio.ui.screens.deletePageDialogMessage
import io.github.gentuser.folio.ui.screens.deletePageDialogTitle
import org.junit.Assert.assertEquals
import org.junit.Test

class DeletePageDialogTest {

    @Test
    fun `single page title and message warn whole document will be deleted`() {
        assertEquals("Eliminare l'unica pagina?", deletePageDialogTitle(1))
        assertEquals(
            "Questa è l'unica pagina del documento. Eliminandola verrà eliminato l'intero documento.",
            deletePageDialogMessage(pageCount = 1, pageNumber = 1)
        )
    }

    @Test
    fun `multiple pages title and message keep other pages untouched`() {
        assertEquals("Eliminare questa pagina?", deletePageDialogTitle(2))
        assertEquals("Eliminare questa pagina?", deletePageDialogTitle(5))
        assertEquals(
            "Eliminare la pagina 3? Le altre pagine del documento resteranno invariate.",
            deletePageDialogMessage(pageCount = 5, pageNumber = 3)
        )
    }

    @Test
    fun `deleting last item of a multi-page document still uses multi-page text`() {
        // pages.size > 1 anche se l'utente cancella l'ultima della lista.
        assertEquals(
            "Eliminare la pagina 4? Le altre pagine del documento resteranno invariate.",
            deletePageDialogMessage(pageCount = 4, pageNumber = 4)
        )
    }
}
