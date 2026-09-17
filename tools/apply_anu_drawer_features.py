from pathlib import Path
import subprocess

ROOT = Path('app/src/main/java/com/ghaniram/zoya')
main_path = ROOT / 'MainActivity.kt'
drawer_path = ROOT / 'AnuDrawerFeatures.kt'
vm_path = ROOT / 'ZoyaViewModel.kt'
session_path = ROOT / 'ZoyaSessionManager.kt'

changed = []

def write_if_changed(path: Path, text: str):
    old = path.read_text(encoding='utf-8')
    if old != text:
        path.write_text(text, encoding='utf-8')
        changed.append(str(path))

# ---------------------------------------------------------------------------
# MainActivity: keep the existing navigation wrapper and slow touch feedback.
# ---------------------------------------------------------------------------
main = main_path.read_text(encoding='utf-8')
if 'fun AnuMainScreenContent(\n' not in main:
    if 'fun AnuMainScreen(\n' in main:
        main = main.replace('fun AnuMainScreen(\n', 'fun AnuMainScreenContent(\n', 1)
        changed.append(str(main_path))
    else:
        raise SystemExit('Expected AnuMainScreen declaration not found')

old_nav = '''                    transitionSpec = {
                        fadeIn(tween(220)) + scaleIn(initialScale = 0.98f, animationSpec = tween(220)) togetherWith
                                fadeOut(tween(180)) + scaleOut(targetScale = 0.98f, animationSpec = tween(180))
                    },'''
new_nav = '''                    transitionSpec = {
                        fadeIn(tween(420, easing = FastOutSlowInEasing)) +
                                scaleIn(initialScale = 0.985f, animationSpec = tween(420, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(340, easing = FastOutSlowInEasing)) +
                                scaleOut(targetScale = 0.985f, animationSpec = tween(340, easing = FastOutSlowInEasing))
                    },'''
if old_nav in main:
    main = main.replace(old_nav, new_nav, 1)
    changed.append(str(main_path))

old_orb_press = '''        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "pressOrb"'''
new_orb_press = '''        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "pressOrb"'''
if old_orb_press in main:
    main = main.replace(old_orb_press, new_orb_press, 1)
    changed.append(str(main_path))

old_card_press = '''        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "cardScale"'''
new_card_press = '''        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "cardScale"'''
if old_card_press in main:
    main = main.replace(old_card_press, new_card_press, 1)
    changed.append(str(main_path))

main_path.write_text(main, encoding='utf-8')

# ---------------------------------------------------------------------------
# Drawer/home UX: menu only on Home, edge swipe, slow drawer animation,
# keyboard-safe root, and private document context storage.
# ---------------------------------------------------------------------------
drawer = drawer_path.read_text(encoding='utf-8')

if 'import androidx.compose.foundation.gestures.detectHorizontalDragGestures' not in drawer:
    drawer = drawer.replace(
        'import androidx.compose.foundation.gestures.detectDragGestures\n',
        'import androidx.compose.foundation.gestures.detectDragGestures\nimport androidx.compose.foundation.gestures.detectHorizontalDragGestures\n',
        1
    )
    changed.append(str(drawer_path))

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
    changed.append(str(drawer_path))

old_header = '''                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),'''
new_header = '''                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 58.dp, top = 8.dp),'''
if old_header in drawer:
    drawer = drawer.replace(old_header, new_header, 1)
    changed.append(str(drawer_path))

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
    changed.append(str(drawer_path))

old_drawer_if = '''        if (drawerOpen) AnuSideDrawer(currentTab, { drawerOpen = false }) { route ->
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
new_drawer_if = '''        AnimatedVisibility(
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
if old_drawer_if in drawer:
    drawer = drawer.replace(old_drawer_if, new_drawer_if, 1)
    changed.append(str(drawer_path))

old_root = '''    Box(Modifier.fillMaxSize().background(colors.background)) {'''
new_root = '''    Box(Modifier.fillMaxSize().background(colors.background).imePadding()) {'''
if old_root in drawer:
    drawer = drawer.replace(old_root, new_root, 1)
    changed.append(str(drawer_path))

# Slow the orb's breathing cycle without changing its look.
if 'animation = tween(2400, easing = FastOutSlowInEasing)' in drawer:
    drawer = drawer.replace('animation = tween(2400, easing = FastOutSlowInEasing)', 'animation = tween(3200, easing = FastOutSlowInEasing)', 1)
    changed.append(str(drawer_path))

# Make sure drawerEntry remains a composable and LazyColumn calls stay inside item{}.
marker = 'private fun drawerEntry(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, colors: com.ghaniram.zoya.ui.theme.AnuCustomColors, onClick: () -> Unit) {'
if marker in drawer:
    before, after = drawer.split(marker, 1)
    if not before.rstrip().endswith('@Composable'):
        drawer = before + '@Composable\n' + marker + after
        changed.append(str(drawer_path))

start_marker = '@Composable\nprivate fun AnuSideDrawer'
end_marker = '@Composable\nprivate fun drawerEntry'
if start_marker in drawer and end_marker in drawer:
    before, rest = drawer.split(start_marker, 1)
    drawer_body, after = rest.split(end_marker, 1)
    out = []
    for line in drawer_body.splitlines(keepends=True):
        stripped = line.lstrip()
        if stripped.startswith('drawerEntry(') and not stripped.startswith('item {'):
            newline = '\n' if line.endswith('\n') else ''
            body = line[:-1] if newline else line
            indent = line[:len(line) - len(stripped)]
            out.append(indent + 'item { ' + body.strip() + ' }' + newline)
            changed.append(str(drawer_path))
        else:
            out.append(line)
    drawer = before + start_marker + ''.join(out) + end_marker + after

doc_store = '''internal object AnuDocumentContextStore {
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
        raise SystemExit('Could not find AnuDocumentsDialog anchor')
    drawer = drawer.replace(anchor, doc_store + anchor, 1)
    changed.append(str(drawer_path))

# Replace the old "send the whole document into chat" behavior.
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
    changed.append(str(drawer_path))

drawer_path.write_text(drawer, encoding='utf-8')

# ---------------------------------------------------------------------------
# ViewModel/session: expose the document-context refresh and include the
# document as hidden system context, never as a ChatMessage.
# ---------------------------------------------------------------------------
vm = vm_path.read_text(encoding='utf-8')
if 'fun onDocumentContextUpdated()' not in vm:
    anchor = '    fun onApiKeyUpdated(newKey: String) = ZoyaSessionManager.onApiKeyUpdated(newKey)'
    if anchor not in vm:
        raise SystemExit('Could not find ZoyaViewModel document context anchor')
    vm = vm.replace(anchor, '    fun onDocumentContextUpdated() = ZoyaSessionManager.onDocumentContextUpdated()\n\n' + anchor, 1)
    changed.append(str(vm_path))
vm_path.write_text(vm, encoding='utf-8')

session = session_path.read_text(encoding='utf-8')
if 'fun onDocumentContextUpdated()' not in session:
    anchor = '    fun onApiKeyUpdated(newKey: String) {'
    if anchor not in session:
        raise SystemExit('Could not find ZoyaSessionManager document context anchor')
    session = session.replace(anchor, '''    fun onDocumentContextUpdated() {
        ensureInitialized()
        if (isConnected()) reconnect()
    }

''' + anchor, 1)
    changed.append(str(session_path))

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
        raise SystemExit('Could not find conversationContext document insertion anchor')
    session = session.replace(doc_anchor, doc_insert, 1)
    changed.append(str(session_path))
session_path.write_text(session, encoding='utf-8')

# The workflow's first step already has write permission. Commit every source
# change here so later builds start from the same working tree.
if changed:
    subprocess.run(['git', 'config', 'user.name', 'github-actions[bot]'], check=True)
    subprocess.run(['git', 'config', 'user.email', '41898282+github-actions[bot]@users.noreply.github.com'], check=True)
    subprocess.run(['git', 'add', 'app/src/main/java/com/ghaniram/zoya/MainActivity.kt',
                    'app/src/main/java/com/ghaniram/zoya/AnuDrawerFeatures.kt',
                    'app/src/main/java/com/ghaniram/zoya/ZoyaViewModel.kt',
                    'app/src/main/java/com/ghaniram/zoya/ZoyaSessionManager.kt',
                    'tools/apply_anu_drawer_features.py'], check=True)
    subprocess.run(['git', 'commit', '-m', '[Anu UX] Keep documents private and smooth navigation'], check=True)
    subprocess.run(['git', 'push'], check=True)
    print('Committed UX/document changes:', ', '.join(sorted(set(changed))))
else:
    print('Anu UX/document changes already applied.')
