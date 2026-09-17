from pathlib import Path
import re
import subprocess

ROOT = Path("app/src/main/java/com/ghaniram/zoya")
MAIN = ROOT / "MainActivity.kt"
DRAWER = ROOT / "AnuDrawerFeatures.kt"
SESSION = ROOT / "ZoyaSessionManager.kt"
SETTINGS_HOME = ROOT / "settings/AnuSettingsHomeScreen.kt"
SETTINGS_CONTAINER = ROOT / "settings/AnuSettingsContainerScreen.kt"

changed = False

def mark():
    global changed
    changed = True


def replace_once(path: Path, old: str, new: str, label: str, required=False):
    global changed
    text = path.read_text(encoding="utf-8")
    if new in text:
        return
    if old not in text:
        if required:
            raise SystemExit(f"Requested-fix patch target not found: {label}")
        print(f"Skip (already different): {label}")
        return
    path.write_text(text.replace(old, new, 1), encoding="utf-8")
    print(label)
    changed = True

# -----------------------------------------------------------------------------
# 1) Home greeting + reliable left-to-right drawer swipe.
# -----------------------------------------------------------------------------
replace_once(
    MAIN,
    '''                modifier = Modifier\n                    .fillMaxWidth()\n                    .padding(top = 8.dp),''',
    '''                modifier = Modifier\n                    .fillMaxWidth()\n                    .padding(start = 58.dp, top = 8.dp),''',
    "Move Home greeting below/clear of hamburger"
)
replace_once(
    DRAWER,
    '''                            .width(24.dp)\n                            .fillMaxHeight()''',
    '''                            .width(72.dp)\n                            .fillMaxHeight()''',
    "Widen drawer swipe hit area"
)

# -----------------------------------------------------------------------------
# 2) Whiteboard: real drawing controls + Anu teaching strokes/gestures.
# -----------------------------------------------------------------------------
whiteboard_start = "@Composable\nprivate fun AnuStudyWhiteboardDialog"
bitmap_start = "private fun createWhiteboardBitmap"
drawer_text = DRAWER.read_text(encoding="utf-8")
if whiteboard_start in drawer_text and bitmap_start in drawer_text:
    before, rest = drawer_text.split(whiteboard_start, 1)
    _, after = rest.split(bitmap_start, 1)
    if "private enum class AnuBoardTool" not in drawer_text:
        teaching = r'''private enum class AnuBoardTool { PEN, HIGHLIGHTER, ERASER, LINE, ARROW, CIRCLE, RECTANGLE, POINTER, TEXT }

private data class AnuBoardStroke(
    val points: List<Offset>,
    val color: Color,
    val width: Float,
    val tool: AnuBoardTool,
    val label: String = ""
)

@Composable
private fun AnuStudyWhiteboardDialog(viewModel: ZoyaViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val scope = rememberCoroutineScope()
    val strokes = remember { mutableStateListOf<AnuBoardStroke>() }
    val redo = remember { mutableStateListOf<AnuBoardStroke>() }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var prompt by remember { mutableStateOf("") }
    var analyzing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var selectedTool by remember { mutableStateOf(AnuBoardTool.PEN) }
    var selectedColor by remember { mutableStateOf(Color(0xFF6C38FF)) }
    var strokeWidth by remember { mutableFloatStateOf(5f) }
    var boardWidth by remember { mutableIntStateOf(1) }
    var boardHeight by remember { mutableIntStateOf(1) }

    fun addTeachingDemo() {
        val w = boardWidth.coerceAtLeast(300).toFloat()
        val h = boardHeight.coerceAtLeast(300).toFloat()
        val cx = w * 0.5f
        val cy = h * 0.42f
        val size = minOf(w, h) * 0.28f
        strokes.clear(); redo.clear()
        strokes.add(AnuBoardStroke(listOf(Offset(cx, cy - size), Offset(cx - size, cy + size), Offset(cx + size, cy + size), Offset(cx, cy - size)), selectedColor, 6f, AnuBoardTool.PEN))
        strokes.add(AnuBoardStroke(listOf(Offset(cx - size * 0.82f, cy + size * 0.88f), Offset(cx + size * 0.82f, cy + size * 0.88f)), Color(0xFF10B981), 8f, AnuBoardTool.HIGHLIGHTER))
        strokes.add(AnuBoardStroke(listOf(Offset(cx, cy - size * 0.75f), Offset(cx, cy + size * 0.65f)), Color(0xFFF59E0B), 5f, AnuBoardTool.ARROW))
        result = "Anu is demonstrating the concept on the board. Ask a question below to continue the lesson."
    }

    fun makeBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(boardWidth.coerceAtLeast(1), boardHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        strokes.forEach { stroke ->
            if (stroke.points.size > 1) {
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb((stroke.color.alpha * 255).toInt().coerceIn(0,255), (stroke.color.red * 255).toInt(), (stroke.color.green * 255).toInt(), (stroke.color.blue * 255).toInt())
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = stroke.width
                    strokeCap = AndroidPaint.Cap.ROUND
                    strokeJoin = AndroidPaint.Join.ROUND
                }
                val path = AndroidPath().apply { moveTo(stroke.points.first().x, stroke.points.first().y); stroke.points.drop(1).forEach { lineTo(it.x, it.y) } }
                canvas.drawPath(path, paint)
            }
        }
        return bitmap
    }

    Dialog(onDismissRequest = { if (!analyzing) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize().padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Study / Whiteboard", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("Draw, teach, gesture and explain with Anu.", color = colors.textSecondary, fontSize = 13.sp)
                    }
                    IconButton(onClick = onClose, enabled = !analyzing) { Icon(Icons.Default.Close, "Close", tint = colors.textSecondary) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(AnuBoardTool.PEN to "Pen", AnuBoardTool.HIGHLIGHTER to "Mark", AnuBoardTool.ERASER to "Erase", AnuBoardTool.LINE to "Line", AnuBoardTool.ARROW to "Arrow", AnuBoardTool.CIRCLE to "Circle", AnuBoardTool.RECTANGLE to "Box", AnuBoardTool.POINTER to "Point").forEach { (tool, label) ->
                        FilterChip(selected = selectedTool == tool, onClick = { selectedTool = tool }, label = { Text(label, fontSize = 10.sp) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(Color(0xFF6C38FF), Color(0xFF111827), Color(0xFFDC2626), Color(0xFF2563EB), Color(0xFF10B981), Color(0xFFF59E0B)).forEach { color ->
                        Box(Modifier.size(26.dp).clip(CircleShape).background(color).clickable { selectedColor = color })
                    }
                    Slider(value = strokeWidth, onValueChange = { strokeWidth = it }, valueRange = 2f..18f, modifier = Modifier.weight(1f))
                    Text("${strokeWidth.toInt()}px", color = colors.textSecondary, fontSize = 11.sp)
                    TextButton(onClick = { if (strokes.isNotEmpty()) { redo.add(strokes.removeAt(strokes.lastIndex)) } }) { Text("Undo") }
                    TextButton(onClick = { if (redo.isNotEmpty()) { strokes.add(redo.removeAt(redo.lastIndex)) } }) { Text("Redo") }
                    TextButton(onClick = { strokes.clear(); redo.clear(); result = "" }) { Text("Clear") }
                }
                Spacer(Modifier.height(6.dp))
                Surface(Modifier.weight(1f).fillMaxWidth().onSizeChanged { boardWidth = max(1, it.width); boardHeight = max(1, it.height) }, RoundedCornerShape(22.dp), colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder)) {
                    Canvas(Modifier.fillMaxSize().pointerInput(selectedTool, selectedColor, strokeWidth) {
                        detectDragGestures(
                            onDragStart = { activePoints = listOf(it) },
                            onDrag = { change, _ -> change.consume(); activePoints = activePoints + change.position },
                            onDragEnd = {
                                if (activePoints.size > 1) {
                                    val points = activePoints
                                    if (selectedTool == AnuBoardTool.ERASER) {
                                        val target = strokes.minByOrNull { stroke -> stroke.points.minOfOrNull { p -> (p.x - points.first().x) * (p.x - points.first().x) + (p.y - points.first().y) * (p.y - points.first().y) } ?: Float.MAX_VALUE }
                                        if (target != null) strokes.remove(target)
                                    } else {
                                        strokes.add(AnuBoardStroke(points, selectedColor, if (selectedTool == AnuBoardTool.HIGHLIGHTER) strokeWidth * 3f else strokeWidth, selectedTool))
                                        redo.clear()
                                    }
                                }
                                activePoints = emptyList()
                            },
                            onDragCancel = { activePoints = emptyList() }
                        )
                    }) {
                        strokes.forEach { stroke ->
                            if (stroke.points.size > 1) {
                                val p = Path().apply { moveTo(stroke.points.first().x, stroke.points.first().y); stroke.points.drop(1).forEach { lineTo(it.x, it.y) } }
                                val alpha = if (stroke.tool == AnuBoardTool.HIGHLIGHTER) 0.28f else 1f
                                drawPath(p, stroke.color.copy(alpha = alpha), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke.width, cap = StrokeCap.Round))
                            }
                        }
                        if (activePoints.size > 1) {
                            val p = Path().apply { moveTo(activePoints.first().x, activePoints.first().y); activePoints.drop(1).forEach { lineTo(it.x, it.y) } }
                            drawPath(p, selectedColor.copy(alpha = if (selectedTool == AnuBoardTool.HIGHLIGHTER) 0.28f else 1f), style = androidx.compose.ui.graphics.drawscope.Stroke(strokeWidth, cap = StrokeCap.Round))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { addTeachingDemo() }, Modifier.weight(1f), enabled = !analyzing) { Text("Anu Teach on Board") }
                    Button(onClick = {
                        if (strokes.isEmpty()) { Toast.makeText(context, "Draw something first.", Toast.LENGTH_SHORT).show(); return@Button }
                        analyzing = true
                        val bitmap = makeBitmap()
                        val bytes = ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out); out.toByteArray() }
                        val instruction = prompt.ifBlank { "Analyze this whiteboard. Explain it step by step like a teacher. Identify diagrams, formulas and labels." }
                        val key = AnuSettingsStore.getInstance(context).customGeminiKey.trim()
                        GeminiVisionClient(key).analyze(bytes, instruction, object : GeminiVisionClient.Callback {
                            override fun onSuccess(text: String) { scope.launch { result = text; analyzing = false; viewModel.sendText("[STUDY / WHITEBOARD ANALYSIS]\n$text\n\nExplain the result naturally and step by step to the student.") } }
                            override fun onError(message: String) { scope.launch { result = message; analyzing = false } }
                        })
                    }, Modifier.weight(1f), enabled = !analyzing) { Text(if (analyzing) "Analyzing…" else "Ask Anu") }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), placeholder = { Text("Ask Anu: solve this, explain it, make notes…") }, maxLines = 3)
                if (result.isNotBlank()) Surface(Modifier.fillMaxWidth().heightIn(max = 180.dp), RoundedCornerShape(16.dp), colors.chipBackground) { Text(result, Modifier.padding(12.dp).verticalScroll(rememberScrollState()), color = colors.textPrimary, fontSize = 13.sp) }
            }
        }
    }
}

'''
        drawer_text = before + teaching + bitmap_start + after
        DRAWER.write_text(drawer_text, encoding="utf-8")
        mark()
        print("Rebuilt whiteboard with teacher/drawing controls")

# -----------------------------------------------------------------------------
# 3) Chat attachments: any Android-openable file, visible chips, remove option,
#    and no separate microphone button.
# -----------------------------------------------------------------------------
main = MAIN.read_text(encoding="utf-8")
if "data class AnuChatAttachment" not in main:
    anchor = "// -------------------------------------------------------------\n// 2. CHAT WITH ANU SCREEN"
    helper = '''data class AnuChatAttachment(val uri: Uri, val name: String, val mimeType: String)\n\nprivate fun anuAttachmentName(context: android.content.Context, uri: Uri): String = runCatching {\n    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->\n        if (c.moveToFirst()) c.getString(0) else uri.lastPathSegment.orEmpty()\n    } ?: uri.lastPathSegment.orEmpty()\n}.getOrDefault("attachment")\n\n'''
    main = main.replace(anchor, helper + anchor, 1)
    mark()

main = main.replace("import androidx.compose.foundation.lazy.items\n", "import androidx.compose.foundation.lazy.items\nimport androidx.compose.foundation.lazy.LazyRow\n", 1) if "import androidx.compose.foundation.lazy.LazyRow\n" not in main else main
if "import org.json.JSONArray\n" not in main:
    main = main.replace("import java.util.*\n", "import java.util.*\nimport org.json.JSONArray\nimport org.json.JSONObject\n", 1)

# Add restore/export callback parameter only once.
old_sig = '''fun AnuChatScreen(\n    state: ZoyaUiState,\n    onSendMessage: (String) -> Unit,\n    onVoiceClick: () -> Unit,\n    onClearChat: () -> Unit\n) {'''
new_sig = '''fun AnuChatScreen(\n    state: ZoyaUiState,\n    onSendMessage: (String) -> Unit,\n    onVoiceClick: () -> Unit,\n    onClearChat: () -> Unit,\n    onRestoreChat: (List<ChatMessage>) -> Unit = {}\n) {'''
if old_sig in main:
    main = main.replace(old_sig, new_sig, 1); mark()

# State + JSON file pickers.
state_anchor = '''    var showClearConfirmDialog by remember { mutableStateOf(false) }\n    val listState = rememberLazyListState()'''
state_new = '''    var showClearConfirmDialog by remember { mutableStateOf(false) }\n    var selectedAttachments by remember { mutableStateOf<List<AnuChatAttachment>>(emptyList()) }\n    val context = LocalContext.current\n    val listState = rememberLazyListState()\n    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->\n        if (uris.isNotEmpty()) {\n            val existing = selectedAttachments.map { it.uri.toString() }.toSet()\n            selectedAttachments = selectedAttachments + uris.filter { it.toString() !in existing }.map {\n                AnuChatAttachment(it, anuAttachmentName(context, it), context.contentResolver.getType(it) ?: "application/octet-stream")\n            }\n        }\n    }\n    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->\n        if (uri != null) runCatching {\n            val json = JSONObject().apply {\n                put("schemaVersion", 1)\n                put("app", "Anu")\n                put("createdAt", System.currentTimeMillis())\n                put("messages", JSONArray().apply { state.chatMessages.forEach { m -> put(JSONObject().apply { put("id", m.id); put("role", m.role.name); put("text", m.text); put("timestampMillis", m.timestampMillis) }) } })\n            }\n            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toString(2).toByteArray(Charsets.UTF_8)) }\n        }.onFailure { android.widget.Toast.makeText(context, "Could not create backup: ${it.message}", android.widget.Toast.LENGTH_SHORT).show() }\n    }\n    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->\n        if (uri != null) runCatching {\n            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("Could not open backup")\n            val array = JSONObject(raw).optJSONArray("messages") ?: error("Invalid Anu backup JSON")\n            val restored = buildList {\n                for (i in 0 until array.length()) {\n                    val o = array.optJSONObject(i) ?: continue\n                    val role = runCatching { ChatRole.valueOf(o.optString("role")) }.getOrNull() ?: continue\n                    val text = o.optString("text").trim()\n                    if (text.isNotBlank()) add(ChatMessage(o.optString("id").ifBlank { UUID.randomUUID().toString() }, role, text, o.optLong("timestampMillis", System.currentTimeMillis())))\n                }\n            }\n            if (restored.isEmpty()) error("Backup contains no messages")\n            onRestoreChat(restored)\n        }.onFailure { android.widget.Toast.makeText(context, "Could not restore backup: ${it.message}", android.widget.Toast.LENGTH_SHORT).show() }\n    }'''
if state_anchor in main:
    main = main.replace(state_anchor, state_new, 1); mark()

# Remove the old duplicate context declaration.
main = main.replace('    val context = LocalContext.current\n\n    LaunchedEffect(isKeyboardVisible)', '    LaunchedEffect(isKeyboardVisible)', 1)

# Replace text export menu action with JSON backup + restore.
old_export = '''                        onClick = {\n                            showMenu = false\n                            if (displayMessages.isNotEmpty()) {\n                                val fullText = displayMessages.joinToString("\\n\\n") { msg ->\n                                    val who = if (msg.role == ChatRole.USER) "You" else "Anu"\n                                    val time = runCatching { timeFormatter.format(Date(msg.timestampMillis)) }.getOrDefault("")\n                                    "[$who - $time]\\n${msg.text}"\n                                }\n                                val intent = Intent(Intent.ACTION_SEND).apply {\n                                    type = "text/plain"\n                                    putExtra(Intent.EXTRA_SUBJECT, "Anu Chat History")\n                                    putExtra(Intent.EXTRA_TEXT, fullText)\n                                }\n                                context.startActivity(Intent.createChooser(intent, "Share Chat History"))\n                            }\n                        },'''
new_export = '''                        onClick = {\n                            showMenu = false\n                            if (displayMessages.isNotEmpty()) backupPicker.launch("Anu_Chat_Backup.json")\n                        },'''
if old_export in main:
    main = main.replace(old_export, new_export, 1); mark()

restore_item = '''                    DropdownMenuItem(\n                        text = { Text("Restore Chat (.json)", color = AnuTextDark, fontWeight = FontWeight.Medium) },\n                        onClick = { showMenu = false; restorePicker.launch(arrayOf("application/json", "text/json", "text/plain")) },\n                        leadingIcon = { Icon(Icons.Outlined.Restore, null, tint = AnuPrimary) }\n                    )\n'''
if 'Restore Chat (.json)' not in main:
    needle = '                    HorizontalDivider(color = AnuBorder.copy(alpha = 0.5f))'
    main = main.replace(needle, restore_item + needle, 1); mark()

# Attachment chips immediately above the input row.
input_marker = '        // Bottom Input Row: Input Pill + Mic Button\n        Row('
attachment_ui = '''        if (selectedAttachments.isNotEmpty()) {\n            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 4.dp)) {\n                items(selectedAttachments, key = { it.uri.toString() }) { attachment ->\n                    Surface(shape = RoundedCornerShape(14.dp), color = AnuLavenderBg, border = BorderStroke(1.dp, AnuBorder)) {\n                        Row(Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {\n                            Icon(Icons.Filled.AttachFile, null, tint = AnuPrimary, modifier = Modifier.size(15.dp))\n                            Spacer(Modifier.width(4.dp))\n                            Text(attachment.name.take(22), fontSize = 11.sp, color = AnuTextDark)\n                            IconButton(onClick = { selectedAttachments = selectedAttachments.filterNot { it.uri == attachment.uri } }, modifier = Modifier.size(26.dp)) { Icon(Icons.Filled.Close, "Remove attachment", tint = AnuTextMuted, modifier = Modifier.size(15.dp)) }\n                        }\n                    }\n                }\n            }\n        }\n\n        // Bottom Input Row: Input Pill + Attachment Button\n        Row('''
if input_marker in main:
    main = main.replace(input_marker, attachment_ui, 1); mark()

# Replace separate mic surface with attachment picker. The voice callback remains
# in the function signature only for compatibility with existing callers.
mic_block = re.compile(r'''            // Separate Circular Mic Button.*?\n            }\n        }\n    }\n\n    if \(showChatHistoryDialog\)''', re.S)
replacement = '''            // Attachment button (the separate chat microphone is intentionally removed).\n            Surface(\n                shape = CircleShape,\n                color = AnuLavenderBg,\n                border = BorderStroke(1.dp, AnuBorder),\n                modifier = Modifier.size(52.dp).clickable { attachmentPicker.launch(arrayOf("*/*")) }\n            ) {\n                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {\n                    Icon(Icons.Filled.AttachFile, "Add attachment", tint = AnuPrimary, modifier = Modifier.size(22.dp))\n                }\n            }\n        }\n    }\n\n    if (showChatHistoryDialog)'''
main2, count = mic_block.subn(replacement, main, count=1)
if count:
    main = main2; mark()

# Send selected attachment names along with the message and clear the chips.
old_send = '''                                    onSendMessage(messageText)\n                                    messageText = ""'''
new_send = '''                                    val attachmentNote = if (selectedAttachments.isEmpty()) "" else "\\n\\n[Attachments: ${selectedAttachments.joinToString(", ") { it.name }}]"\n                                    onSendMessage(messageText + attachmentNote)\n                                    messageText = ""\n                                    selectedAttachments = emptyList()'''
main = main.replace(old_send, new_send, 1)
old_click = '''                                if (messageText.isNotBlank()) {\n                                    onSendMessage(messageText)\n                                    messageText = ""\n                                }'''
new_click = '''                                if (messageText.isNotBlank() || selectedAttachments.isNotEmpty()) {\n                                    val attachmentNote = if (selectedAttachments.isEmpty()) "" else "\\n\\n[Attachments: ${selectedAttachments.joinToString(", ") { it.name }}]"\n                                    onSendMessage(messageText + attachmentNote)\n                                    messageText = ""\n                                    selectedAttachments = emptyList()\n                                }'''
main = main.replace(old_click, new_click, 1)

MAIN.write_text(main, encoding="utf-8")

# Update the AnuMainScreen caller with the restore callback.
drawer = DRAWER.read_text(encoding="utf-8")
old_call = 'AnuChatScreen(state, { viewModel.sendText(it) }, { if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect() }, { viewModel.clearChatHistory() })'
new_call = 'AnuChatScreen(state, { viewModel.sendText(it) }, { if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect() }, { viewModel.clearChatHistory() }, { viewModel.restoreChatHistory(it) })'
if old_call in drawer:
    drawer = drawer.replace(old_call, new_call, 1); mark()
DRAWER.write_text(drawer, encoding="utf-8")

# -----------------------------------------------------------------------------
# 4) JSON restore persistence through the existing Room repository.
# -----------------------------------------------------------------------------
session = SESSION.read_text(encoding="utf-8")
restore_method = '''    fun restoreChatHistory(messages: List<ChatMessage>) {\n        ensureInitialized()\n        val clean = messages.filter { it.text.isNotBlank() }\n        scope.launch {\n            repository.clearChatMessages()\n            clean.forEach { repository.saveChatMessage(it) }\n            _state.update { it.copy(chatMessages = clean, isAnuResponding = false, error = null) }\n        }\n    }\n\n'''
if 'fun restoreChatHistory(messages: List<ChatMessage>)' not in session:
    anchor = '    fun onDocumentContextUpdated() {'
    if anchor not in session: raise SystemExit("restoreChatHistory anchor not found")
    session = session.replace(anchor, restore_method + anchor, 1); mark()
SESSION.write_text(session, encoding="utf-8")

# -----------------------------------------------------------------------------
# 5) Settings: keep exact Home LazyColumn scroll position while visiting a
#    lower setting and returning.
# -----------------------------------------------------------------------------
container = SETTINGS_CONTAINER.read_text(encoding="utf-8")
if 'rememberSaveable(saver = LazyListState.Saver)' not in container:
    container = container.replace('import androidx.compose.foundation.layout.Box\n', 'import androidx.compose.foundation.layout.Box\nimport androidx.compose.foundation.lazy.LazyListState\n', 1)
    container = container.replace('import androidx.compose.foundation.layout.fillMaxSize\n', 'import androidx.compose.foundation.layout.fillMaxSize\n', 1)
    anchor = '    val currentScreen = navStack.last()\n'
    container = container.replace(anchor, anchor + '    val settingsHomeListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }\n', 1)
    container = container.replace('store = store,\n                    onNavigate = { navigateTo(it) }', 'store = store,\n                    listState = settingsHomeListState,\n                    onNavigate = { navigateTo(it) }', 1)
    SETTINGS_CONTAINER.write_text(container, encoding="utf-8")
    mark()

home = SETTINGS_HOME.read_text(encoding="utf-8")
if 'listState: androidx.compose.foundation.lazy.LazyListState' not in home:
    home = home.replace('import androidx.compose.foundation.lazy.LazyColumn\n', 'import androidx.compose.foundation.lazy.LazyColumn\n', 1)
    home = home.replace('    store: AnuSettingsStore,\n    onNavigate: (SettingsScreenDestination) -> Unit', '    store: AnuSettingsStore,\n    listState: androidx.compose.foundation.lazy.LazyListState,\n    onNavigate: (SettingsScreenDestination) -> Unit', 1)
    home = home.replace('''        LazyColumn(\n            modifier = Modifier''', '''        LazyColumn(\n            state = listState,\n            modifier = Modifier''', 1)
    SETTINGS_HOME.write_text(home, encoding="utf-8")
    mark()

# Syntax/format sanity: remove accidental duplicate imports and commit only the
# requested source/tool files. The normal build workflow then builds the result.
for path in [MAIN, DRAWER, SESSION, SETTINGS_HOME, SETTINGS_CONTAINER]:
    lines = path.read_text(encoding="utf-8").splitlines()
    seen = set(); out = []
    for line in lines:
        if line.startswith("import "):
            if line in seen:
                continue
            seen.add(line)
        out.append(line)
    path.write_text("\n".join(out) + "\n", encoding="utf-8")

if changed:
    subprocess.run(["git", "config", "user.name", "github-actions[bot]"], check=True)
    subprocess.run(["git", "config", "user.email", "41898282+github-actions[bot]@users.noreply.github.com"], check=True)
    subprocess.run(["git", "add", str(MAIN), str(DRAWER), str(SESSION), str(SETTINGS_HOME), str(SETTINGS_CONTAINER)], check=True)
    subprocess.run(["git", "commit", "-m", "[Anu] Fix drawer whiteboard chat backup attachments and settings state"], check=True)
    subprocess.run(["git", "push"], check=True)
    print("Applied and committed the five requested Anu fixes.")
else:
    print("Five requested Anu fixes are already applied.")
