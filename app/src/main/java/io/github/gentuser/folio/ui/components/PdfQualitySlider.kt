@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.model.PdfQuality
import kotlin.math.roundToInt

/** Chiave localizzata del livello (fallback: [PdfQuality.label] italiana). */
fun PdfQuality.labelRes(): Int = when (this) {
    PdfQuality.LOW -> R.string.quality_low
    PdfQuality.MEDIUM_LOW -> R.string.quality_medium_low
    PdfQuality.MEDIUM -> R.string.quality_medium
    PdfQuality.MEDIUM_HIGH -> R.string.quality_medium_high
    PdfQuality.HIGH -> R.string.quality_high
}

/**
 * Slider Material 3 a 5 tacche per la qualita' PDF (`0f..4f`,
 * `steps = 3`): mostra l'etichetta del livello in grassetto e la
 * stima del peso. Con [pageCount] non nullo stima il totale
 * (media per pagina x pagine, plurale localizzato); senza, stima
 * per singola pagina (es. Impostazioni).
 */
@Composable
fun PdfQualitySlider(
    quality: PdfQuality,
    onQualityChange: (PdfQuality) -> Unit,
    pageCount: Int? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                stringResource(quality.labelRes()),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (pageCount != null && pageCount > 0) {
                    pluralStringResource(
                        R.plurals.estimated_size_total,
                        pageCount,
                        PdfQuality.formatEstimate(quality.estimatedSizeBytes(pageCount)),
                        pageCount
                    )
                } else {
                    stringResource(
                        R.string.estimated_size_per_page,
                        PdfQuality.formatEstimate(quality.estimatedBytesPerPage)
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = quality.ordinal.toFloat(),
            onValueChange = { onQualityChange(PdfQuality.fromIndex(it.roundToInt())) },
            valueRange = 0f..4f,
            steps = 3,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
