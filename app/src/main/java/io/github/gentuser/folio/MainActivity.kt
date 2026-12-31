package io.github.gentuser.folio

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.domain.AppLock
import io.github.gentuser.folio.domain.AppLockSession
import io.github.gentuser.folio.ui.components.BiometricUnlockDialog
import io.github.gentuser.folio.ui.navigation.FolioNavHost
import io.github.gentuser.folio.ui.theme.FolioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainActivity : ComponentActivity() {

    private lateinit var repository: DocumentRepository

    /** Blocco app (biometria/PIN): attivo all'avvio e dopo background prolungato. */
    private val _locked = MutableStateFlow(false)
    private val lockedFlow = _locked.asStateFlow()
    private var backgroundedAtMillis: Long = 0L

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
        // All'avvio freddo con blocco attivo: schermo di blocco prima
        // di qualsiasi contenuto (Home inclusa).
        if (AppLock.isEnabled(this) && !AppLockSession.appUnlocked) {
            _locked.value = true
        }
        setContent {
            FolioTheme {
                val locked by lockedFlow.collectAsState()
                val context = LocalContext.current
                if (locked) {
                    AppLockScreen(
                        onUnlocked = {
                            AppLockSession.unlockApp()
                            _locked.value = false
                        },
                        onDisableLock = {
                            AppLock.setEnabled(context, false)
                            AppLockSession.unlockApp()
                            _locked.value = false
                        }
                    )
                } else {
                    val navController = rememberNavController()
                    FolioNavHost(
                        navController = navController,
                        repository = repository
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        backgroundedAtMillis = System.currentTimeMillis()
        // App in background (blocca schermo, altra app): gli sblocchi
        // per area di lavoro scadono subito, cosi' al ritorno serve
        // di nuovo biometria o PIN, indipendentemente dal blocco app.
        AppLockSession.relockWorkspaces()
    }

    override fun onStart() {
        super.onStart()
        // Ritorno da background prolungato (>30 s) con blocco attivo:
        // risblocca la sessione e mostra di nuovo lo schermo di blocco.
        val elapsed = System.currentTimeMillis() - backgroundedAtMillis
        if (AppLock.isEnabled(this) && backgroundedAtMillis != 0L && elapsed > 30_000L) {
            AppLockSession.relock()
            _locked.value = true
        }
        backgroundedAtMillis = 0L
    }
}

/** Schermo di blocco app: prompt biometrico automatico + disattivazione esplicita. */
@androidx.compose.runtime.Composable
private fun AppLockScreen(
    onUnlocked: () -> Unit,
    onDisableLock: () -> Unit
) {
    var showPrompt by remember { mutableStateOf(true) }
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.lock_screen_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.lock_screen_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = { showPrompt = true }) {
                Text(stringResource(R.string.lock_screen_unlock))
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDisableLock) {
                Text(stringResource(R.string.lock_screen_disable))
            }
        }
    }
    BiometricUnlockDialog(
        visible = showPrompt,
        title = stringResource(R.string.lock_screen_title),
        onSuccess = {
            showPrompt = false
            onUnlocked()
        },
        onDismiss = { showPrompt = false },
        autoPrompt = true
    )
}
