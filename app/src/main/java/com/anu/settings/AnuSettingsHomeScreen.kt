package com.anu.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anu.AnuAppUpdateDialog
import com.anu.AnuBrowserBridge
import com.anu.AnuSettingsStore
import com.anu.BuildConfig
import com.anu.ui.theme.LocalAnuColors

private data class SettingsSearchEntry(
    val title: String,
    val subtitle: String,
    val category: String,
    val keywords: String,
    val icon: ImageVector,
    val destination: SettingsScreenDestination? = null,
    val onCustomClick: (() -> Unit)? = null
)

/**
 * Cleanly redesigned Main Settings Screen with live search bar, quick shortcuts,
 * grouped sections, and integrated Memories management.
 */
@Composable
fun AnuSettingsHomeScreen(
    store: AnuSettingsStore,
    listState: androidx.compose.foundation.lazy.LazyListState,
    memoriesCount: Int = 0,
    onNavigate: (SettingsScreenDestination) -> Unit
) {
    val colors = LocalAnuColors.current
    val settingsVersion by store.stateVersion.collectAsState()
    val assistantName = store.rememberAssistantName()
    val orbLabel = store.rememberOrbLabel()
    val userName = store.rememberUserName()
    var searchQuery by remember { mutableStateOf("") }
    var showAppUpdateDialog by remember { mutableStateOf(false) }

    if (showAppUpdateDialog) {
        AnuAppUpdateDialog(store = store, onClose = { showAppUpdateDialog = false })
    }

    val searchCatalog = remember(assistantName, memoriesCount) {
        listOf(
            SettingsSearchEntry("Personal", "Name, API keys, music & YouTube", "Account", "profile api key gemini youtube name", Icons.Outlined.AccountCircle, SettingsScreenDestination.PERSONAL),
            SettingsSearchEntry("Memories", "$memoriesCount saved facts & personal memory", "Memory & Data", "memory remember forget history database", Icons.Outlined.Bookmarks, SettingsScreenDestination.MEMORY),
            SettingsSearchEntry("Backup & Restore", "Export or import memories and chats", "Memory & Data", "backup export restore json file", Icons.Outlined.CloudSync, SettingsScreenDestination.BACKUP_RESTORE),
            SettingsSearchEntry("$assistantName Assistant", "Persona, girlfriend mode, voice & language", "Assistant", "assistant persona girlfriend voice language wake word", Icons.Outlined.GraphicEq, SettingsScreenDestination.ASSISTANT_ANU),
            SettingsSearchEntry("Voice", "Select voice speaker & preview", "Assistant", "voice speaker tone audio pitch", Icons.Outlined.SpatialAudioOff, SettingsScreenDestination.VOICE_PICKER),
            SettingsSearchEntry("Skills", "Playbooks & built-in AI skills", "Assistant", "skills automation tools plugins", Icons.Outlined.AutoAwesome, SettingsScreenDestination.SKILLS),
            SettingsSearchEntry("Sub-agents", "Coding models & background helpers", "Assistant", "sub agents coding models", Icons.Outlined.GridView, SettingsScreenDestination.SUB_AGENTS),
            SettingsSearchEntry("Built-in Browser", "Open & read web pages right inside $assistantName", "Assistant", "browser web search google url", Icons.Outlined.Language, onCustomClick = { AnuBrowserBridge.open() }),
            SettingsSearchEntry("Theme", "Presets, colours, fonts, surface & corners", "Look & Feel", "theme dark light surface flat glass soft clay font typeface corners", Icons.Outlined.Palette, SettingsScreenDestination.THEME_CUSTOMIZATION),
            SettingsSearchEntry("Appearance", "Orb style, colour & floating size", "Look & Feel", "orb nova jarvis size colour glowing", Icons.Outlined.Adjust, SettingsScreenDestination.APPEARANCE_ORB),
            SettingsSearchEntry("Behaviour", "Floating orb, edge glow, echo guard & boot", "Look & Feel", "floating orb edge glow echo guard screen vision boot", Icons.Outlined.SettingsSuggest, SettingsScreenDestination.BEHAVIOUR),
            SettingsSearchEntry("Typing", "Human-paced typing & editor rules", "Look & Feel", "typing speed code editor paste", Icons.Outlined.EditNote, SettingsScreenDestination.TYPING),
            SettingsSearchEntry("Voice Guardian", "Owner voiceprint lock & verification", "Safety & Access", "voice guardian away lock biometric", Icons.Outlined.Shield, SettingsScreenDestination.VOICE_GUARDIAN),
            SettingsSearchEntry("Emergency SOS", "SOS contacts, SMS & emergency calls", "Safety & Access", "sos emergency sms call contacts help", Icons.Outlined.WarningAmber, SettingsScreenDestination.EMERGENCY_SOS),
            SettingsSearchEntry("Touch Guard", "Anti-theft siren, charger & motion alarm", "Safety & Access", "touch guard anti theft alarm charger", Icons.Outlined.Fingerprint, SettingsScreenDestination.TOUCH_GUARD),
            SettingsSearchEntry("Screen Lock", "Automated unlock pattern, PIN & calibration", "Safety & Access", "screen lock unlock pattern pin", Icons.Outlined.Lock, SettingsScreenDestination.SCREEN_LOCK),
            SettingsSearchEntry("Permissions", "Default assistant, mic, accessibility & notifications", "Safety & Access", "permissions mic accessibility assistant notifications", Icons.Outlined.GppGood, SettingsScreenDestination.PERMISSIONS),
            SettingsSearchEntry("Email", "Send emails via $assistantName", "Channels", "email mail gmail smtp", Icons.Outlined.AlternateEmail, SettingsScreenDestination.EMAIL),
            SettingsSearchEntry("WhatsApp Groups & Reports", "Report templates & target chats", "Channels", "whatsapp reports groups message", Icons.Outlined.ChatBubbleOutline, SettingsScreenDestination.WHATSAPP_REPORTS),
            SettingsSearchEntry("WhatsApp Auto-Reply", "Automatic replies while busy or asleep", "Channels", "whatsapp auto reply notification otp", Icons.Outlined.MarkChatRead, SettingsScreenDestination.WHATSAPP_AUTO_REPLY),
            SettingsSearchEntry("Social Media", "Handles, captions & scheduled posts", "Channels", "social media youtube instagram posts", Icons.Outlined.Public, SettingsScreenDestination.SOCIAL_MEDIA),
            SettingsSearchEntry("Connectors", "GitHub, Notion, Telegram integrations", "System", "connectors github notion telegram api", Icons.Outlined.DeviceHub, SettingsScreenDestination.CONNECTORS),
            SettingsSearchEntry("Event Triggers", "Battery, charger, Wi-Fi & app install voice alerts", "System", "event triggers battery low full wifi bluetooth charger silent", Icons.Outlined.NotificationsActive, SettingsScreenDestination.EVENT_TRIGGERS),
            SettingsSearchEntry("Optional Integrations", "Maps, Places & weather providers", "System", "optional maps places weather geofence", Icons.Outlined.Explore, SettingsScreenDestination.OPTIONAL_PLACES),
            SettingsSearchEntry("GitHub App Updates", "Check latest GitHub release, changelog & install update", "System", "update github apk version release changelog", Icons.Outlined.SystemUpdate, onCustomClick = { showAppUpdateDialog = true }),
            SettingsSearchEntry("Advanced", "All look & feel, security & system controls", "System", "advanced settings", Icons.Outlined.Tune, SettingsScreenDestination.ADVANCED)
        )
    }

    val filteredSearch = remember(searchQuery, searchCatalog) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) emptyList()
        else searchCatalog.filter { entry ->
            entry.title.lowercase().contains(q) ||
                entry.subtitle.lowercase().contains(q) ||
                entry.category.lowercase().contains(q) ||
                entry.keywords.lowercase().contains(q)
        }
    }

    // Keep observing version so updates reflect cleanly
    if (settingsVersion < 0) Unit

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Fixed Clean Top Header + Search Bar
        Surface(color = colors.background, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Settings",
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            letterSpacing = (-0.3).sp
                        )
                        Text(
                            text = if (userName.isNotBlank()) "Personalize $assistantName for $userName • v${BuildConfig.VERSION_NAME}" else "Personalize $assistantName • v${BuildConfig.VERSION_NAME}",
                            fontSize = 12.sp,
                            color = colors.textSecondary
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.16f else 0.09f),
                        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onNavigate(SettingsScreenDestination.APPEARANCE_ORB) }
                    ) {
                        Text(
                            text = orbLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.accentPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // Minimal Glass Search Pill at Top
                Surface(
                    shape = CircleShape,
                    color = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f),
                    border = BorderStroke(
                        1.dp,
                        if (colors.isDark) colors.accentPrimary.copy(alpha = 0.22f) else colors.accentPrimary.copy(alpha = 0.14f)
                    ),
                    shadowElevation = if (colors.surfaceStyle == "Flat") 1.dp else colors.cardElevationDp.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = "Search settings",
                            tint = colors.accentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search settings, theme, SOS, memory...",
                                    fontSize = 13.sp,
                                    color = colors.textSecondary
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontSize = 13.5.sp,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Medium
                                ),
                                cursorBrush = SolidColor(colors.accentPrimary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Clear search",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.35f), thickness = 1.dp)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp)
        ) {
            if (searchQuery.isNotBlank()) {
                if (filteredSearch.isEmpty()) {
                    item {
                        SettingsTipBanner(
                            text = "No settings found matching \"$searchQuery\". Try searching theme, memory, SOS, voice, or browser."
                        )
                    }
                } else {
                    item {
                        Text(
                            text = "${filteredSearch.size} matching ${if (filteredSearch.size == 1) "setting" else "settings"}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    items(filteredSearch, key = { it.title + it.category }) { entry ->
                        SettingsItemCard(
                            icon = entry.icon,
                            title = entry.title,
                            subtitle = "${entry.category} • ${entry.subtitle}",
                            onClick = {
                                entry.destination?.let(onNavigate) ?: entry.onCustomClick?.invoke()
                            }
                        )
                    }
                }
                return@LazyColumn
            }

            // GEMINI API KEY MINIMAL GLASS CARD
            item {
                val hasKey = store.customGeminiKey.isNotBlank()
                val glassCorner = maxOf(colors.cardCornerDp, 22f).dp
                val apiTone = if (hasKey) Color(0xFF10B981) else colors.accentPrimary
                Surface(
                    shape = RoundedCornerShape(glassCorner),
                    color = if (colors.isDark) colors.cardBackground.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, apiTone.copy(alpha = if (colors.isDark) 0.34f else 0.24f)),
                    shadowElevation = if (colors.surfaceStyle == "Flat") 1.dp else colors.cardElevationDp.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(glassCorner))
                        .clickable { onNavigate(SettingsScreenDestination.PERSONAL) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 15.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(apiTone.copy(alpha = if (colors.isDark) 0.14f else 0.08f))
                                .border(1.dp, apiTone.copy(alpha = 0.26f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = null,
                                tint = apiTone,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        Spacer(Modifier.width(13.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (hasKey) "Gemini API" else "Add Gemini API Key",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (hasKey) "Voice, chat, vision & browser ready" else "Tap to add key in Personal settings",
                                fontSize = 11.5.sp,
                                color = colors.textSecondary
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = apiTone.copy(alpha = if (colors.isDark) 0.18f else 0.10f),
                            border = BorderStroke(1.dp, apiTone.copy(alpha = 0.24f))
                        ) {
                            Text(
                                text = if (hasKey) "Connected" else "Setup",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = apiTone,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }

                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = colors.textSecondary.copy(alpha = 0.72f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // QUICK APPEARANCE & SHORTCUTS CARD
            item {
                val currentThemeMode = store.themeMode
                SettingsCardContainer {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentPrimary.copy(alpha = if (colors.isDark) 0.14f else 0.08f))
                                    .border(1.dp, colors.accentPrimary.copy(alpha = 0.22f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Palette, null, tint = colors.accentPrimary, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Text("Appearance & Theme", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        }
                        Surface(
                            shape = CircleShape,
                            color = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.16f else 0.09f),
                            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onNavigate(SettingsScreenDestination.THEME_CUSTOMIZATION) }
                        ) {
                            Text(
                                text = "${store.themePreset} • ${store.surfaceStyle}",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accentPrimary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Triple("Light", "Light", Icons.Outlined.LightMode),
                            Triple("Dark", "Dark", Icons.Outlined.DarkMode),
                            Triple("System Default", "System", Icons.Outlined.SettingsBrightness)
                        ).forEach { (modeKey, modeLabel, icon) ->
                            val isSelected = currentThemeMode == modeKey
                            Surface(
                                shape = CircleShape,
                                color = if (isSelected) colors.accentPrimary else colors.accentPrimary.copy(alpha = if (colors.isDark) 0.10f else 0.05f),
                                border = BorderStroke(1.dp, if (isSelected) colors.accentPrimary else colors.accentPrimary.copy(alpha = 0.16f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable { store.themeMode = modeKey }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (isSelected) Color.White else colors.textPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = modeLabel,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Color.White else colors.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickSettingPill(
                            label = "Theme",
                            icon = Icons.Outlined.ColorLens,
                            modifier = Modifier.weight(1f),
                            onClick = { onNavigate(SettingsScreenDestination.THEME_CUSTOMIZATION) }
                        )
                        QuickSettingPill(
                            label = "Orb",
                            icon = Icons.Outlined.Adjust,
                            modifier = Modifier.weight(1f),
                            onClick = { onNavigate(SettingsScreenDestination.APPEARANCE_ORB) }
                        )
                        QuickSettingPill(
                            label = "Browser",
                            icon = Icons.Outlined.Language,
                            modifier = Modifier.weight(1f),
                            onClick = { AnuBrowserBridge.open() }
                        )
                    }
                }
            }

            // ACCOUNT & MEMORY
            item {
                SettingsSectionHeader("Account & Memory")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.AccountCircle,
                        title = "Personal",
                        subtitle = "Your name, music, Gemini & YouTube keys",
                        badgeText = if (store.customGeminiKey.isNotBlank()) "Ready" else "Setup",
                        badgeColor = if (store.customGeminiKey.isNotBlank()) Color(0xFF10B981) else colors.accentPrimary,
                        onClick = { onNavigate(SettingsScreenDestination.PERSONAL) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Bookmarks,
                        title = "Memories",
                        subtitle = "Teach, view & manage saved facts",
                        badgeText = "$memoriesCount saved",
                        onClick = { onNavigate(SettingsScreenDestination.MEMORY) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.CloudSync,
                        title = "Backup & Restore",
                        subtitle = "Export & import your memories and chats",
                        onClick = { onNavigate(SettingsScreenDestination.BACKUP_RESTORE) }
                    )
                }
            }

            // ASSISTANT
            item {
                SettingsSectionHeader("Assistant & Intelligence")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.GraphicEq,
                        title = assistantName,
                        subtitle = "Name, persona, voice & language",
                        badgeText = store.selectedVoiceSpeaker.ifBlank { null },
                        onClick = { onNavigate(SettingsScreenDestination.ASSISTANT_ANU) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.AutoAwesome,
                        title = "Skills",
                        subtitle = "Installed playbooks & capabilities",
                        badgeText = if (store.enabledSkills.isNotEmpty()) "${store.enabledSkills.size} active" else null,
                        onClick = { onNavigate(SettingsScreenDestination.SKILLS) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.GridView,
                        title = "Sub-agents",
                        subtitle = "Coding models & background helpers",
                        onClick = { onNavigate(SettingsScreenDestination.SUB_AGENTS) }
                    )
                }
            }

            // CHANNELS & INTEGRATIONS
            item {
                SettingsSectionHeader("Channels & Work")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.AlternateEmail,
                        title = "Email",
                        subtitle = "Send mail cleanly from your address",
                        badgeText = if (store.emailAddress.isNotBlank() && store.emailAppPassword.isNotBlank()) "Ready" else null,
                        badgeColor = Color(0xFF10B981),
                        onClick = { onNavigate(SettingsScreenDestination.EMAIL) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        title = "WhatsApp groups & reports",
                        subtitle = "Target chats and report formats",
                        onClick = { onNavigate(SettingsScreenDestination.WHATSAPP_REPORTS) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Public,
                        title = "Social media",
                        subtitle = "Handles, captions & scheduled posts",
                        onClick = { onNavigate(SettingsScreenDestination.SOCIAL_MEDIA) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.DeviceHub,
                        title = "Connectors",
                        subtitle = "GitHub, Notion, Telegram & web hooks",
                        badgeText = if (store.connectedAccounts.isNotEmpty()) "Connected" else null,
                        badgeColor = Color(0xFF10B981),
                        onClick = { onNavigate(SettingsScreenDestination.CONNECTORS) }
                    )
                }
            }

            // SYSTEM & SAFETY
            item {
                SettingsSectionHeader("Safety & System")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.Tune,
                        title = "Advanced",
                        subtitle = "Behaviour, Voice Guardian, SOS, Lock & Event Triggers",
                        badgeText = if (store.voiceGuardianOn) "Guard ON" else null,
                        badgeColor = Color(0xFF10B981),
                        onClick = { onNavigate(SettingsScreenDestination.ADVANCED) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.GppGood,
                        title = "Permissions",
                        subtitle = "Default assistant, mic, accessibility & toggles",
                        onClick = { onNavigate(SettingsScreenDestination.PERMISSIONS) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Explore,
                        title = "Optional Integrations",
                        subtitle = "Maps, Places & weather providers",
                        onClick = { onNavigate(SettingsScreenDestination.OPTIONAL_PLACES) }
                    )
                    val remoteBuild = remember(settingsVersion) { store.latestRemoteBuild }
                    val updateReady = remoteBuild > BuildConfig.CI_BUILD_NUMBER
                    SettingsItemCard(
                        icon = Icons.Outlined.SystemUpdate,
                        title = "GitHub Updates",
                        subtitle = "Direct releases from GitHub • v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.CI_BUILD_NUMBER})",
                        badgeText = if (updateReady) "New Build" else "Check",
                        badgeColor = if (updateReady) colors.accentPrimary else Color(0xFF10B981),
                        onClick = { showAppUpdateDialog = true }
                    )
                }
            }

            // Footer
            item {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$assistantName v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.CI_BUILD_NUMBER})",
                        fontSize = 11.5.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickSettingPill(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = LocalAnuColors.current
    Surface(
        shape = CircleShape,
        color = colors.accentPrimary.copy(alpha = if (colors.isDark) 0.12f else 0.06f),
        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.16f)),
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = colors.accentPrimary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, maxLines = 1)
        }
    }
}
