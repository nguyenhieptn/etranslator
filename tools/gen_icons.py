#!/usr/bin/env python3
"""Sinh ui/.../Vectors.kt (ImageVector cho giao diện dùng chung) từ các vector drawable của app Android.

    python3 tools/gen_icons.py

Chạy lại sau tools/gen_brand_assets.py hoặc khi sửa một trong các file drawable bên dưới.
"""
import os
import re
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app/src/main/res/drawable")
OUT = os.path.join(ROOT, "ui/src/commonMain/kotlin/app/etranslator/ui/Vectors.kt")
NAMES = {"Symbol": "ic_expanda_symbol", "Wordmark": "ic_expanda_wordmark", "Mic": "ic_mic", "Hearing": "ic_hearing",
         "Volume": "ic_volume", "GoogleG": "ic_google_g", "Display": "ic_display"}
A = "{http://schemas.android.com/apk/res/android}"


def num(v):
    return re.sub(r"dp$", "", v) + "f"


def color(v):
    v = v.lstrip("#").upper()
    return f"SolidColor(Color(0x{v if len(v) == 8 else 'FF' + v}))"


def path(el, pad):
    g = lambda k: el.attrib.get(A + k)
    args = [f'nodes("{g("pathData")}")']
    if g("fillType") == "evenOdd":
        args.append("pathFillType = PathFillType.EvenOdd")
    if g("fillColor"):
        args.append(f"fill = {color(g('fillColor'))}")
    if g("strokeColor"):
        args += [f"stroke = {color(g('strokeColor'))}", f"strokeLineWidth = {num(g('strokeWidth'))}"]
        args.append(f"strokeLineJoin = StrokeJoin.{g('strokeLineJoin').capitalize()}")
        if g("strokeMiterLimit"):
            args.append(f"strokeLineMiter = {num(g('strokeMiterLimit'))}")
    return f"{pad}addPath({', '.join(args)})"


lines = ["package app.etranslator.ui", "",
         "import androidx.compose.ui.graphics.Color", "import androidx.compose.ui.graphics.PathFillType",
         "import androidx.compose.ui.graphics.SolidColor", "import androidx.compose.ui.graphics.StrokeJoin",
         "import androidx.compose.ui.graphics.vector.ImageVector", "import androidx.compose.ui.graphics.vector.PathParser",
         "import androidx.compose.ui.graphics.vector.group", "import androidx.compose.ui.unit.dp", "",
         "/** Logo và icon của expanda. Sinh bởi tools/gen_icons.py từ res/drawable của app Android; không sửa tay. */",
         "object Vectors {", "    private fun nodes(d: String) = PathParser().parsePathString(d).toNodes()", ""]
for name, f in NAMES.items():
    root = ET.parse(os.path.join(SRC, f + ".xml")).getroot()
    g = lambda k: num(root.attrib[A + k])
    lines.append(f"    val {name}: ImageVector by lazy {{")
    lines.append(f'        ImageVector.Builder("{name}", {g("width")}.dp, {g("height")}.dp, {g("viewportWidth")}, {g("viewportHeight")}).apply {{')
    for el in root:
        if el.tag == "group":
            clip = el.find("clip-path").attrib[A + "pathData"]
            lines.append(f'            group(clipPathData = nodes("{clip}")) {{')
            lines += [path(p, " " * 16) for p in el.findall("path")]
            lines.append("            }")
        else:
            lines.append(path(el, " " * 12))
    lines += ["        }.build()", "    }", ""]
lines[-1] = "}"
open(OUT, "w", encoding="utf-8").write("\n".join(lines) + "\n")
print("wrote", OUT)
