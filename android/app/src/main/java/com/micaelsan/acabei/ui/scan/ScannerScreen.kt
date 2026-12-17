package com.micaelsan.acabei.ui.scan

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.micaelsan.acabei.data.AcabeiRepository
import com.micaelsan.acabei.data.PairingResult
import com.micaelsan.acabei.service.AcabeiService
import com.micaelsan.acabei.ui.components.BrandMark
import com.micaelsan.acabei.util.AcabeiUrls
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ScannerScreen(
    repository: AcabeiRepository,
    onClose: () -> Unit,
    onPaired: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    var denied by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var torch by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var connectedLabel by remember { mutableStateOf<String?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var lastFailedRaw by remember { mutableStateOf<String?>(null) }
    var lastFailureAt by remember { mutableStateOf(0L) }
    val scanned = remember { AtomicBoolean(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { allowed ->
        granted = allowed
        denied = !allowed
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = hasCameraPermission(context)
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build(),
        )
    }

    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val oldStatus = controller?.isAppearanceLightStatusBars
        val oldNav = controller?.isAppearanceLightNavigationBars
        val oldKeepScreenOn = view.keepScreenOn
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        view.keepScreenOn = true
        onDispose {
            controller?.isAppearanceLightStatusBars = oldStatus ?: false
            controller?.isAppearanceLightNavigationBars = oldNav ?: false
            view.keepScreenOn = oldKeepScreenOn
        }
    }

    DisposableEffect(Unit) {
        onDispose { scanner.close() }
    }

    LaunchedEffect(message, busy, connectedLabel) {
        val current = message
        if (current != null && !busy && connectedLabel == null) {
            delay(3600)
            if (message == current && !busy && connectedLabel == null) message = null
        }
    }

    LaunchedEffect(camera, torch) {
        camera?.cameraControl?.enableTorch(torch)
    }

    fun finish(raw: String, force: Boolean = false) {
        if (!force && raw == lastFailedRaw && SystemClock.elapsedRealtime() - lastFailureAt < 5000) {
            return
        }
        if (!scanned.compareAndSet(false, true)) return
        val pairing = AcabeiUrls.parsePairing(raw)
        if (pairing == null) {
            scanned.set(false)
            lastFailedRaw = raw
            lastFailureAt = SystemClock.elapsedRealtime()
            message = "Esse QR não é do Acabei."
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        busy = true
        message = "Conectando ao hub…"
        scope.launch {
            val result = runCatching { repository.pair(pairing) }
                .getOrElse { PairingResult.Failure("Não consegui conectar ao hub. Tente de novo.") }
            when (result) {
                is PairingResult.Connected -> {
                    busy = false
                    message = null
                    connectedLabel = "Conectado ao hub"
                    runCatching { AcabeiService.start(context) }
                    delay(1200)
                    onPaired()
                }
                is PairingResult.Failure -> {
                    busy = false
                    scanned.set(false)
                    lastFailedRaw = raw
                    lastFailureAt = SystemClock.elapsedRealtime()
                    message = result.message
                }
            }
        }
    }

    // QR por foto: photo picker não pede permissão nenhuma
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null || busy || connectedLabel != null) {
            return@rememberLauncherForActivityResult
        }
        busy = true
        message = "Lendo a foto…"
        scope.launch {
            val result = runCatching { readQrFromImage(context, uri) }
            busy = false
            val raw = result.getOrNull()
            when {
                result.isFailure -> message = "Não consegui ler a foto. Tente outra imagem."
                raw == null -> message = "Nenhum QR encontrado na foto."
                AcabeiUrls.parsePairing(raw) == null -> {
                    lastFailedRaw = raw
                    lastFailureAt = SystemClock.elapsedRealtime()
                    message = "O QR da foto não é do Acabei."
                }
                else -> finish(raw, force = true)
            }
        }
    }

    fun launchPicker() {
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    if (!granted) {
        CameraPermissionPane(
            denied = denied,
            busy = busy,
            message = message,
            connectedLabel = connectedLabel,
            onGrant = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onClose = onClose,
            onOpenSettings = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            onPickImage = ::launchPicker,
        )
        return
    }

    DisposableEffect(granted, previewView) {
        val future = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var provider: ProcessCameraProvider? = null
        var boundCamera: Camera? = null
        var disposed = false

        future.addListener(
            {
                if (!disposed) {
                    runCatching {
                    provider = future.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also {
                            it.setAnalyzer(executor) { proxy ->
                                analyzeProxy(proxy, scanner, scanned) { raw ->
                                    executor.execute { if (!busy) finish(raw) }
                                }
                            }
                        }
                    boundCamera = provider?.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                    camera = boundCamera
                    }.onFailure {
                        message = "Não consegui abrir a câmera."
                    }
                }
            },
            executor,
        )

        onDispose {
            disposed = true
            boundCamera?.cameraControl?.enableTorch(false)
            provider?.unbindAll()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )
        ScannerOverlay()

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.45f)) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = Color.White)
                }
            }
            Spacer(Modifier.weight(1f))
            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.45f)) {
                IconButton(
                    onClick = { torch = !torch },
                    enabled = camera != null,
                ) {
                    AnimatedContent(
                        targetState = torch,
                        transitionSpec = {
                            (fadeIn(androidx.compose.animation.core.tween(150)) +
                                scaleIn(initialScale = 0.7f)) togetherWith
                                (fadeOut(androidx.compose.animation.core.tween(120)) +
                                    scaleOut(targetScale = 0.7f))
                        },
                        label = "torch",
                    ) { on ->
                        Icon(
                            imageVector = if (on) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = if (on) "Desligar lanterna" else "Ligar lanterna",
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Aponte para o QR do painel",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
            )
            Text(
                text = "O Acabei configura o endereço e o token sozinho.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.72f),
            )
            TextButton(
                onClick = ::launchPicker,
                enabled = !busy && connectedLabel == null,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color.White.copy(alpha = 0.9f),
                )
                Spacer(Modifier.width(8.dp))
                Text("Escolher foto com o QR", color = Color.White.copy(alpha = 0.9f))
            }
            AnimatedVisibility(
                visible = connectedLabel != null || message != null,
                enter = fadeIn(androidx.compose.animation.core.tween(160)) +
                    expandVertically(androidx.compose.animation.core.tween(200)),
                exit = fadeOut(androidx.compose.animation.core.tween(120)) +
                    shrinkVertically(androidx.compose.animation.core.tween(160)),
            ) {
                ScanStatusPill(
                    connectedLabel = connectedLabel,
                    message = message,
                    busy = busy,
                )
            }
        }
    }
}

@Composable
private fun ScanStatusPill(
    connectedLabel: String?,
    message: String?,
    busy: Boolean,
) {
    val connected = connectedLabel
    val text = message
    when {
        connected != null -> {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primary,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = connected,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
        text != null -> {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.72f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerOverlay() {
    val accent = MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "scan-line")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "line-progress",
    )

    Canvas(Modifier.fillMaxSize()) {
        val frame = minOf(size.width, size.height) * 0.68f
        val left = (size.width - frame) / 2f
        val top = (size.height - frame) / 2f
        val radius = CornerRadius(36.dp.toPx(), 36.dp.toPx())

        val scrim = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(0f, 0f, size.width, size.height))
            addRoundRect(RoundRect(Rect(left, top, left + frame, top + frame), radius))
        }
        drawPath(scrim, Color.Black.copy(alpha = 0.55f))
        drawRoundRect(
            color = Color.White.copy(alpha = 0.5f + 0.4f * (1f - progress)),
            topLeft = Offset(left, top),
            size = Size(frame, frame),
            cornerRadius = radius,
            style = Stroke(width = (1.6.dp + 0.6.dp * (1f - progress)).toPx()),
        )

        val inset = 30.dp.toPx()
        val lineY = top + 36.dp.toPx() + (frame - 72.dp.toPx()) * progress
        drawLine(
            color = accent,
            start = Offset(left + inset, lineY),
            end = Offset(left + frame - inset, lineY),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun CameraPermissionPane(
    denied: Boolean,
    busy: Boolean,
    message: String?,
    connectedLabel: String?,
    onGrant: () -> Unit,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickImage: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF151110)),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BrandMark(size = 66.dp)
            Icon(
                imageVector = Icons.Rounded.QrCodeScanner,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(42.dp),
            )
            Text(
                text = "Preciso da câmera",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
            )
            Text(
                text = "O pareamento é feito lendo o QR do painel — pela câmera ou por uma foto.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.72f),
            )
            Spacer(Modifier.size(4.dp))
            Button(onClick = onGrant, shape = CircleShape) {
                Text("Permitir câmera")
            }
            TextButton(
                onClick = onPickImage,
                enabled = !busy && connectedLabel == null,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Usar uma foto com o QR", color = Color.White)
            }
            AnimatedVisibility(
                visible = connectedLabel != null || message != null,
                enter = fadeIn(androidx.compose.animation.core.tween(160)) +
                    expandVertically(androidx.compose.animation.core.tween(200)),
                exit = fadeOut(androidx.compose.animation.core.tween(120)) +
                    shrinkVertically(androidx.compose.animation.core.tween(160)),
            ) {
                ScanStatusPill(
                    connectedLabel = connectedLabel,
                    message = message,
                    busy = busy,
                )
            }
            if (denied) {
                TextButton(onClick = onOpenSettings) {
                    Text("Abrir ajustes do app", color = Color.White)
                }
            }
        }
        TextButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp),
        ) {
            Text("Voltar", color = Color.White)
        }
    }
}

private fun hasCameraPermission(context: android.content.Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
}

@OptIn(ExperimentalGetImage::class)
private fun analyzeProxy(
    proxy: ImageProxy,
    scanner: BarcodeScanner,
    scanned: AtomicBoolean,
    onRaw: (String) -> Unit,
) {
    if (scanned.get()) {
        proxy.close()
        return
    }
    val mediaImage = proxy.image
    if (mediaImage == null) {
        proxy.close()
        return
    }
    val image = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
    scanner.process(image)
        .addOnSuccessListener { barcodes ->
            val raws = barcodes.mapNotNull { it.rawValue }
            val preferred = raws.firstOrNull { AcabeiUrls.parsePairing(it) != null }
                ?: raws.firstOrNull()
            preferred?.let(onRaw)
        }
        .addOnCompleteListener { proxy.close() }
}
