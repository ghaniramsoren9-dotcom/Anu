from pathlib import Path
import runpy

ROOT = Path("app/src/main/java/com/ghaniram/zoya")
DRAWER = ROOT / "AnuDrawerFeatures.kt"
VIEWMODEL = ROOT / "ZoyaViewModel.kt"

changed = False

# Fix Compose Modifier.clip import used by the whiteboard colour swatches.
drawer = DRAWER.read_text(encoding="utf-8")
if "import androidx.compose.ui.draw.clip\n" not in drawer:
    anchor = "import androidx.compose.ui.geometry.Offset\n"
    if anchor not in drawer:
        raise SystemExit("Compile-fix target not found: AnuDrawerFeatures.kt import anchor")
    drawer = drawer.replace(anchor, anchor + "import androidx.compose.ui.draw.clip\n", 1)
    DRAWER.write_text(drawer, encoding="utf-8")
    changed = True
    print("Added missing Compose Modifier.clip import")

# Expose the already-existing SessionManager restoreChatHistory() through the
# ViewModel used by AnuDrawerFeatures.kt.
vm = VIEWMODEL.read_text(encoding="utf-8")
if "fun restoreChatHistory(messages: List<ChatMessage>)" not in vm:
    anchor = "    fun clearChatHistory() = ZoyaSessionManager.clearChatHistory()\n"
    if anchor not in vm:
        raise SystemExit("Compile-fix target not found: ZoyaViewModel chat-history anchor")
    replacement = anchor + "    fun restoreChatHistory(messages: List<ChatMessage>) = ZoyaSessionManager.restoreChatHistory(messages)\n"
    vm = vm.replace(anchor, replacement, 1)
    VIEWMODEL.write_text(vm, encoding="utf-8")
    changed = True
    print("Added missing ViewModel restoreChatHistory() wrapper")

# The build workflow already invokes this compile-fix script after the requested
# five fixes. Run the final UX/file-flow polish from the same step so the APK is
# built from the corrected source without requiring another workflow edit.
runpy.run_path("tools/apply_anu_polish_fixes.py", run_name="__main__")

print("Compile-error fix: no changes needed" if not changed else "Compile-error fix applied")
