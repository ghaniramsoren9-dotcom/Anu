package com.anu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.anu.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.hypot

private enum class AnuDrawerRoute { HOME, CHAT, VISION, TASKS, SETTINGS, MEMORIES, DOCUMENTS, BROWSER, STUDY, CREATOR, MARKETS, TRANSLATOR, MACROS, CLIPBOARD, WA_REPORTS, CONTROL, RULES, PRIVACY, ABOUT, UPGRADE, NOTIFICATIONS, APP_UPDATE }

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun AnuMainScreen(viewModel: AnuViewModel, onOpenControlCenter: () -> Unit) {
    val state by viewModel.state.collectAsState()
    var currentTab by rememberSaveable { mutableStateOf(AnuNavTab.HOME) }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var extraRoute by rememberSaveable { mutableStateOf<AnuDrawerRoute?>(null) }
    val context = LocalContext.current
    val settingsStore = remember { AnuSettingsStore.getInstance(context) }
    val settingsVersion by settingsStore.stateVersion.collectAsState()
    val edgeGlowEnabled = remember(settingsVersion) { settingsStore.edgeGlowEnabled }
    val assistantName = settingsStore.rememberAssistantName()
    val orbLabel = settingsStore.rememberOrbLabel()
    val browserState by AnuBrowserBridge.state.collectAsState()
    val pendingCall by AnuCallConfirmBridge.pendingCall.collectAsState()
    val guardianAlert by AnuVoiceGuardianManager.guardianAlert.collectAsState()
    val tabSaveableHolder = rememberSaveableStateHolder()
    val colors = LocalAnuColors.current
    var micGranted by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> micGranted = granted; if (granted) viewModel.connect() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0
    val pendingNavAction by AnuNavigationBridge.pendingAction.collectAsState()
    var drawerGestureStartX by remember { mutableFloatStateOf(0f) }
    var drawerGestureStartY by remember { mutableFloatStateOf(0f) }
    var drawerGestureTracking by remember { mutableStateOf(false) }

    LaunchedEffect(pendingNavAction) {
        val action = pendingNavAction ?: return@LaunchedEffect
        AnuNavigationBridge.consume()
        drawerOpen = false
        when (action) {
            "voice" -> {
                currentTab = AnuNavTab.HOME
                extraRoute = null
                if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect()
            }
            "chat" -> { extraRoute = null; currentTab = AnuNavTab.CHAT }
            "vision" -> { extraRoute = null; currentTab = AnuNavTab.VISION }
            "tasks" -> { extraRoute = null; currentTab = AnuNavTab.TASKS }
            "home" -> { extraRoute = null; currentTab = AnuNavTab.HOME }
            "translator" -> extraRoute = AnuDrawerRoute.TRANSLATOR
            "macros" -> extraRoute = AnuDrawerRoute.MACROS
            "clipboard" -> extraRoute = AnuDrawerRoute.CLIPBOARD
            "whatsapp_report" -> extraRoute = AnuDrawerRoute.WA_REPORTS
            "app_update" -> extraRoute = AnuDrawerRoute.APP_UPDATE
            "study" -> extraRoute = AnuDrawerRoute.STUDY
        }
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2500L)
        AnuUpdateManager.checkForUpdates(context, force = false, notifySystem = true)
    }

    LaunchedEffect(guardianAlert?.id) {
        val alert = guardianAlert ?: return@LaunchedEffect
        Toast.makeText(context, alert.message, Toast.LENGTH_LONG).show()
    }

    BackHandler(enabled = drawerOpen) {
        drawerOpen = false
    }
    BackHandler(enabled = !drawerOpen && extraRoute != null && extraRoute != AnuDrawerRoute.BROWSER) {
        extraRoute = null
    }
    BackHandler(enabled = !drawerOpen && extraRoute == null && !browserState.isOpen && currentTab != AnuNavTab.HOME) {
        currentTab = AnuNavTab.HOME
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding()
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        drawerGestureStartX = event.x
                        drawerGestureStartY = event.y
                        drawerGestureTracking = true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (drawerGestureTracking && !drawerOpen) {
                            val dx = event.x - drawerGestureStartX
                            val dy = kotlin.math.abs(event.y - drawerGestureStartY)
                            if (dx >= 72f && dx >= dy * 1.25f) {
                                drawerOpen = true
                                drawerGestureTracking = false
                            }
                        }
                    }
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL -> drawerGestureTracking = false
                }
                false
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) {
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                            scaleIn(initialScale = 0.985f, animationSpec = tween(420, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(340, easing = FastOutSlowInEasing)) +
                            scaleOut(targetScale = 0.985f, animationSpec = tween(340, easing = FastOutSlowInEasing))
                    },
                    label = "AnuMainNavigation"
                ) { tab ->
                    tabSaveableHolder.SaveableStateProvider(tab.name) {
                        when (tab) {
                            AnuNavTab.HOME -> AnuHomeScreen(
                                state = state,
                                onOrbClick = { if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect() },
                                onSendPrompt = { text ->
                                    viewModel.sendSmartChat(text)
                                    currentTab = AnuNavTab.CHAT
                                },
                                onQuickAction = { action ->
                                    when (action) {
                                        "call" -> runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL)) }
                                        "message" -> currentTab = AnuNavTab.CHAT
                                        "reminder" -> currentTab = AnuNavTab.TASKS
                                    }
                                }
                            )
                            AnuNavTab.CHAT -> AnuChatScreen(
                                state = state,
                                onSendMessage = { text -> viewModel.sendSmartChat(text) },
                                onVoiceClick = {},
                                onClearChat = { viewModel.clearChatHistory() },
                                onRestoreChat = { messages -> viewModel.restoreChatHistory(messages) },
                                onSendAttachment = { name, mimeType, bytes, prompt -> viewModel.sendSilentAttachment(name, mimeType, bytes, prompt) },
                                onOpenDocuments = { extraRoute = AnuDrawerRoute.DOCUMENTS },
                                onToggleSpeakerMuted = { muted -> viewModel.setSpeakerMuted(muted) },
                                onSaveMemory = { fact -> viewModel.addMemory(fact) },
                                onRegenerate = { viewModel.regenerateLastResponse() },
                                onRegenerateMessage = { msgId -> viewModel.regenerateForUserMessage(msgId) },
                                onNewChat = { viewModel.startNewChatSession() },
                                onOpenArchivedSession = { sid, msgs -> viewModel.openArchivedSession(sid, msgs) },
                                onDeleteArchivedSession = { sid -> viewModel.deleteArchivedSession(sid) }
                            )
                            AnuNavTab.VISION -> AnuVisionTabScreen(
                                state = state,
                                onToggleVision = {
                                    val next = !state.isVisionActive
                                    viewModel.setVisionActive(next)
                                    if (next) viewModel.startVisionSession()
                                },
                                onSendVisionPrompt = { viewModel.sendText(it) },
                                onAnalyzeFrame = { bytes, prompt, callback -> viewModel.analyzeVisionFrame(bytes, prompt, callback) },
                                onSendLiveFrame = { b64 -> viewModel.sendVisionFrame(b64) },
                                onAnalyzeSilent = { bytes, prompt, speak, cb -> viewModel.analyzeVisionSilent(bytes, prompt, speak, cb) },
                                onSaveMemory = { fact -> viewModel.addMemory(fact) },
                                onOpenBrowser = { url -> AnuBrowserBridge.open(url) }
                            )
                            AnuNavTab.TASKS -> AnuTasksScreen(state.tasks, { viewModel.toggleTask(it) }, { viewModel.deleteTask(it) }, { title, time -> viewModel.addTask(title, time) })
                            AnuNavTab.SETTINGS -> AnuSettingsScreen(state, { viewModel.setLanguage(it) }, { viewModel.clearMemories() }, onOpenControlCenter)
                        }
                    }
                }
                if (currentTab == AnuNavTab.HOME && !drawerOpen) {
                    Surface(onClick = { drawerOpen = true }, modifier = Modifier.zIndex(30f).align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp), shape = RoundedCornerShape(16.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), shadowElevation = 4.dp) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.Menu, "Open Anu menu", tint = colors.textPrimary) }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(72.dp)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                var totalDrag = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDrag = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        if (dragAmount > 0f) {
                                            totalDrag += dragAmount
                                            change.consume()
                                        }
                                    },
                                    onDragEnd = { if (totalDrag > 72f) drawerOpen = true },
                                    onDragCancel = { totalDrag = 0f }
                                )
                            }
                    )
                }
            }
            if (!keyboardVisible) AnuBottomNavBar(currentTab) { tab -> currentTab = tab }
        }

        AnimatedVisibility(
            modifier = Modifier.zIndex(40f),
            visible = drawerOpen,
            enter = fadeIn(tween(360)) + slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(420, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(300)) + slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(340, easing = FastOutSlowInEasing))
        ) {
            AnuSideDrawer(currentTab, assistantName, orbLabel, { drawerOpen = false }) { route ->
                drawerOpen = false
                when (route) {
                    AnuDrawerRoute.HOME -> currentTab = AnuNavTab.HOME
                    AnuDrawerRoute.CHAT -> currentTab = AnuNavTab.CHAT
                    AnuDrawerRoute.VISION -> currentTab = AnuNavTab.VISION
                    AnuDrawerRoute.TASKS -> currentTab = AnuNavTab.TASKS
                    AnuDrawerRoute.SETTINGS -> currentTab = AnuNavTab.SETTINGS
                    AnuDrawerRoute.CONTROL -> extraRoute = AnuDrawerRoute.CONTROL
                    AnuDrawerRoute.BROWSER -> {
                        AnuBrowserBridge.open()
                        extraRoute = AnuDrawerRoute.BROWSER
                    }
                    else -> extraRoute = route
                }
            }
        }

        if (browserState.isOpen || extraRoute == AnuDrawerRoute.BROWSER) {
            Box(modifier = Modifier.fillMaxSize().zIndex(60f)) {
                AnuBuiltInBrowserDialog(
                    assistantName = assistantName,
                    onAskAboutPage = { question ->
                        AnuBrowserBridge.close()
                        if (extraRoute == AnuDrawerRoute.BROWSER) extraRoute = null
                        viewModel.sendSmartChat(question)
                        currentTab = AnuNavTab.CHAT
                    },
                    onClose = {
                        AnuBrowserBridge.close()
                        if (extraRoute == AnuDrawerRoute.BROWSER) extraRoute = null
                    }
                )
            }
        }

        if (pendingCall != null) {
            val req = pendingCall!!
            AlertDialog(
                onDismissRequest = { AnuCallConfirmBridge.clear() },
                icon = { Icon(Icons.Default.Call, null, tint = colors.accentPrimary) },
                title = { Text("Confirm Phone Call", fontWeight = FontWeight.Bold, color = colors.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "$assistantName verified this contact and is asking your permission before calling:",
                            fontSize = 13.sp,
                            color = colors.textSecondary
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.inputBackground,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(req.displayName, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                Text(req.phoneNumber, fontSize = 13.sp, color = colors.accentPrimary, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val outcome = AnuSessionManager.executeConfirmedCall(req.displayName, req.phoneNumber)
                            Toast.makeText(context, outcome, Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                    ) {
                        Text("Allow & Call", color = Color.White)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { AnuCallConfirmBridge.clear() }) {
                        Text("Cancel", color = colors.textSecondary)
                    }
                },
                containerColor = colors.cardBackground
            )
        }

        when (extraRoute) {
            AnuDrawerRoute.MEMORIES -> AnuMemoriesManagerDialog(
                assistantName = assistantName,
                memories = state.memories,
                onAddMemory = { fact -> viewModel.addMemory(fact) },
                onDeleteMemory = { fact -> viewModel.removeMemory(fact) },
                onClearAll = { viewModel.clearMemories() },
                onAskInChat = { prompt ->
                    extraRoute = null
                    currentTab = AnuNavTab.CHAT
                    viewModel.sendSmartChat(prompt)
                },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.DOCUMENTS -> AnuDocumentsDialog(
                viewModel = viewModel,
                onAskInChat = { docPrompt ->
                    extraRoute = null
                    currentTab = AnuNavTab.CHAT
                    viewModel.sendSmartChat(docPrompt)
                },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.STUDY -> AnuInteractiveStudyWhiteboardDialog(viewModel) { extraRoute = null }
            AnuDrawerRoute.CREATOR -> AnuCreatorStudioDialog(
                onSaveMemory = { fact -> viewModel.addMemory(fact) },
                onClose = { extraRoute = null },
                onOpenInChat = { draftPrompt ->
                    currentTab = AnuNavTab.CHAT
                    viewModel.sendSmartChat(draftPrompt)
                }
            )
            AnuDrawerRoute.MARKETS -> AnuMarketsHubDialog(
                assistantName = assistantName,
                store = settingsStore,
                onAskChat = { prompt ->
                    extraRoute = null
                    currentTab = AnuNavTab.CHAT
                    viewModel.sendSmartChat(prompt)
                },
                onOpenUrl = { url ->
                    extraRoute = null
                    AnuBrowserBridge.open(url)
                },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.TRANSLATOR -> AnuTranslatorDialog(
                store = settingsStore,
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.MACROS -> AnuMacrosHubDialog(
                store = settingsStore,
                onActivateMacro = { mode -> viewModel.activateModeMacro(mode) },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.CLIPBOARD -> AnuClipboardHubDialog(
                store = settingsStore,
                onAskChat = { prompt ->
                    extraRoute = null
                    currentTab = AnuNavTab.CHAT
                    viewModel.sendSmartChat(prompt)
                },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.WA_REPORTS -> AnuWhatsAppReportHubDialog(
                store = settingsStore,
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.RULES -> AnuRulesManagerDialog(
                assistantName = assistantName,
                store = settingsStore,
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.CONTROL -> AnuPcPhoneHubDialog(
                store = settingsStore,
                onOpenControlCenter = onOpenControlCenter,
                onOpenInBrowser = { url ->
                    AnuBrowserBridge.open(url)
                    extraRoute = AnuDrawerRoute.BROWSER
                },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.PRIVACY -> AnuPrivacyVaultDialog(
                assistantName = assistantName,
                memoriesCount = state.memories.size,
                chatsCount = state.chatMessages.size,
                store = settingsStore,
                onClearChat = { viewModel.clearChatHistory() },
                onClearMemories = { viewModel.clearMemories() },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.ABOUT -> AnuInfoDialog("About $assistantName", { extraRoute = null }) {
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                val aiReady = settingsStore.customGeminiKey.isNotBlank()
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("$assistantName — Personal AI Assistant", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Version v${BuildConfig.VERSION_NAME} • Build ${BuildConfig.CI_BUILD_NUMBER}", color = colors.accentPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                            Text("Package: ${context.packageName}", color = colors.textSecondary, fontSize = 11.5.sp)
                            Text("Updates: ${AnuUpdateManager.resolvedRepo(settingsStore)}", color = colors.textSecondary, fontSize = 11.5.sp)
                            Text(
                                "AI Engine: ${if (aiReady) "Gemini Live & Chat Connected" else "Add Gemini API Key in Settings"}",
                                color = if (aiReady) Color(0xFF10B981) else colors.textSecondary,
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("What $assistantName Includes", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text("• Live Voice & Smart Chat with Gemini voice replies and half-duplex Echo Guard mic gating.", color = colors.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                            Text("• Interactive Study / Whiteboard Teacher with step-by-step diagrams, laser pointer & voice doubts.", color = colors.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                            Text("• Live Camera Vision, silent Background Browser, Live Translator & Offline Task Reminders.", color = colors.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                            Text("• Phone & Accessibility controls, verified Call/SMS confirmation, Touch Guard & Voice Guardian.", color = colors.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                            Text("• On-device Room Vault for categorized chats, memories, documents & release-linked App Updates.", color = colors.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val summary = "$assistantName v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.CI_BUILD_NUMBER}) • ${context.packageName} • Repo: ${AnuUpdateManager.resolvedRepo(settingsStore)}"
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(summary))
                            Toast.makeText(context, "App info copied!", Toast.LENGTH_SHORT).show()
                        },
                        shape = CircleShape
                    ) {
                        Text("Copy Info", fontSize = 12.sp)
                    }
                    Button(
                        onClick = { extraRoute = AnuDrawerRoute.APP_UPDATE },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                    ) {
                        Text("Check App Update", fontSize = 12.sp, color = Color.White)
                    }
                }
            }
            AnuDrawerRoute.APP_UPDATE -> AnuAppUpdateDialog(
                store = settingsStore,
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.UPGRADE -> AnuUpgradeTierDialog(
                assistantName = assistantName,
                store = settingsStore,
                onOpenSettingsTab = { currentTab = AnuNavTab.SETTINGS },
                onClose = { extraRoute = null }
            )
            AnuDrawerRoute.NOTIFICATIONS -> AnuNotificationsHubDialog(
                store = settingsStore,
                onClose = { extraRoute = null }
            )
            else -> Unit
        }
        AnuLiveEdgeGlowOverlay(
            visible = edgeGlowEnabled && state.connectionState != ConnectionState.DISCONNECTED,
            accentPrimary = colors.accentPrimary,
            accentSecondary = colors.accentSecondary
        )
    }
}

@Composable
private fun AnuLiveEdgeGlowOverlay(
    visible: Boolean,
    accentPrimary: Color,
    accentSecondary: Color
) {
    if (!visible) return
    val transition = rememberInfiniteTransition(label = "edgeGlow")
    val pulse by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.68f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "edgeGlowAlpha"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        val outerStroke = 14.dp.toPx()
        val innerStroke = 4.dp.toPx()
        val radius = CornerRadius(24.dp.toPx(), 24.dp.toPx())
        val brush = Brush.sweepGradient(
            colors = listOf(
                accentPrimary.copy(alpha = pulse),
                accentSecondary.copy(alpha = pulse * 0.85f),
                accentPrimary.copy(alpha = pulse * 0.45f),
                accentSecondary.copy(alpha = pulse),
                accentPrimary.copy(alpha = pulse)
            ),
            center = Offset(size.width / 2f, size.height / 2f)
        )
        drawRoundRect(
            brush = brush,
            cornerRadius = radius,
            style = Stroke(width = outerStroke)
        )
        drawRoundRect(
            brush = brush,
            cornerRadius = radius,
            style = Stroke(width = innerStroke)
        )
    }
}

@Composable
private fun AnuSideDrawer(selectedTab: AnuNavTab, assistantName: String, orbLabel: String, onDismiss: () -> Unit, onRoute: (AnuDrawerRoute) -> Unit) {
    val colors = LocalAnuColors.current
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.34f)).clickable { onDismiss() })
        Surface(Modifier.fillMaxHeight().widthIn(max = 360.dp).fillMaxWidth(0.82f), color = colors.cardBackground, shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp), shadowElevation = 12.dp) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text(orbLabel, color = colors.accentPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp)) }
                item { Text("HOME", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.padding(horizontal = 12.dp)) }
                item { drawerEntry("Home", Icons.Default.Home, selectedTab == AnuNavTab.HOME, colors) { onRoute(AnuDrawerRoute.HOME) } }
                item { drawerEntry("Chat", Icons.Default.ChatBubbleOutline, selectedTab == AnuNavTab.CHAT, colors) { onRoute(AnuDrawerRoute.CHAT) } }
                item { drawerEntry("Vision Lens Studio", Icons.Rounded.CenterFocusStrong, selectedTab == AnuNavTab.VISION, colors) { onRoute(AnuDrawerRoute.VISION) } }
                item { drawerEntry("Tasks & Reminders", Icons.Rounded.CheckCircleOutline, selectedTab == AnuNavTab.TASKS, colors) { onRoute(AnuDrawerRoute.TASKS) } }
                item { drawerEntry("Memories", Icons.Default.Psychology, false, colors) { onRoute(AnuDrawerRoute.MEMORIES) } }
                item { Text("PRODUCTIVITY", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.padding(horizontal = 12.dp)) }
                item { drawerEntry("Browser", Icons.Default.Public, false, colors) { onRoute(AnuDrawerRoute.BROWSER) } }
                item { drawerEntry("Live Translator", Icons.Rounded.Translate, false, colors) { onRoute(AnuDrawerRoute.TRANSLATOR) } }
                item { drawerEntry("Markets", Icons.Default.ShowChart, false, colors) { onRoute(AnuDrawerRoute.MARKETS) } }
                item { drawerEntry("Documents", Icons.Default.Description, false, colors) { onRoute(AnuDrawerRoute.DOCUMENTS) } }
                item { drawerEntry("Study / Whiteboard", Icons.Default.Brush, false, colors) { onRoute(AnuDrawerRoute.STUDY) } }
                item { Text("SYSTEM", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.padding(horizontal = 12.dp)) }
                item { drawerEntry("Settings", Icons.Default.Settings, selectedTab == AnuNavTab.SETTINGS, colors) { onRoute(AnuDrawerRoute.SETTINGS) } }
                item { drawerEntry("$assistantName Rules", Icons.Default.VerifiedUser, false, colors) { onRoute(AnuDrawerRoute.RULES) } }
                item { drawerEntry("PC ↔ Phone", Icons.Default.SwapHoriz, false, colors) { onRoute(AnuDrawerRoute.CONTROL) } }
                item { Text("OTHER", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.padding(horizontal = 12.dp)) }
                item { drawerEntry("App Update", Icons.Rounded.SystemUpdate, false, colors) { onRoute(AnuDrawerRoute.APP_UPDATE) } }
                item { drawerEntry("Privacy Policy", Icons.Default.Lock, false, colors) { onRoute(AnuDrawerRoute.PRIVACY) } }
                item { drawerEntry("About", Icons.Default.Info, false, colors) { onRoute(AnuDrawerRoute.ABOUT) } }
                item { drawerEntry("Engine & Pro Tools", Icons.Default.Star, false, colors) { onRoute(AnuDrawerRoute.UPGRADE) } }
                item { drawerEntry("Notifications", Icons.Default.NotificationsNone, false, colors) { onRoute(AnuDrawerRoute.NOTIFICATIONS) } }
                item {
                    Text(
                        text = "$assistantName v${BuildConfig.VERSION_NAME} • Build ${BuildConfig.CI_BUILD_NUMBER}",
                        color = colors.textSecondary,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun drawerEntry(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, colors: com.anu.ui.theme.AnuCustomColors, onClick: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth().height(64.dp).clickable(onClick = onClick), shape = RoundedCornerShape(28.dp), color = if (selected) colors.chipBackground else colors.background, border = BorderStroke(1.dp, colors.cardBorder)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (selected) colors.accentPrimary else colors.textSecondary)
            Spacer(Modifier.width(16.dp))
            Text(label, color = if (selected) colors.accentPrimary else colors.textPrimary, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@Composable
private fun AnuInfoDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalAnuColors.current
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(28.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder)) {
            Column(Modifier.padding(22.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary); IconButton(onClose) { Icon(Icons.Default.Close, "Close", tint = colors.textSecondary) } }
                content()
                OutlinedButton(onClose, Modifier.fillMaxWidth()) { Text("Close") }
            }
        }
    }
}

internal object AnuDocumentContextStore {
    private const val PREFS = "anu_document_context"
    private const val NAME_KEY = "name"
    private const val CONTENT_KEY = "content"
    private const val MAX_CHARS = 240_000

    fun save(context: Context, name: String, content: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(NAME_KEY, name.take(500))
            .putString(CONTENT_KEY, content.take(MAX_CHARS))
            .apply()
    }

    fun readContext(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = prefs.getString(NAME_KEY, "")?.trim().orEmpty()
        val content = prefs.getString(CONTENT_KEY, "")?.trim().orEmpty()
        if (content.isBlank()) return ""
        return "Document name: " + name.ifBlank { "Uploaded document" } + "\nDocument text:\n" + content
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

@Composable
private fun AnuDocumentsDialog(
    viewModel: AnuViewModel,
    onAskInChat: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val assistantName = remember { AnuSettingsStore.getInstance(context) }.rememberAssistantName()
    val colors = LocalAnuColors.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var documents by remember { mutableStateOf(AnuDocumentStore.list(context)) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            status = "Saving document…"
            val result = withContext(Dispatchers.IO) { AnuDocumentStore.persist(context, uri) }
            if (result.isFailure) {
                status = result.exceptionOrNull()?.message ?: "Could not save document."
                busy = false
                return@launch
            }
            val record = result.getOrThrow()
            status = "Reading document…"
            val textResult = withContext(Dispatchers.IO) { AnuDocumentReader.read(context, uri) }
            if (textResult.isFailure) {
                status = textResult.exceptionOrNull()?.message ?: "Could not read document."
                documents = AnuDocumentStore.list(context)
                busy = false
                return@launch
            }
            val text = textResult.getOrThrow()
            val parts = text.chunked(14000).take(16)
            val content = parts.mapIndexed { index, part ->
                "\n\n===== DOCUMENT PART " + (index + 1) + " OF " + parts.size + " =====\n" + part
            }.joinToString("")
            AnuDocumentContextStore.save(context, record.name, content)
            viewModel.onDocumentContextUpdated()
            documents = AnuDocumentStore.list(context)
            status = "Document saved. Ask $assistantName about it in Chat."
            busy = false
        }
    }

    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.cardBorder)
        ) {
            Column(
                Modifier.padding(22.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Documents", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    IconButton(onClick = onClose, enabled = !busy) {
                        Icon(Icons.Default.Close, "Close", tint = colors.textSecondary)
                    }
                }
                Text(
                    "Upload up to 250 MB. $assistantName saves the original file in Documents/Anu and extracts readable content for Chat.",
                    color = colors.textSecondary
                )
                if (status.isNotBlank()) Text(status, color = colors.textSecondary)
                if (documents.isEmpty()) {
                    Text("No documents saved yet.", color = colors.textSecondary)
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        documents.forEach { doc ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.cardBackground,
                                border = BorderStroke(1.dp, colors.cardBorder)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.InsertDriveFile, null, tint = colors.accentPrimary, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            doc.name,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            doc.mimeType + " • " + (doc.size / 1024L).coerceAtLeast(1L) + " KB",
                                            color = colors.textSecondary,
                                            fontSize = 10.sp
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                val docUri = Uri.fromFile(java.io.File(doc.path))
                                                val textResult = withContext(Dispatchers.IO) { AnuDocumentReader.read(context, docUri) }
                                                textResult.onSuccess { text ->
                                                    val parts = text.chunked(14000).take(16)
                                                    val content = parts.mapIndexed { i, p -> "\n\n===== DOCUMENT PART ${i + 1} =====\n$p" }.joinToString("")
                                                    AnuDocumentContextStore.save(context, doc.name, content)
                                                    viewModel.onDocumentContextUpdated()
                                                    onAskInChat("Summarize and help me understand the document: ${doc.name}")
                                                }.onFailure {
                                                    onAskInChat("Help me analyze document: ${doc.name}")
                                                }
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text("Ask", fontSize = 11.5.sp, color = colors.accentPrimary)
                                    }
                                    IconButton(
                                        onClick = {
                                            AnuDocumentStore.delete(context, doc)
                                            documents = AnuDocumentStore.list(context)
                                            Toast.makeText(context, "Deleted ${doc.name}", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.UploadFile, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy) "Saving…" else "Choose document")
                }
                OutlinedButton(onClick = onClose, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Close")
                }
            }
        }
    }
}

@Suppress("unused")
private fun anuKeepGestureRecognizerRef(m: Modifier): Modifier = m.then(AnuAdvancedGestureRecognizer.modifier(Unit) {})

private object AnuDocumentReader {
    private const val MAX_TEXT = 8L * 1024L * 1024L

    fun read(context: Context, uri: Uri): Result<String> = AnuAttachmentProcessor.read(context, uri).mapCatching { payload ->
        when {
            !payload.text.isNullOrBlank() -> payload.text.take(MAX_TEXT.toInt())
            payload.bytes != null -> buildString {
                appendLine("Attachment saved: ${payload.name} (${payload.mimeType}, ${(payload.bytes.size / 1024).coerceAtLeast(1)} KB).")
                append("It can also be analyzed directly by attaching it in Chat.")
            }
            else -> "File saved: ${payload.name} (${payload.mimeType})."
        }
    }
}
