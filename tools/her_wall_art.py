#!/usr/bin/env python3
"""
Her real wall, the one the bedroom's left wall flickers into for a moment while you choose how hard it'll be
(client/HerWall): photographs of you, taken without your knowing, and the static it comes with.

  her_photos.png   eight snapshots side by side, four across and two down: you walking home from behind, at your
                   desk through a window, asleep, with a friend whose face she's scratched out, your face with the
                   eyes ringed in red, small at the school gate, your lit window at night, your face in a heart.
  wall_glitch.ogg  a second of broken signal: a tear, a crackle, a buzzing hold, two last stutters and nothing.

Run from the project root:  python3 tools/her_wall_art.py
Needs Pillow and numpy, and ffmpeg (with libvorbis) for the sound.
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from poster_art import RATE, write_sound  # noqa: E402

OUT = "src/main/resources/assets/kokuhaku/textures/entity/poster/"
SS = 4
CW, CH = 32, 40  # one snapshot, border and all, in texture pixels
PW, PH = 28, 30  # the picture inside it
RED = (176, 22, 34, 255)


def figure(d, cx, top, scale, colour, back=False):
    """Somebody from the chest up: a head and a pair of shoulders. From behind, the hair comes down over the neck."""
    r = 4.2 * scale
    d.ellipse([cx - r, top, cx + r, top + 2 * r * 1.1], fill=colour)
    sw, sh = 10.5 * scale, 9 * scale
    y0 = top + 2 * r * 0.95
    d.rounded_rectangle([cx - sw, y0, cx + sw, y0 + sh * 1.6], radius=int(5 * scale), fill=colour)
    if back:
        d.rectangle([cx - r * 0.9, top + r, cx + r * 0.9, y0 + 2 * scale], fill=colour)


def snapshot(kind, rnd):
    s = SS
    img = Image.new("RGBA", (PW * s, PH * s), (0, 0, 0, 255))
    d = ImageDraw.Draw(img)
    w, h = PW * s, PH * s
    if kind == 0:  # walking home, from behind, down a street at dusk
        d.rectangle([0, 0, w, h], fill=(92, 88, 96, 255))
        d.polygon([(0, h), (w * 0.38, h * 0.42), (w * 0.62, h * 0.42), (w, h)], fill=(64, 62, 66, 255))
        for x in (w * 0.1, w * 0.86):
            d.rectangle([x - 2 * s, h * 0.1, x + 1 * s, h * 0.6], fill=(52, 50, 56, 255))
        figure(d, w * 0.52, h * 0.36, s * 0.75, (24, 22, 28, 255), back=True)
    elif kind == 1:  # at the desk, through a window, side on
        d.rectangle([0, 0, w, h], fill=(38, 36, 40, 255))
        d.rectangle([w * 0.12, h * 0.12, w * 0.88, h * 0.86], fill=(190, 160, 104, 255))
        figure(d, w * 0.46, h * 0.3, s * 0.8, (40, 30, 26, 255))
        d.rectangle([w * 0.12, h * 0.7, w * 0.88, h * 0.86], fill=(96, 70, 44, 255))
        d.line([w * 0.5, h * 0.12, w * 0.5, h * 0.86], fill=(38, 36, 40, 255), width=2 * s)
    elif kind == 2:  # asleep, from over the bed, in the dark
        d.rectangle([0, 0, w, h], fill=(30, 34, 48, 255))
        d.rounded_rectangle([w * 0.08, h * 0.45, w * 0.95, h * 0.95], radius=4 * s, fill=(70, 78, 100, 255))
        d.ellipse([w * 0.12, h * 0.3, w * 0.5, h * 0.55], fill=(120, 126, 140, 255))
        d.ellipse([w * 0.2, h * 0.26, w * 0.44, h * 0.52], fill=(46, 40, 44, 255))
    elif kind == 3:  # with a friend, whose face is scratched out
        d.rectangle([0, 0, w, h], fill=(120, 128, 120, 255))
        figure(d, w * 0.32, h * 0.22, s * 0.72, (52, 48, 56, 255))
        figure(d, w * 0.72, h * 0.25, s * 0.68, (70, 60, 64, 255))
        cx, cy = w * 0.72, h * 0.25 + 3.2 * s
        for _ in range(16):
            a, b = rnd.uniform(0, 2 * math.pi, 2)
            d.line([cx + math.cos(a) * 4.5 * s, cy + math.sin(a) * 4.5 * s, cx + math.cos(b) * 4.5 * s, cy + math.sin(b) * 4.5 * s],
                   fill=(rnd.integers(10, 40), 12, 14, 255), width=s)
    elif kind == 4:  # your face, close, the eyes ringed
        d.rectangle([0, 0, w, h], fill=(70, 66, 70, 255))
        d.ellipse([w * 0.18, h * 0.1, w * 0.82, h * 1.05], fill=(196, 170, 150, 255))
        d.pieslice([w * 0.14, h * 0.0, w * 0.86, h * 0.7], 180, 360, fill=(36, 30, 32, 255))
        for ex in (0.37, 0.63):
            d.ellipse([w * ex - 2 * s, h * 0.5 - 1.5 * s, w * ex + 2 * s, h * 0.5 + 1.5 * s], fill=(30, 24, 26, 255))
            d.ellipse([w * ex - 5 * s, h * 0.5 - 4.5 * s, w * ex + 5 * s, h * 0.5 + 4.5 * s], outline=RED, width=s)
    elif kind == 5:  # small, at the school gate, from a long way off
        d.rectangle([0, 0, w, h], fill=(150, 156, 160, 255))
        d.rectangle([0, h * 0.62, w, h], fill=(110, 108, 100, 255))
        for x in range(0, w, 4 * s):
            d.line([x, h * 0.3, x, h * 0.66], fill=(60, 64, 70, 255), width=s)
        d.line([0, h * 0.32, w, h * 0.32], fill=(60, 64, 70, 255), width=s)
        figure(d, w * 0.6, h * 0.42, s * 0.4, (28, 30, 40, 255))
        d.ellipse([w * 0.6 - 7 * s, h * 0.38, w * 0.6 + 7 * s, h * 0.72], outline=RED, width=s)
    elif kind == 6:  # your window, lit, at night
        d.rectangle([0, 0, w, h], fill=(14, 14, 22, 255))
        d.rectangle([w * 0.3, h * 0.25, w * 0.7, h * 0.65], fill=(214, 176, 96, 255))
        figure(d, w * 0.5, h * 0.33, s * 0.45, (60, 40, 28, 255))
        d.line([w * 0.5, h * 0.25, w * 0.5, h * 0.65], fill=(14, 14, 22, 255), width=s)
    else:  # your face, in a heart she's drawn round it
        d.rectangle([0, 0, w, h], fill=(96, 90, 92, 255))
        d.ellipse([w * 0.28, h * 0.22, w * 0.72, h * 0.8], fill=(190, 164, 146, 255))
        d.pieslice([w * 0.25, h * 0.16, w * 0.75, h * 0.6], 180, 360, fill=(40, 32, 34, 255))
        cx, cy = w * 0.5, h * 0.5
        pts = []
        for i in range(60):
            t = i / 60 * 2 * math.pi
            x = 16 * math.sin(t) ** 3
            y = 13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t)
            pts.append((cx + x * w / 38, cy - y * h / 34))
        d.line(pts + [pts[0]], fill=RED, width=int(1.5 * s))
    # A flash photo, cheaply printed: soft, grainy, a hot spot in the middle and dark corners.
    img = img.filter(ImageFilter.GaussianBlur(s * 0.6))
    a = np.asarray(img).astype(np.float32)
    yy, xx = np.mgrid[0:h, 0:w]
    r = np.sqrt(((xx - w / 2) / (w / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2)
    a[..., :3] *= (1.12 - 0.42 * np.clip(r, 0, 1.4) ** 2)[..., None]
    a[..., :3] += rnd.normal(0, 9, (h, w, 1))
    grey = a[..., :3].mean(axis=2, keepdims=True)
    a[..., :3] = grey + (a[..., :3] - grey) * 0.7
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8))


def photos():
    rnd = np.random.default_rng(71)
    atlas = Image.new("RGBA", (4 * CW * SS, 2 * CH * SS), (0, 0, 0, 0))
    for k in range(8):
        card = Image.new("RGBA", (CW * SS, CH * SS), (228, 222, 210, 255))
        cd = ImageDraw.Draw(card)
        # Yellowed a little, and a thumb's worth of grime.
        cd.rectangle([0, 0, CW * SS - 1, CH * SS - 1], outline=(196, 188, 172, 255), width=SS // 2)
        card.paste(snapshot(k, rnd), (2 * SS, 2 * SS))
        if k in (0, 5):  # the date, in her writing, along the bottom
            for i in range(5):
                x = 5 * SS + i * 4 * SS
                cd.line([x, (CH - 5) * SS, x + 2 * SS, (CH - 4) * SS], fill=(150, 30, 40, 255), width=SS // 2 + 1)
        atlas.paste(card, ((k % 4) * CW * SS, (k // 4) * CH * SS))
    atlas = atlas.resize((4 * CW, 2 * CH), Image.LANCZOS)
    path = OUT + "her_photos.png"
    atlas.save(path)
    print("wrote", path)


# The glitch, in milliseconds, as client/HerWall plays it: where her wall's showing, and how loud the static is.
SEGMENTS = [(0, 70, 1.0), (70, 130, 0.25), (130, 190, 0.9), (190, 240, 0.2), (240, 520, 0.42), (520, 545, 0.85),
            (545, 820, 0.42), (820, 870, 1.0), (870, 920, 0.7), (920, 960, 0.12)]


def glitch():
    rnd = np.random.default_rng(91)
    n = int(1.0 * RATE)
    t = np.arange(n) / RATE
    y = np.zeros(n)
    for a, b, level in SEGMENTS:
        i0, i1 = int(a / 1000 * RATE), int(b / 1000 * RATE)
        k = i1 - i0
        noise = rnd.normal(0, 1, k)
        # Held for a few samples at a time, so it's digital and not a hiss.
        hold = int(rnd.integers(3, 14))
        noise = np.repeat(noise[::hold], hold)[:k]
        if len(noise) < k:
            noise = np.pad(noise, (0, k - len(noise)))
        buzz = np.sign(np.sin(2 * np.pi * rnd.choice([50, 60, 100, 120]) * t[i0:i1])) * 0.5
        seg = (noise * 0.75 + buzz * (0.6 if level < 0.6 else 0.3)) * level
        # A hard edge in, a few samples out: it cuts, it doesn't fade.
        ramp = np.minimum(1, np.arange(k) / 30.0) * np.minimum(1, (k - np.arange(k)) / 60.0)
        y[i0:i1] += seg * ramp
    # Under the hold, the low drone of something that's always been there.
    i0, i1 = int(0.24 * RATE), int(0.82 * RATE)
    y[i0:i1] += 0.25 * np.sin(2 * np.pi * 43 * t[i0:i1]) * np.minimum(1, np.arange(i1 - i0) / 400.0)
    # Bit-crushed, as if it came down a wire.
    y = np.round(y * 12) / 12
    write_sound("wall_glitch", y)


if __name__ == "__main__":
    photos()
    glitch()
