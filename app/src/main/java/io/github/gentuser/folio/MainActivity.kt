package io.github.gentuser.folio

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.rememberNavController
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.ui.navigation.FolioNavHost
import io.github.gentuser.folio.ui.theme.FolioTheme

class MainActivity : ComponentActivity() {

    private lateinit var repository: DocumentRepository

    /**
     * Applica la lingua salvata in Impostazioni alle risorse
     * dell'Activity: senza questo, stringResource in Compose resterebbe
     * nella lingua di sistema anche dopo la scelta in Impostazioni.
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(FolioApplication.applySavedLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repository = DocumentRepository(applicationContext)
        setContent {
            FolioTheme {
                val navController = rememberNavController()
                FolioNavHost(
                    navController = navController,
                    repository = repository
                )
            }
        }
    }
}
