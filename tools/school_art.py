#!/usr/bin/env python3
"""
Paints Chinetsu High's fittings and writes their models and blockstates (SchoolBlocks.java): the green board in six
columns and three rows, the classroom clock and speaker, the room plates over the doors, cork noticeboards, the red
hydrant box and the extinguisher, the bronze letters of the school's name, the plate on the gatepost, downpipes, the
sliding gate, the flags and the roof's fibreglass water tank.

Built the way tools/machine_art.py builds the street machines (its helpers do the painting and the packing), except
that the clock and the letters keep their see-through parts.

Run from the project root:  python3 tools/school_art.py
"""
import math
import os
import random
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import machine_art as m  # noqa: E402
from machine_art import (F, Model, bevel, ellipse, fit_text, plain, rect, rgb, rrect, shade_edges, surface,  # noqa: E402
                         text, write_json)

ROOT = m.ROOT
DIR = "school/"
FACINGS = (("north", 0), ("east", 90), ("south", 180), ("west", 270))

ALU = (188, 192, 196)
CHALK = (236, 232, 220)


# ------------------------------------------------------------------------------------------------ helpers

def keep_alpha_atlas(sprites, name):
    """machine_art's packing, but the faces keep their see-through parts (for the cutout layer)."""
    items = sorted(sprites.items(), key=lambda kv: (-kv[1].height, -kv[1].width))
    pad = m.PAD
    size = 16
    while True:
        rects, x, y, shelf, ok = {}, 0, 0, 0, True
        for key, img in items:
            w, h = img.width + 2 * pad, img.height + 2 * pad
            if w > size:
                ok = False
                break
            if x + w > size:
                x, y, shelf = 0, y + shelf, 0
            if y + h > size:
                ok = False
                break
            rects[key] = (x + pad, y + pad, img.width, img.height)
            x += w
            shelf = max(shelf, h)
        if ok:
            break
        size *= 2
    atlas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    for key, img in items:
        x, y, w, h = rects[key]
        img = img.convert("RGBA")
        a = np.asarray(img).copy()
        a[..., 3] = np.where(a[..., 3] > 110, 255, 0)
        atlas.paste(Image.fromarray(a, "RGBA"), (x, y))
    atlas.save(ROOT + "textures/block/" + name + ".png")
    return size, rects


def build(model, cutout=False):
    if cutout:
        saved = m.pack_atlas
        m.pack_atlas = keep_alpha_atlas
        try:
            model.build()
        finally:
            m.pack_atlas = saved
    else:
        model.build()


def font(size):
    return ImageFont.truetype(m.FONT, int(size))


def vtext(im, x, y0, y1, s, c, stroke=0):
    """Vertical lettering, top to bottom, centred on x, as big as fits between y0 and y1."""
    n = len(s)
    step = (y1 - y0) / n
    for i, ch in enumerate(s):
        text(im, (x, y0 + step * (i + 0.5)), ch, step * 0.92, c, stroke=stroke, stroke_c=c)


def chalk(im, xy, s, size, c=CHALK, anchor="la", alpha=230, seed=0):
    """Chalk: lettering a little broken up, a little soft."""
    layer = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ss = 4
    big = Image.new("RGBA", (im.width * ss, im.height * ss), (0, 0, 0, 0))
    ImageDraw.Draw(big).text((xy[0] * ss, xy[1] * ss), s, font=font(size * ss), fill=rgb(c, alpha), anchor=anchor)
    layer = big.resize(im.size, Image.LANCZOS)
    a = np.asarray(layer).astype(np.float32)
    rnd = np.random.default_rng(seed)
    a[..., 3] *= np.clip(rnd.normal(0.9, 0.25, a.shape[:2]), 0, 1)
    im.alpha_composite(Image.fromarray(a.astype(np.uint8), "RGBA"))


def chalk_line(im, pts, c=CHALK, width=1, alpha=200):
    layer = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).line(pts, fill=rgb(c, alpha), width=width)
    im.alpha_composite(layer)


def smear(im, box, alpha=40, seed=1):
    """Where something's been rubbed out: a pale cloud with the eraser's strokes in it."""
    rnd = random.Random(seed)
    layer = Image.new("RGBA", im.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    x0, y0, x1, y1 = box
    for _ in range(int((x1 - x0) * (y1 - y0) / 30) + 4):
        x = rnd.uniform(x0, x1)
        y = rnd.uniform(y0, y1)
        d.rectangle([x, y, x + rnd.uniform(8, 22), y + rnd.uniform(3, 6)], fill=rgb(CHALK, rnd.randint(alpha // 3, alpha)))
    im.alpha_composite(layer.filter(ImageFilter.GaussianBlur(1.6)))


def all_faces(paint, key, density=4, skip=()):
    return {d: F(paint, key, False, density) for d in m.DIRS if d not in skip}


def facing_variants(model_for, extra=lambda: [("", None)]):
    """facing x every extra key: model_for(extra) gives the model name."""
    v = {}
    for d, rot in FACINGS:
        for suffix, arg in extra():
            entry = {"model": "kokuhaku:block/" + DIR + model_for(arg)}
            if rot:
                entry["y"] = rot
            v["facing=" + d + suffix] = entry
    return v


def numbered_states(block, model_for):
    """A Numbered block: variants 0..15, each to a model."""
    write_json(ROOT + "blockstates/" + block + ".json", {"variants": facing_variants(model_for, lambda: [(",variant=%d" % i, i) for i in range(16)])})


# ------------------------------------------------------------------------------------------------ the board

BOARD_ROWS = (52, 64, 52)  # pixel heights of the top, middle and bottom rows' faces, at 4 to the unit


def board_picture():
    w, h = 64 * 6, sum(BOARD_ROWS)
    rnd = np.random.default_rng(7)
    a = np.zeros((h, w, 3), np.float32)
    a[:] = (46, 74, 58)
    # the slate's own mottling, and years of chalk ground into it
    a += rnd.normal(0, 3.2, (h, w, 1))
    blob = Image.fromarray(np.clip(rnd.normal(128, 40, (h // 8, w // 8)), 0, 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)
    a += (np.asarray(blob).astype(np.float32)[..., None] - 128) * 0.05
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
    smear(im, (10, 20, 150, 90), 26, 3)
    smear(im, (160, 40, 300, 140), 18, 4)
    smear(im, (60, 110, 200, 160), 30, 5)
    # the date and the day's monitors, down the right-hand edge, the way every board has them
    for i, ch in enumerate("６月１２日"):
        chalk(im, (w - 14, 14 + i * 13), ch, 11, anchor="mm", seed=10 + i)
    chalk(im, (w - 14, 84), "（水）", 8, anchor="mm", seed=20)
    for i, ch in enumerate("日直"):
        chalk(im, (w - 34, 14 + i * 13), ch, 11, anchor="mm", seed=30 + i)
    for i, ch in enumerate("佐藤"):
        chalk(im, (w - 34, 46 + i * 12), ch, 10, anchor="mm", seed=40 + i, c=(240, 214, 120))
    chalk_line(im, [(w - 46, 8), (w - 46, h - 18)], alpha=110)
    # what's left of the last lesson, top left: a heading and some lines of notes
    chalk(im, (10, 8), "期末テスト範囲", 10, seed=50)
    chalk_line(im, [(10, 22), (86, 22)], alpha=150)
    for i, s in enumerate(("・教科書 p.48〜p.73", "・プリント ③④", "・ノート提出")):
        chalk(im, (14, 28 + i * 12), s, 8, seed=60 + i, alpha=200)
    # someone's umbrella, two names under it, nearly rubbed out (but not quite)
    ux, uy = 64 * 4 + 20, 118
    chalk_line(im, [(ux - 18, uy), (ux, uy - 14), (ux + 18, uy)], c=(236, 168, 180), alpha=120)
    chalk_line(im, [(ux, uy - 14), (ux, uy + 26)], c=(236, 168, 180), alpha=120)
    chalk_line(im, [(ux, uy - 18), (ux - 2, uy - 15), (ux + 2, uy - 15), (ux, uy - 18)], c=(236, 168, 180), alpha=120)
    for i, ch in enumerate("ゆい"):
        chalk(im, (ux - 7, uy + 6 + i * 9), ch, 8, anchor="mm", c=(236, 168, 180), alpha=110, seed=70 + i)
    smear(im, (ux + 2, uy + 2, ux + 14, uy + 26), 70, 9)
    # chalk dust settled along the bottom, over the tray
    dust = Image.new("RGBA", im.size, (0, 0, 0, 0))
    da = np.zeros((h, w, 4), np.uint8)
    for y in range(h - 14, h):
        t = (y - (h - 14)) / 14
        da[y, :, :3] = CHALK
        da[y, :, 3] = np.clip(rnd.normal(60 * t, 18, w), 0, 255).astype(np.uint8)
    dust = Image.fromarray(da, "RGBA")
    im.alpha_composite(dust)
    return im


def blackboard():
    pic = board_picture()
    alu = plain(ALU, 3, 0.1, 301, bev=True, edges=0.9, streak=0.4)
    alu_d = plain(m.mul(ALU, 0.7), 3, 0.05, 302, bev=False)
    tray_top = plain((170, 172, 170), 4, 0.0, 303, bev=False)
    row_tops = [0, BOARD_ROWS[0], BOARD_ROWS[0] + BOARD_ROWS[1]]  # top row first in the picture
    names = {}
    for col in range(6):
        for row in range(3):
            name = DIR + "blackboard_%d_%d" % (col, row)
            names[(col, row)] = name
            md = Model(name)
            pr = 2 - row  # picture row: 0 is the top
            y0 = row_tops[pr]
            crop = pic.crop((col * 64, y0, col * 64 + 64, y0 + BOARD_ROWS[pr]))

            def face(w, h, crop=crop):
                return crop.resize((w, h), Image.LANCZOS)
            lo, hi = {0: (3, 16), 1: (0, 16), 2: (0, 13)}[row]
            md.box([0, lo, 14.6], [16, hi, 16], {"north": F(face, "slate_%d_%d" % (col, row))})
            if row == 0:
                md.box([0, 2, 14.2], [16, 3, 16], {"north": F(alu, "fr_b"), "up": F(alu, "fr_bu"), "down": F(alu_d, "fr_bd")})
                md.box([0, 1, 11.4], [16, 2, 16], {"north": F(alu, "tray"), "up": F(tray_top, "tray_u"), "down": F(alu_d, "tray_d")})
                md.box([0, 2, 11.4], [16, 2.7, 12.2], {"north": F(alu, "lip"), "up": F(alu, "lip_u"), "south": F(alu_d, "lip_s")})
                # what's left in the tray: chalk in white, yellow and red, and an eraser
                if col == 1:
                    for i, (cx, c) in enumerate(((3, (240, 238, 230)), (6.5, (240, 220, 110)), (9, (230, 110, 100)))):
                        p = plain(c, 3, 0.0, 310 + i, bev=False, edges=0)
                        md.box([cx, 2, 12.8], [cx + 2.6, 2.6, 13.4], all_faces(p, "chalk%d" % i, 8, ("down",)))
                if col == 4:
                    felt = plain((60, 60, 70), 6, 0.0, 320, bev=False, edges=0.85)
                    body = plain((40, 80, 150), 3, 0.1, 321, bev=False, edges=0.85)
                    md.box([5, 2, 12.4], [10, 2.6, 14.2], all_faces(felt, "felt", 8, ("down",)))
                    md.box([5.2, 2.6, 12.5], [9.8, 3.4, 14.1], all_faces(body, "eraser", 8, ("down",)))
            if row == 2:
                md.box([0, 13, 14.2], [16, 14, 16], {"north": F(alu, "fr_t"), "up": F(alu, "fr_tu"), "down": F(alu_d, "fr_td")})
            # the frame up the outer ends: column 0 is the viewer's left, which is east on a north-facing face
            sides = []
            if col == 0:
                sides.append((15, 16))
            if col == 5:
                sides.append((0, 1))
            for x0, x1 in sides:
                lo2, hi2 = {0: (2, 16), 1: (0, 16), 2: (0, 14)}[row]
                md.box([x0, lo2, 14.2], [x1, hi2, 16], {"north": F(alu, "fr_s"), "east": F(alu, "fr_se"), "west": F(alu, "fr_se")})
            m.Model.build(md)
    v = {}
    for d, rot in FACINGS:
        for col in range(16):
            for row in range(3):
                e = {"model": "kokuhaku:block/" + names[(min(col, 5), row)]}
                if rot:
                    e["y"] = rot
                v["facing=%s,row=%d,variant=%d" % (d, row, col)] = e
    write_json(ROOT + "blockstates/blackboard.json", {"variants": v})


# ------------------------------------------------------------------------------------------------ clock and speaker

def clock():
    md = Model(DIR + "clock")

    def face(w, h):
        ss = 4
        im = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        W = w * ss
        d.ellipse([0, 0, W - 1, W - 1], fill=rgb((170, 174, 178)))
        d.ellipse([W * 0.06, W * 0.06, W * 0.94, W * 0.94], fill=rgb((246, 244, 236)))
        cx = cy = W / 2
        for i in range(60):
            a = math.radians(i * 6)
            r1, r2 = W * 0.41, W * (0.36 if i % 5 == 0 else 0.39)
            d.line([cx + math.sin(a) * r1, cy - math.cos(a) * r1, cx + math.sin(a) * r2, cy - math.cos(a) * r2],
                   fill=rgb((30, 30, 30)), width=int(ss * (1.4 if i % 5 == 0 else 0.6)))
        f = font(W * 0.1)
        for i in range(1, 13):
            a = math.radians(i * 30)
            d.text((cx + math.sin(a) * W * 0.29, cy - math.cos(a) * W * 0.29), str(i), font=f, fill=rgb((30, 30, 30)), anchor="mm")
        # twenty past eight, give or take, the way it's always shown
        for ang, ln, wd in ((248, 0.22, 2.4), (120, 0.33, 1.6)):
            a = math.radians(ang)
            d.line([cx, cy, cx + math.sin(a) * W * ln, cy - math.cos(a) * W * ln], fill=rgb((20, 20, 20)), width=int(ss * wd))
        a = math.radians(200)
        d.line([cx - math.sin(a) * W * 0.06, cy + math.cos(a) * W * 0.06, cx + math.sin(a) * W * 0.36, cy - math.cos(a) * W * 0.36], fill=rgb((200, 30, 30)), width=int(ss * 0.7))
        d.ellipse([cx - ss * 1.5, cy - ss * 1.5, cx + ss * 1.5, cy + ss * 1.5], fill=rgb((20, 20, 20)))
        d.text((cx, cy + W * 0.15), "SEIKO", font=font(W * 0.05), fill=rgb((90, 90, 90)), anchor="mm")
        return im.resize((w, h), Image.LANCZOS)

    def back(w, h):
        ss = 4
        im = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
        ImageDraw.Draw(im).ellipse([0, 0, w * ss - 1, h * ss - 1], fill=rgb((150, 152, 156)))
        return im.resize((w, h), Image.LANCZOS)
    md.box([3, 3, 14.6], [13, 13, 16], {"north": F(face, "face", False, 12), "south": F(back, "back", False, 4)})
    build(md, cutout=True)
    write_json(ROOT + "blockstates/school_clock.json", {"variants": facing_variants(lambda a: "clock")})


def speaker():
    md = Model(DIR + "speaker")
    beige = (222, 214, 196)

    def front(w, h):
        im = surface(w, h, beige, 3, 0.12, 401)
        for y in range(6, h - 8, 3):
            rect(im, (5, y, w - 5, y + 1), m.mul(beige, 0.55))
        text(im, (w / 2, h - 4), "TOA", 4, (120, 116, 108))
        return shade_edges(bevel(im, 20, -26, 1), 0.86, 3)
    side = plain(beige, 3, 0.12, 402, edges=0.88)
    md.box([3, 5, 11], [13, 13, 16], {"north": F(front, "front", False, 6), "east": F(side, "side"), "west": F(side, "side"),
                                      "up": F(side, "top"), "down": F(side, "under")})
    md.build()
    write_json(ROOT + "blockstates/school_speaker.json", {"variants": facing_variants(lambda a: "speaker")})


# ------------------------------------------------------------------------------------------------ room plates

ROOMS = [("国語", "01"), ("数学", "02"), ("英語", "03"), ("社会", "04"), ("理科室", "05"), ("美術室", "06"),
         ("音楽室", "07"), ("家庭科室", "08"), ("２年Ａ組", "09"), ("２年Ｂ組", "10"), ("多目的室", "11"), ("多目的室", "12"),
         ("図書室", ""), ("職員室", ""), ("保健室", ""), ("生徒会室", "")]


def room_plates():
    frame = plain((90, 92, 96), 3, 0.08, 501, bev=False, edges=0.9)
    for i, (name, num) in enumerate(ROOMS):
        md = Model(DIR + "room_plate_%d" % i)

        def face(w, h, name=name, num=num):
            im = surface(w, h, (250, 250, 246), 2, 0.05, 510 + i)
            rect(im, (0, 0, w, 2), (90, 92, 96))
            rect(im, (0, h - 2, w, h), (90, 92, 96))
            rect(im, (0, 0, 2, h), (90, 92, 96))
            rect(im, (w - 2, 0, w, h), (90, 92, 96))
            if num:
                text(im, (8, 8), num, 7, (120, 120, 120), anchor="lm")
            fit_text(im, (10, 6, w - 10, h - 6), name, (24, 24, 28))
            return im
        md.box([7.3, 5, 2], [8.7, 11, 15.5], {"east": F(face, "face", False, 8), "west": F(face, "face", False, 8),
                                             "north": F(frame, "edge"), "up": F(frame, "edge_u"), "down": F(frame, "edge_d")})
        md.box([7.5, 11, 3], [8.5, 12, 16], all_faces(frame, "bracket", 4, ("down",)))
        md.box([7.5, 4, 14.5], [8.5, 5, 16], all_faces(frame, "foot", 4))
        md.build()
    numbered_states("class_plate", lambda v: "room_plate_%d" % v)


# ------------------------------------------------------------------------------------------------ noticeboards

def notice_sheet(im, box, kind, seed):
    rnd = random.Random(seed)
    x0, y0, x1, y1 = box
    paper = {"pink": (246, 214, 222), "yellow": (250, 240, 186), "blue": (210, 228, 246), "white": (250, 250, 246), "green": (214, 238, 210)}
    title, colour = kind
    rect(im, (x0 + 1, y0 + 1, x1 + 1, y1 + 1), (80, 56, 30))  # shadow on the cork
    rect(im, (x0, y0, x1, y1), paper[colour])
    fit_text(im, (x0 + 2, y0 + 1, x1 - 2, y0 + 7), title, (40, 40, 60))
    yy = y0 + 9
    while yy < y1 - 2:
        rect(im, (x0 + 2, yy, x0 + 2 + rnd.randint(int((x1 - x0) * 0.4), x1 - x0 - 4), yy + 1), (150, 150, 160))
        yy += 3
    ellipse(im, ((x0 + x1) // 2 - 1, y0 - 1, (x0 + x1) // 2 + 2, y0 + 2), rnd.choice([(220, 40, 40), (40, 90, 220), (240, 200, 40)]))


SHEETS = [
    [("保健だより", "pink", (4, 5, 28, 38)), ("図書室だより", "yellow", (32, 8, 60, 34)), ("時間割", "white", (8, 40, 34, 54))],
    [("部活動のお知らせ", "blue", (3, 6, 34, 30)), ("落とし物", "white", (38, 10, 60, 30)), ("文化祭", "green", (12, 33, 50, 54))],
    [("探しています", "white", (6, 5, 34, 46)), ("進路だより", "blue", (37, 6, 61, 28)), ("給食こんだて", "yellow", (37, 31, 61, 54))],
    [("交通安全", "green", (4, 4, 30, 26)), ("美化委員会", "pink", (33, 5, 60, 25)), ("避難経路図", "white", (6, 29, 58, 54))],
]


def missing_poster(im, box):
    """The one about the girl: a photo box with a face that isn't there, and a date."""
    x0, y0, x1, y1 = box
    rect(im, (x0 + 4, y0 + 9, x1 - 4, y0 + 27), (60, 60, 66))
    ellipse(im, ((x0 + x1) // 2 - 4, y0 + 12, (x0 + x1) // 2 + 4, y0 + 22), (90, 90, 96))
    rect(im, (x0 + 4, y0 + 30, x1 - 4, y0 + 31), (150, 40, 40))


def notices():
    alu = plain(ALU, 3, 0.1, 601, bev=False, edges=0.9)
    for v, sheets in enumerate(SHEETS):
        md = Model(DIR + "notices_%d" % v)

        def face(w, h, sheets=sheets, v=v):
            rnd = np.random.default_rng(600 + v)
            a = np.zeros((h, w, 3), np.float32)
            a[:] = (176, 128, 78)
            a += rnd.normal(0, 9, (h, w, 1))
            im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
            for k, (title, colour, box) in enumerate(sheets):
                notice_sheet(im, box, (title, colour), 610 + v * 7 + k)
                if title == "探しています":
                    missing_poster(im, box)
            rect(im, (0, 0, w, 2), ALU)
            rect(im, (0, h - 2, w, h), ALU)
            rect(im, (0, 0, 2, h), ALU)
            rect(im, (w - 2, 0, w, h), ALU)
            return im
        md.box([0, 1, 15], [16, 15, 16], {"north": F(face, "cork"), "up": F(alu, "top"), "down": F(alu, "under"),
                                          "east": F(alu, "side"), "west": F(alu, "side")})
        md.build()
    numbered_states("school_notices", lambda v: "notices_%d" % (v % 4))


# ------------------------------------------------------------------------------------------------ fire safety

RED = (196, 28, 30)


def hydrant():
    md = Model(DIR + "hydrant_box")

    def front(w, h):
        im = surface(w, h, RED, 3, 0.14, 701)
        fit_text(im, (6, 4, w - 6, 18), "消火栓", (255, 255, 255))
        rect(im, (5, 21, w - 5, 22), m.mul(RED, 0.6))
        # the door's handle, and the alarm button in its round window
        rect(im, (w - 10, 30, w - 7, 44), (210, 210, 210))
        ellipse(im, (8, 26, 22, 40), (240, 240, 240))
        ellipse(im, (11, 29, 19, 37), (210, 30, 30))
        fit_text(im, (6, 41, 26, 46), "非常ベル", (255, 255, 255))
        fit_text(im, (6, h - 9, w - 6, h - 3), "ホース格納箱", (255, 230, 230))
        return shade_edges(bevel(im, 30, -40, 1), 0.86, 3)
    side = plain(RED, 3, 0.14, 702, edges=0.85)

    def lamp(w, h):
        im = surface(w, h, (255, 70, 60), 3, 0.2, 703)
        return m.glow(im, 0.4, 2)
    md.box([1, 0, 12.6], [15, 13, 16], {"north": F(front, "front", False, 4), "east": F(side, "side"), "west": F(side, "side"),
                                        "up": F(side, "top"), "down": F(side, "under")})
    md.box([5.5, 13.5, 13.4], [10.5, 16, 16], all_faces(lamp, "lamp", 8, ("south",)))
    md.box([5, 13, 13], [11, 13.5, 16], all_faces(plain((60, 60, 60), 2), "lampbase", 8, ("south",)))
    md.build()
    write_json(ROOT + "blockstates/hydrant_box.json", {"variants": facing_variants(lambda a: "hydrant_box")})


def extinguisher():
    md = Model(DIR + "fire_extinguisher")

    def body(w, h):
        im = surface(w, h, RED, 3, 0.1, 711)
        m.hgrad(im, (0, 0, w, h), RED, k_edge=0.6, hi=0.35)
        rect(im, (3, 14, w - 3, 30), (250, 248, 240))
        fit_text(im, (4, 15, w - 4, 22), "消火器", (200, 20, 20))
        fit_text(im, (4, 23, w - 4, 29), "ABC粉末", (40, 40, 40))
        return im
    red = plain(RED, 3, 0.1, 712, edges=0.85)
    black = plain((30, 30, 30), 3, 0.1, 713)
    silver = plain((190, 192, 196), 3, 0.1, 714)
    md.box([5.5, 0, 10], [10.5, 10, 15], {"north": F(body, "body", False, 6), "south": F(body, "body", False, 6), "east": F(red, "side"),
                                          "west": F(red, "side"), "up": F(red, "top")})
    md.box([6.5, 10, 11], [9.5, 11.5, 14], all_faces(silver, "neck", 8, ("down",)))
    md.box([6, 11.5, 11.8], [10, 12.2, 13.2], all_faces(black, "lever", 8))
    md.box([5, 2.5, 10.3], [5.6, 10.5, 10.9], all_faces(black, "hose", 8))
    md.box([4.8, 1.5, 10.1], [5.8, 3, 11.1], all_faces(black, "nozzle", 8))
    md.build()
    write_json(ROOT + "blockstates/fire_extinguisher.json", {"variants": facing_variants(lambda a: "fire_extinguisher")})


# ------------------------------------------------------------------------------------------------ the name

NAME = "地熱高等学校"
BRONZE = (150, 112, 60)


def letter(ch, w, h, ss=4):
    W, H = w * ss, h * ss
    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).text((W / 2, H / 2), ch, font=font(H * 0.86), fill=255, anchor="mm")
    mask = mask.resize((w, h), Image.LANCZOS)
    ma = np.asarray(mask).astype(np.float32) / 255
    # lit from the top left: the edges facing up and left brighter, the others darker
    up = np.roll(ma, 1, axis=0)
    left = np.roll(ma, 1, axis=1)
    rim = np.clip((ma - up) + (ma - left) * 0.6, -1, 1)
    yy = np.linspace(1.18, 0.82, h)[:, None]
    shade = np.clip(yy + rim * 0.5, 0.4, 1.6)
    a = np.zeros((h, w, 4), np.float32)
    rnd = np.random.default_rng(ord(ch))
    for i in range(3):
        a[..., i] = BRONZE[i] * shade + rnd.normal(0, 4, (h, w))
    # verdigris in the hollows
    a[..., 1] += (1 - shade) * 30
    a[..., 3] = ma * 255
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def name_letters():
    for i, ch in enumerate(NAME):
        md = Model(DIR + "name_%d" % i)
        md.box([1, 1, 15.5], [15, 15, 16], {"north": F(lambda w, h, ch=ch: letter(ch, w, h), "letter", False, 8)})
        build(md, cutout=True)
    numbered_states("school_name", lambda v: "name_%d" % min(v, len(NAME) - 1))


def gate_plate():
    """Weathered cypress, the name brushed down it in black."""
    pic_w, pic_h = 12 * 8, 30 * 8

    def wood(w, h, seed):
        rnd = np.random.default_rng(seed)
        a = np.zeros((h, w, 3), np.float32)
        a[:] = (196, 170, 130)
        grain = np.sin(np.linspace(0, 40, w)[None, :] + rnd.normal(0, 0.4, (h, 1)).cumsum(axis=0) * 0.05) * 8
        a += grain[..., None]
        a += rnd.normal(0, 4, (h, w, 1))
        return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
    pic = wood(pic_w, pic_h, 801)
    vtext(pic, pic_w / 2, 12, pic_h - 30, "地熱高等学校", (24, 20, 18), stroke=0.6)
    text(pic, (pic_w / 2, pic_h - 14), "地熱町立", 9, (60, 50, 40))
    pic = shade_edges(bevel(pic, 20, -30, 2), 0.85, 6)
    edge = plain((170, 146, 108), 3, 0.05, 802, bev=False)
    for part in (0, 1):
        md = Model(DIR + "gate_plate_%d" % part)
        if part == 0:
            crop = pic.crop((0, pic_h - 16 * 8, pic_w, pic_h))
            frm, to = [2, 0, 15], [14, 16, 16]
        else:
            crop = pic.crop((0, 0, pic_w, 14 * 8))
            frm, to = [2, 0, 15], [14, 14, 16]
        md.box(frm, to, {"north": F(lambda w, h, c=crop: c.resize((w, h), Image.LANCZOS), "face", False, 8),
                         "east": F(edge, "edge"), "west": F(edge, "edge"), "up": F(edge, "edge_u"), "down": F(edge, "edge_d")})
        md.build()
    numbered_states("gate_plate", lambda v: "gate_plate_%d" % min(v, 1))


# ------------------------------------------------------------------------------------------------ outside

def downpipe():
    pipe = (204, 200, 190)
    p = plain(pipe, 3, 0.0, 901, bev=False, edges=0.75)
    band = plain(m.mul(pipe, 0.75), 3, 0.0, 902, bev=False)
    for v in (0, 1):
        md = Model(DIR + "downpipe_%d" % v)
        lo = 0 if v == 0 else 3
        md.box([6.5, lo, 12], [9.5, 16, 15], all_faces(p, "pipe", 4, ("up", "down", "south")))
        md.box([6, 8, 11.5], [10, 9, 16], all_faces(band, "band", 8, ("south",)))
        if v == 1:
            md.box([6.5, 0.5, 8.5], [9.5, 3.5, 15], all_faces(p, "shoe", 4, ("south",)))
        md.build()
    numbered_states("downpipe", lambda v: "downpipe_%d" % min(v, 1))


def sliding_gate():
    md = Model(DIR + "sliding_gate")
    steel = plain((214, 212, 200), 3, 0.08, 911, bev=False, edges=0.85)
    dark = plain((60, 60, 62), 3, 0.0, 912, bev=False)
    md.box([0, 13, 6.5], [16, 15, 9.5], all_faces(steel, "top", 4))
    md.box([0, 2, 6.8], [16, 3.5, 9.2], all_faces(steel, "bottom", 4))
    for x in (1, 5, 9, 13):
        md.box([x, 3.5, 7.4], [x + 1.4, 13, 8.6], all_faces(steel, "bar", 8, ("up", "down")))
    md.box([0, 7.6, 7.3], [16, 8.6, 8.7], all_faces(steel, "mid", 8))
    for x in (2.5, 11.5):
        md.box([x, 0, 7], [x + 2, 2, 9], all_faces(dark, "wheel", 8))
    md.build()
    write_json(ROOT + "blockstates/sliding_gate.json", {"variants": facing_variants(lambda a: "sliding_gate")})


def flags():
    for v in (0, 1):
        md = Model(DIR + "flag_%d" % v)

        def cloth(w, h, v=v):
            if v == 1:
                im = surface(w, h, (246, 244, 240), 3, 0.08, 921)
                r = h * 0.3
                ellipse(im, (int(w / 2 - r), int(h / 2 - r), int(w / 2 + r), int(h / 2 + r)), (188, 0, 45))
            else:
                im = surface(w, h, (34, 46, 110), 3, 0.08, 922)
                cx, cy, r = w / 2, h / 2, h * 0.34
                ellipse(im, (int(cx - r), int(cy - r), int(cx + r), int(cy + r)), (230, 210, 140))
                ellipse(im, (int(cx - r * 0.8), int(cy - r * 0.8), int(cx + r * 0.8), int(cy + r * 0.8)), (34, 46, 110))
                fit_text(im, (cx - r * 0.7, cy - r * 0.7, cx + r * 0.7, cy + r * 0.7), "高", (230, 210, 140))
            # folds, catching the light and not
            a = np.asarray(im).astype(np.float32)
            a[..., :3] *= (0.88 + 0.12 * np.sin(np.linspace(0, 9, w)))[None, :, None]
            return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
        md.box([7.6, 3, 0], [8.4, 13.6, 16], {"east": F(cloth, "cloth", False, 6), "west": F(cloth, "cloth", False, 6),
                                             "north": F(plain((200, 200, 200), 2), "hem"), "up": F(plain((200, 200, 200), 2), "hem_u"),
                                             "down": F(plain((200, 200, 200), 2), "hem_d")})
        md.build()
    numbered_states("school_flag", lambda v: "flag_%d" % min(v, 1))


def water_tank():
    def panel(w, h, top=False):
        im = surface(w, h, (178, 196, 204), 4, 0.06, 931 if not top else 932)
        # the moulded squares, each a little domed, and the bolted seams between them
        n = 2
        s = w // n
        for i in range(n):
            for j in range(n):
                box = (i * s + 3, j * s + 3, (i + 1) * s - 3, (j + 1) * s - 3)
                im = bevel(im, 18, -22, 2, box)
        a = np.asarray(im).copy()
        for k in range(n + 1):
            p = min(k * s, w - 2)
            a[:, max(0, p - 1):p + 1, :3] = (120, 134, 142)
            a[max(0, p - 1):p + 1, :, :3] = (120, 134, 142)
        im = Image.fromarray(a, "RGBA")
        for k in range(n + 1):
            for t in range(4, w, 8):
                p = min(k * s, w - 2)
                rect(im, (p - 1, t, p + 1, t + 1), (80, 86, 90))
                rect(im, (t, p - 1, t + 1, p + 1), (80, 86, 90))
        if top:
            rrect(im, (w // 2 - 10, h // 2 - 10, w // 2 + 10, h // 2 + 10), 3, (150, 168, 176), (90, 100, 108))
        return im
    os.makedirs(ROOT + "textures/block/" + DIR, exist_ok=True)
    panel(64, 64).save(ROOT + "textures/block/" + DIR + "water_tank_side.png")
    panel(64, 64, True).save(ROOT + "textures/block/" + DIR + "water_tank_top.png")
    write_json(ROOT + "models/block/" + DIR + "water_tank.json", {"parent": "minecraft:block/cube_bottom_top", "textures": {
        "side": "kokuhaku:block/" + DIR + "water_tank_side", "top": "kokuhaku:block/" + DIR + "water_tank_top",
        "bottom": "kokuhaku:block/" + DIR + "water_tank_side"}})
    write_json(ROOT + "blockstates/water_tank.json", {"variants": {"": {"model": "kokuhaku:block/" + DIR + "water_tank"}}})


if __name__ == "__main__":
    os.makedirs(ROOT + "textures/block/" + DIR, exist_ok=True)
    os.makedirs(ROOT + "models/block/" + DIR, exist_ok=True)
    blackboard()
    clock()
    speaker()
    room_plates()
    notices()
    hydrant()
    extinguisher()
    name_letters()
    gate_plate()
    downpipe()
    sliding_gate()
    flags()
    water_tank()
    print("done")
