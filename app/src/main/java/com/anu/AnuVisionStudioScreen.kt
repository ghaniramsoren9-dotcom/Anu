package com.anu

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.anu.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

private enum class AnuLensMode(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val promptInstruction: String,
    val placeholderTip: String
) {
    LIVE(
        id = "live",
        label = "Live",
        icon = Icons.Rounded.GraphicEq,
        promptInstruction = "Briefly describe what you see in front of the camera in 1-2 natural sentences.",
        placeholderTip = "Real-time AI streaming sees through your camera and answers naturally aloud."
    ),
    OCR(
        id = "ocr",
        label = "OCR Text",
        icon = Icons.Rounded.DocumentScanner,
        promptInstruction = "Extract and transcribe all visible printed or handwritten text accurately from this image. Preserve structure cleanly.",
        placeholderTip = "Scan documents, notes, books, or receipts and copy clean extracted text."
    ),
    TRANSLATE(
        id = "translate",
        label = "Translate",
        icon = Icons.Rounded.Translate,
        promptInstruction = "Read all visible text in this image and translate its meaning clearly into Odia and English side by side.",
        placeholderTip = "Point at any sign, menu, or document to translate into Odia & English."
    ),
    SOLVE(
        id = "solve",
        label = "Solve",
        icon = Icons.Rounded.Calculate,
        promptInstruction = "Identify the math problem, coding question, or study exercise in this image and explain the step-by-step solution clearly.",
        placeholderTip = "Point at math equations, diagrams, or code for step-by-step explanations."
    ),
    IDENTIFY(
        id = "identify",
        label = "Identify",
        icon = Icons.Rounded.AutoAwesome,
        promptInstruction = "Identify the main object, plant, product, gadget, or landmark in this image and give useful details.",
        placeholderTip = "Identify objects, plants, labels, or everyday items in one tap."
    ),
    QR_LINK(
        id = "qr",
        label = "QR / Link",
        icon = Icons.Rounded.QrCodeScanner,
        promptInstruction = "Read any QR code, barcode, URL, website address, or product number visible in this image. If a website URL is shown or encoded, output the full https:// URL clearly.",
        placeholderTip = "Scan URLs, QR links, or packaging codes and open links in Anu Browser."
    )
}

/**
 * Style A: Soft Pastel Lens Studio (Astra Style) with Live Camera Streaming,
 * Smart Lens Modes, Tap-to-Focus, Optical Zoom, Gallery Analysis & Insight Actions.
 */
@Composable
fun AnuSoftVisionStudioScreen(
    state: AnuUiState,
    onToggleVision: () -> Unit,
    onSendLiveFrame: (String) -> Unit,
    onSendVisionPrompt: (String) -> Unit,
    onAnalyzeSilent: (ByteArray, String, Boolean, (String, String?) -> Unit) -> Unit,
    onSaveMemory: (String) -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val clipboardManager = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var micPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micPermissionGranted = granted
    }
    val settingsStore = remember { AnuSettingsStore.getInstance(context) }
    val settingsVersion by settingsStore.stateVersion.collectAsState()
    val assistantName = settingsStore.rememberAssistantName()
    val voiceReplyEnabled = remember(settingsVersion) { settingsStore.chatVoiceReplyEnabled }
    val isSpeaking by AnuSpeechHelper.isSpeaking.collectAsState()

    var cameraPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraPermissionGranted = granted
    }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var isTorchOn by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableFloatStateOf(1.0f) }
    var selectedMode by remember {
        mutableStateOf(
            AnuLensMode.values().firstOrNull { it.id == settingsStore.visionDraftModeId } ?: AnuLensMode.LIVE
        )
    }
    var isAnalyzing by remember { mutableStateOf(false) }
    var visionPrompt by remember { mutableStateOf(settingsStore.visionDraftPrompt) }
    var lastObservationTime by remember { mutableStateOf("") }
    var detectedUrl by remember { mutableStateOf<String?>(null) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }

    var galleryBitmap by remember {
        mutableStateOf(
            settingsStore.visionDraftGalleryPath.takeIf { it.isNotBlank() }?.let { path ->
                runCatching {
                    val f = java.io.File(path)
                    if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                }.getOrNull()
            }
        )
    }
    var galleryBytes by remember {
        mutableStateOf(
            settingsStore.visionDraftGalleryPath.takeIf { it.isNotBlank() }?.let { path ->
                runCatching {
                    val f = java.io.File(path)
                    if (f.exists()) f.readBytes() else null
                }.getOrNull()
            }
        )
    }

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var cameraControlRef by remember { mutableStateOf<CameraControl?>(null) }
    var cameraInfoRef by remember { mutableStateOf<CameraInfo?>(null) }
    val cameraProviderRef = remember { mutableStateOf<ProcessCameraProvider?>(null) }

    val glassSurfaceColor = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.90f)
    val glassBorderColor = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.24f else 0.14f)
    val studioBackground = if (colors.isDark) {
        Brush.verticalGradient(listOf(colors.background, colors.background))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFF6F4FD), Color(0xFFFAF9FE), Color(0xFFF2EEFC)))
    }

    fun compressBitmapToJpeg(bmp: Bitmap, maxDim: Int = 1280, quality: Int = 84): ByteArray {
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return ByteArray(0)
        return runCatching {
            val safeCopy = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
                bmp.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bmp
            }
            val scaled = if (safeCopy.width > maxDim || safeCopy.height > maxDim) {
                val factor = maxDim.toFloat() / maxOf(safeCopy.width, safeCopy.height)
                Bitmap.createScaledBitmap(
                    safeCopy,
                    (safeCopy.width * factor).toInt().coerceAtLeast(1),
                    (safeCopy.height * factor).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                safeCopy
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }.getOrDefault(ByteArray(0))
    }

    fun analyzeCurrentVisual(customPrompt: String? = null) {
        scope.launch {
            val capturedBytes = galleryBytes ?: run {
                // CameraX PreviewView.bitmap MUST be read on the Main thread!
                val liveBmp = runCatching { previewViewRef?.bitmap }.getOrNull()
                if (liveBmp == null) {
                    Toast.makeText(context, "Camera preview not ready yet.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                withContext(Dispatchers.Default) { compressBitmapToJpeg(liveBmp) }
            }
            if (capturedBytes.isEmpty()) {
                Toast.makeText(context, "Could not capture image frame. Try again.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val finalPrompt = customPrompt?.trim().takeIf { !it.isNullOrBlank() } ?: selectedMode.promptInstruction
            isAnalyzing = true
            onAnalyzeSilent(capturedBytes, finalPrompt, voiceReplyEnabled) { resultText, foundUrl ->
                isAnalyzing = false
                detectedUrl = foundUrl ?: Regex("https?://[^\\s\\)\\]>\"']+").find(resultText)?.value
                lastObservationTime = SimpleDateFormat("h:mm:ss a", Locale("en", "IN")).format(Date())
            }
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val loaded = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (loaded != null) {
                    val compressed = compressBitmapToJpeg(loaded, maxDim = 1280, quality = 85)
                    val draftFile = java.io.File(context.filesDir, "vision_draft.jpg")
                    runCatching { draftFile.writeBytes(compressed) }
                    settingsStore.visionDraftGalleryPath = draftFile.absolutePath
                    withContext(Dispatchers.Main) {
                        galleryBitmap = loaded
                        galleryBytes = compressed
                        isAnalyzing = true
                    }
                    onAnalyzeSilent(compressed, selectedMode.promptInstruction, voiceReplyEnabled) { resultText, foundUrl ->
                        isAnalyzing = false
                        detectedUrl = foundUrl ?: Regex("https?://[^\\s\\)\\]>\"']+").find(resultText)?.value
                        lastObservationTime = SimpleDateFormat("h:mm:ss a", Locale("en", "IN")).format(Date())
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Could not load selected photo.", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // Real-time continuous frame streaming (~1.2s cadence) during active Live mode
    LaunchedEffect(state.isVisionActive, selectedMode, cameraPermissionGranted, galleryBitmap) {
        if (state.isVisionActive && selectedMode == AnuLensMode.LIVE && cameraPermissionGranted && galleryBitmap == null) {
            while (isActive && state.isVisionActive && selectedMode == AnuLensMode.LIVE && galleryBitmap == null) {
                val bmp = runCatching { previewViewRef?.bitmap }.getOrNull()
                if (bmp != null) {
                    val b64 = withContext(Dispatchers.Default) {
                        val jpeg = compressBitmapToJpeg(bmp, maxDim = 768, quality = 72)
                        if (jpeg.isEmpty()) "" else android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)
                    }
                    if (b64.isNotEmpty()) onSendLiveFrame(b64)
                }
                delay(1200L)
            }
        }
    }

    // Auto-clear tap-to-focus reticle after 1.4s
    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            delay(1400L)
            focusTapOffset = null
        }
    }

    // Bind camera safely when lensFacing or gallery preview state changes
    LaunchedEffect(lensFacing, cameraPermissionGranted, previewViewRef, galleryBitmap == null) {
        if (galleryBitmap != null) return@LaunchedEffect
        val pv = previewViewRef ?: return@LaunchedEffect
        if (!cameraPermissionGranted) return@LaunchedEffect
        runCatching {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener({
                runCatching {
                    val provider = providerFuture.get()
                    cameraProviderRef.value = provider
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(pv.surfaceProvider)
                    }
                    val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview)
                    cameraControlRef = cam.cameraControl
                    cameraInfoRef = cam.cameraInfo
                    cam.cameraControl.enableTorch(isTorchOn && lensFacing == CameraSelector.LENS_FACING_BACK)
                    cam.cameraControl.setZoomRatio(zoomRatio.coerceIn(1f, cam.cameraInfo.zoomState.value?.maxZoomRatio ?: 4f))
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            runCatching { cameraProviderRef.value?.unbindAll() }
        }
    }

    val liveText = state.visionDescription.trim()
    val urlFromState = remember(liveText) { Regex("https?://[^\\s\\)\\]>\"']+").find(liveText)?.value }
    val activeUrl = detectedUrl ?: urlFromState

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(studioBackground)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Minimal Glass Header (clears top-left drawer hamburger safely with start = 52.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 52.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "$assistantName Vision",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = CircleShape,
                        color = when {
                            isAnalyzing -> colors.accentPrimary.copy(alpha = 0.16f)
                            state.isVisionActive -> Color(0xFF10B981).copy(alpha = 0.16f)
                            else -> colors.chipBackground
                        },
                        border = BorderStroke(0.8.dp, glassBorderColor)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isAnalyzing -> colors.accentPrimary
                                            state.isVisionActive -> Color(0xFF10B981)
                                            else -> colors.textSecondary
                                        }
                                    )
                            )
                            Text(
                                text = when {
                                    isAnalyzing -> "Scanning"
                                    state.isVisionActive && selectedMode == AnuLensMode.LIVE -> "Live"
                                    galleryBitmap != null -> "Photo"
                                    else -> "Ready"
                                },
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = glassSurfaceColor,
                    border = BorderStroke(1.dp, glassBorderColor),
                    modifier = Modifier.size(36.dp),
                    onClick = {
                        val nextMuted = voiceReplyEnabled
                        settingsStore.chatVoiceReplyEnabled = !nextMuted
                        if (nextMuted) AnuSpeechHelper.stop()
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (voiceReplyEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            contentDescription = "Voice feedback",
                            tint = if (voiceReplyEnabled) colors.accentPrimary else colors.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = if (isTorchOn) colors.accentPrimary.copy(alpha = 0.18f) else glassSurfaceColor,
                    border = BorderStroke(1.dp, glassBorderColor),
                    modifier = Modifier.size(36.dp),
                    onClick = {
                        isTorchOn = !isTorchOn
                        cameraControlRef?.enableTorch(isTorchOn && lensFacing == CameraSelector.LENS_FACING_BACK)
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isTorchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            contentDescription = "Flash",
                            tint = if (isTorchOn) colors.accentPrimary else colors.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = glassSurfaceColor,
                    border = BorderStroke(1.dp, glassBorderColor),
                    modifier = Modifier.size(36.dp),
                    onClick = {
                        galleryBitmap = null
                        galleryBytes = null
                        settingsStore.visionDraftGalleryPath = ""
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                        if (lensFacing == CameraSelector.LENS_FACING_FRONT) isTorchOn = false
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Cameraswitch,
                            contentDescription = "Switch camera",
                            tint = colors.accentPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        // 2. Soft Rounded Camera Viewfinder Studio Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(28.dp))
                .background(if (colors.isDark) Color(0xFF0F172A) else Color(0xFFEDE9FA))
                .border(1.2.dp, glassBorderColor, RoundedCornerShape(28.dp))
                .pointerInput(cameraControlRef, galleryBitmap) {
                    detectTapGestures { offset ->
                        if (galleryBitmap == null) {
                            focusTapOffset = offset
                            val pv = previewViewRef ?: return@detectTapGestures
                            runCatching {
                                val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                                val action = FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                cameraControlRef?.startFocusAndMetering(action)
                            }
                        }
                    }
                }
        ) {
            if (galleryBitmap != null) {
                Image(
                    bitmap = galleryBitmap!!.asImageBitmap(),
                    contentDescription = "Selected photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (cameraPermissionGranted) {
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
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.accentPrimary.copy(alpha = 0.14f),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PhotoCamera, null, tint = colors.accentPrimary, modifier = Modifier.size(30.dp))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Allow Camera for Live Vision",
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Or tap Gallery below to scan any saved photo without camera.",
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                    ) {
                        Text("Allow Camera", color = Color.White, fontSize = 13.sp)
                    }
                }
            }

            // Soft corner lens framing reticle
            Canvas(modifier = Modifier.fillMaxSize().padding(18.dp)) {
                val strokeW = 2.4.dp.toPx()
                val arm = 22.dp.toPx()
                val w = size.width
                val h = size.height
                val reticleColor = Color.White.copy(alpha = 0.72f)
                val paths = listOf(
                    Path().apply { moveTo(0f, arm); lineTo(0f, 0f); lineTo(arm, 0f) },
                    Path().apply { moveTo(w - arm, 0f); lineTo(w, 0f); lineTo(w, arm) },
                    Path().apply { moveTo(0f, h - arm); lineTo(0f, h); lineTo(arm, h) },
                    Path().apply { moveTo(w - arm, h); lineTo(w, h); lineTo(w, h - arm) }
                )
                paths.forEach { p ->
                    drawPath(p, color = reticleColor, style = Stroke(width = strokeW, cap = StrokeCap.Round))
                }

                // Animated tap-to-focus pastel ring
                focusTapOffset?.let { tap ->
                    val adjusted = Offset((tap.x - 18.dp.toPx()).coerceIn(0f, w), (tap.y - 18.dp.toPx()).coerceIn(0f, h))
                    drawCircle(
                        color = colors.accentPrimary.copy(alpha = 0.9f),
                        radius = 24.dp.toPx(),
                        center = adjusted,
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.25f),
                        radius = 12.dp.toPx(),
                        center = adjusted
                    )
                }
            }

            // Gallery Back-to-Live chip
            if (galleryBitmap != null) {
                Surface(
                    shape = CircleShape,
                    color = glassSurfaceColor,
                    border = BorderStroke(1.dp, glassBorderColor),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(14.dp),
                    onClick = {
                        galleryBitmap = null
                        galleryBytes = null
                        settingsStore.visionDraftGalleryPath = ""
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.Close, null, tint = colors.accentPrimary, modifier = Modifier.size(14.dp))
                        Text("Back to Camera", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                }
            } else if (cameraPermissionGranted) {
                // Optical Zoom Pills overlay at bottom of camera view
                val maxZoom = cameraInfoRef?.zoomState?.value?.maxZoomRatio ?: 3.0f
                val zoomOptions = listOf(1.0f, 1.5f, 2.0f).filter { it <= maxZoom + 0.05f }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.42f),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        zoomOptions.forEach { target ->
                            val selected = kotlin.math.abs(zoomRatio - target) < 0.15f
                            Surface(
                                shape = CircleShape,
                                color = if (selected) colors.accentPrimary else Color.Transparent,
                                onClick = {
                                    zoomRatio = target
                                    runCatching { cameraControlRef?.setZoomRatio(target.coerceAtMost(maxZoom)) }
                                }
                            ) {
                                Text(
                                    text = "${target}x",
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Smart AI Lens Mode Floating Pills
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(AnuLensMode.values()) { mode ->
                val selected = selectedMode == mode
                Surface(
                    shape = CircleShape,
                    color = if (selected) colors.accentPrimary else glassSurfaceColor,
                    border = BorderStroke(1.dp, if (selected) colors.accentPrimary else glassBorderColor),
                    onClick = {
                        selectedMode = mode
                        settingsStore.visionDraftModeId = mode.id
                        if (galleryBytes != null && mode != AnuLensMode.LIVE) {
                            analyzeCurrentVisual()
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = mode.icon,
                            contentDescription = mode.label,
                            tint = if (selected) Color.White else colors.accentPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = mode.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else colors.textPrimary
                        )
                    }
                }
            }
        }

        // 4. Frosted Minimal Glass Insight Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = glassSurfaceColor,
            border = BorderStroke(1.dp, glassBorderColor),
            shadowElevation = if (colors.isDark) 0.dp else 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(selectedMode.icon, null, tint = colors.accentPrimary, modifier = Modifier.size(16.dp))
                        Text(
                            text = "${selectedMode.label} Insight",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isAnalyzing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentPrimary
                            )
                        } else if (lastObservationTime.isNotBlank()) {
                            Text(lastObservationTime, fontSize = 10.5.sp, color = colors.textSecondary)
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                val scrollState = rememberScrollState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp, max = 108.dp)
                        .verticalScroll(scrollState)
                ) {
                    Text(
                        text = if (liveText.isNotBlank()) liveText else selectedMode.placeholderTip,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = if (liveText.isNotBlank()) colors.textPrimary else colors.textSecondary
                    )
                }

                AnimatedVisibility(visible = liveText.isNotBlank(), enter = fadeIn(), exit = fadeOut()) {
                    Column {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!activeUrl.isNullOrBlank()) {
                                item {
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.accentPrimary.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.35f)),
                                        onClick = { onOpenBrowser(activeUrl) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.OpenInBrowser, null, tint = colors.accentPrimary, modifier = Modifier.size(14.dp))
                                            Text("Open in Browser", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.accentPrimary)
                                        }
                                    }
                                }
                            }

                            item {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.chipBackground,
                                    onClick = {
                                        if (isSpeaking) AnuSpeechHelper.stop()
                                        else AnuSpeechHelper.speak(context, liveText)
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSpeaking) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                                            contentDescription = null,
                                            tint = colors.accentPrimary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (isSpeaking) "Stop" else "Speak",
                                            fontSize = 11.sp,
                                            color = colors.textPrimary
                                        )
                                    }
                                }
                            }

                            item {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.chipBackground,
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(liveText))
                                        Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, null, tint = colors.accentPrimary, modifier = Modifier.size(14.dp))
                                        Text("Copy", fontSize = 11.sp, color = colors.textPrimary)
                                    }
                                }
                            }

                            item {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.chipBackground,
                                    onClick = {
                                        onSaveMemory("Vision note: ${liveText.take(280)}")
                                        Toast.makeText(context, "Saved to Memory", Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Rounded.BookmarkAdd, null, tint = colors.accentPrimary, modifier = Modifier.size(14.dp))
                                        Text("Save", fontSize = 11.sp, color = colors.textPrimary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Compact Custom Question Pill + Studio Capsule Action Dock
        Surface(
            shape = CircleShape,
            color = glassSurfaceColor,
            border = BorderStroke(1.dp, glassBorderColor),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (visionPrompt.isEmpty()) {
                        Text(
                            text = "Ask $assistantName about this view...",
                            fontSize = 13.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = visionPrompt,
                        onValueChange = {
                            visionPrompt = it
                            settingsStore.visionDraftPrompt = it
                        },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 13.sp, color = colors.textPrimary),
                        cursorBrush = SolidColor(colors.accentPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (visionPrompt.isNotBlank()) {
                                val q = visionPrompt.trim()
                                visionPrompt = ""
                                settingsStore.visionDraftPrompt = ""
                                if (state.isVisionActive && selectedMode == AnuLensMode.LIVE && galleryBitmap == null) {
                                    onSendVisionPrompt(q)
                                } else {
                                    analyzeCurrentVisual(q)
                                }
                            }
                        }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = colors.accentPrimary,
                    modifier = Modifier.size(34.dp),
                    onClick = {
                        val q = visionPrompt.trim()
                        if (q.isNotBlank()) {
                            visionPrompt = ""
                            settingsStore.visionDraftPrompt = ""
                            if (state.isVisionActive && selectedMode == AnuLensMode.LIVE && galleryBitmap == null) {
                                onSendVisionPrompt(q)
                            } else {
                                analyzeCurrentVisual(q)
                            }
                        } else {
                            analyzeCurrentVisual()
                        }
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ArrowUpward, "Ask", tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }

        // Bottom Capsule Dock: Gallery • Primary Action (Start/Stop Live or Scan) • Quick Capture
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = glassSurfaceColor,
                border = BorderStroke(1.dp, glassBorderColor),
                modifier = Modifier.size(50.dp),
                onClick = { galleryPicker.launch(arrayOf("image/*")) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PhotoLibrary, "Upload photo", tint = colors.accentPrimary, modifier = Modifier.size(21.dp))
                }
            }

            if (selectedMode == AnuLensMode.LIVE && galleryBitmap == null) {
                val liveOn = state.isVisionActive
                Button(
                    onClick = {
                        if (!liveOn) {
                            if (!cameraPermissionGranted) {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                return@Button
                            }
                            if (!micPermissionGranted) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                        onToggleVision()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (liveOn) Color(0xFFEF4444) else colors.accentPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Icon(
                        imageVector = if (liveOn) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (liveOn) "Stop Live" else "Start Live Vision",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = glassSurfaceColor,
                    border = BorderStroke(1.dp, glassBorderColor),
                    modifier = Modifier.size(50.dp),
                    onClick = {
                        if (!cameraPermissionGranted) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        else analyzeCurrentVisual()
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Camera, "Capture Snapshot", tint = colors.accentPrimary, modifier = Modifier.size(22.dp))
                    }
                }
            } else {
                Button(
                    onClick = {
                        if (galleryBitmap == null && !cameraPermissionGranted) {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            analyzeCurrentVisual()
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CenterFocusStrong,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (galleryBitmap != null) "Re-scan Photo (${selectedMode.label})" else "Capture & ${selectedMode.label}",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
