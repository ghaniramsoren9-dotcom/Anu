from pathlib import Path
import re

ROOT = Path("app/src/main/java/com/ghaniram/zoya")
MAIN = ROOT / "MainActivity.kt"
DRAWER = ROOT / "AnuDrawerFeatures.kt"

# This build-time patch is intentionally limited to the requested gesture, drawer,
# whiteboard and chat-upload fixes. It is idempotent so repeated CI runs are safe.

# -----------------------------------------------------------------------------
# 1) Home hamburger/drawer layering.
# -----------------------------------------------------------------------------
drawer = DRAWER.read_text(encoding="utf-8")
if "import androidx.compose.ui.zIndex" not in drawer:
    drawer = drawer.replace(
        "import androidx.compose.ui.window.DialogProperties\n",
        "import androidx.compose.ui.window.DialogProperties\nimport androidx.compose.ui.zIndex\n",
        1,
    )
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

# -----------------------------------------------------------------------------
# 2) Responsive premium whiteboard + in-app advanced gesture surface.
# -----------------------------------------------------------------------------
start = "private enum class AnuBoardTool"
end = "private fun createWhiteboardBitmap"
if start in drawer and end in drawer:
    a = drawer.index(start)
    b = drawer.index(end, a)
    whiteboard = r'''private enum class AnuBoardTool { PEN, HIGHLIGHTER, ERASER, LINE, ARROW, CIRCLE, RECTANGLE, POINTER, GESTURE }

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
    var boardStyle by rememberSaveable { mutableStateOf("Soft") }

    val boardRadius = when (boardStyle) { "Minimal" -> 18.dp; "Premium" -> 30.dp; else -> 24.dp }

    fun addTeachingDemo() {
        val w = boardWidth.coerceAtLeast(300).toFloat()
        val h = boardHeight.coerceAtLeast(300).toFloat()
        val cx = w * 0.5f
        val cy = h * 0.42f
        val size = minOf(w, h) * 0.24f
        strokes.clear(); redo.clear()
        strokes.add(AnuBoardStroke(listOf(Offset(cx, cy-size), Offset(cx-size, cy+size), Offset(cx+size, cy+size), Offset(cx, cy-size)), selectedColor, 6f, AnuBoardTool.PEN))
        strokes.add(AnuBoardStroke(listOf(Offset(cx-size*.82f, cy+size*.88f), Offset(cx+size*.82f, cy+size*.88f)), Color(0xFF10B981), 8f, AnuBoardTool.HIGHLIGHTER))
        strokes.add(AnuBoardStroke(listOf(Offset(cx, cy-size*.75f), Offset(cx, cy+size*.65f)), Color(0xFFF59E0B), 5f, AnuBoardTool.ARROW))
        result = "Anu ଏହି concept କୁ board ଉପରେ demonstrate କରିଛି। ତଳେ ପ୍ରଶ୍ନ ଲେଖିଲେ step-by-step explain କରିବ।"
    }

    fun makeBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(boardWidth.coerceAtLeast(1), boardHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        strokes.forEach { stroke ->
            if (stroke.points.size > 1) {
                val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb((stroke.color.alpha*255).toInt().coerceIn(0,255), (stroke.color.red*255).toInt(), (stroke.color.green*255).toInt(), (stroke.color.blue*255).toInt())
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = stroke.width
                    strokeCap = AndroidPaint.Cap.ROUND
                    strokeJoin = AndroidPaint.Join.ROUND
                }
                val path = AndroidPath().apply { moveTo(stroke.points.first().x, stroke.points.first().y); stroke.points.drop(1).forEach { lineTo(it.x,it.y) } }
                canvas.drawPath(path, paint)
            }
        }
        return bitmap
    }

    Dialog(onDismissRequest = { if (!analyzing) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Surface(Modifier.fillMaxWidth(), RoundedCornerShape(24.dp), colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), shadowElevation = if (boardStyle == "Premium") 8.dp else 2.dp) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Study / Whiteboard", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Text("Draw • gesture • teach • explain with Anu", color = colors.textSecondary, fontSize = 12.sp)
                        }
                        IconButton(onClick = onClose, enabled = !analyzing) { Icon(Icons.Default.Close, "Close", tint = colors.textSecondary) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("Soft", "Minimal", "Premium").forEach { style ->
                        FilterChip(selected = boardStyle == style, onClick = { boardStyle = style }, label = { Text(style, fontSize = 11.sp) })
                    }
                    Spacer(Modifier.weight(1f))
                    Text("${strokeWidth.toInt()} px", color = colors.textSecondary, fontSize = 11.sp)
                }
                androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(AnuBoardTool.PEN to "Pen", AnuBoardTool.HIGHLIGHTER to "Mark", AnuBoardTool.ERASER to "Erase", AnuBoardTool.LINE to "Line", AnuBoardTool.ARROW to "Arrow", AnuBoardTool.CIRCLE to "Circle", AnuBoardTool.RECTANGLE to "Box", AnuBoardTool.GESTURE to "Gestures")) { (tool,label) ->
                        FilterChip(selected = selectedTool == tool, onClick = { selectedTool = tool }, label = { Text(label, fontSize = 10.sp) })
                    }
                }
                Surface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf(Color(0xFF6C38FF),Color(0xFF111827),Color(0xFFDC2626),Color(0xFF2563EB),Color(0xFF10B981),Color(0xFFF59E0B),Color(0xFFEC4899)).forEach { color ->
                            Box(Modifier.size(25.dp).clip(CircleShape).background(color).clickable { selectedColor=color })
                        }
                        Slider(value=strokeWidth,onValueChange={strokeWidth=it},valueRange=2f..18f,modifier=Modifier.weight(1f))
                        IconButton(onClick={ if(strokes.isNotEmpty()) redo.add(strokes.removeAt(strokes.lastIndex)) }) { Icon(Icons.Default.Undo,"Undo",tint=colors.accentPrimary) }
                        IconButton(onClick={ if(redo.isNotEmpty()) strokes.add(redo.removeAt(redo.lastIndex)) }) { Icon(Icons.Default.Redo,"Redo",tint=colors.accentPrimary) }
                        IconButton(onClick={ strokes.clear(); redo.clear(); result="" }) { Icon(Icons.Default.DeleteOutline,"Clear",tint=colors.textSecondary) }
                    }
                }
                Surface(Modifier.weight(1f).fillMaxWidth().onSizeChanged { boardWidth=max(1,it.width); boardHeight=max(1,it.height) }, RoundedCornerShape(boardRadius), colors.cardBackground, border=BorderStroke(if(boardStyle=="Premium") 1.5.dp else 1.dp, colors.cardBorder), shadowElevation=if(boardStyle=="Premium") 10.dp else 2.dp) {
                    Canvas(Modifier.fillMaxSize().then(
                        if (selectedTool == AnuBoardTool.GESTURE) {
                            AnuAdvancedGestureRecognizer.modifier(selectedTool) { event ->
                                result = when (event.name) {
                                    "pinch" -> "Pinch detected — zoom out gesture"
                                    "spread" -> "Spread detected — zoom in gesture"
                                    "rotate_clockwise" -> "Rotate clockwise detected"
                                    "rotate_counterclockwise" -> "Rotate counter-clockwise detected"
                                    "circle" -> "Circle gesture detected"
                                    "v" -> "V gesture detected"
                                    "c" -> "C gesture detected"
                                    "z" -> "Z gesture detected"
                                    else -> "Gesture: ${event.name}"
                                }
                                if (event.points.size > 1 && event.name in setOf("circle","v","c","z")) {
                                    strokes.add(AnuBoardStroke(event.points, selectedColor, strokeWidth, AnuBoardTool.PEN)); redo.clear()
                                }
                            }
                        } else {
                            Modifier.pointerInput(selectedTool, selectedColor, strokeWidth) {
                                detectDragGestures(onDragStart={activePoints=listOf(it)},onDrag={change,_->change.consume();activePoints=activePoints+change.position},onDragEnd={
                                    if(activePoints.size>1){val points=activePoints;if(selectedTool==AnuBoardTool.ERASER){val target=strokes.minByOrNull{stroke->stroke.points.minOfOrNull{p->(p.x-points.first().x)*(p.x-points.first().x)+(p.y-points.first().y)*(p.y-points.first().y)}?:Float.MAX_VALUE};if(target!=null)strokes.remove(target)}else{strokes.add(AnuBoardStroke(points,selectedColor,if(selectedTool==AnuBoardTool.HIGHLIGHTER)strokeWidth*3f else strokeWidth,selectedTool));redo.clear()}};activePoints=emptyList()},onDragCancel={activePoints=emptyList()})
                            }
                        }
                    )) {
                        strokes.forEach { stroke -> if(stroke.points.size>1){val p=Path().apply{moveTo(stroke.points.first().x,stroke.points.first().y);stroke.points.drop(1).forEach{lineTo(it.x,it.y)}};val alpha=if(stroke.tool==AnuBoardTool.HIGHLIGHTER).28f else 1f;drawPath(p,stroke.color.copy(alpha=alpha),style=androidx.compose.ui.graphics.drawscope.Stroke(stroke.width,cap=StrokeCap.Round))} }
                        if(activePoints.size>1){val p=Path().apply{moveTo(activePoints.first().x,activePoints.first().y);activePoints.drop(1).forEach{lineTo(it.x,it.y)}};drawPath(p,selectedColor,style=androidx.compose.ui.graphics.drawscope.Stroke(strokeWidth,cap=StrokeCap.Round))}
                    }
                    if(selectedTool==AnuBoardTool.GESTURE && result.isBlank()) Text("Try pinch • spread • rotate • Circle • V • C • Z",color=colors.textSecondary,fontSize=12.sp,modifier=Modifier.padding(14.dp))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={addTeachingDemo()},Modifier.weight(1f),enabled=!analyzing){Icon(Icons.Default.AutoAwesome,null);Spacer(Modifier.width(6.dp));Text("Anu Teach")}
                    Button(onClick={
                        if(strokes.isEmpty()){Toast.makeText(context,"Draw something first.",Toast.LENGTH_SHORT).show();return@Button}
                        analyzing=true
                        val bytes=ByteArrayOutputStream().use{out->makeBitmap().compress(Bitmap.CompressFormat.JPEG,88,out);out.toByteArray()}
                        val instruction=prompt.ifBlank{"Analyze this whiteboard. Explain it step by step like a teacher. Identify diagrams, formulas and labels."}
                        val key=AnuSettingsStore.getInstance(context).customGeminiKey.trim()
                        GeminiVisionClient(key).analyze(bytes,instruction,object:GeminiVisionClient.Callback{
                            override fun onSuccess(text:String){scope.launch{result=text;analyzing=false;viewModel.sendText("[STUDY / WHITEBOARD ANALYSIS]\n$text\n\nExplain the result naturally and step by step to the student.")}}
                            override fun onError(message:String){scope.launch{result=message;analyzing=false}}
                        })
                    },Modifier.weight(1f),enabled=!analyzing){Icon(Icons.Default.AutoAwesome,null);Spacer(Modifier.width(6.dp));Text(if(analyzing)"Analyzing…" else "Ask Anu")}
                }
                OutlinedTextField(prompt,{prompt=it},Modifier.fillMaxWidth(),placeholder={Text("Ask Anu: solve this, explain it, make notes…")},maxLines=2)
                if(result.isNotBlank()) Surface(Modifier.fillMaxWidth().heightIn(max=120.dp),RoundedCornerShape(16.dp),colors.chipBackground){Text(result,Modifier.padding(11.dp).verticalScroll(rememberScrollState()),color=colors.textPrimary,fontSize=12.sp)}
            }
        }
    }
}

'''
    drawer = drawer[:a] + whiteboard + drawer[b:]

# Needed by the LazyRow above.
if "import androidx.compose.foundation.lazy.items\n" not in drawer:
    drawer = drawer.replace("import androidx.compose.foundation.lazy.LazyColumn\n", "import androidx.compose.foundation.lazy.LazyColumn\nimport androidx.compose.foundation.lazy.items\n", 1)
DRAWER.write_text(drawer, encoding="utf-8")

# -----------------------------------------------------------------------------
# 3) Chat: process actual attachment content instead of only sending filenames.
# -----------------------------------------------------------------------------
main = MAIN.read_text(encoding="utf-8")
if "private fun anuSendAttachments" not in main:
    anchor = "// -------------------------------------------------------------\n// 2. CHAT WITH ANU SCREEN"
    helper = r'''private fun anuSendAttachments(
    context: android.content.Context,
    attachments: List<AnuChatAttachment>,
    prompt: String,
    onSendMessage: (String) -> Unit
) {
    if (attachments.isEmpty()) return
    val key = AnuSettingsStore.getInstance(context).customGeminiKey.trim()
    attachments.forEach { attachment ->
        AnuAttachmentProcessor.read(context, attachment.uri).onSuccess { payload ->
            when {
                !payload.text.isNullOrBlank() -> {
                    val parts = payload.text.chunked(14000).take(16)
                    val content = parts.mapIndexed { index, part -> "\n\n===== ${payload.name} PART ${index + 1}/${parts.size} =====\n$part" }.joinToString("")
                    AnuDocumentContextStore.save(context, payload.name, content)
                    ZoyaSessionManager.onDocumentContextUpdated()
                    onSendMessage(if (prompt.isBlank()) "I uploaded ${payload.name}. Please read it and summarize the important points." else prompt)
                }
                payload.bytes != null -> {
                    GeminiVisionClient(key).analyze(
                        payload.bytes,
                        if (prompt.isBlank()) "Analyze this attachment (${payload.name}) carefully and describe the important content." else prompt,
                        object : GeminiVisionClient.Callback {
                            override fun onSuccess(text: String) { onSendMessage("[Attachment: ${payload.name}]\n$text") }
                            override fun onError(message: String) { onSendMessage("[Attachment: ${payload.name}]\nI could not analyze this file: $message") }
                        }
                    )
                }
                else -> onSendMessage("[Attachment: ${payload.name}] File type ${payload.mimeType} was received, but this format is not directly readable by Anu's current attachment analyzer.")
            }
        }.onFailure { error ->
            onSendMessage("[Attachment: ${attachment.name}] Could not open this file: ${error.message ?: "unknown error"}")
        }
    }
}

'''
    if anchor not in main:
        raise SystemExit("Chat screen anchor not found")
    main = main.replace(anchor, helper + anchor, 1)

old = '''                                    val attachmentNote = if (selectedAttachments.isEmpty()) "" else "\\n\\n[Attachments: ${selectedAttachments.joinToString(", ") { it.name }}]"\n                                    onSendMessage(messageText + attachmentNote)\n                                    messageText = ""\n                                    selectedAttachments = emptyList()'''
new = '''                                    val prompt = messageText.trim()\n                                    if (selectedAttachments.isEmpty()) onSendMessage(prompt)\n                                    else anuSendAttachments(context, selectedAttachments, prompt, onSendMessage)\n                                    messageText = ""\n                                    selectedAttachments = emptyList()'''
if old in main:
    main = main.replace(old, new, 2)
else:
    # The exact snippet may already be normalized by another patch; do not fail CI.
    print("Chat send snippet already normalized or absent")

MAIN.write_text(main, encoding="utf-8")
print("Applied Anu gesture/UI/upload fixes")
