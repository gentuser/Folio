package io.github.gentuser.folio.domain

import android.content.Context
import io.github.gentuser.folio.FolioApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Preferenze persistenti del blocco app (biometria / PIN). */
object AppLock {

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(FolioApplication.PREF_APP_LOCK_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(FolioApplication.PREF_APP_LOCK_ENABLED, enabled).commit()
    }

    fun isAutoCaptureEnabled(context: Context): Boolean =
        prefs(context).getBoolean(FolioApplication.PREF_AUTO_CAPTURE, true)

    fun setAutoCaptureEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(FolioApplication.PREF_AUTO_CAPTURE, enabled).commit()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(FolioApplication.PREFS_NAME, Context.MODE_PRIVATE)
}

/**
 * Stato di sblocco della sessione corrente (solo in memoria): muore con
 * il processo, quindi riavvio o background prolungato richiamano il
 * prompt. Un'area sbloccata resta accessibile per tutta la sessione.
 */
object AppLockSession {

    private val _unlockedWorkspaces = MutableStateFlow<Set<String>>(emptySet())
    val unlockedWorkspaces: StateFlow<Set<String>> = _unlockedWorkspaces.asStateFlow()

    @Volatile
    var appUnlocked: Boolean = false
        private set

    fun isWorkspaceUnlocked(displayName: String): Boolean =
        _unlockedWorkspaces.value.any { it.equals(displayName, ignoreCase = true) }

    fun unlockWorkspace(displayName: String) {
        _unlockedWorkspaces.value = _unlockedWorkspaces.value + displayName
    }

    fun unlockApp() {
        appUnlocked = true
    }

    fun relock() {
        appUnlocked = false
        _unlockedWorkspaces.value = emptySet()
    }
}
