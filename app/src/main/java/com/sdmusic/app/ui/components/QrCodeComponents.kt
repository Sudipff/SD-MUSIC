package com.sdmusic.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.Size
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sdmusic.app.ui.motion.SdMotion
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.sdmusic.app.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object QrCodeGenerator {
    fun generateBitmap(
        content: String,
        sizePx: Int = 512,
        foregroundColor: Int = AndroidColor.parseColor("#0A0D10"),
        backgroundColor: Int = AndroidColor.WHITE,
        margin: Int = 1
    ): Bitmap? {
        if (content.isBlank() || sizePx <= 0) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to margin.coerceAtLeast(0),
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (matrix[x, y]) foregroundColor else backgroundColor
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        }.getOrNull()
    }
}

@Composable
fun ListenTogetherQrImage(
    payload: String,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp
) {
    val bitmap = remember(payload) {
        QrCodeGenerator.generateBitmap(payload, sizePx = 560)
    }
    if (bitmap != null) {
        Surface(
            modifier = modifier.size(size),
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            shadowElevation = 6.dp
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Listen Together room QR code",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp)
            )
        }
    }
}

@Composable
fun QrCodeScannerDialog(
    onCodeScanned: (String) -> Unit,
    onDismiss: () -> Unit,
    inShell: Boolean = false
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    val visibilityState = remember { MutableTransitionState(false) }
    var isClosing by remember { mutableStateOf(false) }
    var pendingScannedCode by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        visibilityState.targetState = true
    }

    val requestClose: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            visibilityState.targetState = false
        }
    }

    val latestOnCodeScanned by rememberUpdatedState(onCodeScanned)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val finishClose: () -> Unit = {
        val code = pendingScannedCode
        if (code != null) {
            pendingScannedCode = null
            latestOnCodeScanned(code)
        } else {
            latestOnDismiss()
        }
    }
    LaunchedEffect(isClosing, visibilityState.isIdle, visibilityState.currentState) {
        if (isClosing && visibilityState.isIdle && !visibilityState.currentState) {
            finishClose()
        }
    }
    LaunchedEffect(isClosing) {
        if (isClosing) {
            kotlinx.coroutines.delay(500L)
            finishClose()
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }
    var galleryError by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequestedOnce = true
    }

    val barcodeScanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        BarcodeScanning.getClient(options)
    }

    DisposableEffect(barcodeScanner) {
        onDispose {
            runCatching { barcodeScanner.close() }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        galleryError = null
        runCatching { InputImage.fromFilePath(context, uri) }
            .onSuccess { inputImage ->
                barcodeScanner.process(inputImage)
                    .addOnSuccessListener { barcodes ->
                        val raw = barcodes.firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }
                        if (raw != null) {
                            pendingScannedCode = raw
                            requestClose()
                        } else {
                            galleryError = "No QR code found in the selected image."
                        }
                    }
                    .addOnFailureListener {
                        galleryError = "Could not decode QR code from image."
                    }
            }
            .onFailureListenerSafe {
                galleryError = "Unable to open selected image."
            }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val scannerEnter = if (reducedMotion) {
        fadeIn(tween(140))
    } else {
        slideInVertically(
            animationSpec = tween(durationMillis = 340, easing = SdMotion.EmphasizedDecelerate),
            initialOffsetY = { (it * 0.16f).toInt() }
        ) + scaleIn(
            animationSpec = tween(durationMillis = 340, easing = SdMotion.EmphasizedDecelerate),
            initialScale = 0.94f
        ) + fadeIn(
            animationSpec = tween(durationMillis = 220, easing = SdMotion.StandardEasing)
        )
    }
    val scannerExit = if (reducedMotion) {
        fadeOut(tween(110))
    } else {
        slideOutVertically(
            animationSpec = tween(durationMillis = 240, easing = SdMotion.EmphasizedAccelerate),
            targetOffsetY = { (it * 0.16f).toInt() }
        ) + scaleOut(
            animationSpec = tween(durationMillis = 240, easing = SdMotion.EmphasizedAccelerate),
            targetScale = 0.94f
        ) + fadeOut(
            animationSpec = tween(durationMillis = 190, easing = SdMotion.EmphasizedAccelerate)
        )
    }

    val body: @Composable () -> Unit = {
        val tapBlocker = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (inShell) {
                        Modifier.clickable(
                            interactionSource = tapBlocker,
                            indication = null,
                            onClick = {}
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            AnimatedVisibility(
                visibleState = visibilityState,
                enter = fadeIn(tween(if (reducedMotion) 110 else 220, easing = SdMotion.StandardEasing)),
                exit = fadeOut(tween(if (reducedMotion) 100 else 190, easing = SdMotion.EmphasizedAccelerate)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF070A0D))
                )
            }

            AnimatedVisibility(
                visibleState = visibilityState,
                enter = scannerEnter,
                exit = scannerExit,
                modifier = Modifier.fillMaxSize()
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF070A0D)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (hasCameraPermission) {
                            CameraQrPreviewContent(
                                barcodeScanner = barcodeScanner,
                                onCodeDetected = { raw ->
                                    pendingScannedCode = raw
                                    requestClose()
                                },
                                onPickFromGallery = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onClose = requestClose,
                                galleryError = galleryError
                            )
                        } else {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing)
                            ) {
                                val isLandscapeCompact = maxWidth > maxHeight && maxHeight < 520.dp
                                val scrollState = rememberScrollState()
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(scrollState)
                                        .padding(
                                            horizontal = if (isLandscapeCompact) 24.dp else 24.dp,
                                            vertical = if (isLandscapeCompact) 14.dp else 20.dp
                                        ),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = if (isLandscapeCompact) {
                                        Arrangement.spacedBy(12.dp)
                                    } else {
                                        Arrangement.SpaceBetween
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Start
                                    ) {
                                        IconButton(
                                            onClick = requestClose,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(Color(0xFF1F272E))
                                                .testTag("qr_scanner_close_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Close scanner",
                                                tint = Color.White
                                            )
                                        }
                                    }

                                    if (isLandscapeCompact) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .widthIn(max = 680.dp)
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(28.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                horizontalAlignment = Alignment.Start,
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = Color(0xFF1A2832),
                                                    modifier = Modifier.size(60.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.QrCodeScanner,
                                                            contentDescription = null,
                                                            tint = Color(0xFFAADDF5),
                                                            modifier = Modifier.size(28.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = "Camera access needed to scan QR codes",
                                                    color = Color.White,
                                                    fontSize = 19.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Start
                                                )
                                                Text(
                                                    text = if (permissionRequestedOnce) {
                                                        "Camera permission was denied. You can grant camera access or pick a QR screenshot directly from your gallery."
                                                    } else {
                                                        "Allow camera access to scan a friend's Listen Together QR code, or select one from your gallery."
                                                    },
                                                    color = Color(0xFF9EAAB3),
                                                    fontSize = 13.5.sp,
                                                    lineHeight = 19.sp,
                                                    textAlign = TextAlign.Start
                                                )
                                            }
                                            Column(
                                                modifier = Modifier.widthIn(min = 216.dp, max = 264.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                galleryError?.let { msg ->
                                                    Text(
                                                        text = msg,
                                                        color = Color(0xFFFCA5A5),
                                                        fontSize = 13.sp,
                                                        textAlign = TextAlign.Center
                                                    )
                                                }
                                                Button(
                                                    onClick = {
                                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                                    },
                                                    shape = CircleShape,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = Color(0xFFAADDF5),
                                                        contentColor = Color(0xFF0A1620)
                                                    ),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(50.dp)
                                                ) {
                                                    Text("Grant camera access", fontWeight = FontWeight.SemiBold)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        photoPickerLauncher.launch(
                                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                        )
                                                    },
                                                    shape = CircleShape,
                                                    border = ButtonDefaults.outlinedButtonBorder(enabled = true),
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(50.dp)
                                                        .testTag("qr_pick_gallery_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PhotoLibrary,
                                                        contentDescription = null,
                                                        tint = Color(0xFFAADDF5),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Scan from gallery", fontWeight = FontWeight.Medium)
                                                }
                                            }
                                        }
                                    } else {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(14.dp),
                                            modifier = Modifier.widthIn(max = 380.dp)
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Color(0xFF1A2832),
                                                modifier = Modifier.size(72.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.QrCodeScanner,
                                                        contentDescription = null,
                                                        tint = Color(0xFFAADDF5),
                                                        modifier = Modifier.size(34.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "Camera access needed to scan QR codes",
                                                color = Color.White,
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center
                                            )
                                            Text(
                                                text = if (permissionRequestedOnce) {
                                                    "Camera permission was denied. You can grant camera access or pick a QR screenshot directly from your gallery."
                                                } else {
                                                    "Allow camera access to scan a friend's Listen Together QR code, or select one from your gallery."
                                                },
                                                color = Color(0xFF9EAAB3),
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp,
                                                textAlign = TextAlign.Center
                                            )
                                            galleryError?.let { msg ->
                                                Text(
                                                    text = msg,
                                                    color = Color(0xFFFCA5A5),
                                                    fontSize = 13.sp,
                                                    textAlign = TextAlign.Center
                                                )
                                            }
                                            Button(
                                                onClick = {
                                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                                },
                                                shape = CircleShape,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = Color(0xFFAADDF5),
                                                    contentColor = Color(0xFF0A1620)
                                                ),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(50.dp)
                                            ) {
                                                Text("Grant camera access", fontWeight = FontWeight.SemiBold)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    photoPickerLauncher.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                },
                                                shape = CircleShape,
                                                border = ButtonDefaults.outlinedButtonBorder(enabled = true),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(50.dp)
                                                    .testTag("qr_pick_gallery_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PhotoLibrary,
                                                    contentDescription = null,
                                                    tint = Color(0xFFAADDF5),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text("Scan from gallery", fontWeight = FontWeight.Medium)
                                            }
                                        }
                                        Spacer(Modifier.height(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (inShell) {
        BackHandler(enabled = true, onBack = requestClose)
        body()
    } else {
        Dialog(
            onDismissRequest = requestClose,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnClickOutside = false,
                decorFitsSystemWindows = false
            )
        ) {
            val view = LocalView.current
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            DisposableEffect(dialogWindow, view) {
                dialogWindow?.let { win ->
                    win.setWindowAnimations(0)
                    win.setLayout(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT
                    )
                    win.setBackgroundDrawableResource(android.R.color.transparent)
                    win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    WindowCompat.setDecorFitsSystemWindows(win, false)
                }
                onDispose { }
            }
            body()
        }
    }
}

private inline fun <T> Result<T>.onFailureListenerSafe(block: (Throwable) -> Unit): Result<T> {
    exceptionOrNull()?.let(block)
    return this
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraQrPreviewContent(
    barcodeScanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    onCodeDetected: (String) -> Unit,
    onPickFromGallery: () -> Unit,
    onClose: () -> Unit,
    galleryError: String?
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnCodeDetected by rememberUpdatedState(onCodeDetected)
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val detectedLock = remember { AtomicBoolean(false) }

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var isDisposed by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed = true
            runCatching { cameraProviderRef?.unbindAll() }
            cameraProviderRef = null
            cameraExecutor.shutdown()
        }
    }

    LaunchedEffect(previewViewRef, lifecycleOwner) {
        val previewView = previewViewRef ?: return@LaunchedEffect
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            if (isDisposed) return@addListener
            runCatching {
                val cameraProvider = cameraProviderFuture.get()
                cameraProviderRef = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                    val mediaImage = imageProxy.image
                    if (mediaImage == null || detectedLock.get()) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val inputImage = InputImage.fromMediaImage(
                        mediaImage,
                        imageProxy.imageInfo.rotationDegrees
                    )
                    barcodeScanner.process(inputImage)
                        .addOnSuccessListener { barcodes ->
                            val value = barcodes.firstNotNullOfOrNull {
                                it.rawValue?.trim()?.takeIf(String::isNotEmpty)
                            }
                            if (value != null && detectedLock.compareAndSet(false, true)) {
                                latestOnCodeDetected(value)
                            }
                        }
                        .addOnCompleteListener {
                            imageProxy.close()
                        }
                }

                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                cameraRef = camera
            }.onFailure { err ->
                cameraError = err.localizedMessage ?: "Unable to start camera preview."
            }
        }, mainExecutor)
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            runCatching { cameraProviderRef?.unbindAll() }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscapeCompact = maxWidth > maxHeight && maxHeight < 520.dp

        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewViewRef = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Dimmed scrim with transparent rounded viewfinder cutout and sky-blue corners
        Canvas(modifier = Modifier.fillMaxSize()) {
            val boxSize = if (isLandscapeCompact) {
                minOf(size.width * 0.44f, size.height * 0.72f)
            } else {
                minOf(size.width, size.height) * 0.68f
            }
            val left = if (isLandscapeCompact) {
                (size.width * 0.56f - boxSize) / 2f
            } else {
                (size.width - boxSize) / 2f
            }
            val top = if (isLandscapeCompact) {
                (size.height - boxSize) / 2f
            } else {
                (size.height - boxSize) / 2.2f
            }
            val rect = Rect(left, top, left + boxSize, top + boxSize)
            val cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx())
            val holePath = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(rect, cornerRadius))
            }
            clipPath(holePath, clipOp = ClipOp.Difference) {
                drawRect(Color(0x9906090C))
            }
            drawRoundRect(
                color = Color(0xFFAADDF5),
                topLeft = Offset(left, top),
                size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
                cornerRadius = cornerRadius,
                style = Stroke(width = 2.5.dp.toPx())
            )
        }

        val activeError = galleryError ?: cameraError
        if (isLandscapeCompact) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(0.56f)
                        .fillMaxHeight()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x991A2229))
                                .testTag("qr_scanner_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close scanner",
                                tint = Color.White
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                        .padding(start = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (cameraRef?.cameraInfo?.hasFlashUnit() == true) {
                            IconButton(
                                onClick = {
                                    val next = !torchEnabled
                                    torchEnabled = next
                                    cameraRef?.cameraControl?.enableTorch(next)
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0x991A2229))
                                    .testTag("qr_scanner_flash_button")
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                                    contentDescription = if (torchEnabled) "Turn off flash" else "Turn on flash",
                                    tint = if (torchEnabled) Color(0xFFAADDF5) else Color.White
                                )
                            }
                        } else {
                            Spacer(Modifier.height(48.dp))
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (activeError != null) {
                            Surface(
                                color = Color(0xCC3B161B),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = activeError,
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.listen_together_scan_qr),
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Point your camera at a friend's Listen Together QR code",
                            color = Color(0xFFB8C4CC),
                            fontSize = 12.5.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(2.dp))

                        Surface(
                            onClick = onPickFromGallery,
                            shape = CircleShape,
                            color = Color(0xCC1E252C),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF333F4B)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("qr_pick_gallery_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    tint = Color(0xFFAADDF5),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Scan from gallery",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x991A2229))
                            .testTag("qr_scanner_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close scanner",
                            tint = Color.White
                        )
                    }

                    if (cameraRef?.cameraInfo?.hasFlashUnit() == true) {
                        IconButton(
                            onClick = {
                                val next = !torchEnabled
                                torchEnabled = next
                                cameraRef?.cameraControl?.enableTorch(next)
                            },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0x991A2229))
                                .testTag("qr_scanner_flash_button")
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                                contentDescription = if (torchEnabled) "Turn off flash" else "Turn on flash",
                                tint = if (torchEnabled) Color(0xFFAADDF5) else Color.White
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (activeError != null) {
                        Surface(
                            color = Color(0xCC3B161B),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = activeError,
                                color = Color(0xFFFCA5A5),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.listen_together_scan_qr),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Point your camera at a friend's Listen Together QR code",
                        color = Color(0xFFB8C4CC),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )

                    Surface(
                        onClick = onPickFromGallery,
                        shape = CircleShape,
                        color = Color(0xCC1E252C),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF333F4B)),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qr_pick_gallery_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = Color(0xFFAADDF5),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Scan from gallery",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
