from pathlib import Path

DRAWER = Path("app/src/main/java/com/ghaniram/zoya/AnuDrawerFeatures.kt")
text = DRAWER.read_text(encoding="utf-8")

# Do not reintroduce await* pointer APIs. The project uses pointerInteropFilter
# for the full-screen, non-consuming drawer gesture instead.
for line in [
    "import androidx.compose.ui.input.pointer.PointerEventPass\n",
    "import androidx.compose.ui.input.pointer.awaitFirstDown\n",
    "import androidx.compose.ui.input.pointer.awaitPointerEvent\n",
    "import androidx.compose.ui.input.pointer.awaitPointerEventScope\n",
]:
    text = text.replace(line, "")

# If an older generated pass left the unsupported await-based root in place,
# leave the source untouched here; fix_compile_errors.py installs the supported
# pointerInteropFilter implementation immediately before this guard runs.
DRAWER.write_text(text, encoding="utf-8")
print("Drawer touch guard: unsupported await pointer APIs removed")
