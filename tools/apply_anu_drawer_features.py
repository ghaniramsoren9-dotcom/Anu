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
