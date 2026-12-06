#!/usr/bin/env python3
"""Sinh bản dựng tham khảo của logo EXPanda (SVG) từ các thông số hình học.

    python3 docs/brand/gen_logo.py docs/brand/assets

Đây KHÔNG phải logo chính thức: là bản dựng để minh họa quy tắc trong logo-guide.md.
Sửa thông số ở đầu file rồi chạy lại để thử phương án khác.
"""
import math
import os
import sys

INK, PAPER, WHITE, GRID = "#0E0E10", "#F6F5F2", "#FFFFFF", "#C9C9CF"

# --- Biểu tượng, lưới 96 x 96 ---------------------------------------------
EAR_R, EAR_Y, EAR_X = 13.0, 24.0, 21.0          # tai: bán kính, tâm y, tâm x (tai phải đối xứng qua x = 48)
EYE_RX, EYE_RY, EYE_ROT = 11.5, 13.5, 30.0      # mảng mắt: elip nghiêng 30 độ
EYE_X, EYE_Y = 32.0, 55.0                       # tâm mảng mắt trái
TAIL_FROM, TAIL_TO, TAIL_TIP, TAIL_LEN = 104.0, 154.0, 132.0, 5.8  # đuôi bong bóng (độ, tính từ trục x theo chiều kim đồng hồ)
NOSE = "M43.6 72.0 h8.8 a2.1 2.1 0 0 1 1.6 3.5 l-4.2 4.6 a2.5 2.5 0 0 1 -3.6 0 l-4.2 -4.6 a2.1 2.1 0 0 1 1.6 -3.5 Z"

# --- Chữ EXPanda ------------------------------------------------------------
CAP_H, STROKE, BOWL_R, GAP = 40.0, 7.0, 10.5, 6.5   # cao chữ hoa, dày nét, bán kính đường tâm của a/n/d, khoảng cách chữ


def eye_point(cx, sign, deg, extra=0.0):
    """Điểm trên biên mảng mắt theo hướng `deg` (với mảng mắt trái; mảng phải lấy đối xứng)."""
    t, a = math.radians(deg), math.radians(EYE_ROT)
    dx, dy = math.cos(t), math.sin(t)
    ux = dx * math.cos(a) + dy * math.sin(a)
    uy = -dx * math.sin(a) + dy * math.cos(a)
    rad = 1.0 / math.sqrt((ux / EYE_RX) ** 2 + (uy / EYE_RY) ** 2) + extra
    return cx + sign * rad * dx, EYE_Y + rad * dy


def symbol(fill=INK):
    def eye(cx, sign):
        b1 = eye_point(cx, sign, TAIL_FROM, -1.2)
        b2 = eye_point(cx, sign, TAIL_TO, -1.2)
        tip = eye_point(cx, sign, TAIL_TIP, TAIL_LEN)
        return (
            f'<ellipse cx="{cx}" cy="{EYE_Y}" rx="{EYE_RX}" ry="{EYE_RY}" '
            f'transform="rotate({EYE_ROT * sign} {cx} {EYE_Y})" fill="{fill}"/>'
            f'<path d="M{b1[0]:.2f} {b1[1]:.2f} L{tip[0]:.2f} {tip[1]:.2f} L{b2[0]:.2f} {b2[1]:.2f} Z" '
            f'fill="{fill}" stroke="{fill}" stroke-width="2" stroke-linejoin="round"/>'
        )
    return (
        f'<circle cx="{EAR_X}" cy="{EAR_Y}" r="{EAR_R}" fill="{fill}"/>'
        f'<circle cx="{96 - EAR_X}" cy="{EAR_Y}" r="{EAR_R}" fill="{fill}"/>'
        + eye(EYE_X, 1) + eye(96 - EYE_X, -1)
        + f'<path d="{NOSE}" fill="{fill}"/>'
    )


def wordmark(fill=INK):
    """Trả về (svg, bề rộng). Mọi nét dày như nhau; mọi nét cong là cung tròn."""
    H, sw, r, half = CAP_H, STROKE, BOWL_R, STROKE / 2
    cy = H - half - r            # tâm vòng tròn của chữ thường
    xtop = cy - r - half         # đỉnh chữ thường (x-height)
    out, x = [], 0.0

    def path(d, extra=""):
        out.append(f'<path d="{d}" fill="none" stroke="{fill}" stroke-width="{sw}" {extra}/>')

    def bowl(x0, tall):          # chữ a (tall=False) và d (tall=True): vòng tròn + nét sổ bên phải
        cx = x0 + half + r
        out.append(f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="none" stroke="{fill}" stroke-width="{sw}"/>')
        path(f"M{cx + r} {0 if tall else xtop} V{H}")
        return 2 * r + sw

    path(f"M{x + 22} {half} H{x + half} V{H - half} H{x + 22} M{x + half} {H / 2} H{x + 19}")   # E
    x += 22 + GAP
    out.append(f'<clipPath id="cap"><rect x="{x - 6}" y="0" width="40" height="{H}"/></clipPath>')
    path(f"M{x + 2.6} -3 L{x + 25.4} {H + 3} M{x + 25.4} -3 L{x + 2.6} {H + 3}", 'clip-path="url(#cap)"')  # X
    x += 28 + GAP
    rb = 10.25
    path(f"M{x + half} {H} V{half} H{x + 12.5} a{rb} {rb} 0 0 1 0 {2 * rb} H{x + half}")       # P
    x += 12.5 + rb + half + GAP
    x += bowl(x, False) + GAP                                                                    # a
    path(f"M{x + half} {xtop} V{H} M{x + half} {cy} a{r} {r} 0 0 1 {2 * r} 0 V{H}")            # n
    x += 2 * r + sw + GAP
    x += bowl(x, True) + GAP                                                                     # d
    x += bowl(x, False)                                                                          # a
    return "".join(out), x


def svg(w, h, body):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w:g} {h:g}" '
            f'width="{w:g}" height="{h:g}">{body}</svg>\n')


def tile(size, radius, fill=WHITE):
    """Ô vuông bo góc chứa biểu tượng (chiếm 70% cạnh) - dạng icon app và dạng dùng trên nền tối."""
    k = size * 0.70 / 96
    return (f'<rect width="{size}" height="{size}" rx="{radius}" fill="{fill}"/>'
            f'<g transform="translate({size * 0.15} {size * 0.15}) scale({k})">{symbol()}</g>')


def lockup(dark=False):
    wm, ww = wordmark(WHITE if dark else INK)
    mark = tile(64, 14) if dark else f'<g transform="scale({64 / 96})">{symbol()}</g>'
    return f'{mark}<g transform="translate(78 12)">{wm}</g>', 78 + ww, 64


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
    marks = [(EAR_X, EAR_Y), (96 - EAR_X, EAR_Y), (EYE_X, EYE_Y), (96 - EYE_X, EYE_Y), (48, 76)]
    for mx, my in marks:
        s.append(f'<circle cx="{mx * k}" cy="{my * k}" r="4" fill="{WHITE}" stroke="{INK}" stroke-width="1.5"/>')
    s.append('</g>')
    s.append(f'<text x="{pad}" y="{96 * k + 2 * pad + 14}" font-size="15" fill="#2E2E33" font-family="Helvetica, Arial, sans-serif">'
             f'Lưới 96 × 96, ô 8. Tai r = {EAR_R:g}; mảng mắt {EYE_RX:g} × {EYE_RY:g}, nghiêng {EYE_ROT:g}°; trục đối xứng x = 48.</text>')
    return svg(96 * k + 2 * pad, 96 * k + 2 * pad + 40, "".join(s))


def overview():
    lk, lw, _ = lockup()
    lkd, _, _ = lockup(dark=True)
    wm, _ = wordmark()
    body = (
        f'<rect width="1200" height="900" fill="{PAPER}"/>'
        f'<g transform="translate(60 50) scale(2.6)">{symbol()}</g>'
        f'<g transform="translate(400 60) scale(0.23)">{tile(1024, 230)}</g>'
        f'<g transform="translate(700 60)"><rect width="236" height="236" rx="53" fill="{INK}"/>'
        f'<g transform="translate(35 35) scale(1.73)">{symbol(WHITE)}</g></g>'
        f'<g transform="translate(60 360) scale(2.0)">{lk}</g>'
        f'<g transform="translate(60 540)"><rect width="760" height="200" fill="{INK}"/>'
        f'<g transform="translate(44 40) scale(1.9)">{lkd}</g></g>'
        f'<g transform="translate(60 790) scale(0.75)">{symbol()}</g>'
        f'<g transform="translate(160 802) scale(0.5)">{symbol()}</g>'
        f'<g transform="translate(232 810) scale(0.333)">{symbol()}</g>'
        f'<g transform="translate(286 814) scale(0.25)">{symbol()}</g>'
        f'<g transform="translate(330 818) scale(0.167)">{symbol()}</g>'
        f'<g transform="translate(420 796) scale(1.5)">{wm}</g>'
    )
    return svg(1200, 900, body)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "."
    os.makedirs(out, exist_ok=True)
    wm, ww = wordmark()
    lk, lw, lh = lockup()
    files = {
        "expanda-symbol.svg": svg(96, 96, symbol()),
        "expanda-wordmark.svg": svg(ww, CAP_H, wm),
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
