package io.github.gentuser.folio

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

class FolioApplication : Application() {

    companion object {
        const val PREFS_NAME = "folio_prefs"
        const val PREF_LANGUAGE = "language"
        /** Hint gesture 2 dita della firma mostrato gia' una volta. */
        const val PREF_SIGNATURE_GESTURE_HINT = "has_shown_signature_gesture_hint"
    }

    /**
     * Lingua scelta in Impostazioni (tag BCP 47, "" = sistema):
     * applicata qui, prima che qualsiasi View venga inflata. Senza
     * dipendenza AppCompat (non disponibile offline), la locale
     * viene impostata manualmente sulla Configuration del Context.
     */
    override fun attachBaseContext(base: Context) {
        val tag = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_LANGUAGE, "") ?: ""
        if (tag.isBlank()) {
            super.attachBaseContext(base)
            return
        }
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(base.createConfigurationContext(config))
    }
}
