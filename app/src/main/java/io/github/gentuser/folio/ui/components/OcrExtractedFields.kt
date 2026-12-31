package io.github.gentuser.folio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.R
import io.github.gentuser.folio.ocr.extractor.ExtractedField
import io.github.gentuser.folio.ocr.extractor.ExtractedFieldType

/** Icona per tipo di campo estratto dall'OCR. */
fun ocrFieldIcon(type: ExtractedFieldType): ImageVector =
    when (type) {
        ExtractedFieldType.AMOUNT -> Icons.Filled.Euro
        ExtractedFieldType.DATE -> Icons.Filled.CalendarToday
        ExtractedFieldType.IBAN, ExtractedFieldType.BIC -> Icons.Filled.AccountBalance
        ExtractedFieldType.EMAIL -> Icons.Filled.Email
        ExtractedFieldType.PHONE -> Icons.Filled.Phone
        ExtractedFieldType.INVOICE_NUMBER -> Icons.Filled.Receipt
        ExtractedFieldType.IT_TAX_CODE, ExtractedFieldType.IT_VAT,
        ExtractedFieldType.ES_DNI, ExtractedFieldType.ES_NIE,
        ExtractedFieldType.ES_NIF_CIF, ExtractedFieldType.PT_NIF,
        ExtractedFieldType.UK_NINO, ExtractedFieldType.UK_UTR,
        ExtractedFieldType.DE_STEUER_ID -> Icons.Filled.Badge
        ExtractedFieldType.IT_HEALTH_CARD, ExtractedFieldType.FR_NIR,
        ExtractedFieldType.PT_NISS, ExtractedFieldType.ES_NUSS,
        ExtractedFieldType.DE_RV_NUMBER, ExtractedFieldType.US_SSN,
        ExtractedFieldType.US_EIN -> Icons.Filled.HealthAndSafety
        ExtractedFieldType.FR_SIREN, ExtractedFieldType.FR_SIRET,
        ExtractedFieldType.FR_SPI -> Icons.Filled.Business
        ExtractedFieldType.PT_CC -> Icons.Filled.CreditCard
    }

/**
 * Elenco verticale dei campi estratti, raggruppato per tipo.
 * Usato sia dal visualizzatore (strip) sia dall'editor (pulsante
 * "Estrai dati OCR"). Pulsanti Copia minHeight 48 dp.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtractedFieldsSheet(
    fields: List<ExtractedField>,
    onDismiss: () -> Unit,
    onCopyField: (ExtractedField) -> Unit,
    onShowRawText: () -> Unit,
    fieldLabel: (ExtractedFieldType) -> String
) {
    // skipPartiallyExpanded: il foglio si apre quasi a tutto schermo
    // cosi' l'elenco (weight 1f) e' scorrevole e il bottone testo
    // grezzo resta sempre visibile, senza righe tagliate sotto la
    // barra di sistema.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Raggruppamento per tipo, nell'ordine di priorita' dei risultati.
    val grouped = fields.groupBy { it.type }.entries.toList()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .navigationBarsPadding()
                .padding(PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp))
        ) {
            Text(
                stringResource(R.string.ocr_fields_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                grouped.forEach { (type, typeFields) ->
                    item(key = "header-$type") {
                        Text(
                            fieldLabel(type),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                        )
                    }
                    items(typeFields, key = { it.id }) { field ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(end = 4.dp)
                        ) {
                            Icon(
                                ocrFieldIcon(type),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    field.displayValue,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (field.isLikelyTotal) {
                                    Text(
                                        stringResource(R.string.ocr_fields_likely_total),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            TextButton(
                                onClick = { onCopyField(field) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .padding(start = 16.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.copy))
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onShowRawText,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(vertical = 12.dp)
            ) {
                Text(stringResource(R.string.ocr_fields_raw_text), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Testo OCR grezzo con i campi estratti evidenziati in giallo chiaro. */
@Composable
fun RawOcrDialog(
    text: String,
    fields: List<ExtractedField>,
    onDismiss: () -> Unit,
    onCopyFullText: () -> Unit
) {
    val annotated = buildAnnotatedString {
        var cursor = 0
        fields.sortedBy { it.start }
            .filter { it.start >= cursor && it.end <= text.length }
            .forEach { field ->
                if (field.start > cursor) append(text.substring(cursor, field.start))
                withStyle(
                    SpanStyle(
                        background = Color(0xFFFFF59D),
                        color = Color.Black
                    )
                ) { append(text.substring(field.start, field.end)) }
                cursor = field.end
            }
        if (cursor < text.length) append(text.substring(cursor))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ocr_fields_raw_text)) },
        text = {
            Text(
                annotated,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(onClick = onCopyFullText) {
                Text(stringResource(R.string.ocr_fields_copy_full_text))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
