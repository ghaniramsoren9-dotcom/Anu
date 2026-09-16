package com.ghaniram.zoya

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import android.graphics.Bitmap
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Canvas as AndroidCanvas
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ghaniram.zoya.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.ZipInputStream
import kotlin.math.max

private enum class AnuDrawerRoute { HOME, CHAT, VISION, TASKS, SETTINGS, MEMORIES, DOCUMENTS, STUDY, MARKETS, CONTROL, RULES, PRIVACY, ABOUT, UPGRADE, NOTIFICATIONS }

@Composable
fun AnuMainScreen(
    viewModel: ZoyaViewModel,
    onOpenControlCenter: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    var currentTab by rememberSaveable { mutableStateOf(AnuNavTab.HOME) }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var extraRoute by rememberSaveable { mutableStateOf<AnuDrawerRoute?>(null) }
    val context = LocalContext.current

    var micPermissionGranted by remember {
        mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micPermissionGranted = it
        if (it) viewModel.connect()
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val isKeyboardVisible = WindowInsets.ime.getBottom(density) > 0

    Box(Modifier.fillMaxSize().background(LocalAnuColors.current.background)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                AnimatedContent(targetState = currentTab, label = "AnuMainNavigation") { tab ->
                    when (tab) {
                        AnuNavTab.HOME -> AnuHomeScreen(
                            state = state,
                            onOrbClick = {
                                if (!micPermissionGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect()
                            },
                            onSendPrompt = { prompt -> viewModel.sendText(prompt); currentTab = AnuNavTab.CHAT },
                            onQuickAction = { action ->
                                when (action) {
                                    "call" -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL)) }
                                    "message" -> currentTab = AnuNavTab.CHAT
                                    "reminder" -> currentTab = AnuNavTab.TASKS
                                    "control" -> onOpenControlCenter()
                                }
                            }
                        )
                        AnuNavTab.CHAT -> AnuChatScreen(
                            state = state,
                            onSendMessage = { text -> viewModel.sendText(text) },
                            onVoiceClick = {
                                if (!micPermissionGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect()
                            },
                            onClearChat = { viewModel.clearChatHistory() }
                        )
                        AnuNavTab.VISION -> AnuVisionTabScreen(
                            state = state,
                            onToggleVision = { val next = !state.isVisionActive; viewModel.setVisionActive(next); if (next) viewModel.startVisionSession() },
                            onSendVisionPrompt = { prompt -> viewModel.sendText(prompt) },
                            onAnalyzeFrame = { bytes, prompt, callback -> viewModel.analyzeVisionFrame(bytes, prompt, callback) }
                        )
                        AnuNavTab.TASKS -> AnuTasksScreen(
                            tasks = state.tasks,
                            onToggleTask = { viewModel.toggleTask(it) },
                            onDeleteTask = { viewModel.deleteTask(it) },
                            onAddTask = { title, time -> viewModel.addTask(title, time) }
                        )
                        AnuNavTab.SETTINGS -> AnuSettingsScreen(
                            state = state,
                            onSelectLanguage = { viewModel.setLanguage(it) },
                            onClearMemory = { viewModel.clearMemories() },
                            onOpenControlCenter = onOpenControlCenter
                        )
                    }
                }
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = LocalAnuColors.current.cardBackground.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, LocalAnuColors.current.cardBorder),
                    shadowElevation = 4.dp,
                    onClick = { drawerOpen = true }
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Menu, contentDescription = "Open Anu menu", tint = LocalAnuColors.current.textPrimary)
                    }
                }
                if (currentTab == AnuNavTab.CHAT && !drawerOpen) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 12.dp).size(50.dp),
                        shape = RoundedCornerShape(17.dp),
                        color = LocalAnuColors.current.cardBackground,
                        border = BorderStroke(1.dp, LocalAnuColors.current.cardBorder),
                        shadowElevation = 5.dp,
                        onClick = { extraRoute = AnuDrawerRoute.DOCUMENTS }
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.AttachFile, contentDescription = "Upload document", tint = LocalAnuColors.current.accentPrimary)
                        }
                    }
                }
            }
            if (!isKeyboardVisible) AnuBottomNavBar(selectedTab = currentTab, onTabSelected = { currentTab = it })
        }

        if (drawerOpen) {
            AnuSideDrawer(
                selectedTab = currentTab,
                onDismiss = { drawerOpen = false },
                onRoute = { route ->
                    drawerOpen = false
                    when (route) {
                        AnuDrawerRoute.HOME -> currentTab = AnuNavTab.HOME
                        AnuDrawerRoute.CHAT -> currentTab = AnuNavTab.CHAT
                        AnuDrawerRoute.VISION -> currentTab = AnuNavTab.VISION
                        AnuDrawerRoute.TASKS -> currentTab = AnuNavTab.TASKS
                        AnuDrawerRoute.SETTINGS -> currentTab = AnuNavTab.SETTINGS
                        AnuDrawerRoute.CONTROL -> onOpenControlCenter()
                        else -> extraRoute = route
                    }
                }
            )
        }

        when (extraRoute) {
            AnuDrawerRoute.MEMORIES -> AnuFeatureDialog("Memories", onClose = { extraRoute = null }) {
                Text("Anu keeps relevant conversation context on this device. You can manage or clear it from Settings.", color = LocalAnuColors.current.textSecondary)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.clearMemories(); extraRoute = null }) { Text("Clear memories") }
            }
            AnuDrawerRoute.DOCUMENTS -> AnuDocumentsDialog(viewModel, onClose = { extraRoute = null })
            AnuDrawerRoute.STUDY -> AnuStudyWhiteboardDialog(viewModel, onClose = { extraRoute = null })
            AnuDrawerRoute.MARKETS -> AnuFeatureDialog("Markets", onClose = { extraRoute = null }) {
                Text("Markets is ready as an Anu workspace. Ask Anu in Chat for market research, comparisons, watchlists or explanations using your configured data sources.", color = LocalAnuColors.current.textSecondary)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { extraRoute = null; currentTab = AnuNavTab.CHAT; viewModel.sendText("Open my markets workspace and help me with market research.") }) { Text("Ask Anu") }
            }
            AnuDrawerRoute.RULES -> AnuFeatureDialog("Anu Rules", onClose = { extraRoute = null }) {
                Text("Anu follows your configured language, safety and assistant behavior settings. Device actions remain subject to Android permissions.", color = LocalAnuColors.current.textSecondary)
            }
            AnuDrawerRoute.PRIVACY -> AnuFeatureDialog("Privacy Policy", onClose = { extraRoute = null }) {
                Text("Documents selected for analysis are read locally by Anu and only the extracted content needed for the requested analysis is sent to Gemini using your configured API key.", color = LocalAnuColors.current.textSecondary)
            }
            AnuDrawerRoute.ABOUT -> AnuFeatureDialog("About Anu", onClose = { extraRoute = null }) {
                Text("Anu — your personal AI assistant.", color = LocalAnuColors.current.textPrimary)
                Text("This build uses Anu's existing theme, voice, vision and device-control systems.", color = LocalAnuColors.current.textSecondary)
            }
            AnuDrawerRoute.UPGRADE -> AnuFeatureDialog("Upgrade", onClose = { extraRoute = null }) {
                Text("Upgrade options are shown here without changing the existing assistant configuration.", color = LocalAnuColors.current.textSecondary)
            }
            AnuDrawerRoute.NOTIFICATIONS -> AnuFeatureDialog("Notifications", onClose = { extraRoute = null }) {
                Text("Anu notification access is managed by Android Settings. Use Android notification-access settings when required.", color = LocalAnuColors.current.textSecondary)
            }
            else -> Unit
        }
    }
}

@Composable
private fun AnuSideDrawer(selectedTab: AnuNavTab, onDismiss: () -> Unit, onRoute: (AnuDrawerRoute) -> Unit) {
    val colors = LocalAnuColors.current
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.34f)).clickable { onDismiss() })
        Surface(
            modifier = Modifier.fillMaxHeight().widthIn(max = 360.dp).fillMaxWidth(0.82f),
            color = colors.cardBackground,
            shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
            tonalElevation = 4.dp,
            shadowElevation = 12.dp
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 24.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                drawerHeader("HOME")
                drawerItem("Home", Icons.Default.Home, selectedTab == AnuNavTab.HOME) { onRoute(AnuDrawerRoute.HOME) }
                drawerItem("Anu Home", Icons.Default.Home, selectedTab == AnuNavTab.HOME) { onRoute(AnuDrawerRoute.HOME) }
                drawerItem("Memories", Icons.Default.Psychology, false) { onRoute(AnuDrawerRoute.MEMORIES) }
                drawerItem("Chat", Icons.Default.ChatBubbleOutline, selectedTab == AnuNavTab.CHAT) { onRoute(AnuDrawerRoute.CHAT) }
                drawerHeader("PRODUCTIVITY")
                drawerItem("Markets", Icons.Default.ShowChart, false) { onRoute(AnuDrawerRoute.MARKETS) }
                drawerItem("Documents", Icons.Default.Description, false) { onRoute(AnuDrawerRoute.DOCUMENTS) }
                drawerItem("Study / Whiteboard", Icons.Default.Brush, false) { onRoute(AnuDrawerRoute.STUDY) }
                drawerHeader("SYSTEM")
                drawerItem("Settings", Icons.Default.Settings, selectedTab == AnuNavTab.SETTINGS) { onRoute(AnuDrawerRoute.SETTINGS) }
                drawerItem("Anu Rules", Icons.Default.VerifiedUser, false) { onRoute(AnuDrawerRoute.RULES) }
                drawerItem("PC ↔ Phone", Icons.Default.SwapHoriz, false) { onRoute(AnuDrawerRoute.CONTROL) }
                drawerHeader("OTHER")
                drawerItem("Privacy Policy", Icons.Default.Lock, false) { onRoute(AnuDrawerRoute.PRIVACY) }
                drawerItem("About", Icons.Default.Info, false) { onRoute(AnuDrawerRoute.ABOUT) }
                drawerItem("Upgrade", Icons.Default.Star, false) { onRoute(AnuDrawerRoute.UPGRADE) }
                drawerItem("Notifications", Icons.Default.NotificationsNone, false) { onRoute(AnuDrawerRoute.NOTIFICATIONS) }
                item { Text("Anu", color = colors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.drawerHeader(title: String) {
    item { Text(title, color = LocalAnuColors.current.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
}

private fun androidx.compose.foundation.lazy.LazyListScope.drawerItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit) {
    item {
        Surface(
            modifier = Modifier.fillMaxWidth().height(64.dp).clickable(onClick = onClick),
            shape = RoundedCornerShape(28.dp),
            color = if (selected) LocalAnuColors.current.chipBackground else LocalAnuColors.current.background,
            border = BorderStroke(1.dp, LocalAnuColors.current.cardBorder)
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = if (selected) LocalAnuColors.current.accentPrimary else LocalAnuColors.current.textSecondary)
                Spacer(Modifier.width(16.dp))
                Text(label, color = if (selected) LocalAnuColors.current.accentPrimary else LocalAnuColors.current.textPrimary, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun AnuFeatureDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalAnuColors.current
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(28.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), tonalElevation = 6.dp) {
            Column(Modifier.padding(22.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, modifier = Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textSecondary) }
                }
                content()
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Close") }
            }
        }
    }
}

@Composable
private fun AnuDocumentsDialog(viewModel: ZoyaViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LocalAnuColors.current
    var busy by remember { mutableStateOf(false) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            selectedName = displayName(context, uri)
            progress = "Reading document…"
            val result = withContext(Dispatchers.IO) { AnuDocumentReader.read(context, uri) }
            if (result.isFailure) {
                progress = result.exceptionOrNull()?.message ?: "Could not read the document."
                busy = false
                return@launch
            }
            val text = result.getOrThrow()
            progress = "Sending document to Anu…"
            val name = selectedName.orEmpty()
            val chunks = text.chunked(18000).take(24)
            if (chunks.isEmpty()) {
                viewModel.sendText("I selected the document '$name', but it contains no readable text. Please explain what document formats you can analyze and what I should do next.")
            } else {
                viewModel.sendText("I uploaded a document named '$name'. Analyze it for me. This is part 1 of ${chunks.size}. Extract the important facts, structure, numbers and actionable points. Do not assume missing content.\n\nDOCUMENT CONTENT:\n${chunks.first()}")
                for (i in 1 until chunks.size) {
                    viewModel.sendText("Continue analyzing the uploaded document '$name'. This is part ${i + 1} of ${chunks.size}. Keep the previous parts in context and focus only on evidence from the document.\n\nDOCUMENT CONTENT:\n${chunks[i]}")
                }
                viewModel.sendText("Now synthesize the full uploaded document '$name' from all parts you received. Give one clear final answer with summary, key findings, important details and any uncertainties.")
            }
            progress = "Analysis sent to Anu Chat."
            busy = false
        }
    }
    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Surface(shape = RoundedCornerShape(28.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder)) {
            Column(Modifier.padding(22.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Documents", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    IconButton(onClick = onClose, enabled = !busy) { Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textSecondary) }
                }
                Text("Upload up to 250 MB. Anu extracts readable content and sends it to Chat for analysis.", color = colors.textSecondary)
                if (selectedName != null) Text(selectedName!!, fontWeight = FontWeight.SemiBold, color = colors.accentPrimary)
                if (progress.isNotBlank()) Text(progress, color = colors.textSecondary)
                Button(onClick = { picker.launch(arrayOf("text/*", "application/pdf", "application/json", "application/xml", "application/zip", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.UploadFile, contentDescription = null); Spacer(Modifier.width(8.dp)); Text(if (busy) "Analyzing…" else "Choose document")
                }
                OutlinedButton(onClick = onClose, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Close") }
            }
        }
    }
}

@Composable
private fun AnuStudyWhiteboardDialog(viewModel: ZoyaViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val scope = rememberCoroutineScope()
    val paths = remember { mutableStateListOf<List<Offset>>() }
    var activePath by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var prompt by remember { mutableStateOf("") }
    var analyzing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var boardWidth by remember { mutableIntStateOf(1) }
    var boardHeight by remember { mutableIntStateOf(1) }

    Dialog(onDismissRequest = { if (!analyzing) onClose() }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize().padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Study / Whiteboard", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Draw a problem, diagram, formula or notes and ask Anu to explain it.", color = colors.textSecondary, fontSize = 13.sp)
                    }
                    IconButton(onClick = onClose, enabled = !analyzing) { Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textSecondary) }
                }
                Spacer(Modifier.height(10.dp))
                Surface(Modifier.weight(1f).fillMaxWidth().onSizeChanged { boardWidth = max(1, it.width); boardHeight = max(1, it.height) }, shape = RoundedCornerShape(22.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder)) {
                    Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { start -> activePath = listOf(start) },
                            onDrag = { change, _ -> change.consume(); activePath = activePath + change.position },
                            onDragEnd = { if (activePath.size > 1) paths.add(activePath); activePath = emptyList() },
                            onDragCancel = { activePath = emptyList() }
                        )
                    }) {
                        fun drawPoints(points: List<Offset>) {
                            if (points.size < 2) return
                            val path = Path().apply { moveTo(points.first().x, points.first().y); points.drop(1).forEach { lineTo(it.x, it.y) } }
                            drawPath(path, color = colors.accentPrimary, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f, cap = StrokeCap.Round))
                        }
                        paths.forEach(::drawPoints); drawPoints(activePath)
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Ask Anu: explain this, solve it, convert it to notes…") }, maxLines = 3)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { paths.clear(); activePath = emptyList(); result = "" }, modifier = Modifier.weight(1f)) { Text("Clear") }
                    Button(onClick = {
                        if (paths.isEmpty()) {
                            Toast.makeText(context, "Draw something on the whiteboard first.", Toast.LENGTH_SHORT).show(); return@Button
                        }
                        analyzing = true
                        val bitmap = createWhiteboardBitmap(paths, boardWidth, boardHeight)
                        val bytes = java.io.ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out); out.toByteArray() }
                        val instruction = prompt.ifBlank { "Analyze this study whiteboard carefully. Identify the problem, diagram, formulas or notes, solve or explain them step by step, and point out anything ambiguous. Respond as a helpful teacher." }
                        val key = AnuSettingsStore.getInstance(context).customGeminiKey.trim()
                        GeminiVisionClient(key).analyze(bytes, instruction, object : GeminiVisionClient.Callback {
                            override fun onSuccess(text: String) {
                                scope.launch {
                                    result = text
                                    analyzing = false
                                    viewModel.sendText("[STUDY / WHITEBOARD ANALYSIS]\n$text\n\nNow respond to the student naturally, explain the result step by step, and include the final answer or next study action.")
                                }
                            }
                            override fun onError(message: String) { scope.launch { result = message; analyzing = false } }
                        })
                    }, modifier = Modifier.weight(1f), enabled = !analyzing) { Text(if (analyzing) "Analyzing…" else "Ask Anu") }
                }
                if (result.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(Modifier.fillMaxWidth().heightIn(max = 180.dp), shape = RoundedCornerShape(16.dp), color = colors.chipBackground) {
                        Text(result, Modifier.padding(12.dp).verticalScroll(rememberScrollState()), color = colors.textPrimary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

private fun createWhiteboardBitmap(paths: List<List<Offset>>, width: Int, height: Int): Bitmap {
    val w = max(1, width); val h = max(1, height)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)
    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(108, 56, 255)
        style = AndroidPaint.Style.STROKE
        strokeWidth = 6f
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }
    paths.forEach { points ->
        if (points.size < 2) return@forEach
        val path = AndroidPath().apply { moveTo(points.first().x, points.first().y); points.drop(1).forEach { lineTo(it.x, it.y) } }
        canvas.drawPath(path, paint)
    }
    return bitmap
}

private fun displayName(context: Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else uri.lastPathSegment.orEmpty()
    } ?: uri.lastPathSegment.orEmpty()
}.getOrDefault("document")

private object AnuDocumentReader {
    private const val MAX_BYTES = 250L * 1024L * 1024L
    private const val MAX_TEXT = 8L * 1024L * 1024L

    fun read(context: Context, uri: Uri): Result<String> = runCatching {
        val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        if (size > MAX_BYTES) error("This file is larger than 250 MB. Please choose a smaller document.")
        val name = displayName(context, uri).lowercase()
        when {
            name.endsWith(".pdf") -> readPdf(context, uri)
            name.endsWith(".docx") || name.endsWith(".pptx") || name.endsWith(".xlsx") -> readOfficeZip(context, uri)
            else -> readText(context, uri)
        }.take(MAX_TEXT.toInt())
    }

    private fun readText(context: Context, uri: Uri): String = buildString {
        context.contentResolver.openInputStream(uri)?.use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).forEachLine { line -> if (length < MAX_TEXT) appendLine(line) }
        } ?: error("Could not open this document.")
    }

    private fun readOfficeZip(context: Context, uri: Uri): String = buildString {
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null && length < MAX_TEXT) {
                    val name = entry.name.lowercase()
                    if (!entry.isDirectory && (name.endsWith(".xml") || name.endsWith(".rels"))) {
                        val raw = zip.readBytes().toString(Charsets.UTF_8)
                        val cleaned = raw.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
                        if (cleaned.isNotBlank()) appendLine(cleaned)
                    }
                    zip.closeEntry(); entry = zip.nextEntry
                }
            }
        } ?: error("Could not open this document.")
    }

    private fun readPdf(context: Context, uri: Uri): String {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
        context.contentResolver.openInputStream(uri)?.use { input ->
            val document = com.tom_roush.pdfbox.pdmodel.PDDocument.load(input)
            document.use { return com.tom_roush.pdfbox.text.PDFTextStripper().getText(it) }
        }
        error("Could not open this PDF.")
    }
}
