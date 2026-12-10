#!/usr/bin/env python3
"""
Paints the things she drops (game/Clues.java, block/ClueBlock.java) and writes their models and the blockstate.

Each thing lies flat on the floor, seen from above: one 64 pixel texture to the block, cut out round the edges. The
hair, and the strands caught in the clip, are painted pale and tinted by the block's colour, so one strand serves
every colour of hair. The box cutter's tape says which class it came from, the ticket which way she goes home, and the
sticker on the bento cloth which club, so each of those is painted once per value. The book is a box with some depth.

Run from the project root:  python3 tools/clue_art.py
Needs Pillow and numpy.
"""
import json
import math
import os
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = "src/main/resources/assets/kokuhaku/"
TEX = ROOT + "textures/block/clue/"
MOD = ROOT + "models/block/clue/"
S = 4  # supersampling: painted at 256, shrunk to 64
N = 64
FACINGS = (("north", 0), ("east", 90), ("south", 180), ("west", 270))


def canvas():
    im = Image.new("RGBA", (N * S, N * S), (0, 0, 0, 0))
    return im, ImageDraw.Draw(im)


def finish(im, name):
    """Down to 64, with hard edges for the cutout layer."""
    small = im.resize((N, N), Image.LANCZOS)
    a = np.asarray(small).astype(np.int16).copy()
    alpha = a[:, :, 3]
    solid = alpha >= 110
    # Undo the darkening at the edges LANCZOS gives against transparent black.
    for c in range(3):
        ch = a[:, :, c].astype(np.float32)
        ch[solid] = np.minimum(255, ch[solid] * 255.0 / np.maximum(alpha[solid], 1))
        a[:, :, c] = ch.astype(np.int16)
    a[:, :, 3] = np.where(solid, 255, 0)
    out = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    os.makedirs(TEX, exist_ok=True)
    out.save(TEX + name + ".png")


def u(v):
    return v * S


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(len(a)))


def strand(d, pts, width, col, shade=0.22, seed=1):
    """A hair: a smooth curve through the control points (Chaikin's corners cut five times), lighter where it catches the light."""
    rnd = random.Random(seed)
    sm = list(pts)
    for _ in range(5):
        out = [sm[0]]
        for i in range(len(sm) - 1):
            (x0, y0), (x1, y1) = sm[i], sm[i + 1]
            out += [(0.75 * x0 + 0.25 * x1, 0.75 * y0 + 0.25 * y1), (0.25 * x0 + 0.75 * x1, 0.25 * y0 + 0.75 * y1)]
        out.append(sm[-1])
        sm = out
    phase = rnd.random() * 6
    for i in range(len(sm) - 1):
        k = 1 - shade + shade * (0.5 + 0.5 * math.sin(i / 7 + phase))
        c = tuple(int(v * k) for v in col)
        d.line([(u(sm[i][0]), u(sm[i][1])), (u(sm[i + 1][0]), u(sm[i + 1][1]))], fill=c + (255,), width=width)


# ------------------------------------------------------------------------------------------------ the things

def hair():
    im, d = canvas()
    pale = (236, 236, 236)
    strand(d, [(5, 52), (16, 38), (30, 46), (42, 30), (54, 34), (60, 18)], 5, pale, seed=3)
    strand(d, [(9, 56), (22, 47), (33, 52), (46, 40), (56, 44)], 4, pale, seed=5)
    finish(im, "hair_strands")


def clip():
    im, d = canvas()
    # A snap clip, enamelled, with a little plastic star on it.
    metal = (196, 198, 204)
    d.rounded_rectangle([u(18), u(28), u(46), u(36)], radius=u(4), fill=metal + (255,), outline=(120, 122, 130, 255), width=S * 2)
    d.line([u(21), u(32), u(43), u(32)], fill=(150, 152, 160, 255), width=S * 2)
    star = []
    cx, cy, r1, r2 = 24, 32, 6.5, 2.8
    for k in range(10):
        a = -math.pi / 2 + k * math.pi / 5
        r = r1 if k % 2 == 0 else r2
        star.append((u(cx + r * math.cos(a)), u(cy + r * math.sin(a))))
    d.polygon(star, fill=(236, 120, 160, 255), outline=(170, 70, 110, 255))
    d.ellipse([u(22.5), u(30), u(24.5), u(31.5)], fill=(255, 210, 225, 255))
    finish(im, "clip")
    im, d = canvas()
    pale = (238, 238, 238)
    strand(d, [(30, 32), (38, 36), (40, 46), (50, 50), (58, 60)], 5, pale, seed=7)
    strand(d, [(32, 33), (34, 42), (42, 50), (36, 60)], 4, pale, seed=8)
    strand(d, [(34, 31), (44, 30), (50, 40), (61, 38)], 4, pale, seed=9)
    finish(im, "clip_strands")


FONT5 = {
    "2": ["111", "001", "111", "100", "111"],
    "A": ["010", "101", "111", "101", "101"],
    "B": ["110", "101", "110", "101", "110"],
    "-": ["000", "000", "111", "000", "000"],
}


def scrawl(d, text, x, y, px, col):
    for ch in text:
        rows = FONT5[ch]
        for j, row in enumerate(rows):
            for i, b in enumerate(row):
                if b == "1":
                    d.rectangle([u(x + i * px), u(y + j * px), u(x + (i + 1) * px) - 1, u(y + (j + 1) * px) - 1], fill=col)
        x += px * 4


def cutter(form):
    im, d = canvas()
    # Lying at a slant: yellow handle, a long run of snap-off blade, and tape round the middle.
    body = Image.new("RGBA", (u(48), u(12)), (0, 0, 0, 0))
    b = ImageDraw.Draw(body)
    b.rounded_rectangle([0, u(1), u(34), u(11)], radius=u(3), fill=(236, 196, 40, 255), outline=(170, 130, 20, 255), width=S)
    for k in range(6):
        b.line([u(3 + k * 2), u(3), u(3 + k * 2), u(9)], fill=(200, 160, 30, 255), width=S)
    b.rectangle([u(29), u(4), u(32), u(8)], fill=(90, 90, 96, 255))  # the slider
    b.polygon([(u(34), u(3)), (u(46), u(3)), (u(48), u(6)), (u(34), u(9))], fill=(210, 214, 222, 255), outline=(130, 134, 142, 255))
    for k in range(3):
        b.line([u(37 + k * 3.5), u(3), u(36 + k * 3.5), u(9)], fill=(150, 154, 162, 255), width=S)
    # Masking tape, a little crooked, with the class on it in marker.
    b.polygon([(u(14), u(0)), (u(27), u(0)), (u(26), u(12)), (u(13), u(12))], fill=(226, 212, 176, 255))
    scrawl(b, "2-" + form, 15, 4, 1, (20, 20, 24, 255))
    im.alpha_composite(body, (u(32) - body.width // 2, u(32) - body.height // 2))
    finish(im, "cutter_" + form.lower())


def book_top():
    # The cover: library green, a white label with a barcode, the spine darker.
    im = Image.new("RGBA", (32 * S, 40 * S), (34, 78, 58, 255))
    d = ImageDraw.Draw(im)
    rnd = np.random.default_rng(4)
    a = np.asarray(im).astype(np.int16)
    a[:, :, :3] += rnd.normal(0, 4, (a.shape[0], a.shape[1], 1)).astype(np.int16)
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    d = ImageDraw.Draw(im)
    d.rectangle([0, 0, u(4), u(40)], fill=(22, 54, 40, 255))
    d.rectangle([u(10), u(26), u(26), u(34)], fill=(240, 238, 230, 255))
    for k in range(14):
        if k % 3 != 1:
            d.rectangle([u(11 + k), u(27), u(11 + k) + S // 2 + (S if k % 4 == 0 else 0), u(32)], fill=(20, 20, 20, 255))
    d.rectangle([u(12), u(6), u(26), u(8)], fill=(200, 180, 110, 255))
    d.rectangle([u(14), u(10), u(24), u(11)], fill=(200, 180, 110, 255))
    os.makedirs(TEX, exist_ok=True)
    im.resize((32, 40), Image.LANCZOS).save(TEX + "book_top.png")
    side = Image.new("RGBA", (40, 8), (232, 226, 210, 255))
    sd = ImageDraw.Draw(side)
    for y in range(2, 7):
        sd.line([0, y, 39, y], fill=(214, 206, 188, 255) if y % 2 else (238, 232, 218, 255))
    sd.rectangle([0, 0, 39, 1], fill=(34, 78, 58, 255))
    sd.rectangle([0, 7, 39, 7], fill=(34, 78, 58, 255))
    side.save(TEX + "book_side.png")
    # A ribbon marker hanging out of the bottom.
    im, d = canvas()
    d.line([u(36), u(50), u(38), u(56), u(36), u(60)], fill=(170, 30, 40, 255), width=S * 2, joint="curve")
    finish(im, "book_ribbon")


def ticket(district):
    im, d = canvas()
    slip = Image.new("RGBA", (u(30), u(16)), (0, 0, 0, 0))
    s = ImageDraw.Draw(slip)
    if district == "north_hill":
        # The hill bus: a pale green ticket with a punched hole.
        s.rectangle([0, 0, u(30), u(16)], fill=(214, 232, 206, 255), outline=(120, 160, 110, 255), width=S)
        s.rectangle([0, 0, u(30), u(4)], fill=(70, 150, 90, 255))
        s.ellipse([u(24), u(8), u(27), u(11)], fill=(0, 0, 0, 0))
        for k in range(3):
            s.rectangle([u(3), u(7 + k * 2.6), u(18 - k * 3), u(8 + k * 2.6)], fill=(60, 80, 60, 255))
    elif district == "riverside":
        # A long konbini receipt, curling.
        slip = Image.new("RGBA", (u(14), u(34)), (0, 0, 0, 0))
        s = ImageDraw.Draw(slip)
        s.rectangle([0, 0, u(14), u(34)], fill=(246, 246, 242, 255))
        s.rectangle([u(2), u(2), u(12), u(4)], fill=(40, 110, 170, 255))
        for k in range(9):
            w = 9 if k % 3 else 5
            s.rectangle([u(2), u(7 + k * 2.8), u(2 + w), u(7.8 + k * 2.8)], fill=(110, 110, 110, 255))
        s.rectangle([u(8), u(31), u(12), u(32)], fill=(60, 60, 60, 255))
    elif district == "station":
        # A train ticket: orange, with the black stripe on the back showing at the edge.
        s.rectangle([0, 0, u(30), u(16)], fill=(244, 186, 130, 255), outline=(190, 120, 70, 255), width=S)
        for k in range(4):
            s.rectangle([u(3), u(3 + k * 3), u(12 + (k % 2) * 8), u(4 + k * 3)], fill=(70, 40, 30, 255))
        s.rectangle([u(22), u(3), u(27), u(13)], fill=(220, 90, 60, 255))
        s.rectangle([0, u(14.5), u(30), u(16)], fill=(30, 30, 34, 255))
    else:
        # A fortune slip from the shrine, folded, with the red seal.
        slip = Image.new("RGBA", (u(12), u(30)), (0, 0, 0, 0))
        s = ImageDraw.Draw(slip)
        s.rectangle([0, 0, u(12), u(30)], fill=(244, 240, 228, 255), outline=(200, 190, 170, 255), width=S)
        s.line([0, u(15), u(12), u(15)], fill=(210, 200, 180, 255), width=S)
        s.ellipse([u(3), u(3), u(9), u(9)], fill=(200, 40, 40, 255))
        for k in range(5):
            s.rectangle([u(5), u(11 + k * 3.6), u(7), u(12.8 + k * 3.6)], fill=(40, 40, 40, 255))
    slip = slip.rotate(-17, resample=Image.BICUBIC, expand=True)
    im.alpha_composite(slip, (u(32) - slip.width // 2, u(33) - slip.height // 2))
    finish(im, "ticket_" + district)


def lens():
    im, d = canvas()
    # One lens, out of its frame: a pale disc with the light caught on it.
    d.ellipse([u(22), u(26), u(42), u(40)], fill=(196, 222, 236, 255), outline=(120, 150, 170, 255), width=S * 2)
    d.arc([u(25), u(28), u(37), u(36)], 200, 290, fill=(255, 255, 255, 255), width=S * 2)
    d.ellipse([u(36), u(30), u(38), u(32)], fill=(255, 255, 255, 255))
    # And the tiny screw beside it.
    d.ellipse([u(46), u(40), u(48), u(42)], fill=(160, 160, 168, 255))
    finish(im, "lens")


def lens_case():
    im, d = canvas()
    # A contact lens case: two screw caps, L and R.
    d.rounded_rectangle([u(18), u(26), u(46), u(38)], radius=u(5), fill=(236, 240, 244, 255), outline=(150, 160, 170, 255), width=S)
    d.ellipse([u(19), u(26.5), u(31), u(37.5)], fill=(90, 160, 220, 255), outline=(50, 110, 170, 255), width=S)
    d.ellipse([u(33), u(26.5), u(45), u(37.5)], fill=(240, 240, 244, 255), outline=(170, 170, 180, 255), width=S)
    # L on the blue cap, R on the white one.
    d.line([u(24), u(29), u(24), u(34), u(27), u(34)], fill=(255, 255, 255, 255), width=S)
    d.line([u(38), u(29), u(38), u(34)], fill=(60, 60, 70, 255), width=S)
    d.line([u(38), u(29), u(40), u(29), u(40.5), u(31), u(38), u(31.5), u(41), u(34)], fill=(60, 60, 70, 255), width=S)
    finish(im, "lens_case")


def photo():
    im, d = canvas()
    pic = Image.new("RGBA", (u(30), u(22)), (250, 250, 246, 255))
    p = ImageDraw.Draw(pic)
    p.rectangle([u(1.5), u(1.5), u(28.5), u(17.5)], fill=(120, 150, 180, 255))
    p.rectangle([u(1.5), u(12), u(28.5), u(17.5)], fill=(150, 120, 100, 255))
    rnd = random.Random(11)
    # Four of them in a row, and you in the middle with a ring round you.
    for k, x in enumerate((5, 11, 17, 23)):
        you = k == 1
        p.rectangle([u(x - 2), u(9), u(x + 2), u(17)], fill=(40, 46, 70, 255) if you else (60, 60, 80, 255))
        p.ellipse([u(x - 2), u(5), u(x + 2), u(9)], fill=(236, 200, 170, 255))
        if you:
            p.ellipse([u(x - 4), u(3), u(x + 4), u(11)], outline=(200, 20, 30, 255), width=S)
        else:
            # Gouged out with a compass point.
            for _ in range(7):
                a, b = rnd.uniform(-2.5, 2.5), rnd.uniform(-2.5, 2.5)
                p.line([u(x + a), u(4.5), u(x - a), u(9.5 + b * 0.2)], fill=(250, 250, 250, 255), width=S)
    pic = pic.rotate(11, resample=Image.BICUBIC, expand=True)
    im.alpha_composite(pic, (u(32) - pic.width // 2, u(32) - pic.height // 2))
    finish(im, "photo")


CLUBS = ["art", "cooking", "drama", "kendo", "literature", "music", "photography", "tennis"]


def sticker(d, club, cx, cy):
    r = 6
    ring = {"art": (230, 90, 70), "cooking": (240, 170, 60), "drama": (150, 70, 160), "kendo": (40, 60, 110),
            "literature": (90, 120, 70), "music": (60, 110, 200), "photography": (60, 60, 60), "tennis": (190, 210, 50)}[club]
    d.ellipse([u(cx - r), u(cy - r), u(cx + r), u(cy + r)], fill=(250, 250, 246, 255), outline=ring + (255,), width=S * 2)
    k = (30, 30, 34, 255)
    if club == "art":
        d.ellipse([u(cx - 3.5), u(cy - 2.5), u(cx + 3.5), u(cy + 3)], fill=(220, 190, 140, 255))
        for i, c in enumerate([(220, 40, 40), (40, 90, 200), (240, 200, 40)]):
            d.ellipse([u(cx - 2.5 + i * 1.8), u(cy - 1.5), u(cx - 1.2 + i * 1.8), u(cy - 0.2)], fill=c + (255,))
    elif club == "cooking":
        d.ellipse([u(cx - 2), u(cy - 3.5), u(cx + 2), u(cy + 1)], outline=k, width=S)
        d.line([u(cx), u(cy + 1), u(cx), u(cy + 4)], fill=k, width=S)
    elif club == "drama":
        d.ellipse([u(cx - 3), u(cy - 3), u(cx + 3), u(cy + 3)], fill=(240, 236, 220, 255), outline=k, width=S)
        d.arc([u(cx - 1.8), u(cy - 0.5), u(cx + 1.8), u(cy + 2)], 20, 160, fill=k, width=S)
    elif club == "kendo":
        d.line([u(cx - 3.5), u(cy - 3.5), u(cx + 3.5), u(cy + 3.5)], fill=(150, 110, 60, 255), width=S)
        d.line([u(cx + 3.5), u(cy - 3.5), u(cx - 3.5), u(cy + 3.5)], fill=(150, 110, 60, 255), width=S)
    elif club == "literature":
        d.polygon([(u(cx - 3.5), u(cy - 2)), (u(cx), u(cy - 1)), (u(cx + 3.5), u(cy - 2)), (u(cx + 3.5), u(cy + 2.5)), (u(cx), u(cy + 3.5)), (u(cx - 3.5), u(cy + 2.5))], fill=(240, 236, 220, 255), outline=k)
        d.line([u(cx), u(cy - 1), u(cx), u(cy + 3.5)], fill=k, width=S // 2)
    elif club == "music":
        d.ellipse([u(cx - 2.5), u(cy + 0.5), u(cx), u(cy + 2.8)], fill=k)
        d.line([u(cx - 0.3), u(cy + 1.5), u(cx - 0.3), u(cy - 3.5), u(cx + 2.5), u(cy - 2)], fill=k, width=S)
    elif club == "photography":
        d.rectangle([u(cx - 3.5), u(cy - 2), u(cx + 3.5), u(cy + 3)], fill=k)
        d.ellipse([u(cx - 1.5), u(cy - 1), u(cx + 1.5), u(cy + 2)], fill=(160, 190, 220, 255))
    else:
        d.ellipse([u(cx - 3), u(cy - 3), u(cx + 3), u(cy + 3)], fill=(210, 230, 60, 255))
        d.arc([u(cx - 5), u(cy - 3), u(cx + 1), u(cy + 3)], 300, 60, fill=(250, 250, 250, 255), width=S)


def wrapper(club):
    im, d = canvas()
    cloth = Image.new("RGBA", (u(30), u(26)), (0, 0, 0, 0))
    c = ImageDraw.Draw(cloth)
    # A folded furoshiki, navy with a white check.
    c.polygon([(u(2), u(4)), (u(28), u(1)), (u(29), u(23)), (u(3), u(25))], fill=(44, 60, 110, 255))
    for k in range(0, 30, 5):
        c.line([u(k), 0, u(k + 3), u(26)], fill=(64, 82, 136, 255), width=S)
        c.line([0, u(k), u(30), u(k - 2)], fill=(64, 82, 136, 255), width=S)
    c.polygon([(u(2), u(4)), (u(15), u(12)), (u(28), u(1))], fill=(56, 74, 126, 255), outline=(30, 40, 80, 255))
    mask = Image.new("L", cloth.size, 0)
    ImageDraw.Draw(mask).polygon([(u(2), u(4)), (u(28), u(1)), (u(29), u(23)), (u(3), u(25))], fill=255)
    cloth.putalpha(mask)
    c = ImageDraw.Draw(cloth)
    sticker(c, club, 18, 16)
    cloth = cloth.rotate(-8, resample=Image.BICUBIC, expand=True)
    im.alpha_composite(cloth, (u(32) - cloth.width // 2, u(32) - cloth.height // 2))
    finish(im, "wrapper_" + club)


# ------------------------------------------------------------------------------------------------ models

def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(data, f, separators=(",", ":"))


def flat(name, layers, outline=None):
    """layers: (texture, tinted). Each a quad just off the floor, the later ones a hair higher."""
    els = []
    for i, (tex, tint) in enumerate(layers):
        y = 0.12 + i * 0.06
        face = {"texture": "#t%d" % i, "uv": [0, 0, 16, 16]}
        if tint:
            face["tintindex"] = 0
        els.append({"from": [0, y, 0], "to": [16, y, 16], "shade": False, "faces": {"up": face}})
    textures = {"particle": "kokuhaku:block/clue/" + layers[0][0]}
    for i, (tex, _) in enumerate(layers):
        textures["t%d" % i] = "kokuhaku:block/clue/" + tex
    write_json(MOD + name + ".json", {"ambientocclusion": False, "textures": textures, "elements": els})


def book_model():
    els = [{"from": [5, 0, 3], "to": [13, 2, 13], "faces": {
        "up": {"texture": "#top", "uv": [0, 0, 16, 16]},
        "north": {"texture": "#side", "uv": [0, 0, 16, 8]}, "south": {"texture": "#side", "uv": [0, 0, 16, 8]},
        "east": {"texture": "#side", "uv": [0, 0, 16, 8]}, "west": {"texture": "#spine", "uv": [0, 0, 16, 8]},
        "down": {"texture": "#spine", "uv": [0, 0, 16, 16]}}},
           {"from": [0, 0.12, 0], "to": [16, 0.12, 16], "shade": False, "faces": {"up": {"texture": "#ribbon", "uv": [0, 0, 16, 16]}}}]
    write_json(MOD + "book.json", {"ambientocclusion": False, "textures": {
        "particle": "kokuhaku:block/clue/book_top", "top": "kokuhaku:block/clue/book_top", "side": "kokuhaku:block/clue/book_side",
        "spine": "kokuhaku:block/clue/book_top", "ribbon": "kokuhaku:block/clue/book_ribbon"}, "elements": els})


def blockstate(models):
    """models: (thing, colour or None, model). Every facing of each, turned on the spot."""
    parts = []
    for thing, colour, model in models:
        for facing, rot in FACINGS:
            when = {"thing": thing, "facing": facing}
            if colour is not None:
                when["colour"] = str(colour)
            apply = {"model": "kokuhaku:block/clue/" + model}
            if rot:
                apply["y"] = rot
            parts.append({"when": when, "apply": apply})
    write_json(ROOT + "blockstates/clue.json", {"multipart": parts})


def main():
    hair()
    clip()
    for form in ("A", "B"):
        cutter(form)
    book_top()
    districts = ["north_hill", "riverside", "station", "shrine"]
    for dist in districts:
        ticket(dist)
    lens()
    lens_case()
    photo()
    for club in CLUBS:
        wrapper(club)

    models = []
    flat("hair", [("hair_strands", True)])
    models.append(("hair", None, "hair"))
    flat("clip", [("clip_strands", True), ("clip", False)])
    models.append(("clip", None, "clip"))
    for i, form in enumerate(("a", "b")):
        flat("cutter_" + form, [("cutter_" + form, False)])
        models.append(("cutter", i, "cutter_" + form))
    book_model()
    models.append(("book", None, "book"))
    for i, dist in enumerate(districts):
        flat("ticket_" + dist, [("ticket_" + dist, False)])
        models.append(("ticket", i, "ticket_" + dist))
    flat("lens", [("lens", False)])
    models.append(("lens", None, "lens"))
    flat("lens_case", [("lens_case", False)])
    models.append(("lens_case", None, "lens_case"))
    flat("photo", [("photo", False)])
    models.append(("photo", None, "photo"))
    for i, club in enumerate(CLUBS):
        flat("wrapper_" + club, [("wrapper_" + club, False)])
        models.append(("wrapper", i, "wrapper_" + club))
    blockstate(models)


if __name__ == "__main__":
    main()
