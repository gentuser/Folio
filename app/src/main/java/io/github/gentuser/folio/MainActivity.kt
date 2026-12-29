package io.github.gentuser.folio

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
