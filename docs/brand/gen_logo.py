#!/usr/bin/env python3
"""Sinh logo expanda (SVG) từ các thông số hình học. Thiết kế 08/12/2026: mặt gấu trúc là một bong bóng thoại.

    python3 docs/brand/gen_logo.py docs/brand/assets

Sửa thông số ở đầu file rồi chạy lại; sau đó chạy tools/gen_brand_assets.py để cập nhật icon Android.
Biểu tượng chỉ gồm hình tô MỘT màu (lòng mặt và chấm mắt là lỗ khoét, fill-rule evenodd), nên dạng đơn sắc
(icon thông báo, icon theo chủ đề) dùng được nguyên hình.
"""
import math
import os
import sys

INK, PAPER, WHITE, GRID = "#0E0E10", "#F6F5F2", "#FFFFFF", "#C9C9CF"

# --- Biểu tượng, lưới 96 x 96 ---------------------------------------------
HEAD_X, HEAD_Y, HEAD_R, RING = 48.0, 54.0, 33.0, 7.0   # mặt: tâm, bán kính đường tâm của viền, độ dày viền
TAIL_FROM, TAIL_TO, TAIL_TIP, TAIL_LEN = 114.0, 150.0, 134.0, 13.0  # đuôi bong bóng: chân đuôi trải từ..tới (độ, chiều kim
                                                                    # đồng hồ từ trục ngang), hướng mũi, mũi nhô khỏi viền
TIP_ROUND = 4.8                                        # bo mũi đuôi: độ dài đoạn cạnh thay bằng đường cong
EAR_R, EAR_X, EAR_Y = 12.0, 21.5, 21.5                 # tai trái (tai phải đối xứng qua x = 48)
EYE_RX, EYE_RY, EYE_X, EYE_Y, EYE_ROT = 8.6, 11.6, 35.0, 52.0, 32.0  # mảng mắt trái: elip nghiêng, đầu trên ngả vào trong
PUPIL_R, PUPIL_DX, PUPIL_DY = 2.6, 2.2, -3.2           # chấm sáng trong mắt, lệch vào trong và lên trên
NOSE_Y = 69.0                                          # tâm mũi

# --- Chữ expanda (chữ thường) ------------------------------------------------
X_H, STROKE, ASC, DESC, GAP = 28.0, 7.0, 40.0, 12.0, 6.0  # cao chữ thường, dày nét, cao nét lên (d), nét xuống (p), khe chữ
WM_H = ASC + DESC                                         # chiều cao khung chữ; đường chân chữ ở y = ASC
E_OPEN = 38.0                                             # chữ e: miệng mở từ thanh ngang tới góc này (độ, dưới-phải)


def _pt(cx, cy, r, deg):
    t = math.radians(deg)
    return cx + r * math.cos(t), cy + r * math.sin(t)


def _f(v):
    return f"{v:.2f}".rstrip("0").rstrip(".")


def circle_d(cx, cy, r):
    return f"M{_f(cx - r)} {_f(cy)} a{_f(r)} {_f(r)} 0 1 0 {_f(2 * r)} 0 a{_f(r)} {_f(r)} 0 1 0 {_f(-2 * r)} 0 Z"


def ellipse_d(cx, cy, rx, ry, rot):
    """Elip bán trục rx (ngang), ry (dọc), quay `rot` độ theo chiều kim đồng hồ."""
    a = math.radians(rot)
    dx, dy = ry * math.sin(-a), ry * math.cos(-a)   # đầu trục dọc sau khi quay
    x1, y1, x2, y2 = cx - dx, cy - dy, cx + dx, cy + dy
    arc = f"A{_f(rx)} {_f(ry)} {_f(rot)} 1 0"
    return f"M{_f(x1)} {_f(y1)} {arc} {_f(x2)} {_f(y2)} {arc} {_f(x1)} {_f(y1)} Z"


def bubble_d(r):
    """Viền ngoài của bong bóng mặt: cung tròn bán kính r + đuôi bo mũi."""
    s = _pt(HEAD_X, HEAD_Y, r, TAIL_FROM)
    e = _pt(HEAD_X, HEAD_Y, r, TAIL_TO)
    tip = _pt(HEAD_X, HEAD_Y, HEAD_R + RING / 2 + TAIL_LEN, TAIL_TIP)

    def toward(p):
        vx, vy = p[0] - tip[0], p[1] - tip[1]
        k = TIP_ROUND / math.hypot(vx, vy)
        return tip[0] + vx * k, tip[1] + vy * k

    a, b = toward(s), toward(e)
    return (f"M{_f(e[0])} {_f(e[1])} A{_f(r)} {_f(r)} 0 1 1 {_f(s[0])} {_f(s[1])} "
            f"L{_f(a[0])} {_f(a[1])} Q{_f(tip[0])} {_f(tip[1])} {_f(b[0])} {_f(b[1])} Z")


def nose_d():
    y = NOSE_Y
    return (f"M42.6 {_f(y - 2.6)} Q48 {_f(y - 4.4)} 53.4 {_f(y - 2.6)} Q55.6 {_f(y - 1.6)} 53.8 {_f(y + 0.8)} "
            f"L50.2 {_f(y + 4.2)} Q48 {_f(y + 6)} 45.8 {_f(y + 4.2)} L42.2 {_f(y + 0.8)} "
            f"Q40.4 {_f(y - 1.6)} 42.6 {_f(y - 2.6)} Z")


def check_geometry():
    """Tai không được lấn vào lòng mặt (nếu lấn, dạng đơn sắc sẽ thấy tai thò vào trong)."""
    inner = HEAD_R - RING / 2
    gap = math.hypot(HEAD_X - EAR_X, HEAD_Y - EAR_Y) - EAR_R - inner
    assert gap > 0.2, f"tai lấn vào mặt {gap:.2f}"


def symbol(fill=INK):
    """Năm phần một màu: hai tai + mặt (viền bong bóng, lòng mặt khoét rỗng, mắt có chấm sáng, mũi)."""
    check_geometry()
    inner = HEAD_R - RING / 2
    face = [bubble_d(HEAD_R + RING / 2), circle_d(HEAD_X, HEAD_Y, inner)]
    for sgn, x in ((1, EYE_X), (-1, 96 - EYE_X)):
        face.append(ellipse_d(x, EYE_Y, EYE_RX, EYE_RY, EYE_ROT * sgn))
        face.append(circle_d(x + sgn * PUPIL_DX, EYE_Y + PUPIL_DY, PUPIL_R))
    face.append(nose_d())
    return (f'<circle cx="{_f(EAR_X)}" cy="{_f(EAR_Y)}" r="{_f(EAR_R)}" fill="{fill}"/>'
            f'<circle cx="{_f(96 - EAR_X)}" cy="{_f(EAR_Y)}" r="{_f(EAR_R)}" fill="{fill}"/>'
            f'<path d="{" ".join(face)}" fill="{fill}" fill-rule="evenodd"/>')


def wordmark(fill=INK):
    """Trả về (svg, bề rộng). Chữ thường, nét đều, đầu nét cắt phẳng; mọi nét cong là cung tròn cùng bán kính."""
    sw, h = STROKE, STROKE / 2
    r = (X_H - sw) / 2              # bán kính đường tâm của vòng chữ
    top, base = ASC - X_H, ASC      # đỉnh chữ thường, đường chân chữ
    cy = base - h - r
    out, x = [], 0.0

    def path(d, extra=""):
        out.append(f'<path d="{d}" fill="none" stroke="{fill}" stroke-width="{_f(sw)}" {extra}/>'.replace(" />", "/>"))

    def ring(cx):
        out.append(f'<circle cx="{_f(cx)}" cy="{_f(cy)}" r="{_f(r)}" fill="none" stroke="{fill}" stroke-width="{_f(sw)}"/>')

    # e: thanh ngang qua tâm, vòng mở ở dưới-phải
    cx = x + h + r
    ex, ey = _pt(cx, cy, r, E_OPEN)
    path(f"M{_f(cx - r)} {_f(cy)} H{_f(cx + r)} A{_f(r)} {_f(r)} 0 1 0 {_f(ex)} {_f(ey)}")
    x += 2 * r + sw + GAP
    # x: hai nét chéo cắt phẳng ở đỉnh và chân
    w = 2 * r + sw - 2
    out.append(f'<clipPath id="xh"><rect x="{_f(x - 4)}" y="{_f(top)}" width="{_f(w + 8)}" height="{_f(X_H)}"/></clipPath>')
    path(f"M{_f(x + 1.8)} {_f(top - 3)} L{_f(x + w - 1.8)} {_f(base + 3)} M{_f(x + w - 1.8)} {_f(top - 3)} L{_f(x + 1.8)} {_f(base + 3)}",
         'clip-path="url(#xh)"')
    x += w + GAP
    # p: vòng + thân trái kéo xuống dưới dòng
    ring(x + h + r)
    path(f"M{_f(x + h)} {_f(top)} V{_f(base + DESC)}")
    x += 2 * r + sw + GAP

    def bowl(stem_top):             # a (thân tới đỉnh chữ thường) và d (thân tới đỉnh nét lên)
        nonlocal x
        ring(x + h + r)
        path(f"M{_f(x + 2 * r + h)} {_f(stem_top)} V{_f(base)}")
        x += 2 * r + sw + GAP

    bowl(top)                                                                                      # a
    path(f"M{_f(x + h)} {_f(top)} V{_f(base)} M{_f(x + h)} {_f(cy)} A{_f(r)} {_f(r)} 0 0 1 {_f(x + h + 2 * r)} {_f(cy)} V{_f(base)}")  # n
    x += 2 * r + sw + GAP
    bowl(0)                                                                                        # d
    bowl(top)                                                                                      # a
    return "".join(out), x - GAP


def svg(w, h, body, bg=None):
    rect = f'<rect width="{w:g}" height="{h:g}" fill="{bg}"/>' if bg else ""
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w:g} {h:g}" '
            f'width="{w:g}" height="{h:g}">{rect}{body}</svg>\n')


def tile(size, radius, fill=WHITE, k=0.72):
    """Ô vuông bo góc chứa biểu tượng (chiếm 72% cạnh): icon app và dạng dùng trên nền tối."""
    o = size * (1 - k) / 2
    return (f'<rect width="{size}" height="{size}" rx="{radius}" fill="{fill}"/>'
            f'<g transform="translate({_f(o)} {_f(o)}) scale({k * size / 96:.4f})">{symbol()}</g>')


def lockup(dark=False):
    """Logo ngang: biểu tượng cao 1,8 lần nét lên của chữ (72 so với ASC = 40); khe 14; chữ canh giữa theo dọc."""
    wm, ww = wordmark(WHITE if dark else INK)
    mark = tile(72, 16) if dark else f'<g transform="scale(0.75)">{symbol()}</g>'
    return f'{mark}<g transform="translate(86 10)">{wm}</g>', 86 + ww, 72


def construction():
    k, pad = 6, 48
    s = [f'<rect width="{96 * k + 2 * pad}" height="{96 * k + 2 * pad + 40}" fill="{WHITE}"/>',
         f'<g transform="translate({pad} {pad})">']
    for i in range(0, 97, 8):
        w = 1.4 if i in (0, 48, 96) else 0.6
        s.append(f'<line x1="{i * k}" y1="0" x2="{i * k}" y2="{96 * k}" stroke="{GRID}" stroke-width="{w}"/>')
        s.append(f'<line x1="0" y1="{i * k}" x2="{96 * k}" y2="{i * k}" stroke="{GRID}" stroke-width="{w}"/>')
        s.append(f'<text x="{i * k}" y="-10" font-size="13" text-anchor="middle" fill="#6B6B73" font-family="Helvetica, Arial, sans-serif">{i}</text>')
        s.append(f'<text x="-12" y="{i * k + 4}" font-size="13" text-anchor="end" fill="#6B6B73" font-family="Helvetica, Arial, sans-serif">{i}</text>')
    s.append(f'<g transform="scale({k})" opacity="0.88">{symbol()}</g>')
    s.append(f'<circle cx="{HEAD_X * k}" cy="{HEAD_Y * k}" r="{HEAD_R * k}" fill="none" stroke="#E0484E" stroke-width="1.2" stroke-dasharray="6 5"/>')
    for mx, my in [(EAR_X, EAR_Y), (96 - EAR_X, EAR_Y), (EYE_X, EYE_Y), (96 - EYE_X, EYE_Y), (48, NOSE_Y), (HEAD_X, HEAD_Y)]:
        s.append(f'<circle cx="{mx * k}" cy="{my * k}" r="4" fill="{WHITE}" stroke="{INK}" stroke-width="1.5"/>')
    s.append('</g>')
    s.append(f'<text x="{pad}" y="{96 * k + 2 * pad + 14}" font-size="15" fill="#2E2E33" font-family="Helvetica, Arial, sans-serif">'
             f'Lưới 96 × 96, ô 8. Mặt: tâm ({HEAD_X:g}, {HEAD_Y:g}), r = {HEAD_R:g}, viền {RING:g}; tai r = {EAR_R:g}; '
             f'mắt {EYE_RX:g} × {EYE_RY:g}, nghiêng {EYE_ROT:g}°.</text>')
    return svg(96 * k + 2 * pad, 96 * k + 2 * pad + 40, "".join(s))


def overview():
    lk, _, _ = lockup()
    lkd, _, _ = lockup(dark=True)
    wm, _ = wordmark()
    sizes = "".join(
        f'<g transform="translate(0 {y})"><rect width="{s}" height="{s}" rx="{s * 0.22:g}" fill="{WHITE}"/>'
        f'<g transform="translate({s * 0.14:g} {s * 0.14:g}) scale({s * 0.72 / 96:.4f})">{symbol()}</g></g>'
        for s, y in ((96, 0), (48, 110), (32, 170), (24, 214), (16, 250)))
    body = (
        f'<g transform="translate(50 40) scale(2.8)">{symbol()}</g>'
        f'<g transform="translate(360 40) scale(0.26)">{tile(1024, 230)}</g>'
        f'<g transform="translate(660 40)"><rect width="266" height="266" rx="60" fill="{INK}"/>'
        f'<g transform="translate(20 20) scale(0.221)">{tile(1024, 230)}</g></g>'
        f'<g transform="translate(980 60)">{sizes}</g>'
        f'<g transform="translate(50 360) scale(1.9)">{lk}</g>'
        f'<g transform="translate(50 540)"><rect width="760" height="190" fill="{INK}"/>'
        f'<g transform="translate(40 30) scale(1.75)">{lkd}</g></g>'
        f'<g transform="translate(50 790) scale(1.6)">{wm}</g>'
        f'<g transform="translate(520 795) scale(0.8)">{wm}</g>'
        f'<g transform="translate(760 800) scale(0.45)">{wm}</g>'
    )
    return svg(1200, 900, body, PAPER)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "."
    os.makedirs(out, exist_ok=True)
    wm, ww = wordmark()
    lk, lw, lh = lockup()
    files = {
        "expanda-symbol.svg": svg(96, 96, symbol()),
        "expanda-wordmark.svg": svg(ww, WM_H, wm),
        "expanda-lockup-horizontal.svg": svg(lw, lh, lk),
        "expanda-app-icon.svg": svg(1024, 1024, tile(1024, 230)),
        "expanda-construction.svg": construction(),
        "expanda-overview.svg": overview(),
    }
    for name, content in files.items():
        with open(os.path.join(out, name), "w", encoding="utf-8") as f:
            f.write(content)
        print("wrote", os.path.join(out, name))


if __name__ == "__main__":
    main()
