package io.github.gentuser.folio.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.data.model.WorkspaceNameValidator

/**
 * Dialog di creazione/rinomina area di lavoro, condiviso da Home e
 * Impostazioni. Valida localmente con [WorkspaceNameValidator] (messaggio
 * sotto al campo, mai eccezioni) e, in rinomina, avverte che anche la
 * cartella su disco verra' rinominata nel nuovo `folderName`.
 * La validazione autoritativa resta nel repository.
 */
@Composable
fun WorkspaceNameDialog(
    title: String,
    initialValue: String,
    existing: List<WorkspaceNameValidator.ExistingWorkspace>,
    isRename: Boolean,
    oldFolderName: String? = null,
    confirmLabel: String = "Salva",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draft by remember { mutableStateOf(initialValue) }
    var error by remember { mutableStateOf<String?>(null) }
    val folderPreview = WorkspaceNameValidator.folderNameFor(draft)
        .takeIf { it.isNotBlank() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; error = null },
                    label = { Text("Nome area di lavoro") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = if (error != null) {
                        { Text(error!!, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
                    } else null
                )
                if (isRename && folderPreview != null && folderPreview != oldFolderName) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Attenzione: rinominando l'area di lavoro, anche la cartella " +
                            "di posizione su disco verrà rinominata in \"$folderPreview\".",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (val result = WorkspaceNameValidator.validate(draft, existing)) {
                    is WorkspaceNameValidator.ValidationResult.Valid -> onConfirm(result.displayName)
                    is WorkspaceNameValidator.ValidationResult.Invalid -> error = result.error
                }
            }) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        }
    )
}
