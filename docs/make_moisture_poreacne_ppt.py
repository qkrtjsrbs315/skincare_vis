# -*- coding: utf-8 -*-
"""Detailed slide deck (English) — Moisture & Pore&Acne, code-level depth."""
import os
from pptx import Presentation
from pptx.util import Inches, Pt, Emu
from pptx.dml.color import RGBColor
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR
from pptx.enum.shapes import MSO_SHAPE

# ---- palette ----
NAVY = RGBColor(0x1F, 0x3A, 0x5F)
BLUE = RGBColor(0x2D, 0x6C, 0xDF)
GREEN = RGBColor(0x3C, 0x9A, 0x68)
TEAL = RGBColor(0x2F, 0x8F, 0xB3)
DARK = RGBColor(0x20, 0x20, 0x20)
GREY = RGBColor(0x66, 0x66, 0x66)
WHITE = RGBColor(0xFF, 0xFF, 0xFF)
ACCENT = RGBColor(0xE7, 0x8A, 0x2E)
CARD = RGBColor(0xF4, 0xF6, 0xFA)
CODEBG = RGBColor(0x1E, 0x29, 0x3B)
CODEFG = RGBColor(0xE6, 0xED, 0xF7)
CODEKEY = RGBColor(0x7F, 0xB4, 0xFF)
LIGHT = RGBColor(0xEE, 0xF3, 0xFB)

FONT = "Segoe UI"
MONO = "Consolas"

prs = Presentation()
prs.slide_width = Inches(13.333)
prs.slide_height = Inches(7.5)
SW, SH = prs.slide_width, prs.slide_height
BLANK = prs.slide_layouts[6]


def slide():
    return prs.slides.add_slide(BLANK)


def _fill(sp, color):
    sp.fill.solid()
    sp.fill.fore_color.rgb = color
    sp.line.fill.background()
    sp.shadow.inherit = False


def rect(s, x, y, w, h, color, shape=MSO_SHAPE.RECTANGLE):
    sp = s.shapes.add_shape(shape, x, y, w, h)
    _fill(sp, color)
    return sp


def R(t, sz=14, col=DARK, bold=False, fnt=FONT):
    return (t, sz, col, bold, fnt)


def txt(s, x, y, w, h, runs, align=PP_ALIGN.LEFT, anchor=MSO_ANCHOR.TOP,
        space_after=4, line_spacing=1.0):
    tb = s.shapes.add_textbox(x, y, w, h)
    tf = tb.text_frame
    tf.word_wrap = True
    tf.vertical_anchor = anchor
    tf.margin_left = Pt(3)
    tf.margin_right = Pt(3)
    tf.margin_top = Pt(2)
    tf.margin_bottom = Pt(2)
    for i, para in enumerate(runs):
        p = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        p.alignment = align
        p.space_after = Pt(space_after)
        p.line_spacing = line_spacing
        for (t, sz, col, bold, fnt) in para:
            r = p.add_run()
            r.text = t
            r.font.size = Pt(sz)
            r.font.color.rgb = col
            r.font.bold = bold
            r.font.name = fnt
    return tb


def header(s, kicker, title, accent=ACCENT):
    rect(s, 0, 0, SW, Inches(1.12), NAVY)
    rect(s, 0, Inches(1.12), SW, Pt(3), accent)
    txt(s, Inches(0.55), Inches(0.15), Inches(12), Inches(0.3),
        [[R(kicker, 12, RGBColor(0xAF, 0xC6, 0xEA), True)]])
    txt(s, Inches(0.55), Inches(0.42), Inches(12.2), Inches(0.62),
        [[R(title, 25, WHITE, True)]])


def footer(s, n):
    txt(s, Inches(0.55), Inches(7.04), Inches(9), Inches(0.3),
        [[R("Moisture & Pore/Acne — Technical Deep Dive", 9, GREY)]])
    txt(s, Inches(11.5), Inches(7.04), Inches(1.3), Inches(0.3),
        [[R(str(n), 9, GREY)]], align=PP_ALIGN.RIGHT)


def card(s, x, y, w, h, title, items, col=BLUE, num=None, body_sz=12.5):
    rect(s, x, y, w, h, CARD, MSO_SHAPE.ROUNDED_RECTANGLE)
    rect(s, x, y, Pt(5), h, col, MSO_SHAPE.ROUNDED_RECTANGLE)
    head = ("%s   " % num if num else "") + title
    txt(s, x + Inches(0.22), y + Inches(0.12), w - Inches(0.4), Inches(0.42),
        [[R(head, 15, col, True)]])
    paras = []
    for it in items:
        if isinstance(it, tuple):
            lead, rest = it
            paras.append([R("•  ", body_sz, ACCENT, True), R(lead, body_sz, DARK, True),
                          R(rest, body_sz, DARK)])
        else:
            paras.append([R("•  ", body_sz, ACCENT, True), R(it, body_sz, DARK)])
    txt(s, x + Inches(0.24), y + Inches(0.6), w - Inches(0.5), h - Inches(0.72),
        paras, space_after=6, line_spacing=1.08)


def codebox(s, x, y, w, h, lines, title=None):
    rect(s, x, y, w, h, CODEBG, MSO_SHAPE.ROUNDED_RECTANGLE)
    yy = y + Inches(0.12)
    if title:
        txt(s, x + Inches(0.2), yy, w - Inches(0.4), Inches(0.3),
            [[R(title, 11, RGBColor(0x9F, 0xB6, 0xD8), True, MONO)]])
        yy = yy + Inches(0.38)
    paras = []
    for ln in lines:
        paras.append([R(ln, 12, CODEFG, False, MONO)])
    txt(s, x + Inches(0.22), yy, w - Inches(0.44), h - (yy - y) - Inches(0.1),
        paras, space_after=3, line_spacing=1.12)


def table(s, x, y, w, rows, col_w, rh=Inches(0.5), hsz=12, bsz=11.5,
          first_col_mono=False, first_col_color=BLUE):
    for ri, row in enumerate(rows):
        hd = (ri == 0)
        yy = y + ri * rh
        bg = NAVY if hd else (LIGHT if ri % 2 else WHITE)
        rect(s, x, yy, w, rh, bg)
        cx = x
        for ci, cell in enumerate(row):
            fc = WHITE if hd else DARK
            bold = hd or ci == 0
            fnt = FONT
            if not hd and ci == 0:
                fc = first_col_color
                if first_col_mono:
                    fnt = MONO
            txt(s, cx + Inches(0.1), yy, col_w[ci], rh,
                [[R(cell, hsz if hd else bsz, fc, bold, fnt)]], anchor=MSO_ANCHOR.MIDDLE)
            cx += col_w[ci]


# ════════════════ 1. TITLE ════════════════
s = slide()
rect(s, 0, 0, SW, SH, NAVY)
rect(s, 0, Inches(4.7), SW, Pt(3), ACCENT)
txt(s, Inches(0.9), Inches(2.25), Inches(11.5), Inches(1.2),
    [[R("Moisture  &  Pore / Acne", 46, WHITE, True)]])
txt(s, Inches(0.92), Inches(3.5), Inches(11.5), Inches(0.7),
    [[R("Procedural skin-simulation algorithms — a technical deep dive", 21,
        RGBColor(0xAF, 0xC6, 0xEA))]])
txt(s, Inches(0.92), Inches(4.95), Inches(11.5), Inches(1.2),
    [[R("Pure-Kotlin · model-free · runs on the aligned & aged face", 14, RGBColor(0xC9, 0xD6, 0xEC))],
     [R("Color-space math (Lab / HSV / RGB) + landmark region masks", 14, RGBColor(0xC9, 0xD6, 0xEC))]])
txt(s, Inches(0.94), Inches(6.55), Inches(11.5), Inches(0.4),
    [[R("MoistureFeature.kt   ·   PoreAcneFeature.kt", 12, RGBColor(0x8F, 0xA8, 0xD0), False, MONO)]])

# ════════════════ 2. SHARED FOUNDATION ════════════════
s = slide()
header(s, "FOUNDATION", "Where both features run + shared preprocessing")
txt(s, Inches(0.55), Inches(1.3), Inches(12.2), Inches(0.55),
    [[R("Both features are applied to the ", 13, DARK),
      R("aligned + base-aged face (age + 5)", 13, NAVY, True),
      R(", then composited back onto the photo.", 13, DARK)]])
# mini flow
flow = ["Aligned face", "Base aging (SAM +5)", "Feature (this deck)", "Paste-back"]
fw = Inches(2.7)
fx = Inches(0.55)
fy = Inches(1.95)
g = (SW - Inches(1.1) - fw * len(flow)) / (len(flow) - 1)
cols = [GREY, GREEN, ACCENT, NAVY]
for i, (lab, c) in enumerate(zip(flow, cols)):
    x = fx + i * (fw + g)
    rect(s, x, fy, fw, Inches(0.75), c, MSO_SHAPE.ROUNDED_RECTANGLE)
    txt(s, x, fy, fw, Inches(0.75), [[R(lab, 13.5, WHITE, True)]],
        align=PP_ALIGN.CENTER, anchor=MSO_ANCHOR.MIDDLE)
    if i < len(flow) - 1:
        ar = s.shapes.add_shape(MSO_SHAPE.RIGHT_ARROW, x + fw + Emu(int(g * 0.15)),
                                fy + Inches(0.27), Emu(int(g * 0.7)), Inches(0.2))
        _fill(ar, RGBColor(0xB8, 0xC4, 0xD8))
card(s, Inches(0.55), Inches(3.1), Inches(6.05), Inches(3.5), "prepare()  — common setup", [
    ("Landmarks: ", "MediaPipe FaceMesh 478 pts"),
    ("Planar split: ", "pixels → R / G / B FloatArray"),
    ("Region masks: ", "skin / cheek / T-zone / jaw / hotspot"),
    ("Fail-safe: ", "no landmarks → return input unchanged"),
], col=BLUE, body_sz=12.5)
card(s, Inches(6.75), Inches(3.1), Inches(6.0), Inches(3.5), "skin mask (used by both)", [
    "Face polygon minus eyes / lips / brows",
    ("Refined by Lab-L ", "(median ± std soft threshold)"),
    "Drops hair & shadow; values in 0..1",
    ("All masks are float, ", "Gaussian-blurred edges"),
], col=GREEN, body_sz=12.5)
footer(s, 2)

# ════════════════ 3. MOISTURE — overview ════════════════
s = slide()
header(s, "MOISTURE & ELASTICITY", "Goal & design rationale", TEAL)
card(s, Inches(0.55), Inches(1.4), Inches(6.05), Inches(2.4), "What it is", [
    "A desirable, healthy hydrated / dewy look",
    ("NOT a trouble ", "— it is the \"alleviated\" result"),
    "Applied right before CodeFormer restore",
    ("Deterministic ", "— no randomness"),
], col=TEAL)
card(s, Inches(6.75), Inches(1.4), Inches(6.0), Inches(2.4), "Why procedural?", [
    "Handover modelled it as SAM +15 aging",
    "→ just looked like an older face",
    ("Indistinguishable from Wrinkle", ""),
    "Rebuilt procedurally → clearly visible effect",
], col=GREY)
# 3 steps strip
txt(s, Inches(0.55), Inches(4.0), Inches(12), Inches(0.4),
    [[R("Three compositing steps", 16, NAVY, True)]])
steps = [("1", "Smoothing", "plump dry texture"), ("2", "Brighten + warmth", "healthy tone"),
         ("3", "Dewy sheen", "glossy highlights")]
cw = Inches(3.95)
cx = Inches(0.55)
cy = Inches(4.5)
g = Inches(0.18)
for i, (n, t, d) in enumerate(steps):
    x = cx + i * (cw + g)
    rect(s, x, cy, cw, Inches(1.7), CARD, MSO_SHAPE.ROUNDED_RECTANGLE)
    rect(s, x, cy, Inches(0.85), Inches(1.7), TEAL, MSO_SHAPE.ROUNDED_RECTANGLE)
    txt(s, x, cy, Inches(0.85), Inches(1.7), [[R(n, 34, WHITE, True)]],
        align=PP_ALIGN.CENTER, anchor=MSO_ANCHOR.MIDDLE)
    txt(s, x + Inches(1.0), cy + Inches(0.3), cw - Inches(1.1), Inches(0.6),
        [[R(t, 16, NAVY, True)]])
    txt(s, x + Inches(1.0), cy + Inches(0.92), cw - Inches(1.1), Inches(0.6),
        [[R(d, 12.5, GREY)]])
footer(s, 3)

# ════════════════ 4. MOISTURE — step 1 smoothing ════════════════
s = slide()
header(s, "MOISTURE · STEP 1", "Smoothing — plump dry micro-texture", TEAL)
card(s, Inches(0.55), Inches(1.45), Inches(6.05), Inches(3.0), "Idea", [
    "Blend a blurred copy of the image into skin",
    ("Fills dry / flaky micro-texture", ""),
    "Effect confined to the skin mask",
    ("Strength scales with mask value", ""),
], col=TEAL)
codebox(s, Inches(6.75), Inches(1.45), Inches(6.0), Inches(3.0),
        ["blur = gaussianBlur(rgb, sigma=3.2)",
         "",
         "m = skin[i] * SMOOTH      // SMOOTH=0.45",
         "",
         "r = r*(1-m) + blur_r*m",
         "g = g*(1-m) + blur_g*m",
         "b = b*(1-m) + blur_b*m"], title="per-pixel blend")
txt(s, Inches(0.55), Inches(4.75), Inches(12.2), Inches(1.2),
    [[R("Result: ", 13, NAVY, True),
      R("softened pores and fine lines without flattening the whole image — only skin pixels move, "
        "and dark/sharp non-skin detail (brows, lips) is preserved by the mask.", 13, DARK)]],
    line_spacing=1.15)
footer(s, 4)

# ════════════════ 5. MOISTURE — step 2 HSV ════════════════
s = slide()
header(s, "MOISTURE · STEP 2", "Brighten + warmth (HSV)", TEAL)
card(s, Inches(0.55), Inches(1.45), Inches(6.05), Inches(3.0), "Idea", [
    "Convert skin RGB → HSV",
    ("Lift Value ", "(V) for radiance"),
    ("Nudge Saturation ", "(S) for healthy color"),
    "Convert back HSV → RGB",
], col=TEAL)
codebox(s, Inches(6.75), Inches(1.45), Inches(6.0), Inches(3.0),
        ["// GLOW = 0.55,  m = skin[i]",
         "",
         "V += 18 * GLOW * m",
         "S *= (1 + 0.06 * GLOW * m)",
         "",
         "// clamped to [0,255]"], title="HSV adjust")
txt(s, Inches(0.55), Inches(4.75), Inches(12.2), Inches(1.2),
    [[R("Why small numbers? ", 13, NAVY, True),
      R("the lift is intentionally gentle and mask-weighted so the face still looks natural — "
        "a subtle plump glow, not an over-exposed or over-saturated filter.", 13, DARK)]],
    line_spacing=1.15)
footer(s, 5)

# ════════════════ 6. MOISTURE — step 3 sheen ════════════════
s = slide()
header(s, "MOISTURE · STEP 3", "Dewy sheen — soft glossy highlights", TEAL)
card(s, Inches(0.55), Inches(1.4), Inches(6.05), Inches(3.45), "Algorithm", [
    ("Luminance ", "of skin pixels → normalize by max"),
    ("Square it (t²) ", "→ bias toward brightest areas"),
    ("Blur (σ=4) ", "→ broad, soft glow region"),
    "Lift those areas toward white",
    ("Forehead / nose bridge ", "get the dewy finish"),
], col=TEAL)
codebox(s, Inches(6.75), Inches(1.4), Inches(6.0), Inches(3.45),
        ["lum   = luminance(rgb) * skin",
         "sheen = (lum / maxLum)^2",
         "sheen = gaussianBlur(sheen, sigma=4)",
         "",
         "a = sheen * skin * 0.26 * GLOW",
         "r += a * (255 - r)",
         "g += a * (252 - g)",
         "b += a * (248 - b)"], title="sheen highlight")
txt(s, Inches(0.55), Inches(5.1), Inches(12.2), Inches(0.9),
    [[R("Target color (255/252/248) ", 13, NAVY, True),
      R("is a near-white with a hint of warmth, so highlights read as wet/dewy skin rather than a flat white blob.", 13, DARK)]],
    line_spacing=1.15)
footer(s, 6)

# ════════════════ 7. MOISTURE — recap ════════════════
s = slide()
header(s, "MOISTURE · RECAP", "Parameters & role in the pipeline", TEAL)
table(s, Inches(0.55), Inches(1.5), Inches(7.0), [
    ["Parameter", "Value", "Controls"],
    ["SMOOTH", "0.45", "blend amount of blurred copy"],
    ["GLOW", "0.55", "brightness / saturation / sheen"],
    ["blur sigma", "3.2 / 4.0", "smoothing / sheen radius"],
    ["randomness", "none", "fully deterministic"],
], [Inches(2.4), Inches(1.6), Inches(3.0)], rh=Inches(0.55))
card(s, Inches(7.85), Inches(1.5), Inches(4.95), Inches(2.75), "Role: alleviated slot", [
    ("1) moisturize(baseAged)", ""),
    ("2) CodeFormer restore", ""),
    "= Aging + Moisture + restoration",
    ("Fallback: ", "moisturized if CodeFormer fails"),
], col=GREEN)
txt(s, Inches(0.55), Inches(4.7), Inches(12.2), Inches(1.6),
    [[R("Summary:  ", 14, NAVY, True),
      R("smoothing softens texture, the HSV lift adds a healthy tone, and the squared-luminance sheen "
        "places glossy highlights only where skin is already bright — together producing a hydrated, "
        "plumped, dewy result that is clearly distinct from the aging-based Wrinkle.", 14, DARK)]],
    line_spacing=1.2)
footer(s, 7)

# ════════════════ 8. PORE&ACNE — overview ════════════════
s = slide()
header(s, "PORE & ACNE", "Concept & 3-stage structure")
card(s, Inches(0.55), Inches(1.4), Inches(12.25), Inches(1.25), "Core idea", [
    ("Never stamp a fixed red dot. ", "Each lesion is a multiplicative DARKENING tied to the local "
     "skin tone (+ small red/brown), so it reads as natural acne on any skin color."),
], col=ACCENT, body_sz=13)
steps = [("1", "Pore noise", "2-octave darken-only speckle, denser in the T-zone", BLUE),
         ("2", "Lesion placement", "probability map + Poisson spacing + clustering", GREEN),
         ("3", "Lesion compositing", "4 lesion types blended in Lab color space", ACCENT)]
cy = Inches(3.0)
ch = Inches(1.05)
for i, (n, t, d, c) in enumerate(steps):
    y = cy + i * (ch + Inches(0.18))
    rect(s, Inches(0.55), y, Inches(12.25), ch, CARD, MSO_SHAPE.ROUNDED_RECTANGLE)
    rect(s, Inches(0.55), y, Inches(1.0), ch, c, MSO_SHAPE.ROUNDED_RECTANGLE)
    txt(s, Inches(0.55), y, Inches(1.0), ch, [[R(n, 30, WHITE, True)]],
        align=PP_ALIGN.CENTER, anchor=MSO_ANCHOR.MIDDLE)
    txt(s, Inches(1.8), y, Inches(3.3), ch, [[R(t, 17, NAVY, True)]], anchor=MSO_ANCHOR.MIDDLE)
    txt(s, Inches(5.1), y, Inches(7.5), ch, [[R(d, 13, DARK)]], anchor=MSO_ANCHOR.MIDDLE)
txt(s, Inches(0.55), Inches(6.75), Inches(12), Inches(0.3),
    [[R("Global params:  SEED=42 · NUM_ACNE=46 · MIN_DIST_PX=11 · PORE_STRENGTH=0.62 · CLUSTER_PROB=0.40",
        11.5, GREY, False, MONO)]])
footer(s, 8)

# ════════════════ 9. PORE&ACNE — step 1 pore noise ════════════════
s = slide()
header(s, "PORE & ACNE · STEP 1", "Pore noise (2-octave, darken-only)")
card(s, Inches(0.55), Inches(1.4), Inches(6.05), Inches(3.45), "How", [
    ("Fine octave ", "(σ=0.7): pinpoint pores"),
    ("Coarse octave ", "(σ=1.7): mottled texture"),
    ("Darken-only: ", "keep negative noise only"),
    "→ pores read as pits / shadow",
    ("Density higher in the T-zone", ""),
], col=BLUE)
codebox(s, Inches(6.75), Inches(1.4), Inches(6.0), Inches(3.45),
        ["fine   = blur(noise, 0.7)   // [-1,1]",
         "coarse = blur(noise, 1.7)",
         "nf = min(fine,0); nc = min(coarse,0)",
         "",
         "dens  = skin * (0.55 + 0.7*tzone)",
         "delta = (nf*20 + nc*11) * dens * 0.62",
         "rgb  += delta            // darken"], title="addPoreNoise")
txt(s, Inches(0.55), Inches(5.1), Inches(12.2), Inches(0.9),
    [[R("Same delta on R/G/B ", 13, NAVY, True),
      R("→ a luminance (shading) change, not a color change, so pores stay neutral and natural.", 13, DARK)]],
    line_spacing=1.15)
footer(s, 9)

# ════════════════ 10. PORE&ACNE — step 2 prob map ════════════════
s = slide()
header(s, "PORE & ACNE · STEP 2a", "Probability map — where lesions can appear")
codebox(s, Inches(0.55), Inches(1.5), Inches(12.25), Inches(1.4),
        ["prob = skin * (0.10 + 0.85*cheek + 0.55*jaw + 0.10*tzone)",
         "if (skin <= 0.5) prob = 0          // skin-gated"], title="per-pixel probability")
table(s, Inches(0.55), Inches(3.3), Inches(12.25), [
    ["Region", "Weight", "Meaning"],
    ["cheek", "0.85", "main acne area"],
    ["jaw", "0.55", "lower-face clustering"],
    ["T-zone", "0.10", "mild contribution"],
    ["base (skin)", "0.10", "everywhere on skin"],
], [Inches(3.0), Inches(2.2), Inches(7.05)], rh=Inches(0.55))
txt(s, Inches(0.55), Inches(6.5), Inches(12.2), Inches(0.6),
    [[R("The map biases lesions toward the cheeks and jawline — the realistic acne distribution.", 13, DARK)]])
footer(s, 10)

# ════════════════ 11. PORE&ACNE — step 2b sampling ════════════════
s = slide()
header(s, "PORE & ACNE · STEP 2b", "Sampling — spacing + clustering")
card(s, Inches(0.55), Inches(1.4), Inches(6.05), Inches(3.7), "Sampling rules", [
    ("Weighted pick: ", "CDF + binary search over prob"),
    ("Poisson-disk: ", "reject if < 11 px from any chosen"),
    ("40% clustering: ", "place near an existing anchor"),
    ("Cluster radius ", "8–18 px around the anchor"),
    ("Target ", "= 46 lesions (NUM_ACNE)"),
    ("SEED = 42 ", "→ same face, same layout"),
], col=GREEN)
codebox(s, Inches(6.75), Inches(1.4), Inches(6.0), Inches(3.7),
        ["while chosen < 46 and tries < max:",
         "  if chosen and rand < 0.40:",
         "    anchor = pick random chosen",
         "    r = 8..18 ; theta = 0..2pi",
         "    x,y = anchor + r*(cos,sin)",
         "  else:",
         "    x,y = weightedPick(prob)",
         "  if min-dist OK: add (x,y)"], title="samplePositions")
txt(s, Inches(0.55), Inches(5.35), Inches(12.2), Inches(0.9),
    [[R("Spacing prevents an even \"polka-dot\" look; clustering reproduces how real acne forms in groups.", 13, DARK)]],
    line_spacing=1.15)
footer(s, 11)

# ════════════════ 12. PORE&ACNE — step 3 lesion types ════════════════
s = slide()
header(s, "PORE & ACNE · STEP 3a", "Four lesion types (weighted pool)")
txt(s, Inches(0.55), Inches(1.3), Inches(12.2), Inches(0.45),
    [[R("Pool weights:  ", 13, NAVY, True),
      R("papule 34 · PIH 42 · pustule 8 · spot 16   →   brown pigmentation dominates", 13, DARK)]])
table(s, Inches(0.55), Inches(1.95), Inches(12.25), [
    ["Type", "Meaning", "Core darken", "Red (a)", "Brown (b)", "Note"],
    ["papule", "inflamed bump", "0.16 – 0.24", "10 – 15", "7 – 11", "strongest"],
    ["pustule", "pustule", "0.12 – 0.18", "10 – 15", "6 – 10", "bright sebum head"],
    ["PIH", "post-inflam. pigment", "0.12 – 0.18", "4 – 7", "12 – 18", "brown-dominant"],
    ["spot", "blemish", "0.07 – 0.12", "6 – 10", "5 – 9", "small & faint"],
], [Inches(1.6), Inches(3.3), Inches(2.15), Inches(1.6), Inches(1.7), Inches(1.9)],
   rh=Inches(0.62), first_col_mono=True)
txt(s, Inches(0.55), Inches(5.5), Inches(12.2), Inches(1.0),
    [[R("Each lesion also has a random core radius and halo radius. ", 13, DARK),
      R("PIH leans brown (b high, a low); papule/pustule lean red.", 13, NAVY, True)]],
    line_spacing=1.15)
footer(s, 12)

# ════════════════ 13. PORE&ACNE — step 3b mechanics ════════════════
s = slide()
header(s, "PORE & ACNE · STEP 3b", "Lesion compositing in Lab (addLesion)")
card(s, Inches(0.55), Inches(1.4), Inches(6.05), Inches(3.9), "Mechanics", [
    ("Dual Gaussian: ", "narrow core + wide halo (×0.45)"),
    ("Intensity ", "gated by the skin mask"),
    ("Multiplicative darken ", "of local L"),
    ("Add red (a) + brown (b) ", "scaled by intensity"),
    "→ stays in the person's tonal family",
    ("Pustule: ", "subtle bright head (L+22, b+10)"),
], col=ACCENT)
codebox(s, Inches(6.75), Inches(1.4), Inches(6.0), Inches(3.9),
        ["gHalo = exp(-d^2 / 2*haloSig^2)",
         "gCore = exp(-d^2 / 2*coreSig^2)",
         "inten = (gCore + 0.45*gHalo) * skin",
         "",
         "L -= L * coreDark * inten   // darken",
         "A += redAmt  * inten        // red",
         "B += brownAmt* inten        // brown"], title="per-pixel, in Lab")
txt(s, Inches(0.55), Inches(5.55), Inches(12.2), Inches(0.9),
    [[R("Key: ", 13, ACCENT, True),
      R("darkening is multiplicative on the LOCAL L, so the same lesion looks right on light or dark skin "
        "— it is acne, not a colored decal floating on top.", 13, DARK)]],
    line_spacing=1.15)
footer(s, 13)

# ════════════════ 14. SUMMARY ════════════════
s = slide()
header(s, "SUMMARY", "Moisture vs Pore & Acne")
table(s, Inches(1.0), Inches(1.6), Inches(11.3), [
    ["Aspect", "Moisture", "Pore & Acne"],
    ["Purpose", "positive hydrated result", "add skin trouble"],
    ["Color space", "HSV / RGB", "Lab (lesions) · RGB (pores)"],
    ["Direction", "brighten (glow)", "darken (pits / pigment)"],
    ["Randomness", "none (deterministic)", "seeded (SEED = 42)"],
    ["Key masks", "skin + luminance", "skin / cheek / jaw / T-zone"],
    ["Steps", "smooth → HSV lift → sheen", "pores → placement → lesions"],
    ["File", "MoistureFeature.kt", "PoreAcneFeature.kt"],
], [Inches(2.5), Inches(4.3), Inches(4.5)], rh=Inches(0.56))
txt(s, Inches(1.0), Inches(6.4), Inches(11.3), Inches(0.8),
    [[R("Both are pure-Kotlin, model-free, deterministic where it matters, and run fully on-device "
        "on the same aligned & aged face.", 13.5, NAVY, True)]],
    align=PP_ALIGN.CENTER, line_spacing=1.15)
footer(s, 14)

out = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "moisture_poreacne_slides.pptx")
prs.save(out)
print("WROTE", out, "slides:", len(prs.slides._sldIdLst))
