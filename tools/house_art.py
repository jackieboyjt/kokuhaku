#!/usr/bin/env python3
"""
Paints the things on the town's houses, flats and shops, and writes their models and blockstates: outdoor air
conditioner units, gas meters, nameplates with their intercoms, mailboxes, drainpipes, door canopies, shop awnings,
shop signboards (kanban), noren, roller shutters and their boxes, window grilles and flower boxes, washing on
balcony poles, satellite dishes, TV aerials, flat door numbers, the mailbox wall at a block of flats, and the
kawara ridge tiles along the roofs.

Built the same way as tools/machine_art.py, whose painting helpers it uses: every model is boxes, each face painted
on its own and packed into an atlas, the faces that light up at night (the shop signs) into a second atlas ending in
_lit. Blocks with many variants (the signs, the nameplates) share one atlas between all their models, so the client
can find the lit sprite by the block's name.

Run from the project root:  python3 tools/house_art.py
"""
import math
import os
import random
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import machine_art as M  # noqa: E402
from machine_art import (F, DIRS, surface, bevel, shade_edges, rect, rrect, ellipse, text, fit_text, digits, cyl, glow,  # noqa: E402
                         plain, mul, mix, rgb, write_json, face_size, ROOT, PAD, FONT)

FACINGS = (("north", 0), ("east", 90), ("south", 180), ("west", 270))


# ------------------------------------------------------------------------------------------------ shared atlases

class Atlas:
    """Several models painted into one atlas (and one _lit atlas) named after the block."""

    def __init__(self, name):
        self.name = name
        self.models = []

    def model(self, name):
        m = M.Model(name)
        self.models.append(m)
        return m

    def build(self):
        sprites = {False: {}, True: {}}
        for m in self.models:
            for frm, to, faces, rot in m.elements:
                for d, f in faces.items():
                    if f is None:
                        continue
                    wu, hu = face_size(d, frm, to)
                    w, h = max(1, round(wu * f.density)), max(1, round(hu * f.density))
                    key = (f.key, w, h)
                    if key not in sprites[f.lit]:
                        img = f.paint(w, h)
                        assert img.size == (w, h), (m.name, f.key, img.size, (w, h))
                        sprites[f.lit][key] = img
        layout = {}
        for lit in (False, True):
            if sprites[lit]:
                layout[lit] = M.pack_atlas(sprites[lit], self.name + ("_lit" if lit else ""))
        for m in self.models:
            elems = []
            for frm, to, faces, rot in m.elements:
                e = {"from": [round(v, 4) for v in frm], "to": [round(v, 4) for v in to], "faces": {}}
                if rot:
                    e["rotation"] = rot
                for d, f in faces.items():
                    if f is None:
                        continue
                    wu, hu = face_size(d, frm, to)
                    w, h = max(1, round(wu * f.density)), max(1, round(hu * f.density))
                    size, rects = layout[f.lit]
                    x, y, ww, hh = rects[(f.key, w, h)]
                    s = 16 / size
                    fj = {"uv": [round(x * s, 4), round(y * s, 4), round((x + ww) * s, 4), round((y + hh) * s, 4)],
                          "texture": "#lit" if f.lit else "#body"}
                    if f.rotation:
                        fj["rotation"] = f.rotation
                    if f.lit:
                        fj["shade"] = False
                    e["faces"][d] = fj
                elems.append(e)
            textures = {"particle": "kokuhaku:block/" + self.name + ("" if False in layout else "_lit")}
            if False in layout:
                textures["body"] = "kokuhaku:block/" + self.name
            if True in layout:
                textures["lit"] = "kokuhaku:block/" + self.name + "_lit"
            write_json(ROOT + "models/block/" + m.name + ".json", {"textures": textures, "elements": elems})


def single(name):
    """One model, its own atlas."""
    a = Atlas(name)
    return a, a.model(name)


def all6(f):
    return {d: f for d in DIRS}


def sides(f, *skip):
    return {d: f for d in DIRS if d not in skip}


def state_facing(model, extra="", prefix=""):
    """Front on north in the model; turned for the other three."""
    return {prefix + "facing=" + d + extra: ({"model": model, "y": y} if y else {"model": model}) for d, y in FACINGS}


def blockstate(name, variants):
    write_json(ROOT + "blockstates/" + name + ".json", {"variants": variants})


def noise_img(w, h, c, noise=6, seed=1):
    return surface(w, h, c, noise, 0.0, seed)


# ------------------------------------------------------------------------------------------------ colours

IVORY = (226, 224, 214)
IVORY_D = (184, 182, 172)
STEEL = (150, 154, 160)
STEEL_D = (96, 100, 106)
DARK = (40, 42, 46)
GALV = (170, 174, 176)


# ------------------------------------------------------------------------------------------------ air conditioner

def ac_front(w, h):
    """The outdoor unit's face: the big round grille over the fan on the left, plain panel and label on the right."""
    im = surface(w, h, IVORY, noise=3, grad=0.1, seed=301)
    cx, cy = int(w * 0.36), h // 2
    r = int(min(w * 0.33, h * 0.44))
    # the hole, dark, with the fan's blades
    ellipse(im, (cx - r - 2, cy - r - 2, cx + r + 2, cy + r + 2), (196, 194, 184))
    ellipse(im, (cx - r, cy - r, cx + r, cy + r), (34, 36, 38))
    blades = Image.new("RGBA", (r * 8, r * 8), (0, 0, 0, 0))
    d = ImageDraw.Draw(blades)
    for k in range(3):
        a0 = k * 120
        d.pieslice([r * 0.6, r * 0.6, r * 7.4, r * 7.4], a0, a0 + 52, fill=(70, 74, 78, 255))
    d.ellipse([r * 3.2, r * 3.2, r * 4.8, r * 4.8], fill=(96, 100, 104, 255))
    im.alpha_composite(blades.resize((r * 2, r * 2), Image.LANCZOS), (cx - r, cy - r))
    # the guard: concentric rings and a cross
    g = Image.new("RGBA", (r * 8, r * 8), (0, 0, 0, 0))
    d = ImageDraw.Draw(g)
    for k in range(1, 6):
        rr = r * 4 * k / 5.6
        d.ellipse([r * 4 - rr, r * 4 - rr, r * 4 + rr, r * 4 + rr], outline=(150, 150, 146, 255), width=3)
    d.line([r * 4, 0, r * 4, r * 8], fill=(150, 150, 146, 255), width=3)
    d.line([0, r * 4, r * 8, r * 4], fill=(150, 150, 146, 255), width=3)
    im.alpha_composite(g.resize((r * 2, r * 2), Image.LANCZOS), (cx - r, cy - r))
    # the right panel: a label and the maker's name
    x0 = int(w * 0.74)
    rect(im, (x0, int(h * 0.18), w - 4, int(h * 0.3)), (200, 198, 190))
    text(im, ((x0 + w - 4) / 2, h * 0.24), "HEAT PUMP", 2.6, (90, 90, 90))
    rect(im, (x0 + 2, int(h * 0.7), w - 6, int(h * 0.76)), (120, 140, 170))
    # dirt run down from the top
    a = np.asarray(im).astype(np.float32)
    rnd = np.random.default_rng(302)
    streaks = rnd.random(w) < 0.12
    for x in np.nonzero(streaks)[0]:
        ln = int(rnd.uniform(0.1, 0.5) * h)
        a[:ln, x, :3] *= np.linspace(0.86, 1, ln)[:, None]
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    return shade_edges(bevel(im, 20, -30, 1), 0.88, 3)


def ac_side(w, h):
    im = surface(w, h, IVORY, noise=3, grad=0.1, seed=303)
    # vent louvres
    for y in range(4, h - 4, 3):
        rect(im, (3, y, w - 3, y + 1), (120, 120, 114))
    return shade_edges(bevel(im, 18, -26, 1), 0.88, 3)


def ac_top(w, h):
    im = surface(w, h, mul(IVORY, 0.96), noise=4, grad=0.0, seed=304)
    a = np.asarray(im).astype(np.float32)
    rnd = np.random.default_rng(305)
    a[..., :3] *= (0.9 + 0.1 * rnd.random((h, w, 1)))
    return shade_edges(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA"), 0.85, 3)


def ac_unit():
    atlas = Atlas("ac_unit")
    ivory = plain(IVORY, 3, 0.1, 306, bev=True, edges=0.9)
    rubber = plain((34, 34, 36), 3, 0.0, 307, bev=False, edges=0)
    tape = plain((222, 214, 190), 5, 0.0, 308, bev=False, edges=0, streak=0.6)
    duct = plain((214, 208, 192), 3, 0.08, 309, bev=True, edges=0.9)
    steel = plain(GALV, 4, 0.1, 310, bev=False, edges=0, streak=0.5)
    for name, lift in (("ac_unit", 0), ("ac_unit_bracket", 3.0)):
        m = atlas.model(name)
        y0, y1 = 1.2 + lift, 11.6 + lift
        if lift == 0:
            for x in (2, 12):
                m.box([x, 0, 9.4], [x + 2, 1.2, 15.4], sides(F(rubber, "foot"), "down"))
        else:
            # the brackets: an arm out from the wall under each end, a strut up to it
            for x in (2.2, 12.6):
                m.box([x, lift - 0.8, 8.6], [x + 1.2, lift, 16], sides(F(steel, "arm")))
                m.box([x, 0, 14.8], [x + 1.2, lift - 0.8, 16], sides(F(steel, "strut")))
                m.box([x + 0.1, 0.6, 12.4], [x + 1.1, lift - 0.8, 13.4], sides(F(steel, "brace")))
        m.box([1, y0, 9.6], [15, y1, 15.2], {"north": F(ac_front, "front", False, 8), "east": F(ac_side, "side", False, 8),
                                            "west": F(ac_side, "side", False, 8), "up": F(ac_top, "top", False, 8),
                                            "down": F(ivory, "under"), "south": F(ivory, "back")})
        # the pipes out of its right side, taped, into the wall through a beige cover
        m.box([15, y0 + 2, 11.5], [16, y0 + 3.4, 14.5], sides(F(tape, "pipe")))
        m.box([13.2, y1, 13.4], [15.6, 16, 16], sides(F(duct, "duct"), "south"))
    atlas.build()
    v = {}
    v.update(state_facing("kokuhaku:block/ac_unit", ",kind=0"))
    v.update(state_facing("kokuhaku:block/ac_unit_bracket", ",kind=1"))
    blockstate("ac_unit", v)


# ------------------------------------------------------------------------------------------------ gas meter

def meter_face(w, h):
    im = surface(w, h, (200, 202, 200), noise=3, grad=0.12, seed=321)
    rect(im, (2, 2, w - 2, 9), (238, 238, 232))
    fit_text(im, (3, 2, w - 3, 9), "ガスメーター", (40, 60, 120))
    # the window with its counter
    rect(im, (4, 12, w - 4, 26), (60, 66, 72))
    rect(im, (6, 15, w - 6, 23), (236, 236, 230))
    digits(im, 8, 17, "0473", (20, 20, 20))
    # the little red test button and a sticker
    ellipse(im, (w - 9, 30, w - 4, 35), (190, 40, 36))
    rect(im, (4, 30, w - 12, 36), (240, 220, 60))
    text(im, ((4 + w - 12) / 2, 33), "点検済", 3, (40, 40, 40))
    return shade_edges(bevel(im, 22, -30, 1), 0.86, 3)


def gas_meter():
    atlas, m = single("gas_meter")
    grey = plain((196, 198, 196), 3, 0.1, 322, bev=True, edges=0.9)
    pipe = plain((214, 180, 40), 4, 0.0, 323, bev=False, edges=0)
    pipe_d = plain((170, 140, 30), 3, 0.0, 324, bev=False, edges=0)
    m.box([4.5, 5, 11.5], [11.5, 13, 16], {"north": F(meter_face, "face", False, 8), "east": F(grey, "s"), "west": F(grey, "s"),
                                          "up": F(grey, "u"), "down": F(grey, "u")})
    # in from below, out to the top, along the wall
    m.box([5.5, 0, 13.6], [7, 5, 15.1], sides(F(pipe, "p"), "south", "up", "down"))
    m.box([9, 13, 13.6], [10.5, 16, 15.1], sides(F(pipe, "p"), "south", "up", "down"))
    m.box([5, 3.4, 13.1], [7.5, 4.2, 15.6], sides(F(pipe_d, "nut"), "south"))
    m.box([8.5, 13.6, 13.1], [11, 14.4, 15.6], sides(F(pipe_d, "nut"), "south"))
    atlas.build()
    v = state_facing("kokuhaku:block/gas_meter", ",kind=0")
    v.update(state_facing("kokuhaku:block/gas_meter", ",kind=1"))
    blockstate("gas_meter", v)


# ------------------------------------------------------------------------------------------------ nameplate and intercom

SURNAMES = ["佐藤", "山口", "松井", "森田", "中川", "石田", "杉山", "村田", "野口", "大塚", "平田", "千葉"]


def plate_face(name, style):
    def p(w, h):
        if style == 0:  # polished granite, the name cut in white
            im = surface(w, h, (52, 50, 54), noise=7, grad=0.1, seed=331)
            ink, rim = (236, 234, 228), (90, 88, 92)
        elif style == 1:  # hinoki board, brushed black
            im = surface(w, h, (204, 170, 120), noise=6, grad=0.08, seed=332, streak=0.8)
            ink, rim = (30, 24, 20), (150, 116, 76)
        else:  # white ceramic, blue lettering
            im = surface(w, h, (240, 240, 236), noise=2, grad=0.1, seed=333)
            ink, rim = (30, 60, 130), (180, 180, 176)
        rect(im, (0, 0, w, 1), rim)
        rect(im, (0, h - 1, w, h), mul(rim, 0.8))
        # written top to bottom
        n = len(name)
        for i, ch in enumerate(name):
            fit_text(im, (1, 2 + i * (h - 4) / n, w - 1, 2 + (i + 1) * (h - 4) / n), ch, ink)
        return bevel(im, 24, -30, 1)
    return p


def intercom_face(w, h):
    im = surface(w, h, (232, 232, 228), noise=2, grad=0.12, seed=334)
    # the camera, the speaker grille and the call button
    ellipse(im, (w // 2 - 3, 3, w // 2 + 3, 9), (30, 32, 36))
    ellipse(im, (w // 2 - 1, 5, w // 2 + 1, 7), (90, 110, 140))
    for y in range(12, 18, 2):
        rect(im, (w // 2 - 5, y, w // 2 + 5, y + 1), (120, 120, 120))
    rrect(im, (w // 2 - 5, h - 11, w // 2 + 5, h - 3), 2, (200, 200, 196), (140, 140, 140))
    ellipse(im, (w // 2 - 2, h - 9, w // 2 + 2, h - 5), (90, 150, 220))
    return shade_edges(bevel(im, 24, -30, 1), 0.86, 3)


def nameplate():
    atlas = Atlas("nameplate")
    grey = plain((216, 216, 212), 2, 0.1, 335, bev=False, edges=0.9)
    edge = [plain((60, 58, 62), 3, 0.0, 336, bev=False, edges=0), plain((170, 136, 92), 3, 0.0, 337, bev=False, edges=0),
            plain((226, 226, 222), 2, 0.0, 338, bev=False, edges=0)]
    v = {}
    for i, name in enumerate(SURNAMES):
        style = i % 3
        m = atlas.model("nameplate_%d" % i)
        m.box([6, 7.5, 15], [10, 15.5, 16], {"north": F(plate_face(name, style), "plate%d" % i, False, 8), "east": F(edge[style], "e%d" % style),
                                             "west": F(edge[style], "e%d" % style), "up": F(edge[style], "e%d" % style), "down": F(edge[style], "e%d" % style)})
        m.box([6.4, 0.6, 14.6], [9.6, 6, 16], {"north": F(intercom_face, "intercom", False, 8), "east": F(grey, "ig"), "west": F(grey, "ig"),
                                               "up": F(grey, "ig"), "down": F(grey, "ig")})
        v.update(state_facing("kokuhaku:block/nameplate_%d" % i, prefix="", extra=",kind=%d" % i))
    atlas.build()
    blockstate("nameplate", {k: v[k] for k in v})


# ------------------------------------------------------------------------------------------------ mailbox

def mailbox_face(c, ink, label):
    def p(w, h):
        im = surface(w, h, c, noise=3, grad=0.14, seed=341)
        # the slot under its flap
        rect(im, (4, 5, w - 4, 9), mul(c, 0.55))
        rect(im, (3, 4, w - 3, 5), mix(c, (255, 255, 255), 0.25))
        fit_text(im, (w * 0.25, 13, w * 0.75, 22), label, ink)
        # the lock
        ellipse(im, (w - 9, h - 9, w - 5, h - 5), mul(c, 0.6))
        return shade_edges(bevel(im, 26, -34, 1), 0.86, 3)
    return p


def mailbox():
    atlas = Atlas("mailbox")
    for name, c, ink, label in (("mailbox", (182, 186, 190), (90, 94, 100), "POST"), ("mailbox_dark", (70, 56, 46), (210, 190, 150), "郵便")):
        body = plain(c, 3, 0.12, 342, bev=True, edges=0.9)
        m = atlas.model(name)
        m.box([3.5, 3, 11.5], [12.5, 12, 16], {"north": F(mailbox_face(c, ink, label), "face_" + name, False, 8), "east": F(body, "s" + name),
                                              "west": F(body, "s" + name), "down": F(body, "s" + name)})
        m.box([3, 12, 11], [13, 13, 16], sides(F(plain(mul(c, 0.9), 3, 0.0, 343, bev=False), "lid" + name), "south"))
    atlas.build()
    v = {}
    v.update(state_facing("kokuhaku:block/mailbox", ",kind=0"))
    v.update(state_facing("kokuhaku:block/mailbox_dark", ",kind=1"))
    blockstate("mailbox", v)


# ------------------------------------------------------------------------------------------------ drainpipe

def drainpipe():
    atlas = Atlas("drainpipe")
    v = {}
    for dark, c in ((False, (196, 192, 180)), (True, (86, 70, 58))):
        k = "dark" if dark else "pale"
        p = plain(c, 3, 0.0, 351, bev=False, edges=0, streak=0.4)
        band = plain(mul(c, 0.8), 3, 0.0, 352, bev=False, edges=0)

        def pipe_box(m, y0, y1):
            m.box([6.8, y0, 12.6], [9.2, y1, 15], {"north": F(p, "p" + k), "east": F(p, "p" + k), "west": F(p, "p" + k)})

        def clamp(m, y):
            m.box([6.4, y, 12.2], [9.6, y + 0.8, 16], sides(F(band, "c" + k), "south"))

        m = atlas.model("drainpipe_" + k)
        pipe_box(m, 0, 16)
        clamp(m, 9)
        # the top: the gutter's collecting box under the eaves, and the bend back into the wall
        t = atlas.model("drainpipe_top_" + k)
        pipe_box(t, 0, 9)
        t.box([5.2, 9, 10.8], [10.8, 15, 16], sides(F(p, "box" + k), "south"))
        t.box([5, 14.4, 10.6], [11, 15.2, 16], sides(F(band, "c" + k), "south"))
        clamp(t, 3)
        # the foot: kicks out a little over a drain
        f = atlas.model("drainpipe_foot_" + k)
        pipe_box(f, 3.2, 16)
        f.box([6.8, 1, 10.6], [9.2, 3.2, 15], sides(F(p, "p" + k), "south"))
        f.box([5.5, 0, 9.6], [10.5, 0.6, 15.6], sides(F(plain((120, 120, 116), 4, 0.0, 353, bev=False), "drain"), "south"))
        clamp(f, 11)
        for part, model in (("pipe", "drainpipe_"), ("top", "drainpipe_top_"), ("foot", "drainpipe_foot_")):
            v.update(state_facing("kokuhaku:block/" + model + k, ",kind=%d,part=%d" % (int(dark), ("pipe", "top", "foot").index(part))))
    atlas.build()
    blockstate("drainpipe", v)


# ------------------------------------------------------------------------------------------------ door canopy

def tile_rows(base, seed, rows=4, horizontal=True):
    """Kawara seen from above: courses of tiles down the slope, each a row of rounded channels."""
    def p(w, h):
        im = surface(w, h, base, noise=4, grad=0.0, seed=seed)
        a = np.asarray(im).astype(np.float32)
        ww, hh = (w, h) if horizontal else (h, w)
        ys = np.arange(hh)[:, None]
        xs = np.arange(ww)[None, :]
        period = max(4, ww / 8)
        # channels across: light on the crowns, dark in the troughs
        f = 0.82 + 0.26 * (0.5 + 0.5 * np.cos(2 * math.pi * xs / period)) ** 1.5
        # each course overlaps the next, with a shadow line under it
        course = max(3, hh / rows)
        g = 1.0 - 0.28 * ((ys % course) < max(1, course * 0.14))
        g = g + 0.08 * ((ys % course) / course)
        m = (f * g)
        if not horizontal:
            m = m.T
        a[..., :3] *= m[..., None]
        return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    return p


def tile_ends(base, seed):
    """The rounded ends of a course of tiles, as seen at the eaves."""
    def p(w, h):
        im = surface(w, h, mul(base, 0.8), noise=4, grad=0.0, seed=seed)
        period = max(4, w / 8)
        n = int(w / period) + 1
        for i in range(n):
            x = i * period
            ellipse(im, (int(x - period * 0.45), int(h * 0.05), int(x + period * 0.45), int(h * 1.6)), mul(base, 1.05))
            ellipse(im, (int(x - period * 0.18), int(h * 0.4), int(x + period * 0.18), int(h * 1.2)), mul(base, 0.7))
        return im
    return p


def porch_roof():
    atlas = Atlas("porch_roof")
    v = {}
    # A flat concrete hood, white, with a drip edge.
    concrete = plain((222, 220, 212), 4, 0.06, 361, bev=True, edges=0.9)
    under = plain((198, 196, 188), 3, 0.0, 362, bev=False, edges=0.9)
    m = atlas.model("porch_roof_flat")
    m.box([0, 1, 1], [16, 3.5, 16], {"north": F(concrete, "fn"), "east": F(concrete, "fe"), "west": F(concrete, "fe"),
                                     "up": F(concrete, "fu"), "down": F(under, "fd")})
    m.box([0, 0.2, 1], [16, 1, 2], {"north": F(concrete, "drip"), "down": F(under, "dd"), "east": F(concrete, "de"), "west": F(concrete, "de")})
    # A little tiled roof on two dark brackets: grey kawara, stepped down to the eave.
    tile = (78, 84, 92)
    tiles = tile_rows(tile, 363, rows=2)
    ends = tile_ends(tile, 364)
    wood = plain((70, 50, 36), 4, 0.0, 365, bev=False, edges=0.9, streak=0.6)
    t = atlas.model("porch_roof_tiled")
    t.box([0, 3.5, 7], [16, 6, 16], {"up": F(tiles, "tu1", False, 8), "north": F(ends, "te", False, 8), "east": F(wood, "tse"),
                                     "west": F(wood, "tse"), "down": F(wood, "tud")})
    t.box([0, 1.2, 0.5], [16, 3.5, 7], {"up": F(tiles, "tu2", False, 8), "north": F(ends, "te", False, 8), "east": F(wood, "tse"),
                                        "west": F(wood, "tse"), "down": F(wood, "tud")})
    t.box([0, 0.2, 1.5], [16, 1.2, 15], {"down": F(wood, "board"), "north": F(wood, "bn"), "east": F(wood, "bn"), "west": F(wood, "bn")})
    for name, model in (("flat", "porch_roof_flat"), ("tiled", "porch_roof_tiled")):
        v.update(state_facing("kokuhaku:block/" + model, ",kind=%d" % ("flat", "tiled").index(name)))
    atlas.build()
    blockstate("porch_roof", v)


# ------------------------------------------------------------------------------------------------ awning

AWNINGS = [("red", (196, 40, 40)), ("green", (40, 120, 70)), ("blue", (40, 76, 150)), ("brown", (150, 90, 40))]


def stripes(c, seed, valance=False):
    def p(w, h):
        im = surface(w, h, (240, 238, 228), noise=3, grad=0.0, seed=seed)
        n = 8
        for i in range(n):
            if i % 2 == 0:
                rect(im, (int(i * w / n), 0, int((i + 1) * w / n), h), c)
        a = np.asarray(im).astype(np.float32)
        a[..., :3] *= (0.92 + 0.08 * np.random.default_rng(seed).random((h, w, 1)))
        im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
        if valance:
            # a scalloped hem
            d = ImageDraw.Draw(im)
            per = w / n
            for i in range(n):
                d.pieslice([i * per, h * 0.5, (i + 1) * per - 1, h * 1.5], 0, 180, fill=(0, 0, 0, 0))
            bg = Image.new("RGBA", (w, h), (20, 20, 20, 255))
            bg.alpha_composite(im)
            im = bg
        return im
    return p


def awning():
    atlas = Atlas("awning")
    v = {}
    frame = plain((60, 62, 66), 3, 0.0, 371, bev=False, edges=0)
    for i, (name, c) in enumerate(AWNINGS):
        m = atlas.model("awning_" + name)
        # the canvas, sloping out and down from the wall
        m.box([0, 15.4, 0], [16, 16, 16], {"up": F(stripes(c, 372 + i), "cu" + name, False, 4, 90), "down": F(stripes(mul(c, 0.8), 380 + i), "cd" + name, False, 4, 90),
                                           "east": F(frame, "fe"), "west": F(frame, "fe"), "north": F(frame, "fe")},
              rotation={"angle": 22.5, "axis": "x", "origin": [8, 16, 16]})
        # the valance hanging off the front
        m.box([0, 6.6, 0.4], [16, 10, 0.9], {"north": F(stripes(c, 390 + i, True), "v" + name, False, 8), "south": F(stripes(mul(c, 0.8), 394 + i, True), "vs" + name, False, 8),
                                            "east": F(frame, "fe"), "west": F(frame, "fe"), "down": F(frame, "fe")})
        # the arms
        m.box([0.2, 9.5, 0.6], [0.8, 10.1, 16], all6(F(frame, "arm")), rotation={"angle": 22.5, "axis": "x", "origin": [8, 16, 16]})
        v.update(state_facing("kokuhaku:block/awning_" + name, ",kind=%d" % i))
    atlas.build()
    blockstate("awning", v)


# ------------------------------------------------------------------------------------------------ shop signs

# Each: background, lettering, the big name, a small line under it, an emblem colour.
SHOPS = [
    ("ramen", (180, 30, 30), (255, 244, 220), "らーめん 一番", "RAMEN  ICHIBAN", (250, 200, 60)),
    ("soba", (30, 40, 70), (240, 230, 200), "手打 そば・うどん", "SOBA  UDON", (200, 160, 80)),
    ("cleaning", (240, 244, 248), (30, 90, 170), "クリーニング", "CLEANING  しらとり", (40, 150, 210)),
    ("pharmacy", (250, 250, 246), (30, 130, 70), "くすり 薬局", "PHARMACY", (220, 50, 50)),
    ("books", (40, 70, 50), (250, 246, 230), "本 鈴蘭堂書店", "BOOKS  SUZURANDO", (230, 200, 120)),
    ("grocer", (250, 220, 70), (40, 100, 40), "八百屋 やおたけ", "FRESH VEGETABLES", (220, 80, 40)),
    ("kissa", (90, 54, 36), (250, 232, 200), "喫茶 ひまわり", "COFFEE  HIMAWARI", (240, 190, 50)),
    ("liquor", (24, 24, 28), (240, 210, 120), "酒・たばこ 松屋", "SAKE  TOBACCO", (200, 40, 40)),
    ("barber", (240, 240, 240), (30, 40, 120), "理容 ヒラノ", "BARBER", (200, 30, 40)),
    ("photo", (250, 248, 240), (60, 60, 64), "写真館 光陽", "PHOTO STUDIO KOYO", (200, 160, 40)),
    ("laundry", (40, 120, 190), (255, 255, 255), "コインランドリー", "COIN LAUNDRY 24h", (250, 220, 60)),
    ("estate", (255, 255, 255), (200, 40, 40), "不動産 千知不動産", "REAL ESTATE  賃貸・売買", (40, 80, 160)),
    ("florist", (236, 246, 236), (200, 60, 110), "花 フラワーみどり", "FLOWER SHOP", (60, 150, 60)),
    ("bento", (236, 120, 30), (255, 255, 255), "お弁当 ほっと亭", "BENTO  TAKE OUT", (250, 240, 200)),
    ("sweets", (60, 40, 70), (240, 220, 240), "和菓子 月見堂", "WAGASHI  TSUKIMIDO", (220, 180, 220)),
    ("mart", (250, 250, 250), (20, 120, 70), "DAILY MART", "デイリーマート 24時間営業", (240, 130, 30)),
]
SIGN_W, SIGN_H = 3, 14  # blocks wide; pixels tall of the 16


def sign_art(shop):
    """The whole sign, three blocks wide, at 8 px a model unit: backlit acrylic in a metal frame."""
    key, bg, fg, name, sub, accent = shop
    w, h = 16 * SIGN_W * 8, SIGN_H * 8
    im = surface(w, h, bg, noise=2, grad=0.12, seed=401 + len(key))
    if key == "mart":
        # the convenience store's bands of colour
        rect(im, (0, int(h * 0.62), w, int(h * 0.74)), (240, 130, 30))
        rect(im, (0, int(h * 0.74), w, int(h * 0.86)), (20, 120, 70))
        fit_text(im, (w * 0.06, h * 0.08, w * 0.94, h * 0.58), name, fg)
        fit_text(im, (w * 0.2, h * 0.865, w * 0.8, h * 0.99), sub, (60, 60, 60))
    else:
        # an emblem at the left: a circle with the first character
        r = int(h * 0.36)
        cx, cy = int(h * 0.55), int(h * 0.5)
        ellipse(im, (cx - r, cy - r, cx + r, cy + r), accent)
        first = name.split(" ")[0][0] if name[0] not in "手お本花和不酒写理喫八く" else name[0]
        fit_text(im, (cx - r * 0.7, cy - r * 0.7, cx + r * 0.7, cy + r * 0.7), first, bg if sum(bg) < 600 else fg)
        fit_text(im, (h * 1.05, h * 0.1, w - h * 0.3, h * 0.7), name, fg, stroke=0.6, stroke_c=mul(fg, 0.7))
        fit_text(im, (h * 1.4, h * 0.72, w - h * 0.6, h * 0.93), sub, mix(fg, bg, 0.25))
    im = glow(im, 0.25, 2)
    return im


def sign_frame(w, h):
    im = surface(w, h, (176, 180, 184), noise=3, grad=0.1, seed=411, streak=0.5)
    return shade_edges(im, 0.8, 2)


def shop_sign():
    atlas = Atlas("shop_sign")
    frame = sign_frame
    v = {}
    for si, shop in enumerate(SHOPS):
        art = sign_art(shop)
        for seg in range(SIGN_W):
            def slice_(w, h, art=art, seg=seg):
                part = art.crop((seg * art.width // SIGN_W, 0, (seg + 1) * art.width // SIGN_W, art.height))
                return part.resize((w, h), Image.LANCZOS)
            m = atlas.model("shop_sign_%s_%d" % (shop[0], seg))
            faces = {"north": F(slice_, "face_%s_%d" % (shop[0], seg), True, 8), "up": F(frame, "fu"), "down": F(frame, "fu")}
            if seg == 0:
                faces["west"] = F(frame, "fs")
            if seg == SIGN_W - 1:
                faces["east"] = F(frame, "fs")
            m.box([0, 1, 13], [16, 15, 16], faces)
            # the frame's lip round the face
            m.box([0, 14.4, 12.4], [16, 15.4, 13], {"north": F(frame, "lip"), "up": F(frame, "lipu"), "down": F(frame, "lipu")})
            m.box([0, 0.6, 12.4], [16, 1.6, 13], {"north": F(frame, "lip"), "up": F(frame, "lipu"), "down": F(frame, "lipu")})
            v.update(state_facing("kokuhaku:block/shop_sign_%s_%d" % (shop[0], seg), ",part=%d,shop=%d" % (seg, si)))
    atlas.build()
    blockstate("shop_sign", v)


# ------------------------------------------------------------------------------------------------ noren

NOREN = [("navy", (30, 40, 80), (245, 245, 240), "そば"), ("red", (170, 30, 34), (250, 246, 236), "らーめん"),
         ("white", (240, 238, 230), (30, 30, 40), "営業中"), ("indigo", (40, 50, 110), (245, 245, 240), "ゆ"),
         ("brown", (110, 70, 40), (245, 236, 216), "和菓子"), ("green", (40, 90, 60), (245, 245, 236), "茶")]


def noren_panel(bg, fg, ch, seed, idx, n):
    def p(w, h):
        im = surface(w, h, bg, noise=4, grad=0.06, seed=seed + idx)
        # the cloth's weave and a fold shadow down each side
        a = np.asarray(im).astype(np.float32)
        xs = np.arange(w)[None, :]
        a[..., :3] *= (0.9 + 0.1 * np.sin(math.pi * (xs + 0.5) / w))[..., None]
        im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
        rect(im, (0, 0, w, 3), mul(bg, 0.7))
        if ch:
            fit_text(im, (w * 0.12, h * 0.2, w * 0.88, h * 0.72), ch, fg, stroke=0.4, stroke_c=fg)
        return im
    return p


def noren():
    atlas = Atlas("noren")
    rod = plain((90, 70, 50), 3, 0.0, 421, bev=False, edges=0, streak=0.6)
    v = {}
    for name, bg, fg, word in NOREN:
        m = atlas.model("noren_" + name)
        m.box([0, 15, 0.6], [16, 16, 1.6], all6(F(rod, "rod")))
        # What each panel says: a word of one character goes in the middle one.
        if len(word) == 1:
            chars = ["", word, ""]
        elif len(word) == 2:
            chars = list(word)
        elif len(word) == 3:
            chars = list(word)
        else:
            chars = [word[:2], word[2:]]
        n = len(chars)
        for i in range(n):
            x0 = 0.2 + i * 16 / n
            x1 = x0 + 16 / n - 0.4
            ch = chars[i]
            panel = noren_panel(bg, fg, ch, 430 + NOREN.index((name, bg, fg, word)) * 7, i, n)
            m.box([x0, 3.5, 1.0], [x1, 15, 1.4], {"north": F(panel, "pn_%s_%d" % (name, i), False, 8), "south": F(noren_panel(mul(bg, 0.85), fg, "", 450, i, n), "ps_" + name, False, 8),
                                                 "east": F(plain(mul(bg, 0.8), 2), "pe_" + name), "west": F(plain(mul(bg, 0.8), 2), "pe_" + name),
                                                 "down": F(plain(mul(bg, 0.8), 2), "pe_" + name)})
        v.update(state_facing("kokuhaku:block/noren_" + name, ",kind=%d" % NOREN.index((name, bg, fg, word))))
    atlas.build()
    blockstate("noren", v)


# ------------------------------------------------------------------------------------------------ roller shutters

def shutter_face(w, h, seed=441, graffiti=False):
    im = surface(w, h, (168, 172, 174), noise=3, grad=0.0, seed=seed, streak=0.3)
    a = np.asarray(im).astype(np.float32)
    ys = np.arange(h)
    rib = max(3, h // 12)
    prof = 0.84 + 0.22 * np.sin(math.pi * (ys % rib) / rib) ** 0.7
    a[..., :3] *= prof[:, None, None]
    # weathering: dirt rising from the bottom, rust here and there
    rnd = np.random.default_rng(seed)
    a[h * 2 // 3:, :, :3] *= np.linspace(1, 0.82, h - h * 2 // 3)[:, None, None]
    for _ in range(3):
        x, y = rnd.integers(0, w), rnd.integers(0, h)
        a[max(0, y - 1):y + 2, max(0, x - 6):x + 6, 0] *= 1.12
        a[max(0, y - 1):y + 2, max(0, x - 6):x + 6, 2] *= 0.8
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def shutters():
    atlas = Atlas("shutter")
    edge = plain((120, 124, 128), 3, 0.0, 442, bev=False, edges=0)
    box = plain((150, 154, 158), 3, 0.06, 443, bev=True, edges=0.9, streak=0.4)
    v = {}
    # the closed shutter: full height, flush to the opening
    m = atlas.model("shutter")
    m.box([0, 0, 12.5], [16, 16, 14.5], {"north": F(shutter_face, "face", False, 8), "south": F(edge, "back"), "east": F(edge, "e"), "west": F(edge, "e")})
    # the bottom slat, with its handle and keyhole
    b = atlas.model("shutter_bottom")

    def bottom(w, h):
        im = shutter_face(w, h, 444)
        rect(im, (0, h - 8, w, h - 4), (110, 112, 114))
        rrect(im, (w // 2 - 10, h - 20, w // 2 + 10, h - 14), 2, (70, 72, 74))
        ellipse(im, (w // 2 - 2, h - 13, w // 2 + 2, h - 9), (40, 40, 40))
        return im
    b.box([0, 0, 12.5], [16, 16, 14.5], {"north": F(bottom, "bface", False, 8), "south": F(edge, "back"), "east": F(edge, "e"), "west": F(edge, "e")})
    # the box the shutter rolls up into, above an opening
    c = atlas.model("shutter_box")

    def box_face(w, h):
        im = surface(w, h, (150, 154, 158), noise=3, grad=0.18, seed=445, streak=0.4)
        rect(im, (0, h - 2, w, h), (100, 104, 108))
        return shade_edges(bevel(im, 22, -30, 1), 0.88, 3)
    c.box([0, 6, 10.5], [16, 16, 16], {"north": F(box_face, "boxf", False, 8), "up": F(box, "bu"), "down": F(box, "bd"), "east": F(box, "be"), "west": F(box, "be")})
    v.update(state_facing("kokuhaku:block/shutter", ",kind=0"))
    v.update(state_facing("kokuhaku:block/shutter_bottom", ",kind=1"))
    v.update(state_facing("kokuhaku:block/shutter_box", ",kind=2"))
    atlas.build()
    blockstate("shutter", v)


# ------------------------------------------------------------------------------------------------ window things

def window_bits():
    atlas = Atlas("window_bits")
    alu = plain((196, 198, 200), 3, 0.0, 451, bev=False, edges=0, streak=0.6)
    alu_d = plain((150, 152, 156), 3, 0.0, 452, bev=False, edges=0)
    v = {}
    # A grille of aluminium bars over a small window (面格子).
    g = atlas.model("window_grille")
    g.box([0, 0.5, 13.4], [16, 1.6, 16], sides(F(alu, "rail"), "south"))
    g.box([0, 14.4, 13.4], [16, 15.5, 16], sides(F(alu, "rail"), "south"))
    for i in range(7):
        x = 1.2 + i * 2.25
        g.box([x, 1.6, 14], [x + 0.9, 14.4, 15], {"north": F(alu, "bar"), "east": F(alu_d, "bard"), "west": F(alu_d, "bard")})
    for x0 in (0, 15):
        g.box([x0, 0.5, 13.4], [x0 + 1, 15.5, 16], sides(F(alu, "post"), "south"))
    # A flower box on the sill under a window, geraniums and greenery spilling over.
    f = atlas.model("window_box")
    clay = plain((170, 96, 60), 4, 0.1, 453, bev=True, edges=0.9)

    def flowers(w, h):
        im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        rnd = random.Random(454)
        for _ in range(w * h // 6):
            x, y = rnd.randrange(w), rnd.randrange(h)
            c = rnd.choice([(46, 110, 40), (60, 130, 50), (36, 90, 34)])
            rect(im, (x, y, x + 2, y + 2), c)
        for _ in range(w // 3):
            x, y = rnd.randrange(w), rnd.randrange(max(1, h // 2))
            c = rnd.choice([(210, 40, 50), (230, 70, 90), (250, 250, 250), (220, 60, 140)])
            ellipse(im, (x - 2, y - 2, x + 2, y + 2), c)
        bg = Image.new("RGBA", (w, h), (40, 80, 34, 255))
        bg.alpha_composite(im)
        return bg
    f.box([1, 0, 11.5], [15, 3.5, 16], {"north": F(clay, "fb"), "east": F(clay, "fs"), "west": F(clay, "fs"), "down": F(clay, "fd")})
    f.box([1.4, 3.5, 12], [14.6, 6.5, 15.6], {"north": F(flowers, "fl", False, 8), "up": F(flowers, "flu", False, 8),
                                              "east": F(flowers, "fls", False, 8), "west": F(flowers, "fls", False, 8)})
    # The sill on its own: a white ledge.
    s = atlas.model("window_sill")
    s.box([0, 14, 13], [16, 16, 16], sides(F(plain((214, 214, 208), 3, 0.0, 455, bev=True, edges=0.9), "sill"), "south"))
    for name in ("window_grille", "window_box", "window_sill"):
        v.update(state_facing("kokuhaku:block/" + name, ",kind=%d" % ("window_grille", "window_box", "window_sill").index(name)))
    atlas.build()
    blockstate("window_bits", v)


# ------------------------------------------------------------------------------------------------ washing

def laundry():
    atlas = Atlas("laundry")
    pole = plain((200, 202, 206), 3, 0.0, 461, bev=False, edges=0, streak=0.6)
    v = {}
    sets = [
        [("shirt", (240, 240, 236)), ("towel", (90, 150, 210)), ("shirt", (210, 80, 70)), ("sock", (40, 40, 44))],
        [("towel", (240, 200, 70)), ("shirt", (60, 90, 150)), ("towel", (240, 240, 236)), ("shirt", (110, 160, 90))],
        [("futon", (220, 120, 140))],
        [("futon", (90, 120, 180))],
    ]
    for si, items in enumerate(sets):
        m = atlas.model("laundry_%d" % si)
        m.box([0, 14, 7.4], [16, 14.8, 8.2], all6(F(pole, "pole")))
        if items[0][0] == "futon":
            c = items[0][1]

            def futon_face(w, h, c=c, seed=470 + si):
                im = surface(w, h, c, noise=4, grad=0.08, seed=seed)
                # quilting
                for x in range(0, w, 12):
                    rect(im, (x, 0, x + 1, h), mul(c, 0.85))
                for y in range(0, h, 12):
                    rect(im, (0, y, w, y + 1), mul(c, 0.85))
                return im
            fp = plain(mul(c, 0.9), 3, 0.0, 480 + si)
            # folded over the pole: a long side and a short side
            m.box([0.5, 2, 6.4], [15.5, 14.6, 7.4], {"north": F(futon_face, "fn%d" % si, False, 8), "east": F(fp, "fe%d" % si), "west": F(fp, "fe%d" % si),
                                                     "down": F(fp, "fe%d" % si)})
            m.box([0.5, 6, 8.2], [15.5, 14.6, 9.2], {"south": F(futon_face, "fn%d" % si, False, 8), "east": F(fp, "fe%d" % si), "west": F(fp, "fe%d" % si),
                                                     "down": F(fp, "fe%d" % si)})
            m.box([0.5, 14.6, 6.4], [15.5, 15.6, 9.2], {"up": F(fp, "fu%d" % si), "east": F(fp, "fe%d" % si), "west": F(fp, "fe%d" % si)})
        else:
            x = 0.6
            for kind, c in items:
                cl = plain(c, 3, 0.05, 490 + int(x * 3), bev=False, edges=0.9)
                hanger = plain((60, 60, 64), 2)
                if kind == "shirt":
                    m.box([x, 7, 7.3], [x + 3.4, 13, 8.3], {"north": F(cl, "s" + str(c)), "south": F(cl, "s" + str(c)), "east": F(cl, "e" + str(c)),
                                                          "west": F(cl, "e" + str(c)), "down": F(cl, "e" + str(c))})
                    m.box([x - 0.6, 10.5, 7.3], [x + 4, 13, 8.3], {"north": F(cl, "a" + str(c)), "south": F(cl, "a" + str(c)), "down": F(cl, "e" + str(c)),
                                                                 "east": F(cl, "e" + str(c)), "west": F(cl, "e" + str(c))})
                    m.box([x + 1.5, 13, 7.6], [x + 1.9, 14, 8.0], all6(F(hanger, "h")))
                    x += 4.6
                elif kind == "towel":
                    m.box([x, 8, 7.4], [x + 3, 14, 8.2], {"north": F(cl, "t" + str(c)), "south": F(cl, "t" + str(c)), "east": F(cl, "e" + str(c)),
                                                        "west": F(cl, "e" + str(c)), "down": F(cl, "e" + str(c))})
                    x += 3.6
                else:
                    for k in range(2):
                        m.box([x, 10.5, 7.5], [x + 1, 14, 8.1], sides(F(cl, "k" + str(c))))
                        x += 1.4
        v.update(state_facing("kokuhaku:block/laundry_%d" % si, ",kind=%d" % si))
    atlas.build()
    blockstate("laundry", v)


# ------------------------------------------------------------------------------------------------ aerials

def aerials():
    atlas = Atlas("aerial")
    alu = plain((206, 208, 212), 3, 0.0, 501, bev=False, edges=0, streak=0.6)
    dark = plain((80, 82, 86), 3, 0.0, 502, bev=False, edges=0)
    v = {}
    # A satellite dish on its arm, off a wall or a railing, looking up and away.
    d = atlas.model("satellite_dish")

    def dish_face(w, h):
        im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        ellipse(im, (0, 0, w, h), (232, 232, 228))
        ellipse(im, (w // 4, h // 4, w * 3 // 4, h * 3 // 4), (222, 222, 218))
        bg = Image.new("RGBA", (w, h), (232, 232, 228, 255))
        bg.alpha_composite(im)
        fit_text(bg, (w * 0.3, h * 0.7, w * 0.7, h * 0.85), "BS", (150, 150, 150))
        return bg
    d.box([3, 3, 6], [13, 13, 7.2], {"north": F(dish_face, "dish", False, 8), "south": F(plain((200, 200, 196), 2), "db"),
                                     "east": F(alu, "de"), "west": F(alu, "de"), "up": F(alu, "de"), "down": F(alu, "de")},
          rotation={"angle": -22.5, "axis": "x", "origin": [8, 8, 7]})
    d.box([7.5, 4.5, 7], [8.5, 5.5, 16], all6(F(alu, "arm")))
    d.box([7.6, 7.5, 1.5], [8.4, 8.3, 7], all6(F(alu, "feed")), rotation={"angle": -22.5, "axis": "x", "origin": [8, 8, 7]})
    d.box([7, 7, 0.8], [9, 9, 2], all6(F(dark, "lnb")), rotation={"angle": -22.5, "axis": "x", "origin": [8, 8, 7]})
    d.box([6, 3, 15], [10, 7, 16], sides(F(alu, "mount"), "south"))
    v.update(state_facing("kokuhaku:block/satellite_dish", ",kind=0"))
    # A TV aerial on its mast: the boom with its rods, and a smaller one under it.
    a = atlas.model("tv_aerial")
    a.box([7.5, 0, 7.5], [8.5, 16, 8.5], all6(F(alu, "mast")))
    a.box([0.5, 13, 7.6], [15.5, 13.8, 8.4], all6(F(alu, "boom")))
    for i in range(8):
        x = 1 + i * 2
        ln = 3.2 - i * 0.18
        a.box([x, 13.1, 8 - ln], [x + 0.5, 13.7, 8 + ln], all6(F(alu, "rod")))
    a.box([3, 8, 7.6], [13, 8.7, 8.4], all6(F(alu, "boom")))
    for i in range(5):
        x = 3.5 + i * 2
        a.box([x, 8.1, 5.6], [x + 0.5, 8.6, 10.4], all6(F(alu, "rod")))
    a.box([6.5, 0, 6.5], [9.5, 0.6, 9.5], all6(F(dark, "foot")))
    v.update(state_facing("kokuhaku:block/tv_aerial", ",kind=1"))
    lo = atlas.model("tv_aerial_low")
    for frm, to, faces, rot in a.elements:
        lo.box([frm[0], frm[1] - 8, frm[2]], [to[0], to[1] - 8, to[2]], faces, rot)
    v.update(state_facing("kokuhaku:block/tv_aerial_low", ",kind=2"))
    atlas.build()
    blockstate("aerial", v)


# ------------------------------------------------------------------------------------------------ flats

def room_plate(n):
    def p(w, h):
        im = surface(w, h, (236, 234, 226), noise=2, grad=0.1, seed=511)
        fit_text(im, (2, 1, w - 2, h - 1), n, (30, 34, 40))
        return bevel(im, 20, -28, 1)
    return p


ROOMS = ["101", "102", "103", "104", "105", "106", "107", "108", "201", "202", "203", "204", "205", "206", "207", "208"]


def flats():
    atlas = Atlas("room_plate")
    edge = plain((180, 178, 170), 2, 0.0, 512, bev=False, edges=0)
    v = {}
    for i, n in enumerate(ROOMS):
        m = atlas.model("room_plate_%d" % i)
        m.box([5, 10, 15.2], [11, 13, 16], {"north": F(room_plate(n), "n" + n, False, 8), "east": F(edge, "e"), "west": F(edge, "e"), "up": F(edge, "e"), "down": F(edge, "e")})
        v.update(state_facing("kokuhaku:block/room_plate_%d" % i, ",kind=%d" % i))
    atlas.build()
    blockstate("room_plate", v)

    # The wall of mailboxes in the entrance: two rows of three little doors, numbered.
    atlas = Atlas("mail_bank")
    body = plain((176, 180, 186), 3, 0.08, 521, bev=True, edges=0.9, streak=0.3)
    v = {}
    for k in range(2):
        def face(w, h, k=k):
            im = surface(w, h, (176, 180, 186), noise=2, grad=0.06, seed=522 + k, streak=0.3)
            for r in range(2):
                for c in range(3):
                    x0, y0 = 2 + c * (w - 4) // 3, 2 + r * (h - 4) // 2
                    x1, y1 = x0 + (w - 4) // 3 - 2, y0 + (h - 4) // 2 - 2
                    rect(im, (x0, y0, x1, y1), (196, 200, 206), (120, 124, 130))
                    rect(im, (x0 + 3, y0 + 4, x1 - 3, y0 + 7), (60, 62, 66))
                    rect(im, (x0 + 3, y1 - 9, x0 + 15, y1 - 3), (250, 250, 246))
                    digits(im, x0 + 4, y1 - 8, "%d0%d" % (2 - r if k == 0 else 4 - r, c + 1 + (3 * k if False else 0)), (30, 30, 30))
                    ellipse(im, (x1 - 6, y1 - 7, x1 - 3, y1 - 4), (90, 90, 90))
            return bevel(im, 22, -30, 1)
        m = atlas.model("mail_bank_%d" % k)
        m.box([0.5, 0, 8], [15.5, 15, 16], {"north": F(face, "f%d" % k, False, 8), "east": F(body, "s"), "west": F(body, "s"), "up": F(body, "u"), "down": F(body, "u")})
        v.update(state_facing("kokuhaku:block/mail_bank_%d" % k, ",kind=%d" % k))
    atlas.build()
    blockstate("mail_bank", v)


# ------------------------------------------------------------------------------------------------ ridge tiles

def ridge():
    """Kawara ridge caps: the stacked course along the top of a roof, round tiles laid end to end on it."""
    atlas = Atlas("roof_ridge")
    v = {}
    for name, base in (("grey", (78, 84, 92)), ("blue", (56, 70, 96)), ("brown", (110, 70, 50))):
        tile = plain(base, 5, 0.05, 531, bev=False, edges=0.9)
        roll = plain(mul(base, 1.12), 5, 0.05, 532, bev=False, edges=0.9)

        def rollside(w, h, base=base):
            im = surface(w, h, mul(base, 1.1), noise=5, grad=0.0, seed=533)
            per = max(4, w // 4)
            for x in range(0, w, per):
                rect(im, (x, 0, x + 1, h), mul(base, 0.7))
            a = np.asarray(im).astype(np.float32)
            a[..., :3] *= (0.75 + 0.35 * np.sin(math.pi * (np.arange(h) + 0.5) / h))[:, None, None]
            return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")

        def end(w, h, base=base):
            im = surface(w, h, mul(base, 0.9), noise=4, grad=0.0, seed=534)
            ellipse(im, (w // 4, 0, w * 3 // 4, h), mul(base, 1.1))
            ellipse(im, (w * 3 // 8, h // 4, w * 5 // 8, h * 3 // 4), mul(base, 0.75))
            return im
        for low in (False, True):
            ridge_model(atlas, name, low, tile, rollside, end)
        k = ("grey", "blue", "brown").index(name)
        for low in (0, 1):
            suffix = "_low" if low else ""
            v["axis=x,kind=%d" % (k + 3 * low)] = {"model": "kokuhaku:block/roof_ridge_" + name + suffix}
            v["axis=z,kind=%d" % (k + 3 * low)] = {"model": "kokuhaku:block/roof_ridge_" + name + suffix, "y": 90}
    atlas.build()
    blockstate("roof_ridge", v)


def ridge_model(atlas, name, low, tile, rollside, end):
    d = -8 if low else 0
    if True:
        m = atlas.model("roof_ridge_" + name + ("_low" if low else ""))
        # the stacked flat tiles (noshi), wider at the bottom, then the round cap along the top
        m.box([0, 0 + d, 3], [16, 2.5 + d, 13], {"up": F(tile, "nu" + name), "north": F(tile, "nn" + name), "south": F(tile, "nn" + name),
                                         "east": F(tile, "ne" + name), "west": F(tile, "ne" + name), "down": F(tile, "nu" + name)})
        m.box([0, 2.5 + d, 4], [16, 4.5 + d, 12], {"up": F(tile, "nu2" + name), "north": F(tile, "nn" + name), "south": F(tile, "nn" + name),
                                           "east": F(tile, "ne" + name), "west": F(tile, "ne" + name)})
        m.box([0, 4.5 + d, 5.5], [16, 8 + d, 10.5], {"up": F(rollside, "ru" + name, False, 8), "north": F(rollside, "rs" + name, False, 8),
                                             "south": F(rollside, "rs" + name, False, 8), "east": F(end, "re" + name, False, 8),
                                             "west": F(end, "re" + name, False, 8)})
        # Laid along x in the model; along z turned a quarter.


KAWARA = (("grey", (78, 84, 92)), ("blue", (56, 70, 96)), ("brown", (110, 70, 50)))


def kawara():
    """The roof itself: kawara courses in half-block steps, the slope running down to the north in the model."""
    atlas = Atlas("kawara")
    v = {}
    wood = plain((84, 62, 44), 4, 0.0, 541, bev=False, edges=0.9, streak=0.6)

    def soffit(w, h):
        im = surface(w, h, (92, 68, 48), noise=4, grad=0.0, seed=542)
        per = max(3, w // 4)
        for x in range(per // 2, w, per):
            rect(im, (x, 0, x + max(1, per // 3), h), (60, 44, 32))
        return im
    for k, (name, base) in enumerate(KAWARA):
        tiles = tile_rows(base, 543 + k, rows=2)
        ends = tile_ends(base, 546 + k)
        side = tile_rows(mul(base, 0.85), 549 + k, rows=2, horizontal=False)
        under = plain(mul(base, 0.6), 3, 0.0, 552 + k, bev=False, edges=0.9)
        h = atlas.model("kawara_" + name + "_half")
        h.box([0, 0, 0], [16, 8, 16], {"up": F(tiles, "u" + name, False, 8), "north": F(ends, "e" + name, False, 8),
                                       "south": F(side, "s" + name), "east": F(side, "s" + name), "west": F(side, "s" + name),
                                       "down": F(under, "d" + name)})
        f = atlas.model("kawara_" + name + "_full")
        f.box([0, 0, 0], [16, 16, 16], {"up": F(tiles, "u" + name, False, 8), "north": F(ends, "E" + name, False, 8),
                                        "south": F(side, "S" + name), "east": F(side, "S" + name), "west": F(side, "S" + name),
                                        "down": F(under, "d" + name)})
        e = atlas.model("kawara_" + name + "_eave")
        e.box([0, 4, 0], [16, 8, 16], {"up": F(tiles, "u" + name, False, 8), "north": F(ends, "n" + name, False, 8),
                                       "south": F(side, "t" + name), "east": F(side, "t" + name), "west": F(side, "t" + name),
                                       "down": F(soffit, "soffit")})
        # the fascia board under the tile ends
        e.box([0, 2.5, 0.5], [16, 4, 2], {"north": F(wood, "fn"), "down": F(wood, "fd"), "east": F(wood, "fe"), "west": F(wood, "fe")})
        for s, shape in enumerate(("half", "full", "eave")):
            v.update(state_facing("kokuhaku:block/kawara_%s_%s" % (name, shape), ",kind=%d,shape=%d" % (k, s)))
    atlas.build()
    blockstate("kawara", v)


if __name__ == "__main__":
    os.makedirs(ROOT + "textures/block", exist_ok=True)
    ac_unit()
    gas_meter()
    nameplate()
    mailbox()
    drainpipe()
    porch_roof()
    awning()
    shop_sign()
    noren()
    shutters()
    window_bits()
    laundry()
    aerials()
    flats()
    ridge()
    kawara()
    print("done")
