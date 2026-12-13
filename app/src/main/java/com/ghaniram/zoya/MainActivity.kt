package com.ghaniram.zoya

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
import com.ghaniram.zoya.ui.theme.*
import com.ghaniram.zoya.ui.TimePickerWithPresetsDialog
import java.text.SimpleDateFormat
import java.util.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : ComponentActivity() {
    private val viewModel: ZoyaViewModel by viewModels()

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
        setContent {
            ZoyaTheme {
                AnuMainScreen(
                    viewModel = viewModel,
                    onOpenControlCenter = {
                        startActivity(Intent(this, ZoyaControlCenterActivity::class.java))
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
                    ZoyaOverlayService.start(this)
                }
            }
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
    viewModel: ZoyaViewModel,
    onOpenControlCenter: () -> Unit
) {
    val state by viewModel.state.collectAsState()
    val liveMicMuted by viewModel.liveMicMuted.collectAsState()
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

    LaunchedEffect(currentTab) {
        if (currentTab == AnuNavTab.CHAT) {
            if (state.connectionState != ConnectionState.DISCONNECTED) {
                viewModel.setLiveMicMuted(true)
            }
        } else if (liveMicMuted) {
            viewModel.setLiveMicMuted(false)
        }
    }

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
                            isLiveMicMuted = liveMicMuted,
                            onToggleLiveMic = { viewModel.setLiveMicMuted(!liveMicMuted) },
                            onDisconnectLive = { viewModel.disconnect() }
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
                            }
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
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..20 -> "Good evening"
    else -> "Good night"
}


// -------------------------------------------------------------
// 1. HOME SCREEN
// -------------------------------------------------------------

@Composable
fun AnuHomeScreen(
    state: ZoyaUiState,
    onOrbClick: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onQuickAction: (String) -> Unit
) {
    var searchInput by remember { mutableStateOf("") }
    val isConnected = state.connectionState != ConnectionState.DISCONNECTED
    val context = LocalContext.current
    val settingsStore = remember { AnuSettingsStore.getInstance(context) }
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
                    color = AnuTextDark,
                    letterSpacing = (-0.3).sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "I'm $assistantName. What can I help you with?",
                    fontSize = 13.5.sp,
                    color = AnuTextMuted,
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
                        ConnectionState.SPEAKING -> "$assistantName is speaking..."
                        ConnectionState.CONNECTING -> "Connecting..."
                        ConnectionState.IDLE -> "Ready to help"
                        ConnectionState.DISCONNECTED -> "Ready to help"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = AnuTextDark
                )
            }
            Spacer(Modifier.height(6.dp))
        }

        // Search / Input Pill: "Ask Anu anything..."
        item {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = AnuCardSurface,
                border = BorderStroke(1.dp, AnuBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .shadow(
                        elevation = 3.dp,
                        shape = RoundedCornerShape(28.dp),
                        ambientColor = Color(0x106C38FF),
                        spotColor = Color(0x156C38FF)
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
                                color = AnuTextMuted
                            )
                        }
                        BasicTextField(
                            value = searchInput,
                            onValueChange = { searchInput = it },
                            textStyle = TextStyle(
                                fontSize = 13.5.sp,
                                color = AnuTextDark,
                                fontWeight = FontWeight.Medium
                            ),
                            singleLine = true,
                            cursorBrush = SolidColor(AnuPrimary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (searchInput.isNotBlank()) {
                                    onSendPrompt(searchInput)
                                    searchInput = ""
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
                        iconTint = AnuTextMuted,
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
                        iconTint = AnuTextMuted,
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
                        iconTint = AnuPrimary,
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
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "quickPillScale"
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = AnuCardSurface,
        border = BorderStroke(1.dp, AnuBorder),
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = rememberRipple(color = AnuPrimary.copy(alpha = 0.2f)),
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
                tint = AnuPrimary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = AnuTextDark,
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
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "infoCardScale"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = AnuCardSurface,
        border = BorderStroke(1.dp, AnuBorder),
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(18.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = rememberRipple(color = AnuPrimary.copy(alpha = 0.2f)),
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
                    color = AnuTextMuted,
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
                    color = AnuTextDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subLabel,
                    fontSize = 11.sp,
                    color = AnuTextMuted,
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
        containerColor = AnuCardSurface,
        title = {
            Text(
                text = "How are you feeling?",
                fontWeight = FontWeight.Bold,
                color = AnuTextDark
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                moodOptions.forEach { (title, subtitle) ->
                    val isSelected = currentTitle.equals(title, ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) AnuPrimary.copy(alpha = 0.14f) else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) AnuPrimary else AnuBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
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
                                    color = if (isSelected) AnuPrimary else AnuTextDark
                                )
                                Text(
                                    text = subtitle,
                                    fontSize = 11.5.sp,
                                    color = AnuTextMuted
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = AnuPrimary,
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
                Text("Close", color = AnuPrimary)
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
                    ZoyaSessionManager.onDocumentContextUpdated()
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

@Composable
fun AnuChatScreen(
    state: ZoyaUiState,
    onSendMessage: (String) -> Unit,
    onVoiceClick: () -> Unit = {},
    onClearChat: () -> Unit,
    onRestoreChat: (List<ChatMessage>) -> Unit = {},
    onSendAttachment: ((String, String, ByteArray, String) -> Unit)? = null,
    onOpenDocuments: (() -> Unit)? = null,
    isLiveMicMuted: Boolean = false,
    onToggleLiveMic: (() -> Unit)? = null,
    onDisconnectLive: (() -> Unit)? = null
) {
    var messageText by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showChatHistoryDialog by remember { mutableStateOf(false) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var selectedAttachments by remember { mutableStateOf<List<AnuChatAttachment>>(emptyList()) }
    val context = LocalContext.current
    val settingsStore = remember { AnuSettingsStore.getInstance(context) }
    val settingsVersion by settingsStore.stateVersion.collectAsState()
    val voiceReplyEnabled = remember(settingsVersion) { settingsStore.chatVoiceReplyEnabled }
    val isSpeakingNow by AnuSpeechHelper.isSpeaking.collectAsState()
    val assistantName = settingsStore.rememberAssistantName()
    val listState = rememberLazyListState()
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val existing = selectedAttachments.map { it.uri.toString() }.toSet()
            selectedAttachments = selectedAttachments + uris.filter { it.toString() !in existing }.map {
                AnuChatAttachment(it, anuAttachmentName(context, it), context.contentResolver.getType(it) ?: "application/octet-stream")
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

    val displayMessages = state.chatMessages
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
                        color = AnuTextDark,
                        letterSpacing = (-0.2).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        isLiveConnected && isLiveMicMuted -> "Live Voice connected (Mic muted) • Answers via Live"
                        isLiveConnected -> "Live Voice active • Talk or type without disconnect"
                        voiceReplyEnabled -> "Voice replies ON • Private local memory & documents"
                        else -> "Silent text mode • Private local memory & documents"
                    },
                    fontSize = 11.5.sp,
                    color = if (isLiveConnected) AnuStatusGreen else AnuTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isLiveConnected && onToggleLiveMic != null) {
                    IconButton(onClick = onToggleLiveMic) {
                        Icon(
                            imageVector = if (isLiveMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            contentDescription = if (isLiveMicMuted) "Unmute Live Mic" else "Mute Live Mic",
                            tint = if (isLiveMicMuted) AnuTextMuted else AnuStatusGreen
                        )
                    }
                    if (onDisconnectLive != null) {
                        IconButton(onClick = onDisconnectLive) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Disconnect Live Voice",
                                tint = Color(0xFFEF4444)
                            )
                        }
                    }
                } else {
                    IconButton(
                        onClick = {
                            if (isSpeakingNow) {
                                AnuSpeechHelper.stop()
                            } else {
                                val next = !voiceReplyEnabled
                                settingsStore.chatVoiceReplyEnabled = next
                                if (!next) AnuSpeechHelper.stop()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (voiceReplyEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            contentDescription = if (isSpeakingNow) "Stop speaking" else "Toggle spoken replies",
                            tint = if (isSpeakingNow) AnuStatusGreen else if (voiceReplyEnabled) AnuPrimary else AnuTextMuted
                        )
                    }
                }

                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Filled.MoreVert, "More", tint = AnuTextDark)
                    }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    modifier = Modifier.background(AnuCardSurface)
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Chat History (ଚାଟ୍ ଇତିହାସ)",
                                color = AnuTextDark,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        onClick = {
                            showMenu = false
                            showChatHistoryDialog = true
                        },
                        leadingIcon = { Icon(Icons.Outlined.History, null, tint = AnuPrimary) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Export / Share Chat",
                                color = AnuTextDark,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        onClick = {
                            showMenu = false
                            val safeFilePrefix = assistantName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "Anu" }
                            if (displayMessages.isNotEmpty()) backupPicker.launch("${safeFilePrefix}_Chat_Backup.json")
                        },
                        leadingIcon = { Icon(Icons.Outlined.Share, null, tint = AnuTextDark) }
                    )
                    DropdownMenuItem(
                        text = { Text("Restore Chat (.json)", color = AnuTextDark, fontWeight = FontWeight.Medium) },
                        onClick = { showMenu = false; restorePicker.launch(arrayOf("application/json", "text/json", "text/plain")) },
                        leadingIcon = { Icon(Icons.Outlined.Restore, null, tint = AnuPrimary) }
                    )
                    if (onOpenDocuments != null) {
                        DropdownMenuItem(
                            text = { Text("Saved Documents", color = AnuTextDark, fontWeight = FontWeight.Medium) },
                            onClick = { showMenu = false; onOpenDocuments() },
                            leadingIcon = { Icon(Icons.Outlined.Description, null, tint = AnuPrimary) }
                        )
                    }
                    HorizontalDivider(color = AnuBorder.copy(alpha = 0.5f))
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
                        color = AnuLavenderBg,
                        modifier = Modifier.size(68.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.Psychology,
                                contentDescription = null,
                                tint = AnuPrimary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Talk with $assistantName",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        color = AnuTextDark
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Messages and memory are stored locally. Your conversation with $assistantName is completely private.",
                        fontSize = 13.sp,
                        color = AnuTextMuted,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 18.sp
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = AnuCardSurface,
                            border = BorderStroke(1.dp, AnuBorder),
                            modifier = Modifier.clickable { onSendMessage("Hello $assistantName! କେମିତି ଅଛୁ?") }
                        ) {
                            Text("👋 Say Hello", fontSize = 12.sp, color = AnuPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = AnuCardSurface,
                            border = BorderStroke(1.dp, AnuBorder),
                            modifier = Modifier.clickable { onSendMessage("Remember my notes") }
                        ) {
                            Text("🧠 Remember", fontSize = 12.sp, color = AnuPrimary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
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
                                    color = AnuPrimary,
                                    modifier = Modifier.padding(end = 6.dp, bottom = 3.dp)
                                )
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 18.dp,
                                        topEnd = 18.dp,
                                        bottomStart = 18.dp,
                                        bottomEnd = 4.dp
                                    ),
                                    color = AnuPrimary,
                                    modifier = Modifier.shadow(
                                        elevation = 2.dp,
                                        shape = RoundedCornerShape(18.dp),
                                        ambientColor = Color(0x206C38FF),
                                        spotColor = Color(0x306C38FF)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = cleanText,
                                            fontSize = 14.sp,
                                            color = Color.White,
                                            lineHeight = 20.sp
                                        )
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
                            }
                            Spacer(Modifier.width(8.dp))
                            // User avatar
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(AnuLavenderBg)
                                    .border(1.dp, AnuBorder, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Person,
                                    contentDescription = "User",
                                    tint = AnuPrimary,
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
                                            listOf(AnuPrimary, AnuSecondary)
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
                                        color = AnuTextDark
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "AI",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AnuPrimary,
                                        modifier = Modifier
                                            .background(AnuLavenderBg, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 18.dp,
                                        topEnd = 18.dp,
                                        bottomStart = 4.dp,
                                        bottomEnd = 18.dp
                                    ),
                                    color = AnuCardSurface,
                                    border = BorderStroke(1.dp, AnuBorder),
                                    modifier = Modifier.shadow(
                                        elevation = 1.5.dp,
                                        shape = RoundedCornerShape(18.dp),
                                        ambientColor = Color(0x10000000),
                                        spotColor = Color(0x15000000)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = cleanText,
                                            fontSize = 14.sp,
                                            color = AnuTextDark,
                                            lineHeight = 20.sp
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = timeString,
                                            fontSize = 10.sp,
                                            color = AnuTextMuted,
                                            modifier = Modifier.align(Alignment.End)
                                        )
                                    }
                                }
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
                    Surface(shape = RoundedCornerShape(14.dp), color = AnuLavenderBg, border = BorderStroke(1.dp, AnuBorder)) {
                        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.AttachFile, null, tint = AnuPrimary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(attachment.name.take(22), fontSize = 11.sp, color = AnuTextDark)
                            IconButton(onClick = { selectedAttachments = selectedAttachments.filterNot { it.uri == attachment.uri } }, modifier = Modifier.size(26.dp)) { Icon(Icons.Filled.Close, "Remove attachment", tint = AnuTextMuted, modifier = Modifier.size(15.dp)) }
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
                shape = RoundedCornerShape(26.dp),
                color = AnuCardSurface,
                border = BorderStroke(1.dp, AnuBorder),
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
                                color = AnuTextMuted
                            )
                        }
                        BasicTextField(
                            value = messageText,
                            onValueChange = { messageText = it },
                            textStyle = TextStyle(
                                fontSize = 13.5.sp,
                                color = AnuTextDark
                            ),
                            cursorBrush = SolidColor(AnuPrimary),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (messageText.isNotBlank() || selectedAttachments.isNotEmpty()) {
                                    val prompt = messageText.trim()
                                    if (selectedAttachments.isEmpty()) onSendMessage(prompt)
                                    else anuSendAttachments(context, selectedAttachments, prompt, onSendMessage, onSendAttachment)
                                    messageText = ""
                                    selectedAttachments = emptyList()
                                }
                            }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (messageText.isNotBlank()) {
                        IconButton(
                            onClick = { messageText = "" },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear",
                                tint = AnuTextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }

                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(AnuPrimary)
                            .clickable {
                                if (messageText.isNotBlank() || selectedAttachments.isNotEmpty()) {
                                    val prompt = messageText.trim()
                                    if (selectedAttachments.isEmpty()) onSendMessage(prompt)
                                    else anuSendAttachments(context, selectedAttachments, prompt, onSendMessage, onSendAttachment)
                                    messageText = ""
                                    selectedAttachments = emptyList()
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

            // Attachment button (the separate chat microphone is intentionally removed).
            Surface(
                shape = CircleShape,
                color = AnuLavenderBg,
                border = BorderStroke(1.dp, AnuBorder),
                modifier = Modifier.size(52.dp).clickable { attachmentPicker.launch(arrayOf("*/*")) }
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.AttachFile, "Add attachment", tint = AnuPrimary, modifier = Modifier.size(22.dp))
                }
            }
        }
    }

    if (showChatHistoryDialog) {
        AnuChatHistoryDialog(
            messages = state.chatMessages,
            assistantName = assistantName,
            onDismiss = { showChatHistoryDialog = false },
            onClear = {
                onClearChat()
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
                    color = AnuTextDark
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to permanently clear all messages from this conversation? This will also remove them from local memory.",
                    color = AnuTextMuted,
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
                    Text("Cancel", color = AnuTextDark)
                }
            },
            containerColor = AnuCardSurface
        )
    }
}

@Composable
fun AnuTypingIndicatorBubble(assistantName: String = "Anu") {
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
                    color = AnuPrimary
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = AnuLavenderBg,
                    border = BorderStroke(0.5.dp, AnuBorder)
                ) {
                    Text(
                        text = "Thinking (ଭାବୁଛନ୍ତି...)",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = AnuPrimary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(
                    topStart = 4.dp,
                    topEnd = 16.dp,
                    bottomEnd = 16.dp,
                    bottomStart = 16.dp
                ),
                color = AnuCardSurface,
                border = BorderStroke(1.dp, AnuBorder),
                shadowElevation = 0.5.dp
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
                            .background(AnuPrimary)
                    )
                    Box(
                        modifier = Modifier
                            .offset(y = dot2Offset.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(AnuPrimary.copy(alpha = 0.85f))
                    )
                    Box(
                        modifier = Modifier
                            .offset(y = dot3Offset.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(AnuPrimary.copy(alpha = 0.7f))
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "$assistantName is preparing response...",
                        fontSize = 12.sp,
                        color = AnuTextMuted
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
    onClear: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    var copiedMsgId by remember { mutableStateOf<String?>(null) }
    var showConfirmClear by remember { mutableStateOf(false) }

    val filteredMessages = remember(messages, searchQuery) {
        val orderedMessages = messages.sortedBy { it.timestampMillis }
        if (searchQuery.isBlank()) orderedMessages
        else orderedMessages.filter { it.text.contains(searchQuery, ignoreCase = true) }
    }

    val timeFormatter = remember {
        SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault())
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = AnuCardSurface,
                border = BorderStroke(1.dp, AnuBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    // Header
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
                                    .background(AnuLavenderBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.History,
                                    contentDescription = null,
                                    tint = AnuPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Chat History (ଚାଟ୍ ଇତିହାସ)",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AnuTextDark
                                )
                                Text(
                                    text = "${messages.size} total messages in memory",
                                    fontSize = 11.5.sp,
                                    color = AnuTextMuted
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = AnuTextMuted)
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Search box
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = AnuBackground,
                        border = BorderStroke(1.dp, AnuBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = null,
                                tint = AnuTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text("Search conversation...", fontSize = 13.sp, color = AnuTextMuted)
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    textStyle = TextStyle(fontSize = 13.sp, color = AnuTextDark),
                                    singleLine = true,
                                    cursorBrush = SolidColor(AnuPrimary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(20.dp)) {
                                    Icon(Icons.Filled.Close, "Clear", tint = AnuTextMuted, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (filteredMessages.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (searchQuery.isBlank()) "No conversation history yet." else "No messages match '$searchQuery'",
                                fontSize = 13.sp,
                                color = AnuTextMuted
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
                            items(filteredMessages, key = { it.id }) { msg ->
                                val isUser = msg.role == ChatRole.USER
                                val clean = msg.text.removePrefix("You:").removePrefix("You :").trim()
                                val time = runCatching { timeFormatter.format(Date(msg.timestampMillis)) }.getOrDefault("")

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isUser) AnuLavenderBg.copy(alpha = 0.6f) else AnuBackground,
                                    border = BorderStroke(0.5.dp, AnuBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (isUser) AnuPrimary else AnuSecondary
                                                ) {
                                                    Text(
                                                        text = if (isUser) "You" else "$assistantName ✨",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Spacer(Modifier.width(6.dp))
                                                Text(text = time, fontSize = 10.sp, color = AnuTextMuted)
                                            }

                                            IconButton(
                                                onClick = {
                                                    clipboardManager.setText(AnnotatedString(clean))
                                                    copiedMsgId = msg.id
                                                },
                                                modifier = Modifier.size(24.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (copiedMsgId == msg.id) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                                                    contentDescription = "Copy",
                                                    tint = if (copiedMsgId == msg.id) AnuStatusGreen else AnuTextMuted,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = clean,
                                            fontSize = 13.sp,
                                            color = AnuTextDark,
                                            lineHeight = 18.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Bottom actions: Share & Clear
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (messages.isNotEmpty()) {
                                    val full = messages.joinToString("\n\n") { msg ->
                                        val who = if (msg.role == ChatRole.USER) "You" else assistantName
                                        val time = runCatching { timeFormatter.format(Date(msg.timestampMillis)) }.getOrDefault("")
                                        "[$who - $time]\n${msg.text}"
                                    }
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "$assistantName Chat History")
                                        putExtra(Intent.EXTRA_TEXT, full)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Chat History"))
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AnuBorder)
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = AnuPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("Export", fontSize = 12.5.sp, color = AnuPrimary)
                        }

                        Button(
                            onClick = { showConfirmClear = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFEE2E2))
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFFDC2626))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear All", fontSize = 12.5.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    if (showConfirmClear) {
        AlertDialog(
            onDismissRequest = { showConfirmClear = false },
            title = { Text("Clear Chat History?", color = AnuTextDark, fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to permanently clear all messages from private local storage? This cannot be undone.", color = AnuTextMuted) },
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
                    Text("Cancel", color = AnuTextDark)
                }
            },
            containerColor = AnuCardSurface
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
    state: ZoyaUiState,
    onToggleVision: () -> Unit,
    onSendVisionPrompt: (String) -> Unit,
    onAnalyzeFrame: (ByteArray, String, ((String) -> Unit)?) -> Unit
) {
    val context = LocalContext.current
    val settingsStore = remember { AnuSettingsStore.getInstance(context) }
    val assistantName = settingsStore.rememberAssistantName()
    val lifecycleOwner = LocalLifecycleOwner.current
    var cameraPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cameraPermissionGranted = it
    }

    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_BACK) }
    var isTorchOn by remember { mutableStateOf(false) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var autoSightEnabled by remember { mutableStateOf(false) }
    var visionPrompt by remember { mutableStateOf("") }
    var lastObservationTime by remember { mutableStateOf("") }

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var cameraControlRef by remember { mutableStateOf<CameraControl?>(null) }
    val cameraProviderRef = remember { mutableStateOf<ProcessCameraProvider?>(null) }

    fun captureAndAnalyze(promptText: String) {
        val pv = previewViewRef ?: return
        val bmp = pv.bitmap ?: return
        isAnalyzing = true
        val stream = ByteArrayOutputStream()
        val maxDim = 1024
        val scaled = if (bmp.width > maxDim || bmp.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        } else bmp
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, stream)
        val bytes = stream.toByteArray()
        onAnalyzeFrame(bytes, promptText) {
            isAnalyzing = false
            lastObservationTime = SimpleDateFormat("h:mm:ss a", Locale.getDefault()).format(Date())
        }
    }

    // Auto-Sight continuous observation loop
    LaunchedEffect(autoSightEnabled, state.isVisionActive, cameraPermissionGranted) {
        if (autoSightEnabled && state.isVisionActive && cameraPermissionGranted) {
            while (isActive && autoSightEnabled && state.isVisionActive) {
                delay(4500)
                if (!isAnalyzing && previewViewRef?.bitmap != null) {
                    captureAndAnalyze("Briefly describe what is directly in front of the camera in 1-2 natural sentences.")
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            try {
                cameraProviderRef.value?.unbindAll()
            } catch (_: Exception) {}
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (state.isVisionActive) AnuStatusGreen else Color(0xFFF59E0B))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$assistantName Real-World Vision",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = AnuTextDark,
                        letterSpacing = (-0.2).sp
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Live camera perception powered by Gemini 3.6 Flash",
                    fontSize = 11.5.sp,
                    color = AnuTextMuted
                )
            }

            // Auto-Sight toggle chip
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (autoSightEnabled) AnuPrimary else AnuLavenderBg,
                border = BorderStroke(1.dp, if (autoSightEnabled) AnuPrimary else AnuBorder),
                modifier = Modifier.clickable {
                    if (!cameraPermissionGranted) {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    } else {
                        autoSightEnabled = !autoSightEnabled
                        if (autoSightEnabled && !state.isVisionActive) {
                            onToggleVision()
                        }
                    }
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (autoSightEnabled) Icons.Filled.Visibility else Icons.Outlined.VisibilityOff,
                        contentDescription = null,
                        tint = if (autoSightEnabled) Color.White else AnuPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (autoSightEnabled) "Auto-Sight ON" else "Auto-Sight",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (autoSightEnabled) Color.White else AnuPrimary
                    )
                }
            }
        }

        // Live Vision Camera Viewport Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
                .clip(RoundedCornerShape(22.dp))
                .border(BorderStroke(1.dp, AnuBorder), RoundedCornerShape(22.dp))
                .background(Color(0xFF0F172A)),
            contentAlignment = Alignment.Center
        ) {
            if (cameraPermissionGranted && state.isVisionActive) {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            previewViewRef = this
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                try {
                                    val cameraProvider = cameraProviderFuture.get()
                                    cameraProviderRef.value = cameraProvider
                                    val preview = Preview.Builder().build().also {
                                        it.setSurfaceProvider(surfaceProvider)
                                    }
                                    val cameraSelector = CameraSelector.Builder()
                                        .requireLensFacing(lensFacing)
                                        .build()
                                    cameraProvider.unbindAll()
                                    val camera = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
                                    cameraControlRef = camera.cameraControl
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                        }
                    },
                    update = {
                        previewViewRef = it
                    },
                    onRelease = {
                        try {
                            cameraProviderRef.value?.unbindAll()
                        } catch (_: Exception) {}
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Top Controls Overlay over camera viewfinder
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // "● LIVE EYES" badge
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xCC0F172A),
                        border = BorderStroke(1.dp, Color(0x40FFFFFF))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF10B981))
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "LIVE CAMERA",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }

                    // Camera tools: Lens Flip & Torch
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Torch button
                        Surface(
                            shape = CircleShape,
                            color = if (isTorchOn) AnuPrimary else Color(0xCC0F172A),
                            border = BorderStroke(1.dp, Color(0x40FFFFFF)),
                            modifier = Modifier
                                .size(36.dp)
                                .clickable {
                                    val next = !isTorchOn
                                    isTorchOn = next
                                    cameraControlRef?.enableTorch(next)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isTorchOn) Icons.Filled.FlashOn else Icons.Outlined.FlashOff,
                                    contentDescription = "Flashlight",
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }

                        // Switch Camera Lens button
                        Surface(
                            shape = CircleShape,
                            color = Color(0xCC0F172A),
                            border = BorderStroke(1.dp, Color(0x40FFFFFF)),
                            modifier = Modifier
                                .size(36.dp)
                                .clickable {
                                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                        CameraSelector.LENS_FACING_FRONT
                                    } else {
                                        CameraSelector.LENS_FACING_BACK
                                    }
                                    try {
                                        val cameraProvider = cameraProviderRef.value
                                        if (cameraProvider != null) {
                                            val preview = Preview.Builder().build().also {
                                                previewViewRef?.surfaceProvider?.let { sp -> it.setSurfaceProvider(sp) }
                                            }
                                            val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                                            cameraProvider.unbindAll()
                                            val camera = cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
                                            cameraControlRef = camera.cameraControl
                                        }
                                    } catch (e: Exception) {
                                        e.printStackTrace()
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.FlipCameraAndroid,
                                    contentDescription = "Switch Camera",
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }
                }

                // Viewfinder Reticle / Corner Brackets
                Canvas(modifier = Modifier.size(200.dp, 160.dp)) {
                    val strokeW = 3.dp.toPx()
                    val bracketLen = 24.dp.toPx()
                    val bracketColor = Color(0xCC6C38FF)

                    // Top-Left bracket
                    drawLine(bracketColor, Offset(0f, 0f), Offset(bracketLen, 0f), strokeW)
                    drawLine(bracketColor, Offset(0f, 0f), Offset(0f, bracketLen), strokeW)

                    // Top-Right bracket
                    drawLine(bracketColor, Offset(size.width, 0f), Offset(size.width - bracketLen, 0f), strokeW)
                    drawLine(bracketColor, Offset(size.width, 0f), Offset(size.width, bracketLen), strokeW)

                    // Bottom-Left bracket
                    drawLine(bracketColor, Offset(0f, size.height), Offset(bracketLen, size.height), strokeW)
                    drawLine(bracketColor, Offset(0f, size.height), Offset(0f, size.height - bracketLen), strokeW)

                    // Bottom-Right bracket
                    drawLine(bracketColor, Offset(size.width, size.height), Offset(size.width - bracketLen, size.height), strokeW)
                    drawLine(bracketColor, Offset(size.width, size.height), Offset(size.width, size.height - bracketLen), strokeW)
                }

                // Laser Scanning Line Animation when analyzing
                if (isAnalyzing) {
                    val infiniteTransition = rememberInfiniteTransition(label = "scanner")
                    val scanProgress by infiniteTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(1400, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "scanLine"
                    )

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val y = size.height * scanProgress
                        drawLine(
                            color = Color(0xFF6C38FF),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 3.dp.toPx()
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xEE0F172A),
                        border = BorderStroke(1.dp, AnuPrimary),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = AnuPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "$assistantName is looking with her eyes...",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }

                // Floating Look Button at the bottom of the camera card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = AnuPrimary,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                        .clickable {
                            captureAndAnalyze("Describe what is directly in front of the camera in detail as if you are looking with your own eyes.")
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Camera,
                            contentDescription = "Look Now",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "📸 Look with $assistantName's Eyes (ଏବେ ଦେଖନ୍ତୁ)",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            } else if (!cameraPermissionGranted) {
                // Camera Permission Needed state
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0x336C38FF),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = null,
                                tint = AnuSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Camera Access Needed",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "To allow $assistantName to see the real world with her own eyes, grant camera permission.",
                        fontSize = 12.5.sp,
                        color = Color(0xFF94A3B8),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = AnuPrimary),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Grant Camera Permission", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                // Camera Standby state
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0x226C38FF),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Visibility,
                                contentDescription = null,
                                tint = AnuSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "$assistantName Vision is in Standby",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Tap 'Start Vision' to open the live camera and let $assistantName look at your real surroundings.",
                        fontSize = 12.5.sp,
                        color = Color(0xFF94A3B8),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 17.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = { onToggleVision() },
                        colors = ButtonDefaults.buttonColors(containerColor = AnuPrimary),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("▶ Open $assistantName's Eyes", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Observation Card: "Anu is seeing..."
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AnuCardSurface,
            border = BorderStroke(1.dp, AnuBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Visibility,
                            contentDescription = null,
                            tint = AnuPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "$assistantName is seeing...",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = AnuPrimary
                        )
                    }

                    if (lastObservationTime.isNotBlank()) {
                        Text(
                            text = lastObservationTime,
                            fontSize = 11.sp,
                            color = AnuTextMuted
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val descriptionText = when {
                    isAnalyzing -> "Looking closely through the camera and analyzing the real world with Gemini..."
                    state.visionDescription.isNotBlank() -> state.visionDescription
                    state.isVisionActive -> "Camera is active! Point at any object, document, or room and tap 'Look with $assistantName's Eyes' below."
                    else -> "Start vision to let $assistantName look at your surroundings with her own eyes."
                }
                Text(
                    text = descriptionText,
                    fontSize = 14.sp,
                    color = AnuTextDark,
                    lineHeight = 21.sp
                )
                Spacer(Modifier.height(12.dp))

                // Waveform bars
                AnuWaveformVisualizer(active = state.isVisionActive)
            }
        }

        Spacer(Modifier.height(12.dp))

        // Quick Action Chips
        Text(
            text = "Ask $assistantName about what she sees:",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = AnuTextMuted,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AnuCardSurface,
                border = BorderStroke(1.dp, AnuBorder),
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        captureAndAnalyze("What objects and items do you see in front of the camera? Name and describe them.")
                    }
            ) {
                Text(
                    text = "📦 What is this?",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = AnuPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AnuCardSurface,
                border = BorderStroke(1.dp, AnuBorder),
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        captureAndAnalyze("Read all visible text, letters, or numbers in the camera frame clearly (OCR).")
                    }
            ) {
                Text(
                    text = "📝 Read text (OCR)",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = AnuPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AnuCardSurface,
                border = BorderStroke(1.dp, AnuBorder),
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        captureAndAnalyze("Describe the surrounding environment, lighting, room, and scene in detail.")
                    }
            ) {
                Text(
                    text = "🏠 Describe scene",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = AnuPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Input Pill: "Ask Anu about what you see..."
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = AnuCardSurface,
            border = BorderStroke(1.dp, AnuBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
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
                            text = "Ask $assistantName about what you see...",
                            fontSize = 13.sp,
                            color = AnuTextMuted
                        )
                    }
                    BasicTextField(
                        value = visionPrompt,
                        onValueChange = { visionPrompt = it },
                        textStyle = TextStyle(fontSize = 13.sp, color = AnuTextDark),
                        singleLine = true,
                        cursorBrush = SolidColor(AnuPrimary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (visionPrompt.isNotBlank()) {
                                val p = visionPrompt
                                visionPrompt = ""
                                captureAndAnalyze(p)
                            }
                        }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(AnuPrimary)
                        .clickable {
                            if (visionPrompt.isNotBlank()) {
                                val p = visionPrompt
                                visionPrompt = ""
                                captureAndAnalyze(p)
                            } else {
                                captureAndAnalyze("Describe what is in front of the camera in detail.")
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (visionPrompt.isNotBlank()) Icons.Filled.Send else Icons.Filled.Camera,
                        contentDescription = "Action",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Full-Width Purple Action Button: "■ Stop vision" / "▶ Start vision"
        val isVisionOn = state.isVisionActive
        Button(
            onClick = {
                if (!isVisionOn && !cameraPermissionGranted) {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
                onToggleVision()
            },
            colors = ButtonDefaults.buttonColors(containerColor = AnuPrimary),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = if (isVisionOn) "■  Stop vision (କ୍ୟାମେରା ବନ୍ଦ)" else "▶  Start vision (ଆଖି ଖୋଲନ୍ତୁ)",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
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
    var showAddDialog by remember { mutableStateOf(false) }
    var newTaskTitle by remember { mutableStateOf("") }
    var newTaskTime by remember { mutableStateOf("7:00 PM") }
    var showMenu by remember { mutableStateOf(false) }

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
                    color = AnuTextDark,
                    letterSpacing = (-0.2).sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "Your reminders and scheduled actions.",
                    fontSize = 12.sp,
                    color = AnuTextMuted
                )
            }

            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Filled.MoreVert, "More", tint = AnuTextDark)
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    modifier = Modifier.background(AnuCardSurface)
                ) {
                    DropdownMenuItem(
                        text = { Text("Add new task", color = AnuTextDark) },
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
            shape = RoundedCornerShape(20.dp),
            color = Color.Transparent,
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 4.dp,
                    shape = RoundedCornerShape(20.dp),
                    ambientColor = AnuPrimary,
                    spotColor = AnuPrimary
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFF6C38FF),
                                Color(0xFF9D5CFF)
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
                    shape = RoundedCornerShape(14.dp),
                    color = AnuCardSurface,
                    border = BorderStroke(1.dp, AnuBorder),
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
                                    color = if (task.isCompleted) AnuPrimary else Color(0xFF94A3B8),
                                    shape = CircleShape
                                )
                                .background(if (task.isCompleted) AnuPrimary else Color.Transparent),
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
                            color = if (task.isCompleted) AnuTextMuted else AnuTextDark,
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
                                tint = AnuTextMuted,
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
            colors = ButtonDefaults.buttonColors(containerColor = AnuPrimary),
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
            title = { Text("New Task", fontWeight = FontWeight.Bold, color = AnuTextDark) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newTaskTitle,
                        onValueChange = { newTaskTitle = it },
                        label = { Text("Task Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    var showTimePickerDialog by remember { mutableStateOf(false) }

                    OutlinedTextField(
                        value = newTaskTime,
                        onValueChange = { newTaskTime = it },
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
                                    newTaskTime = String.format(Locale.US, "%d:%02d %s", h, cal.get(Calendar.MINUTE), ampm)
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
                                newTaskTime = String.format(Locale.US, "%d:%02d %s", h12, minute, ampm)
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
                            showAddDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AnuPrimary)
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel", color = AnuTextMuted)
                }
            },
            containerColor = AnuCardSurface
        )
    }
}

// -------------------------------------------------------------
// 5. SETTINGS SCREEN
// -------------------------------------------------------------

@Composable
fun AnuSettingsScreen(
    state: ZoyaUiState,
    onSelectLanguage: (ZoyaLanguage) -> Unit,
    onClearMemory: () -> Unit,
    onOpenControlCenter: () -> Unit
) {
    com.ghaniram.zoya.settings.AnuSettingsContainerScreen(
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
