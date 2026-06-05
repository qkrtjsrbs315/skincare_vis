"""Generate the Skincare AI logo and write density-specific PNGs.

Design: a 5-petal lotus mark on a pink gradient rounded square.
- Soft diagonal pink gradient background (light → coral)
- Five white teardrop petals radiating from the center
- White "pearl" center with a small coral accent dot
- Two subtle sparkle accents

Run from repo root:
    python scripts/generate_logo.py
"""

from __future__ import annotations

import math
import os
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter


ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app" / "src" / "main" / "res"
ASSETS = ROOT / "app" / "src" / "main" / "assets"

MASTER = 1024  # render at high res, then downsample

LIGHT = (255, 233, 238)   # top
MID = (255, 195, 207)
DEEP = (244, 143, 177)    # #F48FB1
ACCENT = (236, 102, 138)


def vgradient(width: int, height: int) -> Image.Image:
    """Two-stop vertical gradient, then add a diagonal warm tint."""
    img = Image.new("RGB", (width, height))
    for y in range(height):
        t = y / (height - 1)
        r = int(LIGHT[0] * (1 - t) + DEEP[0] * t)
        g = int(LIGHT[1] * (1 - t) + DEEP[1] * t)
        b = int(LIGHT[2] * (1 - t) + DEEP[2] * t)
        row = Image.new("RGB", (width, 1), (r, g, b))
        img.paste(row, (0, y))
    # Add a subtle diagonal warmth (right side slightly deeper)
    overlay = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    odraw = ImageDraw.Draw(overlay)
    for x in range(width):
        a = int(30 * (x / (width - 1)))
        odraw.line([(x, 0), (x, height)], fill=DEEP + (a,))
    img = img.convert("RGBA")
    img.alpha_composite(overlay)
    return img


def rounded_mask(size: int, radius_ratio: float = 0.22) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(mask)
    r = int(size * radius_ratio)
    d.rounded_rectangle([(0, 0), (size - 1, size - 1)], radius=r, fill=255)
    return mask


def teardrop(canvas_size: int, width: float, height: float) -> Image.Image:
    """Draw a vertical teardrop on a transparent canvas.

    Tip is at the top, round base near the bottom (toward the flower center).
    """
    img = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cx = canvas_size / 2
    cy = canvas_size / 2
    half_w = width / 2
    half_h = height / 2

    # Compose as: a rounded ellipse (base) + a small extra droplet point at the tip.
    # Simpler approximation: a slightly elongated ellipse, with the bottom round and
    # the top a hair narrower via overlaying a triangle of background color.
    # We'll just draw an ellipse and pinch the top with a small white tip.
    d.ellipse(
        [(cx - half_w, cy - half_h * 0.7), (cx + half_w, cy + half_h)],
        fill=(255, 255, 255, 235),
    )
    # Pointed tip on top
    tip_h = half_h * 0.55
    tip_w = half_w * 0.65
    d.polygon(
        [
            (cx, cy - half_h),
            (cx - tip_w, cy - half_h * 0.55),
            (cx + tip_w, cy - half_h * 0.55),
        ],
        fill=(255, 255, 255, 235),
    )
    return img


def build_logo(size: int = MASTER) -> Image.Image:
    bg = vgradient(size, size)
    # Round corners for the rounded-square icon shape (pre-Android 8 fallback).
    bg.putalpha(rounded_mask(size, 0.22))

    # Soft inner glow ring around the center (gives some depth).
    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    glow_r = int(size * 0.30)
    cx = cy = size // 2
    gd.ellipse(
        [(cx - glow_r, cy - glow_r), (cx + glow_r, cy + glow_r)],
        fill=(255, 255, 255, 55),
    )
    glow = glow.filter(ImageFilter.GaussianBlur(size * 0.04))
    bg.alpha_composite(glow)

    # Five petals.
    petal_layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    petal_w = size * 0.20
    petal_h = size * 0.36
    petal_offset = size * 0.20  # distance from center to petal center
    canvas = int(max(petal_w, petal_h) * 2.2)
    for i in range(5):
        angle_deg = -90 + 360 * i / 5  # start top, clockwise
        angle_rad = math.radians(angle_deg)
        px = cx + petal_offset * math.cos(angle_rad)
        py = cy + petal_offset * math.sin(angle_rad)
        petal = teardrop(canvas, petal_w, petal_h)
        # default tip points up; rotate so tip aligns with outward direction
        # outward direction = angle_deg + 0; default tip = -90 deg (up)
        # rotation amount (CCW positive in PIL) = -(angle_deg - (-90)) = -(angle_deg + 90)
        rotated = petal.rotate(-(angle_deg + 90), resample=Image.BICUBIC)
        paste = (int(px - rotated.width / 2), int(py - rotated.height / 2))
        petal_layer.alpha_composite(rotated, paste)

    # Soft drop shadow under the petals.
    shadow = petal_layer.split()[3]  # alpha channel
    shadow = shadow.filter(ImageFilter.GaussianBlur(size * 0.012))
    shadow_img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    shadow_img.putalpha(shadow)
    # tint shadow slightly pink/dark
    shadow_tinted = Image.new("RGBA", (size, size), (200, 70, 110, 60))
    shadow_tinted.putalpha(shadow)
    bg.alpha_composite(shadow_tinted, (int(size * 0.008), int(size * 0.012)))
    bg.alpha_composite(petal_layer)

    # Center pearl: white circle with a small accent inner dot.
    pd = ImageDraw.Draw(bg)
    pearl_r = int(size * 0.095)
    pd.ellipse(
        [(cx - pearl_r, cy - pearl_r), (cx + pearl_r, cy + pearl_r)],
        fill=(255, 255, 255, 255),
    )
    inner_r = int(size * 0.038)
    pd.ellipse(
        [(cx - inner_r, cy - inner_r), (cx + inner_r, cy + inner_r)],
        fill=ACCENT + (255,),
    )

    # Small sparkle accents
    def sparkle(center, radius, alpha=210):
        sx, sy = center
        pd.ellipse(
            [(sx - radius, sy - radius), (sx + radius, sy + radius)],
            fill=(255, 255, 255, alpha),
        )
        # cross highlights
        ch = radius * 0.45
        pd.line([(sx - radius * 1.4, sy), (sx + radius * 1.4, sy)], fill=(255, 255, 255, alpha), width=int(max(1, radius * 0.35)))
        pd.line([(sx, sy - radius * 1.4), (sx, sy + radius * 1.4)], fill=(255, 255, 255, alpha), width=int(max(1, radius * 0.35)))

    sparkle((int(size * 0.79), int(size * 0.21)), int(size * 0.018), 220)
    sparkle((int(size * 0.23), int(size * 0.76)), int(size * 0.013), 190)

    return bg


def save_to(dest: Path, img: Image.Image, size: int) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    resized = img.resize((size, size), Image.LANCZOS)
    resized.save(dest, format="PNG", optimize=True)
    print(f"  wrote {dest.relative_to(ROOT)}  ({size}x{size})")


def main() -> None:
    print("Rendering master logo at", MASTER, "...")
    logo = build_logo(MASTER)
    print("Writing assets...")

    # In-app drawable and assets master (256)
    save_to(RES / "drawable" / "skincare_icon.png", logo, 256)
    save_to(ASSETS / "skincare_icon_256.png", logo, 256)

    # Mipmap densities for the launcher icon
    densities = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    for folder, px in densities.items():
        save_to(RES / folder / "ic_launcher.png", logo, px)
        save_to(RES / folder / "ic_launcher_round.png", logo, px)

    # Save a preview for the user
    preview = ROOT / "scripts" / "logo_preview.png"
    logo.save(preview, format="PNG", optimize=True)
    print(f"Preview: {preview}")


if __name__ == "__main__":
    main()
