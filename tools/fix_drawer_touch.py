from pathlib import Path

DRAWER = Path("app/src/main/java/com/ghaniram/zoya/AnuDrawerFeatures.kt")
text = DRAWER.read_text(encoding="utf-8")

root = '    Box(Modifier.fillMaxSize().background(colors.background).imePadding()) {'
root_fixed = '''    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                        var previousX = down.position.x
                        var totalRight = 0f
                        var totalVertical = 0f
                        var pressed = true
                        while (pressed) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val dx = change.position.x - previousX
                            val dy = change.position.y - down.position.y
                            if (dx > 0f) totalRight += dx
                            totalVertical = kotlin.math.abs(dy)
                            previousX = change.position.x
                            if (!drawerOpen && totalRight >= 72f && totalRight >= totalVertical * 1.25f) {
                                drawerOpen = true
                            }
                            pressed = change.pressed
                        }
                    }
                }
            }
    ) {'''

if root in text:
    text = text.replace(root, root_fixed, 1)

start_marker = '                // Full-screen edge-to-edge drawer gesture. The pointer observer does not\n'
if start_marker in text:
    start = text.index(start_marker)
    end_marker = '                if (currentTab == AnuNavTab.HOME && !drawerOpen) {'
    end = text.index(end_marker, start)
    text = text[:start] + text[end:]

text = text.replace('import androidx.compose.ui.input.pointer.*\n', '')
required = [
    'import androidx.compose.ui.input.pointer.PointerEventPass\n',
    'import androidx.compose.ui.input.pointer.awaitFirstDown\n',
    'import androidx.compose.ui.input.pointer.awaitPointerEvent\n',
    'import androidx.compose.ui.input.pointer.awaitPointerEventScope\n',
    'import androidx.compose.ui.input.pointer.pointerInput\n',
]
for line in required:
    if line not in text:
        anchor = 'import androidx.compose.ui.layout.onSizeChanged\n'
        if anchor in text:
            text = text.replace(anchor, line + anchor, 1)
        else:
            raise SystemExit('Import insertion anchor not found')

DRAWER.write_text(text, encoding="utf-8")
print("Drawer touch-safe gesture fix applied")
