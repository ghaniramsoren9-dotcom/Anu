package com.anu

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anu.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

private enum class CreatorToolMode(val label: String, val icon: ImageVector, val promptGuide: String) {
    TITLES("Titles & Thumbnails", Icons.Rounded.Title, "Generate 5 high-CTR YouTube titles paired with short 2-4 word thumbnail text overlays (no clickbait lies, clean curiosity gap)."),
    SCRIPT("15s Hook & Script", Icons.Rounded.MovieCreation, "Write 3 attention-grabbing 15-second hook options followed by a crisp, ready-to-speak YouTube script with retention beats and a natural CTA."),
    SEO("SEO & Tags", Icons.Rounded.Tag, "Write a search-optimized YouTube description (first 2 lines punchy + timestamps placeholder + clean hashtags), 15 comma-separated SEO tags, and a pinned engagement comment."),
    SHORTS("Shorts Ideas", Icons.Rounded.Bolt, "Create 3 high-retention YouTube Shorts concepts (30-45 sec each) with opening visual hook, spoken lines, and ending loop.")
}

/**
 * YouTube Creator Studio Mode with persistent drafts across navigation/back.
 */
@Composable
fun AnuCreatorStudioDialog(
    onSaveMemory: (String) -> Unit,
    onClose: () -> Unit,
    onOpenInChat: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val store = remember { AnuSettingsStore.getInstance(context) }

    var selectedTool by remember {
        mutableStateOf(
            runCatching { CreatorToolMode.valueOf(store.creatorDraftTool) }.getOrDefault(CreatorToolMode.TITLES)
        )
    }
    var targetLanguage by remember { mutableStateOf(store.creatorDraftLanguage) }
    var topicInput by remember { mutableStateOf(store.creatorDraftTopic) }
    var channelContext by remember { mutableStateOf(store.creatorDraftChannel) }
    var isGenerating by remember { mutableStateOf(false) }
    var generatedOutput by remember { mutableStateOf(store.creatorDraftOutput) }

    val glassBg = if (colors.isDark) colors.cardBackground else Color.White
    val fieldBg = if (colors.isDark) colors.inputBackground else Color(0xFFF6F5FA)

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp),
            shape = RoundedCornerShape(28.dp),
            color = glassBg,
            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(colors.accentPrimary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.VideoLibrary, null, tint = colors.accentPrimary, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text("YouTube Creator Studio", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Text("Titles, Hooks, Scripts, SEO & Shorts", fontSize = 11.5.sp, color = colors.textSecondary)
                        }
                    }
                    Row {
                        if (topicInput.isNotBlank() || channelContext.isNotBlank() || generatedOutput.isNotBlank()) {
                            TextButton(onClick = {
                                topicInput = ""
                                channelContext = ""
                                generatedOutput = ""
                                store.creatorDraftTopic = ""
                                store.creatorDraftChannel = ""
                                store.creatorDraftOutput = ""
                            }) {
                                Text("Clear", fontSize = 11.5.sp, color = colors.textSecondary)
                            }
                        }
                        IconButton(onClick = onClose) {
                            Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                        }
                    }
                }

                // Tool mode chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CreatorToolMode.values()) { tool ->
                        val active = selectedTool == tool
                        Surface(
                            shape = CircleShape,
                            color = if (active) colors.accentPrimary else fieldBg,
                            border = BorderStroke(1.dp, if (active) colors.accentPrimary else colors.cardBorder),
                            onClick = {
                                selectedTool = tool
                                store.creatorDraftTool = tool.name
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(tool.icon, null, tint = if (active) Color.White else colors.accentPrimary, modifier = Modifier.size(15.dp))
                                Text(tool.label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = if (active) Color.White else colors.textPrimary)
                            }
                        }
                    }
                }

                // Language selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Language:", fontSize = 11.5.sp, color = colors.textSecondary)
                    listOf("Odia", "Hindi", "Hinglish", "English").forEach { lang ->
                        val active = targetLanguage == lang
                        Surface(
                            shape = CircleShape,
                            color = if (active) colors.accentPrimary.copy(alpha = 0.16f) else Color.Transparent,
                            border = BorderStroke(1.dp, if (active) colors.accentPrimary else colors.cardBorder),
                            modifier = Modifier.clickable {
                                targetLanguage = lang
                                store.creatorDraftLanguage = lang
                            }
                        ) {
                            Text(
                                text = lang,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) colors.accentPrimary else colors.textSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = channelContext,
                    onValueChange = {
                        channelContext = it
                        store.creatorDraftChannel = it
                    },
                    label = { Text("Channel Handle / Style (optional)") },
                    placeholder = { Text("e.g., @YourChannel or devotional / tech") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )

                OutlinedTextField(
                    value = topicInput,
                    onValueChange = {
                        topicInput = it
                        store.creatorDraftTopic = it
                    },
                    label = { Text("Video Topic / Idea") },
                    placeholder = { Text("Enter video topic or idea...") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )

                Button(
                    onClick = {
                        val topic = topicInput.trim()
                        if (topic.isBlank()) {
                            Toast.makeText(context, "Please enter a video topic first.", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val apiKey = store.customGeminiKey.trim()
                        if (apiKey.isBlank()) {
                            Toast.makeText(context, "Add Gemini API key in Settings -> Personal first.", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        isGenerating = true
                        scope.launch {
                            val creatorWho = store.userName.trim().ifBlank { "a YouTube creator" }
                            val channelPart = if (channelContext.isBlank()) "" else " for channel ${channelContext.trim()}"
                            val sys = "You are a YouTube packaging, script, and SEO strategist helping $creatorWho$channelPart. Write natural, authentic, spoken-friendly content in $targetLanguage."
                            val channelPromptLine = if (channelContext.isBlank()) "" else "\nChannel: ${channelContext.trim()}"
                            val prompt = "${selectedTool.promptGuide}$channelPromptLine\nLanguage: $targetLanguage\nVideo Topic: $topic"
                            val res = withContext(Dispatchers.IO) {
                                AnuTextChatClient.generateReply(
                                    apiKey = apiKey,
                                    systemInstruction = sys,
                                    history = emptyList(),
                                    latestUserPrompt = prompt,
                                    tools = JSONArray(),
                                    executeTool = { _, _ -> "" }
                                )
                            }
                            isGenerating = false
                            res.onSuccess {
                                generatedOutput = it.trim()
                                store.creatorDraftOutput = generatedOutput
                            }.onFailure {
                                generatedOutput = "Error generating: ${it.message}"
                            }
                        }
                    },
                    enabled = !isGenerating,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    if (isGenerating) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Generating...", color = Color.White, fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Generate ${selectedTool.label}", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Output card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = fieldBg,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val outScroll = rememberScrollState()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(outScroll)
                            .padding(14.dp)
                    ) {
                        Text(
                            text = generatedOutput.ifBlank { "Your generated YouTube titles, hooks, script, SEO tags or Shorts ideas will appear here." },
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = if (generatedOutput.isBlank()) colors.textSecondary else colors.textPrimary
                        )
                    }
                }

                if (generatedOutput.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(generatedOutput))
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Copy", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                onSaveMemory("YouTube Idea (${topicInput.take(40)}): ${generatedOutput.take(240)}")
                                Toast.makeText(context, "Saved to Memory", Toast.LENGTH_SHORT).show()
                            },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save", fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                val summary = topicInput.trim().ifBlank { selectedTool.label }
                                onOpenInChat("Refine this YouTube ${selectedTool.label} draft for \"$summary\":\n\n$generatedOutput")
                                onClose()
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Chat", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
