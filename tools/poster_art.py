#!/usr/bin/env python3
"""
Paints the posters on the left wall of the menu bedroom, one for each difficulty, the sticky notes for the modes,
the paper they get crumpled into, the pins they hang from and the fairy lights strung over them; and makes the
sounds of them coming down (a tear, a crumple, a ball of paper landing).

They're the kind of thing pinned up in a teenager's room: hand-lettered in marker on whatever paper was to hand,
washi tape at the corners, a doodle in the margin. The Impossible one is wrong: red, smudged, a heart dripping
down it, hung crooked off a single pin.

Everything's drawn four times too big and brought down, so marker strokes keep their soft edges. The letters are
set one at a time with a little tilt and bounce each, the way nobody writes in a straight line.

Run from the project root:  python3 tools/poster_art.py
Needs Pillow and numpy, and ffmpeg (with libvorbis) for the sounds.
"""
import math
import os
import random
import subprocess
import tempfile
import wave

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = "src/main/resources/assets/kokuhaku/"
OUT = ROOT + "textures/entity/poster/"
SS = 4  # drawn this many times bigger, then brought down
W, H = 96, 128  # a poster, in texture pixels
BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
ROUND = "/usr/share/fonts/opentype/inter/Inter-ExtraBold.otf"
HAND = "/usr/share/fonts/truetype/freefont/FreeSerifItalic.ttf"
THIN = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"


def font(path, size):
    try:
        return ImageFont.truetype(path, size)
    except OSError:
        return ImageFont.truetype(BOLD, size)


def paper(w, h, c, seed, grain=7, fold=True):
    """A sheet of paper: a little uneven, darker at the edges, with the crease it came folded with."""
    rnd = np.random.default_rng(seed)
    a = np.zeros((h, w, 4), np.float32)
    a[..., :3] = c
    a[..., 3] = 255
    n = rnd.normal(0, grain, (h // SS + 1, w // SS + 1))
    n = np.kron(n, np.ones((SS, SS)))[:h, :w]
    a[..., :3] += n[..., None]
    yy, xx = np.mgrid[0:h, 0:w]
    edge = np.minimum(np.minimum(xx, w - 1 - xx), np.minimum(yy, h - 1 - yy)) / (6.0 * SS)
    a[..., :3] *= (0.86 + 0.14 * np.clip(edge, 0, 1))[..., None]
    if fold:
        # Folded in half once, in a bag: a faint line across the middle and the light falling off one side of it.
        mid = h // 2 + int(rnd.integers(-3, 4)) * SS
        a[mid - SS // 2:mid + SS // 2, :, :3] *= 0.9
        a[mid:mid + 6 * SS, :, :3] *= np.linspace(0.95, 1.0, 6 * SS)[:, None, None]
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def hand(im, text, box, path, c, seed, tilt=6.0, bounce=0.06, stroke=0, stroke_c=None, squeeze=1.0, max_size=None):
    """Lettered by hand into the box: each letter on its own slant and height, the whole word fitted to the box."""
    rnd = random.Random(seed)
    x0, y0, x1, y1 = [v * SS for v in box]
    bw, bh = x1 - x0, y1 - y0
    size = max_size * SS if max_size else bh
    while True:
        f = font(path, int(size))
        widths = [f.getbbox(ch)[2] - f.getbbox(ch)[0] if ch != " " else size * 0.32 for ch in text]
        total = sum(widths) * squeeze + (len(text) - 1) * size * 0.04
        if total <= bw or size < 6:
            break
        size *= 0.95
    x = x0 + (bw - total) / 2
    base = y0 + bh / 2
    for ch, cw in zip(text, widths):
        if ch == " ":
            x += cw * squeeze
            continue
        pad = int(size * 0.6)
        g = Image.new("RGBA", (int(cw + pad * 2), int(size * 1.6 + pad)), (0, 0, 0, 0))
        d = ImageDraw.Draw(g)
        bb = f.getbbox(ch)
        # Every letter on the same line: set from its baseline, not centred, or the full stops float.
        d.text((pad - bb[0], pad + size * 0.8), ch, font=f, fill=c, anchor="ls",
               stroke_width=stroke * SS, stroke_fill=stroke_c or c)
        g = g.rotate(rnd.uniform(-tilt, tilt), resample=Image.BICUBIC, expand=False)
        if squeeze != 1.0:
            g = g.resize((max(1, int(g.width * squeeze)), g.height), Image.LANCZOS)
        dy = rnd.uniform(-bounce, bounce) * size
        im.alpha_composite(g, (int(x - pad * squeeze), int(base - size * 0.45 - pad + dy)))
        x += cw * squeeze + size * 0.04


def marker(im, pts, c, width, seed=0, wobble=0.6):
    """A line in marker, never quite straight."""
    rnd = random.Random(seed)
    d = ImageDraw.Draw(im)
    p = [(x * SS + rnd.uniform(-wobble, wobble) * SS, y * SS + rnd.uniform(-wobble, wobble) * SS) for x, y in pts]
    d.line(p, fill=c, width=int(width * SS), joint="curve")
    for x, y in (p[0], p[-1]):
        r = width * SS / 2
        d.ellipse((x - r, y - r, x + r, y + r), fill=c)


def heart(im, cx, cy, s, c, outline=None, width=1.0):
    """A heart drawn the way you'd draw one: two bumps and a point."""
    pts = []
    for i in range(80):
        t = i / 80 * 2 * math.pi
        x = 16 * math.sin(t) ** 3
        y = -(13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t))
        pts.append(((cx + x * s / 32) * SS, (cy + y * s / 32) * SS))
    d = ImageDraw.Draw(im)
    if c is not None:
        d.polygon(pts, fill=c)
    if outline is not None:
        d.line(pts + [pts[0]], fill=outline, width=int(width * SS), joint="curve")


def tape(im, cx, cy, w, h, angle, c):
    """A strip of washi tape, see-through, its ends torn."""
    t = Image.new("RGBA", (int(w * SS), int(h * SS)), c)
    a = np.array(t)
    rnd = np.random.default_rng(int(cx * 31 + cy))
    for end in (0, a.shape[1] - 1):
        for y in range(a.shape[0]):
            k = int(abs(rnd.normal(0, 1.2)) * SS)
            if end == 0:
                a[y, :k, 3] = 0
            else:
                a[y, a.shape[1] - k:, 3] = 0
    # Stripes, faint.
    for x in range(0, a.shape[1], 3 * SS):
        a[:, x:x + SS, :3] = (a[:, x:x + SS, :3] * 0.88).astype(np.uint8)
    t = Image.fromarray(a).rotate(angle, resample=Image.BICUBIC, expand=True)
    im.alpha_composite(t, (int(cx * SS - t.width / 2), int(cy * SS - t.height / 2)))


def small(im, lines, top, c, seed, size=9.5, path=HAND, gap=1.15, x0=8, x1=W - 8):
    y = top
    for i, line in enumerate(lines):
        hand(im, line, (x0, y, x1, y + size), path, c, seed + i, tilt=4, bounce=0.05, max_size=size)
        y += size * gap


def down(im):
    return im.resize((im.width // SS, im.height // SS), Image.LANCZOS)


def save(im, name):
    os.makedirs(OUT, exist_ok=True)
    im.save(OUT + name + ".png")
    print("wrote", OUT + name + ".png", im.size)


# ------------------------------------------------------------------------------------------------ the posters

def easy():
    im = paper(W * SS, H * SS, (246, 226, 230), 11)
    pink, ink = (226, 108, 146, 255), (120, 58, 84, 255)
    tape(im, 14, 6, 22, 7, 24, (150, 214, 196, 170))
    tape(im, W - 14, 6, 22, 7, -20, (250, 190, 120, 170))
    hand(im, "EASY", (10, 20, W - 10, 50), ROUND, pink, 3, tilt=7, stroke=1, stroke_c=ink)
    marker(im, [(14, 56), (40, 58), (60, 55), (82, 57)], pink, 1.4, 5)
    # A daisy and a smile, doodled in the corner while she was waiting.
    for i in range(6):
        a = i / 6 * 2 * math.pi
        ImageDraw.Draw(im).ellipse([((20 + math.cos(a) * 5.5) - 3.2) * SS, ((88 + math.sin(a) * 5.5) - 3.2) * SS,
                                    ((20 + math.cos(a) * 5.5) + 3.2) * SS, ((88 + math.sin(a) * 5.5) + 3.2) * SS],
                                   fill=(255, 255, 255, 255), outline=ink, width=SS)
    ImageDraw.Draw(im).ellipse([16.5 * SS, 84.5 * SS, 23.5 * SS, 91.5 * SS], fill=(250, 206, 90, 255), outline=ink, width=SS)
    heart(im, 76, 92, 13, (240, 150, 178, 255), ink, 0.8)
    small(im, ["i'll leave you", "little hints."], 62, ink, 21, size=10)
    small(im, ["home by midnight :)"], 110, (150, 90, 110, 255), 23, size=8.5, path=THIN)
    return down(im)


def medium():
    im = paper(W * SS, H * SS, (220, 230, 242), 12)
    blue, ink = (70, 96, 160, 255), (40, 46, 80, 255)
    tape(im, W / 2, 5, 26, 7, 3, (230, 230, 150, 170))
    hand(im, "MEDIUM", (8, 18, W - 8, 44), BOLD, blue, 4, tilt=5, squeeze=0.92)
    # A clock, its hands at half past eleven, and the time underlined twice.
    d = ImageDraw.Draw(im)
    d.ellipse([58 * SS, 66 * SS, 86 * SS, 94 * SS], outline=ink, width=int(1.3 * SS))
    for i in range(12):
        a = i / 12 * 2 * math.pi
        x, y = 72 + math.sin(a) * 11.5, 80 - math.cos(a) * 11.5
        d.ellipse([(x - .6) * SS, (y - .6) * SS, (x + .6) * SS, (y + .6) * SS], fill=ink)
    marker(im, [(72, 80), (72, 92)], ink, 1.3, 2, 0.1)
    marker(im, [(72, 80), (66.5, 72.5)], ink, 1.6, 3, 0.1)
    small(im, ["no more", "easy", "hints."], 54, ink, 31, size=10, x0=6, x1=54)
    small(im, ["home by 23:30."], 104, blue, 33, size=9, path=THIN)
    marker(im, [(18, 115), (76, 114)], blue, 0.9, 7)
    marker(im, [(20, 117.5), (74, 117)], blue, 0.9, 8)
    return down(im)


def hard():
    im = paper(W * SS, H * SS, (238, 230, 196), 13, grain=9)
    ink, red = (30, 26, 28, 255), (176, 36, 44, 255)
    tape(im, 12, 7, 20, 7, 36, (40, 40, 44, 190))
    tape(im, W - 12, H - 8, 20, 7, 30, (40, 40, 44, 190))
    hand(im, "HARD", (10, 16, W - 10, 48), BOLD, ink, 5, tilt=9, bounce=0.1)
    # An eye, wide open, with the lashes going all the way round.
    d = ImageDraw.Draw(im)
    d.ellipse([30 * SS, 58 * SS, 66 * SS, 76 * SS], fill=(250, 246, 236, 255), outline=ink, width=int(1.4 * SS))
    d.ellipse([42 * SS, 61 * SS, 54 * SS, 73 * SS], fill=ink)
    d.ellipse([45 * SS, 63 * SS, 48 * SS, 66 * SS], fill=(250, 246, 236, 255))
    for i in range(9):
        a = math.pi + i / 8 * math.pi
        marker(im, [(48 + math.cos(a) * 18, 67 + math.sin(a) * 9.5), (48 + math.cos(a) * 22, 67 + math.sin(a) * 13)], ink, 0.8, 40 + i, 0.2)
    small(im, ["don't keep", "me waiting."], 84, ink, 41, size=10.5)
    # Something written first and scribbled over.
    hand(im, "no hints", (16, 110, 80, 120), THIN, (90, 80, 70, 255), 43, tilt=3, max_size=9)
    marker(im, [(16, 115), (26, 112), (36, 117), (48, 112), (60, 117), (72, 112), (80, 115)], red, 1.1, 44, 0.4)
    return down(im)


def impossible():
    im = paper(W * SS, H * SS, (232, 214, 212), 14, grain=10)
    red, dark = (196, 18, 36, 255), (110, 6, 18, 255)
    rnd = np.random.default_rng(99)
    # Underneath everything, the same word over and over in pencil, gone over until it's grey.
    for row in range(9):
        hand(im, "stay stay stay stay", (-6 + (row % 2) * 7, 6 + row * 13, W + 4, 15 + row * 13), THIN,
             (150, 120, 120, 90), 70 + row, tilt=3, max_size=8)
    # Smudged: wet marker dragged across it with the side of a hand.
    smear = Image.new("RGBA", im.size, (0, 0, 0, 0))
    sd = ImageDraw.Draw(smear)
    for i in range(9):
        y = rnd.uniform(10, 118)
        sd.line([(rnd.uniform(-10, 20) * SS, y * SS), (rnd.uniform(70, 110) * SS, (y + rnd.uniform(-16, 16)) * SS)],
                fill=(190, 20, 40, int(rnd.uniform(50, 110))), width=int(rnd.uniform(5, 12) * SS))
    smear = smear.filter(ImageFilter.GaussianBlur(3 * SS))
    im.alpha_composite(smear)
    heart(im, W / 2, 76, 64, (200, 18, 40, 245), dark, 1.4)
    # It's run: drips off the point of the heart and off the letters.
    d = ImageDraw.Draw(im)
    for x, top, length in ((W / 2, 98, 22), (31, 80, 17), (67, 86, 27), (44, 92, 9), (20, 30, 12), (58, 30, 19), (83, 29, 9)):
        d.line([(x * SS, top * SS), (x * SS, (top + length) * SS)], fill=(180, 12, 32, 255), width=int(1.7 * SS))
        d.ellipse([(x - 1.5) * SS, (top + length - 1.4) * SS, (x + 1.5) * SS, (top + length + 1.7) * SS], fill=(180, 12, 32, 255))
    word = Image.new("RGBA", im.size, (0, 0, 0, 0))
    hand(word, "IMPOSSIBLE", (4, 12, W - 4, 33), BOLD, red, 6, tilt=10, bounce=0.16, squeeze=0.9)
    # Dragged sideways while it was wet: a ghost of the word pulled out to the right.
    ghost = word.filter(ImageFilter.BoxBlur(2 * SS))
    ga = np.array(ghost)
    ga[..., 3] = (ga[..., 3] * 0.55).astype(np.uint8)
    im.alpha_composite(Image.fromarray(ga), (3 * SS, 1 * SS))
    im.alpha_composite(word)
    blur = im.filter(ImageFilter.GaussianBlur(1.0 * SS))
    im = Image.blend(im, blur, 0.3)
    small(im, ["no one can", "save you."], 60, (252, 238, 240, 255), 51, size=10.5, path=HAND)
    # The thumbprint, where it was held down while it was still wet.
    tp = Image.new("RGBA", im.size, (0, 0, 0, 0))
    td = ImageDraw.Draw(tp)
    for r in range(2, 9):
        td.ellipse([(76 - r * 0.8) * SS, (112 - r) * SS, (76 + r * 0.8) * SS, (112 + r) * SS], outline=(150, 10, 26, 150), width=int(0.7 * SS))
    im.alpha_composite(tp.rotate(20, center=(76 * SS, 112 * SS)))
    # A corner torn off, where it came down once already.
    a = np.array(im)
    for y in range(14 * SS):
        a[H * SS - 1 - y, : int((14 * SS - y) * 0.9 + rnd.normal(0, SS * 0.6)), 3] = 0
    return down(Image.fromarray(a))


def note(lines, c, ink, seed, curl=True):
    """A sticky note: square, with the top edge darker where the glue is and the bottom lifting off the wall."""
    n = 48
    im = paper(n * SS, n * SS, c, seed, grain=5, fold=False)
    a = np.array(im).astype(np.float32)
    a[:5 * SS, :, :3] *= 0.93
    if curl:
        a[-8 * SS:, :, :3] *= np.linspace(1.0, 0.86, 8 * SS)[:, None, None]
    im = Image.fromarray(a.clip(0, 255).astype(np.uint8))
    y = 9 if len(lines) == 3 else 13 if len(lines) == 2 else 18
    for i, line in enumerate(lines):
        hand(im, line, (4, y, n - 4, y + 10), HAND, ink, seed + i, tilt=4, max_size=10)
        y += 11
    return down(im)


def ball():
    """The paper once it's crumpled: creases everywhere, on a little square that goes on each side of the ball."""
    n = 16
    rnd = np.random.default_rng(5)
    im = Image.new("RGBA", (n * SS, n * SS), (236, 232, 226, 255))
    d = ImageDraw.Draw(im)
    for _ in range(26):
        x, y = rnd.uniform(0, n * SS, 2)
        a = rnd.uniform(0, math.pi)
        l = rnd.uniform(3, 9) * SS
        shade = int(rnd.uniform(150, 215))
        d.line([(x, y), (x + math.cos(a) * l, y + math.sin(a) * l)], fill=(shade, shade - 6, shade - 10, 255), width=SS)
    for _ in range(10):
        x, y = rnd.uniform(0, n * SS, 2)
        d.ellipse([x, y, x + 3 * SS, y + 3 * SS], fill=(255, 252, 246, 255))
    return down(im)


def pin(c):
    """The head of a drawing pin, seen face on: a bead of colour with a light on it."""
    n = 8
    im = Image.new("RGBA", (n * SS, n * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.ellipse([0.5 * SS, 0.5 * SS, 7.5 * SS, 7.5 * SS], fill=tuple(int(v * 0.6) for v in c) + (255,))
    d.ellipse([1 * SS, 0.8 * SS, 6.8 * SS, 6.6 * SS], fill=c + (255,))
    d.ellipse([2.2 * SS, 1.8 * SS, 4 * SS, 3.6 * SS], fill=(255, 255, 255, 230))
    return down(im)


def bulb():
    """A fairy light: a warm dot and the glow round it, drawn bright whatever the room's like."""
    n = 16
    yy, xx = np.mgrid[0:n, 0:n]
    r = np.hypot(xx - 7.5, yy - 7.5) / 7.5
    a = np.zeros((n, n, 4), np.float32)
    a[..., 0], a[..., 1], a[..., 2] = 255, 214, 150
    a[..., 3] = np.clip(1.25 - r, 0, 1) ** 2.2 * 255
    core = r < 0.28
    a[core, 0:3] = (255, 246, 224)
    a[core, 3] = 255
    return Image.fromarray(a.astype(np.uint8), "RGBA")


# ------------------------------------------------------------------------------------------------ the sounds

RATE = 44100


def noise_burst(seconds, rnd, crackle=0.0, low=0.0):
    n = int(seconds * RATE)
    x = rnd.normal(0, 1, n)
    # A little brighter than white for the paper, darker with low > 0.
    y = np.copy(x)
    if low > 0:
        k = int(low)
        y = np.convolve(x, np.ones(k) / k, mode="same")
    if crackle > 0:
        clicks = (rnd.random(n) < crackle).astype(float) * rnd.normal(0, 4, n)
        y += np.convolve(clicks, np.exp(-np.arange(60) / 8.0), mode="same")
    return y


def envelope(n, attack, decay, rnd=None, flutter=0.0):
    t = np.arange(n) / RATE
    e = np.minimum(1, t / max(attack, 1e-4)) * np.exp(-t / decay)
    if flutter and rnd is not None:
        steps = rnd.random(n // 400 + 2)
        e *= 0.55 + 0.45 * np.repeat(steps, 400)[:n]
    return e


def tear(rnd):
    """Paper tearing off a pin: a quick start, a long ragged rip that pulls through, and the corner letting go."""
    n = int(0.62 * RATE)
    rip = noise_burst(0.62, rnd, crackle=0.02)[:n]
    t = np.arange(n) / RATE
    shape = np.clip(t / 0.03, 0, 1) * (0.6 + 0.4 * np.sin(t * 40) ** 2) * np.exp(-((t - 0.25) / 0.28) ** 2 * 0.8)
    shape *= 0.5 + 0.5 * np.repeat(rnd.random(n // 300 + 2), 300)[:n]
    y = rip * shape
    end = int(0.5 * RATE)
    y[end:end + 1500] += noise_burst(1500 / RATE, rnd, crackle=0.06)[:1500] * np.exp(-np.arange(1500) / 300) * 1.4
    return y


def crumple(rnd):
    """Squeezed into a ball: a run of crackles that come quick and then slow down."""
    n = int(0.9 * RATE)
    y = np.zeros(n)
    t = 0.0
    while t < 0.85:
        at = int(t * RATE)
        k = int(rnd.uniform(0.02, 0.07) * RATE)
        burst = noise_burst(k / RATE, rnd, crackle=0.05)[:k]
        burst = burst * envelope(len(burst), 0.002, rnd.uniform(0.01, 0.03))
        k = len(burst)
        y[at:at + k] += burst[: max(0, min(k, n - at))] * rnd.uniform(0.4, 1.0)
        t += rnd.uniform(0.015, 0.05) * (1 + t * 2.5)
    return y


def land(rnd):
    """A ball of paper hitting a wooden floor and rolling a moment."""
    n = int(0.35 * RATE)
    y = noise_burst(0.35, rnd, low=6)[:n] * envelope(n, 0.001, 0.025) * 1.5
    roll = noise_burst(0.35, rnd, crackle=0.01, low=3)[:n] * envelope(n, 0.05, 0.08) * 0.3
    return y + roll


def write_sound(name, y):
    y = y / (np.max(np.abs(y)) + 1e-9) * 0.85
    pcm = (y * 32767).astype(np.int16)
    path = ROOT + "sounds/" + name + ".ogg"
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, "s.wav")
        with wave.open(wav, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes(pcm.tobytes())
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", "4", path], check=True)
    print("wrote", path)


def sounds():
    for i in range(3):
        write_sound("poster_tear_%d" % (i + 1), tear(np.random.default_rng(10 + i)))
        write_sound("paper_crumple_%d" % (i + 1), crumple(np.random.default_rng(20 + i)))
    write_sound("paper_land", land(np.random.default_rng(30)))


def main():
    save(easy(), "easy")
    save(medium(), "medium")
    save(hard(), "hard")
    save(impossible(), "impossible")
    save(note(["find her."], (250, 236, 120), (60, 50, 40, 255), 61), "note_find")
    save(note(["survive", "her."], (240, 140, 150), (90, 10, 24, 255), 62), "note_survive")
    save(note(["together."], (160, 220, 200), (30, 60, 50, 255), 63), "note_together")
    save(note(["one of you", "is mine."], (240, 140, 150), (90, 10, 24, 255), 64), "note_accomplice")
    save(ball(), "ball")
    save(pin((214, 40, 52)), "pin_red")
    save(pin((70, 120, 210)), "pin_blue")
    save(pin((240, 200, 60)), "pin_yellow")
    save(bulb(), "bulb")
    sounds()


if __name__ == "__main__":
    main()
