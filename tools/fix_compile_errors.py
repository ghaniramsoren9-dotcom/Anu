from pathlib import Path
import re
import runpy

ROOT = Path("app/src/main/java/com/ghaniram/zoya")
DRAWER = ROOT / "AnuDrawerFeatures.kt"
VIEWMODEL = ROOT / "ZoyaViewModel.kt"

changed = False

drawer = DRAWER.read_text(encoding="utf-8")

# The Compose version used by this project does not expose the await* pointer
# helpers used by the previous drawer implementation. Remove those imports and
# use the supported pointerInteropFilter observer below.
for line in [
    "import androidx.compose.ui.input.pointer.PointerEventPass\n",
    "import androidx.compose.ui.input.pointer.awaitFirstDown\n",
    "import androidx.compose.ui.input.pointer.awaitPointerEvent\n",
    "import androidx.compose.ui.input.pointer.awaitPointerEventScope\n",
]:
    drawer = drawer.replace(line, "")
if "import androidx.compose.ui.input.pointer.pointerInteropFilter\n" not in drawer:
    anchor = "import androidx.compose.ui.input.pointer.pointerInput\n"
    if anchor not in drawer:
        raise SystemExit("Compile-fix target not found: pointerInput import anchor")
    drawer = drawer.replace(anchor, anchor + "import androidx.compose.ui.input.pointer.pointerInteropFilter\n", 1)
    changed = True

# pointerInteropFilter is experimental in this Compose version and the project
# treats warnings as errors, so opt in explicitly.
marker = "fun AnuMainScreen(viewModel: ZoyaViewModel, onOpenControlCenter: () -> Unit) {"
if marker in drawer and "@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)\n" + marker not in drawer:
    drawer = drawer.replace(marker, "@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)\n" + marker, 1)
    changed = True

# Remove any full-screen awaitPointerEventScope observer and install the
# non-consuming MotionEvent observer on the root container.
root_start = '    Box(Modifier.fillMaxSize().background(colors.background).imePadding()) {'
root_gesture = '''    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding()
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        drawerGestureStartX = event.x
                        drawerGestureStartY = event.y
                        drawerGestureTracking = true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (drawerGestureTracking && !drawerOpen) {
                            val dx = event.x - drawerGestureStartX
                            val dy = kotlin.math.abs(event.y - drawerGestureStartY)
                            if (dx >= 72f && dx >= dy * 1.25f) {
                                drawerOpen = true
                                drawerGestureTracking = false
                            }
                        }
                    }
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL -> drawerGestureTracking = false
                }
                false
            }
    ) {'''
if root_start in drawer and "drawerGestureStartX" not in drawer:
    drawer = drawer.replace(root_start, root_gesture, 1)
    state_anchor = '    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0\n'
    state_add = state_anchor + '    var drawerGestureStartX by remember { mutableFloatStateOf(0f) }\n    var drawerGestureStartY by remember { mutableFloatStateOf(0f) }\n    var drawerGestureTracking by remember { mutableStateOf(false) }\n'
    drawer = drawer.replace(state_anchor, state_add, 1)
    changed = True

# If an earlier pass already installed the await-based root, replace it by the
# supported pointerInteropFilter block, then ensure state exists.
if "awaitPointerEventScope" in drawer or "awaitFirstDown" in drawer:
    drawer = re.sub(
        r'(?s)    Box\(\s*Modifier\s*\.fillMaxSize\(\)\s*\.background\(colors\.background\)\s*\.imePadding\(\)\s*\.pointerInput\(Unit\)\s*\{.*?\n    \) \{',
        root_gesture,
        drawer,
        count=1,
    )
    if "var drawerGestureStartX by" not in drawer:
        state_anchor = '    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0\n'
        state_add = state_anchor + '    var drawerGestureStartX by remember { mutableFloatStateOf(0f) }\n    var drawerGestureStartY by remember { mutableFloatStateOf(0f) }\n    var drawerGestureTracking by remember { mutableStateOf(false) }\n'
        drawer = drawer.replace(state_anchor, state_add, 1)
    changed = True

# Remove the old 72dp gesture sibling. The root observer handles the full-screen
# left-to-right swipe without stealing child touches.
drawer = re.sub(
    r'\n\s*Box\(\s*modifier = Modifier\s*\.align\(Alignment\.CenterStart\)\s*\.width\(72\.dp\)\s*\.fillMaxHeight\(\)\s*\.pointerInput\(Unit\)\s*\{.*?\n\s*\}\s*\n\s*\}',
    '',
    drawer,
    count=1,
)

# Keep the Chat call aligned with the current ChatScreen signature while
# preserving JSON restore. Remove the obsolete chat mic callback only.
drawer = drawer.replace(
    'AnuChatScreen(state, { viewModel.sendText(it) }, { if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect() }, { viewModel.clearChatHistory() }, { viewModel.restoreChatHistory(it) })',
    'AnuChatScreen(state, { text -> viewModel.sendText(text) }, { viewModel.clearChatHistory() }, { messages -> viewModel.restoreChatHistory(messages) })'
)
drawer = drawer.replace(
    'AnuChatScreen(state, { viewModel.sendText(it) }, { if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect() }, { viewModel.clearChatHistory() })',
    'AnuChatScreen(state, { text -> viewModel.sendText(text) }, { viewModel.clearChatHistory() })'
)
# Also normalize any remaining compact Chat lambda to an explicit parameter.
drawer = drawer.replace('AnuChatScreen(state, { viewModel.sendText(it) }', 'AnuChatScreen(state, { text -> viewModel.sendText(text) }', 1)

# Fix bottom-nav lambda inference explicitly.
drawer = drawer.replace('AnuBottomNavBar(currentTab) { currentTab = it }', 'AnuBottomNavBar(currentTab) { tab -> currentTab = tab }')

# Modifier.clip import used by the whiteboard colour swatches.
if "import androidx.compose.ui.draw.clip\n" not in drawer:
    anchor = "import androidx.compose.ui.geometry.Offset\n"
    if anchor not in drawer:
        raise SystemExit("Compile-fix target not found: AnuDrawerFeatures.kt import anchor")
    drawer = drawer.replace(anchor, anchor + "import androidx.compose.ui.draw.clip\n", 1)
    changed = True

DRAWER.write_text(drawer, encoding="utf-8")

# Expose the existing SessionManager restore method through the ViewModel.
vm = VIEWMODEL.read_text(encoding="utf-8")
if "fun restoreChatHistory(messages: List<ChatMessage>)" not in vm:
    anchor = "    fun clearChatHistory() = ZoyaSessionManager.clearChatHistory()\n"
    if anchor not in vm:
        raise SystemExit("Compile-fix target not found: ZoyaViewModel chat-history anchor")
    vm = vm.replace(anchor, anchor + "    fun restoreChatHistory(messages: List<ChatMessage>) = ZoyaSessionManager.restoreChatHistory(messages)\n", 1)
    VIEWMODEL.write_text(vm, encoding="utf-8")
    changed = True

# This script used to call a polish script that reintroduced experimental
# awaitPointerEventScope. The polish script is now compile-safe and no longer
# rewrites the drawer gesture implementation.
runpy.run_path("tools/apply_anu_polish_fixes.py", run_name="__main__")
print("Compile-error/touch fix applied" if changed else "Compile-error fix: no changes needed")