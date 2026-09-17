from pathlib import Path
import subprocess

ROOT = Path('app/src/main/java/com/ghaniram/zoya')
MAIN = ROOT / 'MainActivity.kt'
DRAWER = ROOT / 'AnuDrawerFeatures.kt'
VM = ROOT / 'ZoyaViewModel.kt'
SESSION = ROOT / 'ZoyaSessionManager.kt'
changed = False

def replace_once(path, old, new, label):
    global changed
    text = path.read_text(encoding='utf-8')
    if old in text and new not in text:
        path.write_text(text.replace(old, new, 1), encoding='utf-8')
        print(label)
        changed = True

# Keep MainActivity's existing content function name used by the navigation wrapper.
replace_once(MAIN, 'fun AnuMainScreen(\n', 'fun AnuMainScreenContent(\n', 'Renamed MainActivity content function')

# Slow the visible tab transition and touch feedback.
replace_once(MAIN,
'''                    transitionSpec = {
                        fadeIn(tween(220)) + scaleIn(initialScale = 0.98f, animationSpec = tween(220)) togetherWith
                                fadeOut(tween(180)) + scaleOut(targetScale = 0.98f, animationSpec = tween(180))
                    },''',
'''                    transitionSpec = {
                        fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                scaleIn(initialScale = 0.985f, animationSpec = tween(420, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(340, easing = FastOutSlowInEasing)) +
                                scaleOut(targetScale = 0.985f, animationSpec = tween(340, easing = FastOutSlowInEasing))
                    },''',
'Slowed MainActivity tab animation')
replace_once(MAIN,
'''        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "pressOrb"''',
'''        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "pressOrb"''',
'Slowed orb press animation')
replace_once(MAIN,
'''        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cardScale"''',
'''        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "cardScale"''',
'Slowed quick-action press animation')

# Drawer file imports needed by the smoother transition and edge gesture.
drawer = DRAWER.read_text(encoding='utf-8')
if 'import androidx.compose.animation.*\n' not in drawer:
    drawer = drawer.replace('import androidx.compose.animation.AnimatedContent\n', 'import androidx.compose.animation.*\n', 1)
    changed = True
if 'import androidx.compose.animation.core.*\n' not in drawer:
    drawer = drawer.replace('import androidx.compose.animation.*\n', 'import androidx.compose.animation.*\nimport androidx.compose.animation.core.*\n', 1)
    changed = True
if 'import androidx.compose.foundation.gestures.detectHorizontalDragGestures\n' not in drawer:
    drawer = drawer.replace('import androidx.compose.foundation.gestures.detectDragGestures\n', 'import androidx.compose.foundation.gestures.detectDragGestures\nimport androidx.compose.foundation.gestures.detectHorizontalDragGestures\n', 1)
    changed = True

# Show the hamburger only on Home. The invisible 24dp edge zone opens the drawer
# after a deliberate left-to-right drag, so other sections stay clean.
old_menu = '''                Surface(onClick = { drawerOpen = true }, modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp), shape = RoundedCornerShape(16.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), shadowElevation = 4.dp) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.Menu, "Open Anu menu", tint = colors.textPrimary) }
                }'''
new_menu = '''                if (currentTab == AnuNavTab.HOME && !drawerOpen) {
                    Surface(onClick = { drawerOpen = true }, modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp).size(46.dp), shape = RoundedCornerShape(16.dp), color = colors.cardBackground, border = BorderStroke(1.dp, colors.cardBorder), shadowElevation = 4.dp) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.Menu, "Open Anu menu", tint = colors.textPrimary) }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(24.dp)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                var totalDrag = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDrag = 0f },
                                    onHorizontalDrag = { change, dragAmount ->
                                        if (dragAmount > 0f) {
                                            totalDrag += dragAmount
                                            change.consume()
                                        }
                                    },
                                    onDragEnd = { if (totalDrag > 72f) drawerOpen = true },
                                    onDragCancel = { totalDrag = 0f }
                                )
                            }
                    )
                }'''
if old_menu in drawer:
    drawer = drawer.replace(old_menu, new_menu, 1)
    changed = True

# Move the Home greeting away from the hamburger button.
old_header = '''                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),'''
new_header = '''                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 58.dp, top = 8.dp),'''
if old_header in drawer:
    drawer = drawer.replace(old_header, new_header, 1)
    changed = True

# Slow Home/section content transitions.
old_anim = '''                AnimatedContent(targetState = currentTab, label = "AnuMainNavigation") { tab ->'''
new_anim = '''                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                            scaleIn(initialScale = 0.985f, animationSpec = tween(420, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(340, easing = FastOutSlowInEasing)) +
                            scaleOut(targetScale = 0.985f, animationSpec = tween(340, easing = FastOutSlowInEasing))
                    },
                    label = "AnuMainNavigation"
                ) { tab ->'''
if old_anim in drawer:
    drawer = drawer.replace(old_anim, new_anim, 1)
    changed = True

# Animate the drawer itself instead of appearing instantly.
old_drawer = '''        if (drawerOpen) AnuSideDrawer(currentTab, { drawerOpen = false }) { route ->
            drawerOpen = false
            when (route) {
                AnuDrawerRoute.HOME -> currentTab = AnuNavTab.HOME
                AnuDrawerRoute.CHAT -> currentTab = AnuNavTab.CHAT
                AnuDrawerRoute.VISION -> currentTab = AnuNavTab.VISION
                AnuDrawerRoute.TASKS -> currentTab = AnuNavTab.TASKS
                AnuDrawerRoute.SETTINGS -> currentTab = AnuNavTab.SETTINGS
                AnuDrawerRoute.CONTROL -> onOpenControlCenter()
                else -> extraRoute = route
            }
        }'''
new_drawer = '''        AnimatedVisibility(
            visible = drawerOpen,
            enter = fadeIn(tween(360)) + slideInHorizontally(initialOffsetX = { -it }, animationSpec = tween(420, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(300)) + slideOutHorizontally(targetOffsetX = { -it }, animationSpec = tween(340, easing = FastOutSlowInEasing))
        ) {
            AnuSideDrawer(currentTab, { drawerOpen = false }) { route ->
                drawerOpen = false
                when (route) {
                    AnuDrawerRoute.HOME -> currentTab = AnuNavTab.HOME
                    AnuDrawerRoute.CHAT -> currentTab = AnuNavTab.CHAT
                    AnuDrawerRoute.VISION -> currentTab = AnuNavTab.VISION
                    AnuDrawerRoute.TASKS -> currentTab = AnuNavTab.TASKS
                    AnuDrawerRoute.SETTINGS -> currentTab = AnuNavTab.SETTINGS
                    AnuDrawerRoute.CONTROL -> onOpenControlCenter()
                    else -> extraRoute = route
                }
            }
        }'''
if old_drawer in drawer:
    drawer = drawer.replace(old_drawer, new_drawer, 1)
    changed = True

# IME padding makes the chat composer move above the Android keyboard.
old_root = '    Box(Modifier.fillMaxSize().background(colors.background)) {'
new_root = '    Box(Modifier.fillMaxSize().background(colors.background).imePadding()) {'
if old_root in drawer:
    drawer = drawer.replace(old_root, new_root, 1)
    changed = True

if 'animation = tween(2400, easing = FastOutSlowInEasing)' in drawer:
    drawer = drawer.replace('animation = tween(2400, easing = FastOutSlowInEasing)', 'animation = tween(3200, easing = FastOutSlowInEasing)', 1)
    changed = True

# Preserve the prior Compose fixes in case a clean checkout does not have them.
marker = 'private fun drawerEntry(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, colors: com.ghaniram.zoya.ui.theme.AnuCustomColors, onClick: () -> Unit) {'
if marker in drawer:
    before, after = drawer.split(marker, 1)
    if not before.rstrip().endswith('@Composable'):
        drawer = before + '@Composable\n' + marker + after
        changed = True

start_marker = '@Composable\nprivate fun AnuSideDrawer'
end_marker = '@Composable\nprivate fun drawerEntry'
if start_marker in drawer and end_marker in drawer:
    before, rest = drawer.split(start_marker, 1)
    body, after = rest.split(end_marker, 1)
    lines = []
    for line in body.splitlines(keepends=True):
        stripped = line.lstrip()
        if stripped.startswith('drawerEntry(') and not stripped.startswith('item {'):
            nl = '\n' if line.endswith('\n') else ''
            indent = line[:len(line) - len(stripped)]
            lines.append(indent + 'item { ' + stripped.rstrip('\n') + ' }' + nl)
            changed = True
        else:
            lines.append(line)
    drawer = before + start_marker + ''.join(lines) + end_marker + after

# Private local document context. It survives Activity recreation and is never
# inserted into ChatMessage/state.chatMessages.
store = '''internal object AnuDocumentContextStore {
    private const val PREFS = "anu_document_context"
    private const val NAME_KEY = "name"
    private const val CONTENT_KEY = "content"
    private const val MAX_CHARS = 240_000

    fun save(context: Context, name: String, content: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(NAME_KEY, name.take(500))
            .putString(CONTENT_KEY, content.take(MAX_CHARS))
            .apply()
    }

    fun readContext(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = prefs.getString(NAME_KEY, "")?.trim().orEmpty()
        val content = prefs.getString(CONTENT_KEY, "")?.trim().orEmpty()
        if (content.isBlank()) return ""
        return "Document name: ${name.ifBlank { "Uploaded document" }}\\nDocument text:\\n$content"
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

'''
if 'internal object AnuDocumentContextStore' not in drawer:
    anchor = '@Composable\nprivate fun AnuDocumentsDialog'
    if anchor not in drawer:
        raise SystemExit('AnuDocumentsDialog anchor not found')
    drawer = drawer.replace(anchor, store + anchor, 1)
    changed = True

# Upload -> save private context; do not call viewModel.sendText().
old_upload = '''            val parts = text.chunked(14000).take(16)
            status = "Sending to Anu…"
            val content = parts.mapIndexed { index, part -> "\\n\\n===== DOCUMENT PART ${index + 1} OF ${parts.size} =====\\n$part" }.joinToString("")
            viewModel.sendText("I uploaded '$name'. Analyze the entire document content below. Give one response with summary, key findings, important facts, numbers, conclusions, actionable points and uncertainties. Do not invent missing content.\\n\\nDOCUMENT CONTENT:$content")
            status = "Analysis sent to Anu Chat."
            busy = false'''
new_upload = '''            val parts = text.chunked(14000).take(16)
            val content = parts.mapIndexed { index, part -> "\\n\\n===== DOCUMENT PART ${index + 1} OF ${parts.size} =====\\n$part" }.joinToString("")
            AnuDocumentContextStore.save(context, name, content)
            viewModel.onDocumentContextUpdated()
            status = "Document saved privately. Ask Anu a question about it in Chat."
            busy = false'''
if old_upload in drawer:
    drawer = drawer.replace(old_upload, new_upload, 1)
    changed = True

DRAWER.write_text(drawer, encoding='utf-8')

# ViewModel hook.
vm = VM.read_text(encoding='utf-8')
if 'fun onDocumentContextUpdated()' not in vm:
    anchor = '    fun onApiKeyUpdated(newKey: String) = ZoyaSessionManager.onApiKeyUpdated(newKey)'
    if anchor not in vm:
        raise SystemExit('ZoyaViewModel anchor not found')
    vm = vm.replace(anchor, '    fun onDocumentContextUpdated() = ZoyaSessionManager.onDocumentContextUpdated()\n\n' + anchor, 1)
    VM.write_text(vm, encoding='utf-8')
    changed = True

# Session hook and hidden document system context.
session = SESSION.read_text(encoding='utf-8')
if 'fun onDocumentContextUpdated()' not in session:
    anchor = '    fun onApiKeyUpdated(newKey: String) {'
    if anchor not in session:
        raise SystemExit('ZoyaSessionManager anchor not found')
    session = session.replace(anchor, '''    fun onDocumentContextUpdated() {
        ensureInitialized()
        if (isConnected()) reconnect()
    }

''' + anchor, 1)
    changed = True

doc_anchor = '''            if (memories.isNotBlank()) append("Saved user memories:\\n$memories\\n")
            if (recent.isNotBlank()) append("Previous conversation:\\n$recent\\n")'''
doc_insert = '''            if (memories.isNotBlank()) append("Saved user memories:\\n$memories\\n")
            if (recent.isNotBlank()) append("Previous conversation:\\n$recent\\n")
            val documentContext = AnuDocumentContextStore.readContext(app)
            if (documentContext.isNotBlank()) {
                append("ACTIVE DOCUMENT CONTEXT. The user uploaded this document for later questions. Do NOT display, dump, quote, summarize, or analyze the document merely because it was uploaded. Keep it as private working context and use it only when answering the user's later question. If the question is unrelated, ignore the document. If the requested fact is not present, say so.\\n")
                append(documentContext)
                append("\\nEND ACTIVE DOCUMENT CONTEXT.\\n")
            }'''
if 'ACTIVE DOCUMENT CONTEXT.' not in session:
    if doc_anchor not in session:
        raise SystemExit('conversationContext anchor not found')
    session = session.replace(doc_anchor, doc_insert, 1)
    changed = True
SESSION.write_text(session, encoding='utf-8')

# Persist all source/tool changes from this workflow step. This prevents the
# build-only repair from disappearing on the next checkout.
if changed:
    subprocess.run(['git', 'config', 'user.name', 'github-actions[bot]'], check=True)
    subprocess.run(['git', 'config', 'user.email', '41898282+github-actions[bot]@users.noreply.github.com'], check=True)
    subprocess.run(['git', 'add', str(MAIN), str(DRAWER), str(VM), str(SESSION), __file__], check=True)
    subprocess.run(['git', 'commit', '-m', '[Anu UX] Keep documents private and smooth navigation'], check=True)
    subprocess.run(['git', 'push'], check=True)
    print('Committed Anu UX/document changes.')
else:
    print('Anu UX/document changes already applied.')
