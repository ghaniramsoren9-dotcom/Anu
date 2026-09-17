from pathlib import Path
import runpy

ROOT = Path("app/src/main/java/com/ghaniram/zoya")
DRAWER = ROOT / "AnuDrawerFeatures.kt"

text = DRAWER.read_text(encoding="utf-8")

# apply_anu_polish_fixes.py intentionally keeps the source transformation small;
# this final guard supplies the imports required by its compact whiteboard UI.
imports = [
    ("import androidx.compose.foundation.gestures.detectHorizontalDragGestures\n", "import androidx.compose.foundation.horizontalScroll\n"),
    ("import androidx.compose.ui.Alignment\n", "import androidx.compose.ui.draw.clip\n"),
    ("import java.io.BufferedReader\n", "import java.io.ByteArrayOutputStream\n"),
]
for anchor, addition in imports:
    if addition not in text:
        if anchor not in text:
            raise SystemExit(f"Missing import anchor: {anchor.strip()}")
        text = text.replace(anchor, anchor + addition, 1)

# MainActivity currently keeps the legacy voice callback in the composable
# signature, while the chat UI no longer exposes a microphone button. Supply
# an empty callback so the drawer call remains type-safe without restoring the
# removed chat microphone UI.
old_four_arg_call = 'AnuChatScreen(state, { text -> viewModel.sendText(text) }, { viewModel.clearChatHistory() }, { messages -> viewModel.restoreChatHistory(messages) })'
new_five_arg_call = 'AnuChatScreen(state, { text -> viewModel.sendText(text) }, {}, { viewModel.clearChatHistory() }, { messages -> viewModel.restoreChatHistory(messages) })'
if old_four_arg_call in text:
    text = text.replace(old_four_arg_call, new_five_arg_call, 1)

old_compact_four_arg_call = 'AnuChatScreen(state, { viewModel.sendText(it) }, { viewModel.clearChatHistory() }, { viewModel.restoreChatHistory(it) })'
new_compact_five_arg_call = 'AnuChatScreen(state, { text -> viewModel.sendText(text) }, {}, { viewModel.clearChatHistory() }, { messages -> viewModel.restoreChatHistory(messages) })'
if old_compact_four_arg_call in text:
    text = text.replace(old_compact_four_arg_call, new_compact_five_arg_call, 1)

# Also normalize the previous five-argument form if an earlier script leaves it
# behind with the old inferred `it` parameters.
old_call = 'AnuChatScreen(state, { viewModel.sendText(it) }, { if (!micGranted) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) else if (state.connectionState == ConnectionState.DISCONNECTED) viewModel.connect() else viewModel.disconnect() }, { viewModel.clearChatHistory() }, { viewModel.restoreChatHistory(it) })'
new_call = 'AnuChatScreen(state, { text -> viewModel.sendText(text) }, {}, { viewModel.clearChatHistory() }, { messages -> viewModel.restoreChatHistory(messages) })'
if old_call in text:
    text = text.replace(old_call, new_call, 1)

# The whiteboard encoder may be emitted in fully-qualified or imported form.
text = text.replace('java.io.ByteArrayOutputStream().use { out ->', 'ByteArrayOutputStream().use { out: ByteArrayOutputStream ->')

DRAWER.write_text(text, encoding="utf-8")

# IMPORTANT: never place a transparent full-screen pointerInput Box above the
# actual UI. That sibling becomes the pointer hit target and blocks taps.
# Replace it with a non-consuming observer attached to the root container so
# child buttons, text fields, scrolling and bottom navigation keep receiving
# touch events normally.
runpy.run_path("tools/fix_drawer_touch.py", run_name="__main__")

print("Final compile/touch guard applied")
