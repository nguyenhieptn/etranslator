#!/usr/bin/env python3
"""Sinh vector drawable Android của logo expanda từ docs/brand/gen_logo.py (một nguồn thông số duy nhất).

    python3 tools/gen_brand_assets.py app/src/main/res

Đổi hình logo thì sửa thông số trong docs/brand/gen_logo.py rồi chạy lại script này.
VectorDrawable không có <circle>/<ellipse> nên mọi hình được đổi sang path.
"""
import importlib.util
import math
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
_spec = importlib.util.spec_from_file_location("gen_logo", os.path.join(ROOT, "docs", "brand", "gen_logo.py"))
logo = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(logo)

INK, WHITE = "#FF0E0E10", "#FFFFFFFF"
ANDROID = 'xmlns:android="http://schemas.android.com/apk/res/android"'


def n(v):
    return f"{float(v):.3f}".rstrip("0").rstrip(".")


def circle_d(cx, cy, r):
    return f"M{n(cx - r)},{n(cy)} a{n(r)},{n(r)} 0 1,0 {n(2 * r)},0 a{n(r)},{n(r)} 0 1,0 {n(-2 * r)},0 Z"


def ellipse_d(cx, cy, rx, ry, rot):
    a = math.radians(rot)
    dx, dy = rx * math.cos(a), rx * math.sin(a)
    arc = f"A{n(rx)},{n(ry)} {n(rot)} 1,0"
    return f"M{n(cx - dx)},{n(cy - dy)} {arc} {n(cx + dx)},{n(cy + dy)} {arc} {n(cx - dx)},{n(cy - dy)} Z"


def convert(fragment, color):
    """Đổi một đoạn SVG do gen_logo sinh ra thành các phần tử của VectorDrawable, tô bằng [color]."""
    root = ET.fromstring(f"<g>{fragment}</g>")
    clips, out = {}, []
    for el in root:
        if el.tag == "clipPath":
            r = el[0].attrib
            x, y, w, h = (float(r[k]) for k in ("x", "y", "width", "height"))
            clips[el.attrib["id"]] = f"M{n(x)},{n(y)} h{n(w)} v{n(h)} h{n(-w)} Z"
    for el in root:
        a = el.attrib
        if el.tag == "circle":
            d = circle_d(float(a["cx"]), float(a["cy"]), float(a["r"]))
        elif el.tag == "ellipse":
            rot = float(re.match(r"rotate\(([-\d.]+)", a["transform"]).group(1))
            d = ellipse_d(float(a["cx"]), float(a["cy"]), float(a["rx"]), float(a["ry"]), rot)
        elif el.tag == "path":
            d = a["d"]
        else:
            continue
        attrs = [f'android:pathData="{d}"']
        if a.get("fill", "none") != "none":
            attrs.append(f'android:fillColor="{color}"')
            if a.get("fill-rule") == "evenodd":
                attrs.append('android:fillType="evenOdd"')
        if "stroke" in a:
            attrs.append(f'android:strokeColor="{color}"')
            attrs.append(f'android:strokeWidth="{n(a["stroke-width"])}"')
            # Ghi rõ kiểu nối nét và giới hạn miter như mặc định của SVG (góc nhọn, giới hạn 4):
            # bộ đọc vector của Compose mặc định khác nên góc vuông của chữ E, P bị vát nếu không ghi.
            if a.get("stroke-linejoin") == "round":
                attrs.append('android:strokeLineJoin="round"')
            else:
                attrs.append('android:strokeLineJoin="miter" android:strokeMiterLimit="4"')
        path = "<path " + " ".join(attrs) + " />"
        clip = re.match(r"url\(#(\w+)\)", a.get("clip-path", ""))
        if clip:
            path = f'<group><clip-path android:pathData="{clips[clip.group(1)]}" />{path}</group>'
        out.append(path)
    return out


def vector(w_dp, h_dp, vw, vh, body, group=""):
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             "<!-- Sinh bởi tools/gen_brand_assets.py từ docs/brand/gen_logo.py; không sửa tay. -->",
             f'<vector {ANDROID}',
             f'    android:width="{n(w_dp)}dp" android:height="{n(h_dp)}dp"',
             f'    android:viewportWidth="{n(vw)}" android:viewportHeight="{n(vh)}">']
    pad = "    "
    if group:
        lines.append(f"    <group {group}>")
        pad = "        "
    lines += [pad + p for p in body]
    if group:
        lines.append("    </group>")
    lines.append("</vector>")
    return "\n".join(lines) + "\n"


def main():
    res = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "app", "src", "main", "res")
    out = os.path.join(res, "drawable")
    os.makedirs(out, exist_ok=True)
    wm, ww = logo.wordmark()
    files = {
        # Biểu tượng (mặt gấu là bong bóng thoại, lòng mặt khoét rỗng): đặt trên nền sáng hoặc trong ô trắng.
        "ic_expanda_symbol.xml": vector(96, 96, 96, 96, convert(logo.symbol(), INK)),
        # Chữ expanda (chữ thường, vẽ bằng nét, không gõ bằng phông): app tô lại theo nền sáng/tối. Khung cao ASC + DESC.
        "ic_expanda_wordmark.xml": vector(ww / 2, logo.WM_H / 2, ww, logo.WM_H, convert(wm, INK)),
        # Icon thích ứng: lưới 96 thu 0,6 (57,6 dp) ở giữa khung 108 dp để mũi đuôi nằm trong vùng an toàn bán kính 33 dp. Cũng là lớp đơn sắc.
        "ic_launcher_fg.xml": vector(108, 108, 108, 108, convert(logo.symbol(), INK),
                                     'android:translateX="25.2" android:translateY="25.2" android:scaleX="0.6" android:scaleY="0.6"'),
        # Icon thông báo: đơn sắc trắng trên nền trong suốt.
        "ic_stat_expanda.xml": vector(24, 24, 96, 96, convert(logo.symbol(), WHITE)),
    }
    for name, content in files.items():
        with open(os.path.join(out, name), "w", encoding="utf-8") as f:
            f.write(content)
        print("wrote", os.path.join(out, name))


if __name__ == "__main__":
    main()
