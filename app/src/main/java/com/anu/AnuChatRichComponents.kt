package com.anu

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anu.ui.theme.LocalAnuColors

private sealed class AnuMsgSegment {
    data class TextBlock(val text: String) : AnuMsgSegment()
    data class CodeBlock(val lang: String, val code: String) : AnuMsgSegment()
}

private fun parseMessageSegments(raw: String): List<AnuMsgSegment> {
    val segments = mutableListOf<AnuMsgSegment>()
    val regex = Regex("```([A-Za-z0-9_+#.-]*)\\s*\\n?([\\s\\S]*?)```")
    var lastIdx = 0
    for (m in regex.findAll(raw)) {
        if (m.range.first > lastIdx) {
            val before = raw.substring(lastIdx, m.range.first).trim()
            if (before.isNotBlank()) segments.add(AnuMsgSegment.TextBlock(before))
        }
        val lang = m.groupValues[1].trim().ifBlank { "code" }
        val code = m.groupValues[2].trimEnd()
        if (code.isNotBlank()) segments.add(AnuMsgSegment.CodeBlock(lang, code))
        lastIdx = m.range.last + 1
    }
    if (lastIdx < raw.length) {
        val rest = raw.substring(lastIdx).trim()
        if (rest.isNotBlank()) segments.add(AnuMsgSegment.TextBlock(rest))
    }
    if (segments.isEmpty()) segments.add(AnuMsgSegment.TextBlock(raw))
    return segments
}

@Composable
private fun buildFormattedText(text: String, baseColor: Color, accentColor: Color): AnnotatedString {
    val lines = text.lines()
    return buildAnnotatedString {
        lines.forEachIndexed { lineIndex, rawLine ->
            val line = when {
                rawLine.startsWith("### ") -> rawLine.removePrefix("### ").trim()
                rawLine.startsWith("## ") -> rawLine.removePrefix("## ").trim()
                rawLine.startsWith("# ") -> rawLine.removePrefix("# ").trim()
                rawLine.startsWith("* ") -> "• " + rawLine.removePrefix("* ")
                rawLine.startsWith("- ") -> "• " + rawLine.removePrefix("- ")
                else -> rawLine
            }
            val isHeading = rawLine.startsWith("# ") || rawLine.startsWith("## ") || rawLine.startsWith("### ")
            var idx = 0
            while (idx < line.length) {
                val boldStart = line.indexOf("**", idx)
                val codeStart = line.indexOf("`", idx)
                val nextMarker = when {
                    boldStart >= 0 && (codeStart < 0 || boldStart < codeStart) -> boldStart to "**"
                    codeStart >= 0 -> codeStart to "`"
                    else -> null
                }
                if (nextMarker == null) {
                    val rest = line.substring(idx)
                    if (isHeading) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = baseColor)) { append(rest) }
                    else withStyle(SpanStyle(color = baseColor)) { append(rest) }
                    break
                }
                if (nextMarker.first > idx) {
                    val plain = line.substring(idx, nextMarker.first)
                    if (isHeading) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = baseColor)) { append(plain) }
                    else withStyle(SpanStyle(color = baseColor)) { append(plain) }
                }
                val token = nextMarker.second
                val closeIdx = line.indexOf(token, nextMarker.first + token.length)
                if (closeIdx < 0) {
                    withStyle(SpanStyle(color = baseColor)) { append(line.substring(nextMarker.first)) }
                    break
                }
                val inner = line.substring(nextMarker.first + token.length, closeIdx)
                if (token == "**") {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = baseColor)) { append(inner) }
                } else {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            color = accentColor,
                            background = accentColor.copy(alpha = 0.10f)
                        )
                    ) { append(" $inner ") }
                }
                idx = closeIdx + token.length
            }
            if (lineIndex < lines.lastIndex) append("\n")
        }
    }
}

/** Renders Markdown formatting (**bold**, bullets, headings) and copyable Fenced Code Cards inside Chat. */
@Composable
fun AnuFormattedMessageContent(
    rawText: String,
    textColor: Color
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val segments = remember(rawText) { parseMessageSegments(rawText) }

    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            segments.forEach { seg ->
                when (seg) {
                    is AnuMsgSegment.TextBlock -> {
                        val formatted = buildFormattedText(seg.text, textColor, colors.accentPrimary)
                        Text(
                            text = formatted,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                    }
                    is AnuMsgSegment.CodeBlock -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (colors.isDark) Color(0xFF0B1120) else Color(0xFFF3F4F8),
                            border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.22f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                DisableSelection {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(colors.accentPrimary.copy(alpha = 0.12f))
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = seg.lang.uppercase(),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.accentPrimary
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.clickable {
                                                clipboard.setText(AnnotatedString(seg.code))
                                                Toast.makeText(context, "Code copied!", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Icon(Icons.Rounded.ContentCopy, "Copy code", tint = colors.accentPrimary, modifier = Modifier.size(13.dp))
                                            Text("Copy Code", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = colors.accentPrimary)
                                        }
                                    }
                                }
                                Text(
                                    text = seg.code,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = if (colors.isDark) Color(0xFFE2E8F0) else Color(0xFF1E293B),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compact action bar below Anu's replies (Copy, Speak/Stop, Pin Memory, Regenerate). */
@Composable
fun AnuMessageActionStrip(
    text: String,
    isSpeakingNow: Boolean,
    showRegenerate: Boolean,
    onSpeakToggle: () -> Unit,
    onPinMemory: () -> Unit,
    onRegenerate: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Row(
        modifier = Modifier.padding(start = 6.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = "Copy",
            tint = colors.textSecondary,
            modifier = Modifier
                .size(15.dp)
                .clickable {
                    clipboard.setText(AnnotatedString(text))
                    Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
                }
        )
        Icon(
            imageVector = if (isSpeakingNow) Icons.Rounded.StopCircle else Icons.Rounded.VolumeUp,
            contentDescription = "Speak",
            tint = if (isSpeakingNow) colors.accentPrimary else colors.textSecondary,
            modifier = Modifier
                .size(16.dp)
                .clickable(onClick = onSpeakToggle)
        )
        Icon(
            imageVector = Icons.Rounded.BookmarkAdd,
            contentDescription = "Save Memory",
            tint = colors.textSecondary,
            modifier = Modifier
                .size(15.dp)
                .clickable {
                    onPinMemory()
                    Toast.makeText(context, "Saved to Memory", Toast.LENGTH_SHORT).show()
                }
        )
        if (showRegenerate) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "Regenerate",
                tint = colors.accentPrimary,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onRegenerate)
            )
        }
    }
}

/** Horizontal Sub-Agent Role switcher inside Chat so Anu adapts specialist personas & custom routers live. */
@Composable
fun AnuSubAgentModeBar(
    store: AnuSettingsStore,
    onModeChanged: (String) -> Unit
) {
    val colors = LocalAnuColors.current
    val version by store.stateVersion.collectAsState()
    var activeMode by remember(version) { mutableStateOf(store.activeChatSubAgent) }
    val hasCustomModels = remember(version) {
        store.customProvidersEnabled && store.customProvidersJson.length > 5
    }
    val modes = remember(hasCustomModels) {
        buildList {
            add("General")
            add("Coder")
            if (hasCustomModels) add("Coder (Custom)")
            add("YouTube Creator")
            add("Study Tutor")
            add("Researcher")
        }
    }

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(modes) { mode ->
            val selected = activeMode == mode
            Surface(
                shape = CircleShape,
                color = if (selected) colors.accentPrimary else colors.cardBackground.copy(alpha = 0.85f),
                border = BorderStroke(
                    1.dp,
                    if (selected) colors.accentPrimary else colors.accentPrimary.copy(alpha = 0.18f)
                ),
                onClick = {
                    activeMode = mode
                    store.activeChatSubAgent = mode
                    onModeChanged(mode)
                }
            ) {
                Text(
                    text = mode,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) Color.White else colors.textPrimary,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                )
            }
        }
    }
}

/** Lightweight one-shot speech-to-draft dictation helper for Chat / Translator without breaking Gemini Live. */
object AnuSpeechToDraftHelper {
    private var recognizer: SpeechRecognizer? = null

    fun startDictation(
        context: Context,
        languageTag: String = "en-IN",
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val appCtx = context.applicationContext
        if (!SpeechRecognizer.isRecognitionAvailable(appCtx)) {
            onError("Speech recognition service unavailable on device.")
            return
        }
        stop()
        runCatching {
            val sr = SpeechRecognizer.createSpeechRecognizer(appCtx)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    stop()
                    onError("Voice dictation stopped (code $error)")
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    stop()
                    if (text.isNotBlank()) onResult(text)
                    else onError("Didn't catch clear speech.")
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            sr.startListening(intent)
        }.onFailure {
            stop()
            onError("Could not start voice dictation: ${it.message}")
        }
    }

    fun stop() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }
}
