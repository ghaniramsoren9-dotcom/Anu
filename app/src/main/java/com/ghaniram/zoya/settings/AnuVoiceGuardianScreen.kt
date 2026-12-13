package com.ghaniram.zoya.settings

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.ghaniram.zoya.AnuSettingsStore
import com.ghaniram.zoya.AnuVoiceGuardianManager
import com.ghaniram.zoya.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Voice Guardian Screen matching Page 26 of the specification.
 * Interactive voice print management and test tool with dynamic theme support.
 */
@Composable
fun AnuVoiceGuardianScreen(
    store: AnuSettingsStore,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val assistantName = store.rememberAssistantName()
    val userName = store.rememberUserName()
    val ownerLabel = if (userName.isNotBlank()) "$userName (Owner)" else "Owner"
    var guardianOnState by remember { mutableStateOf(store.voiceGuardianOn) }
    var awayModeState by remember { mutableStateOf(store.awayGuardModeLock) }
    var listenModeState by remember { mutableStateOf(store.voiceListenMode) }
    var strictnessState by remember { mutableStateOf(store.voiceMatchStrictness) }

    var enrolledProfiles by remember { mutableStateOf(AnuVoiceGuardianManager.getEnrolledProfiles(store)) }
    var showRecordDialog by remember { mutableStateOf(false) }
    var showTestDialog by remember { mutableStateOf(false) }
    var enrollRole by remember { mutableStateOf("owner") }
    var enrollName by remember { mutableStateOf(userName.ifBlank { "Owner" }) }
    var isProcessingAudio by remember { mutableStateOf(false) }
    var enrollStatus by remember { mutableStateOf<String?>(null) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        SettingsTopBar(
            title = "Voice Guardian",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            // Guardian Controls
            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Security, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Voice Guardian", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }
                    Text(
                        "$assistantName only acts for enrolled voices, according to their role. Owner = full control; guest/unknown voices can only chat. With Away mode ON, an unknown voice gets a warning first, then the phone locks.",
                        fontSize = 11.5.sp,
                        color = colors.textSecondary,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(14.dp))

                    SettingsToggleRow(
                        title = "Voice Guardian ON",
                        checked = guardianOnState,
                        onCheckedChange = {
                            guardianOnState = it
                            store.voiceGuardianOn = it
                        }
                    )

                    Spacer(Modifier.height(10.dp))
                    SettingsToggleRow(
                        title = "Away / guard mode",
                        subtitle = "Lock on unknown voice attempting control",
                        checked = awayModeState,
                        onCheckedChange = {
                            awayModeState = it
                            store.awayGuardModeLock = it
                        }
                    )

                    Spacer(Modifier.height(14.dp))
                    Text("Listen mode", fontSize = 11.5.sp, color = colors.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Everyone", "Owner only", "Owner + family").forEach { mode ->
                            val isSelected = listenModeState.equals(mode, ignoreCase = true)
                            ChoiceChipPill(
                                label = mode,
                                isSelected = isSelected,
                                onClick = {
                                    listenModeState = mode
                                    store.voiceListenMode = mode
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Match strictness", fontSize = 12.sp, color = colors.textSecondary)
                        Text(String.format("%.2f", strictnessState), fontSize = 12.sp, color = colors.accentPrimary)
                    }
                    Slider(
                        value = strictnessState,
                        onValueChange = {
                            strictnessState = it
                            store.voiceMatchStrictness = it
                        },
                        valueRange = 0.10f..0.90f,
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accentPrimary,
                            activeTrackColor = colors.accentPrimary,
                            inactiveTrackColor = colors.cardBorder
                        )
                    )

                    Spacer(Modifier.height(6.dp))
                    SettingsTipBanner(
                        text = "Higher = stricter (guards against recordings). Lower = easier (works well in noisy rooms or hoarse throat)."
                    )
                }
            }

            // Enrolled Voices
            item {
                SettingsCardContainer {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.MicNone, null, tint = colors.accentPrimary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Enrolled voices", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    }

                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (enrolledProfiles.isEmpty()) {
                            Text(
                                "No voice prints enrolled yet. Record your voice below so $assistantName can recognize you.",
                                color = colors.textSecondary,
                                fontSize = 12.sp
                            )
                        } else {
                            enrolledProfiles.forEach { profile ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(profile.name, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        Text(
                                            "${profile.role.replaceFirstChar { it.uppercase() }} • ${profile.features.pitchHz.toInt()} Hz",
                                            color = colors.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Surface(shape = RoundedCornerShape(4.dp), color = colors.accentPrimary.copy(alpha = 0.2f)) {
                                            Text("Enrolled", color = colors.accentPrimary, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                AnuVoiceGuardianManager.removeProfile(store, profile.id)
                                                enrolledProfiles = AnuVoiceGuardianManager.getEnrolledProfiles(store)
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Outlined.Delete, "Remove voice", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                enrollStatus = null
                                enrollRole = if (enrolledProfiles.none { it.role == "owner" }) "owner" else "family"
                                enrollName = if (enrollRole == "owner") userName.ifBlank { "Owner" } else "Family Member"
                                showRecordDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(38.dp)
                        ) {
                            Text("+ Record voice", fontSize = 12.sp, color = Color.White)
                        }

                        Button(
                            onClick = {
                                testStatus = null
                                showTestDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.chipBackground),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(38.dp)
                        ) {
                            Text("Test voice", fontSize = 12.sp, color = colors.textPrimary)
                        }
                    }
                }
            }
        }
    }

    if (showRecordDialog) {
        AlertDialog(
            onDismissRequest = { if (!isProcessingAudio) showRecordDialog = false },
            title = { Text("Voice Enrollment", fontWeight = FontWeight.Bold, color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Tap Record and speak naturally for 3 seconds: 'Hello $assistantName, verify my voice.'",
                        color = colors.textSecondary,
                        fontSize = 12.5.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoiceChipPill(
                            label = "Owner",
                            isSelected = enrollRole == "owner",
                            onClick = {
                                enrollRole = "owner"
                                if (enrollName == "Family Member") enrollName = userName.ifBlank { "Owner" }
                            }
                        )
                        ChoiceChipPill(
                            label = "Family",
                            isSelected = enrollRole == "family",
                            onClick = {
                                enrollRole = "family"
                                if (enrollName == "Owner" || enrollName == userName) enrollName = "Family Member"
                            }
                        )
                    }
                    BasicInputField(
                        value = enrollName,
                        onValueChange = { enrollName = it },
                        placeholder = "Profile name (e.g. Owner)"
                    )
                    if (isProcessingAudio) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = colors.accentPrimary)
                        Text("Recording voice sample (3s)...", color = colors.accentPrimary, fontSize = 12.sp)
                    } else if (!enrollStatus.isNullOrBlank()) {
                        Text(enrollStatus!!, color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isProcessingAudio,
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            return@Button
                        }
                        isProcessingAudio = true
                        enrollStatus = "Listening..."
                        scope.launch {
                            val features = withContext(Dispatchers.IO) {
                                AnuVoiceGuardianManager.recordSampleFeatures(context, 2800L)
                            }
                            isProcessingAudio = false
                            if (features != null) {
                                val saved = AnuVoiceGuardianManager.saveProfile(store, enrollName, enrollRole, features)
                                enrolledProfiles = AnuVoiceGuardianManager.getEnrolledProfiles(store)
                                showRecordDialog = false
                                Toast.makeText(
                                    context,
                                    "Saved ${saved.name} (${features.pitchHz.toInt()} Hz)",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                enrollStatus = "No clear speech detected. Please speak louder closer to the mic and try again."
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                ) {
                    Text(if (isProcessingAudio) "Listening..." else "Record & Save", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(enabled = !isProcessingAudio, onClick = { showRecordDialog = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
            containerColor = colors.cardBackground
        )
    }

    if (showTestDialog) {
        AlertDialog(
            onDismissRequest = { if (!isProcessingAudio) showTestDialog = false },
            title = { Text("Voice Verification Test", fontWeight = FontWeight.Bold, color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (enrolledProfiles.isEmpty()) "Enroll at least one voice first so $assistantName has a voice print to compare against."
                        else "Tap Start Check and speak for 2.5 seconds to measure your real match score.",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                    if (isProcessingAudio) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = colors.accentPrimary)
                        Text("Sampling voice...", color = colors.accentPrimary, fontSize = 12.sp)
                    } else if (!testStatus.isNullOrBlank()) {
                        Text(testStatus!!, color = colors.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isProcessingAudio && enrolledProfiles.isNotEmpty(),
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            return@Button
                        }
                        isProcessingAudio = true
                        testStatus = "Listening..."
                        scope.launch {
                            val outcomeText = withContext(Dispatchers.IO) {
                                val sample = AnuVoiceGuardianManager.recordSampleFeatures(context, 2400L)
                                if (sample == null) {
                                    "Could not hear clear speech. Speak closer to the mic."
                                } else {
                                    val res = AnuVoiceGuardianManager.verifyFeatures(context, sample)
                                    val pct = (res.confidence * 100f).toInt()
                                    val req = (res.threshold * 100f).toInt()
                                    val who = res.matchedName ?: "Enrolled voice"
                                    if (res.authorized) {
                                        "Matched $pct% (Threshold $req%) — Authorized ($who)"
                                    } else {
                                        "Did not match: $pct% (< $req% required for $listenModeState)"
                                    }
                                }
                            }
                            isProcessingAudio = false
                            testStatus = outcomeText
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                ) {
                    Text(if (isProcessingAudio) "Listening..." else "Start Check", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(enabled = !isProcessingAudio, onClick = { showTestDialog = false }) {
                    Text("Close", color = colors.textSecondary)
                }
            },
            containerColor = colors.cardBackground
        )
    }
}
