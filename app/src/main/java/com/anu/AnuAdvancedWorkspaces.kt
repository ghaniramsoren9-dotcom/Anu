package com.anu

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.anu.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Live Dual-Language Interpreter (Auto / Odia <-> English / Hindi / Santali) with voice dictation, system fallback & instant TTS. */
@Composable
fun AnuTranslatorDialog(
    store: AnuSettingsStore,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var sourceLang by remember { mutableStateOf(store.translatorSourceLang) }
    var targetLang by remember { mutableStateOf(store.translatorTargetLang) }
    var santaliScript by remember { mutableStateOf("Ol Chiki") }
    var inputText by remember { mutableStateOf(store.translatorDraftText) }
    var translatedText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf("") }
    var isTranslating by remember { mutableStateOf(false) }
    var isDictating by remember { mutableStateOf(false) }
    var reverseConversation by remember { mutableStateOf(false) }
    var autoSpeak by remember { mutableStateOf(true) }

    val sourceLangs = remember { listOf("Auto", "Odia", "English", "Hindi", "Santali") }
    val targetLangs = remember { listOf("Odia", "English", "Hindi", "Santali") }

    fun localeTagFor(lang: String): String = when (lang) {
        "Odia" -> "or-IN"
        "Hindi" -> "hi-IN"
        "English" -> "en-IN"
        else -> "en-IN"
    }

    fun runTranslation(textToTranslate: String, fromLang: String, toLang: String) {
        val clean = textToTranslate.trim()
        if (clean.isBlank()) return
        val key = store.customGeminiKey.trim()
        if (key.isBlank()) {
            errorMsg = "Add your Gemini API key in Settings -> Personal -> Secrets first."
            return
        }
        errorMsg = ""
        isTranslating = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                AnuTextChatClient.translateQuick(
                    apiKey = key,
                    sourceLang = fromLang,
                    targetLang = toLang,
                    text = clean,
                    scriptHint = santaliScript
                )
            }
            isTranslating = false
            res.onSuccess { translated ->
                translatedText = translated.trim()
                if (autoSpeak && translatedText.isNotBlank()) {
                    AnuSpeechHelper.speak(context, translatedText, forceSpeak = true)
                }
            }.onFailure { err ->
                errorMsg = err.message ?: "Translation failed."
            }
        }
    }

    val systemMicFallbackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        isDictating = false
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                inputText = spoken
                store.translatorDraftText = spoken
                val activeFrom = if (reverseConversation) targetLang else sourceLang
                val activeTo = if (reverseConversation) (if (sourceLang == "Auto") "English" else sourceLang) else targetLang
                runTranslation(spoken, activeFrom, activeTo)
            }
        }
    }

    fun launchSpeech(forReverseTarget: Boolean) {
        reverseConversation = forReverseTarget
        val activeLang = if (forReverseTarget) targetLang else sourceLang
        val tag = localeTagFor(activeLang)
        isDictating = true
        errorMsg = ""
        AnuSpeechToDraftHelper.startDictation(
            context = context,
            languageTag = tag,
            onResult = { spoken ->
                isDictating = false
                inputText = spoken
                store.translatorDraftText = spoken
                val activeTo = if (forReverseTarget) (if (sourceLang == "Auto") "English" else sourceLang) else targetLang
                runTranslation(spoken, activeLang, activeTo)
            },
            onError = { err ->
                // Automatically try Android's native Voice Input popup if inline recognizer returns error
                runCatching {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak in $activeLang...")
                    }
                    systemMicFallbackLauncher.launch(intent)
                }.onFailure {
                    isDictating = false
                    errorMsg = err
                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchSpeech(reverseConversation)
        else Toast.makeText(context, "Microphone permission required", Toast.LENGTH_SHORT).show()
    }

    DisposableEffect(Unit) {
        onDispose { AnuSpeechToDraftHelper.stop() }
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
                        Text("Live Language Interpreter", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Real-time Odia ↔ English / Hindi / Santali", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { autoSpeak = !autoSpeak }) {
                            Icon(
                                if (autoSpeak) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                "Auto speak",
                                tint = if (autoSpeak) colors.accentPrimary else colors.textSecondary
                            )
                        }
                        IconButton(onClick = onClose) {
                            Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                        }
                    }
                }

                // Language pair selector + Swap
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    var expandFrom by remember { mutableStateOf(false) }
                    var expandTo by remember { mutableStateOf(false) }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(onClick = { expandFrom = true }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
                            Text(sourceLang, fontSize = 12.5.sp, maxLines = 1)
                        }
                        DropdownMenu(expanded = expandFrom, onDismissRequest = { expandFrom = false }) {
                            sourceLangs.forEach { l ->
                                DropdownMenuItem(text = { Text(l) }, onClick = {
                                    sourceLang = l; store.translatorSourceLang = l; expandFrom = false
                                })
                            }
                        }
                    }

                    IconButton(onClick = {
                        val nextSrc = targetLang
                        val nextDst = if (sourceLang == "Auto") "English" else sourceLang
                        sourceLang = nextSrc
                        targetLang = nextDst
                        store.translatorSourceLang = nextSrc
                        store.translatorTargetLang = nextDst
                        if (translatedText.isNotBlank()) {
                            val prevOut = translatedText
                            translatedText = inputText
                            inputText = prevOut
                            store.translatorDraftText = prevOut
                        }
                    }) {
                        Icon(Icons.Rounded.SwapHoriz, "Swap", tint = colors.accentPrimary)
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(onClick = { expandTo = true }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
                            Text(targetLang, fontSize = 12.5.sp, maxLines = 1)
                        }
                        DropdownMenu(expanded = expandTo, onDismissRequest = { expandTo = false }) {
                            targetLangs.forEach { l ->
                                DropdownMenuItem(text = { Text(l) }, onClick = {
                                    targetLang = l; store.translatorTargetLang = l; expandTo = false
                                })
                            }
                        }
                    }
                }

                if (targetLang == "Santali" || sourceLang == "Santali") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Santali Script:", fontSize = 11.5.sp, color = colors.textSecondary)
                        listOf("Ol Chiki", "Roman").forEach { script ->
                            FilterChip(
                                selected = santaliScript == script,
                                onClick = { santaliScript = script },
                                label = { Text(script, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = {
                        inputText = it
                        store.translatorDraftText = it
                    },
                    label = { Text("Speak or type text ($sourceLang)") },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    trailingIcon = if (inputText.isNotBlank()) {
                        {
                            IconButton(onClick = {
                                inputText = ""
                                store.translatorDraftText = ""
                                translatedText = ""
                            }) {
                                Icon(Icons.Rounded.Clear, "Clear", modifier = Modifier.size(18.dp))
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )

                // Dual Conversation Voice Buttons + Translate Button
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (isDictating) {
                                AnuSpeechToDraftHelper.stop()
                                isDictating = false
                            } else {
                                val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (!hasMic) {
                                    reverseConversation = false
                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else launchSpeech(forReverseTarget = false)
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            if (isDictating && !reverseConversation) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            null,
                            tint = if (isDictating && !reverseConversation) Color(0xFFEF4444) else colors.accentPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isDictating && !reverseConversation) "Listening..." else sourceLang, fontSize = 11.5.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            if (isDictating) {
                                AnuSpeechToDraftHelper.stop()
                                isDictating = false
                            } else {
                                val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                if (!hasMic) {
                                    reverseConversation = true
                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else launchSpeech(forReverseTarget = true)
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            if (isDictating && reverseConversation) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            null,
                            tint = if (isDictating && reverseConversation) Color(0xFFEF4444) else colors.accentSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isDictating && reverseConversation) "Listening..." else targetLang, fontSize = 11.5.sp, maxLines = 1)
                    }
                }

                Button(
                    onClick = {
                        val activeFrom = if (reverseConversation) targetLang else sourceLang
                        val activeTo = if (reverseConversation) (if (sourceLang == "Auto") "English" else sourceLang) else targetLang
                        runTranslation(inputText, activeFrom, activeTo)
                    },
                    enabled = !isTranslating && inputText.isNotBlank(),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (isTranslating) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("Translating...", fontSize = 12.5.sp, color = Color.White)
                    } else {
                        Icon(Icons.Rounded.Translate, null, tint = Color.White, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Translate Now", fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (errorMsg.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFEF4444).copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(errorMsg, fontSize = 12.sp, color = Color(0xFFEF4444), modifier = Modifier.padding(12.dp))
                    }
                }

                if (translatedText.isNotBlank()) {
                    val outLabel = if (reverseConversation) (if (sourceLang == "Auto") "English" else sourceLang) else targetLang
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.accentPrimary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("$outLabel Translation", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = colors.accentPrimary)
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Text(translatedText, fontSize = 15.sp, color = colors.textPrimary, lineHeight = 22.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { AnuSpeechHelper.speak(context, translatedText, forceSpeak = true) },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Speak", fontSize = 12.sp) }
                                OutlinedButton(
                                    onClick = { AnuSpeechHelper.stop() },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(0.8f)
                                ) { Text("Stop", fontSize = 12.sp) }
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(translatedText))
                                        Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Copy", fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One-Tap Device Mode Macros (Study Focus, Work, Sleep, Driving & Custom User Macros). */
@Composable
fun AnuMacrosHubDialog(
    store: AnuSettingsStore,
    onActivateMacro: (String) -> String,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val version by store.stateVersion.collectAsState()
    val customMacros = remember(version) { store.getCustomMacros() }

    var macroName by remember { mutableStateOf("") }
    var macroVol by remember { mutableFloatStateOf(30f) }
    var macroBright by remember { mutableFloatStateOf(60f) }
    var lastStatus by remember { mutableStateOf("") }

    val presets = remember {
        listOf(
            Triple("Study Focus", "20% Volume • 65% Brightness • Quiet focus", Icons.Rounded.MenuBook),
            Triple("Work Mode", "40% Volume • 75% Brightness • Productive", Icons.Rounded.Work),
            Triple("Sleep Mode", "0% Volume • 15% Brightness • Torch OFF", Icons.Rounded.Bedtime),
            Triple("Driving Mode", "75% Volume • Call-safety auto-reply ON", Icons.Rounded.DirectionsCar)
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
                        Text("Mode Macros & Routines", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("1-tap or say \"Activate Study Mode\"", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                if (lastStatus.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.accentPrimary.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(lastStatus, fontSize = 12.sp, color = colors.accentPrimary, modifier = Modifier.padding(10.dp), fontWeight = FontWeight.SemiBold)
                    }
                }

                presets.forEach { (title, desc, icon) ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, null, tint = colors.accentPrimary, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                Text(desc, fontSize = 11.5.sp, color = colors.textSecondary)
                            }
                            Button(
                                onClick = { lastStatus = onActivateMacro(title) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Run", fontSize = 11.5.sp, color = Color.White)
                            }
                        }
                    }
                }

                HorizontalDivider(color = colors.cardBorder.copy(alpha = 0.5f))
                Text("Create Custom Macro", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)

                OutlinedTextField(
                    value = macroName,
                    onValueChange = { macroName = it },
                    placeholder = { Text("Macro name (e.g., Reading, Gym)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Media Volume: ${macroVol.toInt()}%", fontSize = 11.5.sp, color = colors.textSecondary)
                Slider(value = macroVol, onValueChange = { macroVol = it }, valueRange = 0f..100f)
                Text("Display Brightness: ${macroBright.toInt()}%", fontSize = 11.5.sp, color = colors.textSecondary)
                Slider(value = macroBright, onValueChange = { macroBright = it }, valueRange = 5f..100f)

                Button(
                    onClick = {
                        if (macroName.isNotBlank()) {
                            store.addCustomMacro(macroName, macroVol.toInt(), macroBright.toInt())
                            macroName = ""
                            Toast.makeText(context, "Custom macro saved!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Custom Macro", color = Color.White, fontSize = 12.5.sp)
                }

                customMacros.forEach { (name, vol, bright) ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.inputBackground,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.textPrimary)
                                Text("Volume $vol% • Brightness $bright%", fontSize = 11.sp, color = colors.textSecondary)
                            }
                            TextButton(onClick = { lastStatus = onActivateMacro(name) }) { Text("Run", fontSize = 12.sp) }
                            IconButton(onClick = { store.deleteCustomMacro(name) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Smart Clipboard Manager viewing current phone clipboard, history, and 1-tap AI ask/copy. */
@Composable
fun AnuClipboardHubDialog(
    store: AnuSettingsStore,
    onAskChat: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val version by store.stateVersion.collectAsState()
    val items = remember(version) { store.getClipboardHistory() }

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
                        Text("Clipboard Vault", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Read current clipboard, translate or ask AI", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            val txt = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            if (txt.isNotBlank()) {
                                store.addClipboardHistory(txt)
                                Toast.makeText(context, "Captured current clipboard!", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Phone clipboard is empty.", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Read Clipboard", fontSize = 12.sp, color = Color.White)
                    }
                    if (items.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { store.clearClipboardHistory() },
                            shape = CircleShape
                        ) {
                            Text("Clear", fontSize = 12.sp, color = Color(0xFFEF4444))
                        }
                    }
                }

                if (items.isEmpty()) {
                    Text("No saved clipboard items yet. Tap 'Read Clipboard' or ask Anu to read/copy text.", fontSize = 12.5.sp, color = colors.textSecondary)
                } else {
                    items.forEach { (txt, time) ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.inputBackground,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(txt, fontSize = 13.sp, color = colors.textPrimary, maxLines = 4)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(time, fontSize = 10.5.sp, color = colors.textSecondary)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = {
                                            val cm = context.getSystemService(ClipboardManager::class.java)
                                            cm?.setPrimaryClip(ClipData.newPlainText("Anu", txt))
                                            Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
                                        }) { Text("Copy", fontSize = 11.5.sp) }
                                        TextButton(onClick = {
                                            onAskChat("Explain, fix or summarize this copied text:\n$txt")
                                        }) { Text("Ask AI", fontSize = 11.5.sp, color = colors.accentPrimary) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** WhatsApp Daily Report Builder & 1-Tap WhatsApp Share Workflow. */
@Composable
fun AnuWhatsAppReportHubDialog(
    store: AnuSettingsStore,
    onClose: () -> Unit
) {
    val colors = LocalAnuColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val version by store.stateVersion.collectAsState()
    val groups = remember(version) { store.getWhatsAppGroups() }
    val formats = remember(version) { store.getReportFormats() }

    var selectedGroup by remember { mutableStateOf(groups.firstOrNull() ?: "Work Group") }
    var templateInput by remember { mutableStateOf(formats.firstOrNull() ?: "Date: {date}\nCompleted: {tasks}\nNotes: {notes}") }
    var valuesInput by remember { mutableStateOf("") }
    var finalReport by remember { mutableStateOf("") }
    var generating by remember { mutableStateOf(false) }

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
                        Text("WhatsApp Report Builder", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Format & share daily work reports cleanly", fontSize = 11.5.sp, color = colors.textSecondary)
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                if (groups.isNotEmpty()) {
                    Text("Saved Groups:", fontSize = 12.sp, color = colors.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        groups.take(4).forEach { g ->
                            FilterChip(selected = selectedGroup == g, onClick = { selectedGroup = g }, label = { Text(g, fontSize = 11.sp) })
                        }
                    }
                }

                OutlinedTextField(
                    value = templateInput,
                    onValueChange = { templateInput = it },
                    label = { Text("Report Template") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = valuesInput,
                    onValueChange = { valuesInput = it },
                    label = { Text("Today's Values / Updates") },
                    placeholder = { Text("Enter numbers, tasks completed, notes...") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        val key = store.customGeminiKey.trim()
                        if (key.isBlank()) {
                            finalReport = templateInput.replace("{date}", AnuTimeHelper.nowIstFormatted())
                                .replace("{notes}", valuesInput.ifBlank { "-" })
                            return@Button
                        }
                        generating = true
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                AnuTextChatClient.generateReply(
                                    apiKey = key,
                                    systemInstruction = "Fill in the WhatsApp report template cleanly using the user's updates and today's IST date (${AnuTimeHelper.nowIstFormatted()}). Output ONLY the clean ready-to-send WhatsApp message.",
                                    history = emptyList(),
                                    latestUserPrompt = "Group: $selectedGroup\nTemplate:\n$templateInput\n\nToday's updates:\n$valuesInput",
                                    tools = JSONArray(),
                                    executeTool = { _, _ -> "" }
                                )
                            }
                            generating = false
                            finalReport = res.getOrElse { "Error: ${it.message}" }
                        }
                    },
                    enabled = !generating,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (generating) "Preparing..." else "Generate Clean Report", color = Color.White, fontSize = 12.5.sp)
                }

                if (finalReport.isNotBlank()) {
                    OutlinedTextField(
                        value = finalReport,
                        onValueChange = { finalReport = it },
                        label = { Text("Ready to Send (Editable)") },
                        minLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(finalReport))
                                Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
                            },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f)
                        ) { Text("Copy", fontSize = 12.sp) }
                        Button(
                            onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, finalReport)
                                    setPackage("com.whatsapp")
                                }
                                runCatching { context.startActivity(intent) }.onFailure {
                                    context.startActivity(Intent.createChooser(intent.setPackage(null), "Share Report"))
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366)),
                            modifier = Modifier.weight(1.3f)
                        ) { Text("Share to WhatsApp", fontSize = 12.sp, color = Color.White) }
                    }
                }
            }
        }
    }
}
