# -*- coding: utf-8 -*-
"""Skin simulation slide deck (English) — pipeline / preprocessing / Moisture / Pore & Acne."""
import os
from pptx import Presentation
from pptx.util import Inches, Pt, Emu
from pptx.dml.color import RGBColor
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR
from pptx.enum.shapes import MSO_SHAPE
from pptx.oxml.ns import qn

# ---- palette ----
NAVY = RGBColor(0x1F, 0x3A, 0x5F)
BLUE = RGBColor(0x2D, 0x6C, 0xDF)
LIGHT = RGBColor(0xEE, 0xF3, 0xFB)
DARK = RGBColor(0x20, 0x20, 0x20)
GREY = RGBColor(0x66, 0x66, 0x66)
WHITE = RGBColor(0xFF, 0xFF, 0xFF)
ACCENT = RGBColor(0xF2, 0x9F, 0x3D)
CARD = RGBColor(0xF4, 0xF6, 0xFA)

FONT = "Segoe UI"
MONO = "Consolas"

prs = Presentation()
prs.slide_width = Inches(13.333)
prs.slide_height = Inches(7.5)
SW, SH = prs.slide_width, prs.slide_height
BLANK = prs.slide_layouts[6]


def slide():
    return prs.slides.add_slide(BLANK)


def _set_fill(shape, color):
    shape.fill.solid()
    shape.fill.fore_color.rgb = color
    shape.line.fill.background()


def rect(s, x, y, w, h, color, shape=MSO_SHAPE.RECTANGLE, line=None):
    sp = s.shapes.add_shape(shape, x, y, w, h)
    _set_fill(sp, color)
    if line:
        sp.line.color.rgb = line
        sp.line.width = Pt(1)
    sp.shadow.inherit = False
    return sp


def txt(s, x, y, w, h, runs, align=PP_ALIGN.LEFT, anchor=MSO_ANCHOR.TOP,
        space_after=4, line_spacing=1.0):
    """runs: list of paragraphs; each paragraph is list of (text, size, color, bold, font)."""
    tb = s.shapes.add_textbox(x, y, w, h)
    tf = tb.text_frame
    tf.word_wrap = True
    tf.vertical_anchor = anchor
    tf.margin_left = Pt(2)
    tf.margin_right = Pt(2)
    tf.margin_top = Pt(1)
    tf.margin_bottom = Pt(1)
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


def R(t, sz=14, col=DARK, bold=False, fnt=FONT):
    return (t, sz, col, bold, fnt)


def header(s, kicker, title):
    rect(s, 0, 0, SW, Inches(1.15), NAVY)
    rect(s, 0, Inches(1.15), SW, Pt(3), ACCENT)
    txt(s, Inches(0.55), Inches(0.16), Inches(12), Inches(0.3),
        [[R(kicker, 12, RGBColor(0xAF, 0xC6, 0xEA), True)]])
    txt(s, Inches(0.55), Inches(0.42), Inches(12.2), Inches(0.65),
        [[R(title, 26, WHITE, True)]])


def footer(s, n):
    txt(s, Inches(0.55), Inches(7.02), Inches(8), Inches(0.3),
        [[R("AI Skin Simulation Engine  ·  Technical Overview", 9, GREY)]])
    txt(s, Inches(11.3), Inches(7.02), Inches(1.5), Inches(0.3),
        [[R(str(n), 9, GREY)]], align=PP_ALIGN.RIGHT)


def bullet_card(s, x, y, w, h, title, items, title_col=BLUE, num=None):
    rect(s, x, y, w, h, CARD, MSO_SHAPE.ROUNDED_RECTANGLE)
    rect(s, x, y, Pt(5), h, title_col, MSO_SHAPE.ROUNDED_RECTANGLE)
    head_txt = ("%s  " % num if num else "") + title
    txt(s, x + Inches(0.2), y + Inches(0.12), w - Inches(0.35), Inches(0.4),
        [[R(head_txt, 15, title_col, True)]])
    paras = []
    for it in items:
        if isinstance(it, tuple):
            lead, rest = it
            paras.append([R("•  ", 12.5, ACCENT, True), R(lead, 12.5, DARK, True),
                          R(rest, 12.5, DARK)])
        else:
            paras.append([R("•  ", 12.5, ACCENT, True), R(it, 12.5, DARK)])
    txt(s, x + Inches(0.22), y + Inches(0.62), w - Inches(0.45), h - Inches(0.75),
        paras, space_after=6, line_spacing=1.05)


# ════════════════════ 1. TITLE ════════════════════
s = slide()
rect(s, 0, 0, SW, SH, NAVY)
rect(s, 0, Inches(4.55), SW, Pt(3), ACCENT)
txt(s, Inches(0.9), Inches(2.2), Inches(11.5), Inches(1.2),
    [[R("AI Skin Simulation Engine", 44, WHITE, True)]])
txt(s, Inches(0.9), Inches(3.35), Inches(11.5), Inches(1.0),
    [[R("Pipeline · Preprocessing · Moisture · Pore & Acne", 22,
        RGBColor(0xAF, 0xC6, 0xEA), False)]])
txt(s, Inches(0.92), Inches(4.8), Inches(11.5), Inches(1.2),
    [[R("On-device Android engine — Kotlin · PyTorch Mobile · MediaPipe · LiteRT", 14,
        RGBColor(0xC9, 0xD6, 0xEC))],
     [R("Procedural image processing (Lab / HSV) + deep-learning inference", 14,
        RGBColor(0xC9, 0xD6, 0xEC))]])
txt(s, Inches(0.92), Inches(6.6), Inches(11.5), Inches(0.4),
    [[R("package: com.example.prototypemodel", 12, RGBColor(0x8F, 0xA8, 0xD0), False, MONO)]])

# ════════════════════ 2. AGENDA ════════════════════
s = slide()
header(s, "OVERVIEW", "What this deck covers")
cards = [
    ("01", "Pipeline", "End-to-end flow: capture → align → age → branch → paste-back", BLUE),
    ("02", "Preprocessing", "Landmark detection & region masks shared by every feature", RGBColor(0x4C, 0xAF, 0x6B)),
    ("03", "Moisture", "Procedural hydrated / dewy look (the alleviated result)", RGBColor(0x3D, 0x9A, 0xC9)),
    ("04", "Pore & Acne", "Procedural pores + 4 lesion types over a probability map", ACCENT),
]
cw, ch = Inches(2.95), Inches(4.4)
gap = Inches(0.18)
x0 = Inches(0.55)
y0 = Inches(1.55)
for i, (num, t, d, col) in enumerate(cards):
    x = x0 + i * (cw + gap)
    rect(s, x, y0, cw, ch, CARD, MSO_SHAPE.ROUNDED_RECTANGLE)
    rect(s, x, y0, cw, Inches(1.0), col, MSO_SHAPE.ROUNDED_RECTANGLE)
    txt(s, x + Inches(0.2), y0 + Inches(0.12), cw - Inches(0.3), Inches(0.8),
        [[R(num, 30, WHITE, True)]])
    txt(s, x + Inches(0.22), y0 + Inches(1.15), cw - Inches(0.4), Inches(0.6),
        [[R(t, 19, NAVY, True)]])
    txt(s, x + Inches(0.22), y0 + Inches(1.85), cw - Inches(0.4), Inches(2.3),
        [[R(d, 13.5, DARK)]], line_spacing=1.1)
footer(s, 2)

# ════════════════════ 3. PIPELINE — overview ════════════════════
s = slide()
header(s, "01 · PIPELINE", "End-to-end processing flow")
txt(s, Inches(0.55), Inches(1.35), Inches(12.2), Inches(0.5),
    [[R("Screen flow:  ", 13, GREY, True),
      R("Main → Face Capture → Skin Options (age + 1 trouble) → Result (3-up)", 13, DARK)]])

# horizontal step boxes
steps = [
    ("Original\nphoto", GREY),
    ("1. Align\nFFHQ 256 / 478 pts", BLUE),
    ("2. Age once\nSAM(age + 5)", RGBColor(0x4C, 0xAF, 0x6B)),
    ("3. Branch\nLeft / Right", ACCENT),
    ("4. Paste-back\n+ BG matting", NAVY),
]
bw, bh = Inches(2.25), Inches(1.05)
bx = Inches(0.55)
by = Inches(2.05)
gap = (SW - Inches(1.1) - bw * len(steps)) / (len(steps) - 1)
centers = []
for i, (label, col) in enumerate(steps):
    x = bx + i * (bw + gap)
    rect(s, x, by, bw, bh, col, MSO_SHAPE.ROUNDED_RECTANGLE)
    lines = label.split("\n")
    txt(s, x, by, bw, bh,
        [[R(lines[0], 14, WHITE, True)], [R(lines[1], 10.5, RGBColor(0xE8, 0xEE, 0xF8))]],
        align=PP_ALIGN.CENTER, anchor=MSO_ANCHOR.MIDDLE, space_after=1)
    centers.append(x + bw / 2)
    if i < len(steps) - 1:
        ar = s.shapes.add_shape(MSO_SHAPE.RIGHT_ARROW, x + bw + Emu(int(gap * 0.12)),
                                by + bh / 2 - Inches(0.12),
                                Emu(int(gap * 0.76)), Inches(0.24))
        _set_fill(ar, RGBColor(0xB8, 0xC4, 0xD8))

# branch detail under step 3
by2 = Inches(3.7)
lx = Inches(3.45)
rx = Inches(8.0)
det_w = Inches(4.35)
bullet_card(s, lx, by2, det_w, Inches(2.55), "LEFT slot — \"Aging only\"", [
    ("Moisture chip: ", "use baseAged as-is (label \"Aging\")"),
    ("Other troubles: ", "applyTrouble(baseAged, type)"),
    ("Aging family (wrinkle): ", "re-run SAM (+delta)"),
    ("Color/texture: ", "tone-match + procedural composite"),
], title_col=ACCENT)
bullet_card(s, rx, by2, det_w, Inches(2.55), "RIGHT slot — \"Alleviated\"", [
    ("Same for all troubles", ""),
    ("Step 1: ", "moisturize(baseAged)  → dewy look"),
    ("Step 2: ", "CodeFormer restore  → clean & smooth"),
    ("= Aging + Moisture + restoration model", ""),
    ("Fallback: ", "moisturized if CodeFormer missing"),
], title_col=RGBColor(0x3D, 0x9A, 0xC9))
txt(s, Inches(0.55), by2 + Inches(0.6), Inches(2.7), Inches(1.6),
    [[R("Age is computed ONCE.", 12.5, NAVY, True)],
     [R("Both slots share the same aged face, so the only difference between results is the trouble / alleviation itself.", 12, DARK)]],
    line_spacing=1.05)
footer(s, 3)

# ════════════════════ 4. PIPELINE — module map ════════════════════
s = slide()
header(s, "01 · PIPELINE", "Stage-to-module mapping")
rows = [
    ("Stage", "Class / method", "Role", True),
    ("Face align", "FaceAligner.align / detectLandmarksPx", "MediaPipe 478 pts → FFHQ 256 aligned crop", False),
    ("Aging", "SkinSimulator.ageBase / AgingModelHandler", "SAM PyTorch model, currentAge + 5", False),
    ("Trouble", "SkinSimulator.applyTrouble / SkinFeature", "Branch aging vs color/texture family", False),
    ("Moisture", "SkinSimulator.moisturize / MoistureFeature", "Procedural hydrated / dewy effect", False),
    ("Restore", "CodeFormerRestorer.restore", "512 face: remove blemish/redness, smooth", False),
    ("Masks", "LandmarkMasks", "skin / cheek / T-zone / jaw / hotspot masks", False),
    ("Composite", "FaceAligner.pasteBack", "Re-blend onto original photo + white BG", False),
]
tx, ty = Inches(0.55), Inches(1.5)
tw = Inches(12.2)
col_w = [Inches(1.9), Inches(4.7), tw - Inches(6.6)]
rh = Inches(0.62)
for ri, (a, b, c, hd) in enumerate(rows):
    y = ty + ri * rh
    bg = NAVY if hd else (LIGHT if ri % 2 else WHITE)
    rect(s, tx, y, tw, rh, bg)
    fc = WHITE if hd else DARK
    txt(s, tx + Inches(0.12), y, col_w[0], rh, [[R(a, 12.5, fc, True)]], anchor=MSO_ANCHOR.MIDDLE)
    txt(s, tx + col_w[0] + Inches(0.12), y, col_w[1], rh,
        [[R(b, 11.5, WHITE if hd else BLUE, hd, MONO if not hd else FONT)]], anchor=MSO_ANCHOR.MIDDLE)
    txt(s, tx + col_w[0] + col_w[1] + Inches(0.12), y, col_w[2], rh,
        [[R(c, 11.5, fc, False)]], anchor=MSO_ANCHOR.MIDDLE)
txt(s, tx, ty + len(rows) * rh + Inches(0.1), tw, Inches(0.7),
    [[R("Note:  ", 11, NAVY, True),
      R("Color/texture features run on a tone-matched +5 base; paste-back skips color matching (colorRef=null) so the applied tint is not cancelled.", 11, GREY)]],
    line_spacing=1.05)
footer(s, 4)

# ════════════════════ 5. PREPROCESSING ════════════════════
s = slide()
header(s, "02 · PREPROCESSING", "Shared setup for every procedural feature")
txt(s, Inches(0.55), Inches(1.35), Inches(12.2), Inches(0.5),
    [[R("SkinFeature.prepare() runs before any feature. If landmarks fail, the input bitmap is returned unchanged.", 13, DARK)]])
# three step chips
chips = [
    ("Landmark detection", "MediaPipe FaceMesh 478 pts\n(FaceAligner.detectLandmarksPx)", BLUE),
    ("Planar split", "Pixels → R / G / B FloatArray\n(Planar)", RGBColor(0x4C, 0xAF, 0x6B)),
    ("Region masks", "Build skin / cheek / T-zone /\njaw / hotspot (0..1 float)", ACCENT),
]
cw = Inches(3.9)
cx = Inches(0.55)
cy = Inches(1.95)
g = Inches(0.2)
for i, (t, d, col) in enumerate(chips):
    x = cx + i * (cw + g)
    rect(s, x, cy, cw, Inches(1.55), CARD, MSO_SHAPE.ROUNDED_RECTANGLE)
    rect(s, x, cy, cw, Inches(0.5), col, MSO_SHAPE.ROUNDED_RECTANGLE)
    txt(s, x + Inches(0.15), cy + Inches(0.06), cw - Inches(0.3), Inches(0.4),
        [[R("%d.  %s" % (i + 1, t), 14, WHITE, True)]])
    lines = d.split("\n")
    txt(s, x + Inches(0.18), cy + Inches(0.62), cw - Inches(0.35), Inches(0.85),
        [[R(lines[0], 12, DARK)], [R(lines[1], 11, GREY, False, MONO)]], line_spacing=1.05)

# masks table
txt(s, Inches(0.55), Inches(3.75), Inches(12), Inches(0.4),
    [[R("Region masks (LandmarkMasks)", 16, NAVY, True)]])
mrows = [
    ("Mask", "How it is built", "Used by", True),
    ("skin", "Face polygon − (eyes/lips/brows), refined by Lab-L", "global gating", False),
    ("cheek", "Two soft ellipses over the cheeks", "melanin / sensitivity / acne", False),
    ("T-zone", "Forehead + nose bridge + chin band", "sebum / pores", False),
    ("jaw", "One soft ellipse below the mouth", "acne clustering", False),
    ("hotspot", "Small circles on cheeks + nose tip", "sensitivity flush", False),
]
tx, ty = Inches(0.55), Inches(4.25)
tw = Inches(12.2)
cwid = [Inches(1.7), Inches(6.3), tw - Inches(8.0)]
rh = Inches(0.46)
for ri, (a, b, c, hd) in enumerate(mrows):
    y = ty + ri * rh
    bg = NAVY if hd else (LIGHT if ri % 2 else WHITE)
    rect(s, tx, y, tw, rh, bg)
    fc = WHITE if hd else DARK
    txt(s, tx + Inches(0.12), y, cwid[0], rh,
        [[R(a, 12, WHITE if hd else BLUE, True, FONT if hd else MONO)]], anchor=MSO_ANCHOR.MIDDLE)
    txt(s, tx + cwid[0] + Inches(0.12), y, cwid[1], rh, [[R(b, 11.5, fc)]], anchor=MSO_ANCHOR.MIDDLE)
    txt(s, tx + cwid[0] + cwid[1] + Inches(0.12), y, cwid[2], rh, [[R(c, 11.5, fc)]], anchor=MSO_ANCHOR.MIDDLE)
txt(s, tx, ty + len(mrows) * rh + Inches(0.06), tw, Inches(0.4),
    [[R("Color spaces:  ", 11, NAVY, True),
      R("Lab → pigment / lesions · HSV → brightness/saturation · RGB+blur → texture & highlights", 11, GREY)]])
footer(s, 5)

# ════════════════════ 6. MOISTURE ════════════════════
s = slide()
header(s, "03 · MOISTURE & ELASTICITY", "Procedural hydrated / dewy look")
txt(s, Inches(0.55), Inches(1.3), Inches(12.2), Inches(0.75),
    [[R("Goal:  ", 13, NAVY, True),
      R("a desirable, healthy \"hydrated skin\" result — NOT a trouble. Applied in the alleviated slot, right before CodeFormer.", 13, DARK)],
     [R("Why procedural:  ", 12, GREY, True),
      R("the handover modelled it as +15 aging, which just looked older and was indistinguishable from Wrinkle.", 12, GREY)]],
    line_spacing=1.05)
mcards = [
    ("1", "Smoothing", [
        "Gaussian blur (sigma = 3.2) of the image",
        "Blend into skin at skin x 0.45",
        "Fills dry micro-texture - plumped look",
    ], BLUE),
    ("2", "Brighten + warmth (HSV)", [
        "V += 18 x GLOW x skin  (radiance)",
        "S x= (1 + 0.06 x GLOW x skin)",
        "Healthy, hydrated tone",
    ], RGBColor(0x4C, 0xAF, 0x6B)),
    ("3", "Dewy sheen", [
        "Normalize luminance, square it (t^2)",
        "Blur (sigma = 4) -> soft glow region",
        "Lift toward white on bright areas",
    ], ACCENT),
]
cw = Inches(3.95)
cx = Inches(0.55)
cy = Inches(2.75)
g = Inches(0.18)
for i, (num, t, items, col) in enumerate(mcards):
    x = cx + i * (cw + g)
    bullet_card(s, x, cy, cw, Inches(3.1), t, items, title_col=col, num=num)
txt(s, Inches(0.55), Inches(6.05), Inches(12.2), Inches(0.6),
    [[R("Parameters:  ", 12, NAVY, True),
      R("SMOOTH = 0.45 · GLOW = 0.55     |     deterministic (no randomness)     |     file: MoistureFeature.kt", 12, GREY, False, MONO)]])
footer(s, 6)

# ════════════════════ 7. PORE & ACNE — concept ════════════════════
s = slide()
header(s, "04 · PORE & ACNE", "Procedural pores + probability-driven lesions")
txt(s, Inches(0.55), Inches(1.3), Inches(12.2), Inches(0.55),
    [[R("Core idea:  ", 13, NAVY, True),
      R("never stamp a fixed red dot. Each lesion is a darkening tied to the local skin tone, so it reads as real acne.", 13, DARK)]])
pcards = [
    ("1", "Pore noise", [
        "Two octaves: fine (sigma 0.7) + coarse (sigma 1.7)",
        ("Darken-only ", "(negative noise only)"),
        "Density = skin x (0.55 + 0.7 x T-zone)",
        "Denser pores in the oily T-zone",
    ], BLUE),
    ("2", "Lesion placement", [
        "Prob = skin x (0.10 + 0.85 cheek + 0.55 jaw + 0.10 Tzone)",
        "CDF weighted pick (binary search)",
        ("Poisson-disk spacing ", "(>= 11 px apart)"),
        ("40% clustering ", "around existing anchors"),
        "SEED = 42 -> reproducible distribution",
    ], RGBColor(0x4C, 0xAF, 0x6B)),
]
bullet_card(s, Inches(0.55), Inches(2.05), Inches(6.05), Inches(4.5), pcards[0][1] and "Pore noise", pcards[0][2], title_col=BLUE, num="1")
bullet_card(s, Inches(6.75), Inches(2.05), Inches(6.0), Inches(4.5), "Lesion placement", pcards[1][2], title_col=RGBColor(0x4C, 0xAF, 0x6B), num="2")
footer(s, 7)

# ════════════════════ 8. PORE & ACNE — lesions ════════════════════
s = slide()
header(s, "04 · PORE & ACNE", "Lesion compositing in Lab (addLesion)")
txt(s, Inches(0.55), Inches(1.3), Inches(12.2), Inches(0.5),
    [[R("Weighted pool (4 types):  ", 12.5, NAVY, True),
      R("papule 34 · PIH 42 · pustule 8 · spot 16  — brown pigmentation dominates.", 12.5, DARK)]])
lrows = [
    ("Type", "Meaning", "Core darken", "Red (a)", "Brown (b)", "Note", True),
    ("papule", "inflamed bump", "0.16-0.24", "10-15", "7-11", "strongest", False),
    ("pustule", "pustule", "0.12-0.18", "10-15", "6-10", "bright sebum head", False),
    ("PIH", "post-inflam. pigment", "0.12-0.18", "4-7", "12-18", "brown-dominant", False),
    ("spot", "blemish", "0.07-0.12", "6-10", "5-9", "small & faint", False),
]
tx, ty = Inches(0.55), Inches(1.95)
tw = Inches(12.2)
cwid = [Inches(1.5), Inches(3.0), Inches(1.9), Inches(1.5), Inches(1.6), tw - Inches(9.5)]
rh = Inches(0.55)
for ri, row in enumerate(lrows):
    hd = row[-1]
    y = ty + ri * rh
    bg = NAVY if hd else (LIGHT if ri % 2 else WHITE)
    rect(s, tx, y, tw, rh, bg)
    fc = WHITE if hd else DARK
    cx = tx
    for ci in range(6):
        bold = hd or ci == 0
        col = WHITE if hd else (BLUE if ci == 0 else DARK)
        txt(s, cx + Inches(0.1), y, cwid[ci], rh, [[R(row[ci], 11.5, col, bold)]],
            anchor=MSO_ANCHOR.MIDDLE)
        cx += cwid[ci]
# mechanics card
my = ty + len(lrows) * rh + Inches(0.2)
bullet_card(s, Inches(0.55), my, Inches(12.2), Inches(2.2), "Compositing mechanics", [
    ("Multiplicative darken: ", "L -= L x coreDark x intensity  (stays bound to local tone)"),
    ("Add small a (red) and b (brown)", " — same color family, not a sticker on top"),
    ("Dual Gaussian: ", "narrow core + wide halo (x0.45), gated by the skin mask"),
    ("Pustule only: ", "subtle bright sebum head (L +22, b +10), no neon white"),
], title_col=ACCENT)
footer(s, 8)

# ════════════════════ 9. SUMMARY ════════════════════
s = slide()
header(s, "SUMMARY", "Moisture vs Pore & Acne")
srows = [
    ("Aspect", "Moisture", "Pore & Acne", True),
    ("Purpose", "positive hydrated result", "add skin trouble", False),
    ("Color space", "HSV / RGB", "Lab (lesions) / RGB (pores)", False),
    ("Direction", "brighten (glow)", "darken (pits / pigment)", False),
    ("Randomness", "none (deterministic)", "seeded (SEED = 42)", False),
    ("Key masks", "skin + luminance", "skin / cheek / jaw / T-zone", False),
    ("File", "MoistureFeature.kt", "PoreAcneFeature.kt", False),
]
tx, ty = Inches(1.0), Inches(1.7)
tw = Inches(11.3)
cwid = [Inches(2.6), Inches(4.35), tw - Inches(6.95)]
rh = Inches(0.62)
for ri, (a, b, c, hd) in enumerate(srows):
    y = ty + ri * rh
    bg = NAVY if hd else (LIGHT if ri % 2 else WHITE)
    rect(s, tx, y, tw, rh, bg)
    fc = WHITE if hd else DARK
    txt(s, tx + Inches(0.15), y, cwid[0], rh, [[R(a, 13, WHITE if hd else NAVY, True)]], anchor=MSO_ANCHOR.MIDDLE)
    txt(s, tx + cwid[0], y, cwid[1], rh, [[R(b, 12.5, fc)]], anchor=MSO_ANCHOR.MIDDLE)
    txt(s, tx + cwid[0] + cwid[1], y, cwid[2], rh, [[R(c, 12.5, fc)]], anchor=MSO_ANCHOR.MIDDLE)
txt(s, tx, ty + len(srows) * rh + Inches(0.25), tw, Inches(0.8),
    [[R("Both features are pure-Kotlin, model-free, and run on the same aligned & aged face — ", 12.5, DARK),
      R("fast, deterministic, and fully on-device.", 12.5, NAVY, True)]],
    line_spacing=1.1)
footer(s, 9)

out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "skin_simulation_slides.pptx")
prs.save(out)
print("WROTE", out, "slides:", len(prs.slides._sldIdLst))
