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

# Drawer gesture must live on the common parent, never as a full-screen sibling.
# A full-screen sibling wins pointer hit-testing and blocks buttons/fields beneath it.
drawer = DRAWER.read_text(encoding="utf-8")

# Required pointer-input APIs for a non-consuming parent observer.
for anchor, addition in [
    ("import androidx.compose.ui.input.pointer.pointerInput\n", "import androidx.compose.ui.input.pointer.PointerEventPass\nimport androidx.compose.ui.input.pointer.awaitFirstDown\nimport androidx.compose.ui.input.pointer.awaitPointerEvent\nimport androidx.compose.ui.input.pointer.awaitPointerEventScope\n"),
]:
    if addition not in drawer:
        if anchor not in drawer:
            raise SystemExit("Pointer import anchor not found")
        drawer = drawer.replace(anchor, anchor + addition, 1)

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
if old_root in drawer:
    drawer = drawer.replace(old_root, new_root, 1)

old_overlay = '''                // Full-screen edge-to-edge drawer gesture. The pointer observer does not
                // consume events, so buttons, fields and navigation remain fully clickable.
                if (!drawerOpen) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                var totalDrag = 0f
                                var tracking = false
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDrag = 0f; tracking = true },
                                    onHorizontalDrag = { _, dragAmount ->
                                        if (tracking && dragAmount > 0f) totalDrag += dragAmount
                                    },
                                    onDragEnd = {
                                        if (tracking && totalDrag >= 72f) drawerOpen = true
                                        tracking = false
                                    },
                                    onDragCancel = { tracking = false; totalDrag = 0f }
                                )
                            }
                    )
                }
'''
if old_overlay in drawer:
    drawer = drawer.replace(old_overlay, '', 1)

write_if_changed(DRAWER, drawer)
print("Anu drawer gesture touch-safe polish applied" if changed else "Anu drawer gesture already touch-safe")
