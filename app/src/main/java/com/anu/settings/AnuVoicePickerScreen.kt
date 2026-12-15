package com.anu.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anu.AnuSettingsStore
import com.anu.GeminiVoicePreview
import com.anu.AnuSessionManager
import com.anu.ui.theme.AnuPrimary
import kotlinx.coroutines.launch

data class AnuVoiceOption(
    val tone: String,
    val speaker: String,
    val category: String
)

/**
 * Voice Picker — previews use real Gemini TTS voices (Aoede, Kore, Charon…).
 */
@Composable
fun AnuVoicePickerScreen(
    store: AnuSettingsStore,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val scope = rememberCoroutineScope()
    val assistantName = store.rememberAssistantName()
    var selectedCategory by remember { mutableStateOf(store.selectedVoiceCategory) }
    var selectedSpeaker by remember { mutableStateOf(store.selectedVoiceSpeaker) }
    var isPlayingTone by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { GeminiVoicePreview.stop() }
    }

    // Female / soft Gemini voices for Anu persona
    val anuVoices = listOf(
        AnuVoiceOption("Breezy", "Aoede", "Anu"),
        AnuVoiceOption("Firm", "Kore", "Anu"),
        AnuVoiceOption("Youthful", "Leda", "Anu"),
        AnuVoiceOption("Bright", "Zephyr", "Anu"),
        AnuVoiceOption("Upbeat", "Laomedeia", "Anu"),
        AnuVoiceOption("Smooth", "Despina", "Anu"),
        AnuVoiceOption("Clear", "Erinome", "Anu"),
        AnuVoiceOption("Easy-going", "Callirrhoe", "Anu"),
        AnuVoiceOption("Bright", "Autonoe", "Anu"),
        AnuVoiceOption("Mature", "Gacrux", "Anu"),
        AnuVoiceOption("Forward", "Pulcherrima", "Anu"),
        AnuVoiceOption("Warm", "Sulafat", "Anu"),
        AnuVoiceOption("Gentle", "Vindemiatrix", "Anu"),
        AnuVoiceOption("Soft", "Achernar", "Anu")
    )

    // Assistant-style mix for Friday
    val fridayVoices = listOf(
        AnuVoiceOption("Firm", "Kore", "Friday"),
        AnuVoiceOption("Breezy", "Aoede", "Friday"),
        AnuVoiceOption("Youthful", "Leda", "Friday"),
        AnuVoiceOption("Bright", "Zephyr", "Friday"),
        AnuVoiceOption("Upbeat", "Laomedeia", "Friday"),
        AnuVoiceOption("Smooth", "Despina", "Friday"),
        AnuVoiceOption("Clear", "Erinome", "Friday"),
        AnuVoiceOption("Easy-going", "Callirrhoe", "Friday"),
        AnuVoiceOption("Mature", "Gacrux", "Friday"),
        AnuVoiceOption("Warm", "Sulafat", "Friday"),
        AnuVoiceOption("Informative", "Charon", "Friday"),
        AnuVoiceOption("Clear", "Iapetus", "Friday")
    )

    // Venom: deeper / male / character Gemini voices (all real API voice names)
    val venomVoices = listOf(
        AnuVoiceOption("Gravelly", "Algenib", "Venom"),
        AnuVoiceOption("Informative", "Charon", "Venom"),
        AnuVoiceOption("Excitable", "Fenrir", "Venom"),
        AnuVoiceOption("Upbeat", "Puck", "Venom"),
        AnuVoiceOption("Firm", "Orus", "Venom"),
        AnuVoiceOption("Breathy", "Enceladus", "Venom"),
        AnuVoiceOption("Clear", "Iapetus", "Venom"),
        AnuVoiceOption("Easy-going", "Umbriel", "Venom"),
        AnuVoiceOption("Smooth", "Algieba", "Venom"),
        AnuVoiceOption("Informative", "Rasalgethi", "Venom"),
        AnuVoiceOption("Even", "Schedar", "Venom"),
        AnuVoiceOption("Casual", "Zubenelgenubi", "Venom"),
        AnuVoiceOption("Lively", "Sadachbia", "Venom"),
        AnuVoiceOption("Firm", "Alnilam", "Venom"),
        AnuVoiceOption("Mature", "Sadaltager", "Venom"),
        AnuVoiceOption("Soft", "Achernar", "Venom")
    )

    val currentList = when (selectedCategory) {
        "Friday" -> fridayVoices
        "Venom" -> venomVoices
        else -> anuVoices
    }

    LaunchedEffect(selectedCategory, store.customGeminiKey) {
        val key = store.customGeminiKey.trim()
        if (key.isNotBlank()) {
            GeminiVoicePreview.prefetchVoices(
                context = context,
                apiKey = key,
                voiceNames = currentList.map { it.speaker },
                phrase = "Hi, I'm $assistantName."
            )
        }
    }

    fun playGeminiPreview(voice: AnuVoiceOption) {
        val apiKey = store.customGeminiKey.trim()
        if (apiKey.isBlank()) {
            Toast.makeText(context, "Add Gemini API key in Settings → Personal first", Toast.LENGTH_LONG).show()
            return
        }
        GeminiVoicePreview.stop()
        isPlayingTone = voice.speaker
        scope.launch {
            val err = GeminiVoicePreview.playPreview(
                apiKey = apiKey,
                voiceName = voice.speaker,
                phrase = "Hi, I'm $assistantName.",
                context = context,
                speed = store.ttsSpeechRate,
                pitch = store.ttsSpeechPitch
            )
            if (isPlayingTone == voice.speaker) isPlayingTone = null
            if (err != null && !err.contains("canceled", ignoreCase = true)) {
                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AnuDarkBackground)
    ) {
        SettingsTopBar(
            title = "Voice",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                "Tap ▶ for real Gemini voice (cached after first play)",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.cardBackground)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("Anu" to assistantName, "Friday" to "Friday", "Venom" to "Venom").forEach { (cat, displayCat) ->
                    val isCatSelected = selectedCategory.equals(cat, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isCatSelected) colors.accentPrimary else Color.Transparent)
                            .clickable { selectedCategory = cat }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = displayCat,
                            fontSize = 12.5.sp,
                            fontWeight = if (isCatSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCatSelected) Color.White else colors.textSecondary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        SettingsScrollBody(verticalSpacing = 8.dp, topPadding = 0.dp) {
            items(currentList, key = { "${it.category}_${it.speaker}_${it.tone}" }) { voice ->
                val isSelected = selectedSpeaker == voice.speaker
                val isLoading = isPlayingTone == voice.speaker

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.cardBackground,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) colors.accentPrimary else colors.cardBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedSpeaker = voice.speaker
                            store.selectedVoiceCategory = voice.category
                            store.selectedVoiceTone = voice.tone
                            store.selectedVoiceSpeaker = voice.speaker
                            AnuSessionManager.reconnectForCriticalSettings()
                            Toast.makeText(
                                context,
                                "Selected ${voice.tone} (${voice.speaker})",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = voice.tone,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = voice.speaker,
                                fontSize = 11.5.sp,
                                color = colors.textSecondary
                            )
                        }

                        IconButton(
                            onClick = { playGeminiPreview(voice) },
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.chipBackground)
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accentPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Preview Gemini voice",
                                    tint = colors.accentPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (isSelected) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentPrimary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Selected",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }

            item {
                var speechRate by remember { mutableFloatStateOf(store.ttsSpeechRate) }
                var speechPitch by remember { mutableFloatStateOf(store.ttsSpeechPitch) }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.cardBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Voice Speed & Pitch (TTS)", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Speed", fontSize = 11.5.sp, color = colors.textSecondary)
                            Text("${String.format(java.util.Locale.US, "%.2f", speechRate)}x", fontSize = 11.5.sp, color = colors.accentPrimary, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(
                            value = speechRate,
                            onValueChange = {
                                speechRate = it
                                store.ttsSpeechRate = it
                            },
                            valueRange = 0.6f..1.8f
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Pitch", fontSize = 11.5.sp, color = colors.textSecondary)
                            Text("${String.format(java.util.Locale.US, "%.2f", speechPitch)}x", fontSize = 11.5.sp, color = colors.accentPrimary, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(
                            value = speechPitch,
                            onValueChange = {
                                speechPitch = it
                                store.ttsSpeechPitch = it
                            },
                            valueRange = 0.7f..1.5f
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                SettingsTipBanner(
                    text = "Real Gemini voices. First ▶ may take 1–2s; next plays are instant (cached). Needs API key + internet."
                )
            }
        }
    }
}
