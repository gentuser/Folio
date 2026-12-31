@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.gentuser.folio.ui.screens

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import io.github.gentuser.folio.R
import io.github.gentuser.folio.domain.BarcodeAction
import io.github.gentuser.folio.domain.BarcodeActions
import io.github.gentuser.folio.domain.BarcodeHit
import io.github.gentuser.folio.domain.BarcodeManager
import kotlinx.coroutines.launch

/**
 * Scanner QR / barcode: inquadramento continuo con CameraX + ZXing
 * (on-device). Al primo rilevamento mostra il valore con azioni
 * Apri / Copia; alternativa: rilevare da un'immagine della Galleria.
 */
@Composable
fun BarcodeScanScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var detected by remember { mutableStateOf<BarcodeHit?>(null) }
    var isDetectingFile by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val detectedState = rememberUpdatedState(detected)
    val previewViewRef = remember { arrayOf<PreviewView?>(null) }
    val cameraRef = remember { arrayOf<Camera?>(null) }
    var previewReady by remember { mutableStateOf(false) }
    var isFlashOn by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }

    // Torcia: applica lo stato alla CameraX corrente senza ri-binding;
    // enableTorch e' asincrono, gli esiti vengono registrati.
    fun setTorch(on: Boolean) {
        val current = cameraRef[0] ?: return
        val future = runCatching { current.cameraControl.enableTorch(on) }
            .getOrElse { error ->
                Log.w("BarcodeScanScreen", "enableTorch($on) non avviato", error)
                return
            }
        future.addListener(
            Runnable {
                runCatching {
                    if (future.isCancelled) {
                        Log.w("BarcodeScanScreen", "enableTorch($on) annullato")
                    } else {
                        future.get() // solleva se la richiesta e' fallita
                        Log.d("BarcodeScanScreen", "Torcia ${if (on) "ON" else "OFF"}")
                    }
                }.onFailure { error ->
                    Log.w("BarcodeScanScreen", "enableTorch($on) fallito", error)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    // Alla uscita dalla schermata la torcia si spegne (la camera viene
    // rilasciata dal lifecycle, ma la torcia va spenta esplicitamente).
    DisposableEffect(Unit) {
        onDispose { runCatching { cameraRef[0]?.cameraControl?.enableTorch(false) } }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isDetectingFile = true
            val hits = BarcodeManager.detectFromUri(context, uri)
            isDetectingFile = false
            if (hits.isNotEmpty()) detected = hits.first()
            else snackbarHostState.showSnackbar(context.getString(R.string.barcode_not_found))
        }
    }

    LaunchedEffect(hasPermission, previewReady) {
        if (!hasPermission || !previewReady) return@LaunchedEffect
        val previewView = previewViewRef[0] ?: return@LaunchedEffect
        val provider = ProcessCameraProvider.getInstance(context).get()
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        // Executor dedicato a singolo thread + rilevamento bloccante:
        // l'ImageProxy va chiuso SOLO dopo che ZXing ha finito di
        // leggere l'Image (decodifica sincrona sulla Y-plane).
        // Chiuderlo subito dopo un launch asincrono causava
        // IllegalStateException: Image is already closed.
        val analyzerExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
        analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
            try {
                val image = imageProxy.image
                if (image != null && detectedState.value == null) {
                    val hits = kotlinx.coroutines.runBlocking {
                        BarcodeManager.detectFromFrame(image, imageProxy.imageInfo.rotationDegrees)
                    }
                    if (hits.isNotEmpty()) {
                        scope.launch { detected = hits.first() }
                    }
                }
            } finally {
                imageProxy.close()
            }
        }
        runCatching {
            provider.unbindAll()
            cameraRef[0] = provider.bindToLifecycle(
                lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
            )
            hasFlashUnit = runCatching { cameraRef[0]?.cameraInfo?.hasFlashUnit() == true }
                .getOrDefault(false)
            if (isFlashOn && hasFlashUnit) setTorch(true)
        }
    }

    // Torcia applicata senza ri-binding quando il toggle cambia.
    LaunchedEffect(isFlashOn) {
        if (hasFlashUnit) setTorch(isFlashOn)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_barcode)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // Flash (torcia) per l'acquisizione: visibile solo se la
                    // camera ha un'unita' flash; evidenziato quando acceso.
                    IconButton(
                        onClick = { isFlashOn = !isFlashOn },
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (hasPermission) {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            previewViewRef[0] = this
                            previewReady = true
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                // Cornice guida centrale.
                Canvas(Modifier.fillMaxSize()) {
                    val rect = androidx.compose.ui.geometry.Rect(
                        left = size.width * 0.15f,
                        top = size.height * 0.32f,
                        right = size.width * 0.85f,
                        bottom = size.height * 0.62f
                    )
                    drawRoundRect(
                        color = androidx.compose.ui.graphics.Color(0xFF8C9EFF),
                        topLeft = rect.topLeft,
                        size = rect.size,
                        cornerRadius = CornerRadius(24f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(stringResource(R.string.camera_permission_required))
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text(stringResource(R.string.grant_camera_permission))
                    }
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                OutlinedButton(
                    onClick = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !isDetectingFile
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.scan_from_image))
                }
            }
        }
    }

    detected?.let { hit ->
        AlertDialog(
            onDismissRequest = { detected = null },
            title = { Text(stringResource(R.string.barcode_found)) },
            text = {
                Column {
                    Text(
                        hit.rawValue,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 6
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        hit.formatName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                val action = BarcodeActions.actionFor(hit.rawValue)
                if (action != BarcodeAction.COPY_TEXT) {
                    TextButton(onClick = {
                        detected = null
                        BarcodeActions.openUriFor(hit.rawValue)?.let { uri ->
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    }) { Text(stringResource(R.string.open)) }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    detected = null
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(
                        android.content.ClipData.newPlainText(
                            context.getString(R.string.scan_barcode), hit.rawValue
                        )
                    )
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.ocr_copied))
                    }
                }) { Text(stringResource(R.string.copy)) }
            }
        )
    }
}
