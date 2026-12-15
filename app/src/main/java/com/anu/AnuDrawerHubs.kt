package com.anu

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anu.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.Inet4Address
import java.net.NetworkInterface

@Composable
internal fun AnuMemoriesManagerDialog(
    assistantName: String,
    memories: List<String>,
    onAddMemory: (String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onClearAll: () -> Unit,
    onAskInChat: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var newFact by remember { mutableStateOf("") }
    val filtered = remember(memories, search) {
        if (search.isBlank()) memories else memories.filter { it.contains(search.trim(), ignoreCase = true) }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp),
            shape = RoundedCornerShape(28.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f))
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("$assistantName Memories", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("${memories.size} saved facts stored locally", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search memories...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = colors.accentPrimary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newFact,
                        onValueChange = { newFact = it },
                        placeholder = { Text("Teach a new fact...") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val clean = newFact.trim()
                            if (clean.isNotBlank()) {
                                onAddMemory(clean)
                                newFact = ""
                                Toast.makeText(context, "Saved to Memory", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, "Add", tint = Color.White)
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = if (memories.isEmpty()) "No saved memories yet. Tell $assistantName what to remember or add above." else "No matching memories found.",
                                fontSize = 12.5.sp,
                                color = colors.textSecondary,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        items(filtered) { fact ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.inputBackground,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = fact,
                                        fontSize = 13.sp,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            onAskInChat("Recall this memory and help me use it: $fact")
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(Icons.Rounded.ChatBubbleOutline, "Discuss", tint = colors.accentPrimary, modifier = Modifier.size(17.dp))
                                    }
                                    IconButton(onClick = { onDeleteMemory(fact) }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, "Delete memory", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                if (memories.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { onAskInChat("Summarize everything you remember about me cleanly.") }
                        ) {
                            Text("Summarize in Chat", color = colors.accentPrimary, fontSize = 12.5.sp)
                        }
                        TextButton(
                            onClick = {
                                onClearAll()
                                Toast.makeText(context, "All memories cleared", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Clear all", color = Color(0xFFEF4444), fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnuMarketsHubDialog(
    assistantName: String,
    store: AnuSettingsStore,
    onAskChat: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var customQuery by remember { mutableStateOf(store.marketsDraftQuery) }
    var aiBrief by remember { mutableStateOf("") }
    var loadingBrief by remember { mutableStateOf(false) }

    val marketItems = remember {
        listOf(
            Triple("Nifty 50 Index", "Give a clear Nifty 50 overview, market factors & key levels to watch.", "https://www.google.com/finance/quote/NIFTY_50:INDEXNSE"),
            Triple("BSE Sensex", "Explain today's BSE Sensex sentiment and sector movers.", "https://www.google.com/finance/quote/SENSEX:INDEXBOM"),
            Triple("Gold & Silver India", "Explain Gold & Silver price trend drivers in India (MCX).", "https://www.google.com/search?q=gold+rate+india+today"),
            Triple("USD / INR Forex", "Explain USD to INR rate factors and recent movement.", "https://www.google.com/finance/quote/USD-INR"),
            Triple("Bitcoin (BTC/INR)", "Give a clean Bitcoin market sentiment and trend summary.", "https://www.google.com/finance/quote/BTC-INR")
        )
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Markets Workspace", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Live Finance charts, AI research & custom stocks", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                OutlinedTextField(
                    value = customQuery,
                    onValueChange = {
                        customQuery = it
                        store.marketsDraftQuery = it
                    },
                    label = { Text("Search Stock / Crypto / Asset") },
                    placeholder = { Text("e.g., RELIANCE, TATAMOTORS, Nifty 50, Gold") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val q = customQuery.trim().ifBlank { "Indian stock market Nifty 50 Sensex today" }
                            onOpenUrl("https://www.google.com/search?q=${Uri.encode(q)}")
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("Open Live Quote", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            val q = customQuery.trim().ifBlank { "Nifty 50, Sensex & Gold quick summary" }
                            val key = store.customGeminiKey.trim()
                            if (key.isBlank()) {
                                Toast.makeText(context, "Add Gemini API key in Settings -> Personal", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            loadingBrief = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    AnuTextChatClient.generateReply(
                                        apiKey = key,
                                        systemInstruction = "You are $assistantName, a helpful market research assistant. Note that live prices should be verified on the live chart and do not invent current price ticks.",
                                        history = emptyList(),
                                        latestUserPrompt = "Provide a concise market research breakdown, key drivers, and risk factors for: $q",
                                        tools = JSONArray(),
                                        executeTool = { _, _ -> "" }
                                    )
                                }
                                loadingBrief = false
                                aiBrief = res.getOrElse { "Error: ${it.message}" }
                            }
                        },
                        enabled = !loadingBrief,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text(if (loadingBrief) "Analyzing..." else "AI Market Brief", fontSize = 12.sp, color = Color.White)
                    }
                }

                if (aiBrief.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(aiBrief, fontSize = 12.5.sp, color = colors.textPrimary, lineHeight = 18.sp)
                            TextButton(
                                onClick = {
                                    onAskChat("Let's discuss this market brief:\n$aiBrief")
                                },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("Continue in Chat", color = colors.accentPrimary, fontSize = 11.5.sp)
                            }
                        }
                    }
                }

                marketItems.forEach { (title, query, url) ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenUrl(url) },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("Live Chart", fontSize = 11.5.sp)
                                }
                                Button(
                                    onClick = { onAskChat(query) },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f).height(34.dp)
                                ) {
                                    Text("Ask $assistantName", fontSize = 11.5.sp, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnuNotificationsHubDialog(
    store: AnuSettingsStore,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val version by store.stateVersion.collectAsState()
    val hasListener = remember(version) { AnuCapabilityManager.hasNotificationAccess(context) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val activeNotifications = remember(refreshTick, hasListener) {
        if (hasListener) AnuNotificationListenerService.instance?.getNotifications().orEmpty() else emptyList()
    }
    val touchLogs = remember(version) { store.getTouchGuardLogs().take(5) }
    val morningSummary = remember(version) { if (store.morningBriefingEnabled) store.morningBriefingTime else "OFF" }
    val eveningSummary = remember(version) { if (store.eveningRecapEnabled) store.eveningRecapTime else "OFF" }
    var replyTargetKey by remember { mutableStateOf<String?>(null) }
    var replyDraft by remember { mutableStateOf("") }
    var checkingUpdate by remember { mutableStateOf(false) }
    var showUpdaterDialog by remember { mutableStateOf(false) }
    val remoteRelease by AnuUpdateManager.latestRelease.collectAsState()
    val scope = rememberCoroutineScope()
    val savedUpdateBuild = remember(version) { store.latestRemoteBuild }
    val savedUpdateTag = remember(version) { store.latestRemoteTag }
    val savedChangelog = remember(version) { store.latestChangelog }
    val effectiveBuild = remoteRelease?.buildNumber ?: savedUpdateBuild
    val effectiveTag = remoteRelease?.tagName ?: savedUpdateTag
    val effectiveNotes = remoteRelease?.changelog?.takeIf { it.isNotBlank() } ?: savedChangelog
    val hasNewUpdate = effectiveBuild > BuildConfig.CI_BUILD_NUMBER && effectiveTag.isNotBlank()

    LaunchedEffect(Unit) {
        if (remoteRelease == null) {
            checkingUpdate = true
            AnuUpdateManager.checkForUpdates(context, force = false, notifySystem = false)
            checkingUpdate = false
        }
    }

    if (showUpdaterDialog) {
        AnuAppUpdateDialog(store = store, onClose = { showUpdaterDialog = false })
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Notifications & Alerts", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Live notifications, quick reply & security alerts", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    Row {
                        IconButton(onClick = { refreshTick++ }) {
                            Icon(Icons.Rounded.Refresh, "Refresh", tint = colors.accentPrimary)
                        }
                        IconButton(onClick = onClose) {
                            Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.inputBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (hasListener) "Notification Access: Allowed" else "Notification Access: Off",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasListener) Color(0xFF10B981) else colors.textPrimary
                        )
                        Text(
                            text = "Morning Briefing: $morningSummary • Evening Recap: $eveningSummary",
                            fontSize = 11.5.sp,
                            color = colors.textSecondary
                        )
                        Button(
                            onClick = { AnuCapabilityManager.openNotificationAccess(context) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                            modifier = Modifier.fillMaxWidth().height(38.dp)
                        ) {
                            Text(if (hasListener) "Manage Notification Access" else "Allow Notification Access", fontSize = 12.sp, color = Color.White)
                        }
                    }
                }

                // GitHub App Update & Feature Changelog Banner inside Notifications
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (hasNewUpdate) colors.accentPrimary.copy(alpha = 0.12f) else colors.inputBackground,
                    border = BorderStroke(1.dp, if (hasNewUpdate) colors.accentPrimary else colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (hasNewUpdate) "🚀 App Update Available ($effectiveTag)" else "✅ App Version: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.CI_BUILD_NUMBER})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (hasNewUpdate) colors.accentPrimary else colors.textPrimary
                            )
                        }
                        if (checkingUpdate) {
                            Text("Checking GitHub releases for new features...", fontSize = 11.5.sp, color = colors.textSecondary)
                        } else if (effectiveNotes.isNotBlank()) {
                            Text(
                                text = effectiveNotes,
                                fontSize = 11.5.sp,
                                color = colors.textPrimary,
                                maxLines = 8,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 16.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    checkingUpdate = true
                                    scope.launch {
                                        AnuUpdateManager.checkForUpdates(context, force = true, notifySystem = false)
                                        checkingUpdate = false
                                    }
                                },
                                enabled = !checkingUpdate,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).height(34.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) { Text(if (checkingUpdate) "Checking..." else "Check GitHub", fontSize = 11.sp) }

                            Button(
                                onClick = { showUpdaterDialog = true },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                modifier = Modifier.weight(1.2f).height(34.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Text(if (hasNewUpdate) "Update & Changes" else "Open Updater", fontSize = 11.sp, color = Color.White)
                            }
                        }
                    }
                }

                Text("Live Active Notifications (${activeNotifications.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                if (!hasListener) {
                    Text("Turn ON Notification Access above to read and reply to notifications from here.", fontSize = 12.sp, color = colors.textSecondary)
                } else if (activeNotifications.isEmpty()) {
                    Text("No active notifications right now.", fontSize = 12.sp, color = colors.textSecondary)
                } else {
                    activeNotifications.take(15).forEach { n ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.inputBackground,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(n.title.ifBlank { n.packageName }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (n.text.isNotBlank()) {
                                    Text(n.text, fontSize = 12.sp, color = colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        val msg = AnuNotificationListenerService.instance?.openNotification(n.title.ifBlank { n.packageName }) ?: "Unavailable"
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }) { Text("Open", fontSize = 11.5.sp) }
                                    TextButton(onClick = {
                                        AnuNotificationListenerService.instance?.dismiss(n.packageName)
                                        refreshTick++
                                    }) { Text("Dismiss", fontSize = 11.5.sp, color = Color(0xFFEF4444)) }
                                    if (n.hasReply) {
                                        TextButton(onClick = {
                                            replyTargetKey = if (replyTargetKey == n.key) null else n.key
                                            replyDraft = ""
                                        }) { Text("Reply", fontSize = 11.5.sp, color = colors.accentPrimary) }
                                    }
                                }
                                if (replyTargetKey == n.key) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = replyDraft,
                                            onValueChange = { replyDraft = it },
                                            placeholder = { Text("Type quick reply...") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                if (replyDraft.isNotBlank()) {
                                                    val res = AnuNotificationListenerService.instance?.replyToNotificationByKey(n.key, replyDraft.trim()) ?: "Unavailable"
                                                    Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
                                                    replyTargetKey = null
                                                    replyDraft = ""
                                                    refreshTick++
                                                }
                                            },
                                            shape = CircleShape,
                                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                                        ) { Text("Send", fontSize = 11.5.sp, color = Color.White) }
                                    }
                                }
                            }
                        }
                    }
                }

                Text("Recent Touch Guard Security Logs", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                if (touchLogs.isEmpty()) {
                    Text("No security alerts triggered recently.", fontSize = 12.sp, color = colors.textSecondary)
                } else {
                    touchLogs.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.inputBackground,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(entry, fontSize = 12.sp, color = colors.textPrimary, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnuRulesManagerDialog(
    assistantName: String,
    store: AnuSettingsStore,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val version by store.stateVersion.collectAsState()
    val rules = remember(version) { store.getCustomRules() }
    val enabledSkillsCount = remember(version) { store.enabledSkills.size }
    var newRuleText by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("$assistantName Rules", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Active rules shape every voice & chat response", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                // Core active guardrails summary
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.inputBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Built-in System Rules (Active)", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.accentPrimary)
                        Text("• Verified Contacts confirmation before placing calls", fontSize = 11.5.sp, color = colors.textSecondary)
                        Text("• Background silent web browsing (never steals screen)", fontSize = 11.5.sp, color = colors.textSecondary)
                        Text("• India Standard Time (IST) clock & calendar sync", fontSize = 11.5.sp, color = colors.textSecondary)
                        Text("• $enabledSkillsCount enabled Skills active in prompt context", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                }

                // Add custom rule
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newRuleText,
                        onValueChange = { newRuleText = it },
                        placeholder = { Text("Add a rule (e.g., Answer in 2 lines)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val clean = newRuleText.trim()
                            if (clean.isNotBlank()) {
                                store.addCustomRule(clean)
                                newRuleText = ""
                                AnuSessionManager.onSettingsUpdated()
                                Toast.makeText(context, "Rule added to $assistantName", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, "Add rule", tint = Color.White)
                    }
                }

                Text("Your Custom Rules (${rules.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                if (rules.isEmpty()) {
                    Text("No custom rules added yet. Add personal rules above and $assistantName will follow them automatically.", fontSize = 12.sp, color = colors.textSecondary)
                } else {
                    rules.forEach { (ruleText, enabled) ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.inputBackground,
                            border = BorderStroke(1.dp, if (enabled) colors.accentPrimary.copy(alpha = 0.25f) else colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = {
                                        store.toggleCustomRule(ruleText)
                                        AnuSessionManager.onSettingsUpdated()
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(ruleText, fontSize = 13.sp, color = colors.textPrimary, modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        store.deleteCustomRule(ruleText)
                                        AnuSessionManager.onSettingsUpdated()
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, "Delete rule", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnuPcPhoneHubDialog(
    store: AnuSettingsStore,
    onOpenControlCenter: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val localIp = remember { resolveLocalIpv4Address() }
    var githubRepo by remember { mutableStateOf(store.githubDefaultRepo) }
    var githubStatus by remember { mutableStateOf("") }
    var checkingGithub by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("PC ↔ Phone Hub", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Wireless ADB, GitHub Sync & Control Center", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                // Wireless ADB Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.inputBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Wireless Debugging (ADB)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Device IP: ${localIp ?: "Connect Wi-Fi to view local IP"}", fontSize = 12.sp, color = colors.textSecondary)
                        val adbCmd = if (localIp != null) "adb connect $localIp:5555" else "adb devices"
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(adbCmd))
                                    Toast.makeText(context, "Copied: $adbCmd", Toast.LENGTH_SHORT).show()
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Copy ADB Cmd", fontSize = 11.5.sp)
                            }
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }.onFailure {
                                        Toast.makeText(context, "Enable Developer Options in Android Settings first", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Developer Settings", fontSize = 11.5.sp, color = Color.White)
                            }
                        }
                    }
                }

                // GitHub Sync Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.inputBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("GitHub PC ↔ Phone Code Sync", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        OutlinedTextField(
                            value = githubRepo,
                            onValueChange = {
                                githubRepo = it
                                store.githubDefaultRepo = it
                            },
                            label = { Text("Default Repo (owner/repo)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val clean = githubRepo.trim().ifBlank { "ghaniramsoren9-dotcom/Anu" }
                                    onOpenInBrowser("https://github.com/$clean")
                                    onClose()
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Open Repo", fontSize = 11.5.sp)
                            }
                            Button(
                                onClick = {
                                    checkingGithub = true
                                    scope.launch {
                                        val (ok, msg) = withContext(Dispatchers.IO) {
                                            GitHubConnectorClient.testConnection(store.githubToken)
                                        }
                                        checkingGithub = false
                                        githubStatus = if (ok) "✅ $msg" else "❌ $msg"
                                    }
                                },
                                enabled = !checkingGithub,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (checkingGithub) "Checking..." else "Test GitHub", fontSize = 11.5.sp, color = Color.White)
                            }
                        }
                        if (githubStatus.isNotBlank()) {
                            Text(githubStatus, fontSize = 12.sp, color = colors.textPrimary)
                        }
                    }
                }

                // Device Control Center & Diagnostics
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.inputBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Device Control & Diagnostics", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onClose()
                                    onOpenControlCenter()
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Control Center", fontSize = 12.sp, color = Color.White)
                            }
                            OutlinedButton(
                                onClick = {
                                    onClose()
                                    context.startActivity(Intent(context, CapabilityDiagnosticsActivity::class.java))
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Diagnostics", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnuPrivacyVaultDialog(
    assistantName: String,
    memoriesCount: Int,
    chatsCount: Int,
    store: AnuSettingsStore,
    onClearChat: () -> Unit,
    onClearMemories: () -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val version by store.stateVersion.collectAsState()
    val docsCount = remember { AnuDocumentStore.list(context).size }
    val photosCount = remember(version) { store.getTouchGuardPhotoEntries().size }

    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Privacy & Data Vault", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                Text(
                    text = "All chats, memories, uploaded documents, drafts, and Touch Guard intruder captures stay privately on your phone. Queries go directly to Gemini using your personal API key.",
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    lineHeight = 17.sp
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.inputBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("• Saved Memories: $memoriesCount", fontSize = 12.5.sp, color = colors.textPrimary)
                        Text("• Chat Messages: $chatsCount", fontSize = 12.5.sp, color = colors.textPrimary)
                        Text("• Uploaded Documents: $docsCount", fontSize = 12.5.sp, color = colors.textPrimary)
                        Text("• Intruder Photos: $photosCount", fontSize = 12.5.sp, color = colors.textPrimary)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            onClearChat()
                            Toast.makeText(context, "Chats cleared", Toast.LENGTH_SHORT).show()
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) { Text("Clear Chats", fontSize = 11.5.sp, color = Color(0xFFEF4444)) }
                    OutlinedButton(
                        onClick = {
                            onClearMemories()
                            Toast.makeText(context, "Memories cleared", Toast.LENGTH_SHORT).show()
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) { Text("Clear Memory", fontSize = 11.5.sp, color = Color(0xFFEF4444)) }
                }

                if (photosCount > 0) {
                    OutlinedButton(
                        onClick = {
                            store.clearTouchGuardPhotos()
                            Toast.makeText(context, "Intruder photos deleted", Toast.LENGTH_SHORT).show()
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Delete Intruder Photos", fontSize = 12.sp, color = Color(0xFFEF4444)) }
                }

                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            )
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Android App Permissions", fontSize = 12.sp, color = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun AnuUpgradeTierDialog(
    assistantName: String,
    store: AnuSettingsStore,
    onOpenSettingsTab: () -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val version by store.stateVersion.collectAsState()
    val hasKey = remember(version) { store.customGeminiKey.isNotBlank() }
    var selectedModelOrder by remember(version) { mutableStateOf(store.codingModelsOrder) }

    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = colors.cardBackground,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("$assistantName Pro Capabilities", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text(if (hasKey) "BYOK Gemini Active • All features unlocked" else "Add Gemini API key to unlock AI engines", fontSize = 11.5.sp, color = if (hasKey) Color(0xFF10B981) else colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.inputBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(
                            "Live Camera Vision + OCR + Translate + QR",
                            "Background Built-in Browser + AI Page Summary",
                            "YouTube Creator Studio (Odia/Hindi/English)",
                            "Touch Guard Stealth Camera & Voice Guardian",
                            "Daily IST Morning Briefing & Evening Recap"
                        ).forEach { feat ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = colors.accentPrimary, modifier = Modifier.size(15.dp))
                                Text(feat, fontSize = 12.sp, color = colors.textPrimary)
                            }
                        }
                    }
                }

                Text("Primary Text/Studio Model Priority", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                listOf("gemini-3.8-flash", "gemini-2.5-flash", "gemini-2.5-pro").forEach { model ->
                    val active = selectedModelOrder.startsWith(model, ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) colors.accentPrimary.copy(alpha = 0.14f) else colors.inputBackground,
                        border = BorderStroke(1.dp, if (active) colors.accentPrimary else colors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedModelOrder = model
                                store.codingModelsOrder = model
                            }
                    ) {
                        Text(
                            text = if (active) "✓ $model (Active Priority)" else model,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) colors.accentPrimary else colors.textPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        onClose()
                        onOpenSettingsTab()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (hasKey) "Open API & Settings" else "Add Gemini API Key in Settings", fontSize = 12.5.sp, color = Color.White)
                }
            }
        }
    }
}

private fun resolveLocalIpv4Address(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().forEach { ni ->
        if (!ni.isUp || ni.isLoopback) return@forEach
        ni.inetAddresses.toList().forEach { addr ->
            if (!addr.isLoopbackAddress && addr is Inet4Address) {
                return@runCatching addr.hostAddress
            }
        }
    }
    null
}.getOrNull()
