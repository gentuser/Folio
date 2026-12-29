@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import io.github.gentuser.folio.data.repository.DocumentRepository
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/**
 * Acquisizione CameraX: Preview + ImageCapture + ImageAnalysis.
 *
 * L'overlay mostra il quad di guida del documento (inset 6%/12%): ImageAnalysis
 * misura la stabilita' della scena (luminanza media campionata) e, con
 * "Scatto automatico" attivo, scatta quando la scena resta stabile per
 * ~700 ms. Il ritaglio prospettico fine avviene nella schermata successiva.
 */
@Composable
fun CameraScreen(
    documentId: Long?,
    onCapture: (File, Long?) -> Unit,
    onNext: (Long?) -> Unit,
    onBack: () -> Unit,
    repository: DocumentRepository,
    viewModel: CameraViewModel,
    scanSessionViewModel: ScanSessionViewModel
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    if (!hasPermission) {
        CameraPermissionFallback(onRequestPermission = {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }, onBack = onBack)
        return
    }

    CameraScreenContent(
        documentId = documentId,
        onCapture = onCapture,
        onNext = onNext,
        onBack = onBack,
        repository = repository,
        viewModel = viewModel,
        scanSessionViewModel = scanSessionViewModel
    )
}

@Composable
private fun CameraPermissionFallback(onRequestPermission: () -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Fotocamera") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                }
            }
        )
    }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Filled.PhotoCamera,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "Permesso fotocamera richiesto",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Folio usa la fotocamera solo per scansionare documenti. " +
                    "Le immagini restano sul tuo dispositivo.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onRequestPermission) { Text("Concedi il permesso") }
        }
    }
}

@Composable
private fun CameraScreenContent(
    documentId: Long?,
    onCapture: (File, Long?) -> Unit,
    onNext: (Long?) -> Unit,
    onBack: () -> Unit,
    repository: DocumentRepository,
    viewModel: CameraViewModel,
    scanSessionViewModel: ScanSessionViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val batchFiles by viewModel.batchFiles.collectAsState()
    val pendingPages by scanSessionViewModel.pendingPages.collectAsState()
    val isFlashOn by viewModel.isFlashOn.collectAsState()
    val autoCapture by viewModel.autoCaptureEnabled.collectAsState()
    var isBinding by remember { mutableStateOf(true) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetRotation(android.view.Surface.ROTATION_0) // app bloccata in portrait
            .build()
    }

    val cameraExecutor: ExecutorService = remember {
        Executors.newSingleThreadExecutor()
    }
    DisposableEffect(Unit) { onDispose { cameraExecutor.shutdown() } }

    val takePicture: () -> Unit = {
        val file = repository.newPendingFile("jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        imageCapture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    viewModel.addCapture(file)
                    onCapture(file, documentId)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("CameraScreen", "Capture failed", exception)
                    errorMessage = "Scatto non riuscito. Riprova."
                }
            }
        )
    }

    // L'analyzer legge i toggle correnti senza ri-binding (rememberUpdatedState).
    val autoCaptureState = androidx.compose.runtime.rememberUpdatedState(autoCapture)
    val flashState = androidx.compose.runtime.rememberUpdatedState(isFlashOn)
    val takePictureState = androidx.compose.runtime.rememberUpdatedState(takePicture)
    val boundOnce = remember { mutableStateOf(false) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var previewSize by remember { mutableStateOf(Pair(0, 0)) }

    // Bind una sola volta, solo quando la PreviewView ha dimensioni reali:
    // `previewView.viewPort` (usato dal UseCaseGroup) richiede larghezza/
    // altezza > 0, quindi non si puo' bindare a freddo dentro update().
    fun bindCamera(previewView: PreviewView, viewPort: androidx.camera.core.ViewPort) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val analyzer = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                var lastLuminance = -1f
                var stableSince = 0L
                var lastAutoCapture = 0L
                val mainHandler = Handler(Looper.getMainLooper())
                analyzer.setAnalyzer(cameraExecutor) { proxy ->
                    try {
                        val luminance = averageLuminance(proxy)
                        val now = System.currentTimeMillis()
                        if (luminance >= 0f) {
                            if (lastLuminance < 0f || abs(luminance - lastLuminance) > 6f) {
                                stableSince = now
                            }
                            lastLuminance = luminance
                            if (autoCaptureState.value &&
                                now - stableSince >= 700 &&
                                now - lastAutoCapture >= 3000
                            ) {
                                lastAutoCapture = now
                                mainHandler.post { takePictureState.value() }
                            }
                        }
                    } finally {
                        proxy.close()
                    }
                }
                provider.unbindAll()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                // Preview e ImageCapture sullo stesso ViewPort derivato dalla
                // PreviewView (FIT_CENTER): CameraX garantisce che il campo
                // inquadrato a schermo coincida esattamente con la foto
                // salvata, senza ritagli extra del sensore.
                camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    UseCaseGroup.Builder()
                        .setViewPort(viewPort)
                        .addUseCase(preview)
                        .addUseCase(imageCapture)
                        .addUseCase(analyzer)
                        .build()
                )
                camera?.let { if (flashState.value) it.cameraControl.enableTorch(true) }
                isBinding = false
            } catch (e: Exception) {
                Log.e("CameraScreen", "Bind failed", e)
                errorMessage = "Impossibile aprire la fotocamera."
                isBinding = false
            }
        }, ContextCompat.getMainExecutor(context))
    }

    LaunchedEffect(previewSize.first, previewSize.second) {
        val view = previewViewRef
        val viewPort = view?.viewPort
        if (previewSize.first > 0 && previewSize.second > 0 && !boundOnce.value &&
            view != null && viewPort != null
        ) {
            boundOnce.value = true
            bindCamera(view, viewPort)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (documentId != null) "Aggiungi pagina" else "Nuova scansione") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.toggleFlash() }) {
                        Icon(
                            if (isFlashOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                            contentDescription = "Flash"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                        // FIT_CENTER: intero frame visibile, nessun ritaglio
                        // del sensore: la cornice (inset 6%/12% di questo
                        // rettangolo) coincide con la foto salvata via ViewPort.
                        scaleType = PreviewView.ScaleType.FIT_CENTER
                        previewViewRef = this
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coordinates ->
                        // Dimensione del rettangolo PreviewView (unica fonte
                        // per ViewPort e per la proiezione della cornice nei
                        // vertici iniziali del ritaglio).
                        previewSize = coordinates.size.width to coordinates.size.height
                        scanSessionViewModel.setLastPreviewSize(
                            coordinates.size.width to coordinates.size.height
                        )
                    }
            )

            // Torcia applicata senza ri-binding quando il toggle cambia.
            LaunchedEffect(isFlashOn) {
                camera?.let { if (isFlashOn) it.cameraControl.enableTorch(true) else it.cameraControl.enableTorch(false) }
            }

            // Overlay: quad di guida con angoli arrotondati / brackets.
            DocumentGuideOverlay(Modifier.fillMaxSize())

            if (isBinding) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                if (pendingPages.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                "${pendingPages.size} ${if (pendingPages.size == 1) "pagina" else "pagine"} in memoria",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
                if (batchFiles.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                            ),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                "${batchFiles.size} ${if (batchFiles.size == 1) "pagina catturata" else "pagine catturate"}",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                errorMessage?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            "Auto",
                            style = MaterialTheme.typography.labelLarge,
                            color = androidx.compose.ui.graphics.Color.White
                        )
                        Switch(
                            checked = autoCapture,
                            onCheckedChange = viewModel::setAutoCapture
                        )
                    }
                    IconButton(
                        onClick = takePicture,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .border(4.dp, androidx.compose.ui.graphics.Color.White, CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            Icons.Filled.PhotoCamera,
                            contentDescription = "Scatta",
                            tint = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Button(
                        onClick = { onNext(documentId) },
                        enabled = batchFiles.isNotEmpty() || documentId != null,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Avanti")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            }
        }
    }
}

/**
 * Quad di guida del documento: rettangolo inset + bracket negli angoli.
 * La geometria e' quella condivisa con l'editor di ritaglio
 * ([io.github.gentuser.folio.data.model.ScanGeometry.guideRect]), cosi' i
 * vertici iniziali del ritaglio coincidono con questa cornice.
 * La PreviewView e' in FIT_CENTER e condivide il ViewPort di ImageCapture:
 * la cornice e' riferita al rettangolo effettivo della PreviewView (che
 * riempie il Box sotto la TopAppBar, non all'intero schermo) e la foto
 * salvata ha lo stesso rapporto; la bitmap viene ruota secondo EXIF prima
 * del ritaglio, quindi i vertici coincidono con i lati del foglio inquadrato.
 */
@Composable
private fun DocumentGuideOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val guide = io.github.gentuser.folio.data.model.ScanGeometry.guideRect(size.width, size.height)
        val left = guide.left
        val top = guide.top
        val right = guide.right
        val bottom = guide.bottom
        val corner = min(size.width, size.height) * 0.06f
        val color = androidx.compose.ui.graphics.Color.White
        // Linee guida laterali deboli
        drawLine(
            color = color.copy(alpha = 0.35f),
            start = androidx.compose.ui.geometry.Offset(left, top),
            end = androidx.compose.ui.geometry.Offset(right, top),
            strokeWidth = 2f
        )
        drawLine(
            color = color.copy(alpha = 0.35f),
            start = androidx.compose.ui.geometry.Offset(left, bottom),
            end = androidx.compose.ui.geometry.Offset(right, bottom),
            strokeWidth = 2f
        )
        drawLine(
            color = color.copy(alpha = 0.35f),
            start = androidx.compose.ui.geometry.Offset(left, top),
            end = androidx.compose.ui.geometry.Offset(left, bottom),
            strokeWidth = 2f
        )
        drawLine(
            color = color.copy(alpha = 0.35f),
            start = androidx.compose.ui.geometry.Offset(right, top),
            end = androidx.compose.ui.geometry.Offset(right, bottom),
            strokeWidth = 2f
        )
        // Bracket negli angoli
        fun bracket(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(
                color = color,
                start = androidx.compose.ui.geometry.Offset(x1, y1),
                end = androidx.compose.ui.geometry.Offset(x2, y2),
                strokeWidth = 6f,
                cap = StrokeCap.Round
            )
        }
        bracket(left, top + corner, left, top)
        bracket(left, top, left + corner, top)
        bracket(right - corner, top, right, top)
        bracket(right, top, right, top + corner)
        bracket(right, bottom - corner, right, bottom)
        bracket(right, bottom, right - corner, bottom)
        bracket(left + corner, bottom, left, bottom)
        bracket(left, bottom, left, bottom - corner)
    }
}

/** Luminanza media campionata dal piano Y (subsampling per prestazioni). */
private fun averageLuminance(proxy: androidx.camera.core.ImageProxy): Float {
    // Piano Y diretto: evita ImageProxy.image (API ExperimentalGetImage).
    val plane = proxy.planes.getOrNull(0) ?: return -1f
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val height = proxy.height
    val width = proxy.width
    if (width <= 0 || height <= 0) return -1f
    var sum = 0.0
    var count = 0
    val stepX = (width / 32).coerceAtLeast(1)
    val stepY = (height / 32).coerceAtLeast(1)
    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val index = y * rowStride + x * pixelStride
            if (index < buffer.remaining()) {
                sum += (buffer.get(index).toInt() and 0xFF).toDouble()
                count++
            }
            x += stepX
        }
        y += stepY
    }
    return if (count > 0) (sum / count).toFloat() else -1f
}
