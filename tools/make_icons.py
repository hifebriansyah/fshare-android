#!/usr/bin/env python3
"""Writes the Lucide icons and the logo as Android vector drawables (app/src/main/res/drawable).

    python3 tools/make_icons.py

The icons come from lucide-react (../guru-web/node_modules, or the path given); the logo is the paper plane of ../fshare-web/index.html.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LUCIDE = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT.parent / "guru-web/node_modules/lucide-react"
PLANE = "M3,10L21,3l-5,18l-5,-7l-8,-4ZM11,14L21,3"
OUT = ROOT / "app/src/main/res/drawable"
ICONS = ["search", "x", "plus", "paperclip", "camera", "download", "trash-2", "users", "play", "arrow-down", "image", "video", "music", "file-text", "server", "ellipsis", "folder", "folder-plus", "pencil", "log-out"]
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/make_icons.py: do not edit. -->\n'
OPEN = '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    '


def shape(tag: str, a: dict) -> str:
    n = {k: float(v) for k, v in a.items() if re.fullmatch(r"-?[\d.]+", v)}
    if tag == "path":
        return a["d"]
    if tag == "circle":
        r = n["r"]
        return f"M{n['cx'] - r:g},{n['cy']:g}a{r:g},{r:g} 0 1,0 {2 * r:g},0a{r:g},{r:g} 0 1,0 {-2 * r:g},0"
    if tag == "line":
        return f"M{a['x1']},{a['y1']}L{a['x2']},{a['y2']}"
    if tag == "rect":
        x, y, w, h, r = n.get("x", 0), n.get("y", 0), n["width"], n["height"], n.get("rx", 0)
        arc = f"a{r:g},{r:g} 0 0,1 "
        return (f"M{x + r:g},{y:g}h{w - 2 * r:g}{arc}{r:g},{r:g}v{h - 2 * r:g}{arc}{-r:g},{r:g}h{2 * r - w:g}{arc}{-r:g},{-r:g}v{2 * r - h:g}{arc}{r:g},{-r:g}z")
    raise SystemExit(f"unknown shape: {tag}")


def lucide(name: str) -> str:
    source = (LUCIDE / f"dist/esm/icons/{name}.mjs").read_text()
    alias = re.search(r"export \{ default \} from './([\w-]+)\.mjs'", source)
    if alias:  # an icon that got another name
        source = (LUCIDE / f"dist/esm/icons/{alias[1]}.mjs").read_text()
    shapes = re.findall(r'\[\s*"(\w+)",\s*\{(.*?)\}\s*\]', source, re.S)
    if not shapes:
        raise SystemExit(f"no shapes in {name}")
    paths = ""
    for tag, attrs in shapes:
        d = shape(tag, dict(re.findall(r'(\w+):\s*"([^"]*)"', attrs)))
        paths += f'    <path android:pathData="{d}" android:strokeColor="#FF000000" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round" />\n'
    return (f'{HEAD}<!-- Lucide "{name}" (https://lucide.dev, ISC License) -->\n{OPEN}'
            f'android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n{paths}</vector>\n')


def plane(size: str, view: str, group: str = "") -> str:
    path = f'<path android:pathData="{PLANE}" android:strokeColor="#FFFFFF" android:strokeWidth="1.8" android:strokeLineCap="round" android:strokeLineJoin="round" />'
    body = f"    <group {group}>\n        {path}\n    </group>" if group else f"    {path}"
    return f'{HEAD}{OPEN}android:width="{size}" android:height="{size}" android:viewportWidth="{view}" android:viewportHeight="{view}">\n{body}\n</vector>\n'


OUT.mkdir(parents=True, exist_ok=True)
for icon in ICONS:
    (OUT / f"ic_{icon.replace('-', '_')}.xml").write_text(lucide(icon))
(OUT / "logo.xml").write_text(plane("24dp", "24"))
# inside the safe circle of an adaptive icon: 108 units, the middle 66 are always visible
(OUT / "ic_launcher_foreground.xml").write_text(plane("108dp", "108", 'android:scaleX="2" android:scaleY="2" android:translateX="30" android:translateY="30"'))
print(f"wrote {len(ICONS) + 2} drawables")
