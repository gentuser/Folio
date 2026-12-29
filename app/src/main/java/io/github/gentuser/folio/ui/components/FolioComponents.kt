package io.github.gentuser.folio.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.domain.ImageProcessor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/** Miniatura da file: decodifica campionata su IO, mai bitmap a piena risoluzione in lista. */
@Composable
fun DocumentThumbnail(
    path: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    /** Rapporto larghezza/altezza della miniatura (default ritratto 0.72). */
    aspectRatio: Float = 0.72f
) {
    var bitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
    val context = LocalContext.current
    LaunchedEffect(path) {
        bitmap = null
        if (!path.isNullOrBlank()) {
            // I percorsi persistiti possono essere relativi a filesDir.
            val file = if (File(path).isAbsolute) File(path) else File(context.filesDir, path)
            bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                ImageProcessor.decodeSampledBitmapFromFile(file, 480)
            }
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .aspectRatio(aspectRatio)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val current = bitmap
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxSize(0.4f)
            )
        }
    }
}

fun formatDate(timestamp: Long): String =
    SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(timestamp))

/** Dimensione in byte formattata per la UI: `512 B`, `1.4 MB`, `2.0 GB`. */
fun formatFileSize(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024 * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}

/** Decodifica leggera per i contatori / anteprima (usata dai test helper e dalle liste). */
fun decodeThumbnailSync(path: String?, maxDimension: Int = 480): Bitmap? =
    path?.let { BitmapFactory.decodeFile(it) }?.let { raw ->
        if (max(raw.width, raw.height) <= maxDimension) raw
        else ImageProcessor.downscaleBitmap(raw, maxDimension)
    }
