@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gentuser.folio.data.local.PageEntity
import io.github.gentuser.folio.data.model.PdfQuality
import io.github.gentuser.folio.domain.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lettura del documento, sola lettura: tutte le pagine in sequenza
 * verticale scorrevole, con zoom pinch-to-zoom. Nessuna modifica qui:
 * per riordinare/ruotare/eliminare/aggiungere pagine si usa la
 * schermata di dettaglio (editor) tramite l'icona Modifica.
 */
@Composable
fun DocumentViewerScreen(
    documentId: Long,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    viewModel: DocumentDetailViewModel,
    // Torna alla Home ripulendo lo stack: usato dal pulsante "Finito"
    // e dal tasto Indietro (esportazione/salvataggio inclusi).
    onFinished: () -> Unit = {}
) {
    // Indietro va sempre direttamente alla Home, senza ricadere in
    // schermate di scatto/ritaglio gia' completate.
    BackHandler { onFinished() }
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val currentPageIndex by remember {
        derivedStateOf { listState.firstVisibleItemIndex }
    }

    LaunchedEffect(uiState.statusMessage) {
        uiState.statusMessage?.let { snackbarHostState.showSnackbar(it) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            uiState.document?.title ?: "Documento",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (uiState.pages.isNotEmpty()) {
                            Text(
                                "${currentPageIndex + 1} / ${uiState.pages.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    if (uiState.isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 8.dp).size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    IconButton(onClick = { viewModel.exportAndShare(PdfQuality.MEDIUM) }) {
                        Icon(Icons.Filled.Share, contentDescription = "Condividi")
                    }
                    IconButton(onClick = { onEdit(documentId) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Modifica documento")
                    }
                    TextButton(onClick = onFinished) { Text("Finito") }
                }
            )
        }
    ) { padding ->
        if (uiState.isLoading) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
        } else if (uiState.pages.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Nessuna pagina in questo documento.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
            ) {
                itemsIndexed(uiState.pages, key = { _, page -> page.id }) { index, page ->
                    ViewerPage(
                        page = page,
                        pageNumber = index + 1,
                        totalPages = uiState.pages.size
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewerPage(page: PageEntity, pageNumber: Int, totalPages: Int) {
    var bitmap by remember(page.id) { mutableStateOf<Bitmap?>(null) }
    var loadFailed by remember(page.id) { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(page.id, page.processedPath) {
        bitmap = null
        loadFailed = false
        // Percorsi persistiti possono essere relativi a filesDir.
        val file = if (File(page.processedPath).isAbsolute) {
            File(page.processedPath)
        } else {
            File(context.filesDir, page.processedPath)
        }
        bitmap = withContext(Dispatchers.IO) {
            ImageProcessor.decodeSampledBitmapFromFile(file, 1600)
        }
        if (bitmap == null) loadFailed = true
    }

    val aspect = if (page.widthPx > 0 && page.heightPx > 0) {
        page.widthPx.toFloat() / page.heightPx.toFloat()
    } else {
        0.72f
    }

    Column {
        ZoomableImage(
            bitmap = bitmap,
            aspectRatio = aspect,
            contentDescription = "Pagina $pageNumber di $totalPages"
        )
        if (loadFailed) {
            Text(
                "Impossibile caricare la pagina $pageNumber.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun ZoomableImage(
    bitmap: Bitmap?,
    aspectRatio: Float,
    contentDescription: String
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(12.dp))
            // Gesture personalizzata (PRIMA del tap detector, cosi' i tap
            // senza movimento restano non-consumati e il doppio tap sotto
            // continua a funzionare anche a zoom attivo):
            // - 1 dito a scale <= 1.01f: NON consuma nulla -> il
            //   LazyColumn puo' scorrere tra le pagine liberamente.
            // - 2+ dita: pinch-to-zoom (consuma), offset clamping.
            // - 1 dito a scale > 1.01f: pan (consuma), offset clamping.
            // - ritorno a 1x: offsetX/offsetY azzerati.
            .pointerInput(Unit) {
                fun clampOffset(x: Float, y: Float) {
                    val maxX = (size.width * (scale - 1f) / 2f).coerceAtLeast(0f)
                    val maxY = (size.height * (scale - 1f) / 2f).coerceAtLeast(0f)
                    offsetX = x.coerceIn(-maxX, maxX)
                    offsetY = y.coerceIn(-maxY, maxY)
                }
                awaitEachGesture {
                    // requireUnconsumed = false: il tap detector interno
                    // puo' aver consumato il down, la gesture va comunque vista.
                    awaitFirstDown(requireUnconsumed = false)
                    var previousCentroid: Offset? = null
                    var previousDistance = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            val centroid = Offset(
                                pressed.fold(0f) { acc, c -> acc + c.position.x } / pressed.size,
                                pressed.fold(0f) { acc, c -> acc + c.position.y } / pressed.size
                            )
                            val distance = (pressed[0].position - pressed[1].position).getDistance()
                            val prevCentroid = previousCentroid
                            if (prevCentroid != null && previousDistance > 0f) {
                                val newScale = (scale * (distance / previousDistance))
                                    .coerceIn(1f, 5f)
                                scale = newScale
                                if (scale <= 1.01f) {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    clampOffset(
                                        offsetX + (centroid.x - prevCentroid.x),
                                        offsetY + (centroid.y - prevCentroid.y)
                                    )
                                }
                            }
                            previousCentroid = centroid
                            previousDistance = distance
                            event.changes.forEach { it.consume() }
                        } else {
                            val change: PointerInputChange = pressed.single()
                            val dragDelta = change.position - change.previousPosition
                            if (scale > 1.01f && dragDelta != Offset.Zero) {
                                clampOffset(offsetX + dragDelta.x, offsetY + dragDelta.y)
                                change.consume()
                            }
                            // A scale <= 1.01f niente consumo: lo scroll
                            // verticale della LazyColumn prende il gesto.
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .graphicsLayer {
                translationX = offsetX
                translationY = offsetY
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center
    ) {
        val current = bitmap
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator()
        }
    }
}
