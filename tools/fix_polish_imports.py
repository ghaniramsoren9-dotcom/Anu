from pathlib import Path

DRAWER = Path("app/src/main/java/com/ghaniram/zoya/AnuDrawerFeatures.kt")
text = DRAWER.read_text(encoding="utf-8")
if "import java.io.ByteArrayOutputStream\n" not in text and "ByteArrayOutputStream()" in text:
    anchor = "import java.io.BufferedReader\n"
    if anchor not in text:
        raise SystemExit("Whiteboard import anchor not found")
    text = text.replace(anchor, anchor + "import java.io.ByteArrayOutputStream\n", 1)
    DRAWER.write_text(text, encoding="utf-8")
    print("Added ByteArrayOutputStream import")
else:
    print("Polish imports already valid")
