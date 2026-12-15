package com.anu

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anu.ui.theme.LocalAnuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

private enum class StudyDrawTool { PEN, HIGHLIGHTER, ARROW, CIRCLE, RECT, ERASER, GESTURE }

private data class StudyBoardShape(
    val kind: String, // RECT, CIRCLE, LINE, ARROW, TEXT, HIGHLIGHT
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val label: String,
    val color: Color,
    val strokeWidth: Float = 5f
)

private data class StudyTeacherGesture(
    val type: String, // CIRCLE_AREA, POINT_AT, TRACE_PATH, UNDERLINE
    val points: List<Pair<Float, Float>>,
    val caption: String
)

private data class StudyLessonStep(
    val stepNumber: Int,
    val title: String,
    val spokenExplanation: String,
    val shapes: List<StudyBoardShape>,
    val gesture: StudyTeacherGesture?
)

private data class StudentStroke(
    val points: List<Offset>,
    val color: Color,
    val width: Float,
    val tool: StudyDrawTool
)

/**
 * Rebuilt Anu Interactive AI Teacher Study & Whiteboard Studio:
 * - Anu draws multi-step labeled diagrams, geometry, flowcharts & formulas directly on the board
 * - Animates a live glowing laser pointer / gesture while speaking explanations step by step
 * - Supports student freehand doubts (circle anything & ask), homework photo analysis, quick quiz & note saving
 */
@Composable
fun AnuInteractiveStudyWhiteboardDialog(
    viewModel: AnuViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val scope = rememberCoroutineScope()
    val store = remember { AnuSettingsStore.getInstance(context) }
    val assistantName = store.rememberAssistantName()

    var topicPrompt by remember { mutableStateOf(store.studyDraftPrompt) }
    var teachLanguage by remember { mutableStateOf(store.studyTeachLanguage) }
    var boardStyle by remember { mutableIntStateOf(store.studyBoardStyle) } // 0=White, 1=Ruled, 2=Grid, 3=Chalkboard
    var autoSpeak by remember { mutableStateOf(true) }

    var lessonTitle by remember { mutableStateOf("$assistantName AI Teacher Studio") }
    var lessonSteps by remember { mutableStateOf<List<StudyLessonStep>>(emptyList()) }
    var currentStepIndex by remember { mutableIntStateOf(0) }
    var isGenerating by remember { mutableStateOf(false) }
    var isAutoPlaying by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf("Ask any topic, math problem, diagram, or draw below — $assistantName will draw, gesture, and explain step-by-step.") }
    var quizText by remember { mutableStateOf("") }

    // Student annotation layer
    val studentStrokes = remember { mutableStateListOf<StudentStroke>() }
    val redoStrokes = remember { mutableStateListOf<StudentStroke>() }
    var activeStudentPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var selectedTool by remember { mutableStateOf(StudyDrawTool.PEN) }
    var selectedColor by remember { mutableStateOf(Color(0xFFEF4444)) }
    var boardWidth by remember { mutableIntStateOf(1) }
    var boardHeight by remember { mutableIntStateOf(1) }
    var showToolsBar by remember { mutableStateOf(false) }

    val drawProgress = remember { Animatable(1f) }
    val gestureProgress = remember { Animatable(0f) }

    val infinitePulse = rememberInfiniteTransition(label = "laserPulse")
    val laserPulse by infinitePulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(tween(750, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulseRadius"
    )

    fun speakCurrentStep(step: StudyLessonStep) {
        if (!autoSpeak) return
        val narration = "${step.title}. ${step.spokenExplanation}"
        AnuSpeechHelper.speak(context, narration, forceSpeak = true)
    }

    LaunchedEffect(lessonSteps, currentStepIndex) {
        val step = lessonSteps.getOrNull(currentStepIndex) ?: return@LaunchedEffect
        drawProgress.snapTo(0f)
        gestureProgress.snapTo(0f)
        launch {
            drawProgress.animateTo(1f, animationSpec = tween(900, easing = FastOutSlowInEasing))
        }
        launch {
            gestureProgress.animateTo(1f, animationSpec = tween(1600, easing = FastOutSlowInEasing))
        }
        speakCurrentStep(step)
    }

    LaunchedEffect(isAutoPlaying, currentStepIndex, lessonSteps) {
        if (!isAutoPlaying || lessonSteps.isEmpty()) return@LaunchedEffect
        val step = lessonSteps.getOrNull(currentStepIndex) ?: return@LaunchedEffect
        val estimatedMs = (step.spokenExplanation.length * 65L).coerceIn(3800L, 11000L)
        delay(estimatedMs)
        if (isAutoPlaying) {
            if (currentStepIndex < lessonSteps.lastIndex) {
                currentStepIndex++
            } else {
                isAutoPlaying = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { AnuSpeechHelper.stop() }
    }

    fun generateVisualLesson(topic: String) {
        val cleanTopic = topic.trim()
        if (cleanTopic.isBlank()) {
            Toast.makeText(context, "Enter a study topic or question first", Toast.LENGTH_SHORT).show()
            return
        }
        val key = store.customGeminiKey.trim()
        if (key.isBlank()) {
            Toast.makeText(context, "Add Gemini API key in Settings -> Personal", Toast.LENGTH_SHORT).show()
            return
        }
        AnuSpeechHelper.stop()
        isGenerating = true
        isAutoPlaying = false
        quizText = ""
        statusBanner = "$assistantName is designing diagrams & teaching steps..."
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                AnuStudyLessonEngine.generateLesson(key, cleanTopic, teachLanguage, assistantName)
            }
            isGenerating = false
            res.onSuccess { (title, steps) ->
                lessonTitle = title
                lessonSteps = steps
                currentStepIndex = 0
                isAutoPlaying = true
                store.studyDraftPrompt = ""
                topicPrompt = ""
                statusBanner = steps.firstOrNull()?.spokenExplanation ?: "Lesson ready!"
            }.onFailure { err ->
                statusBanner = "Could not build visual lesson: ${err.message}"
            }
        }
    }

    fun renderFullBoardBitmap(): Bitmap {
        val w = max(boardWidth, 400)
        val h = max(boardHeight, 400)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bmp)
        canvas.drawColor(if (boardStyle == 3) android.graphics.Color.rgb(18, 34, 29) else android.graphics.Color.WHITE)

        // Render visible lesson shapes up to currentStepIndex
        lessonSteps.take(currentStepIndex + 1).forEach { step ->
            step.shapes.forEach { sh ->
                val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = sh.color.toArgb()
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = sh.strokeWidth
                    strokeCap = AndroidPaint.Cap.ROUND
                    strokeJoin = AndroidPaint.Join.ROUND
                }
                val sx = sh.x1 * w
                val sy = sh.y1 * h
                val ex = sh.x2 * w
                val ey = sh.y2 * h
                when (sh.kind.uppercase()) {
                    "RECT" -> canvas.drawRect(minOf(sx, ex), minOf(sy, ey), maxOf(sx, ex), maxOf(sy, ey), p)
                    "CIRCLE" -> canvas.drawCircle((sx + ex) / 2f, (sy + ey) / 2f, hypot(ex - sx, ey - sy) / 2f, p)
                    "HIGHLIGHT" -> {
                        p.style = AndroidPaint.Style.FILL
                        p.alpha = 55
                        canvas.drawRect(minOf(sx, ex), minOf(sy, ey), maxOf(sx, ex), maxOf(sy, ey), p)
                    }
                    else -> canvas.drawLine(sx, sy, ex, ey, p)
                }
                if (sh.label.isNotBlank()) {
                    val tp = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                        color = if (boardStyle == 3) android.graphics.Color.WHITE else android.graphics.Color.rgb(20, 24, 36)
                        textSize = (w * 0.032f).coerceIn(22f, 38f)
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    }
                    val lx = if (sh.kind.equals("TEXT", true)) sx else (sx + ex) / 2f - sh.label.length * 6f
                    val ly = if (sh.kind.equals("TEXT", true)) sy else (sy + ey) / 2f + 10f
                    canvas.drawText(sh.label, lx.coerceIn(12f, w - 40f), ly.coerceIn(30f, h - 16f), tp)
                }
            }
        }

        // Render student ink/marks
        studentStrokes.forEach { st ->
            if (st.points.size > 1) {
                val p = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    color = st.color.toArgb()
                    alpha = if (st.tool == StudyDrawTool.HIGHLIGHTER) 90 else 255
                    style = AndroidPaint.Style.STROKE
                    strokeWidth = st.width
                    strokeCap = AndroidPaint.Cap.ROUND
                    strokeJoin = AndroidPaint.Join.ROUND
                }
                val start = st.points.first()
                val end = st.points.last()
                when (st.tool) {
                    StudyDrawTool.CIRCLE -> canvas.drawCircle((start.x + end.x) / 2f, (start.y + end.y) / 2f, hypot(end.x - start.x, end.y - start.y) / 2f, p)
                    StudyDrawTool.RECT -> canvas.drawRect(minOf(start.x, end.x), minOf(start.y, end.y), maxOf(start.x, end.x), maxOf(start.y, end.y), p)
                    else -> {
                        val path = AndroidPath().apply {
                            moveTo(start.x, start.y)
                            st.points.drop(1).forEach { pt -> lineTo(pt.x, pt.y) }
                        }
                        canvas.drawPath(path, p)
                    }
                }
            }
        }
        return bmp
    }

    fun analyzeBoardAndDoubt(customQuestion: String = "") {
        val key = store.customGeminiKey.trim()
        if (key.isBlank()) {
            Toast.makeText(context, "Add Gemini API key in Settings -> Personal", Toast.LENGTH_SHORT).show()
            return
        }
        isGenerating = true
        AnuSpeechHelper.stop()
        statusBanner = "$assistantName is examining your board markings..."
        val bmp = renderFullBoardBitmap()
        val bytes = ByteArrayOutputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 90, out); out.toByteArray() }
        val q = customQuestion.ifBlank { topicPrompt.trim() }.ifBlank {
            "Look closely at what the student drew/circled on this whiteboard alongside any lesson diagrams. Explain and solve it clearly step by step in $teachLanguage."
        }
        GeminiVisionClient(key).analyze(bytes, "image/jpeg", q, object : GeminiVisionClient.Callback {
            override fun onSuccess(text: String) {
                scope.launch {
                    isGenerating = false
                    statusBanner = text.trim()
                    if (autoSpeak) AnuSpeechHelper.speak(context, statusBanner, forceSpeak = true)
                }
            }
            override fun onError(message: String) {
                scope.launch {
                    isGenerating = false
                    statusBanner = "Vision error: $message"
                }
            }
        })
    }

    val homeworkImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val key = store.customGeminiKey.trim()
        if (key.isBlank()) {
            Toast.makeText(context, "Add Gemini API key in Settings -> Personal", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        isGenerating = true
        statusBanner = "Reading photo problem & turning it into visual board steps..."
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            if (bytes == null || bytes.isEmpty()) {
                isGenerating = false
                statusBanner = "Could not open image file."
                return@launch
            }
            GeminiVisionClient(key).analyze(
                bytes,
                "image/jpeg",
                "Extract the exact question, equation, or diagram topic from this image in 1 concise sentence.",
                object : GeminiVisionClient.Callback {
                    override fun onSuccess(extractedTopic: String) {
                        scope.launch {
                            topicPrompt = extractedTopic.trim()
                            generateVisualLesson(extractedTopic)
                        }
                    }
                    override fun onError(message: String) {
                        scope.launch {
                            isGenerating = false
                            statusBanner = "Could not read photo: $message"
                        }
                    }
                }
            )
        }
    }

    val boardBgColor = when (boardStyle) {
        3 -> Color(0xFF12221D) // Dark Chalkboard
        else -> Color(0xFFFDFDFF) // Crisp Whiteboard
    }
    val boardLabelInk = if (boardStyle == 3) Color.White else Color(0xFF141824)

    Dialog(onDismissRequest = { if (!isGenerating) { AnuSpeechHelper.stop(); onClose() } }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Header
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(lessonTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary, maxLines = 1)
                        Text("AI Interactive Teacher • Draws, Gestures & Explains", fontSize = 11.sp, color = colors.accentPrimary)
                    }
                    IconButton(onClick = {
                        autoSpeak = !autoSpeak
                        if (!autoSpeak) AnuSpeechHelper.stop()
                    }) {
                        Icon(
                            if (autoSpeak) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            "Toggle voice",
                            tint = if (autoSpeak) colors.accentPrimary else colors.textSecondary
                        )
                    }
                    IconButton(onClick = { showToolsBar = !showToolsBar }) {
                        Icon(
                            Icons.Rounded.Brush,
                            "Drawing tools",
                            tint = if (showToolsBar) colors.accentPrimary else colors.textSecondary
                        )
                    }
                    IconButton(onClick = { AnuSpeechHelper.stop(); onClose() }, enabled = !isGenerating) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                    }
                }

                // Quick Subject Presets + Teaching Language + Canvas Style
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val langs = listOf("Odia", "English", "Hindi", "Hinglish")
                    langs.forEach { l ->
                        FilterChip(
                            selected = teachLanguage == l,
                            onClick = { teachLanguage = l; store.studyTeachLanguage = l },
                            label = { Text(l, fontSize = 10.5.sp) }
                        )
                    }
                    Box(modifier = Modifier.width(1.dp).height(18.dp).background(colors.cardBorder))
                    listOf("Whiteboard", "Ruled", "Grid", "Chalkboard").forEachIndexed { idx, name ->
                        FilterChip(
                            selected = boardStyle == idx,
                            onClick = { boardStyle = idx; store.studyBoardStyle = idx },
                            label = { Text(name, fontSize = 10.5.sp) }
                        )
                    }
                }

                // Quick Topic Starter Chips when no lesson is active yet
                if (lessonSteps.isEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Pythagoras Theorem" to "Draw and explain Pythagoras theorem a²+b²=c² with a right triangle example",
                            "Photosynthesis" to "Draw and explain Photosynthesis process in plant leaves step by step",
                            "Newton's 2nd Law" to "Explain F = m × a with force arrow diagram and real example",
                            "Binary Search" to "Draw array diagram and explain Binary Search algorithm step by step",
                            "ସମାସ (Odia Grammar)" to "Explain Odia Grammar Samasa (ସମାସ) types with clear flowchart & examples"
                        ).forEach { (chipTitle, fullPrompt) ->
                            AssistChip(
                                onClick = { generateVisualLesson(fullPrompt) },
                                label = { Text(chipTitle, fontSize = 11.sp) },
                                leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(14.dp), tint = colors.accentPrimary) }
                            )
                        }
                    }
                }

                // Optional Student Drawing Toolbar
                AnimatedVisibility(visible = showToolsBar) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                StudyDrawTool.PEN to "Pen",
                                StudyDrawTool.HIGHLIGHTER to "Highlight",
                                StudyDrawTool.ARROW to "Arrow",
                                StudyDrawTool.CIRCLE to "Circle",
                                StudyDrawTool.RECT to "Box",
                                StudyDrawTool.ERASER to "Erase",
                                StudyDrawTool.GESTURE to "Gesture"
                            ).forEach { (tool, lbl) ->
                                FilterChip(
                                    selected = selectedTool == tool,
                                    onClick = { selectedTool = tool },
                                    label = { Text(lbl, fontSize = 10.sp) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(Color(0xFFEF4444), Color(0xFF6C38FF), Color(0xFF2563EB), Color(0xFF10B981), Color(0xFFF59E0B), boardLabelInk).forEach { c ->
                                Box(
                                    Modifier.size(22.dp).clip(CircleShape).background(c).clickable { selectedColor = c }
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { if (studentStrokes.isNotEmpty()) redoStrokes.add(studentStrokes.removeAt(studentStrokes.lastIndex)) }) { Text("Undo", fontSize = 11.sp) }
                            TextButton(onClick = { if (redoStrokes.isNotEmpty()) studentStrokes.add(redoStrokes.removeAt(redoStrokes.lastIndex)) }) { Text("Redo", fontSize = 11.sp) }
                            TextButton(onClick = { studentStrokes.clear(); redoStrokes.clear() }) { Text("Clear Marks", fontSize = 11.sp) }
                        }
                    }
                }

                // Interactive Teacher + Student Canvas
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { boardWidth = max(1, it.width); boardHeight = max(1, it.height) },
                    shape = RoundedCornerShape(22.dp),
                    color = boardBgColor,
                    border = BorderStroke(1.5.dp, colors.accentPrimary.copy(alpha = 0.25f)),
                    shadowElevation = 2.dp
                ) {
                    Box(Modifier.fillMaxSize()) {
                        val activeStep = lessonSteps.getOrNull(currentStepIndex)
                        val gestureCaption = activeStep?.gesture?.caption.orEmpty()

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (selectedTool == StudyDrawTool.GESTURE) {
                                        AnuAdvancedGestureRecognizer.modifier(selectedTool) { event ->
                                            when {
                                                event.name.contains("swipe_left") && currentStepIndex < lessonSteps.lastIndex -> currentStepIndex++
                                                event.name.contains("swipe_right") && currentStepIndex > 0 -> currentStepIndex--
                                                event.name == "double_tap" && activeStep != null -> speakCurrentStep(activeStep)
                                                else -> statusBanner = "Gesture detected: ${event.name.replace("_", " ")}"
                                            }
                                        }
                                    } else Modifier
                                )
                                .pointerInput(selectedTool, selectedColor) {
                                    detectDragGestures(
                                        onDragStart = {
                                            if (selectedTool != StudyDrawTool.GESTURE) {
                                                activeStudentPoints = listOf(it)
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            if (selectedTool != StudyDrawTool.GESTURE) {
                                                change.consume()
                                                activeStudentPoints = activeStudentPoints + change.position
                                            }
                                        },
                                        onDragEnd = {
                                            if (selectedTool != StudyDrawTool.GESTURE && activeStudentPoints.size > 1) {
                                                val pts = activeStudentPoints
                                                if (selectedTool == StudyDrawTool.ERASER) {
                                                    val target = studentStrokes.minByOrNull { st ->
                                                        st.points.minOfOrNull { p -> hypot(p.x - pts.first().x, p.y - pts.first().y) } ?: Float.MAX_VALUE
                                                    }
                                                    if (target != null) studentStrokes.remove(target)
                                                } else {
                                                    studentStrokes.add(
                                                        StudentStroke(
                                                            points = pts,
                                                            color = selectedColor,
                                                            width = if (selectedTool == StudyDrawTool.HIGHLIGHTER) 20f else 6f,
                                                            tool = selectedTool
                                                        )
                                                    )
                                                    redoStrokes.clear()
                                                }
                                            }
                                            activeStudentPoints = emptyList()
                                        },
                                        onDragCancel = { activeStudentPoints = emptyList() }
                                    )
                                }
                        ) {
                            val w = size.width
                            val h = size.height

                            // 1. Background ruling/grid
                            when (boardStyle) {
                                1 -> {
                                    var y = 48f
                                    while (y < h) {
                                        drawLine(Color(0xFF93C5FD).copy(alpha = 0.28f), Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
                                        y += 48f
                                    }
                                }
                                2 -> {
                                    val stepPx = 44f
                                    var x = stepPx
                                    while (x < w) {
                                        drawLine(Color(0xFFCBD5E1).copy(alpha = 0.35f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                                        x += stepPx
                                    }
                                    var y = stepPx
                                    while (y < h) {
                                        drawLine(Color(0xFFCBD5E1).copy(alpha = 0.35f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                                        y += stepPx
                                    }
                                }
                            }

                            // 2. Previous steps (full opacity) + Current step (animated stroke growth)
                            lessonSteps.take(currentStepIndex + 1).forEachIndexed { idx, step ->
                                val progress = if (idx < currentStepIndex) 1f else drawProgress.value
                                step.shapes.forEach { sh ->
                                    val sx = sh.x1 * w
                                    val sy = sh.y1 * h
                                    val ex = sx + (sh.x2 * w - sx) * progress
                                    val ey = sy + (sh.y2 * h - sy) * progress
                                    val shapeColor = if (boardStyle == 3 && sh.color == Color(0xFF111827)) Color(0xFFFDE047) else sh.color
                                    val st = Stroke(sh.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    when (sh.kind.uppercase()) {
                                        "RECT" -> {
                                            drawRect(
                                                color = shapeColor,
                                                topLeft = Offset(minOf(sx, ex), minOf(sy, ey)),
                                                size = Size(kotlin.math.abs(ex - sx), kotlin.math.abs(ey - sy)),
                                                style = st
                                            )
                                        }
                                        "CIRCLE" -> {
                                            drawCircle(
                                                color = shapeColor,
                                                radius = (hypot(ex - sx, ey - sy) / 2f).coerceAtLeast(4f),
                                                center = Offset((sx + ex) / 2f, (sy + ey) / 2f),
                                                style = st
                                            )
                                        }
                                        "HIGHLIGHT" -> {
                                            drawRect(
                                                color = shapeColor.copy(alpha = 0.22f),
                                                topLeft = Offset(minOf(sx, ex), minOf(sy, ey)),
                                                size = Size(kotlin.math.abs(ex - sx), kotlin.math.abs(ey - sy))
                                            )
                                        }
                                        "ARROW" -> {
                                            drawLine(shapeColor, Offset(sx, sy), Offset(ex, ey), strokeWidth = sh.strokeWidth, cap = StrokeCap.Round)
                                            if (progress > 0.7f) {
                                                val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
                                                val head = 20f
                                                drawLine(shapeColor, Offset(ex, ey), Offset((ex - head * cos(angle - 0.5)).toFloat(), (ey - head * sin(angle - 0.5)).toFloat()), strokeWidth = sh.strokeWidth, cap = StrokeCap.Round)
                                                drawLine(shapeColor, Offset(ex, ey), Offset((ex - head * cos(angle + 0.5)).toFloat(), (ey - head * sin(angle + 0.5)).toFloat()), strokeWidth = sh.strokeWidth, cap = StrokeCap.Round)
                                            }
                                        }
                                        "LINE" -> {
                                            drawLine(shapeColor, Offset(sx, sy), Offset(ex, ey), strokeWidth = sh.strokeWidth, cap = StrokeCap.Round)
                                        }
                                    }
                                    if (sh.label.isNotBlank() && progress > 0.35f) {
                                        val tp = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                                            color = if (boardStyle == 3) android.graphics.Color.WHITE else android.graphics.Color.rgb(20, 24, 38)
                                            alpha = (progress.coerceIn(0f, 1f) * 255).toInt()
                                            textSize = (w * 0.031f).coerceIn(22f, 36f)
                                            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                        }
                                        val tx = if (sh.kind.equals("TEXT", true)) sx else ((sx + sh.x2 * w) / 2f - tp.measureText(sh.label) / 2f)
                                        val ty = if (sh.kind.equals("TEXT", true)) sy else ((sy + sh.y2 * h) / 2f + tp.textSize * 0.35f)
                                        drawContext.canvas.nativeCanvas.drawText(
                                            sh.label,
                                            tx.coerceIn(14f, (w - 40f).coerceAtLeast(20f)),
                                            ty.coerceIn(32f, (h - 14f).coerceAtLeast(36f)),
                                            tp
                                        )
                                    }
                                }
                            }

                            // 3. Animated Teacher Laser Pointer / Hand Gesture on Active Step
                            val g = activeStep?.gesture
                            if (g != null && g.points.isNotEmpty()) {
                                val pts = g.points.map { Offset(it.first * w, it.second * h) }
                                if (pts.size >= 2) {
                                    val trailPath = Path().apply {
                                        moveTo(pts.first().x, pts.first().y)
                                        pts.drop(1).forEach { lineTo(it.x, it.y) }
                                    }
                                    drawPath(
                                        path = trailPath,
                                        color = Color(0xFFFF6B00).copy(alpha = 0.55f),
                                        style = Stroke(width = 6f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
                                    )
                                }
                                val scaled = gestureProgress.value * (pts.size - 1).coerceAtLeast(1)
                                val idx = scaled.toInt().coerceIn(0, (pts.size - 1))
                                val nextIdx = (idx + 1).coerceAtMost(pts.lastIndex)
                                val frac = (scaled - idx).coerceIn(0f, 1f)
                                val pointer = Offset(
                                    pts[idx].x + (pts[nextIdx].x - pts[idx].x) * frac,
                                    pts[idx].y + (pts[nextIdx].y - pts[idx].y) * frac
                                )
                                drawCircle(Color(0xFFFF6B00).copy(alpha = 0.24f), radius = 26f * laserPulse, center = pointer)
                                drawCircle(Color(0xFFFF6B00), radius = 10f, center = pointer)
                                drawCircle(Color.White, radius = 4f, center = pointer)
                            }

                            // 4. Student annotations overlay
                            fun drawStudent(pts: List<Offset>, col: Color, width: Float, tool: StudyDrawTool) {
                                if (pts.size < 2) return
                                val a = if (tool == StudyDrawTool.HIGHLIGHTER) 0.30f else 1f
                                val st = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                val s = pts.first()
                                val e = pts.last()
                                when (tool) {
                                    StudyDrawTool.CIRCLE -> drawCircle(col.copy(alpha = a), radius = hypot(e.x - s.x, e.y - s.y) / 2f, center = Offset((s.x + e.x) / 2f, (s.y + e.y) / 2f), style = st)
                                    StudyDrawTool.RECT -> drawRect(col.copy(alpha = a), topLeft = Offset(minOf(s.x, e.x), minOf(s.y, e.y)), size = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)), style = st)
                                    StudyDrawTool.ARROW -> {
                                        drawLine(col.copy(alpha = a), s, e, strokeWidth = width, cap = StrokeCap.Round)
                                        val ang = atan2((e.y - s.y).toDouble(), (e.x - s.x).toDouble())
                                        val hd = 20f
                                        drawLine(col, e, Offset((e.x - hd * cos(ang - 0.5)).toFloat(), (e.y - hd * sin(ang - 0.5)).toFloat()), strokeWidth = width, cap = StrokeCap.Round)
                                        drawLine(col, e, Offset((e.x - hd * cos(ang + 0.5)).toFloat(), (e.y - hd * sin(ang + 0.5)).toFloat()), strokeWidth = width, cap = StrokeCap.Round)
                                    }
                                    else -> {
                                        val p = Path().apply { moveTo(s.x, s.y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
                                        drawPath(p, col.copy(alpha = a), style = st)
                                    }
                                }
                            }
                            studentStrokes.forEach { st -> drawStudent(st.points, st.color, st.width, st.tool) }
                            if (activeStudentPoints.size > 1) {
                                drawStudent(activeStudentPoints, selectedColor, if (selectedTool == StudyDrawTool.HIGHLIGHTER) 20f else 6f, selectedTool)
                            }
                        }

                        if (gestureCaption.isNotBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFFF6B00).copy(alpha = 0.92f),
                                modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                            ) {
                                Text(
                                    text = "👆 $gestureCaption",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Step-by-Step Playback Timeline & Controls
                if (lessonSteps.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { if (currentStepIndex > 0) { isAutoPlaying = false; currentStepIndex-- } },
                            enabled = currentStepIndex > 0,
                            modifier = Modifier.size(32.dp)
                        ) { Icon(Icons.Rounded.SkipPrevious, "Previous") }

                        FilledTonalIconButton(
                            onClick = { isAutoPlaying = !isAutoPlaying },
                            modifier = Modifier.size(32.dp)
                        ) { Icon(if (isAutoPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause") }

                        FilledTonalIconButton(
                            onClick = { if (currentStepIndex < lessonSteps.lastIndex) { isAutoPlaying = false; currentStepIndex++ } },
                            enabled = currentStepIndex < lessonSteps.lastIndex,
                            modifier = Modifier.size(32.dp)
                        ) { Icon(Icons.Rounded.SkipNext, "Next") }

                        lessonSteps.forEachIndexed { idx, step ->
                            FilterChip(
                                selected = idx == currentStepIndex,
                                onClick = { isAutoPlaying = false; currentStepIndex = idx },
                                label = { Text("${idx + 1}. ${step.title.take(18)}", fontSize = 10.5.sp) }
                            )
                        }
                    }
                }

                // Explanation & Quiz Card
                val displayedNotes = buildString {
                    val active = lessonSteps.getOrNull(currentStepIndex)
                    if (active != null) {
                        append("Step ${currentStepIndex + 1}/${lessonSteps.size}: ${active.title}\n${active.spokenExplanation}")
                    } else {
                        append(statusBanner)
                    }
                    if (quizText.isNotBlank()) {
                        append("\n\n📝 Quick Practice Quiz:\n$quizText")
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardBackground,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 128.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = displayedNotes,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = colors.textPrimary,
                            modifier = Modifier.padding(10.dp).verticalScroll(rememberScrollState())
                        )
                    }
                }

                // Bottom Prompt & Smart Study Actions
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { homeworkImagePicker.launch(arrayOf("image/*")) }, enabled = !isGenerating) {
                        Icon(Icons.Rounded.AddPhotoAlternate, "Scan photo", tint = colors.accentPrimary)
                    }
                    OutlinedTextField(
                        value = topicPrompt,
                        onValueChange = { topicPrompt = it; store.studyDraftPrompt = it },
                        placeholder = { Text("Ask $assistantName to draw & teach...", fontSize = 12.sp) },
                        singleLine = true,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (topicPrompt.isBlank() && studentStrokes.isNotEmpty()) analyzeBoardAndDoubt()
                            else generateVisualLesson(topicPrompt)
                        },
                        enabled = !isGenerating,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary)
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Text("Teach", fontSize = 12.sp, color = Color.White)
                        }
                    }
                }

                // Quick Extra Tools: Circle Doubt Check, Quiz Me, Save Study Note
                if (studentStrokes.isNotEmpty() || lessonSteps.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (studentStrokes.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { analyzeBoardAndDoubt() },
                                enabled = !isGenerating,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) { Text("Explain My Mark", fontSize = 11.sp) }
                        }
                        if (lessonSteps.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    val key = store.customGeminiKey.trim()
                                    if (key.isNotBlank()) {
                                        isGenerating = true
                                        scope.launch {
                                            val summary = lessonSteps.joinToString("\n") { "${it.title}: ${it.spokenExplanation}" }
                                            val q = withContext(Dispatchers.IO) {
                                                AnuTextChatClient.generateRawPrompt(
                                                    apiKey = key,
                                                    systemInstruction = "Create 2 crisp practice quiz questions with answers from this study lesson in $teachLanguage.",
                                                    userPrompt = summary,
                                                    maxOutputTokens = 700
                                                )
                                            }
                                            isGenerating = false
                                            quizText = q.getOrElse { "Quiz unavailable: ${it.message}" }
                                        }
                                    }
                                },
                                enabled = !isGenerating,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) { Text("Quiz Me", fontSize = 11.sp) }

                            OutlinedButton(
                                onClick = {
                                    val note = "$lessonTitle: " + lessonSteps.joinToString(" | ") { "${it.title} - ${it.spokenExplanation.take(80)}" }
                                    viewModel.addMemory(note.take(400))
                                    Toast.makeText(context, "Saved lesson to Memory!", Toast.LENGTH_SHORT).show()
                                },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) { Text("Save Note", fontSize = 11.sp) }
                        }
                    }
                }
            }
        }
    }
}

private object AnuStudyLessonEngine {
    private val PALETTE = listOf(
        Color(0xFF6C38FF),
        Color(0xFF2563EB),
        Color(0xFF10B981),
        Color(0xFFF59E0B),
        Color(0xFFDC2626),
        Color(0xFF111827)
    )

    fun generateLesson(
        apiKey: String,
        topic: String,
        language: String,
        assistantName: String
    ): Result<Pair<String, List<StudyLessonStep>>> = runCatching {
        val sys = """
            You are $assistantName, a master visual AI teacher on an interactive digital whiteboard.
            Break down the student's topic into 4 clear visual teaching steps in strict JSON ONLY.
            Explain clearly in $language (keep formulas and math symbols clean).
            All board coordinates x1,y1,x2,y2 MUST be normalized floats between 0.08 and 0.92.
            Supported shape kinds: "RECT", "CIRCLE", "LINE", "ARROW", "TEXT", "HIGHLIGHT".
            Each step must have clean labeled diagram elements so drawing steps build up cleanly, plus an animated pointer gesture!
            Schema:
            {
              "title": "Lesson Title",
              "steps": [
                {
                  "stepNumber": 1,
                  "title": "Short Step Title",
                  "spokenExplanation": "Warm teacher explanation for this step (2-4 clear sentences).",
                  "shapes": [
                    {"kind":"RECT|CIRCLE|LINE|ARROW|TEXT|HIGHLIGHT","x1":0.2,"y1":0.2,"x2":0.5,"y2":0.4,"label":"Short label","colorIndex":0}
                  ],
                  "gesture": {
                    "type": "CIRCLE_AREA|POINT_AT|TRACE_PATH|UNDERLINE",
                    "points": [[0.2,0.2],[0.5,0.4]],
                    "caption": "Short 2-4 word gesture hint"
                  }
                }
              ]
            }
        """.trimIndent()

        val raw = AnuTextChatClient.generateRawPrompt(
            apiKey = apiKey,
            systemInstruction = sys,
            userPrompt = "Topic to draw, gesture and teach visually: $topic",
            maxOutputTokens = 4096,
            temperature = 0.4,
            responseMimeType = "application/json"
        ).getOrThrow()

        val jsonStr = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
            .let { s ->
                val start = s.indexOf('{')
                val end = s.lastIndexOf('}')
                if (start >= 0 && end > start) s.substring(start, end + 1) else s
            }

        val root = JSONObject(jsonStr)
        val title = root.optString("title").ifBlank { topic.take(40) }
        val stepsArr = root.optJSONArray("steps") ?: JSONArray()
        val steps = buildList {
            for (i in 0 until stepsArr.length()) {
                val o = stepsArr.optJSONObject(i) ?: continue
                val shapesArr = o.optJSONArray("shapes") ?: JSONArray()
                val shapes = buildList {
                    for (j in 0 until shapesArr.length()) {
                        val sObj = shapesArr.optJSONObject(j) ?: continue
                        val colIdx = sObj.optInt("colorIndex", j).coerceIn(0, PALETTE.lastIndex)
                        add(
                            StudyBoardShape(
                                kind = sObj.optString("kind", "RECT"),
                                x1 = sObj.optDouble("x1", 0.2).toFloat().coerceIn(0.05f, 0.95f),
                                y1 = sObj.optDouble("y1", 0.2).toFloat().coerceIn(0.05f, 0.95f),
                                x2 = sObj.optDouble("x2", 0.6).toFloat().coerceIn(0.05f, 0.95f),
                                y2 = sObj.optDouble("y2", 0.45).toFloat().coerceIn(0.05f, 0.95f),
                                label = sObj.optString("label").take(42),
                                color = PALETTE[colIdx]
                            )
                        )
                    }
                }
                val gObj = o.optJSONObject("gesture")
                val gesture = if (gObj != null) {
                    val gPts = mutableListOf<Pair<Float, Float>>()
                    val ptsArr = gObj.optJSONArray("points") ?: JSONArray()
                    for (k in 0 until ptsArr.length()) {
                        val pArr = ptsArr.optJSONArray(k) ?: continue
                        if (pArr.length() >= 2) {
                            gPts.add(
                                pArr.optDouble(0, 0.5).toFloat().coerceIn(0.05f, 0.95f) to
                                    pArr.optDouble(1, 0.5).toFloat().coerceIn(0.05f, 0.95f)
                            )
                        }
                    }
                    StudyTeacherGesture(
                        type = gObj.optString("type", "POINT_AT"),
                        points = gPts,
                        caption = gObj.optString("caption", "Focus here")
                    )
                } else null

                add(
                    StudyLessonStep(
                        stepNumber = o.optInt("stepNumber", i + 1),
                        title = o.optString("title", "Step ${i + 1}"),
                        spokenExplanation = o.optString("spokenExplanation").ifBlank { o.optString("title") },
                        shapes = shapes,
                        gesture = gesture
                    )
                )
            }
        }
        if (steps.isEmpty()) error("Lesson contained no steps.")
        title to steps
    }
}
