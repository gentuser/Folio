package io.github.gentuser.folio

import io.github.gentuser.folio.ui.components.workspaceDisplayRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Nomi predefiniti localizzati solo per visualizzazione; gli altri invariati. */
class WorkspaceDisplayTest {

    @Test
    fun `canonical defaults map to localized resources`() {
        assertEquals(R.string.workspace_general, workspaceDisplayRes("Generale"))
        assertEquals(R.string.workspace_receipts, workspaceDisplayRes("Ricevute"))
        assertEquals(R.string.workspace_contracts, workspaceDisplayRes("Contratti"))
        assertEquals(R.string.workspace_notes, workspaceDisplayRes("Note"))
        assertEquals(R.string.workspace_general, workspaceDisplayRes("generale"))
    }

    @Test
    fun `custom workspace names have no localized resource`() {
        assertNull(workspaceDisplayRes("Fiscale"))
        assertNull(workspaceDisplayRes("Mio archivio"))
    }
}
