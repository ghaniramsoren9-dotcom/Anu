from pathlib import Path
import re

p = Path('app/src/main/java/com/ghaniram/zoya/AnuDrawerFeatures.kt')
s = p.read_text(encoding='utf-8')

# Required Compose pointer APIs.
anchor = 'import androidx.compose.ui.input.pointer.pointerInput\n'
imports = ('import androidx.compose.ui.input.pointer.PointerEventPass\n'
           'import androidx.compose.ui.input.pointer.awaitFirstDown\n'
           'import androidx.compose.ui.input.pointer.awaitPointerEvent\n')
if anchor in s:
    for line in imports.splitlines(True):
        if line not in s:
            s = s.replace(anchor, anchor + line, 1)

# The current ChatScreen has no voice callback. Keep only its supported callbacks.
old = 'AnuChatScreen(state, { viewModel.sendText(it) }, { if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect() }, { viewModel.clearChatHistory() }, { viewModel.restoreChatHistory(it) })'
new = 'AnuChatScreen(state, { viewModel.sendText(it) }, { viewModel.clearChatHistory() }, { viewModel.restoreChatHistory(it) })'
s = s.replace(old, new, 1)

# Remove any old full-screen gesture sibling; it blocks touch hit testing.
old_overlay = re.compile(r'''\n\s*Box\(\n\s*modifier = Modifier\n\s*\.align\(Alignment\.CenterStart\)\n\s*\.width\(72\.dp\)\n\s*\.fillMaxHeight\(\)\n\s*\.pointerInput\(Unit\) \{.*?\n\s*\}\n\s*\)''', re.S)
s = old_overlay.sub('', s, count=1)

# Put a non-consuming observer on the common root. Final pass observes touches after
# children, while never calling consume(), so ordinary taps/fields/scroll remain active.
old_root = '    Box(Modifier.fillMaxSize().background(colors.background).imePadding()) {'
new_root = '''    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                        var lastX = down.position.x
                        var totalRight = 0f
                        var pressed = true
                        while (pressed) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull() ?: break
                            val dx = change.position.x - lastX
                            if (dx > 0f) totalRight += dx
                            lastX = change.position.x
                            pressed = change.pressed
                        }
                        if (!drawerOpen && totalRight >= 72f) drawerOpen = true
                    }
                }
            }
    ) {'''
if old_root in s:
    s = s.replace(old_root, new_root, 1)

p.write_text(s, encoding='utf-8')
print('final_compile_fix: applied')
