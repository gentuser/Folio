package io.github.gentuser.folio.ui.components

import android.app.Activity
import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.R

/** Biometria forte + credenziale dispositivo (PIN): il fallback PIN e' gestito dal sistema. */
private val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG or
    BiometricManager.Authenticators.DEVICE_CREDENTIAL

/** True se su questo dispositivo e' disponibile biometria o credenziale. */
fun biometricAvailable(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) ==
        BiometricManager.BIOMETRIC_SUCCESS

/**
 * Dialogo di sblocco con [BiometricPrompt] (impronta / PIN). Con
 * [autoPrompt] il prompt parte all'apertura; altrimenti serve un
 * tocco su "Sblocca". Successo -> [onSuccess] (il chiamante chiude il
 * dialogo e marca lo sblocco in [io.github.gentuser.folio.domain.AppLockSession]);
 * errore/cancellazione -> messaggio + "Riprova". Mai eccezioni verso
 * la UI.
 */
@Composable
fun BiometricUnlockDialog(
    visible: Boolean,
    title: String,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit,
    autoPrompt: Boolean = false
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var promptGeneration by remember { mutableStateOf(0) }
    var prompting by remember { mutableStateOf(false) }

    fun launchPrompt() {
        val viewModelStoreOwner = activity as? androidx.lifecycle.ViewModelStoreOwner
        if (activity == null || viewModelStoreOwner == null || prompting) return
        prompting = true
        errorMessage = null
        // Costruttore Context-based (1.4.0): funziona anche con
        // ComponentActivity, non solo FragmentActivity.
        val prompt = BiometricPrompt(
            context,
            lifecycleOwner,
            viewModelStoreOwner,
            Runnable { },
            androidx.core.content.ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    prompting = false
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    prompting = false
                    // Cancellazione utente (ERROR_USER_CANCELED / NEGATIVE_BUTTON):
                    // chiude senza allarme, cosi' la navigazione resta ferma.
                    if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onDismiss()
                    } else {
                        errorMessage = errString.toString()
                    }
                }

                override fun onAuthenticationFailed() {
                    prompting = false
                    errorMessage = context.getString(R.string.unlock_failed)
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(context.getString(R.string.unlock_message))
                .setAllowedAuthenticators(AUTHENTICATORS)
                .setConfirmationRequired(false)
                .build()
        )
    }

    LaunchedEffect(visible, autoPrompt) {
        if (visible && autoPrompt) launchPrompt()
    }

    if (!visible) return
    val available = biometricAvailable(context)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    if (available) context.getString(R.string.unlock_message)
                    else context.getString(R.string.unlock_unavailable)
                )
                if (!errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(errorMessage!!, color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (available) {
                TextButton(
                    onClick = { promptGeneration++; launchPrompt() },
                    enabled = !prompting
                ) {
                    Text(
                        if (errorMessage != null || promptGeneration > 0)
                            stringResource(R.string.unlock_retry)
                        else stringResource(R.string.lock_screen_unlock)
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.unlock_cancel)) }
        }
    )
}
