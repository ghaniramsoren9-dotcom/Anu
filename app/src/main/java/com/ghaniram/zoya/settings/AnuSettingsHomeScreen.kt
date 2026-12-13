package com.ghaniram.zoya.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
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
import com.ghaniram.zoya.AnuBrowserBridge
import com.ghaniram.zoya.AnuSettingsStore
import com.ghaniram.zoya.BuildConfig
import com.ghaniram.zoya.ui.theme.LocalAnuColors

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

    val searchCatalog = remember(assistantName, memoriesCount) {
        listOf(
            SettingsSearchEntry("Personal", "Name, API keys, music & YouTube", "Account", "profile api key gemini youtube name", Icons.Outlined.Person, SettingsScreenDestination.PERSONAL),
            SettingsSearchEntry("Memories", "$memoriesCount saved facts & personal memory", "Memory & Data", "memory remember forget history database", Icons.Outlined.Psychology, SettingsScreenDestination.MEMORY),
            SettingsSearchEntry("Backup & Restore", "Export or import memories and chats", "Memory & Data", "backup export restore json file", Icons.Outlined.CloudUpload, SettingsScreenDestination.BACKUP_RESTORE),
            SettingsSearchEntry("$assistantName Assistant", "Persona, girlfriend mode, voice & language", "Assistant", "assistant persona girlfriend voice language wake word", Icons.Outlined.Headphones, SettingsScreenDestination.ASSISTANT_ANU),
            SettingsSearchEntry("Voice", "Select voice speaker & preview", "Assistant", "voice speaker tone audio pitch", Icons.Outlined.GraphicEq, SettingsScreenDestination.VOICE_PICKER),
            SettingsSearchEntry("Skills", "Playbooks & built-in AI skills", "Assistant", "skills automation tools plugins", Icons.Outlined.Bolt, SettingsScreenDestination.SKILLS),
            SettingsSearchEntry("Sub-agents", "Coding models & background helpers", "Assistant", "sub agents coding models", Icons.Outlined.SmartToy, SettingsScreenDestination.SUB_AGENTS),
            SettingsSearchEntry("Built-in Browser", "Open & read web pages right inside $assistantName", "Assistant", "browser web search google url", Icons.Outlined.Public, onCustomClick = { AnuBrowserBridge.open() }),
            SettingsSearchEntry("Theme", "Presets, colours, fonts, surface & corners", "Look & Feel", "theme dark light surface flat glass soft clay font typeface corners", Icons.Outlined.Palette, SettingsScreenDestination.THEME_CUSTOMIZATION),
            SettingsSearchEntry("Appearance", "Orb style, colour & floating size", "Look & Feel", "orb nova jarvis size colour glowing", Icons.Outlined.Brightness7, SettingsScreenDestination.APPEARANCE_ORB),
            SettingsSearchEntry("Behaviour", "Floating orb, edge glow, echo guard & boot", "Look & Feel", "floating orb edge glow echo guard screen vision boot", Icons.Outlined.SettingsInputComponent, SettingsScreenDestination.BEHAVIOUR),
            SettingsSearchEntry("Typing", "Human-paced typing & editor rules", "Look & Feel", "typing speed code editor paste", Icons.Outlined.Keyboard, SettingsScreenDestination.TYPING),
            SettingsSearchEntry("Voice Guardian", "Owner voiceprint lock & verification", "Safety & Access", "voice guardian away lock biometric", Icons.Outlined.Security, SettingsScreenDestination.VOICE_GUARDIAN),
            SettingsSearchEntry("Emergency SOS", "SOS contacts, SMS & emergency calls", "Safety & Access", "sos emergency sms call contacts help", Icons.Outlined.WarningAmber, SettingsScreenDestination.EMERGENCY_SOS),
            SettingsSearchEntry("Touch Guard", "Anti-theft siren, charger & motion alarm", "Safety & Access", "touch guard anti theft alarm charger", Icons.Outlined.TouchApp, SettingsScreenDestination.TOUCH_GUARD),
            SettingsSearchEntry("Screen Lock", "Automated unlock pattern, PIN & calibration", "Safety & Access", "screen lock unlock pattern pin", Icons.Outlined.LockOpen, SettingsScreenDestination.SCREEN_LOCK),
            SettingsSearchEntry("Permissions", "Default assistant, mic, accessibility & notifications", "Safety & Access", "permissions mic accessibility assistant notifications", Icons.Outlined.VerifiedUser, SettingsScreenDestination.PERMISSIONS),
            SettingsSearchEntry("Email", "Send emails via $assistantName", "Channels", "email mail gmail smtp", Icons.Outlined.Email, SettingsScreenDestination.EMAIL),
            SettingsSearchEntry("WhatsApp Groups & Reports", "Report templates & target chats", "Channels", "whatsapp reports groups message", Icons.Outlined.Forum, SettingsScreenDestination.WHATSAPP_REPORTS),
            SettingsSearchEntry("WhatsApp Auto-Reply", "Automatic replies while busy or asleep", "Channels", "whatsapp auto reply notification otp", Icons.Outlined.MarkChatUnread, SettingsScreenDestination.WHATSAPP_AUTO_REPLY),
            SettingsSearchEntry("Social Media", "Handles, captions & scheduled posts", "Channels", "social media youtube instagram posts", Icons.Outlined.Share, SettingsScreenDestination.SOCIAL_MEDIA),
            SettingsSearchEntry("Connectors", "GitHub, Notion, Telegram integrations", "System", "connectors github notion telegram api", Icons.Outlined.Hub, SettingsScreenDestination.CONNECTORS),
            SettingsSearchEntry("Event Triggers", "Battery, charger, Wi-Fi & app install voice alerts", "System", "event triggers battery low full wifi bluetooth charger silent", Icons.Outlined.NotificationsActive, SettingsScreenDestination.EVENT_TRIGGERS),
            SettingsSearchEntry("Optional Integrations", "Maps, Places & weather providers", "System", "optional maps places weather geofence", Icons.Outlined.Extension, SettingsScreenDestination.OPTIONAL_PLACES),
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
                        shape = RoundedCornerShape(14.dp),
                        color = colors.accentPrimary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.35f)),
                        modifier = Modifier.clickable { onNavigate(SettingsScreenDestination.APPEARANCE_ORB) }
                    ) {
                        Text(
                            text = orbLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.accentPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                // Search Section at Top
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardBackground,
                    border = BorderStroke(colors.cardBorderWidthDp.dp, colors.cardBorder),
                    shadowElevation = colors.cardElevationDp.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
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
                                    imageVector = Icons.Filled.Close,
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
        HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.5f), thickness = 1.dp)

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

            // GEMINI API KEY STATUS CARD
            item {
                val hasKey = store.customGeminiKey.isNotBlank()
                Surface(
                    shape = RoundedCornerShape(colors.cardCornerDp.dp),
                    color = if (hasKey) colors.cardBackground else colors.accentPrimary.copy(alpha = 0.08f),
                    border = BorderStroke(
                        colors.cardBorderWidthDp.dp,
                        if (hasKey) Color(0xFF10B981).copy(alpha = 0.45f) else colors.accentPrimary.copy(alpha = 0.45f)
                    ),
                    shadowElevation = colors.cardElevationDp.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigate(SettingsScreenDestination.PERSONAL) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (hasKey) Color(0xFF10B981).copy(alpha = 0.14f) else colors.accentPrimary.copy(alpha = 0.14f),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.VpnKey,
                                    contentDescription = null,
                                    tint = if (hasKey) Color(0xFF10B981) else colors.accentPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (hasKey) "Gemini API Active" else "Add Gemini API Key",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                if (hasKey) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF10B981).copy(alpha = 0.18f)
                                    ) {
                                        Text(
                                            text = "Connected",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF10B981),
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (hasKey) "Voice, silent chat, vision & browser ready" else "Tap to add key in Personal settings",
                                fontSize = 11.5.sp,
                                color = colors.textSecondary
                            )
                        }

                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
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
                            Icon(Icons.Outlined.Palette, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Appearance & Theme", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        }
                        Text(
                            text = "${store.themePreset} • ${store.surfaceStyle}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.accentPrimary,
                            modifier = Modifier.clickable { onNavigate(SettingsScreenDestination.THEME_CUSTOMIZATION) }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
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
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) colors.accentPrimary else colors.chipBackground,
                                border = BorderStroke(1.dp, if (isSelected) colors.accentPrimary else colors.cardBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { store.themeMode = modeKey }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 9.dp, horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (isSelected) Color.White else colors.textPrimary,
                                        modifier = Modifier.size(15.dp)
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
                            icon = Icons.Outlined.Brightness7,
                            modifier = Modifier.weight(1f),
                            onClick = { onNavigate(SettingsScreenDestination.APPEARANCE_ORB) }
                        )
                        QuickSettingPill(
                            label = "Browser",
                            icon = Icons.Outlined.Public,
                            modifier = Modifier.weight(1f),
                            onClick = { AnuBrowserBridge.open() }
                        )
                    }
                }
            }

            // ACCOUNT & MEMORY
            item {
                SettingsSectionHeader("Account & Memory")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.Person,
                        title = "Personal",
                        subtitle = "Your name, music, Gemini & YouTube keys",
                        onClick = { onNavigate(SettingsScreenDestination.PERSONAL) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Psychology,
                        title = "Memories",
                        subtitle = "$memoriesCount saved facts • Teach, view & manage",
                        onClick = { onNavigate(SettingsScreenDestination.MEMORY) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.CloudUpload,
                        title = "Backup & Restore",
                        subtitle = "Export & import your memories and chats",
                        onClick = { onNavigate(SettingsScreenDestination.BACKUP_RESTORE) }
                    )
                }
            }

            // ASSISTANT
            item {
                SettingsSectionHeader("Assistant & Intelligence")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.Headphones,
                        title = assistantName,
                        subtitle = "Name, persona, girlfriend mode, voice & language",
                        onClick = { onNavigate(SettingsScreenDestination.ASSISTANT_ANU) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Bolt,
                        title = "Skills",
                        subtitle = "Installed playbooks & capabilities",
                        onClick = { onNavigate(SettingsScreenDestination.SKILLS) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.SmartToy,
                        title = "Sub-agents",
                        subtitle = "Coding models & background helpers",
                        onClick = { onNavigate(SettingsScreenDestination.SUB_AGENTS) }
                    )
                }
            }

            // CHANNELS & INTEGRATIONS
            item {
                SettingsSectionHeader("Channels & Work")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.Email,
                        title = "Email",
                        subtitle = "Send mail cleanly from your address",
                        onClick = { onNavigate(SettingsScreenDestination.EMAIL) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Forum,
                        title = "WhatsApp groups & reports",
                        subtitle = "Target chats and report formats",
                        onClick = { onNavigate(SettingsScreenDestination.WHATSAPP_REPORTS) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Share,
                        title = "Social media",
                        subtitle = "Handles, captions & scheduled posts",
                        onClick = { onNavigate(SettingsScreenDestination.SOCIAL_MEDIA) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Hub,
                        title = "Connectors",
                        subtitle = "GitHub, Notion, Telegram & web hooks",
                        onClick = { onNavigate(SettingsScreenDestination.CONNECTORS) }
                    )
                }
            }

            // SYSTEM & SAFETY
            item {
                SettingsSectionHeader("Safety & System")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.Tune,
                        title = "Advanced",
                        subtitle = "Behaviour, Voice Guardian, SOS, Lock & Event Triggers",
                        onClick = { onNavigate(SettingsScreenDestination.ADVANCED) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.VerifiedUser,
                        title = "Permissions",
                        subtitle = "Default assistant, mic, accessibility & notifications",
                        onClick = { onNavigate(SettingsScreenDestination.PERMISSIONS) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Extension,
                        title = "Optional Integrations",
                        subtitle = "Maps, Places & weather providers",
                        onClick = { onNavigate(SettingsScreenDestination.OPTIONAL_PLACES) }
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
                        text = "$assistantName v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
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
        shape = RoundedCornerShape(12.dp),
        color = colors.inputBackground,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = modifier.clickable(onClick = onClick)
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
