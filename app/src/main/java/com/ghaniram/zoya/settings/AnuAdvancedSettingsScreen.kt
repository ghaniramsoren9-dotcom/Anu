package com.ghaniram.zoya.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ghaniram.zoya.AnuSettingsStore

/**
 * Advanced Settings Index Screen matching Page 21 of the specification.
 * Styled with Minimal Glass + Crisp Geometric Icons.
 */
@Composable
fun AnuAdvancedSettingsScreen(
    store: AnuSettingsStore,
    listState: LazyListState = rememberLazyListState(),
    onNavigate: (SettingsScreenDestination) -> Unit,
    onBack: () -> Unit
) {
    val colors = com.ghaniram.zoya.ui.theme.LocalAnuColors.current
    val storeVersion by store.stateVersion.collectAsState()
    if (storeVersion < 0) Unit
    val assistantName = store.rememberAssistantName()
    val greenTone = Color(0xFF10B981)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        SettingsTopBar(
            title = "Advanced",
            onBack = onBack
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)
        ) {
            // LOOK AND FEEL
            item {
                SettingsSectionHeader("Look and Feel")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.Palette,
                        title = "Theme",
                        subtitle = "Colours, typeface, text size and corners",
                        badgeText = store.themePreset,
                        onClick = { onNavigate(SettingsScreenDestination.THEME_CUSTOMIZATION) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Adjust,
                        title = "Appearance",
                        subtitle = "Orb style, colour and size",
                        badgeText = store.orbStyle,
                        onClick = { onNavigate(SettingsScreenDestination.APPEARANCE_ORB) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.SettingsSuggest,
                        title = "Behaviour",
                        subtitle = "Floating orb, echo guard, start on boot",
                        onClick = { onNavigate(SettingsScreenDestination.BEHAVIOUR) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.EditNote,
                        title = "Typing",
                        subtitle = "Human-paced typing in editors",
                        badgeText = if (store.humanTypingInEditors) store.typingSpeed else null,
                        onClick = { onNavigate(SettingsScreenDestination.TYPING) }
                    )
                }
            }

            // SAFETY AND ACCESS
            item {
                SettingsSectionHeader("Safety and Access")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.Shield,
                        title = "Voice Guardian",
                        subtitle = "Answer only your voice",
                        badgeText = if (store.voiceGuardianOn) "ON" else "OFF",
                        badgeColor = if (store.voiceGuardianOn) greenTone else colors.textSecondary,
                        onClick = { onNavigate(SettingsScreenDestination.VOICE_GUARDIAN) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.WarningAmber,
                        title = "Emergency SOS",
                        subtitle = "Contacts, siren and what gets sent",
                        badgeText = if (store.getSosContacts().isNotEmpty()) "${store.getSosContacts().size} contacts" else null,
                        onClick = { onNavigate(SettingsScreenDestination.EMERGENCY_SOS) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Fingerprint,
                        title = "Touch Guard",
                        subtitle = "Watch the phone while you are away from it",
                        badgeText = if (store.touchGuardEnabled && store.touchGuardArmed) "Armed" else if (store.touchGuardEnabled) "Ready" else null,
                        badgeColor = if (store.touchGuardEnabled && store.touchGuardArmed) greenTone else colors.accentPrimary,
                        onClick = { onNavigate(SettingsScreenDestination.TOUCH_GUARD) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.Lock,
                        title = "Screen lock",
                        subtitle = "Waking the phone, and unlocking it for you",
                        badgeText = if (store.unlockForMe) "ON" else null,
                        badgeColor = greenTone,
                        onClick = { onNavigate(SettingsScreenDestination.SCREEN_LOCK) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.GppGood,
                        title = "Permissions",
                        subtitle = "Grant the access $assistantName's features need",
                        onClick = { onNavigate(SettingsScreenDestination.PERMISSIONS) }
                    )
                }
            }

            // SYSTEM
            item {
                SettingsSectionHeader("System")
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsItemCard(
                        icon = Icons.Outlined.MarkChatRead,
                        title = "WhatsApp auto-reply",
                        subtitle = "Answer messages for you while you are away",
                        badgeText = if (store.whatsAppAutoReplyEnabled) "ON" else null,
                        badgeColor = greenTone,
                        onClick = { onNavigate(SettingsScreenDestination.WHATSAPP_AUTO_REPLY) }
                    )
                    SettingsItemCard(
                        icon = Icons.Outlined.NotificationsActive,
                        title = "Event triggers",
                        subtitle = "What she announces on her own",
                        badgeText = if (store.eventAnnouncementsMaster) "ON" else null,
                        badgeColor = greenTone,
                        onClick = { onNavigate(SettingsScreenDestination.EVENT_TRIGGERS) }
                    )
                }
            }
        }
    }
}
