@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.model.IdDocumentType
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.data.model.ScanGeometry
import io.github.gentuser.folio.domain.AppLock
import io.github.gentuser.folio.domain.AutoCaptureDetector
import io.github.gentuser.folio.domain.DocumentComposer
import io.github.gentuser.folio.domain.ImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.ui.components.dimensionsRes
import io.github.gentuser.folio.ui.components.firstLabelRes
import io.github.gentuser.folio.ui.components.labelRes
import io.github.gentuser.folio.ui.components.pluralStringResource
import io.github.gentuser.folio.ui.components.secondLabelRes
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/**
 * Acquisizione CameraX: Preview + ImageCapture sullo stesso ViewPort.
 *
 * L'overlay mostra la cornice guida del documento con le proporzioni
 * del formato scelto (A4 Vert. di default). Il ritaglio prospettico
 * fine avviene nella schermata successiva.
 */
@Composable
fun CameraScreen(
    documentId: Long?,
    onCapture: (File, Long?) -> Unit,
    onNext: (Long?) -> Unit,
    onBack: () -> Unit,
    repository: DocumentRepository,
    viewModel: CameraViewModel,
    scanSessionViewModel: ScanSessionViewModel,
    /** Aperta da "+ Pagina" del crop: Fine/Indietro tornano al crop, non alla Home. */
    isAddingPage: Boolean = false,
    /** Cattura firma da Impostazioni: cornice 3:1, scatto -> mailbox sessione. */
    isSignatureCapture: Boolean = false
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
        scanSessionViewModel = scanSessionViewModel,
        isAddingPage = isAddingPage,
        isSignatureCapture = isSignatureCapture
    )
}

@Composable
private fun CameraPermissionFallback(onRequestPermission: () -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.camera)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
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
                stringResource(R.string.camera_permission_title),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.camera_permission_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onRequestPermission) { Text(stringResource(R.string.grant_camera_permission)) }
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
    scanSessionViewModel: ScanSessionViewModel,
    isAddingPage: Boolean = false,
    isSignatureCapture: Boolean = false
) {
    val context = LocalContext.current

    // Errori localizzati catturati qui (stringResource non è
    // utilizzabile dentro callback non-composable).
    val cameraError = stringResource(R.string.camera_error)
    val cameraOpenError = stringResource(R.string.camera_open_error)
    val cannotReadImage = stringResource(R.string.cannot_read_image)
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val batchFiles by viewModel.batchFiles.collectAsState()
    val pendingPages by scanSessionViewModel.pendingPages.collectAsState()
    // Modalita' tessera: impostata dalla Home ("Carte di identita'") o
    // dal selettore rapido in basso. GENERALE = guida documento classica.
    val idCardType by scanSessionViewModel.idCardType.collectAsState()
    val idCardFrontFile by scanSessionViewModel.idCardFrontFile.collectAsState()
    val idCardBackFile by scanSessionViewModel.idCardBackFile.collectAsState()
    val selectedIdType = idCardType ?: IdDocumentType.GENERALE
    val frontBackMode = selectedIdType != IdDocumentType.GENERALE
    val isFlashOn by viewModel.isFlashOn.collectAsState()
    // Auto-scatto: preferenza, solo modalita' Documento. rememberSaveable:
    // torna alla fotocamera dall'editor senza perdere lo stato scelto.
    var autoCaptureEnabled by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(AppLock.isAutoCaptureEnabled(context))
    }
    var autoStatus by remember { mutableStateOf(AutoCaptureDetector.Status.IDLE) }
    var autoProgress by remember { mutableStateOf(0f) }
    val autoDetector = remember { AutoCaptureDetector() }
    LaunchedEffect(frontBackMode, isSignatureCapture, autoCaptureEnabled) {
        autoDetector.reset()
        autoStatus = AutoCaptureDetector.Status.IDLE
        autoProgress = 0f
    }
    // Preset cornice guida in modalita' Documento: A4 Vert. di default.
    // rememberSaveable (nome dell'enum, serializzabile in Bundle):
    // tornare dall'editor (freccia / Ripeti acquisizione) riapre la
    // fotocamera con formato e toggle intatti.
    var guideFormatName by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(io.github.gentuser.folio.data.model.PageFormat.A4_PORTRAIT.name)
    }
    val guideFormat = io.github.gentuser.folio.data.model.PageFormat.valueOf(guideFormatName)

    // "+ Pagina": la fotocamera si apre pronta in modalita' Documento e
    // Indietro annulla l'aggiunta senza toccare le pagine gia' salvate
    // in memoria (popBackStack verso il crop, mai verso la Home).
    LaunchedEffect(isAddingPage) {
        if (isAddingPage) scanSessionViewModel.setIdCardType(IdDocumentType.GENERALE)
    }
    // Cattura firma: sempre modalita' documento, cornice 3:1 stretta.
    LaunchedEffect(isSignatureCapture) {
        if (isSignatureCapture) scanSessionViewModel.setIdCardType(IdDocumentType.GENERALE)
    }
    BackHandler(enabled = isAddingPage) { onBack() }

    var isBinding by remember { mutableStateOf(true) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Torcia: applica lo stato richiesto alla CameraX corrente, senza
    // ri-binding, e registra gli esiti (enableTorch e' asincrono e
    // fallisce in silenzio se il dispositivo non ha flash o la camera
    // non e' pronta).
    fun setTorch(on: Boolean) {
        val current = camera ?: return
        val future = runCatching { current.cameraControl.enableTorch(on) }
            .getOrElse { error ->
                Log.w("CameraScreen", "enableTorch($on) non avviato", error)
                return
            }
        future.addListener(
            Runnable {
                runCatching {
                    if (future.isCancelled) {
                        Log.w("CameraScreen", "enableTorch($on) annullato")
                    } else {
                        future.get() // solleva se la richiesta e' fallita
                        Log.d("CameraScreen", "Torcia ${if (on) "ON" else "OFF"}")
                    }
                }.onFailure { error ->
                    Log.w("CameraScreen", "enableTorch($on) fallito", error)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetRotation(android.view.Surface.ROTATION_0) // app bloccata in portrait
            .build()
    }

    val cameraExecutor: ExecutorService = remember {
        Executors.newSingleThreadExecutor()
    }
    val analysisExecutor: ExecutorService = remember {
        Executors.newSingleThreadExecutor()
    }
    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
            analysisExecutor.shutdown()
        }
    }
    // Lettura corrente dei toggle da dentro l'analyzer (thread separato).
    val autoCaptureEnabledState = androidx.compose.runtime.rememberUpdatedState(autoCaptureEnabled)
    val frontBackModeState = androidx.compose.runtime.rememberUpdatedState(frontBackMode)
    val signatureCaptureState = androidx.compose.runtime.rememberUpdatedState(isSignatureCapture)

    val isCapturing = remember { mutableStateOf(false) }
    val takePicture: () -> Unit = takePicture@ {
        // Un solo scatto alla volta (manuale o automatico): il secondo
        // tocco / il secondo trigger durante lo scatto viene ignorato.
        if (isCapturing.value) return@takePicture
        isCapturing.value = true
        autoDetector.reset()
        autoStatus = AutoCaptureDetector.Status.IDLE
        autoProgress = 0f
        val file = repository.newPendingFile("jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        imageCapture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    isCapturing.value = false
                    if (frontBackMode) {
                        // Resta in fotocamera: riempie lo slot vuoto successivo.
                        if (idCardFrontFile == null) scanSessionViewModel.setIdCardFrontFile(file)
                        else if (idCardBackFile == null) scanSessionViewModel.setIdCardBackFile(file)
                    } else {
                        if (isSignatureCapture) {
                            // Cornice firma (3:1) vista durante lo scatto,
                            // in frazioni del preview: l'editor in modalita'
                            // firma parte con i vertici esattamente qui.
                            // (lastPreviewSize: previewSize non e' ancora
                            // dichiarata a questo punto del composable.)
                            val (previewW, previewH) =
                                scanSessionViewModel.lastPreviewSize.value ?: (0 to 0)
                            if (previewW > 0 && previewH > 0) {
                                val guide = io.github.gentuser.folio.data.model.ScanGeometry
                                    .guideRectForAspect(
                                        previewW.toFloat(), previewH.toFloat(), 3f
                                    )
                                scanSessionViewModel.setLastSignatureGuideRect(
                                    io.github.gentuser.folio.data.model.ScanGeometry.NormalizedRect(
                                        left = guide.left / previewW,
                                        top = guide.top / previewH,
                                        right = guide.right / previewW,
                                        bottom = guide.bottom / previewH
                                    )
                                )
                            }
                        }
                        viewModel.addCapture(file)
                        onCapture(file, documentId)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing.value = false
                    Log.e("CameraScreen", "Capture failed", exception)
                    errorMessage = cameraError
                }
            }
        )
    }

    // Ultima versione di takePicture per l'analyzer (thread separato).
    val takePictureState = androidx.compose.runtime.rememberUpdatedState(takePicture)

    // Il flash legge il toggle corrente senza ri-binding.
    val flashState = androidx.compose.runtime.rememberUpdatedState(isFlashOn)
    val boundOnce = remember { mutableStateOf(false) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var previewSize by remember { mutableStateOf(Pair(0, 0)) }

    // Registra la cornice tessera (coordinate PreviewView) perche' l'editor
    // parta con i vertici esattamente sulla guida vista durante lo scatto.
    LaunchedEffect(previewSize, selectedIdType) {
        val aspect = selectedIdType.aspectRatio
        scanSessionViewModel.setLastIdGuideRect(
            if (frontBackMode && aspect != null && previewSize.first > 0 && previewSize.second > 0) {
                io.github.gentuser.folio.data.model.ScanGeometry.idGuideRect(
                    previewSize.first.toFloat(), previewSize.second.toFloat(), aspect
                )
            } else null
        )
    }

    // Registra il ratio della cornice documento scelto, perche' l'editor
    // parta con i vertici esattamente sulla guida vista durante lo scatto.
    LaunchedEffect(previewSize, guideFormat, frontBackMode, isSignatureCapture) {
        scanSessionViewModel.setLastGuideAspect(
            if (isSignatureCapture) 3f
            else if (!frontBackMode) guideFormat.aspectRatio else null
        )
    }

    /** Y-plane -> bitmap grigia max 480px lato lungo, orientata EXIF. */
    fun yPlaneGrayscale(
        image: android.media.Image,
        rotationDegrees: Int
    ): android.graphics.Bitmap? {
        val plane = runCatching { image.planes[0] }.getOrNull() ?: return null
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        val targetW = min(width, 480)
        val targetH = (height * targetW / width).coerceAtLeast(1)
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val pixels = IntArray(targetW * targetH)
        for (y in 0 until targetH) {
            val srcY = y * height / targetH
            val rowOffset = srcY * rowStride
            for (x in 0 until targetW) {
                val srcX = x * width / targetW
                val gray = buffer.get(rowOffset + srcX * pixelStride).toInt() and 0xFF
                pixels[y * targetW + x] = (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
            }
        }
        val bitmap = android.graphics.Bitmap.createBitmap(
            pixels, targetW, targetH, android.graphics.Bitmap.Config.ARGB_8888
        )
        return if (rotationDegrees != 0) {
            val rotated = ImageProcessor.rotateBitmap(bitmap, rotationDegrees)
            bitmap.recycle()
            rotated
        } else bitmap
    }

    /** Gradiente medio orizzontale (0..255): proxy di nitidezza. */
    fun meanGradient(bitmap: android.graphics.Bitmap): Double {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        var sum = 0.0
        var count = 0
        for (y in 0 until bitmap.height) {
            var previous = (pixels[y * bitmap.width] ushr 16) and 0xFF
            for (x in 1 until bitmap.width) {
                val gray = (pixels[y * bitmap.width + x] ushr 16) and 0xFF
                sum += kotlin.math.abs(gray - previous)
                previous = gray
                count++
            }
        }
        return if (count == 0) 0.0 else sum / count
    }

    /**
     * Analisi frame per l'auto-scatto: ogni ~200 ms campiona la Y-plane
     * a max 480px, stima la nitidezza dal gradiente medio e rileva il
     * foglio con [ImageProcessor.detectDocumentCorners] (la stessa
     * funzione dell'editor). [AutoCaptureDetector] decide solo quando
     * il foglio e' stabile; lo scatto avviene sul thread principale.
     */
    fun createAutoCaptureAnalysis(): ImageAnalysis {
        var lastAnalysisMillis = 0L
        return ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setTargetRotation(android.view.Surface.ROTATION_0)
            .build()
            .apply {
                setAnalyzer(analysisExecutor) { proxy ->
                    try {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastAnalysisMillis < 200L) return@setAnalyzer
                        lastAnalysisMillis = now
                        if (!autoCaptureEnabledState.value ||
                            frontBackModeState.value || signatureCaptureState.value
                        ) return@setAnalyzer
                        val image = proxy.image ?: return@setAnalyzer
                        val gray = yPlaneGrayscale(image, proxy.imageInfo.rotationDegrees)
                            ?: return@setAnalyzer
                        val corners = runCatching {
                            ImageProcessor.detectDocumentCorners(gray)
                        }.getOrNull()
                        val decision = autoDetector.onFrame(
                            AutoCaptureDetector.FrameObservation(
                                corners = corners,
                                sharpness = meanGradient(gray),
                                timestampMillis = now
                            )
                        )
                        ContextCompat.getMainExecutor(context).execute {
                            autoStatus = decision.status
                            autoProgress = decision.stabilityProgress
                            if (decision.shouldCapture) takePictureState.value()
                        }
                    } finally {
                        proxy.close()
                    }
                }
            }
    }

    // Bind una sola volta, solo quando la PreviewView ha dimensioni reali:
    // `previewView.viewPort` (usato dal UseCaseGroup) richiede larghezza/
    // altezza > 0, quindi non si puo' bindare a freddo dentro update().
    fun bindCamera(previewView: PreviewView, viewPort: androidx.camera.core.ViewPort) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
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
                        .addUseCase(createAutoCaptureAnalysis())
                        .build()
                )
                hasFlashUnit = runCatching { camera?.cameraInfo?.hasFlashUnit() == true }
                    .getOrDefault(false)
                if (flashState.value && hasFlashUnit) setTorch(true)
                isBinding = false
            } catch (e: Exception) {
                Log.e("CameraScreen", "Bind failed", e)
                errorMessage = cameraOpenError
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


    /**
     * Compone i due scatti (o il singolo passaporto) su A4 verticale,
     * ritagliandoli automaticamente sulla cornice guida (EXIF gestito
     * dalla decodifica), poi apre l'editor sul foglio composto.
     */
    fun generateFinalImage() {
        val type = selectedIdType
        val front = idCardFrontFile ?: return
        val back = idCardBackFile
        if (type.frontBack && back == null) return
        scope.launch {
            val composed = withContext(Dispatchers.IO) {
                val (previewW, previewH) = previewSize
                val guide = if (previewW > 0 && previewH > 0) {
                    scanSessionViewModel.lastIdGuideRect.value
                } else null
                fun cropToGuide(file: File): android.graphics.Bitmap {
                    val decoded = ImageProcessor.decodeSampledBitmapFromFile(
                        file, ImageProcessor.FULL_RES_MAX_DIMENSION
                    ) ?: error(cannotReadImage)
                    // 1) Ritaglio dritto sulla cornice guida con inset
                    //    di sicurezza 2,5%: il tavolo non entra mai.
                    val guideCorners = ScanGeometry.initialCropCorners(
                        decoded.width, decoded.height,
                        previewW.toFloat(), previewH.toFloat(), guideRect = guide
                    )
                    val tight = ImageProcessor.warpToFormat(
                        decoded, ScanGeometry.insetCorners(guideCorners, 0.025f),
                        PageFormat.AUTO
                    ).first
                    // 2) Rilevamento stretto sul SOLO ritaglio: se la
                    //    tessera e' un quadretto sicuro (area > 65%,
                    //    angoli 75°–105°) raddrizza con perspective
                    //    transform; altrimenti resta il ritaglio dritto.
                    val detected = ImageProcessor.detectCardCorners(tight)
                    if (detected == null) return tight
                    val straightened = ImageProcessor.warpToFormat(
                        tight, detected, PageFormat.AUTO
                    ).first
                    tight.recycle()
                    return straightened
                }
                val frontBitmap = cropToGuide(front)
                val result = if (type.frontBack) {
                    DocumentComposer.composeFrontBackA4(
                        frontBitmap,
                        cropToGuide(back!!),
                        aspect = type.aspectRatio ?: 85.6f / 53.98f,
                        // Scala reale 1:1: larghezza fisica del formato.
                        widthMm = when (type) {
                            IdDocumentType.CIE_PATENTE_TESSERA -> 85.6f
                            IdDocumentType.CI_CARTACEA -> 148f
                            else -> 0.80f * DocumentComposer.A4_WIDTH_MM
                        }
                    )
                } else {
                    DocumentComposer.composeSingleA4(frontBitmap, widthMm = 176f)
                }
                val dest = repository.newSessionPageFile()
                ImageProcessor.saveBitmapJpeg(result, dest, quality = 95)
                result.recycle()
                dest
            }
            scanSessionViewModel.clearIdCardSlots()
            scanSessionViewModel.setLastIdGuideRect(null)
            // Foglio A4 gia' composto: l'editor apre a tutto foglio.
            scanSessionViewModel.setLastComposedA4(true)
            onCapture(composed, documentId)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            isSignatureCapture -> stringResource(R.string.scan_signature)
                            documentId != null -> stringResource(R.string.add_page_title)
                            else -> stringResource(R.string.new_scan)
                        }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // "+ Pagina": Fine ben visibile in alto; torna al crop
                    // con le pagine gia' accumulate (non alla Home).
                    if (isAddingPage) {
                        Button(onClick = onBack) {
                            Text(stringResource(R.string.done))
                        }
                    }
                    // Flash (torcia) in modalita' acquisizione: visibile
                    // solo se la camera ha un'unita' flash; evidenziato
                    // quando acceso, cosi' lo stato e' leggibile a colpo
                    // d'occhio oltre che dall'icona.
                    IconButton(
                        onClick = { viewModel.toggleFlash() },
                        enabled = hasFlashUnit,
                        colors = if (isFlashOn) {
                            androidx.compose.material3.IconButtonDefaults.iconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        } else {
                            androidx.compose.material3.IconButtonDefaults.iconButtonColors()
                        }
                    ) {
                        Icon(
                            if (isFlashOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                            contentDescription = stringResource(R.string.flash)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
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
                if (hasFlashUnit) setTorch(isFlashOn)
            }

            // Overlay: in modalita' fronte/retro, scrim scuro con "buco"
            // trasparente alle proporzioni reali del formato; altrimenti
            // quad di guida documento con brackets.
            if (frontBackMode && selectedIdType.aspectRatio != null) {
                IdCardGuideOverlay(Modifier.fillMaxSize(), selectedIdType.aspectRatio)
            } else {
                DocumentGuideOverlay(
                    Modifier.fillMaxSize(),
                    if (isSignatureCapture) 3f else guideFormat.aspectRatio
                )
            }

            // Badge di istruzione del flusso guidato fronte -> retro.
            if (frontBackMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                if (selectedIdType.frontBack) {
                                    if (idCardFrontFile == null) stringResource(R.string.step_1_of_2, stringResource(selectedIdType.firstLabelRes()))
                                    else stringResource(R.string.step_2_of_2, stringResource(selectedIdType.secondLabelRes() ?: R.string.id_back))
                                } else {
                                    stringResource(R.string.frame_page)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            if (isBinding) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Selettore modalita': Documento (standard) o Fronte/Retro.
                // Cattura firma: solo shutter, niente selettori.
                if (!isSignatureCapture) SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        onClick = { scanSessionViewModel.setIdCardType(IdDocumentType.GENERALE) },
                        selected = !frontBackMode,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.document_mode)) }
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        onClick = {
                            if (!frontBackMode) {
                                scanSessionViewModel.setIdCardType(
                                    IdDocumentType.CIE_PATENTE_TESSERA
                                )
                            }
                        },
                        selected = frontBackMode,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.front_back_mode)) }
                }
                // Proporzioni della cornice guida (solo modalita' Documento):
                // A4 Vert. di default, poi Orizz., Lettera e Libero.
                if (!frontBackMode && !isSignatureCapture) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            PageFormat.A4_PORTRAIT to R.string.guide_format_a4_portrait,
                            PageFormat.A4_LANDSCAPE to R.string.guide_format_a4_landscape,
                            PageFormat.LETTER to R.string.guide_format_letter,
                            PageFormat.FREE to R.string.guide_format_free
                        ).forEach { (format, resId) ->
                            FilterChip(
                                selected = guideFormat == format,
                                onClick = { guideFormatName = format.name },
                                label = { Text(stringResource(resId)) }
                            )
                        }
                    }
                }
                // Auto-scatto (solo modalita' Documento): scatto quando il
                // foglio e' stabile; banner di stato mentre si valuta.
                if (!frontBackMode && !isSignatureCapture) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Switch(
                            checked = autoCaptureEnabled,
                            onCheckedChange = { enabled ->
                                autoCaptureEnabled = enabled
                                AppLock.setAutoCaptureEnabled(context, enabled)
                                autoDetector.reset()
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.auto_capture),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        when (autoStatus) {
                            AutoCaptureDetector.Status.DETECTING -> Text(
                                stringResource(R.string.auto_capture_detecting),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            AutoCaptureDetector.Status.STABLE -> Text(
                                stringResource(R.string.auto_capture_ready),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            else -> {}
                        }
                    }
                    if (autoStatus == AutoCaptureDetector.Status.STABLE) {
                        LinearProgressIndicator(
                            progress = { autoProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                        )
                    }
                }
                // Formati fronte/retro con dimensioni reali e ratio esatto.
                if (frontBackMode) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            IdDocumentType.values().filter { it != IdDocumentType.GENERALE },
                            key = { it.name }
                        ) { type ->
                            FilterChip(
                                selected = selectedIdType == type,
                                onClick = { scanSessionViewModel.setIdCardType(type) },
                                label = {
                                    Column {
                                        Text(stringResource(type.labelRes()))
                                        Text(
                                            stringResource(type.dimensionsRes()),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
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
                                pluralStringResource(R.plurals.in_memory, pendingPages.size, pendingPages.size),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
                if (!frontBackMode && batchFiles.isNotEmpty()) {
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
                                pluralStringResource(R.plurals.captured, batchFiles.size, batchFiles.size),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                if (frontBackMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CaptureSlot(
                            label = stringResource(selectedIdType.firstLabelRes()),
                            file = idCardFrontFile,
                            onClear = { scanSessionViewModel.setIdCardFrontFile(null) },
                            modifier = Modifier.weight(1f)
                        )
                        CaptureSlot(
                            label = stringResource(selectedIdType.secondLabelRes() ?: R.string.id_back),
                            file = idCardBackFile,
                            onClear = { scanSessionViewModel.setIdCardBackFile(null) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                // Modalita' fronte/retro: "Genera foglio" a larghezza
                // piena sotto gli slot, cosi' il tasto di scatto resta
                // centrato e pulito (niente testo lungo schiacciato a destra).
                if (frontBackMode) {
                    Button(
                        onClick = { generateFinalImage() },
                        enabled = if (selectedIdType.frontBack) {
                            idCardFrontFile != null && idCardBackFile != null
                        } else {
                            idCardFrontFile != null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Text(
                            stringResource(R.string.generate_sheet),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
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
                    // Spacer simmetrico al pulsante a destra: il tasto
                    // di scatto resta perfettamente centrato.
                    Spacer(Modifier.weight(1f))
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
                            contentDescription = stringResource(R.string.take_photo),
                            tint = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    if (frontBackMode || isAddingPage || isSignatureCapture) {
                        // A destra non c'e' "Avanti" (in aggiunta pagina c'e'
                        // "Fine" in alto, in firma solo lo scatto): spacer
                        // simmetrico, tasto di scatto perfettamente centrato.
                        Spacer(Modifier.weight(1f))
                    } else {
                        Button(
                            onClick = { onNext(documentId) },
                            enabled = batchFiles.isNotEmpty() || documentId != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                stringResource(R.string.next) + " →",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}


/** Slot fronte/retro: riquadro vuoto con etichetta, o miniatura + X per rifare. */
@Composable
private fun CaptureSlot(
    label: String,
    file: File?,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(72.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(12.dp))
    ) {
        if (file == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        } else {
            val thumb = remember(file) {
                ImageProcessor.decodeSampledBitmapFromFile(file, 480)
            }
            if (thumb != null) {
                Image(
                    bitmap = thumb.asImageBitmap(),
                    contentDescription = label,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            IconButton(
                onClick = onClear,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
            ) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.redo_label, label), modifier = Modifier.size(16.dp))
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
private fun DocumentGuideOverlay(modifier: Modifier = Modifier, aspect: Float? = null) {
    Canvas(modifier) {
        val guide = io.github.gentuser.folio.data.model.ScanGeometry.guideRectForAspect(
            size.width, size.height, aspect
        )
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

/**
 * Cornice guida per tessere fronte/retro: scrim scuro semi-trasparente
 * con "buco" trasparente (rettangolo arrotondato, bordo bianco)
 * dimensionato con [ScanGeometry.idGuideRect] all'aspect ratio reale
 * del formato selezionato.
 */
@Composable
private fun IdCardGuideOverlay(modifier: Modifier = Modifier, aspect: Float) {
    Canvas(modifier) {
        val hole = io.github.gentuser.folio.data.model.ScanGeometry.idGuideRect(
            size.width, size.height, aspect
        )
        val scrim = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f)
        drawRect(scrim, topLeft = androidx.compose.ui.geometry.Offset(0f, 0f),
            size = androidx.compose.ui.geometry.Size(hole.left, size.height))
        drawRect(scrim, topLeft = androidx.compose.ui.geometry.Offset(hole.right, 0f),
            size = androidx.compose.ui.geometry.Size(size.width - hole.right, size.height))
        drawRect(scrim, topLeft = androidx.compose.ui.geometry.Offset(hole.left, 0f),
            size = androidx.compose.ui.geometry.Size(hole.width, hole.top))
        drawRect(scrim, topLeft = androidx.compose.ui.geometry.Offset(hole.left, hole.bottom),
            size = androidx.compose.ui.geometry.Size(hole.width, size.height - hole.bottom))
        drawRoundRect(
            color = androidx.compose.ui.graphics.Color.White,
            topLeft = androidx.compose.ui.geometry.Offset(hole.left, hole.top),
            size = androidx.compose.ui.geometry.Size(hole.width, hole.height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(16f),
            style = Stroke(width = 4f)
        )
    }
}
