from pathlib import Path
import re

ROOT = Path("app/src/main/java/com/ghaniram/zoya")
MAIN = ROOT / "MainActivity.kt"
DRAWER = ROOT / "AnuDrawerFeatures.kt"
SETTINGS_CONTAINER = ROOT / "settings/AnuSettingsContainerScreen.kt"
BACKUP = ROOT / "settings/AnuBackupRestoreScreen.kt"
MEMORY = ROOT / "MemoryStore.kt"
SESSION = ROOT / "ZoyaSessionManager.kt"

changed = False

def write_if_changed(path, text):
    global changed
    old = path.read_text(encoding="utf-8")
    if old != text:
        path.write_text(text, encoding="utf-8")
        changed = True
        print(f"Updated {path}")

# 1) Drawer: observe horizontal swipes from the entire screen and keep the
#    hamburger button reliable. Do not consume taps so existing UI remains clickable.
drawer = DRAWER.read_text(encoding="utf-8")
old_gesture = '''                if (currentTab == AnuNavTab.HOME && !drawerOpen) {\n                    Surface(onClick = { drawerOpen = true }, modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp), shape = RoundedCornerShape(16.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), shadowElevation = 4.dp) {\n                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.Menu, "Open Anu menu", tint = colors.textPrimary) }\n                    }\n                    Box(\n                        modifier = Modifier\n                            .align(Alignment.CenterStart)\n                            .width(72.dp)\n                            .fillMaxHeight()\n                            .pointerInput(Unit) {\n                                var totalDrag = 0f\n                                detectHorizontalDragGestures(\n                                    onDragStart = { totalDrag = 0f },\n                                    onHorizontalDrag = { change, dragAmount ->\n                                        if (dragAmount > 0f) {\n                                            totalDrag += dragAmount\n                                            change.consume()\n                                        }\n                                    },\n                                    onDragEnd = { if (totalDrag > 72f) drawerOpen = true },\n                                    onDragCancel = { totalDrag = 0f }\n                                )\n                            }\n                    )\n                }\n                if (currentTab == AnuNavTab.CHAT && !drawerOpen) {\n                    Surface(onClick = { extraRoute = AnuDrawerRoute.DOCUMENTS }, modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp).size(50.dp), shape = RoundedCornerShape(17.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), shadowElevation = 5.dp) {\n                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.AttachFile, "Upload document", tint = colors.accentPrimary) }\n                    }\n                }'''
new_gesture = '''                // Full-screen edge-to-edge drawer gesture. The pointer observer does not\n                // consume events, so buttons, fields and navigation remain fully clickable.\n                if (!drawerOpen) {\n                    Box(\n                        modifier = Modifier\n                            .fillMaxSize()\n                            .pointerInput(Unit) {\n                                var totalDrag = 0f\n                                var tracking = false\n                                detectHorizontalDragGestures(\n                                    onDragStart = { totalDrag = 0f; tracking = true },\n                                    onHorizontalDrag = { _, dragAmount ->\n                                        if (tracking && dragAmount > 0f) totalDrag += dragAmount\n                                    },\n                                    onDragEnd = {\n                                        if (tracking && totalDrag >= 72f) drawerOpen = true\n                                        tracking = false\n                                    },\n                                    onDragCancel = { tracking = false; totalDrag = 0f }\n                                )\n                            }\n                    )\n                }\n                if (currentTab == AnuNavTab.HOME && !drawerOpen) {\n                    Surface(\n                        onClick = { drawerOpen = true },\n                        modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp),\n                        shape = RoundedCornerShape(16.dp),\n                        color = colors.cardBackground,\n                        border = BorderStroke(1.dp, colors.cardBorder),\n                        shadowElevation = 4.dp\n                    ) {\n                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {\n                            Icon(Icons.Default.Menu, "Open Anu menu", tint = colors.textPrimary)\n                        }\n                    }\n                }'''
if old_gesture in drawer:
    drawer = drawer.replace(old_gesture, new_gesture, 1)
    write_if_changed(DRAWER, drawer)

# 2) Chat: remove the unused voice callback and the parent-level document button.
#    The paperclip inside the Chat screen is the only upload entry point.
main = MAIN.read_text(encoding="utf-8")
main = main.replace('''                            onSendMessage = { text -> viewModel.sendText(text) },\n                            onVoiceClick = {\n                                if (!micPermissionGranted) {\n                                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)\n                                } else {\n                                    if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect()\n                                    else viewModel.disconnect()\n                                }\n                            },\n                            onClearChat = { viewModel.clearChatHistory() }''', '''                            onSendMessage = { text -> viewModel.sendText(text) },\n                            onClearChat = { viewModel.clearChatHistory() }''', 1)
main = main.replace('''    onSendMessage: (String) -> Unit,\n    onVoiceClick: () -> Unit,\n    onClearChat: () -> Unit,''', '''    onSendMessage: (String) -> Unit,\n    onClearChat: () -> Unit,''', 1)
# Persist URI permission when the provider supports it, so selected files remain usable after picker dismissal.
old_picker = '''    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->\n        if (uris.isNotEmpty()) {\n            val existing = selectedAttachments.map { it.uri.toString() }.toSet()\n            selectedAttachments = selectedAttachments + uris.filter { it.toString() !in existing }.map {\n                AnuChatAttachment(it, anuAttachmentName(context, it), context.contentResolver.getType(it) ?: "application/octet-stream")\n            }\n        }\n    }'''
new_picker = '''    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->\n        if (uris.isNotEmpty()) {\n            val existing = selectedAttachments.map { it.uri.toString() }.toSet()\n            uris.forEach { uri ->\n                runCatching {\n                    context.contentResolver.takePersistableUriPermission(\n                        uri,\n                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION\n                    )\n                }\n            }\n            selectedAttachments = selectedAttachments + uris.filter { it.toString() !in existing }.map {\n                AnuChatAttachment(it, anuAttachmentName(context, it), context.contentResolver.getType(it) ?: "application/octet-stream")\n            }\n        }\n    }'''
if old_picker in main:
    main = main.replace(old_picker, new_picker, 1)
# Make the attachment action visibly explain the selected file and allow attachment-only sending.
main = main.replace('''                                    val attachmentNote = if (selectedAttachments.isEmpty()) "" else "\\n\\n[Attachments: ${selectedAttachments.joinToString(", ") { it.name }}]"\n                                    onSendMessage(messageText + attachmentNote)''', '''                                    val attachmentNote = if (selectedAttachments.isEmpty()) "" else "\\n\\n[Attachments: ${selectedAttachments.joinToString(", ") { it.name }}]"\n                                    onSendMessage(messageText + attachmentNote)''', 2)
write_if_changed(MAIN, main)

# 3) Replace the large whiteboard implementation with a softer compact premium layout.
#    Drawing behavior remains local; tools, undo/redo, teach and Ask Anu stay available.
drawer = DRAWER.read_text(encoding="utf-8")
start = drawer.find('@Composable\nprivate fun AnuStudyWhiteboardDialog')
end = drawer.find('\nprivate fun createWhiteboardBitmap', start)
if start >= 0 and end > start:
    whiteboard = r'''@Composable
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
    var strokeWidth by remember { mutableFloatStateOf(4f) }
    var boardWidth by remember { mutableIntStateOf(1) }
    var boardHeight by remember { mutableIntStateOf(1) }

    fun addTeachingDemo() {
        val w = boardWidth.coerceAtLeast(320).toFloat()
        val h = boardHeight.coerceAtLeast(260).toFloat()
        val cx = w * 0.5f
        val cy = h * 0.43f
        val size = minOf(w, h) * 0.24f
        strokes.clear(); redo.clear()
        strokes.add(AnuBoardStroke(listOf(Offset(cx, cy - size), Offset(cx - size, cy + size), Offset(cx + size, cy + size), Offset(cx, cy - size)), selectedColor, 5f, AnuBoardTool.PEN))
        strokes.add(AnuBoardStroke(listOf(Offset(cx - size * .82f, cy + size * .88f), Offset(cx + size * .82f, cy + size * .88f)), Color(0xFF10B981), 7f, AnuBoardTool.HIGHLIGHTER))
        strokes.add(AnuBoardStroke(listOf(Offset(cx, cy - size * .72f), Offset(cx, cy + size * .58f)), Color(0xFFF59E0B), 4f, AnuBoardTool.ARROW))
        result = "Anu added a small teaching example. Draw over it or ask Anu to explain it."
    }

    fun makeBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(boardWidth.coerceAtLeast(1), boardHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        strokes.forEach { stroke ->
            if (stroke.points.size > 1) {
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb((stroke.color.alpha * 255).toInt().coerceIn(0, 255), (stroke.color.red * 255).toInt(), (stroke.color.green * 255).toInt(), (stroke.color.blue * 255).toInt())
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
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = colors.background
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Study / Whiteboard", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Text("A calm space to draw, teach and think with Anu", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    Surface(shape = CircleShape, color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), onClick = onClose) {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(Icons.Default.Close, "Close", tint = colors.textSecondary, modifier = Modifier.size(20.dp)) }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Surface(shape = RoundedCornerShape(18.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            AnuBoardTool.PEN to "Pen", AnuBoardTool.HIGHLIGHTER to "Highlight", AnuBoardTool.ERASER to "Erase",
                            AnuBoardTool.LINE to "Line", AnuBoardTool.ARROW to "Arrow", AnuBoardTool.CIRCLE to "Circle", AnuBoardTool.RECTANGLE to "Box", AnuBoardTool.POINTER to "Point"
                        ).forEach { (tool, label) ->
                            FilterChip(selected = selectedTool == tool, onClick = { selectedTool = tool }, label = { Text(label, fontSize = 10.sp) })
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(Color(0xFF6C38FF), Color(0xFF111827), Color(0xFFDC2626), Color(0xFF2563EB), Color(0xFF10B981), Color(0xFFF59E0B)).forEach { color ->
                        Surface(shape = CircleShape, color = color, border = if (selectedColor == color) BorderStroke(2.dp, colors.textPrimary) else null, onClick = { selectedColor = color }) {
                            Box(Modifier.size(24.dp))
                        }
                    }
                    Slider(value = strokeWidth, onValueChange = { strokeWidth = it }, valueRange = 2f..14f, modifier = Modifier.weight(1f))
                    Text("${strokeWidth.toInt()}px", color = colors.textSecondary, fontSize = 10.sp)
                    TextButton(onClick = { if (strokes.isNotEmpty()) redo.add(strokes.removeAt(strokes.lastIndex)) }) { Text("Undo", fontSize = 11.sp) }
                    TextButton(onClick = { if (redo.isNotEmpty()) strokes.add(redo.removeAt(redo.lastIndex)) }) { Text("Redo", fontSize = 11.sp) }
                    TextButton(onClick = { strokes.clear(); redo.clear(); result = "" }) { Text("Clear", fontSize = 11.sp) }
                }

                Spacer(Modifier.height(8.dp))
                Surface(
                    Modifier.weight(1f).fillMaxWidth().onSizeChanged { boardWidth = max(1, it.width); boardHeight = max(1, it.height) },
                    RoundedCornerShape(26.dp), colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), shadowElevation = 3.dp
                ) {
                    Canvas(Modifier.fillMaxSize().padding(4.dp).pointerInput(selectedTool, selectedColor, strokeWidth) {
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
                                drawPath(p, stroke.color.copy(alpha = if (stroke.tool == AnuBoardTool.HIGHLIGHTER) .24f else 1f), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke.width, cap = StrokeCap.Round))
                            }
                        }
                        if (activePoints.size > 1) {
                            val p = Path().apply { moveTo(activePoints.first().x, activePoints.first().y); activePoints.drop(1).forEach { lineTo(it.x, it.y) } }
                            drawPath(p, selectedColor.copy(alpha = if (selectedTool == AnuBoardTool.HIGHLIGHTER) .24f else 1f), style = androidx.compose.ui.graphics.drawscope.Stroke(strokeWidth, cap = StrokeCap.Round))
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { addTeachingDemo() }, Modifier.weight(1f), enabled = !analyzing, shape = RoundedCornerShape(16.dp)) { Text("✦ Anu Teach", fontSize = 12.sp) }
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
                    }, Modifier.weight(1f), enabled = !analyzing, shape = RoundedCornerShape(16.dp)) { Text(if (analyzing) "Analyzing…" else "Ask Anu", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), placeholder = { Text("Optional: solve, explain, make notes…", fontSize = 12.sp) }, maxLines = 2, shape = RoundedCornerShape(16.dp))
                if (result.isNotBlank()) {
                    Surface(Modifier.fillMaxWidth().heightIn(max = 130.dp), RoundedCornerShape(16.dp), colors.chipBackground) {
                        Text(result, Modifier.padding(11.dp).verticalScroll(rememberScrollState()), color = colors.textPrimary, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
            }
        }
    }
}
'''
    drawer = drawer[:start] + whiteboard + drawer[end:]
    write_if_changed(DRAWER, drawer)

# 4) Settings Backup: use Android's document picker so .json is saved as a real
#    user-visible device file, and restore from a JSON file instead of cache-only storage.
backup = BACKUP.read_text(encoding="utf-8")
backup = backup.replace('import androidx.compose.foundation.background\n', 'import androidx.activity.compose.rememberLauncherForActivityResult\nimport androidx.activity.result.contract.ActivityResultContracts\nimport androidx.compose.foundation.background\n', 1)
backup = backup.replace('import java.io.File\n', '', 1)
anchor = '''    var restoreJsonInput by remember { mutableStateOf("") }'''
insert = '''    var restoreJsonInput by remember { mutableStateOf("") }\n\n    val exportJson = remember(state.memories, state.chatMessages.size) {\n        store.exportBackupJson(state.memories, state.chatMessages.size)\n    }\n    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->\n        if (uri != null) runCatching {\n            context.contentResolver.openOutputStream(uri)?.use { it.write(exportJson.toByteArray(Charsets.UTF_8)) }\n            lastBackupStatus = "Saved as ${uri.lastPathSegment ?: "Anu_Backup.json"}"\n            Toast.makeText(context, "Anu JSON backup saved to device", Toast.LENGTH_SHORT).show()\n        }.onFailure { Toast.makeText(context, "Could not save backup: ${it.message}", Toast.LENGTH_SHORT).show() }\n    }\n    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->\n        if (uri != null) runCatching {\n            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("Could not open file")\n            val root = org.json.JSONObject(raw)\n            val memories = root.optJSONArray("memories")\n            var restored = 0\n            if (memories != null) {\n                for (i in 0 until memories.length()) {\n                    val fact = memories.optString(i).trim()\n                    if (fact.isNotBlank()) {\n                        context.getSharedPreferences("zoya_memories", android.content.Context.MODE_PRIVATE).let { prefs ->\n                            val current = (prefs.getString("facts", "") ?: "").split("\\u0001").filter { it.isNotBlank() }.toMutableList()\n                            if (current.none { it.equals(fact, true) }) { current.add(fact); prefs.edit().putString("facts", current.takeLast(100).joinToString("\\u0001")).apply(); restored++ }\n                        }\n                    }\n                }\n            }\n            lastBackupStatus = "Restored $restored new memories from JSON"\n            Toast.makeText(context, "JSON backup restored", Toast.LENGTH_SHORT).show()\n        }.onFailure { Toast.makeText(context, "Invalid Anu JSON backup: ${it.message}", Toast.LENGTH_SHORT).show() }\n    }'''
if anchor in backup and 'val exportLauncher = rememberLauncherForActivityResult' not in backup:
    backup = backup.replace(anchor, insert, 1)
old_save = '''                                val json = store.exportBackupJson(state.memories, conversationsCount)\n                                runCatching {\n                                    val file = File(context.cacheDir, "anu_backup_${System.currentTimeMillis()}.json")\n                                    file.writeText(json)\n                                    lastBackupStatus = "Saved backup to ${file.name} (${file.length()} bytes)"\n                                    Toast.makeText(context, "Backup saved to device storage!", Toast.LENGTH_SHORT).show()\n                                }.onFailure {\n                                    Toast.makeText(context, "Failed to write backup file", Toast.LENGTH_SHORT).show()\n                                }'''
backup = backup.replace(old_save, '''                                exportLauncher.launch("Anu_Backup_${System.currentTimeMillis()}.json")''', 1)
old_restore_button = '''                        onClick = { showRestoreDialog = true },'''
backup = backup.replace(old_restore_button, '''                        onClick = { restoreLauncher.launch(arrayOf("application/json", "text/json", "text/plain")) },''', 1)
# Keep the paste dialog available as a secondary fallback, but make it explicit.
backup = backup.replace('Text("Paste backup file / JSON", fontSize = 12.5.sp, color = colors.textPrimary)', 'Text("Restore .json backup file", fontSize = 12.5.sp, color = colors.textPrimary)', 1)
write_if_changed(BACKUP, backup)

# 5) Preserve every Settings destination's own scrollable state, not just HOME.
container = SETTINGS_CONTAINER.read_text(encoding="utf-8")
if 'rememberSaveableStateHolder' not in container:
    container = container.replace('import androidx.compose.runtime.saveable.rememberSaveable\n', 'import androidx.compose.runtime.saveable.rememberSaveable\nimport androidx.compose.runtime.saveable.rememberSaveableStateHolder\n', 1)
    container = container.replace('''    val settingsHomeListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }''', '''    val settingsHomeListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }\n    val settingsStateHolder = rememberSaveableStateHolder()''', 1)
    container = container.replace('''        ) { target ->\n            when (target) {''', '''        ) { target ->\n            settingsStateHolder.SaveableStateProvider(target.name) {\n                when (target) {''', 1)
    # Close the provider after the when block and before AnimatedContent closes.
    marker = '''                SettingsScreenDestination.OPTIONAL_PLACES -> AnuOptionalPlacesScreen(store = store, onBack = { navigateBack() })\n            }\n        }\n    }'''
    replacement = '''                SettingsScreenDestination.OPTIONAL_PLACES -> AnuOptionalPlacesScreen(store = store, onBack = { navigateBack() })\n                }\n            }\n        }\n    }'''
    if marker in container:
        container = container.replace(marker, replacement, 1)
    else:
        raise SystemExit("Settings container closing marker not found")
    write_if_changed(SETTINGS_CONTAINER, container)

print("Anu polish fixes: no changes needed" if not changed else "Anu polish fixes applied")
