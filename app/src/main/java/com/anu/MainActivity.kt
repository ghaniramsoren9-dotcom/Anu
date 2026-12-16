package com.anu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.anu.ui.theme.*
import com.anu.ui.TimePickerWithPresetsDialog
import java.text.SimpleDateFormat
import java.util.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private val viewModel: AnuViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        super.onCreate(savedInstanceState)
        dispatchAnuLaunchAction(intent)
        setContent {
            AnuTheme {
                AnuMainScreen(
                    viewModel = viewModel,
                    onOpenControlCenter = {
                        startActivity(Intent(this, AnuControlCenterActivity::class.java))
                    }
                )
            }
        }

        // Restore the floating 2D Anu overlay after an app update/restart when
        // the user has it enabled and overlay permission is already granted.
        window.decorView.post {
            runCatching {
                val store = AnuSettingsStore.getInstance(this)
                if (store.floatingOrbEnabled &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))
                ) {
                    AnuOverlayService.start(this)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AnuSessionManager.restoreIfNeeded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchAnuLaunchAction(intent)
    }

    private fun dispatchAnuLaunchAction(launchIntent: Intent?) {
        val action = launchIntent?.getStringExtra("anu_action")?.trim().orEmpty()
        if (action.isNotBlank()) {
            AnuNavigationBridge.dispatch(action)
        }
    }
}

enum class AnuNavTab(val label: String, val iconSelected: ImageVector, val iconUnselected: ImageVector) {
    HOME("Home", Icons.Rounded.Home, Icons.Rounded.Home),
    CHAT("Chat", Icons.Rounded.Sms, Icons.Rounded.Sms),
    VISION("Vision", Icons.Rounded.Visibility, Icons.Rounded.Visibility),
    TASKS("Tasks", Icons.Rounded.CheckCircle, Icons.Rounded.CheckCircle),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Rounded.Settings)
}

@Composable
fun AnuMainScreenContent(
    viewModel: AnuViewModel,
    onOpenControlCenter: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    var currentTab by rememberSaveable { mutableStateOf(AnuNavTab.HOME) }
    val context = LocalContext.current

    var micPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        micPermissionGranted = it
        if (it) viewModel.connect()
    }

    val density = LocalDensity.current
    val isKeyboardVisible = WindowInsets.ime.getBottom(density) > 0

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalAnuColors.current.background)
            .imePadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .statusBarsPadding()
            ) {
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                scaleIn(initialScale = 0.985f, animationSpec = tween(420, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(340, easing = FastOutSlowInEasing)) +
                                scaleOut(targetScale = 0.985f, animationSpec = tween(340, easing = FastOutSlowInEasing))
                    },
                    label = "TabNavAnimation"
                ) { tab ->
                    when (tab) {
                        AnuNavTab.HOME -> AnuHomeScreen(
                            state = state,
                            onOrbClick = {
                                if (!micPermissionGranted) {
                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    if (state.connectionState == ConnectionState.DISCONNECTED) {
                                        viewModel.connect()
                                    } else {
                                        viewModel.disconnect()
                                    }
                                }
                            },
                            onSendPrompt = { prompt ->
                                viewModel.sendSmartChat(prompt)
                                currentTab = AnuNavTab.CHAT
                            },
                            onQuickAction = { action ->
                                when (action) {
                                    "call" -> {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_DIAL).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                                        }.onFailure {
                                            viewModel.sendSmartChat("Open Phone Dialer")
                                            currentTab = AnuNavTab.CHAT
                                        }
                                    }
                                    "message" -> {
                                        currentTab = AnuNavTab.CHAT
                                    }
                                    "reminder" -> {
                                        currentTab = AnuNavTab.TASKS
                                    }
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
                            onToggleSpeakerMuted = { muted -> viewModel.setSpeakerMuted(muted) }
                        )
                        AnuNavTab.VISION -> AnuVisionTabScreen(
                            state = state,
                            onToggleVision = {
                                val next = !state.isVisionActive
                                viewModel.setVisionActive(next)
                                if (next) viewModel.startVisionSession()
                            },
                            onSendVisionPrompt = { prompt ->
                                viewModel.sendText(prompt)
                            },
                            onAnalyzeFrame = { bytes, prompt, callback ->
                                viewModel.analyzeVisionFrame(bytes, prompt, callback)
                            },
                            onSendLiveFrame = { b64 -> viewModel.sendVisionFrame(b64) },
                            onAnalyzeSilent = { bytes, prompt, speak, cb ->
                                viewModel.analyzeVisionSilent(bytes, prompt, speak, cb)
                            },
                            onSaveMemory = { fact -> viewModel.addMemory(fact) },
                            onOpenBrowser = { url -> AnuBrowserBridge.open(url) }
                        )
                        AnuNavTab.TASKS -> AnuTasksScreen(
                            tasks = state.tasks,
                            onToggleTask = { id -> viewModel.toggleTask(id) },
                            onDeleteTask = { id -> viewModel.deleteTask(id) },
                            onAddTask = { title, time -> viewModel.addTask(title, time) }
                        )
                        AnuNavTab.SETTINGS -> AnuSettingsScreen(
                            state = state,
                            onSelectLanguage = { lang -> viewModel.setLanguage(lang) },
                            onClearMemory = { viewModel.clearMemories() },
                            onOpenControlCenter = onOpenControlCenter
                        )
                    }
                }
            }

            // Bottom Navigation Bar matching the design exactly
            if (!isKeyboardVisible) {
                AnuBottomNavBar(
                    selectedTab = currentTab,
                    onTabSelected = { currentTab = it }
                )
            }
        }
    }
}

private fun anuTimeGreeting(hour: Int): String = when (hour) {
    in 5..11 -> "Good Morning"
    in 12..16 -> "Good Afternoon"
    in 17..20 -> "Good Evening"
    else -> "Good Night"
}


// -------------------------------------------------------------
// 1. HOME SCREEN
// -------------------------------------------------------------

@Composable
fun AnuHomeScreen(
    state: AnuUiState,
    onOrbClick: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onQuickAction: (String) -> Unit
) {
    val isConnected = state.connectionState != ConnectionState.DISCONNECTED
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val glassSurface = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
    val glassBorder = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
    val settingsStore = remember { AnuSettingsStore.getInstance(context) }
    var searchInput by remember { mutableStateOf(settingsStore.homeDraftText) }
    val userName = settingsStore.rememberUserName()
    val assistantName = settingsStore.rememberAssistantName()
    val orbLabel = settingsStore.rememberOrbLabel()
    val storeVersion by settingsStore.stateVersion.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    var showMoodDialog by remember { mutableStateOf(false) }
    var isWeatherLoading by remember { mutableStateOf(false) }

    val weatherTemp = remember(storeVersion) { settingsStore.cachedWeatherTemp.ifBlank { "—" } }
    val weatherDesc = remember(storeVersion) { settingsStore.cachedWeatherDesc.ifBlank { "Tap to refresh" } }
    val moodTitle = remember(storeVersion) { settingsStore.userMoodTitle.ifBlank { "Happy" } }
    val moodSubtitle = remember(storeVersion) { settingsStore.userMoodSubtitle.ifBlank { "Upbeat" } }

    var currentHour by remember { mutableIntStateOf(Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).get(Calendar.HOUR_OF_DAY)) }
    var istTodayDay by remember { mutableStateOf("") }
    var istTodaySub by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val istZone = TimeZone.getTimeZone("Asia/Kolkata")
        val dayFmt = SimpleDateFormat("d", Locale.ENGLISH).apply { timeZone = istZone }
        val subFmt = SimpleDateFormat("EEE, MMM", Locale.ENGLISH).apply { timeZone = istZone }
        while (true) {
            val now = Calendar.getInstance(istZone)
            currentHour = now.get(Calendar.HOUR_OF_DAY)
            istTodayDay = dayFmt.format(now.time)
            istTodaySub = subFmt.format(now.time)
            delay(30_000L)
        }
    }

    LaunchedEffect(Unit) {
        val staleMs = System.currentTimeMillis() - settingsStore.cachedWeatherUpdatedAtMs
        if (settingsStore.cachedWeatherTemp.isBlank() || settingsStore.cachedWeatherTemp == "—" || staleMs > 15 * 60_000L) {
            isWeatherLoading = true
            fetchHomeWeather(context, settingsStore)
            isWeatherLoading = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header: Greeting & Subtitle
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 58.dp, top = 8.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = if (userName.isNotBlank()) "${anuTimeGreeting(currentHour)}, $userName 👋" else "${anuTimeGreeting(currentHour)} 👋",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    letterSpacing = (-0.3).sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "I'm $assistantName. What can I help you with?",
                    fontSize = 13.5.sp,
                    color = colors.textSecondary,
                    fontWeight = FontWeight.Normal
                )
            }
        }

        // Center Glowing Assistant Orb
        item {
            Spacer(Modifier.height(10.dp))
            AnuCenterAssistantOrb(
                connectionState = state.connectionState,
                inputLevel = state.inputLevel,
                outputLevel = state.outputLevel,
                assistantLabel = orbLabel,
                onClick = onOrbClick
            )
            Spacer(Modifier.height(8.dp))
            // Status: Green dot + Status text
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (isConnected) {
                                when (state.connectionState) {
                                    ConnectionState.LISTENING -> AnuPrimary
                                    ConnectionState.SPEAKING -> AnuSecondary
                                    ConnectionState.CONNECTING -> Color(0xFFF59E0B)
                                    else -> AnuStatusGreen
                                }
                            } else AnuStatusGreen
                        )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when (state.connectionState) {
                        ConnectionState.LISTENING -> "Listening to you..."
                        ConnectionState.SPEAKING -> "$assistantName is speaking (Mic muted)..."
                        ConnectionState.CONNECTING -> "Connecting..."
                        ConnectionState.IDLE -> "Ready to help"
                        ConnectionState.DISCONNECTED -> "Ready to help"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary
                )
            }
            Spacer(Modifier.height(6.dp))
        }

        // Search / Input Pill: "Ask Anu anything..."
        item {
            Surface(
                shape = CircleShape,
                color = glassSurface,
                border = BorderStroke(1.dp, glassBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .shadow(
                        elevation = if (colors.isDark) 0.dp else 3.dp,
                        shape = CircleShape,
                        ambientColor = colors.accentPrimary.copy(alpha = 0.08f),
                        spotColor = colors.accentPrimary.copy(alpha = 0.12f)
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 18.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchInput.isEmpty()) {
                            Text(
                                text = "Ask $assistantName anything...",
                                fontSize = 13.5.sp,
                                color = colors.textSecondary
                            )
                        }
                        BasicTextField(
                            value = searchInput,
                            onValueChange = {
                                searchInput = it
                                settingsStore.homeDraftText = it
                            },
                            textStyle = TextStyle(
                                fontSize = 13.5.sp,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium
                            ),
                            singleLine = true,
                            cursorBrush = SolidColor(colors.accentPrimary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (searchInput.isNotBlank()) {
                                    onSendPrompt(searchInput)
                                    searchInput = ""
                                    settingsStore.homeDraftText = ""
                                }
                            }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(Modifier.width(8.dp))

                    // Circular Purple Send Button (dedicated Send, no Mic on Home input)
                    val isActionSend = searchInput.isNotBlank()
                    val buttonInteractionSource = remember { MutableInteractionSource() }
                    val buttonPressed by buttonInteractionSource.collectIsPressedAsState()
                    val buttonScale by animateFloatAsState(
                        targetValue = if (buttonPressed) 0.90f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "sendScale"
                    )

                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .scale(buttonScale)
                            .clip(CircleShape)
                            .background(if (isActionSend) AnuPrimary else AnuPrimary.copy(alpha = 0.55f))
                            .clickable(
                                interactionSource = buttonInteractionSource,
                                indication = rememberRipple(color = Color.White),
                                onClick = {
                                    if (isActionSend) {
                                        onSendPrompt(searchInput)
                                        searchInput = ""
                                        settingsStore.homeDraftText = ""
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Send,
                            contentDescription = "Send",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Quick Actions Pill Strip (Call, Message, Reminder) + Weather / Today / Mood Cards
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val quickPills = remember {
                    listOf(
                        Triple(Icons.Rounded.Call, "Call", "call"),
                        Triple(Icons.Rounded.Sms, "Message", "message"),
                        Triple(Icons.Rounded.Notifications, "Reminder", "reminder")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    quickPills.forEach { (icon, title, actionKey) ->
                        HomeQuickActionPill(
                            icon = icon,
                            title = title,
                            modifier = Modifier.weight(1f),
                            onClick = { onQuickAction(actionKey) }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HomeDashboardInfoCard(
                        headerIcon = Icons.Rounded.Cloud,
                        headerLabel = "Weather",
                        mainValue = if (isWeatherLoading && weatherTemp == "—") "..." else weatherTemp,
                        subLabel = if (isWeatherLoading) "Updating..." else weatherDesc,
                        iconTint = colors.textSecondary,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = {
                            if (!isWeatherLoading) {
                                coroutineScope.launch {
                                    isWeatherLoading = true
                                    fetchHomeWeather(context, settingsStore)
                                    isWeatherLoading = false
                                }
                            }
                        }
                    )

                    HomeDashboardInfoCard(
                        headerIcon = Icons.Rounded.Event,
                        headerLabel = "Today",
                        mainValue = istTodayDay.ifBlank { "--" },
                        subLabel = istTodaySub.ifBlank { "---" },
                        iconTint = colors.textSecondary,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { onQuickAction("reminder") }
                    )

                    HomeDashboardInfoCard(
                        headerIcon = Icons.Rounded.Favorite,
                        headerLabel = "Mood",
                        mainValue = moodTitle,
                        subLabel = moodSubtitle,
                        iconTint = colors.accentPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { showMoodDialog = true }
                    )
                }
            }
        }
    }

    if (showMoodDialog) {
        AnuMoodPickerDialog(
            currentTitle = moodTitle,
            onDismiss = { showMoodDialog = false },
            onSelectMood = { title, subtitle ->
                settingsStore.userMoodTitle = title
                settingsStore.userMoodSubtitle = subtitle
                showMoodDialog = false
            }
        )
    }
}

@Composable
fun AnuCenterAssistantOrb(
    connectionState: ConnectionState,
    inputLevel: Float,
    outputLevel: Float,
    assistantLabel: String = "ANU",
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { AnuSettingsStore.getInstance(context) }
    val version by store.stateVersion.collectAsState()
    val orbStyle = remember(version) { store.orbStyle }
    val orbColorName = remember(version) { store.orbColorName }
    val useOrbOnHome = remember(version) { store.useOrbOnHome }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "pressOrb"
    )

    val audioBoost = (inputLevel + outputLevel).coerceIn(0f, 1f) * 0.25f

    Box(
        modifier = Modifier
            .size(240.dp)
            .scale(pressScale)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        AnuStyledOrbVisual(
            orbStyle = orbStyle,
            orbColorName = orbColorName,
            assistantLabel = assistantLabel,
            audioBoost = audioBoost,
            outerSize = 240.dp,
            coreSize = 136.dp,
            useMinimalFallback = !useOrbOnHome
        )
    }
}

@Composable
fun HomeQuickActionPill(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = LocalAnuColors.current
    val glassSurface = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
    val glassBorder = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "quickPillScale"
    )

    Surface(
        shape = CircleShape,
        color = glassSurface,
        border = BorderStroke(1.dp, glassBorder),
        modifier = modifier
            .scale(scale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = rememberRipple(color = colors.accentPrimary.copy(alpha = 0.2f)),
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = colors.accentPrimary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun HomeDashboardInfoCard(
    headerIcon: ImageVector,
    headerLabel: String,
    mainValue: String,
    subLabel: String,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = LocalAnuColors.current
    val glassSurface = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
    val glassBorder = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "infoCardScale"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = glassSurface,
        border = BorderStroke(1.dp, glassBorder),
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = rememberRipple(color = colors.accentPrimary.copy(alpha = 0.2f)),
                onClick = onClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = headerIcon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = headerLabel,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(10.dp))
            Column {
                Text(
                    text = mainValue,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subLabel,
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AnuMoodPickerDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onSelectMood: (String, String) -> Unit
) {
    val colors = LocalAnuColors.current
    val moodOptions = remember {
        listOf(
            "Happy" to "Upbeat",
            "Calm" to "Focused",
            "Energetic" to "Driven",
            "Relaxed" to "Peaceful",
            "Creative" to "Inspired",
            "Tired" to "Low battery"
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.cardBackground,
        title = {
            Text(
                text = "How are you feeling?",
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                moodOptions.forEach { (title, subtitle) ->
                    val isSelected = currentTitle.equals(title, ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) colors.accentPrimary else colors.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectMood(title, subtitle) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) colors.accentPrimary else colors.textPrimary
                                )
                                Text(
                                    text = subtitle,
                                    fontSize = 11.5.sp,
                                    color = colors.textSecondary
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.accentPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = colors.accentPrimary)
            }
        }
    )
}

private suspend fun fetchHomeWeather(
    context: android.content.Context,
    store: AnuSettingsStore
) = withContext(Dispatchers.IO) {
    try {
        var lat = 20.2961
        var lon = 85.8245
        val hasLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (hasLocation) {
            val lm = context.getSystemService(android.content.Context.LOCATION_SERVICE)
                as? android.location.LocationManager
            if (lm != null) {
                val bestLoc = listOf("gps", "network", "passive")
                    .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
                    .maxByOrNull { it.time }
                if (bestLoc != null) {
                    lat = bestLoc.latitude
                    lon = bestLoc.longitude
                }
            }
        }

        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code"
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val req = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", "AnuAssistant/1.0")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.isSuccessful && body.isNotBlank()) {
                val root = JSONObject(body)
                val current = root.optJSONObject("current")
                if (current != null && !current.isNull("temperature_2m")) {
                    val tempC = current.optDouble("temperature_2m", Double.NaN)
                    val code = current.optInt("weather_code", -1)
                    if (!tempC.isNaN()) {
                        store.cachedWeatherTemp = "${tempC.roundToInt()}°C"
                        store.cachedWeatherDesc = wmoWeatherDescription(code)
                        store.cachedWeatherUpdatedAtMs = System.currentTimeMillis()
                    }
                }
            }
        }
    } catch (_: Throwable) {
    }
}

private fun wmoWeatherDescription(code: Int): String = when (code) {
    0 -> "Clear sky"
    1, 2, 3 -> "Partly cloudy"
    45, 48 -> "Foggy"
    51, 53, 55, 56, 57 -> "Drizzle"
    61, 63, 65, 66, 67 -> "Rain"
    71, 73, 75, 77 -> "Snow"
    80, 81, 82 -> "Showers"
    85, 86 -> "Snow showers"
    95, 96, 99 -> "Stormy"
    else -> "Updated"
}

data class AnuChatAttachment(val uri: Uri, val name: String, val mimeType: String)

private fun anuAttachmentName(context: android.content.Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else uri.lastPathSegment.orEmpty()
    } ?: uri.lastPathSegment.orEmpty()
}.getOrDefault("attachment")

private fun anuSendAttachments(
    context: android.content.Context,
    attachments: List<AnuChatAttachment>,
    prompt: String,
    onSendMessage: (String) -> Unit,
    onSendAttachment: ((String, String, ByteArray, String) -> Unit)? = null
) {
    val key = AnuSettingsStore.getInstance(context).customGeminiKey.trim()
    val names = attachments.joinToString(", ") { it.name }
    val promptText = prompt.trim()
    attachments.forEach { attachment ->
        AnuDocumentStore.persist(context, attachment.uri).onFailure { error ->
            android.widget.Toast.makeText(
                context,
                "Could not save " + attachment.name + ": " + (error.message ?: "unknown error"),
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
        AnuAttachmentProcessor.read(context, attachment.uri).onSuccess { payload ->
            when {
                !payload.text.isNullOrBlank() -> {
                    val content = payload.text.chunked(14000).take(16).mapIndexed { i, part ->
                        "\n\n===== " + payload.name + " PART " + (i + 1) + " =====\n" + part
                    }.joinToString("")
                    AnuDocumentContextStore.save(context, payload.name, content)
                    AnuSessionManager.onDocumentContextUpdated()
                    onSendMessage(
                        "[Attached document: " + names + "]\n" +
                            if (promptText.isBlank()) "Read " + payload.name + " and summarize the important points."
                            else promptText
                    )
                }
                payload.bytes != null && onSendAttachment != null -> {
                    onSendAttachment(payload.name, payload.mimeType, payload.bytes, promptText)
                }
                payload.bytes != null -> GeminiVisionClient(key).analyze(
                    payload.bytes,
                    payload.mimeType,
                    if (promptText.isBlank()) "Analyze this attachment (" + payload.name + ") and explain the important content." else promptText,
                    object : GeminiVisionClient.Callback {
                        override fun onSuccess(text: String) {
                            onSendMessage("[Attachment: " + payload.name + "]\n" + text)
                        }
                        override fun onError(message: String) {
                            onSendMessage("[Attachment: " + payload.name + "]\nCould not analyze: " + message)
                        }
                    }
                )
                else -> onSendMessage(
                    "[Attachment: " + payload.name + "] Uploaded and saved (" + payload.mimeType + ")."
                )
            }
        }.onFailure { error ->
            onSendMessage("[Attachment: " + attachment.name + "] Could not open: " + (error.message ?: "unknown error"))
        }
    }
}

// -------------------------------------------------------------
// 2. CHAT WITH ANU SCREEN
// -------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnuChatScreen(
    state: AnuUiState,
    onSendMessage: (String) -> Unit,
    onVoiceClick: () -> Unit = {},
    onClearChat: () -> Unit,
    onRestoreChat: (List<ChatMessage>) -> Unit = {},
    onSendAttachment: ((String, String, ByteArray, String) -> Unit)? = null,
    onOpenDocuments: (() -> Unit)? = null,
    onToggleSpeakerMuted: ((Boolean) -> Unit)? = null,
    onSaveMemory: (String) -> Unit = { AnuSessionManager.addMemory(it) },
    onRegenerate: () -> Unit = { AnuSessionManager.regenerateLastResponse() },
    onRegenerateMessage: (String) -> Unit = { msgId -> AnuSessionManager.regenerateForUserMessage(msgId) },
    onNewChat: () -> Unit = { AnuSessionManager.startNewChatSession() },
    onOpenArchivedSession: (String, List<ChatMessage>) -> Unit = { sid, msgs -> AnuSessionManager.openArchivedSession(sid, msgs) },
    onDeleteArchivedSession: (String) -> Unit = { sid -> AnuSessionManager.deleteArchivedSession(sid) }
) {
    var showMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var chatSearchQuery by remember { mutableStateOf("") }
    var isDictating by remember { mutableStateOf(false) }
    var showChatHistoryDialog by remember { mutableStateOf(false) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showUploadOptionsSheet by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val dictateMicLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) android.widget.Toast.makeText(context, "Microphone permission required for dictation", android.widget.Toast.LENGTH_SHORT).show()
    }
    val colors = LocalAnuColors.current
    val glassSurface = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
    val glassBorder = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
    val settingsStore = remember { AnuSettingsStore.getInstance(context) }
    var messageText by remember { mutableStateOf(settingsStore.chatDraftText) }
    var selectedAttachments by remember {
        mutableStateOf(
            settingsStore.getChatDraftAttachmentTuples().mapNotNull { (u, n, m) ->
                runCatching {
                    val parsed = Uri.parse(u)
                    if (parsed.scheme == "file" && parsed.path?.let { java.io.File(it).exists() } != true) null
                    else AnuChatAttachment(parsed, n, m)
                }.getOrNull()
            }
        )
    }
    fun syncAttachmentDraft(list: List<AnuChatAttachment>) {
        settingsStore.saveChatDraftAttachmentTuples(
            list.map { Triple(it.uri.toString(), it.name, it.mimeType) }
        )
    }
    val settingsVersion by settingsStore.stateVersion.collectAsState()
    val voiceReplyEnabled = remember(settingsVersion) { settingsStore.chatVoiceReplyEnabled }
    val isSpeakingNow by AnuSpeechHelper.isSpeaking.collectAsState()
    val assistantName = settingsStore.rememberAssistantName()
    val listState = rememberLazyListState()
    fun appendPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val draftDir = java.io.File(context.filesDir, "chat_draft_files").apply { mkdirs() }
        val existing = selectedAttachments.map { it.name }.toSet()
        val added = uris.mapNotNull { pickedUri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val dispName = anuAttachmentName(context, pickedUri)
            val mime = context.contentResolver.getType(pickedUri) ?: "application/octet-stream"
            val finalUri = runCatching {
                val safeName = dispName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "attachment_${System.currentTimeMillis()}" }
                val target = java.io.File(draftDir, "${System.currentTimeMillis()}_$safeName")
                context.contentResolver.openInputStream(pickedUri)?.use { inp ->
                    target.outputStream().use { out -> inp.copyTo(out) }
                }
                if (target.exists() && target.length() > 0L) Uri.fromFile(target) else pickedUri
            }.getOrDefault(pickedUri)
            if (dispName !in existing || finalUri.toString() !in selectedAttachments.map { it.uri.toString() }) {
                AnuChatAttachment(finalUri, dispName, mime)
            } else null
        }
        val updated = selectedAttachments + added
        selectedAttachments = updated
        syncAttachmentDraft(updated)
    }

    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        appendPickedUris(uris)
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { uris ->
        appendPickedUris(uris)
    }
    val cameraAttachLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            val draftDir = java.io.File(context.filesDir, "chat_draft_files").apply { mkdirs() }
            val file = java.io.File(draftDir, "camera_${System.currentTimeMillis()}.jpg")
            runCatching {
                file.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 92, out) }
                val att = AnuChatAttachment(Uri.fromFile(file), file.name, "image/jpeg")
                val updated = selectedAttachments + att
                selectedAttachments = updated
                syncAttachmentDraft(updated)
            }
        }
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            val json = JSONObject().apply {
                put("schemaVersion", 1)
                put("app", "Anu")
                put("createdAt", System.currentTimeMillis())
                put("messages", JSONArray().apply { state.chatMessages.forEach { m -> put(JSONObject().apply { put("id", m.id); put("role", m.role.name); put("text", m.text); put("timestampMillis", m.timestampMillis) }) } })
            }
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toString(2).toByteArray(Charsets.UTF_8)) }
        }.onFailure { android.widget.Toast.makeText(context, "Could not create backup: ${it.message}", android.widget.Toast.LENGTH_SHORT).show() }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("Could not open backup")
            val array = JSONObject(raw).optJSONArray("messages") ?: error("Invalid Anu backup JSON")
            val restored = buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val role = runCatching { ChatRole.valueOf(o.optString("role")) }.getOrNull() ?: continue
                    val text = o.optString("text").trim()
                    if (text.isNotBlank()) add(ChatMessage(o.optString("id").ifBlank { UUID.randomUUID().toString() }, role, text, o.optLong("timestampMillis", System.currentTimeMillis())))
                }
            }
            if (restored.isEmpty()) error("Backup contains no messages")
            onRestoreChat(restored)
        }.onFailure { android.widget.Toast.makeText(context, "Could not restore backup: ${it.message}", android.widget.Toast.LENGTH_SHORT).show() }
    }

    val displayMessages = remember(state.chatMessages, chatSearchQuery, showSearchBar) {
        if (!showSearchBar || chatSearchQuery.isBlank()) state.chatMessages
        else state.chatMessages.filter { it.text.contains(chatSearchQuery.trim(), ignoreCase = true) }
    }
    val density = LocalDensity.current
    val isKeyboardVisible = WindowInsets.ime.getBottom(density) > 0
    LaunchedEffect(isKeyboardVisible) {
        if (isKeyboardVisible && displayMessages.isNotEmpty()) {
            listState.animateScrollToItem(displayMessages.lastIndex)
        }
    }

    LaunchedEffect(displayMessages.size, state.isAnuResponding) {
        if (displayMessages.isNotEmpty() || state.isAnuResponding) {
            val target = if (state.isAnuResponding) displayMessages.size else (displayMessages.size - 1).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    val timeFormatter = remember {
        java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isLiveConnected = state.connectionState != ConnectionState.DISCONNECTED
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isLiveConnected) AnuStatusGreen else AnuPrimary)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$assistantName Assistant Chat",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        isLiveConnected && !voiceReplyEnabled -> "Live Voice connected (Speaker muted)"
                        isLiveConnected -> "Live Voice active • Talk or type seamlessly"
                        voiceReplyEnabled -> "Voice replies ON • Private local memory & documents"
                        else -> "Speaker muted • Private local memory & documents"
                    },
                    fontSize = 11.5.sp,
                    color = if (isLiveConnected) AnuStatusGreen else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        showSearchBar = !showSearchBar
                        if (!showSearchBar) chatSearchQuery = ""
                    }
                ) {
                    Icon(
                        imageVector = if (showSearchBar) Icons.Rounded.SearchOff else Icons.Rounded.Search,
                        contentDescription = "Search chat",
                        tint = if (showSearchBar) colors.accentPrimary else colors.textSecondary
                    )
                }

                IconButton(
                    onClick = {
                        val nextMuted = voiceReplyEnabled
                        if (onToggleSpeakerMuted != null) {
                            onToggleSpeakerMuted(nextMuted)
                        } else {
                            settingsStore.chatVoiceReplyEnabled = !nextMuted
                            if (nextMuted) AnuSpeechHelper.stop()
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (voiceReplyEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        contentDescription = if (voiceReplyEnabled) "Mute speaker" else "Unmute speaker",
                        tint = if (voiceReplyEnabled) {
                            if (isSpeakingNow || isLiveConnected) AnuStatusGreen else colors.accentPrimary
                        } else {
                            colors.textSecondary
                        }
                    )
                }

                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Filled.MoreVert, "More", tint = colors.textPrimary)
                    }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    modifier = Modifier.background(colors.cardBackground)
                ) {
                    DropdownMenuItem(
                        text = { Text("New Chat (+)", color = colors.textPrimary, fontWeight = FontWeight.Medium) },
                        onClick = { showMenu = false; onNewChat() },
                        leadingIcon = { Icon(Icons.Rounded.AddComment, null, tint = colors.accentPrimary) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Chat History (ଚାଟ୍ ଇତିହାସ)",
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        onClick = {
                            showMenu = false
                            showChatHistoryDialog = true
                        },
                        leadingIcon = { Icon(Icons.Outlined.History, null, tint = colors.accentPrimary) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Export / Share Chat",
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        onClick = {
                            showMenu = false
                            val safeFilePrefix = assistantName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "Anu" }
                            if (displayMessages.isNotEmpty()) backupPicker.launch("${safeFilePrefix}_Chat_Backup.json")
                        },
                        leadingIcon = { Icon(Icons.Outlined.Share, null, tint = colors.textPrimary) }
                    )
                    DropdownMenuItem(
                        text = { Text("Restore Chat (.json)", color = colors.textPrimary, fontWeight = FontWeight.Medium) },
                        onClick = { showMenu = false; restorePicker.launch(arrayOf("application/json", "text/json", "text/plain")) },
                        leadingIcon = { Icon(Icons.Outlined.Restore, null, tint = colors.accentPrimary) }
                    )
                    if (onOpenDocuments != null) {
                        DropdownMenuItem(
                            text = { Text("Saved Documents", color = colors.textPrimary, fontWeight = FontWeight.Medium) },
                            onClick = { showMenu = false; onOpenDocuments() },
                            leadingIcon = { Icon(Icons.Outlined.Description, null, tint = colors.accentPrimary) }
                        )
                    }
                    HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.5f))
                    DropdownMenuItem(
                        text = { Text("Clear Chat History", color = Color(0xFFDC2626), fontWeight = FontWeight.Medium) },
                        onClick = {
                            showMenu = false
                            showClearConfirmDialog = true
                        },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = Color(0xFFDC2626)) }
                    )
                }
                }
            }
        }

        // Collapsible In-Chat Search

        AnimatedVisibility(visible = showSearchBar) {
            Surface(
                shape = CircleShape,
                color = glassSurface,
                border = BorderStroke(1.dp, glassBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, null, tint = colors.accentPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (chatSearchQuery.isEmpty()) Text("Search in conversation...", fontSize = 12.5.sp, color = colors.textSecondary)
                        BasicTextField(
                            value = chatSearchQuery,
                            onValueChange = { chatSearchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 12.5.sp, color = colors.textPrimary),
                            cursorBrush = SolidColor(colors.accentPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (chatSearchQuery.isNotEmpty()) {
                        Icon(
                            Icons.Rounded.Close,
                            "Clear",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp).clickable { chatSearchQuery = "" }
                        )
                    }
                }
            }
        }

        // Chat Message List or Empty Placeholder
        if (displayMessages.isEmpty() && !state.isAnuResponding) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.accentPrimary.copy(alpha = 0.14f),
                        modifier = Modifier.size(68.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.Psychology,
                                contentDescription = null,
                                tint = colors.accentPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Talk with $assistantName",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = colors.textPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Messages and memory are stored locally. Your conversation with $assistantName is completely private.",
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = glassSurface,
                            border = BorderStroke(1.dp, glassBorder),
                            modifier = Modifier.clickable { onSendMessage("Hello $assistantName! କେମିତି ଅଛୁ?") }
                        ) {
                            Text("👋 Say Hello", fontSize = 12.sp, color = colors.accentPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                        Surface(
                            shape = CircleShape,
                            color = glassSurface,
                            border = BorderStroke(1.dp, glassBorder),
                            modifier = Modifier.clickable { onSendMessage("Remember my notes") }
                        ) {
                            Text("🧠 Remember", fontSize = 12.sp, color = colors.accentPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) {
                items(displayMessages, key = { it.id }) { msg ->
                    val isUser = msg.role == ChatRole.USER
                    val cleanText = msg.text.removePrefix("You:").removePrefix("You :").trim()
                    val timeString = remember(msg.timestampMillis) {
                        timeFormatter.format(java.util.Date(msg.timestampMillis))
                    }

                    if (isUser) {
                        // User message: right-aligned with "You" badge and distinct primary styling
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = Modifier.widthIn(max = 280.dp)
                            ) {
                                Text(
                                    text = "You",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accentPrimary,
                                    modifier = Modifier.padding(end = 6.dp, bottom = 3.dp)
                                )
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 20.dp,
                                        topEnd = 20.dp,
                                        bottomStart = 20.dp,
                                        bottomEnd = 6.dp
                                    ),
                                    color = colors.accentPrimary,
                                    modifier = Modifier.shadow(
                                        elevation = if (colors.isDark) 0.dp else 2.dp,
                                        shape = RoundedCornerShape(20.dp),
                                        ambientColor = colors.accentPrimary.copy(alpha = 0.14f),
                                        spotColor = colors.accentPrimary.copy(alpha = 0.22f)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        SelectionContainer {
                                            Text(
                                                text = cleanText,
                                                fontSize = 14.sp,
                                                color = Color.White,
                                                lineHeight = 20.sp
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Row(
                                            modifier = Modifier.align(Alignment.End),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = timeString,
                                                fontSize = 10.sp,
                                                color = Color.White.copy(alpha = 0.75f)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "✓✓",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White.copy(alpha = 0.9f)
                                            )
                                        }
                                    }
                                }
                                AnuMessageActionStrip(
                                    text = cleanText,
                                    isSpeakingNow = isSpeakingNow,
                                    showRegenerate = !state.isAnuResponding,
                                    onSpeakToggle = {
                                        if (isSpeakingNow) AnuSpeechHelper.stop()
                                        else AnuSpeechHelper.speak(context, cleanText, forceSpeak = true)
                                    },
                                    onPinMemory = { onSaveMemory(cleanText.take(300)) },
                                    onRegenerate = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onRegenerateMessage(msg.id)
                                    }
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            // User avatar
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(colors.chipBackground)
                                    .border(1.dp, glassBorder, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Person,
                                    contentDescription = "User",
                                    tint = colors.accentPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        // Anu message: left-aligned with "Anu ✨" badge and distinct surface card styling
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            // Anu avatar
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(colors.accentPrimary, colors.accentSecondary)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = "$assistantName AI",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(
                                horizontalAlignment = Alignment.Start,
                                modifier = Modifier.widthIn(max = 285.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 6.dp, bottom = 3.dp)
                                ) {
                                    Text(
                                        text = assistantName,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "AI",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = colors.accentPrimary,
                                        modifier = Modifier
                                            .background(colors.chipBackground, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 20.dp,
                                        topEnd = 20.dp,
                                        bottomStart = 6.dp,
                                        bottomEnd = 20.dp
                                    ),
                                    color = glassSurface,
                                    border = BorderStroke(1.dp, glassBorder),
                                    modifier = Modifier.shadow(
                                        elevation = if (colors.isDark) 0.dp else 1.5.dp,
                                        shape = RoundedCornerShape(20.dp),
                                        ambientColor = Color(0x10000000),
                                        spotColor = Color(0x15000000)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        AnuFormattedMessageContent(
                                            rawText = cleanText,
                                            textColor = colors.textPrimary
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = timeString,
                                            fontSize = 10.sp,
                                            color = colors.textSecondary,
                                            modifier = Modifier.align(Alignment.End)
                                        )
                                    }
                                }
                                AnuMessageActionStrip(
                                    text = cleanText,
                                    isSpeakingNow = isSpeakingNow,
                                    showRegenerate = false,
                                    onSpeakToggle = {
                                        if (isSpeakingNow) AnuSpeechHelper.stop()
                                        else AnuSpeechHelper.speak(context, cleanText, forceSpeak = true)
                                    },
                                    onPinMemory = { onSaveMemory(cleanText.take(300)) },
                                    onRegenerate = {}
                                )
                            }
                        }
                    }
                }

                if (state.isAnuResponding) {
                    item(key = "anu_typing_bubble") {
                        AnuTypingIndicatorBubble(assistantName = assistantName)
                    }
                }
            }
        }

        if (selectedAttachments.isNotEmpty()) {
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(selectedAttachments, key = { it.uri.toString() }) { attachment ->
                    Surface(shape = CircleShape, color = colors.chipBackground, border = BorderStroke(1.dp, glassBorder)) {
                        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.AttachFile, null, tint = colors.accentPrimary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(attachment.name.take(22), fontSize = 11.sp, color = colors.textPrimary)
                            IconButton(onClick = {
                                val removed = attachment
                                val updated = selectedAttachments.filterNot { it.uri == removed.uri }
                                selectedAttachments = updated
                                syncAttachmentDraft(updated)
                                if (removed.uri.scheme == "file") removed.uri.path?.let { runCatching { java.io.File(it).delete() } }
                            }, modifier = Modifier.size(26.dp)) { Icon(Icons.Filled.Close, "Remove attachment", tint = colors.textSecondary, modifier = Modifier.size(15.dp)) }
                        }
                    }
                }
            }
        }

        // Bottom Input Row: Input Pill + Attachment Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = glassSurface,
                border = BorderStroke(1.dp, glassBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (messageText.isEmpty()) {
                            Text(
                                text = "Message $assistantName...",
                                fontSize = 13.5.sp,
                                color = colors.textSecondary
                            )
                        }
                        BasicTextField(
                            value = messageText,
                            onValueChange = {
                                messageText = it
                                settingsStore.chatDraftText = it
                            },
                            textStyle = TextStyle(
                                fontSize = 13.5.sp,
                                color = colors.textPrimary
                            ),
                            cursorBrush = SolidColor(colors.accentPrimary),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (messageText.isNotBlank() || selectedAttachments.isNotEmpty()) {
                                    val prompt = messageText.trim()
                                    if (selectedAttachments.isEmpty()) onSendMessage(prompt)
                                    else anuSendAttachments(context, selectedAttachments, prompt, onSendMessage, onSendAttachment)
                                    messageText = ""
                                    settingsStore.chatDraftText = ""
                                    selectedAttachments = emptyList()
                                    syncAttachmentDraft(emptyList())
                                }
                            }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (messageText.isNotBlank()) {
                        IconButton(
                            onClick = {
                                messageText = ""
                                settingsStore.chatDraftText = ""
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }

                    // Dictate-to-Draft Mic (transcribes into draft input without touching live call or auto-sending)
                    IconButton(
                        onClick = {
                            if (isDictating) {
                                AnuSpeechToDraftHelper.stop()
                                isDictating = false
                            } else {
                                val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (!hasMic) {
                                    dictateMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isDictating = true
                                    val langTag = when (state.language) {
                                        AnuLanguage.ODIA -> "or-IN"
                                        AnuLanguage.HINDI -> "hi-IN"
                                        else -> "en-IN"
                                    }
                                    AnuSpeechToDraftHelper.startDictation(
                                        context = context,
                                        languageTag = langTag,
                                        onResult = { spoken ->
                                            isDictating = false
                                            val updated = if (messageText.isBlank()) spoken else "${messageText.trimEnd()} $spoken"
                                            messageText = updated
                                            settingsStore.chatDraftText = updated
                                        },
                                        onError = { err ->
                                            isDictating = false
                                            android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = if (isDictating) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = "Dictate to draft",
                            tint = if (isDictating) Color(0xFFEF4444) else colors.accentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))

                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(colors.accentPrimary)
                            .clickable {
                                if (messageText.isNotBlank() || selectedAttachments.isNotEmpty()) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    val prompt = messageText.trim()
                                    if (selectedAttachments.isEmpty()) onSendMessage(prompt)
                                    else anuSendAttachments(context, selectedAttachments, prompt, onSendMessage, onSendAttachment)
                                    messageText = ""
                                    settingsStore.chatDraftText = ""
                                    selectedAttachments = emptyList()
                                    syncAttachmentDraft(emptyList())
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Send,
                            contentDescription = "Send",
                            tint = Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            // Attachment button opens categorized Upload Options sheet
            Surface(
                shape = CircleShape,
                color = glassSurface,
                border = BorderStroke(1.dp, glassBorder),
                modifier = Modifier.size(52.dp).clickable { showUploadOptionsSheet = true }
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.AttachFile, "Add attachment", tint = colors.accentPrimary, modifier = Modifier.size(22.dp))
                }
            }
        }
    }

    if (showUploadOptionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showUploadOptionsSheet = false },
            containerColor = colors.cardBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Upload & Attach to $assistantName", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Text("Choose photos, camera, documents, code, audio, video, or any file", fontSize = 12.sp, color = colors.textSecondary)

                @Composable
                fun uploadOptionCard(icon: ImageVector, title: String, subtitle: String, tint: Color, onClick: () -> Unit) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth().clickable {
                            showUploadOptionsSheet = false
                            onClick()
                        }
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                                Text(subtitle, fontSize = 11.sp, color = colors.textSecondary)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                uploadOptionCard(Icons.Rounded.PhotoLibrary, "Photos & Gallery", "Upload images, screenshots & notes", Color(0xFF8B5CF6)) {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                uploadOptionCard(Icons.Rounded.PhotoCamera, "Camera Snapshot", "Capture a fresh photo now", Color(0xFFEC4899)) {
                    cameraAttachLauncher.launch(null)
                }
                uploadOptionCard(Icons.Rounded.Description, "Documents (PDF, DOC, TXT, CSV)", "Read & summarize multi-page documents", Color(0xFF2563EB)) {
                    attachmentPicker.launch(arrayOf(
                        "application/pdf",
                        "text/*",
                        "application/msword",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/vnd.ms-excel",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    ))
                }
                uploadOptionCard(Icons.Rounded.Code, "Code & Data Files", "JSON, Kotlin, Python, HTML, XML, Markdown", Color(0xFF10B981)) {
                    attachmentPicker.launch(arrayOf("text/*", "application/json", "application/xml"))
                }
                uploadOptionCard(Icons.Rounded.PermMedia, "Audio & Video Files", "Voice clips, songs & video files", Color(0xFFF59E0B)) {
                    attachmentPicker.launch(arrayOf("audio/*", "video/*"))
                }
                uploadOptionCard(Icons.Rounded.FolderOpen, "All Files (Browse Device)", "Pick any ZIP, APK, document or file", colors.accentPrimary) {
                    attachmentPicker.launch(arrayOf("*/*"))
                }
                if (onOpenDocuments != null) {
                    uploadOptionCard(Icons.Rounded.LibraryBooks, "Anu Saved Documents Vault", "Open previously uploaded files", colors.accentSecondary) {
                        onOpenDocuments()
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    if (showChatHistoryDialog) {
        AnuChatHistoryDialog(
            messages = state.chatMessages,
            assistantName = assistantName,
            onDismiss = { showChatHistoryDialog = false },
            onResumeSession = { sid, msgs ->
                onOpenArchivedSession(sid, msgs)
                showChatHistoryDialog = false
            },
            onDeleteSession = { sid ->
                onDeleteArchivedSession(sid)
            },
            onClear = {
                AnuSessionManager.clearAllArchivedChats()
                showChatHistoryDialog = false
            }
        )
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = {
                Text(
                    text = "Clear Chat History?",
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to permanently clear all messages from this conversation? This will also remove them from local memory.",
                    color = colors.textSecondary,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmDialog = false
                        onClearChat()
                    }
                ) {
                    Text("Clear All", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel", color = colors.textPrimary)
                }
            },
            containerColor = colors.cardBackground
        )
    }
}

@Composable
fun AnuTypingIndicatorBubble(assistantName: String = "Anu") {
    val colors = LocalAnuColors.current
    val glassSurface = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
    val glassBorder = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
    val infiniteTransition = rememberInfiniteTransition(label = "AnuTypingPulse")

    val dot1Offset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -6f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot1"
    )
    val dot2Offset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -6f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, delayMillis = 140, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot2"
    )
    val dot3Offset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = -6f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, delayMillis = 280, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot3"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(AnuPrimary, AnuSecondary))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = "$assistantName AI",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.Start) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 3.dp, start = 2.dp)
            ) {
                Text(
                    text = assistantName,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.accentPrimary
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = colors.chipBackground,
                    border = BorderStroke(0.5.dp, glassBorder)
                ) {
                    Text(
                        text = "Thinking (ଭାବୁଛନ୍ତି...)",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.accentPrimary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(
                    topStart = 6.dp,
                    topEnd = 18.dp,
                    bottomEnd = 18.dp,
                    bottomStart = 18.dp
                ),
                color = glassSurface,
                border = BorderStroke(1.dp, glassBorder),
                shadowElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .offset(y = dot1Offset.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accentPrimary)
                    )
                    Box(
                        modifier = Modifier
                            .offset(y = dot2Offset.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accentPrimary.copy(alpha = 0.85f))
                    )
                    Box(
                        modifier = Modifier
                            .offset(y = dot3Offset.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accentPrimary.copy(alpha = 0.7f))
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "$assistantName is preparing response...",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun AnuChatHistoryDialog(
    messages: List<ChatMessage>,
    assistantName: String = "Anu",
    onDismiss: () -> Unit,
    onResumeSession: (String, List<ChatMessage>) -> Unit = { _, _ -> },
    onDeleteSession: (String) -> Unit = {},
    onClear: () -> Unit
) {
    val colors = LocalAnuColors.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var sessions by remember { mutableStateOf<List<AnuCategorizedSession>>(emptyList()) }
    var loadingSessions by remember { mutableStateOf(true) }
    var selectedSession by remember { mutableStateOf<AnuCategorizedSession?>(null) }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    var copiedMsgId by remember { mutableStateOf<String?>(null) }
    var showConfirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(messages.size) {
        loadingSessions = true
        val loaded = withContext(Dispatchers.IO) {
            AnuSessionManager.loadCategorizedHistorySessions()
        }
        sessions = loaded
        if (selectedSession != null) {
            selectedSession = loaded.firstOrNull { it.sessionId == selectedSession?.sessionId }
        }
        loadingSessions = false
    }

    val categories = remember(sessions) {
        val dynamicCats = sessions.map { it.category }.distinct()
        val preset = listOf("All", "General", "Study & Learning", "Coding & Tech", "Creator & YouTube", "Research & Web", "Voice & Daily")
        (preset + dynamicCats).distinct()
    }

    val filteredSessions = remember(sessions, selectedCategory, searchQuery) {
        sessions.filter { sess ->
            val catOk = selectedCategory == "All" || sess.category == selectedCategory
            val q = searchQuery.trim()
            val queryOk = q.isBlank() ||
                sess.title.contains(q, ignoreCase = true) ||
                sess.category.contains(q, ignoreCase = true) ||
                sess.messages.any { it.text.contains(q, ignoreCase = true) }
            catOk && queryOk
        }
    }

    val totalSavedMessages = remember(sessions, messages) {
        maxOf(messages.size, sessions.sumOf { it.messages.size })
    }

    val timeFormatter = remember {
        SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault())
    }

    Dialog(
        onDismissRequest = {
            if (selectedSession != null) selectedSession = null else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = colors.cardBackground,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.90f)
            ) {
                val openedSession = selectedSession
                if (openedSession != null) {
                    // LEVEL 2 (INSIDE VIEW): Full clean messages inside the selected chat thread
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { selectedSession = null }) {
                                Icon(Icons.Rounded.ArrowBack, "Back to Chats", tint = colors.accentPrimary)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = openedSession.title,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${openedSession.category} • ${openedSession.messages.size} messages",
                                    fontSize = 11.sp,
                                    color = colors.accentPrimary
                                )
                            }
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Filled.Close, contentDescription = "Close", tint = colors.textSecondary)
                            }
                        }

                        HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.5f))
                        Spacer(Modifier.height(10.dp))

                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(openedSession.messages, key = { it.id }) { msg ->
                                val isUser = msg.role == ChatRole.USER
                                val clean = msg.text.removePrefix("You:").removePrefix("You :").trim()
                                val timeStr = runCatching { timeFormatter.format(Date(msg.timestampMillis)) }.getOrDefault("")
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isUser) colors.accentPrimary.copy(alpha = 0.12f) else colors.inputBackground,
                                    border = BorderStroke(0.5.dp, colors.cardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    text = if (isUser) "You" else "$assistantName ✨",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isUser) colors.accentPrimary else colors.accentSecondary
                                                )
                                                Text(timeStr, fontSize = 10.sp, color = colors.textSecondary)
                                            }
                                            Icon(
                                                imageVector = if (copiedMsgId == msg.id) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                                                contentDescription = "Copy",
                                                tint = if (copiedMsgId == msg.id) Color(0xFF10B981) else colors.textSecondary,
                                                modifier = Modifier.size(15.dp).clickable {
                                                    clipboardManager.setText(AnnotatedString(clean))
                                                    copiedMsgId = msg.id
                                                }
                                            )
                                        }
                                        SelectionContainer {
                                            Text(clean, fontSize = 13.sp, color = colors.textPrimary, lineHeight = 19.sp)
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onResumeSession(openedSession.sessionId, openedSession.messages) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                modifier = Modifier.weight(1.3f).height(42.dp)
                            ) {
                                Icon(Icons.Rounded.OpenInNew, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Continue in Chat", fontSize = 12.5.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = {
                                    onDeleteSession(openedSession.sessionId)
                                    sessions = sessions.filterNot { it.sessionId == openedSession.sessionId }
                                    selectedSession = null
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(0.7f).height(42.dp)
                            ) {
                                Icon(Icons.Outlined.Delete, null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete", fontSize = 12.sp, color = Color(0xFFEF4444))
                            }
                        }
                    }
                } else {
                    // LEVEL 1 (OUTSIDE VIEW): Clean collapsed chat list organized by categories
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(colors.chipBackground),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.History,
                                        contentDescription = null,
                                        tint = colors.accentPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Chat History (ଚାଟ୍ ଇତିହାସ)",
                                        fontSize = 16.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        text = "${sessions.size} conversations • $totalSavedMessages messages",
                                        fontSize = 11.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Filled.Close, contentDescription = "Close", tint = colors.textSecondary)
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Search box
                        Surface(
                            shape = CircleShape,
                            color = colors.inputBackground,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text("Search chats & categories...", fontSize = 13.sp, color = colors.textSecondary)
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        textStyle = TextStyle(fontSize = 13.sp, color = colors.textPrimary),
                                        singleLine = true,
                                        cursorBrush = SolidColor(colors.accentPrimary),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(20.dp)) {
                                        Icon(Icons.Filled.Close, "Clear", tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        // Category filter pills
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(categories) { cat ->
                                val selected = selectedCategory == cat
                                Surface(
                                    shape = CircleShape,
                                    color = if (selected) colors.accentPrimary else colors.inputBackground,
                                    border = BorderStroke(1.dp, if (selected) colors.accentPrimary else colors.cardBorder),
                                    modifier = Modifier.clickable { selectedCategory = cat }
                                ) {
                                    Text(
                                        text = cat,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) Color.White else colors.textPrimary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        if (loadingSessions) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.dp)
                            }
                        } else if (filteredSessions.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (searchQuery.isBlank()) "No saved conversations in $selectedCategory yet." else "No chats match '$searchQuery'",
                                    fontSize = 13.sp,
                                    color = colors.textSecondary
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                items(filteredSessions, key = { it.sessionId }) { session ->
                                    val dateStr = runCatching { timeFormatter.format(Date(session.updatedAtMillis)) }.getOrDefault("")
                                    val lastSnippet = session.messages.lastOrNull()?.text?.replace("\n", " ")?.trim().orEmpty()

                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = colors.inputBackground,
                                        border = BorderStroke(1.dp, colors.cardBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { selectedSession = session }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = colors.accentPrimary.copy(alpha = 0.14f)
                                                    ) {
                                                        Text(
                                                            text = session.category,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = colors.accentPrimary,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = "${session.messages.size} msgs • $dateStr",
                                                        fontSize = 10.sp,
                                                        color = colors.textSecondary
                                                    )
                                                }
                                                Text(
                                                    text = session.title,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (lastSnippet.isNotBlank()) {
                                                    Text(
                                                        text = lastSnippet,
                                                        fontSize = 11.5.sp,
                                                        color = colors.textSecondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    onDeleteSession(session.sessionId)
                                                    sessions = sessions.filterNot { it.sessionId == session.sessionId }
                                                },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(Icons.Outlined.Delete, "Delete chat", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                                            }
                                            Icon(
                                                imageVector = Icons.Rounded.ChevronRight,
                                                contentDescription = "Open chat",
                                                tint = colors.textSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Bottom actions: Export Archive & Clear Archive
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val allMsgs = sessions.flatMap { it.messages }.ifEmpty { messages }
                                    if (allMsgs.isNotEmpty()) {
                                        val full = allMsgs.joinToString("\n\n") { msg ->
                                            val who = if (msg.role == ChatRole.USER) "You" else assistantName
                                            val time = runCatching { timeFormatter.format(Date(msg.timestampMillis)) }.getOrDefault("")
                                            "[$who - $time]\n${msg.text}"
                                        }
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "$assistantName Chat History Archive")
                                            putExtra(Intent.EXTRA_TEXT, full)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Chat History"))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, colors.cardBorder)
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.accentPrimary)
                                Spacer(Modifier.width(6.dp))
                                Text("Export All", fontSize = 12.5.sp, color = colors.accentPrimary)
                            }

                            Button(
                                onClick = { showConfirmClear = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFEE2E2))
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFFDC2626))
                                Spacer(Modifier.width(6.dp))
                                Text("Clear Archive", fontSize = 12.5.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConfirmClear) {
        AlertDialog(
            onDismissRequest = { showConfirmClear = false },
            title = { Text("Clear All Categorized Chats?", color = colors.textPrimary, fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to permanently clear all archived conversations from local storage? This cannot be undone.", color = colors.textSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmClear = false
                        onClear()
                    }
                ) {
                    Text("Clear", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmClear = false }) {
                    Text("Cancel", color = colors.textPrimary)
                }
            },
            containerColor = colors.cardBackground
        )
    }
}

// -------------------------------------------------------------
// 3. VISION SCREEN
// -------------------------------------------------------------

@Composable
fun AnuDeskScene(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val orbLabel = remember(context) { AnuSettingsStore.getInstance(context) }.rememberOrbLabel()
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Warm room wall gradient
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFE8E2D9),
                        Color(0xFFDDD5C8),
                        Color(0xFFC7BBAE)
                    ),
                    startY = 0f,
                    endY = h * 0.58f
                ),
                size = Size(w, h * 0.58f)
            )

            // 2. Wooden desk surface with perspective
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFA67B54),
                        Color(0xFF8F633E),
                        Color(0xFF754D2B)
                    ),
                    startY = h * 0.58f,
                    endY = h
                ),
                topLeft = Offset(0f, h * 0.58f),
                size = Size(w, h * 0.42f)
            )
            // Subtle desk edge line
            drawLine(
                color = Color(0xFF634123),
                start = Offset(0f, h * 0.58f),
                end = Offset(w, h * 0.58f),
                strokeWidth = 2.dp.toPx()
            )

            // 3. Plant on the Left
            val potLeft = w * 0.08f
            val potTop = h * 0.48f
            val potWidth = w * 0.22f
            val potHeight = h * 0.22f
            drawRoundRect(
                color = Color(0xFFF1EFEA),
                topLeft = Offset(potLeft, potTop),
                size = Size(potWidth, potHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx())
            )
            // Plant leaves
            val leafGreenDark = Color(0xFF1B5E20)
            val leafGreenMed = Color(0xFF2E7D32)
            val leafGreenLight = Color(0xFF4CAF50)
            val leafGreenBright = Color(0xFF81C784)

            val plantCenterX = potLeft + potWidth * 0.5f
            val plantTopY = potTop
            drawOval(leafGreenDark, Offset(plantCenterX - 35.dp.toPx(), plantTopY - 70.dp.toPx()), Size(45.dp.toPx(), 75.dp.toPx()))
            drawOval(leafGreenMed, Offset(plantCenterX - 55.dp.toPx(), plantTopY - 45.dp.toPx()), Size(50.dp.toPx(), 65.dp.toPx()))
            drawOval(leafGreenLight, Offset(plantCenterX - 15.dp.toPx(), plantTopY - 85.dp.toPx()), Size(42.dp.toPx(), 80.dp.toPx()))
            drawOval(leafGreenMed, Offset(plantCenterX + 5.dp.toPx(), plantTopY - 60.dp.toPx()), Size(48.dp.toPx(), 70.dp.toPx()))
            drawOval(leafGreenBright, Offset(plantCenterX - 25.dp.toPx(), plantTopY - 50.dp.toPx()), Size(35.dp.toPx(), 55.dp.toPx()))

            // 4. Center Black Mug with "ANU"
            val mugCenterX = w * 0.49f
            val mugCenterY = h * 0.62f
            val mugW = w * 0.28f
            val mugH = h * 0.26f
            val mugLeft = mugCenterX - mugW * 0.5f
            val mugTop = mugCenterY - mugH * 0.5f

            // Mug shadow on table
            drawOval(
                color = Color(0x55000000),
                topLeft = Offset(mugLeft - 10.dp.toPx(), mugTop + mugH - 8.dp.toPx()),
                size = Size(mugW + 20.dp.toPx(), 18.dp.toPx())
            )

            // Mug handle on left
            val handleW = 20.dp.toPx()
            val handleH = mugH * 0.55f
            drawRoundRect(
                color = Color(0xFF1E2024),
                topLeft = Offset(mugLeft - handleW * 0.75f, mugTop + mugH * 0.22f),
                size = Size(handleW, handleH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                style = Stroke(width = 6.dp.toPx())
            )

            // Mug body
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF2B2E35),
                        Color(0xFF1C1E22),
                        Color(0xFF141518)
                    ),
                    startX = mugLeft,
                    endX = mugLeft + mugW
                ),
                topLeft = Offset(mugLeft, mugTop),
                size = Size(mugW, mugH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx())
            )

            // 5. Laptop on the Right
            val laptopLeft = w * 0.67f
            val laptopTop = h * 0.35f
            val laptopW = w * 0.38f
            val laptopH = h * 0.45f

            // Laptop screen
            drawRoundRect(
                color = Color(0xFF1E2128),
                topLeft = Offset(laptopLeft + 15.dp.toPx(), laptopTop),
                size = Size(laptopW * 0.82f, laptopH * 0.62f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx())
            )
            // Screen display area
            drawRoundRect(
                color = Color(0xFF12151B),
                topLeft = Offset(laptopLeft + 19.dp.toPx(), laptopTop + 4.dp.toPx()),
                size = Size(laptopW * 0.82f - 8.dp.toPx(), laptopH * 0.62f - 8.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx())
            )
            // Keyboard base in perspective
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF2A2E38), Color(0xFF1E2128)),
                    startY = laptopTop + laptopH * 0.6f,
                    endY = laptopTop + laptopH * 0.85f
                ),
                topLeft = Offset(laptopLeft, laptopTop + laptopH * 0.6f),
                size = Size(laptopW, laptopH * 0.25f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())
            )
        }

        // Bold white "ANU" printed text on the center mug
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.offset(x = (-2).dp, y = 42.dp)
            ) {
                Text(
                    text = orbLabel,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White.copy(alpha = 0.95f),
                    letterSpacing = 1.8.sp
                )
            }
        }
    }
}

@Composable
fun AnuVisionTabScreen(
    state: AnuUiState,
    onToggleVision: () -> Unit,
    onSendVisionPrompt: (String) -> Unit,
    onAnalyzeFrame: (ByteArray, String, ((String) -> Unit)?) -> Unit,
    onSendLiveFrame: (String) -> Unit = { AnuSessionManager.sendVisionFrame(it) },
    onAnalyzeSilent: (ByteArray, String, Boolean, (String, String?) -> Unit) -> Unit = { bytes, prompt, _, cb ->
        onAnalyzeFrame(bytes, prompt) { msg -> cb(msg, null) }
    },
    onSaveMemory: (String) -> Unit = { AnuSessionManager.addMemory(it) },
    onOpenBrowser: (String) -> Unit = { AnuBrowserBridge.open(it) }
) {
    AnuSoftVisionStudioScreen(
        state = state,
        onToggleVision = onToggleVision,
        onSendLiveFrame = onSendLiveFrame,
        onSendVisionPrompt = onSendVisionPrompt,
        onAnalyzeSilent = onAnalyzeSilent,
        onSaveMemory = onSaveMemory,
        onOpenBrowser = onOpenBrowser
    )
}

@Composable
fun AnuWaveformVisualizer(active: Boolean) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val barsCount = 32
        for (i in 0 until barsCount) {
            val factor = if (active) {
                abs(sin(phase + i * 0.35f)) * 0.8f + 0.2f
            } else {
                abs(sin(i * 0.45f)) * 0.4f + 0.2f
            }
            val height = (factor * 26).dp
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(height)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (i % 3 == 0) AnuSecondary else AnuPrimary)
            )
        }
    }
}

// -------------------------------------------------------------
// 4. TASKS SCREEN
// -------------------------------------------------------------

@Composable
fun AnuTasksScreen(
    tasks: List<AnuTask>,
    onToggleTask: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onAddTask: (String, String) -> Unit
) {
    val context = LocalContext.current
    val taskStore = remember { AnuSettingsStore.getInstance(context) }
    var showAddDialog by remember { mutableStateOf(false) }
    var newTaskTitle by remember { mutableStateOf(taskStore.taskDraftTitle) }
    var newTaskTime by remember { mutableStateOf(taskStore.taskDraftTime) }
    var showMenu by remember { mutableStateOf(false) }
    val colors = LocalAnuColors.current
    val glassSurface = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f)
    val glassBorder = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.22f else 0.14f)

    val remainingCount = tasks.count { !it.isCompleted }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Tasks",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    letterSpacing = (-0.2).sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Your reminders and scheduled actions.",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }

            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Filled.MoreVert, "More", tint = colors.textPrimary)
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    modifier = Modifier.background(colors.cardBackground)
                ) {
                    DropdownMenuItem(
                        text = { Text("Add new task", color = colors.textPrimary) },
                        onClick = {
                            showMenu = false
                            showAddDialog = true
                        }
                    )
                }
            }
        }

        // Featured Purple Gradient Banner Card: "Today / X tasks planned"
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (colors.isDark) 0.dp else 4.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = colors.accentPrimary,
                    spotColor = colors.accentPrimary
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                colors.accentPrimary,
                                colors.accentSecondary
                            )
                        )
                    )
                    .padding(20.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Event,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Today",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircleOutline,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "$remainingCount tasks planned",
                            fontSize = 12.5.sp,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Tasks List
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            items(tasks, key = { it.id }) { task ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = glassSurface,
                    border = BorderStroke(1.dp, glassBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleTask(task.id) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Interactive Circle Checkbox
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .border(
                                    width = 1.5.dp,
                                    color = if (task.isCompleted) colors.accentPrimary else colors.textSecondary,
                                    shape = CircleShape
                                )
                                .background(if (task.isCompleted) colors.accentPrimary else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            if (task.isCompleted) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Completed",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }

                        Spacer(Modifier.width(14.dp))

                        // Task Title & Time
                        Text(
                            text = "${task.title} • ${task.timeLabel}",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (task.isCompleted) colors.textSecondary else colors.textPrimary,
                            textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = { onDeleteTask(task.id) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Delete",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bottom Action Button: "+ Add new task"
        Button(
            onClick = { showAddDialog = true },
            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
            shape = RoundedCornerShape(25.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
                .height(48.dp)
        ) {
            Text(
                text = "+  Add new task",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("New Task", fontWeight = FontWeight.Bold, color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newTaskTitle,
                        onValueChange = {
                            newTaskTitle = it
                            taskStore.taskDraftTitle = it
                        },
                        label = { Text("Task Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    var showTimePickerDialog by remember { mutableStateOf(false) }

                    OutlinedTextField(
                        value = newTaskTime,
                        onValueChange = {
                            newTaskTime = it
                            taskStore.taskDraftTime = it
                        },
                        label = { Text("Time (e.g. 7:00 PM)") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { showTimePickerDialog = true }) {
                                Icon(
                                    Icons.Filled.Schedule,
                                    contentDescription = "Pick Time",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Quick Presets:",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(15 to "+15m", 30 to "+30m", 60 to "+1h").forEach { (min, label) ->
                            AssistChip(
                                onClick = {
                                    val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, min) }
                                    val ampm = if (cal.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
                                    val h = if (cal.get(Calendar.HOUR) == 0) 12 else cal.get(Calendar.HOUR)
                                    val formatted = String.format(Locale.US, "%d:%02d %s", h, cal.get(Calendar.MINUTE), ampm)
                                    newTaskTime = formatted
                                    taskStore.taskDraftTime = formatted
                                },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                        AssistChip(
                            onClick = { showTimePickerDialog = true },
                            label = { Text("🕒 Clock", fontSize = 11.sp) }
                        )
                    }
                    if (showTimePickerDialog) {
                        TimePickerWithPresetsDialog(
                            onConfirm = { hour, minute ->
                                val ampm = if (hour >= 12) "PM" else "AM"
                                val h12 = if (hour % 12 == 0) 12 else hour % 12
                                val formatted = String.format(Locale.US, "%d:%02d %s", h12, minute, ampm)
                                newTaskTime = formatted
                                taskStore.taskDraftTime = formatted
                                showTimePickerDialog = false
                            },
                            onDismiss = { showTimePickerDialog = false }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newTaskTitle.isNotBlank()) {
                            onAddTask(newTaskTitle, newTaskTime)
                            newTaskTitle = ""
                            taskStore.taskDraftTitle = ""
                            showAddDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
            containerColor = colors.cardBackground
        )
    }
}

// -------------------------------------------------------------
// 5. SETTINGS SCREEN
// -------------------------------------------------------------

@Composable
fun AnuSettingsScreen(
    state: AnuUiState,
    onSelectLanguage: (AnuLanguage) -> Unit,
    onClearMemory: () -> Unit,
    onOpenControlCenter: () -> Unit
) {
    com.anu.settings.AnuSettingsContainerScreen(
        state = state,
        onSelectLanguage = onSelectLanguage,
        onClearMemory = onClearMemory,
        onOpenControlCenter = onOpenControlCenter
    )
}

@Composable
fun SettingsMenuCard(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = AnuCardSurface,
        border = BorderStroke(1.dp, AnuBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(AnuLavenderBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = AnuPrimary,
                    modifier = Modifier.size(19.dp)
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AnuTextDark
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = AnuTextMuted
                    )
                }
            }

            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open",
                tint = AnuTextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// -------------------------------------------------------------
// BOTTOM NAVIGATION BAR
// -------------------------------------------------------------

@Composable
fun AnuBottomNavBar(
    selectedTab: AnuNavTab,
    onTabSelected: (AnuNavTab) -> Unit
) {
    val colors = LocalAnuColors.current
    val haptic = LocalHapticFeedback.current
    val tabs = AnuNavTab.values()
    val isDark = colors.background.luminance() < 0.5f

    var dragFraction by remember { mutableStateOf(selectedTab.ordinal.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var lastHapticTab by remember { mutableStateOf(selectedTab) }
    var rowWidthPx by remember { mutableStateOf(0f) }

    LaunchedEffect(selectedTab) {
        lastHapticTab = selectedTab
        if (!isDragging) {
            dragFraction = selectedTab.ordinal.toFloat()
        }
    }

    val pillIndex by animateFloatAsState(
        targetValue = if (isDragging) dragFraction else selectedTab.ordinal.toFloat(),
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = 0.70f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "softGlassIndicator"
    )
    val dockLiftScale by animateFloatAsState(
        targetValue = if (isDragging) 1.015f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "softGlassDockScale"
    )

    val outerShape = RoundedCornerShape(28.dp)
    val glassFill = Brush.verticalGradient(
        colors = if (isDark) {
            listOf(
                colors.cardBackground.copy(alpha = 0.80f),
                colors.background.copy(alpha = 0.72f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.86f),
                colors.cardBackground.copy(alpha = 0.74f)
            )
        }
    )
    val glassBorder = Brush.verticalGradient(
        colors = if (isDark) {
            listOf(
                Color.White.copy(alpha = 0.24f),
                colors.accentPrimary.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.08f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.92f),
                colors.cardBorder.copy(alpha = 0.65f),
                colors.accentPrimary.copy(alpha = 0.16f)
            )
        }
    )

    fun updateDragTab(pointerX: Float) {
        if (rowWidthPx <= 0f) return
        val raw = ((pointerX / rowWidthPx) * tabs.size - 0.5f)
            .coerceIn(0f, (tabs.size - 1).toFloat())
        dragFraction = raw
        val hovered = tabs[raw.roundToInt().coerceIn(0, tabs.lastIndex)]
        if (hovered != lastHapticTab) {
            lastHapticTab = hovered
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onTabSelected(hovered)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .scale(dockLiftScale)
                .shadow(
                    elevation = if (isDark) 18.dp else 14.dp,
                    shape = outerShape,
                    ambientColor = colors.accentPrimary.copy(alpha = 0.22f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.16f)
                )
                .clip(outerShape)
                .background(glassFill)
                .border(1.dp, glassBorder, outerShape)
                .padding(horizontal = 6.dp, vertical = 6.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { rowWidthPx = it.width.toFloat() }
                    .pointerInput(tabs.size) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                updateDragTab(offset.x)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                updateDragTab(change.position.x)
                            },
                            onDragEnd = { isDragging = false },
                            onDragCancel = { isDragging = false }
                        )
                    }
            ) {
                val slotWidth = maxWidth / tabs.size
                val indicatorOffset = slotWidth * pillIndex
                val indicatorShape = RoundedCornerShape(22.dp)

                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(slotWidth)
                        .height(52.dp)
                        .padding(horizontal = 2.dp)
                        .clip(indicatorShape)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    colors.accentPrimary.copy(alpha = if (isDark) 0.30f else 0.18f),
                                    colors.accentSecondary.copy(alpha = if (isDark) 0.14f else 0.08f)
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = if (isDark) 0.38f else 0.88f),
                                    colors.accentPrimary.copy(alpha = 0.28f)
                                )
                            ),
                            shape = indicatorShape
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        val isSelected = selectedTab == tab
                        val interactionSource = remember { MutableInteractionSource() }
                        val pressed by interactionSource.collectIsPressedAsState()
                        val itemScale by animateFloatAsState(
                            targetValue = when {
                                pressed -> 0.90f
                                isSelected -> 1.06f
                                else -> 1.0f
                            },
                            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                            label = "navItemScale"
                        )
                        val icon = if (isSelected) tab.iconSelected else tab.iconUnselected
                        val tint by animateColorAsState(
                            targetValue = if (isSelected) colors.accentPrimary else colors.textSecondary,
                            animationSpec = tween(220),
                            label = "navItemTint"
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .scale(itemScale)
                                .clip(indicatorShape)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onTabSelected(tab)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.label,
                                tint = tint,
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = tint,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
