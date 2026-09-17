from pathlib import Path
import re

ROOT = Path("app/src/main/java/com/ghaniram/zoya")
MAIN = ROOT / "MainActivity.kt"
DRAWER = ROOT / "AnuDrawerFeatures.kt"

drawer = DRAWER.read_text(encoding="utf-8")

if "import androidx.compose.ui.zIndex" not in drawer:
    drawer = drawer.replace("import androidx.compose.ui.window.DialogProperties\n", "import androidx.compose.ui.window.DialogProperties\nimport androidx.compose.ui.zIndex\n", 1)

drawer = drawer.replace(
    "modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp),",
    "modifier = Modifier.zIndex(30f).align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp),",
    1,
)
drawer = drawer.replace(
    "        AnimatedVisibility(\n            visible = drawerOpen,",
    "        AnimatedVisibility(\n            modifier = Modifier.zIndex(40f),\n            visible = drawerOpen,",
    1,
)

if "horizontalScroll(rememberScrollState())" not in drawer:
    drawer = drawer.replace(
        "Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {",
        "Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {",
        1,
    )

drawer = drawer.replace(
    "AnuBoardTool.RECTANGLE to \"Box\", AnuBoardTool.POINTER to \"Point\"",
    "AnuBoardTool.RECTANGLE to \"Box\", AnuBoardTool.POINTER to \"Point\", AnuBoardTool.GESTURE to \"Gestures\"",
    1,
)

old_enum = "private enum class AnuBoardTool { PEN, HIGHLIGHTER, ERASER, LINE, ARROW, CIRCLE, RECTANGLE, POINTER, TEXT }"
new_enum = "private enum class AnuBoardTool { PEN, HIGHLIGHTER, ERASER, LINE, ARROW, CIRCLE, RECTANGLE, POINTER, TEXT, GESTURE }"
if "AnuBoardTool.GESTURE" not in drawer:
    drawer = drawer.replace(old_enum, new_enum, 1)

old_canvas = "Canvas(Modifier.fillMaxSize().pointerInput(selectedTool, selectedColor, strokeWidth) {"
new_canvas = "Canvas(Modifier.fillMaxSize().then(if (selectedTool == AnuBoardTool.GESTURE) AnuAdvancedGestureRecognizer.modifier(selectedTool) { event -> result = event.name.replace(\"_\", \" \").replaceFirstChar { it.uppercase() } } else Modifier).pointerInput(selectedTool, selectedColor, strokeWidth) {"
if old_canvas in drawer and "AnuAdvancedGestureRecognizer.modifier(selectedTool)" not in drawer:
    drawer = drawer.replace(old_canvas, new_canvas, 1)

drawer = drawer.replace(
    "onDragStart = { activePoints = listOf(it) },",
    "onDragStart = { if (selectedTool != AnuBoardTool.GESTURE) activePoints = listOf(it) },",
    1,
)
drawer = drawer.replace(
    "onDrag = { change, _ -> change.consume(); activePoints = activePoints + change.position },",
    "onDrag = { change, _ -> if (selectedTool != AnuBoardTool.GESTURE) { change.consume(); activePoints = activePoints + change.position } },",
    1,
)
drawer = drawer.replace(
    "onDragEnd = { if (activePoints.size > 1) {",
    "onDragEnd = { if (selectedTool != AnuBoardTool.GESTURE && activePoints.size > 1) {",
    1,
)
drawer = drawer.replace(
    "Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {",
    "Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {",
    1,
)
DRAWER.write_text(drawer, encoding="utf-8")

main = MAIN.read_text(encoding="utf-8")
if "private fun anuSendAttachments" not in main:
    anchor = "// -------------------------------------------------------------\n// 2. CHAT WITH ANU SCREEN"
    helper = r'''private fun anuSendAttachments(
    context: android.content.Context,
    attachments: List<AnuChatAttachment>,
    prompt: String,
    onSendMessage: (String) -> Unit
) {
    val key = AnuSettingsStore.getInstance(context).customGeminiKey.trim()
    attachments.forEach { attachment ->
        AnuAttachmentProcessor.read(context, attachment.uri).onSuccess { payload ->
            when {
                !payload.text.isNullOrBlank() -> {
                    val content = payload.text.chunked(14000).take(16).mapIndexed { i, part -> "\n\n===== ${payload.name} PART ${i + 1} =====\n$part" }.joinToString("")
                    AnuDocumentContextStore.save(context, payload.name, content)
                    ZoyaSessionManager.onDocumentContextUpdated()
                    onSendMessage(if (prompt.isBlank()) "I uploaded ${payload.name}. Read it and summarize the important points." else prompt)
                }
                payload.bytes != null -> GeminiVisionClient(key).analyze(payload.bytes, if (prompt.isBlank()) "Analyze this attachment (${payload.name}) and explain the important content." else prompt, object : GeminiVisionClient.Callback {
                    override fun onSuccess(text: String) = onSendMessage("[Attachment: ${payload.name}]\n$text")
                    override fun onError(message: String) = onSendMessage("[Attachment: ${payload.name}]\nCould not analyze: $message")
                })
                else -> onSendMessage("[Attachment: ${payload.name}] ${payload.mimeType} was selected, but this file type is not directly readable yet.")
            }
        }.onFailure { error -> onSendMessage("[Attachment: ${attachment.name}] Could not open: ${error.message ?: "unknown error"}") }
    }
}

'''
    if anchor not in main:
        raise SystemExit("Chat screen anchor not found")
    main = main.replace(anchor, helper + anchor, 1)

# Robustly replace the old filename-only attachment send logic. The previous exact
# string replacement was too brittle when Kotlin escaping changed between builds.
attachment_send = re.compile(
    r'''(?ms)^\s*val attachmentNote = if \(selectedAttachments\.isEmpty\(\)\) "" else "\\n\\n\[Attachments: \$\{selectedAttachments\.joinToString\(\", \"\) \{ it\.name \}\}\]"\s*\n\s*onSendMessage\(messageText \+ attachmentNote\)\s*\n\s*messageText = ""\s*\n\s*selectedAttachments = emptyList\(\)'''
)
replacement = '''                                    val prompt = messageText.trim()\n                                    if (selectedAttachments.isEmpty()) onSendMessage(prompt)\n                                    else anuSendAttachments(context, selectedAttachments, prompt, onSendMessage)\n                                    messageText = ""\n                                    selectedAttachments = emptyList()'''
main, count = attachment_send.subn(replacement, main)

# Also handle any already-patched variant and guarantee that both send entry points
# process real file content instead of sending only filenames.
old_direct = '''                                    val attachmentNote = if (selectedAttachments.isEmpty()) "" else "\\n\\n[Attachments: ${selectedAttachments.joinToString(", ") { it.name }}]"\n                                    onSendMessage(messageText + attachmentNote)\n                                    messageText = ""\n                                    selectedAttachments = emptyList()'''
main = main.replace(old_direct, replacement)

MAIN.write_text(main, encoding="utf-8")
print(f"Applied targeted Anu gesture, drawer, whiteboard and chat-upload fixes; attachment send blocks replaced: {count}")
