"""Shugyō launcher icon: a Neo-Tokyo lucky cat (maneki-neko).

A cream cat with one paw raised, a red collar and gold bell, holding a gold koban coin stamped 修,
in front of a striped retro sun over an orange perspective grid, with scanlines.

Usage: python3 lucky_cat.py ../../app/src/main/res   (also writes SVG/PNG previews to /tmp/icons)
"""
import os, sys
from fontTools.ttLib import TTCollection
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen

INK, PAPER, SEAL, GOLD, RED = "07080A", "F2EEE6", "FF5F1F", "FFB627", "FF3B4E"
AMBER_DARK = "B86A00"


def ell(cx, cy, rx, ry):
    return f"M{cx-rx:.2f},{cy:.2f}a{rx:.2f},{ry:.2f} 0,1 0,{2*rx:.2f},0a{rx:.2f},{ry:.2f} 0,1 0,{-2*rx:.2f},0Z"


def rect(x, y, w, h):
    return f"M{x:.2f},{y:.2f}h{w:.2f}v{h:.2f}h{-w:.2f}Z"


def kanji(ch, cx, cy, size):
    """The glyph's outline as path data, fitted into a size x size box centred on (cx, cy)."""
    font = TTCollection("/usr/share/fonts/opentype/noto/NotoSansCJK-Black.ttc").fonts[0]  # JP
    gs = font.getGlyphSet()
    name = font.getBestCmap()[ord(ch)]
    bp = BoundsPen(gs)
    gs[name].draw(bp)
    x0, y0, x1, y1 = bp.bounds
    s = size / max(x1 - x0, y1 - y0)
    ox = cx - (x0 + x1) / 2 * s
    oy = cy + (y0 + y1) / 2 * s
    pen = SVGPathPen(gs, ntos=lambda v: f"{v:.2f}")
    gs[name].draw(TransformPen(pen, (s, 0, 0, -s, ox, oy)))
    return pen.getCommands()


# Each element: dict(d, fill, alpha, stroke, sw, rule, grad)
def P(d, fill=None, alpha=1.0, stroke=None, sw=0.0, rule=None, grad=None):
    return dict(d=d, fill=fill, alpha=alpha, stroke=stroke, sw=sw, rule=rule, grad=grad)


# ---------------------------------------------------------------- background
SUN_C, SUN_R = (54, 45), 29
HORIZON = 75
bg = [P(rect(0, 0, 108, 108), INK)]
bg.append(P(rect(0, 0, 108, 108), grad=("radial", 54, 46, 54, SEAL, 0.38, INK, 0.0)))
# The retro sun: amber at the top, hot red-orange below, cut by widening bands.
bg.append(P(ell(SUN_C[0], SUN_C[1], SUN_R, SUN_R), grad=("linear", 54, SUN_C[1] - SUN_R, 54, SUN_C[1] + SUN_R, GOLD, 1.0, RED, 1.0)))
y, h = 50.0, 0.9
while y < SUN_C[1] + SUN_R:
    bg.append(P(rect(0, y, 108, h), INK))
    y += 4.6 - h * 0.6
    h += 0.55
# The floor: a perspective grid under the horizon.
bg.append(P(rect(0, HORIZON, 108, 33), INK))
grid = []
for i in range(-9, 10):
    x_far = 54 + i * 4.2
    x_near = 54 + i * 21
    grid.append(f"M{x_far:.2f},{HORIZON}L{x_near:.2f},108")
yy, gap = HORIZON, 1.6
while yy < 108:
    grid.append(f"M0,{yy:.2f}L108,{yy:.2f}")
    yy += gap
    gap *= 1.45
bg.append(P("".join(grid), stroke=SEAL, sw=0.45, alpha=0.75))
bg.append(P(f"M0,{HORIZON}L108,{HORIZON}", stroke=GOLD, sw=0.7, alpha=0.9))
# Scanlines over everything.
bg.append(P("".join(rect(0, y, 108, 0.55) for y in [i * 1.7 for i in range(64)]), INK, alpha=0.32))

# ---------------------------------------------------------------- the cat
HEAD = ell(54, 47, 19.5, 16.5)
EAR_L = "M36.2,43.5L38.6,24.2Q39.2,22.6 40.6,23.6L50.5,32.6Z"
EAR_R = "M71.8,43.5L69.4,24.2Q68.8,22.6 67.4,23.6L57.5,32.6Z"
EAR_L_IN = "M39.4,38.5L40.8,27.6L47.6,33.6Z"
EAR_R_IN = "M68.6,38.5L67.2,27.6L60.4,33.6Z"
BODY = "M38.5,86Q34.5,72 41,61.5L67,61.5Q73.5,72 69.5,86Z"
PAW_UP = "M69.2,64.5L70.6,40.5Q71,33.8 77,33.6Q83,33.8 83.2,40.5L81.6,64.5Z"
BASE = rect(36.5, 84.6, 35, 2.6)
COIN = ell(46.2, 75.4, 7.6, 9.6)
PAW_COIN = ell(41.6, 80.2, 5.0, 4.2)
COLLAR = "M37.4,58.8Q54,66.4 70.6,58.8L71.2,62.8Q54,70.4 36.8,62.8Z"
BELL = ell(54, 66.8, 3.4, 3.4)
EYE_L = "M40.6,50.2Q46,42.6 51.4,50.2Q46,46.4 40.6,50.2Z"
EYE_R = "M56.6,50.2Q62,42.6 67.4,50.2Q62,46.4 56.6,50.2Z"
NOSE = "M52,53.8L56,53.8L54,56.2Z"
MOUTH = "M50.2,56.8Q52.1,59.6 54,56.9Q55.9,59.6 57.8,56.8"
WHISKERS = ("M35.2,53.4L44.2,54.6M34.8,57.2L44,57.2M35.6,61L44.4,59.4"
            "M72.8,53.4L63.8,54.6M73.2,57.2L64,57.2M72.4,61L63.6,59.4")
SILHOUETTE = [EAR_L, EAR_R, BODY, HEAD, PAW_UP, BASE]

fg = []
# An orange rim light, offset to one side, like a cel lit by neon.
for d in SILHOUETTE:
    fg.append(P(d, SEAL, stroke=SEAL, sw=4.2, alpha=0.9))
for d in SILHOUETTE:
    fg.append(P(d, INK, stroke=INK, sw=3.0))
fg.append(P(BASE, RED))
fg.append(P(BASE[:-1] + "Z", stroke=GOLD, sw=0.5, alpha=0.8))
fg.append(P(BODY, PAPER))
fg.append(P(EAR_L, PAPER))
fg.append(P(EAR_R, PAPER))
fg.append(P(EAR_L_IN, SEAL))
fg.append(P(EAR_R_IN, SEAL))
fg.append(P(HEAD, PAPER))
# A calico patch over the left ear and brow.
fg.append(P("M36.2,43.2Q35,35.4 40.2,31.6Q46.4,28.4 50.4,33Q49.6,38.2 45,40.2Q40.6,41.4 36.2,43.2Z", SEAL))
fg.append(P("M62.6,32.2Q66.8,30 70.2,33.6Q68.6,36.4 65.2,36Q62.8,35.2 62.6,32.2Z", GOLD))
fg.append(P(COLLAR, RED, stroke=INK, sw=1.0))
fg.append(P(BELL, GOLD, stroke=INK, sw=1.0))
fg.append(P("M51.8,67.6L56.2,67.6", stroke=INK, sw=0.9))
fg.append(P(ell(53, 65.6, 0.9, 0.7), "FFFFFF", alpha=0.85))
# The raised paw, palm out, with orange beans.
fg.append(P(PAW_UP, PAPER))
fg.append(P(ell(76.9, 44.6, 3.4, 2.9), SEAL))
for x, y in ((73.6, 39.3), (76.9, 37.9), (80.2, 39.3)):
    fg.append(P(ell(x, y, 1.25, 1.35), SEAL))
# The koban coin, stamped 修.
fg.append(P(COIN, GOLD, stroke=INK, sw=1.4))
fg.append(P(ell(46.2, 75.4, 6.0, 8.0), stroke=AMBER_DARK, sw=0.6))
fg.append(P(ell(43.6, 70.2, 1.4, 2.6), "FFFFFF", alpha=0.45))
fg.append(P(kanji("修", 46.2, 75.6, 8.4), INK))
fg.append(P(PAW_COIN, PAPER, stroke=INK, sw=1.0))
# Face: happy closed eyes, nose, mouth, whiskers, a flush.
fg.append(P(ell(42.2, 55.6, 3.2, 1.9), SEAL, alpha=0.38))
fg.append(P(ell(65.8, 55.6, 3.2, 1.9), SEAL, alpha=0.38))
fg.append(P(EYE_L, INK))
fg.append(P(EYE_R, INK))
fg.append(P(NOSE, SEAL, stroke=INK, sw=0.5))
fg.append(P(MOUTH, stroke=INK, sw=0.9))
fg.append(P(WHISKERS, stroke=INK, sw=0.55, alpha=0.7))

# ---------------------------------------------------------------- themed (one colour) icon
mono = [
    P(EAR_L, "FFFFFF"), P(EAR_R, "FFFFFF"),
    P(HEAD + EYE_L + EYE_R + NOSE, "FFFFFF", rule="evenOdd"),
    P(BODY + ell(46.2, 75.4, 9.0, 11.0), "FFFFFF", rule="evenOdd"),
    P(PAW_UP, "FFFFFF"), P(BASE, "FFFFFF"),
    P(COIN + kanji("修", 46.2, 75.6, 8.4), "FFFFFF", rule="evenOdd"),
]


# The cat sits a little smaller than the canvas, so the sun rings it and the grid shows.
SCALE, PIVOT = 0.8, (54, 60)

# ---------------------------------------------------------------- writers
def argb(hexrgb, a):
    return f"#{round(a * 255):02X}{hexrgb}"


def vector_xml(els, scale=1.0):
    out = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Generated by tools/icon/lucky_cat.py -->",
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    xmlns:aapt="http://schemas.android.com/aapt"',
           '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">']
    if scale != 1.0:
        out.append(f'    <group android:scaleX="{scale}" android:scaleY="{scale}" android:pivotX="{PIVOT[0]}" android:pivotY="{PIVOT[1]}">')
    for e in els:
        attrs = []
        if e["fill"]:
            attrs.append(f'android:fillColor="{argb(e["fill"], 1)}"')
            if e["alpha"] != 1:
                attrs.append(f'android:fillAlpha="{e["alpha"]:.2f}"')
        if e["stroke"]:
            attrs += [f'android:strokeColor="{argb(e["stroke"], 1)}"', f'android:strokeWidth="{e["sw"]}"',
                      'android:strokeLineJoin="round"', 'android:strokeLineCap="round"']
            if e["alpha"] != 1:
                attrs.append(f'android:strokeAlpha="{e["alpha"]:.2f}"')
        if e["rule"]:
            attrs.append(f'android:fillType="{e["rule"]}"')
        a = " ".join(attrs)
        if e["grad"]:
            g = e["grad"]
            if g[0] == "radial":
                _, cx, cy, r, c1, a1, c2, a2 = g
                spec = f'android:type="radial" android:centerX="{cx}" android:centerY="{cy}" android:gradientRadius="{r}"'
            else:
                _, x1, y1, x2, y2, c1, a1, c2, a2 = g
                spec = f'android:type="linear" android:startX="{x1}" android:startY="{y1}" android:endX="{x2}" android:endY="{y2}"'
            out.append(f'    <path {a} android:pathData="{e["d"]}">'.replace("<path  ", "<path "))
            out.append('        <aapt:attr name="android:fillColor">')
            out.append(f'            <gradient {spec} android:startColor="{argb(c1, a1)}" android:endColor="{argb(c2, a2)}" />')
            out.append("        </aapt:attr>")
            out.append("    </path>")
        else:
            out.append(f'    <path {a} android:pathData="{e["d"]}" />')
    if scale != 1.0:
        out.append("    </group>")
    out.append("</vector>")
    return "\n".join(out) + "\n"


def svg_body(els, ids):
    defs, body = [], []
    for e in els:
        st = []
        if e["grad"]:
            g = e["grad"]
            gid = f"g{next(ids)}"
            if g[0] == "radial":
                _, cx, cy, r, c1, a1, c2, a2 = g
                defs.append(f'<radialGradient id="{gid}" gradientUnits="userSpaceOnUse" cx="{cx}" cy="{cy}" r="{r}">'
                            f'<stop offset="0" stop-color="#{c1}" stop-opacity="{a1}"/><stop offset="1" stop-color="#{c2}" stop-opacity="{a2}"/></radialGradient>')
            else:
                _, x1, y1, x2, y2, c1, a1, c2, a2 = g
                defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}">'
                            f'<stop offset="0" stop-color="#{c1}" stop-opacity="{a1}"/><stop offset="1" stop-color="#{c2}" stop-opacity="{a2}"/></linearGradient>')
            st.append(f"fill:url(#{gid})")
        elif e["fill"]:
            st.append(f'fill:#{e["fill"]};fill-opacity:{e["alpha"]}')
        else:
            st.append("fill:none")
        if e["stroke"]:
            st.append(f'stroke:#{e["stroke"]};stroke-width:{e["sw"]};stroke-opacity:{e["alpha"]};stroke-linejoin:round;stroke-linecap:round')
        if e["rule"]:
            st.append("fill-rule:evenodd")
        body.append(f'<path style="{";".join(st)}" d="{e["d"]}"/>')
    return defs, body


def preview(layers, mask, tint=None):
    """layers: (elements, scale) pairs."""
    import itertools
    ids = itertools.count()
    defs, body = [], []
    for els, sc in layers:
        d, b = svg_body(els, ids)
        defs += d
        if sc != 1.0:
            b = [f'<g transform="translate({PIVOT[0]},{PIVOT[1]}) scale({sc}) translate({-PIVOT[0]},{-PIVOT[1]})">'] + b + ["</g>"]
        body += b
    clip = {"circle": '<circle cx="54" cy="54" r="36"/>',
            "squircle": '<rect x="18" y="18" width="72" height="72" rx="20"/>'}[mask]
    inner = "".join(body)
    if tint:
        inner = f'<rect x="0" y="0" width="108" height="108" fill="#{tint[0]}"/><g fill-opacity="1" style="fill:#{tint[1]}">{inner}</g>'
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72" width="288" height="288">'
            f'<defs>{"".join(defs)}<clipPath id="m">{clip}</clipPath></defs><g clip-path="url(#m)">{inner}</g></svg>')


if __name__ == "__main__":
    os.makedirs("/tmp/icons", exist_ok=True)
    open("/tmp/icons/cat_circle.svg", "w").write(preview([(bg, 1.0), (fg, SCALE)], "circle"))
    open("/tmp/icons/cat_squircle.svg", "w").write(preview([(bg, 1.0), (fg, SCALE)], "squircle"))
    themed = [dict(e, fill="1B1206" if e["fill"] else None) for e in mono]
    open("/tmp/icons/cat_mono.svg", "w").write(preview([([P(rect(0, 0, 108, 108), "FFD9C2")], 1.0), (themed, SCALE)], "circle"))
    if len(sys.argv) > 1:
        res = sys.argv[1]
        open(f"{res}/drawable/ic_launcher_bg.xml", "w").write(vector_xml(bg))
        open(f"{res}/drawable/ic_launcher_foreground.xml", "w").write(vector_xml(fg, SCALE))
        open(f"{res}/drawable/ic_launcher_mono.xml", "w").write(vector_xml(mono, SCALE))
        print("wrote", res)
