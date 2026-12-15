package com.ghaniram.zoya.settings

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ghaniram.zoya.AnuSettingsStore
import com.ghaniram.zoya.TouchGuardRuntime
import com.ghaniram.zoya.ui.theme.LocalAnuColors

/**
 * Touch Guard Screen matching Pages 28 & 29 of the specification.
 * Security tripwire, sensor triggers, and intrusion logs with dynamic theme support.
 */
@Composable
fun AnuTouchGuardScreen(
    store: AnuSettingsStore,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val assistantName = store.rememberAssistantName()
    var touchGuardEnabled by remember { mutableStateOf(store.touchGuardEnabled) }
    var armGuard by remember { mutableStateOf(store.touchGuardArmed) }
    var godMode by remember { mutableStateOf(store.godModeEnabled) }
    var letAnyoneDisarm by remember { mutableStateOf(store.letAnyoneDisarmByVoice) }

    var warnFirstSiren by remember { mutableStateOf(store.warnFirstSirenSecond) }
    var lockImmediately by remember { mutableStateOf(store.lockScreenImmediatelyOnTouch) }
    var blinkTorch by remember { mutableStateOf(store.blinkTorchWithSiren) }
    var textSosAfter3 by remember { mutableStateOf(store.textSosAfter3Touches) }

    var sensitivityState by remember { mutableStateOf(store.touchMovementSensitivity) }
    var chargerTripState by remember { mutableStateOf(store.tripWhenChargerPulled) }
    var stealthState by remember { mutableStateOf(store.stealthRecordOnlyNoSound) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        SettingsTopBar(
            title = "Touch Guard",
            onBack = onBack
        )

        SettingsScrollBody {
            // Master Guard Card
            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Shield, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Touch Guard", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                    Text(
                        "Watch the phone while you are away from it. When armed, anyone who wakes the screen, picks the phone up or pulls the charger out gets photographed with the front camera. $assistantName then announces the intrusion and triggers defensive measures.",
                        fontSize = 11.5.sp,
                        color = colors.textSecondary,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(14.dp))

                    SettingsToggleRow(
                        title = "Enable Touch Guard",
                        subtitle = "Off by default. Nothing below takes effect until this is on.",
                        checked = touchGuardEnabled,
                        onCheckedChange = {
                            touchGuardEnabled = it
                            store.touchGuardEnabled = it
                            TouchGuardRuntime.syncMotionGuard(context)
                        }
                    )

                    Spacer(Modifier.height(10.dp))
                    SettingsToggleRow(
                        title = "Arm the guard",
                        subtitle = "Say 'touch guard on karo' to arm it without opening this screen. You get 12 seconds to put the phone down before it starts watching.",
                        checked = armGuard,
                        onCheckedChange = {
                            armGuard = it
                            store.touchGuardArmed = it
                            if (it) {
                                store.touchGuardTripCount = 0
                                TouchGuardRuntime.armNow(context)
                            } else {
                                TouchGuardRuntime.syncMotionGuard(context)
                            }
                            Toast.makeText(context, if (it) "Armed! You have 12 seconds to put the phone down." else "Touch Guard disarmed.", Toast.LENGTH_SHORT).show()
                        }
                    )

                    Spacer(Modifier.height(10.dp))
                    SettingsToggleRow(
                        title = "God Mode",
                        subtitle = "For a passcode someone else already knows. Your voice becomes the only key to unlock.",
                        checked = godMode,
                        onCheckedChange = {
                            godMode = it
                            store.godModeEnabled = it
                        }
                    )
                }
            }

            // What happens on a touch
            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.NotificationImportant, null, tint = AnuWarningOrange, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("What happens on a touch", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                    Spacer(Modifier.height(10.dp))

                    SettingsToggleRow(
                        title = "Warn first, siren on second touch",
                        checked = warnFirstSiren,
                        onCheckedChange = {
                            warnFirstSiren = it
                            store.warnFirstSirenSecond = it
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = "Lock the screen immediately",
                        checked = lockImmediately,
                        onCheckedChange = {
                            lockImmediately = it
                            store.lockScreenImmediatelyOnTouch = it
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = "Blink the torch with the siren",
                        checked = blinkTorch,
                        onCheckedChange = {
                            blinkTorch = it
                            store.blinkTorchWithSiren = it
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = "Text my SOS contacts after 3 touches",
                        checked = textSosAfter3,
                        onCheckedChange = {
                            textSosAfter3 = it
                            store.textSosAfter3Touches = it
                        }
                    )
                }
            }

            // What counts as a touch
            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Sensors, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("What counts as a touch", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                    Spacer(Modifier.height(12.dp))

                    Text("Movement sensitivity", fontSize = 11.5.sp, color = colors.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Low", "Medium", "High").forEach { sens ->
                            val isSelected = sensitivityState.equals(sens, ignoreCase = true)
                            ChoiceChipPill(
                                label = sens,
                                isSelected = isSelected,
                                onClick = {
                                    sensitivityState = sens
                                    store.touchMovementSensitivity = sens
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SettingsToggleRow(
                        title = "Trip when the charger is pulled out",
                        checked = chargerTripState,
                        onCheckedChange = {
                            chargerTripState = it
                            store.tripWhenChargerPulled = it
                        }
                    )

                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = "Stealth — record only, no sound",
                        subtitle = "Silent photography and telemetry without alert sound",
                        checked = stealthState,
                        onCheckedChange = {
                            stealthState = it
                            store.stealthRecordOnlyNoSound = it
                        }
                    )
                }
            }

            // Who Touched It (Logs & Intruder Photos)
            item {
                val settingsVersion by store.stateVersion.collectAsState()
                val touchLogs = remember(settingsVersion) { store.getTouchGuardLogs() }
                val photoEntries = remember(settingsVersion) { store.getTouchGuardPhotoEntries() }
                var previewPhoto by remember { mutableStateOf<Triple<String, String, String>?>(null) }

                SettingsCardContainer {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.History, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Who touched it", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        }
                        if (touchLogs.isNotEmpty() || photoEntries.isNotEmpty()) {
                            TextButton(onClick = {
                                store.clearTouchGuardLogs()
                                store.clearTouchGuardPhotos()
                            }) {
                                Text("Clear", fontSize = 12.sp, color = colors.accentPrimary)
                            }
                        }
                    }

                    if (photoEntries.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Intruder Snapshots (${photoEntries.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accentPrimary
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(photoEntries, key = { it.first }) { entry ->
                                val bmp = remember(entry.first) {
                                    runCatching { BitmapFactory.decodeFile(entry.first) }.getOrNull()
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.inputBackground,
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier
                                        .width(96.dp)
                                        .clickable { previewPhoto = entry }
                                ) {
                                    Column(modifier = Modifier.padding(6.dp)) {
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Intruder photo",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(78.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(78.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(colors.chipBackground),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.PhotoCamera, null, tint = colors.textSecondary)
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = entry.second.ifBlank { "Captured" },
                                            fontSize = 9.5.sp,
                                            color = colors.textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    if (touchLogs.isEmpty()) {
                        Text(
                            "Nothing recorded yet. Every trip is recorded here with the time, stealth front-camera snapshot (when permitted), and what set it off.",
                            fontSize = 11.5.sp,
                            color = colors.textSecondary,
                            lineHeight = 16.sp
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            touchLogs.forEach { entry ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.inputBackground,
                                    border = BorderStroke(1.dp, colors.cardBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = entry,
                                        color = colors.textPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                previewPhoto?.let { item ->
                    val fullBmp = remember(item.first) {
                        runCatching { BitmapFactory.decodeFile(item.first) }.getOrNull()
                    }
                    Dialog(onDismissRequest = { previewPhoto = null }) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = colors.cardBackground,
                            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Intruder Capture", fontWeight = FontWeight.Bold, color = colors.textPrimary, fontSize = 15.sp)
                                        Text("${item.second} • ${item.third}", color = colors.textSecondary, fontSize = 11.5.sp)
                                    }
                                    IconButton(onClick = { previewPhoto = null }) {
                                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                                    }
                                }
                                if (fullBmp != null) {
                                    Image(
                                        bitmap = fullBmp.asImageBitmap(),
                                        contentDescription = "Full intruder capture",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(300.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                    )
                                }
                                Button(
                                    onClick = {
                                        store.deleteTouchGuardPhoto(item.first)
                                        previewPhoto = null
                                        Toast.makeText(context, "Photo deleted", Toast.LENGTH_SHORT).show()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.Delete, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Delete Snapshot", color = Color.White, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
