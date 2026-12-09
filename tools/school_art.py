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

# 01-04 are the first and third years' own classrooms as well (Years.java): their plates say whose they are.
ROOMS = [("１年Ａ組", "01"), ("１年Ｂ組", "02"), ("３年Ａ組", "03"), ("３年Ｂ組", "04"), ("理科室", "05"), ("美術室", "06"),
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


# ------------------------------------------------------------------------------------------------ the teacher's desk

OAK = (198, 160, 112)
STEEL = (150, 156, 160)


def wood(c, seed, grain=0.6):
    """Varnished boards: a fine grain running across, a little lighter where hands go."""
    def p(w, h):
        rnd = np.random.default_rng(seed)
        a = np.zeros((h, w, 3), np.float32)
        a[:] = c
        a += rnd.normal(0, 3, (h, w, 1))
        a += (np.sin(np.linspace(0, 40, h)[:, None] + rnd.normal(0, 0.6, (1, w)).cumsum(1) * 0.05) * 6 * grain)[..., None]
        im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
        return shade_edges(im, 0.86) if w > 3 and h > 3 else im
    return p


def teacher_desk():
    """教卓: the lectern on the platform in two pieces, and a low table either side of it."""
    top = wood(m.mul(OAK, 1.05), 1001)
    side = wood(OAK, 1002, 0.4)
    dark = plain(m.mul(OAK, 0.6), 3, 0.0, 1003, bev=False, edges=0.8)

    def front(w, h):
        im = wood(OAK, 1004, 0.4)(w, h)
        # the recessed panel, and the shadow under the top's lip
        im = bevel(im, -18, 20, 1, (3, 4, w - 3, h - 4))
        rect(im, (0, 0, w, 2), m.mul(OAK, 0.55))
        return im
    for v in range(4):
        md = Model(DIR + "teacher_desk_%d" % v)
        if v in (1, 2):
            # the lectern's body, and its top standing proud all round; the two halves meet at x=0 / x=16
            md.box([0, 0, 2], [16, 14.5, 15], {"north": F(front, "front"), "south": F(side, "back"),
                                               "east" if v == 1 else "west": F(side, "end")})
            md.box([0, 14.5, 1], [16, 16, 15.5], {"north": F(dark, "lip"), "south": F(dark, "lip"), "up": F(top, "top"), "down": F(dark, "under"),
                                                  "east" if v == 1 else "west": F(dark, "lip_e")})
            md.box([0, 0, 2.5], [16, 1, 14.5], {"north": F(dark, "kick")})
            if v == 1:
                # the class register in its black cover, and the box of chalk beside it
                reg = plain((30, 32, 44), 3, 0.0, 1010, bev=False, edges=0.8)
                pages = plain((240, 236, 226), 2, 0.0, 1011, bev=False, edges=0)
                md.box([5, 16, 5], [13, 16.8, 11], {"up": F(reg, "reg_t"), "north": F(pages, "reg_p"), "east": F(pages, "reg_p"), "west": F(reg, "reg_s"),
                                                    "south": F(reg, "reg_s")})
                box_c = plain((240, 240, 236), 2, 0.0, 1012, bev=False)

                def chalkbox(w, h):
                    im = box_c(w, h)
                    for i, c in enumerate(((240, 238, 230), (240, 220, 110), (230, 110, 100), (110, 160, 230))):
                        rect(im, (1 + i * (w - 2) // 4, 1, (i + 1) * (w - 2) // 4, h - 1), c)
                    return im
                md.box([1.5, 16, 9], [4.5, 17.2, 12], {"up": F(chalkbox, "chalk", False, 8), "north": F(box_c, "cb"), "east": F(box_c, "cb"),
                                                         "west": F(box_c, "cb"), "south": F(box_c, "cb")})
            else:
                # the seating chart, in a clear sleeve
                def chart(w, h):
                    im = surface(w, h, (246, 246, 240), 2, 0.0, 1013)
                    for i in range(1, 6):
                        rect(im, (i * w // 6, 2, i * w // 6 + 1, h - 2), (150, 150, 170))
                    for j in range(1, 5):
                        rect(im, (2, j * h // 5, w - 2, j * h // 5 + 1), (150, 150, 170))
                    rect(im, (w // 2 - 6, h - 3, w // 2 + 6, h - 1), (60, 60, 80))
                    return im
                md.box([2, 16, 3], [12, 16.3, 11], {"up": F(chart, "chart", False, 6)})
        else:
            # a low table at the end, its legs steel, its top laminate
            ox = (1, 15)
            lam = plain((214, 206, 188), 2, 0.05, 1020, bev=True, edges=0.9)
            legs = plain(STEEL, 3, 0.05, 1021, bev=False, edges=0.85)
            md.box([ox[0], 11, 3], [ox[1], 12, 14], all_faces(lam, "tabletop", 4))
            for lx in (ox[0] + 0.5, ox[1] - 1.5):
                for lz in (3.5, 12.5):
                    md.box([lx, 0, lz], [lx + 1, 11, lz + 1], all_faces(legs, "leg", 4, ("up", "down")))
            md.box([ox[0] + 1, 3, 3.5], [ox[1] - 1, 3.6, 13.5], {"up": F(legs, "shelf"), "down": F(legs, "shelf_d"), "north": F(legs, "shelf_n")})
            if v == 0:
                # a vase of flowers someone keeps fresh
                glass = plain((200, 220, 226), 3, 0.1, 1022, bev=False, edges=0.8)
                md.box([6.5, 12, 7], [9.5, 17, 10], all_faces(glass, "vase", 6, ("down",)))
                stem = plain((70, 120, 60), 3, 0.0, 1023, bev=False, edges=0)
                md.box([7.7, 17, 8.2], [8.3, 20, 8.8], all_faces(stem, "stem", 8, ("down",)))
                for i, (fx, fy, fz, c) in enumerate(((6.4, 19.5, 7.6, (236, 236, 228)), (8.4, 20.2, 8.4, (240, 200, 60)), (7.2, 18.8, 9.0, (236, 236, 228)))):
                    petal = plain(c, 3, 0.0, 1030 + i, bev=False, edges=0.85)
                    md.box([fx, fy, fz], [fx + 1.8, fy + 1.4, fz + 1.8], all_faces(petal, "flower%d" % i, 8))
            else:
                # last lesson's printouts, and a stack of notebooks to mark
                paper = plain((246, 246, 240), 2, 0.0, 1024, bev=False, edges=0.9)
                md.box([3, 12, 5], [10, 13.2, 12], {"up": F(paper, "paper"), "north": F(paper, "paper_n"), "east": F(paper, "paper_e"), "west": F(paper, "paper_e")})
                for i, c in enumerate(((60, 110, 180), (210, 90, 70), (80, 150, 90), (230, 190, 70))):
                    nb = plain(c, 2, 0.0, 1040 + i, bev=False, edges=0.8)
                    md.box([10.5 - i * 0.2, 12 + i * 0.7, 5.5 + i * 0.3], [14.5 - i * 0.2, 12.7 + i * 0.7, 10.5 + i * 0.3],
                           {"up": F(nb, "nb%d" % i), "north": F(nb, "nbn%d" % i), "east": F(nb, "nbe%d" % i), "west": F(nb, "nbe%d" % i)})
        md.build()
    numbered_states("teacher_desk", lambda v: "teacher_desk_%d" % min(v, 3))


# ------------------------------------------------------------------------------------------------ the cubbies at the back

BAGS = [(36, 44, 74), (30, 30, 34), (60, 40, 32), (40, 60, 110)]
PE = [(214, 60, 70), (60, 120, 200), (240, 200, 60), (70, 160, 100), (230, 120, 170)]


def cubby():
    """The shelves along the back of a classroom: two rows of pigeonholes, a name tape over each, and in them bags,
    PE kits and the textbooks nobody takes home."""
    frame = wood((214, 190, 150), 1101, 0.3)
    inside = plain((120, 100, 76), 3, 0.15, 1102, bev=False, edges=0.75)
    for v in range(4):
        md = Model(DIR + "cubby_%d" % v)
        rnd = random.Random(1110 + v)

        def tapes(w, h, v=v):
            im = frame(w, h)
            for i in range(2):
                x0 = i * w // 2 + w // 8
                rect(im, (x0, h // 2 - 3, x0 + w // 4, h // 2 + 3), (248, 248, 244))
                fit_text(im, (x0 + 1, h // 2 - 3, x0 + w // 4 - 1, h // 2 + 3), random.Random(v * 2 + i).choice(
                    ["佐藤", "鈴木", "高橋", "田中", "伊藤", "渡辺", "山本", "中村", "小林", "加藤", "吉田", "山田"]), (40, 40, 50))
            return im
        # the carcass: top, bottom, the shelf between, the sides and the partitions, and the back
        md.box([0, 15, 1], [16, 16, 16], {"up": F(frame, "top"), "north": F(tapes, "tape_t", False, 6), "down": F(inside, "in_d")})
        md.box([0, 7.5, 1], [16, 8.5, 16], {"up": F(inside, "in_u"), "north": F(tapes, "tape_m", False, 6), "down": F(inside, "in_d")})
        md.box([0, 0, 1], [16, 1, 16], {"up": F(inside, "in_u"), "north": F(frame, "plinth")})
        for x0 in (0, 7.5):
            md.box([x0, 1, 1], [x0 + 1, 15, 16], {"north": F(frame, "part"), "east": F(inside, "in_e"), "west": F(inside, "in_e")})
        md.box([15, 1, 1], [16, 15, 16], {"north": F(frame, "part"), "west": F(inside, "in_e"), "east": F(frame, "outer")})
        md.box([0, 1, 15.5], [16, 15, 16], {"north": F(inside, "back")})
        # what's in each hole
        for row, y0 in enumerate((1, 8.5)):
            for col, x0 in enumerate((1, 8.5)):
                kind = rnd.choice(["bag", "bag", "pe", "books", "bag_pe", "empty"]) if (v + row + col) % 5 else "books"
                cx0, cx1 = x0 + 0.3, x0 + 6.2
                if kind in ("bag", "bag_pe"):
                    c = rnd.choice(BAGS)
                    bag = plain(c, 4, 0.1, 1120 + v * 4 + row * 2 + col, bev=True, edges=0.8)
                    md.box([cx0 + 0.3, y0, 5], [cx1 - 0.3, y0 + 5.8, 14.5], all_faces(bag, "bag%d%d" % (row, col), 4, ("down", "south")))
                    md.box([cx0 + 1.5, y0 + 5.8, 6], [cx1 - 1.5, y0 + 6.3, 7], all_faces(bag, "handle%d%d" % (row, col), 4, ("down",)))
                if kind in ("pe", "bag_pe"):
                    c = rnd.choice(PE)
                    pe = plain(c, 4, 0.1, 1130 + v * 4 + row * 2 + col, bev=False, edges=0.75)
                    px0 = cx0 if kind == "pe" else cx1 - 2.5
                    md.box([px0, y0, 3], [px0 + (5 if kind == "pe" else 2.4), y0 + (4.5 if kind == "pe" else 6.4), 9], all_faces(pe, "pe%d%d" % (row, col), 4, ("down",)))
                if kind == "books":
                    for k in range(5):
                        c = rnd.choice([(200, 70, 60), (60, 100, 170), (230, 200, 90), (90, 150, 100), (240, 240, 236), (160, 90, 160)])
                        bk = plain(c, 2, 0.05, 1140 + v * 20 + row * 10 + col * 5 + k, bev=False, edges=0.8)
                        hgt = rnd.uniform(4.5, 6.3)
                        md.box([cx0 + k * 1.15, y0, 4 + rnd.uniform(0, 1.5)], [cx0 + k * 1.15 + 1.05, y0 + hgt, 14.5], {"north": F(bk, "spine%d" % k), "up": F(bk, "bt%d" % k),
                                                                                                                   "east": F(bk, "bs%d" % k), "west": F(bk, "bs%d" % k)})
        md.build()
    numbered_states("cubby", lambda v: "cubby_%d" % (v % 4))


# ------------------------------------------------------------------------------------------------ the entrance hall

def sunoko():
    """The slatted duckboards in front of the shoe lockers, where you step up out of your outdoor shoes."""
    def top(w, h):
        im = Image.new("RGBA", (w, h), rgb((52, 48, 44)))
        rnd = np.random.default_rng(1201)
        n = 5
        for i in range(n):
            y0 = i * h // n + 1
            slat = wood((206, 176, 128), 1202 + i, 0.5)(w, h // n - 3)
            im.alpha_composite(slat, (0, y0))
        for x in (3, w - 6):
            for i in range(n):
                y0 = i * h // n + 1
                rect(im, (x, y0 + 4, x + 2, y0 + 6), (150, 140, 120))
        return im

    def side(w, h):
        im = Image.new("RGBA", (w, h), rgb((96, 92, 88)))
        rect(im, (0, 0, w, h // 4), (190, 160, 116))
        for x in range(0, w, w // 5):
            rect(im, (x, 0, x + 1, h // 4), (70, 60, 50))
        return im
    os.makedirs(ROOT + "textures/block/" + DIR, exist_ok=True)
    top(64, 64).save(ROOT + "textures/block/" + DIR + "sunoko_top.png")
    side(64, 64).save(ROOT + "textures/block/" + DIR + "sunoko_side.png")
    write_json(ROOT + "models/block/" + DIR + "sunoko.json", {"parent": "minecraft:block/cube_bottom_top", "textures": {
        "side": "kokuhaku:block/" + DIR + "sunoko_side", "top": "kokuhaku:block/" + DIR + "sunoko_top",
        "bottom": "kokuhaku:block/" + DIR + "sunoko_side"}})
    write_json(ROOT + "blockstates/sunoko.json", {"variants": {"": {"model": "kokuhaku:block/" + DIR + "sunoko"}}})


UMBRELLAS = [(220, 226, 232), (220, 226, 232), (30, 34, 50), (170, 40, 60), (60, 110, 170), (220, 226, 232), (240, 180, 190), (40, 80, 60)]


def umbrella_stand():
    """傘立て: a steel rack by the door with a grid of holes, and the umbrellas left in it (mostly clear plastic ones)."""
    steel = plain((176, 180, 182), 3, 0.08, 1301, bev=True, edges=0.85)
    dark = plain((80, 82, 84), 2, 0.0, 1302, bev=False)
    for v in range(2):
        md = Model(DIR + "umbrella_stand_%d" % v)
        md.box([1, 0, 2], [15, 1, 14], {"up": F(dark, "tray"), "north": F(steel, "tray_n"), "south": F(steel, "tray_n"), "east": F(steel, "tray_e"), "west": F(steel, "tray_e")})
        for x in (1, 14.2):
            for z in (2, 13.2):
                md.box([x, 0, z], [x + 0.8, 10, z + 0.8], all_faces(steel, "post", 4, ("down",)))
        for y in (5, 9.4):
            md.box([1, y, 2], [15, y + 0.6, 2.6], all_faces(steel, "rail_n", 4))
            md.box([1, y, 13.4], [15, y + 0.6, 14], all_faces(steel, "rail_n", 4))
            md.box([1, y, 2.6], [1.6, y + 0.6, 13.4], all_faces(steel, "rail_e", 4))
            md.box([14.4, y, 2.6], [15, y + 0.6, 13.4], all_faces(steel, "rail_e", 4))
        for x in (5.4, 9.8):
            md.box([x, 9.4, 2.6], [x + 0.6, 10, 13.4], all_faces(steel, "grid_x", 4))
        md.box([1.6, 9.4, 7.7], [14.4, 10, 8.3], all_faces(steel, "grid_z", 4))
        rnd = random.Random(1310 + v)
        holes = [(3.4, 5), (7.8, 5), (12.2, 5), (3.4, 11), (7.8, 11), (12.2, 11)]
        rnd.shuffle(holes)
        for i, (hx, hz) in enumerate(holes[:4 + v]):
            c = rnd.choice(UMBRELLAS)
            clear = c == (220, 226, 232)
            cloth = plain(c, 3 if not clear else 6, 0.15, 1320 + v * 10 + i, bev=False, edges=0.7)
            handle = plain((60, 40, 30) if not clear else (240, 240, 240), 2, 0.0, 1340 + i, bev=False)
            top_y = rnd.uniform(16, 19)
            # furled: a long thin cone, drawn as a tall narrow box with its strap, and the handle's crook on top
            md.box([hx - 0.9, 1, hz - 0.9], [hx + 0.9, top_y - 3, hz + 0.9], all_faces(cloth, "furl%d" % i, 6, ("down",)))
            md.box([hx - 0.35, top_y - 3, hz - 0.35], [hx + 0.35, top_y, hz + 0.35], all_faces(handle, "shaft%d" % i, 8, ("down",)))
            md.box([hx - 0.35, top_y - 0.7, hz - 0.35], [hx + 1.6, top_y, hz + 0.35], all_faces(handle, "crook%d" % i, 8))
        md.build()
    numbered_states("umbrella_stand", lambda v: "umbrella_stand_%d" % (v % 2))


# ------------------------------------------------------------------------------------------------ the bicycle shed

BIKES = [(196, 200, 204), (40, 40, 44), (170, 40, 48), (150, 200, 190), (230, 226, 214), (60, 90, 150)]


def wheel(w, h):
    ss = 4
    im = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    W = w * ss
    d.ellipse([0, 0, W - 1, W - 1], outline=rgb((28, 28, 30)), width=int(W * 0.09))
    d.ellipse([W * 0.08, W * 0.08, W * 0.92, W * 0.92], outline=rgb((196, 198, 200)), width=int(W * 0.025))
    cx = cy = W / 2
    for i in range(18):
        a = math.radians(i * 20)
        d.line([cx, cy, cx + math.cos(a) * W * 0.42, cy + math.sin(a) * W * 0.42], fill=rgb((188, 190, 192)), width=max(1, int(W * 0.012)))
    d.ellipse([cx - W * 0.07, cy - W * 0.07, cx + W * 0.07, cy + W * 0.07], fill=rgb((150, 150, 152)))
    return im.resize((w, h), Image.LANCZOS)


def basket(w, h):
    ss = 2
    im = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    for x in range(0, w * ss, 3 * ss):
        d.line([x, 0, x, h * ss], fill=rgb((70, 70, 72)), width=ss)
    for y in range(0, h * ss, 3 * ss):
        d.line([0, y, w * ss, y], fill=rgb((70, 70, 72)), width=ss)
    d.rectangle([0, 0, w * ss - 1, h * ss - 1], outline=rgb((60, 60, 62)), width=ss)
    return im.resize((w, h), Image.NEAREST)


def bicycle():
    """A mamachari, front to the north: the whole bike is drawn on its front cell and runs back over the next one,
    which holds an empty model so it can be bumped into."""
    black = plain((26, 26, 28), 2, 0.0, 1401, bev=False, edges=0.85)
    chrome = plain((200, 202, 206), 3, 0.1, 1402, bev=False, edges=0.8)
    for colour, c in enumerate(BIKES):
        md = Model(DIR + "bicycle_%d" % colour)
        paint = plain(c, 3, 0.1, 1410 + colour, bev=False, edges=0.8)
        guard = plain(m.mul(c, 0.92), 2, 0.05, 1420 + colour, bev=False, edges=0.85)
        # wheels: front hub at z=6, rear at z=25, both at y=5.5
        for zc, key in ((6, "wf"), (25, "wr")):
            md.box([7.7, 0, zc - 5.5], [8.3, 11, zc + 5.5], {"east": F(wheel, "wheel", False, 6), "west": F(wheel, "wheel", False, 6)})
            md.box([7.2, 5, zc - 0.5], [8.8, 6, zc + 0.5], all_faces(chrome, "hub", 8))
        # the fork, up to the head tube
        md.box([7.5, 5.5, 6.5], [8.5, 14, 7.5], all_faces(chrome, "fork", 8), {"origin": [8, 5.5, 6.5], "axis": "x", "angle": -22.5})
        md.box([7.4, 12, 8.6], [8.6, 15, 9.8], all_faces(paint, "head", 8))
        # down tube to the crank, low, so you can step through it
        md.box([7.5, 8.2, 7.1], [8.5, 9.4, 19.9], all_faces(paint, "down", 6), {"origin": [8, 8.8, 13.5], "axis": "x", "angle": -45})
        # seat tube and the saddle
        md.box([7.5, 4, 17], [8.5, 13, 18], all_faces(paint, "seat_t", 6))
        md.box([7.6, 13, 16.6], [8.4, 14.5, 17.4], all_faces(chrome, "post", 8))
        md.box([6.5, 14.5, 15.2], [9.5, 15.7, 19.5], all_faces(black, "saddle", 8))
        # chain stays and seat stays back to the rear hub
        md.box([7.6, 4.6, 17.5], [8.4, 5.6, 25], all_faces(paint, "chainstay", 6))
        md.box([7.6, 8.6, 17.4], [8.4, 9.4, 27.4], all_faces(paint, "seatstay", 6), {"origin": [8, 9, 21], "axis": "x", "angle": 45})
        # crank, chain guard and the pedal
        md.box([9, 3.4, 16.5], [9.4, 6.4, 24], all_faces(guard, "guard", 6))
        md.box([6, 3.6, 17.2], [7.5, 4.6, 18.2], all_faces(black, "pedal", 8))
        md.box([9.4, 4.4, 17.2], [10.9, 5.4, 18.2], all_faces(black, "pedal", 8))
        # mudguards over the wheels and the carrier on the back
        md.box([7, 11, 1.5], [9, 11.6, 9.5], all_faces(guard, "mud_f", 6))
        md.box([7, 11, 20.5], [9, 11.6, 30], all_faces(guard, "mud_r", 6))
        md.box([6, 12, 20.5], [10, 12.6, 29.5], all_faces(chrome, "rack", 6))
        md.box([6.2, 6, 28.6], [6.8, 12, 29.2], all_faces(chrome, "rack_leg", 8))
        md.box([9.2, 6, 28.6], [9.8, 12, 29.2], all_faces(chrome, "rack_leg", 8))
        lamp = plain((236, 30, 30), 2, 0.0, 1430, bev=False)
        md.box([7.4, 9, 30], [8.6, 10, 30.6], all_faces(lamp, "reflector", 8))
        # the handlebar, swept back, its grips, and the bell
        md.box([7.6, 15, 9], [8.4, 16, 10.2], all_faces(chrome, "stem", 8))
        md.box([3, 15.2, 10], [13, 16, 10.8], all_faces(chrome, "bar", 8))
        md.box([2, 15.2, 10.8], [3.8, 16, 13], all_faces(black, "grip", 8))
        md.box([12.2, 15.2, 10.8], [14, 16, 13], all_faces(black, "grip", 8))
        md.box([10.4, 16, 10], [11.6, 16.8, 11.2], all_faces(chrome, "bell", 8))
        # the front lamp and the wire basket
        md.box([7.2, 11.8, 7.4], [8.8, 13.2, 8.6], all_faces(chrome, "lamp", 8))
        md.box([4.5, 11.6, 1.2], [11.5, 16.2, 7.4], {"north": F(basket, "bk_n", False, 6), "south": F(basket, "bk_n", False, 6),
                                                       "east": F(basket, "bk_e", False, 6), "west": F(basket, "bk_e", False, 6), "down": F(basket, "bk_d", False, 6)})
        if colour % 3 == 0:
            # somebody's bag left in the basket
            bag = plain(BAGS[colour % 4], 3, 0.1, 1440 + colour, bev=True, edges=0.8)
            md.box([5.2, 12, 2], [10.8, 16.8, 6.6], all_faces(bag, "inbag", 4, ("down",)))
        build(md, cutout=True)
    write_json(ROOT + "models/block/" + DIR + "bicycle_back.json", {"textures": {"particle": "kokuhaku:block/" + DIR + "bicycle_0"}, "elements": []})
    numbered_states("bicycle", lambda v: "bicycle_back" if v >= len(BIKES) else "bicycle_%d" % v)


def shed_roof():
    """The bicycle shed's roof: corrugated sheet on steel purlins, a little see-through green."""
    def sheet(w, h):
        im = surface(w, h, (172, 196, 178), 3, 0.0, 1501)
        a = np.asarray(im).astype(np.float32)
        a[..., :3] *= (0.86 + 0.14 * np.sin(np.linspace(0, math.pi * 8, w)))[None, :, None]
        return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    steel = plain((120, 124, 128), 2, 0.0, 1502, bev=False, edges=0.85)
    md = Model(DIR + "shed_roof")
    md.box([0, 1.5, 0], [16, 2.5, 16], {"up": F(sheet, "sheet", False, 4), "down": F(sheet, "sheet_d", False, 4), "north": F(steel, "edge"),
                                       "south": F(steel, "edge"), "east": F(steel, "edge_e"), "west": F(steel, "edge_e")})
    for z in (3, 11):
        md.box([0, 0, z], [16, 1.5, z + 1.5], {"down": F(steel, "purlin"), "north": F(steel, "purlin_n"), "south": F(steel, "purlin_n")})
    md.build()
    write_json(ROOT + "blockstates/shed_roof.json", {"variants": facing_variants(lambda a: "shed_roof")})


# ------------------------------------------------------------------------------------------------ the noticeboard outside

def board_picture_outside():
    w, h = 128, 72
    im = surface(w, h, (40, 44, 52), 3, 0.0, 1601)
    sheets = [("学校説明会", "blue", (4, 4, 38, 40)), ("体育祭", "yellow", (42, 6, 74, 36)), ("探しています", "white", (78, 4, 108, 46)),
              ("部員募集", "green", (4, 44, 40, 68)), ("下校時刻", "pink", (44, 40, 74, 68)), ("不審者注意", "white", (110, 6, 124, 40))]
    for k, (title, colour, box) in enumerate(sheets):
        notice_sheet(im, box, (title, colour), 1610 + k)
        if title == "探しています":
            missing_poster(im, box)
    # the glass: a sheen across it
    a = np.asarray(im).astype(np.float32)
    yy, xx = np.mgrid[0:h, 0:w]
    sheen = np.clip(1 - np.abs((xx + yy * 1.4) - w * 0.55) / 10, 0, 1) * 34
    a[..., :3] += sheen[..., None]
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def outdoor_board():
    """掲示板 by the gate: a glass-fronted case on two legs, under its own little roof. Two wide, two tall: variant is
    column + 2 x row; column 0 is the viewer's left."""
    pic = board_picture_outside()
    frame = plain((200, 202, 196), 3, 0.08, 1602, bev=False, edges=0.85)
    roof = plain((70, 90, 84), 3, 0.05, 1603, bev=True, edges=0.85)
    leg = plain((160, 164, 166), 2, 0.05, 1604, bev=False, edges=0.85)
    for col in range(2):
        for row in range(2):
            md = Model(DIR + "outdoor_board_%d_%d" % (col, row))
            # the case runs from y=6 in the lower cell to y=14 in the upper: 24 units, the picture's 72 pixels
            # in the model, the viewer's left is east (x=16), so column 0 takes the picture's left half on the high-x side
            crop = pic.crop(((col * 64), 0 if row == 1 else 36, (col + 1) * 64, 36 if row == 1 else 72))
            vis_lo, vis_hi = (6, 16) if row == 0 else (0, 12)

            def face(w, h, c=crop):
                return c.resize((w, h), Image.LANCZOS)
            md.box([0, vis_lo, 7], [16, vis_hi, 11], {"north": F(face, "glass", False, 4), "south": F(frame, "back"),
                                                     "east" if col == 0 else "west": F(frame, "end")})
            if row == 0:
                md.box([0, 5, 6.5], [16, 6, 11.5], all_faces(frame, "sill", 4))
                lx = 13 if col == 0 else 2
                md.box([lx, 0, 8.3], [lx + 1.4, 5, 9.7], all_faces(leg, "leg", 4, ("up", "down")))
            else:
                md.box([0, 12, 6.5], [16, 13, 11.5], all_faces(frame, "head", 4))
                md.box([-0.5 if col == 1 else 0, 13, 4.5], [16.5 if col == 0 else 16, 14.2, 13], all_faces(roof, "roof", 4))
            md.build()
    v = {}
    for d, rot in FACINGS:
        for i in range(16):
            col, row = i % 2, (i // 2) % 2
            e = {"model": "kokuhaku:block/" + DIR + "outdoor_board_%d_%d" % (col, row)}
            if rot:
                e["y"] = rot
            v["facing=%s,variant=%d" % (d, i)] = e
    write_json(ROOT + "blockstates/outdoor_board.json", {"variants": v})


# ------------------------------------------------------------------------------------------------ the sports ground

def podium():
    """朝礼台: the steel stand the head teacher speaks from at morning assembly, by the sports ground. Two wide;
    its steps at the back (south). Variant 0 is the viewer's left."""
    green = (64, 112, 84)
    body = plain(green, 3, 0.08, 1701, bev=True, edges=0.85)
    deck = plain((150, 150, 140), 4, 0.0, 1702, bev=False, edges=0.9)
    white = plain((236, 236, 230), 2, 0.0, 1703, bev=False)

    def front(w, h):
        im = surface(w, h, green, 3, 0.08, 1704)
        for i in range(3):
            x0 = 2 + i * (w - 4) // 3
            im = bevel(im, 16, -20, 1, (x0 + 1, 3, x0 + (w - 4) // 3 - 1, h - 3))
        return im
    for v in range(2):
        md = Model(DIR + "podium_%d" % v)
        md.box([0, 15, 0], [16, 16, 16], {"up": F(deck, "deck"), "north": F(body, "lip"), "south": F(body, "lip"), "down": F(body, "under"),
                                          "east" if v == 0 else "west": F(body, "lip_e")})
        md.box([0, 2, 1], [16, 15, 2], {"north": F(front, "front"), "south": F(body, "front_b")})
        ex = 15 if v == 0 else 0
        md.box([ex, 2, 1], [ex + 1, 15, 16], {"east" if v == 0 else "west": F(front, "side"), "west" if v == 0 else "east": F(body, "side_in")})
        for lx in ((0.5, 14.5) if v == 0 else (0.5, 14.5)):
            for lz in (1, 14.5):
                md.box([lx, 0, lz], [lx + 1, 2, lz + 1], all_faces(body, "foot", 4, ("down", "up")))
        # the white edge painted round the deck so nobody steps off it
        md.box([0, 16, 0], [16, 16.2, 0.8], {"up": F(white, "edge")})
        md.build()
    numbered_states("podium", lambda v: "podium_%d" % (v % 2))


# ------------------------------------------------------------------------------------------------ banners on the walls

BANNERS = [("祝", "女子バレーボール部", "県大会優勝"), ("祝", "吹奏楽部", "全国大会出場")]
BANNER_LEN = 6


def banner_picture(words, seed):
    w, h = 48, 48 * BANNER_LEN
    im = surface(w, h, (246, 244, 238), 2, 0.04, seed)
    rect(im, (0, 0, w, 3), (190, 30, 40))
    rect(im, (0, h - 3, w, h), (190, 30, 40))
    rect(im, (0, 0, 3, h), (190, 30, 40))
    rect(im, (w - 3, 0, w, h), (190, 30, 40))
    top, main, sub = words
    ellipse(im, (8, 8, w - 8, w - 8), (190, 30, 40))
    fit_text(im, (10, 10, w - 10, w - 10), top, (255, 255, 255))
    for i, ch in enumerate(main):
        step = (h - 66) / len(main)
        text(im, (w * 0.6, 52 + step * (i + 0.5)), ch, min(step * 0.92, 22), (20, 20, 24))
    for i, ch in enumerate(sub):
        step = (h - 130) / len(sub)
        text(im, (w * 0.24, 90 + step * (i + 0.5)), ch, min(step * 0.92, 15), (190, 30, 40))
    # it's been out in the weather: a little grime down from the top, and the folds it was packed in
    a = np.asarray(im).astype(np.float32)
    rnd = np.random.default_rng(seed)
    a[..., :3] *= (1 - 0.06 * np.linspace(1, 0, h))[:, None, None]
    for k in range(1, BANNER_LEN * 2):
        a[k * h // (BANNER_LEN * 2), :, :3] *= 0.9
    a[..., :3] += rnd.normal(0, 2, (h, w, 1))
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def banners():
    """懸垂幕: the long cloth banners hung down a school's front to say what its clubs have won. Variant = segment
    from the top + 8 x which banner."""
    rope = plain((220, 216, 200), 2, 0.0, 1801, bev=False)
    names = {}
    for b, words in enumerate(BANNERS):
        pic = banner_picture(words, 1810 + b)
        for seg in range(BANNER_LEN):
            name = DIR + "banner_%d_%d" % (b, seg)
            names[(b, seg)] = name
            md = Model(name)
            crop = pic.crop((0, seg * 48, 48, (seg + 1) * 48))

            def face(w, h, c=crop):
                return c.resize((w, h), Image.LANCZOS)
            md.box([0.5, 0, 14.6], [15.5, 16, 15], {"north": F(face, "cloth", False, 4), "south": F(plain((230, 226, 220), 2, 0.0, 1802), "back"),
                                                "east": F(rope, "edge"), "west": F(rope, "edge")})
            if seg == 0:
                md.box([0, 15, 14.2], [16, 16, 15.2], all_faces(rope, "pipe", 4))
            md.build()
    v = {}
    for d, rot in FACINGS:
        for i in range(16):
            b, seg = (i // 8) % 2, min(i % 8, BANNER_LEN - 1)
            e = {"model": "kokuhaku:block/" + names[(b, seg)]}
            if rot:
                e["y"] = rot
            v["facing=%s,variant=%d" % (d, i)] = e
    write_json(ROOT + "blockstates/school_banner.json", {"variants": v})


# ------------------------------------------------------------------------------------------------ a homeroom's own walls

WASHI = (246, 243, 234)
INK = (22, 20, 24)
MOTTOS = [("２年Ａ組", "一致団結"), ("２年Ｂ組", "笑顔満開")]
TASKS = ["黒板", "窓", "床", "机", "廊下", "ゴミ"]


def motto_picture(cls, words, seed):
    """学級目標: the class's motto, brushed on a long strip of washi by whoever has the best hand, pinned over the board."""
    w, h = 128, 64
    im = surface(w, h, WASHI, 3, 0.04, seed)
    a = np.asarray(im).astype(np.float32)
    a[..., :3] += np.sin(np.arange(w) * 0.7)[None, :, None] * 1.5  # the fibres
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    rect(im, (0, 0, w, 2), (176, 40, 44))
    rect(im, (0, h - 2, w, h), (176, 40, 44))
    vtext(im, 9, 6, 40, "学級目標", (176, 40, 44))
    vtext(im, 9, 43, 60, cls[:2], (60, 60, 70))
    for i, ch in enumerate(words):
        text(im, (31 + i * 26.5, 33), ch, 25, INK, stroke=0.9, stroke_c=INK)
    # the class's stamp in the corner, and a pin at each end
    rect(im, (w - 11, h - 13, w - 4, h - 6), (196, 40, 40))
    text(im, (w - 7.5, h - 9.5), cls[2], 5, (250, 230, 230))
    for x in (4, w - 5):
        ellipse(im, (x - 2, 3, x + 2, 7), (230, 200, 40))
    return im


def cork(w, h, seed):
    a = np.zeros((h, w, 3), np.float32)
    a[:] = (176, 128, 78)
    a += np.random.default_rng(seed).normal(0, 9, (h, w, 1))
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
    rect(im, (0, 0, w, 2), ALU)
    rect(im, (0, h - 2, w, h), ALU)
    rect(im, (0, 0, 2, h), ALU)
    rect(im, (w - 2, 0, w, h), ALU)
    return im


def rota_wheel(seed):
    """そうじ当番: the cleaning rota, two paper wheels on a pin. The inner one turns a notch every Monday."""
    w = h = 64
    im = cork(w, h, seed)
    rect(im, (6, 3, w - 6, 12), WASHI)
    fit_text(im, (8, 4, w - 8, 11), "そうじ当番", INK)
    cx, cy, r = 32, 38, 23
    ss = 4
    big = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    d.ellipse([(cx - r) * ss, (cy - r) * ss, (cx + r) * ss, (cy + r) * ss], fill=rgb(WASHI), outline=rgb(INK), width=3)
    colours = [(246, 200, 212), (250, 236, 160), (196, 220, 246), (200, 234, 196), (250, 214, 180), (222, 208, 246)]
    ri = r - 10
    for k in range(6):
        d.pieslice([(cx - ri) * ss, (cy - ri) * ss, (cx + ri) * ss, (cy + ri) * ss], k * 60, k * 60 + 60, fill=rgb(colours[k]), outline=rgb(INK), width=2)
    for k in range(6):
        ang = math.radians(k * 60)
        d.line([(cx + ri * math.cos(ang)) * ss, (cy + ri * math.sin(ang)) * ss, (cx + r * math.cos(ang)) * ss, (cy + r * math.sin(ang)) * ss], fill=rgb(INK), width=2)
    im.alpha_composite(big.resize((w, h), Image.LANCZOS))
    for k, task in enumerate(TASKS):
        ang = math.radians(k * 60 + 30)
        text(im, (cx + (r - 5.5) * math.cos(ang), cy + (r - 5.5) * math.sin(ang)), task, 5.5 if len(task) > 1 else 7, INK)
        text(im, (cx + (ri - 5) * math.cos(ang), cy + (ri - 5) * math.sin(ang)), str(k + 1), 7, (40, 40, 50))
    ellipse(im, (cx - 2, cy - 2, cx + 2, cy + 2), (200, 40, 40))
    return im


def seating_chart(seed):
    """座席表: who sits where, in pencil, with a name crossed out here and there since the last change of seats."""
    w = h = 64
    rnd = random.Random(seed)
    im = cork(w, h, seed)
    rect(im, (4, 3, w - 4, h - 4), (250, 250, 246))
    fit_text(im, (8, 4, w - 8, 11), "座席表", INK)
    rect(im, (22, 12, 42, 15), (70, 110, 80))  # the board, at the top
    for row in range(5):
        for col in range(6):
            x0, y0 = 6 + col * 9, 17 + row * 8
            rect(im, (x0, y0, x0 + 8, y0 + 7), (250, 250, 246), outline=(120, 120, 130))
            rect(im, (x0 + 1, y0 + 3, x0 + 2 + rnd.randint(3, 5), y0 + 4), (100, 100, 112))
            if rnd.random() < 0.07:
                rect(im, (x0 + 1, y0 + 1, x0 + 7, y0 + 6), (230, 230, 226))
                ellipse(im, (x0 + 2, y0 + 1, x0 + 6, y0 + 5), (250, 250, 250))
    return im


def class_photo(cls, seed):
    """The class photo from April, pinned to cork: everyone in rows on the steps by the gate, squinting, under the cherry."""
    w = h = 64
    rnd = random.Random(seed)
    im = cork(w, h, seed)
    rect(im, (5, 5, w - 5, h - 8), (250, 250, 246))
    rect(im, (8, 8, w - 8, 44), (160, 190, 220))
    blossom = Image.new("RGBA", im.size, (0, 0, 0, 0))
    for _ in range(26):  # the cherry tree behind them, out of focus
        x, y = rnd.uniform(34, 56), rnd.uniform(8, 20)
        ellipse(blossom, (int(x) - 3, int(y) - 3, int(x) + 3, int(y) + 3), rnd.choice([(246, 200, 214), (250, 216, 226), (236, 180, 198)]))
    rect(blossom, (45, 16, 47, 34), (90, 70, 60))
    im.alpha_composite(blossom.filter(ImageFilter.GaussianBlur(0.8)))
    rect(im, (8, 34, w - 8, 44), (170, 162, 150))
    for row, y in enumerate((24, 30, 37)):
        for k in range(8 - row % 2):
            x = 10 + k * 6 + (row % 2) * 3
            rect(im, (x, y - 5, x + 4, y - 3), rnd.choice([(30, 28, 34), (30, 28, 34), (30, 28, 34), (80, 52, 34)]))
            rect(im, (x, y - 3, x + 4, y), (232, 202, 178))
            rect(im, (x - 1, y, x + 5, y + 5), (26, 30, 52))
            rect(im, (x + 2, y, x + 3, y + 2), (40, 80, 170))
    fit_text(im, (8, 46, w - 8, 53), cls + "　四月", INK)
    return im


def month_calendar(seed):
    """行事予定: the month on one sheet, the festival ringed in red, the year's trips ruled across their days."""
    w = h = 64
    im = cork(w, h, seed)
    rect(im, (4, 3, w - 4, h - 4), (250, 250, 246))
    fit_text(im, (8, 4, w - 8, 11), "行事予定", INK)
    for k, ch in enumerate("月火水木金土日"):
        text(im, (8.5 + k * 7.8, 15), ch, 5, (200, 40, 40) if k >= 5 else INK)
    for day in range(1, 31):
        k = (day - 1) % 7
        row = (day - 1) // 7
        x, y = 8.5 + k * 7.8, 22 + row * 7.6
        if day == 6:
            ellipse(im, (int(x) - 4, int(y) - 4, int(x) + 4, int(y) + 4), (220, 60, 60))
        text(im, (x, y), str(day), 4.5, (255, 255, 255) if day == 6 else (200, 40, 40) if k >= 5 else (60, 60, 70))
    for day0, length, c in ((15, 4, (200, 60, 60)), (23, 2, (60, 150, 80))):
        k, row = (day0 - 1) % 7, (day0 - 1) // 7
        y = int(22 + row * 7.6 + 3)
        rect(im, (int(5 + k * 7.8), y, int(5 + (k + length) * 7.8), y + 1), c)
    return im


def class_wall():
    """Variants: 0-1 2-A's motto, 2-3 2-B's, 4 the cleaning rota, 5 the seating chart, 6 2-A's photo, 7 2-B's, 8 the month's events."""
    alu = plain(ALU, 3, 0.1, 2101, bev=False, edges=0.9)
    paper = plain(WASHI, 1, 0.0, 2102, bev=False)
    pictures = {}
    for k, (cls, words) in enumerate(MOTTOS):
        pic = motto_picture(cls, words, 2110 + k)
        pictures[2 * k] = pic.crop((0, 0, 64, 64))
        pictures[2 * k + 1] = pic.crop((64, 0, 128, 64))
    pictures[4] = rota_wheel(2120)
    pictures[5] = seating_chart(2121)
    pictures[6] = class_photo("２年Ａ組", 2122)
    pictures[7] = class_photo("２年Ｂ組", 2123)
    pictures[8] = month_calendar(2124)
    for v, pic in pictures.items():
        md = Model(DIR + "class_wall_%d" % v)

        def face(w, h, c=pic):
            return c.resize((w, h), Image.LANCZOS)
        if v < 4:
            # A strip of paper flat to the wall, the full width so the two halves meet.
            md.box([0, 0, 15.6], [16, 16, 16], {"north": F(face, "face", False, 4), "up": F(paper, "top"), "down": F(paper, "under")})
        else:
            md.box([1, 1, 15], [15, 15, 16], {"north": F(face, "face", False, 4), "up": F(alu, "top"), "down": F(alu, "under"),
                                            "east": F(alu, "side"), "west": F(alu, "side")})
        md.build()
    v = {}
    for d, rot in FACINGS:
        for i in range(16):
            e = {"model": "kokuhaku:block/" + DIR + "class_wall_%d" % min(i, len(pictures) - 1)}
            if rot:
                e["y"] = rot
            v["facing=%s,variant=%d" % (d, i)] = e
    write_json(ROOT + "blockstates/class_wall.json", {"variants": v})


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
    teacher_desk()
    cubby()
    sunoko()
    umbrella_stand()
    bicycle()
    shed_roof()
    outdoor_board()
    podium()
    banners()
    class_wall()
    print("done")
