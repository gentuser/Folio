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
        /** Blocco app all'avvio (biometria / PIN via BiometricPrompt). */
        const val PREF_APP_LOCK_ENABLED = "app_lock_enabled"
        /** Auto-scatto in fotocamera quando il foglio e' fermo e inquadrato. */
        const val PREF_AUTO_CAPTURE = "auto_capture_enabled"

        /**
         * Applica la lingua scelta in Impostazioni (tag BCP 47, "" =
         * sistema) al contesto. Senza dipendenza AppCompat (non
         * disponibile offline), la locale viene impostata manualmente
         * sulla Configuration del Context. Va chiamata da
         * attachBaseContext di Application E di Activity: la locale
         * applicata solo al contesto Application non si propaga alle
         * risorse dell'Activity (quindi Compose non la vede).
         */
        fun applySavedLocale(base: Context): Context {
            val tag = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_LANGUAGE, "") ?: ""
            if (tag.isBlank()) return base
            val locale = Locale.forLanguageTag(tag)
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            return base.createConfigurationContext(config)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Fornisce a OcrManager (Tesseract) filesDir/tessdata e la
        // preferenza di lingua: le firme recognize* non prendono Context.
        io.github.gentuser.folio.domain.OcrManager.init(this)
    }

    /**
     * Lingua scelta in Impostazioni (tag BCP 47, "" = sistema),
     * applicata prima che qualsiasi View venga inflata.
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(applySavedLocale(base))
    }
}
