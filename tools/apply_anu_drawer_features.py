from pathlib import Path

p = Path('app/src/main/java/com/ghaniram/zoya/MainActivity.kt')
s = p.read_text(encoding='utf-8')
old = 'fun AnuMainScreen(\n'
new = 'fun AnuMainScreenContent(\n'
if new in s:
    print('MainActivity wrapper rename already applied')
elif old in s:
    p.write_text(s.replace(old, new, 1), encoding='utf-8')
    print('Renamed existing AnuMainScreen to AnuMainScreenContent')
else:
    raise SystemExit('Expected AnuMainScreen declaration not found')

drawer = Path('app/src/main/java/com/ghaniram/zoya/AnuDrawerFeatures.kt')
drawer_text = drawer.read_text(encoding='utf-8')
remember_import = 'import androidx.compose.runtime.saveable.rememberSaveable\n'
if remember_import not in drawer_text:
    marker = 'import androidx.compose.runtime.*\n'
    if marker not in drawer_text:
        raise SystemExit('Expected Compose runtime import not found in AnuDrawerFeatures.kt')
    drawer.write_text(drawer_text.replace(marker, marker + remember_import, 1), encoding='utf-8')
    print('Added rememberSaveable import to AnuDrawerFeatures.kt')
else:
    print('rememberSaveable import already present')
