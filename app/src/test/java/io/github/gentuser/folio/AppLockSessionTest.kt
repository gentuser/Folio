package io.github.gentuser.folio

import io.github.gentuser.folio.domain.AppLockSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Scadenza degli sblocchi per area di lavoro: vanno ripetuti con
 * biometria/PIN a ogni uscita da primo piano (onStop), anche se il
 * blocco app è disattivato.
 */
class AppLockSessionTest {

    @Before
    fun reset() = AppLockSession.relock()

    @Test
    fun unlockWorkspace_thenRelockWorkspaces_requiresReauth() {
        AppLockSession.unlockWorkspace("Ricevute")
        assertTrue(AppLockSession.isWorkspaceUnlocked("Ricevute"))

        AppLockSession.relockWorkspaces()

        assertFalse(AppLockSession.isWorkspaceUnlocked("Ricevute"))
    }

    @Test
    fun relockWorkspaces_doesNotTouchAppUnlock() {
        AppLockSession.unlockApp()
        AppLockSession.unlockWorkspace("Contratti")

        AppLockSession.relockWorkspaces()

        assertTrue(AppLockSession.appUnlocked)
        assertFalse(AppLockSession.isWorkspaceUnlocked("Contratti"))
    }

    @Test
    fun relock_clearsBothAppAndWorkspaces() {
        AppLockSession.unlockApp()
        AppLockSession.unlockWorkspace("Note")

        AppLockSession.relock()

        assertFalse(AppLockSession.appUnlocked)
        assertFalse(AppLockSession.isWorkspaceUnlocked("Note"))
    }

    @Test
    fun unlockIsCaseInsensitive() {
        AppLockSession.unlockWorkspace("ricevute")
        assertTrue(AppLockSession.isWorkspaceUnlocked("Ricevute"))
    }
}
