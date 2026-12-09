#!/usr/bin/env python3
"""
Paints the substation and the town's lights, and writes their models and blockstates: the transformers' tanks,
radiators and bushings, post insulators and busbars, the galvanised lattice of the gantries, the chain-link fence and
the signs wired to it, the outdoor breaker cabinets, the switchboard and its meters in the control hut, the yard's
floodlights, the wall switch with its dimmer; and the dark versions of the lights the town's map is lit with (its
ceiling panels, glass lamps, paper lamps, street lamps and lanterns), for when they're off.

Built on tools/machine_art.py: every model is boxes, each face painted on its own and packed into an atlas, the faces
that glow into a second atlas ending in _lit, which the client draws full bright while the thing is switched on.

Run from the project root:  python3 tools/power_art.py
"""
import json
import math
import os
import random
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import machine_art as ma  # noqa: E402
from machine_art import (F, Model, ROOT, bevel, cyl, ellipse, fit_text, glow, mix, mul, plain, rect, rgb, rrect,  # noqa: E402
                         shade_edges, surface, text, write_json)

SHOTA = "src/main/resources/resourcepacks/shota/assets/minecraft/"
DIRS = ma.DIRS
TEX = ROOT + "textures/block/"


def all6(f):
    return {d: f for d in DIRS}


def sides(f, top=None, bottom=None):
    out = {d: f for d in ("north", "south", "east", "west")}
    if top:
        out["up"] = top
    if bottom:
        out["down"] = bottom
    return out


def save(im, name):
    im.save(TEX + name + ".png")


def model(name, obj):
    write_json(ROOT + "models/block/" + name + ".json", obj)


def state(name, variants=None, multipart=None):
    write_json(ROOT + "blockstates/" + name + ".json", {"variants": variants} if variants is not None else {"multipart": multipart})


def facings(key_extra, model_name, x=0):
    out = {}
    for d, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        v = {"model": model_name}
        if y:
            v["y"] = y
        if x:
            v["x"] = x
        out["facing=" + d + key_extra] = v
    return out


# ================================================================================================ colours

GALV = (168, 173, 176)        # galvanised steel
GALV_D = (118, 123, 127)
TANK = (164, 172, 166)        # the transformers' grey-green
TANK_D = (118, 126, 120)
PORCELAIN = (122, 58, 32)     # brown glazed porcelain
PANEL = (178, 186, 176)       # switchboard grey-green
CABINET = (150, 156, 154)


def metal(c, seed, streak=0.6, edges=0.88, bev=True, noise=4):
    return plain(c, noise, 0.1, seed, bev=bev, edges=edges, streak=streak)


def glaze(c, seed):
    """Glazed porcelain: dark, with a wet highlight running down it."""
    def p(w, h):
        im = surface(w, h, c, noise=3, grad=0.18, seed=seed)
        a = np.asarray(im).astype(np.float32).copy()
        for i in range(w):
            t = (i + 0.5) / w
            f = 0.62 + 0.38 * math.sin(math.pi * t) ** 0.6 + 0.5 * math.exp(-((t - 0.3) / 0.1) ** 2)
            a[:, i, :3] *= f
        return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    return p


# ================================================================================================ the transformer

def tank_textures():
    """The tank's sides: corrugated steel in the grey-green they paint them, a flange round the top with its bolts,
    weathering down from the seams. The lid: a plate with a ring of bolts and a lifting lug."""
    s = 64
    im = surface(s, s, TANK, noise=4, grad=0.08, seed=301, streak=0.5)
    a = np.asarray(im).astype(np.float32).copy()
    # corrugations: a rounded fin every 8px
    for x in range(s):
        t = (x % 8) / 8
        a[:, x, :3] *= 0.86 + 0.24 * math.sin(math.pi * t) ** 2
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    rect(im, (0, 0, s, 5), mul(TANK, 0.95))
    rect(im, (0, 5, s, 6), mul(TANK, 0.6))
    for x in range(3, s, 8):
        ellipse(im, (x, 1, x + 3, 4), mul(TANK, 0.55))
        ellipse(im, (x + 1, 1, x + 2, 2), mix(TANK, (255, 255, 255), 0.4))
    # rust streaks under the flange
    rnd = random.Random(302)
    for _ in range(9):
        x = rnd.randrange(s)
        ln = rnd.randrange(6, 28)
        for y in range(6, 6 + ln):
            px = im.getpixel((x, y))
            k = 1 - (y - 6) / ln
            im.putpixel((x, y), rgb(mix(px, (120, 80, 50), 0.35 * k)))
    save(im, "transformer_tank")
    top = surface(s, s, mul(TANK, 1.04), noise=3, grad=0.04, seed=303)
    top = shade_edges(top, 0.8, 6)
    for i in range(16):
        ang = i / 16 * 2 * math.pi
        x, y = 32 + 27 * math.cos(ang), 32 + 27 * math.sin(ang)
        ellipse(top, (int(x) - 1, int(y) - 1, int(x) + 2, int(y) + 2), mul(TANK, 0.5))
    rect(top, (26, 26, 38, 38), mul(TANK, 0.8))
    rect(top, (29, 22, 35, 26), mul(TANK, 0.6))
    rect(top, (29, 38, 35, 42), mul(TANK, 0.6))
    save(top, "transformer_tank_top")
    model("transformer_tank", {"parent": "minecraft:block/cube_bottom_top", "textures": {
        "side": "kokuhaku:block/transformer_tank", "top": "kokuhaku:block/transformer_tank_top", "bottom": "kokuhaku:block/transformer_tank_top"}})
    state("transformer_tank", {"": {"model": "kokuhaku:block/transformer_tank"}})


def nameplate(w, h):
    """The tank's nameplate and the warning beside it."""
    im = surface(w, h, (210, 212, 206), noise=2, grad=0.05, seed=311)
    rect(im, (0, 0, w, h), (40, 40, 40))
    rect(im, (1, 1, w - 1, h - 1), (222, 222, 214))
    fit_text(im, (2, 1, w - 2, h // 3), "変圧器 No.2", (20, 20, 20))
    for i in range(3):
        rect(im, (3, h // 3 + 2 + i * 4, w - 3, h // 3 + 3 + i * 4), (110, 110, 110))
    fit_text(im, (2, h - h // 4 - 1, w - 2, h - 1), "66kV / 6.6kV", (20, 20, 20))
    return im


def tank_front():
    """A tank block with its nameplate, for the end that faces the yard."""
    m = Model("transformer_plate")
    tank = F(lambda w, h: Image.open(TEX + "transformer_tank.png").convert("RGBA").resize((w, h), Image.NEAREST), "tank")
    lid = F(lambda w, h: Image.open(TEX + "transformer_tank_top.png").convert("RGBA").resize((w, h), Image.NEAREST), "lid")
    m.box([0, 0, 0], [16, 16, 16], {"north": tank, "south": tank, "east": tank, "west": tank, "up": lid, "down": lid})
    m.box([3, 5, -0.5], [13, 12, 0], {"north": F(nameplate, "plate", False, 8), "east": F(plain((60, 60, 60)), "pe"),
                                      "west": F(plain((60, 60, 60)), "pe"), "up": F(plain((60, 60, 60)), "pe"), "down": F(plain((60, 60, 60)), "pe")})
    m.build()
    state("transformer_plate", facings("", "kokuhaku:block/transformer_plate"))


def radiator():
    """A bank of cooling fins off the tank's side: thin pressed-steel panels between a header pipe at the top and one
    at the foot, nearly two blocks high. Faces north; its back goes against the tank."""
    m = Model("radiator")
    fin = metal(TANK, 321, streak=0.8, edges=0.9)
    pipe = F(metal(TANK_D, 322, bev=False), "pipe")
    for y0 in (1, 25):
        m.box([0.5, y0, 6], [15.5, y0 + 2.5, 8.5], all6(pipe))
        # into the tank
        for x in (3, 13):
            m.box([x - 1, y0 + 0.25, 8.5], [x + 1, y0 + 2.25, 16], sides(pipe, pipe, pipe))
    for k in range(7):
        x = 1.2 + k * 2.2
        m.box([x, 3.5, 1], [x + 0.8, 25, 14], all6(F(fin, "fin")))
    m.build()
    state("radiator", facings("", "kokuhaku:block/radiator"))


def sheds(m, x0, x1, y0, y1, step, core, disc, c, key, rot=True):
    """A porcelain insulator's sheds: a core with a disc every step, each disc doubled at 45 degrees so it reads round."""
    gl = F(glaze(c, 331), key)
    glt = F(plain(mul(c, 1.1), 3, 0.0, 332, bev=False, edges=0), key + "t")
    cx = (x0 + x1) / 2
    m.box([cx - core, y0, cx - core], [cx + core, y1, cx + core], sides(gl))
    y = y0 + 0.5
    while y + 1 <= y1:
        for r in ((None,) + (({"angle": 45, "axis": "y", "origin": [cx, y, cx]},) if rot else ())):
            m.box([cx - disc, y, cx - disc], [cx + disc, y + 1, cx + disc], {**sides(gl), "up": glt, "down": glt}, r)
        y += step


def bushing():
    """A high-voltage bushing on the transformer's lid: a steel flange, brown porcelain sheds nearly two blocks tall,
    and the terminal on top."""
    m = Model("bushing")
    steel = F(metal(GALV, 341), "steel")
    m.box([4.5, 0, 4.5], [11.5, 2, 11.5], all6(steel))
    m.box([5.5, 2, 5.5], [10.5, 4, 10.5], all6(steel))
    sheds(m, 0, 16, 4, 26, 2.2, 1.6, 3.0, PORCELAIN, "por")
    m.box([6, 26, 6], [10, 28, 10], all6(steel))
    m.box([7.25, 28, 7.25], [8.75, 31.5, 8.75], all6(F(metal((150, 120, 80), 342), "term")))
    m.build()
    state("bushing", {"": {"model": "kokuhaku:block/bushing"}})


def conservator():
    """The oil conservator: a drum on its side up on a bracket over the tank."""
    m = Model("conservator")
    body = F(metal(TANK, 351, streak=0.3), "drum")
    end = F(metal(mul(TANK, 0.92), 352), "end")
    for r in (None, {"angle": 45, "axis": "x", "origin": [8, 9, 8]}):
        m.box([0, 5, 4.5], [16, 13, 11.5], {"north": body, "south": body, "up": body, "down": body, "east": end, "west": end}, r)
    m.box([3, 0, 7], [4.5, 6, 9], all6(F(metal(TANK_D, 353, bev=False), "leg")))
    m.box([11.5, 0, 7], [13, 6, 9], all6(F(metal(TANK_D, 353, bev=False), "leg")))
    m.build()
    write_json(ROOT + "blockstates/conservator.json", {"variants": {"axis=x": {"model": "kokuhaku:block/conservator"}, "axis=z": {"model": "kokuhaku:block/conservator", "y": 90}}})


def insulator():
    """A post insulator on its galvanised stand, a little under two blocks: what the busbars run along. Hanging, it's
    a string from a gantry's beam instead, the same sheds upside down."""
    m = Model("insulator")
    steel = F(metal(GALV, 361), "steel")
    m.box([5, 0, 5], [11, 1, 11], all6(steel))
    m.box([6.5, 1, 6.5], [9.5, 12, 9.5], all6(F(metal(GALV, 362, bev=False), "pipe")))
    m.box([6, 12, 6], [10, 13, 10], all6(steel))
    sheds(m, 0, 16, 13, 27, 2.0, 1.3, 2.6, (210, 212, 214), "por")
    m.box([6.5, 27, 6.5], [9.5, 29, 9.5], all6(steel))
    m.box([7, 29, 6], [9, 32, 10], all6(F(metal((190, 192, 186), 363), "clamp")))
    m.build()
    m = Model("insulator_string")
    sheds(m, 0, 16, 2, 16, 2.0, 1.1, 2.6, (210, 212, 214), "por2")
    m.box([7.4, 14, 7.4], [8.6, 16, 8.6], all6(F(metal(GALV, 364), "rod")))
    m.box([7, 0, 6], [9, 2, 10], all6(F(metal((190, 192, 186), 365), "clamp")))
    m.build()
    state("insulator", {"hanging=false": {"model": "kokuhaku:block/insulator"}, "hanging=true": {"model": "kokuhaku:block/insulator_string"}})


def busbar():
    """An aluminium busbar: a tube along the bottom of its block, so it runs along the tops of the insulators below."""
    m = Model("busbar")
    al = F(metal((196, 198, 196), 371, streak=0.2, edges=0.8, bev=False), "tube")
    for r in (None, {"angle": 45, "axis": "z", "origin": [8, 1, 8]}):
        m.box([0, 0, 7], [16, 2, 9], {"north": al, "south": al, "up": al, "down": al}, r)
    m.build()
    write_json(ROOT + "blockstates/busbar.json", {"variants": {"axis=x": {"model": "kokuhaku:block/busbar"}, "axis=z": {"model": "kokuhaku:block/busbar", "y": 90}}})


def lattice():
    """Galvanised angle iron, bolted up into a lattice: a frame round each face and an X across it. The gantries
    and their towers are built of it, and you can see through them to the sky."""
    s = 64
    im = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    c, cd = rgb(GALV), rgb(GALV_D)
    w = 5
    # the diagonals, then the frame over them
    for k in range(-2, 3):
        d.line([(0 + k, 0), (s - 1 + k, s - 1)], fill=c, width=1)
        d.line([(0 + k, s - 1), (s - 1 + k, 0)], fill=c, width=1)
    d.line([(1, 2), (s - 2, s - 1)], fill=cd, width=1)
    d.line([(1, s - 3), (s - 2, 0)], fill=cd, width=1)
    rect(im, (0, 0, s, w), GALV)
    rect(im, (0, s - w, s, s), GALV)
    rect(im, (0, 0, w, s), GALV)
    rect(im, (s - w, 0, s, s), GALV)
    rect(im, (0, w - 1, s, w), GALV_D)
    rect(im, (0, s - 1, s, s), GALV_D)
    rect(im, (w - 1, 0, w, s), GALV_D)
    rect(im, (s - 1, 0, s, s), GALV_D)
    # bolts at the joints
    for (x, y) in ((2, 2), (s - 3, 2), (2, s - 3), (s - 3, s - 3), (s // 2 - 1, s // 2 - 1)):
        rect(im, (x, y, x + 2, y + 2), (90, 94, 96))
    rnd = np.random.default_rng(372)
    a = np.asarray(im).astype(np.float32).copy()
    a[..., :3] += rnd.normal(0, 5, (s, s, 1))
    im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    save(im, "lattice")
    model("lattice", {"parent": "minecraft:block/block", "ambientocclusion": False, "textures": {"particle": "kokuhaku:block/lattice", "all": "kokuhaku:block/lattice"},
                      "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": {d: {"uv": [0, 0, 16, 16], "texture": "#all"} for d in DIRS}},
                                   {"from": [0.02, 0.02, 0.02], "to": [15.98, 15.98, 15.98], "faces": {d: {"uv": [16, 0, 0, 16], "texture": "#all"} for d in DIRS}}]})
    state("lattice", {"": {"model": "kokuhaku:block/lattice"}})


# ================================================================================================ the fence and its signs

def chainlink():
    """Chain-link on the fence round the yard: a diamond mesh of galvanised wire, and on the top course three strands
    of barbed wire on the arms over it."""
    s = 64

    def mesh(top):
        im = Image.new("RGBA", (s, s), (0, 0, 0, 0))
        d = ImageDraw.Draw(im)
        y0 = 16 if top else 0
        for k in range(-s, 2 * s, 8):
            d.line([(k, y0), (k + s, y0 + s)], fill=rgb((176, 182, 184)), width=1)
            d.line([(k, y0), (k - s, y0 + s)], fill=rgb((150, 156, 160)), width=1)
        if top:
            # the rail along the top of the mesh, and the barbed wire over it
            rect(im, (0, 14, s, 18), (150, 154, 156))
            rect(im, (0, 14, s, 15), (190, 194, 196))
            for y in (2, 7, 12):
                rect(im, (0, y, s, y + 1), (110, 112, 112))
                for x in range((y * 3) % 7, s, 7):
                    d.line([(x - 1, y - 1), (x + 1, y + 1)], fill=rgb((90, 92, 92)))
                    d.line([(x - 1, y + 1), (x + 1, y - 1)], fill=rgb((90, 92, 92)))
        else:
            im = im.crop((0, 0, s, s))
        return im
    save(mesh(False), "chainlink")
    save(mesh(True), "chainlink_top")
    edge = Image.new("RGBA", (16, 64), rgb((150, 154, 156)))
    save(edge, "chainlink_edge")
    for name in ("chainlink", "chainlink_top"):
        for part in ("post", "side", "side_alt", "noside", "noside_alt"):
            model(name + "_" + part, {"parent": "minecraft:block/template_glass_pane_" + part,
                                      "textures": {"pane": "kokuhaku:block/" + name, "edge": "kokuhaku:block/chainlink_edge"}})


def danger_plate(w, h):
    """高圧危険: the red band, the yellow lightning triangle, and the keep-out under it."""
    im = Image.new("RGBA", (w, h), rgb((240, 240, 236)))
    rect(im, (0, 0, w, h), (236, 236, 230))
    band = h * 30 // 100
    rect(im, (0, 0, w, band), (200, 24, 30))
    fit_text(im, (2, 1, w - 2, band - 1), "高圧危険", (255, 255, 255))
    # the triangle with the bolt
    cx, ty, by = w // 2, band + 2, band + h * 36 // 100
    tri = Image.new("RGBA", (w * 4, h * 4), (0, 0, 0, 0))
    td = ImageDraw.Draw(tri)
    half = (by - ty) * 0.62
    td.polygon([(cx * 4, ty * 4), ((cx - half) * 4, by * 4), ((cx + half) * 4, by * 4)], fill=rgb((20, 20, 20)))
    td.polygon([(cx * 4, (ty + 1.4) * 4), ((cx - half + 1.6) * 4, (by - 0.8) * 4), ((cx + half - 1.6) * 4, (by - 0.8) * 4)], fill=rgb((248, 210, 20)))
    mid = (ty + by) / 2 + 1
    bolt = [(cx + 0.8, ty + 3), (cx - 1.8, mid + 0.3), (cx + 0.2, mid + 0.3), (cx - 0.9, by - 2), (cx + 1.9, mid - 1), (cx - 0.1, mid - 1), (cx + 0.9, ty + 3)]
    td.polygon([(x * 4, y * 4) for x, y in bolt], fill=rgb((20, 20, 20)))
    im.alpha_composite(tri.resize((w, h), Image.LANCZOS))
    fit_text(im, (2, by + 1, w - 2, by + 1 + h * 15 // 100), "立入禁止", (20, 20, 20))
    fit_text(im, (2, h - h * 15 // 100 - 1, w - 2, h - 1), "DANGER HIGH VOLTAGE", (200, 24, 30))
    rect(im, (0, 0, w, 1), (120, 120, 120))
    rect(im, (0, h - 1, w, h), (120, 120, 120))
    return shade_edges(im, 0.9, 3)


def name_plate(w, h):
    """The board on the gate: the company's, white enamel and blue lettering."""
    im = surface(w, h, (236, 238, 236), noise=2, grad=0.05, seed=381)
    rect(im, (0, 0, w, 2), (30, 70, 150))
    rect(im, (0, h - 2, w, h), (30, 70, 150))
    fit_text(im, (3, 3, w - 3, h * 45 // 100), "ちねつ変電所", (30, 60, 140))
    fit_text(im, (3, h * 48 // 100, w - 3, h * 66 // 100), "CHINETSU SUBSTATION", (30, 60, 140))
    fit_text(im, (3, h * 70 // 100, w - 3, h - 3), "地熱電力株式会社", (60, 60, 60))
    return shade_edges(im, 0.9, 3)


def keepout_plate(w, h):
    """関係者以外立入禁止: staff only. Somebody's cut the padlock on the gate under it."""
    im = surface(w, h, (246, 246, 240), noise=2, grad=0.05, seed=391)
    rect(im, (0, 0, w, h * 28 // 100), (30, 30, 30))
    fit_text(im, (2, 1, w - 2, h * 28 // 100 - 1), "注意", (250, 220, 40))
    fit_text(im, (2, h * 32 // 100, w - 2, h * 62 // 100), "関係者以外", (20, 20, 20))
    fit_text(im, (2, h * 64 // 100, w - 2, h - 2), "立入禁止", (200, 24, 30))
    return shade_edges(im, 0.9, 3)


def fence_signs():
    """Each sign as a plate on the north face of a length of fence, wired on at its corners. The blockstate turns it."""
    steel = F(metal(GALV_D, 401, bev=False), "edge")
    for name, paint, w, h in (("danger", danger_plate, 12, 12), ("name", name_plate, 14, 9), ("keepout", keepout_plate, 10, 9)):
        m = Model("fence_sign_" + name)
        x0, x1 = 8 - w / 2, 8 + w / 2
        y0 = 4 if h > 10 else 5
        m.box([x0, y0, 6.3], [x1, y0 + h, 6.9], {"north": F(paint, name, False, 6), "south": steel, "east": steel, "west": steel, "up": steel, "down": steel})
        for (x, y) in ((x0 + 0.5, y0 + 0.5), (x1 - 1, y0 + 0.5), (x0 + 0.5, y0 + h - 1), (x1 - 1, y0 + h - 1)):
            m.box([x, y, 6.9], [x + 0.5, y + 0.5, 7.2], all6(steel))
        m.build()


def fence_states():
    parts = []

    def pane(name, extra):
        parts.append({"apply": {"model": "kokuhaku:block/%s_post" % name}})
        sides_ = [("north", "side", 0), ("east", "side", 90), ("south", "side_alt", 0), ("west", "side_alt", 90)]
        for d, part, y in sides_:
            v = {"model": "kokuhaku:block/%s_%s" % (name, part)}
            if y:
                v["y"] = y
            parts.append({"when": {**extra, d: "true"}, "apply": v})
        nos = [("north", "noside", 0), ("east", "noside_alt", 0), ("south", "noside_alt", 90), ("west", "noside", 270)]
        for d, part, y in nos:
            v = {"model": "kokuhaku:block/%s_%s" % (name, part)}
            if y:
                v["y"] = y
            parts.append({"when": {**extra, d: "false"}, "apply": v})
    for name in ("chainlink", "chainlink_top"):
        parts.clear()
        pane(name, {})
        for sign in ("danger", "name", "keepout"):
            for d, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
                v = {"model": "kokuhaku:block/fence_sign_" + sign}
                if y:
                    v["y"] = y
                parts.append({"when": {"sign": sign, "sign_facing": d}, "apply": v})
        state(name, multipart=list(parts))


# ================================================================================================ the breakers

def louvres(c, seed):
    def p(w, h):
        im = surface(w, h, c, noise=3, grad=0.08, seed=seed, streak=0.4)
        for y in range(2, h - 2, 3):
            rect(im, (2, y, w - 2, y + 1), mul(c, 0.62))
            rect(im, (2, y + 1, w - 2, y + 2), mul(c, 1.1))
        return shade_edges(bevel(im), 0.88)
    return p


def cabinet_front(tripped):
    def p(w, h):
        c = CABINET
        im = surface(w, h, c, noise=3, grad=0.08, seed=411, streak=0.5)
        im = bevel(shade_edges(im, 0.88))
        # the door's seam and hinges
        rect(im, (2, 2, w - 2, 3), mul(c, 0.7))
        rect(im, (2, h - 3, w - 2, h - 2), mul(c, 0.7))
        rect(im, (2, 2, 3, h - 2), mul(c, 0.7))
        rect(im, (w - 3, 2, w - 2, h - 2), mul(c, 0.7))
        # vents low down
        for y in range(h * 62 // 100, h - 6, 3):
            rect(im, (6, y, w * 55 // 100, y + 1), mul(c, 0.55))
        # the nameplate: which line it breaks
        rect(im, (6, 6, w * 55 // 100, 14), (240, 240, 232))
        fit_text(im, (7, 6, w * 55 // 100 - 1, 14), "52-%s" % ("T1" if not tripped else "T1"), (20, 20, 20))
        # the window over the indicator: 入 ON or 切 OFF, and the flag behind it
        wx0, wy0 = 6, 17
        rect(im, (wx0, wy0, wx0 + 18, wy0 + 10), (30, 30, 30))
        rect(im, (wx0 + 1, wy0 + 1, wx0 + 17, wy0 + 9), (200, 30, 30) if tripped else (40, 150, 70))
        fit_text(im, (wx0 + 1, wy0 + 1, wx0 + 17, wy0 + 9), "切 OFF" if tripped else "入 ON", (255, 255, 255))
        # the warning sticker
        ma.text(im, (w * 30 // 100, h * 52 // 100), "高圧注意", 4.2, (20, 20, 20))
        return im
    return p


def lamp(c, lit):
    def p(w, h):
        im = Image.new("RGBA", (w, h), rgb(mul(c, 0.25) if not lit else c))
        if lit:
            ellipse(im, (w // 4, h // 4, w * 3 // 4, h * 3 // 4), mix(c, (255, 255, 255), 0.6))
            im = glow(im, 0.5, 1)
        else:
            ellipse(im, (w // 4, h // 6, w // 2, h // 2), mul(c, 0.45))
        return im
    return p


def breaker_cabinet():
    """An outdoor breaker for one transformer: a weatherproof cabinet on a plinth, the indicator window showing
    入 or 切, two lamps over it, and the long operating handle down its right side, up for on and down for tripped."""
    for tripped in (False, True):
        name = "breaker_cabinet" + ("_tripped" if tripped else "")
        m = Model(name)
        body = F(metal(CABINET, 421), "body")
        m.box([1, 0, 4], [15, 15, 15], {"north": F(cabinet_front(tripped), "front"), "south": body, "east": F(louvres(CABINET, 422), "vent"),
                                       "west": F(louvres(CABINET, 422), "vent"), "up": body, "down": body})
        # a rain hood
        m.box([0.5, 15, 3], [15.5, 16, 15.5], all6(F(metal(mul(CABINET, 0.9), 423), "hood")))
        # lamps
        m.box([9.5, 12, 3.6], [11, 13.5, 4], {"north": F(lamp((60, 220, 90), not tripped), "lg%d" % tripped, not tripped, 8)})
        m.box([11.8, 12, 3.6], [13.3, 13.5, 4], {"north": F(lamp((240, 50, 40), tripped), "lr%d" % tripped, tripped, 8)})
        # the handle: a pivot box, and the arm up or down from it
        steel = F(metal((60, 62, 64), 424), "pivot")
        m.box([12, 7, 3], [14, 9, 4], all6(steel))
        grip = F(metal((210, 40, 30) if not tripped else (230, 190, 30), 425), "grip")
        arm = F(metal((70, 72, 74), 426), "arm")
        if not tripped:
            m.box([12.5, 8, 2.2], [13.5, 12, 3], all6(arm))
            m.box([12.25, 11, 1.4], [13.75, 13, 2.6], all6(grip))
        else:
            m.box([12.5, 3.5, 2.2], [13.5, 8, 3], all6(arm))
            m.box([12.25, 2.5, 1.4], [13.75, 4.5, 2.6], all6(grip))
        m.build()
    v = {}
    v.update(facings(",tripped=false", "kokuhaku:block/breaker_cabinet"))
    v.update(facings(",tripped=true", "kokuhaku:block/breaker_cabinet_tripped"))
    state("breaker_cabinet", v)


def board(on):
    """The switchboard's lower panel: two rows of moulded-case breakers with their handles up or down, the labels
    under them, and the main switch's plate."""
    def p(w, h):
        c = PANEL
        im = surface(w, h, c, noise=3, grad=0.06, seed=431, streak=0.3)
        im = bevel(shade_edges(im, 0.9))
        for row in range(2):
            y = 5 + row * 13
            for k in range(6):
                x = 3 + k * 9
                rect(im, (x, y, x + 7, y + 10), (34, 34, 36))
                rect(im, (x + 1, y + 1, x + 6, y + 9), (52, 52, 56))
                # the little handle, up or down
                hy = y + 2 if on or (row == 0 and k in (1, 4)) else y + 6
                rect(im, (x + 2, hy, x + 5, hy + 2), (235, 235, 230))
                rect(im, (x, y + 10, x + 7, y + 12), (240, 240, 232))
        fit_text(im, (4, 31, w - 4, 37), "主幹 MAIN", (20, 20, 20))
        fit_text(im, (2, 40, 21, 50), "入 ON", (20, 110, 50))
        fit_text(im, (43, 40, 62, 50), "切 OFF", (190, 30, 30))
        return im
    return p


def breaker_panel():
    """The switchboard in the control hut, the lower half: the rows of breakers, and the main lever, big, red-handled,
    up for on. On the wall, its front to the room."""
    for on in (True, False):
        name = "breaker_panel" + ("" if on else "_off")
        m = Model(name)
        body = F(metal(PANEL, 441), "body")
        m.box([0, 0, 13], [16, 16, 16], {"north": F(board(on), "board"), "east": body, "west": body, "up": body, "down": body})
        # the main switch: its housing, the lever up or down, the grip
        house = F(metal((70, 74, 72), 442), "house")
        m.box([5.5, 3.6, 12], [10.5, 6.4, 13], all6(house))
        arm = F(metal((150, 152, 150), 443), "arm")
        grip = F(metal((200, 30, 30), 444), "grip")
        if on:
            m.box([7.5, 5, 11.2], [8.5, 9.5, 12], all6(arm), {"angle": -22.5, "axis": "x", "origin": [8, 5, 12]})
            m.box([6.5, 8.6, 10], [9.5, 10, 11.6], all6(grip), {"angle": -22.5, "axis": "x", "origin": [8, 5, 12]})
        else:
            m.box([7.5, 0.5, 11.2], [8.5, 5, 12], all6(arm), {"angle": 22.5, "axis": "x", "origin": [8, 5, 12]})
            m.box([6.5, 0, 10], [9.5, 1.4, 11.6], all6(grip), {"angle": 22.5, "axis": "x", "origin": [8, 5, 12]})
        # 受電 (power in) and 停電 (power out) lamps
        m.box([2, 1, 12.6], [3.6, 2.6, 13], {"north": F(lamp((60, 220, 90), on), "g%d" % on, on, 8)})
        m.box([12.4, 1, 12.6], [14, 2.6, 13], {"north": F(lamp((240, 50, 40), not on), "r%d" % on, not on, 8)})
        m.build()
    v = {}
    v.update(facings(",on=true", "kokuhaku:block/breaker_panel"))
    v.update(facings(",on=false", "kokuhaku:block/breaker_panel_off"))
    state("breaker_panel", v)


def meter_face(label, needle):
    def p(w, h):
        im = Image.new("RGBA", (w, h), rgb((40, 40, 40)))
        rect(im, (1, 1, w - 1, h - 1), (244, 242, 232))
        d = ImageDraw.Draw(im)
        cx, cy, r = w / 2, h * 0.78, w * 0.42
        for k in range(11):
            a = math.pi * (0.85 - 0.7 * k / 10)
            x0, y0 = cx + r * math.cos(a), cy - r * math.sin(a)
            x1, y1 = cx + (r - (2 if k % 5 else 3)) * math.cos(a), cy - (r - (2 if k % 5 else 3)) * math.sin(a)
            d.line([(x0, y0), (x1, y1)], fill=rgb((30, 30, 30)))
        a = math.pi * (0.85 - 0.7 * needle)
        d.line([(cx, cy), (cx + (r - 1) * math.cos(a), cy - (r - 1) * math.sin(a))], fill=rgb((200, 30, 30)))
        fit_text(im, (2, h - h // 4, w - 2, h - 1), label, (30, 30, 30))
        return im
    return p


def mimic(on):
    """The line diagram along the top: the incoming line, the two transformers, the bus out to town."""
    def p(w, h):
        im = surface(w, h, PANEL, noise=2, grad=0.05, seed=451)
        c = (40, 120, 200) if on else (90, 96, 100)
        rect(im, (3, 19, w - 3, 21), c)
        for x in (w // 4, w // 2, w * 3 // 4):
            rect(im, (x, 3, x + 2, 19), c)
            ellipse(im, (x - 3, 5, x + 5, 13), (250, 250, 250))
            ellipse(im, (x - 2, 6, x + 4, 12), c)
        fit_text(im, (3, 25, w - 3, 33), "66kV → 6.6kV  ちねつ線", (30, 30, 30))
        return im
    return p


def meter_panel():
    """Above the breakers: three meters (the line's volts, the load, the frequency) and the line diagram. The needles
    lie on their stops when there's nothing coming in."""
    for on in (True, False):
        name = "meter_panel" + ("" if on else "_off")
        m = Model(name)
        body = F(metal(PANEL, 461), "body")
        m.box([0, 0, 13], [16, 16, 16], {"north": F(mimic(on), "mimic"), "east": body, "west": body, "up": body, "down": body})
        for i, (label, v) in enumerate((("kV", 0.62), ("A", 0.45), ("Hz", 0.5))):
            x = 1.2 + i * 4.8
            m.box([x, 1.5, 12.3], [x + 4.4, 6.3, 13], {"north": F(meter_face(label, v if on else 0.0), "m%d%d" % (i, on), False, 8),
                                                     "east": F(plain((40, 40, 40)), "mb"), "west": F(plain((40, 40, 40)), "mb"), "up": F(plain((40, 40, 40)), "mb")})
        m.build()
    v = {}
    v.update(facings(",on=true", "kokuhaku:block/meter_panel"))
    v.update(facings(",on=false", "kokuhaku:block/meter_panel_off"))
    state("meter_panel", v)


# ================================================================================================ lights

def floodlight():
    """A yard floodlight on top of its pole: a box lamp with a cooling-finned back, tipped down over the yard. The
    glass is lit while it's on."""
    for lit in (True, False):
        name = "floodlight" + ("" if lit else "_off")
        m = Model(name)
        steel = F(metal((70, 74, 76), 471), "body")
        fins = F(louvres((70, 74, 76), 472), "fins")
        rot = {"angle": -22.5, "axis": "x", "origin": [8, 9, 8]}
        m.box([3, 5, 4], [13, 13, 12], {"north": steel, "south": fins, "east": steel, "west": steel, "up": fins, "down": steel}, rot)

        def glass(w, h, lit=lit):
            im = Image.new("RGBA", (w, h), rgb((255, 250, 230) if lit else (70, 76, 80)))
            for y in range(1, h, 3):
                rect(im, (1, y, w - 1, y + 1), (255, 255, 255) if lit else (90, 96, 100))
            return glow(im, 0.4, 1) if lit else im
        m.box([3.6, 5.6, 3.4], [12.4, 12.4, 4], {"north": F(glass, "glass%d" % lit, lit, 8)}, rot)
        # the yoke and the stub it's bolted to
        m.box([2, 6, 7], [3, 11, 9], all6(steel))
        m.box([13, 6, 7], [14, 11, 9], all6(steel))
        m.box([2, 3, 7], [14, 4, 9], all6(steel))
        m.box([6.5, 0, 6.5], [9.5, 3, 9.5], all6(F(metal(GALV, 473), "stub")))
        m.build()
    v = {}
    for d, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        for level in range(16):
            e = {"model": "kokuhaku:block/floodlight" + ("" if level else "_off")}
            if y:
                e["y"] = y
            v["facing=%s,level=%d" % (d, level)] = e
    state("floodlight", v)


def switch_plate(w, h):
    im = surface(w, h, (246, 244, 238), noise=1.5, grad=0.06, seed=481)
    return bevel(shade_edges(im, 0.94), 18, -14)


def light_switch():
    """A wide rocker switch on the wall, the sort every flat in Japan has, with the little firefly lamp in the rocker
    that glows green when the light's off so you can find it in the dark; and beside it, the dimmer's slide."""
    plate = F(switch_plate, "plate", False, 8)
    white = F(plain((236, 234, 228), 2, 0.05, 482, bev=False, edges=0.95), "edge", False, 8)
    for on in (True, False):
        for step in range(4):
            name = "light_switch_%s_%d" % ("on" if on else "off", step)
            m = Model(name)
            m.box([3.5, 3, 15.4], [12.5, 13, 16], {"north": plate, "east": white, "west": white, "up": white, "down": white})
            rock = F(plain((250, 249, 245), 1.5, 0.1, 483, bev=True, edges=0.92), "rocker", False, 8)
            # the rocker, its top pushed in for on, its foot for off
            tilt = {"angle": -22.5 if on else 22.5, "axis": "x", "origin": [6, 8, 15.4]}
            m.box([4.5, 4.5, 14.8], [7.5, 11.5, 15.4], {"north": rock, "east": white, "west": white, "up": white, "down": white}, tilt)
            m.box([5.6, 7.6, 14.6], [6.4, 8.4, 14.8], {"north": F(lamp((90, 230, 120), not on), "ff%d" % on, not on, 16)}, tilt)
            # the dimmer's slot and its knob, higher for brighter
            m.box([9, 4.5, 15.2], [11, 11.5, 15.4], {"north": F(plain((180, 178, 172), 2, 0, 484, bev=False, edges=0), "slot", False, 8)})
            ky = 10 - step * 1.7
            m.box([8.7, ky - 0.8, 14.7], [11.3, ky + 0.8, 15.2], all6(F(plain((90, 90, 92), 2, 0.1, 485), "knob", False, 8)))
            m.build()
    v = {}
    for d, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        for on in (True, False):
            for step in range(4):
                e = {"model": "kokuhaku:block/light_switch_%s_%d" % ("on" if on else "off", step)}
                if y:
                    e["y"] = y
                v["facing=%s,on=%s,step=%d" % (d, "true" if on else "false", step)] = e
    state("light_switch", v)


def off_textures():
    """The town's own lights, switched off: the shota pack's look, unlit."""
    def load(name):
        im = Image.open(SHOTA + "textures/block/" + name + ".png").convert("RGBA")
        return im.crop((0, 0, im.width, im.width))

    def dull(im, k, tint=(0, 0, 0), t=0.0, keep_dark=0.0):
        a = np.asarray(im).astype(np.float32).copy()
        lum = a[..., :3].mean(axis=2, keepdims=True)
        grey = lum * k
        out = a[..., :3] * keep_dark + grey * (1 - keep_dark)
        out = out * (1 - t) + np.array(tint, np.float32) * t
        a[..., :3] = out
        return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")

    # the ceiling panels: milky white, grey when there's nothing behind them
    sea = load("sea_lantern")
    a = np.asarray(sea).astype(np.float32).copy()
    s = sea.width
    a[..., :3] = a[..., :3] * 0.62 + np.array([4, 6, 10], np.float32)
    # a faint grid where the tubes are behind the diffuser
    for i in range(s // 4, s, s // 4):
        a[i, :, :3] *= 0.93
        a[:, i, :3] *= 0.93
    save(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA"), "ceiling_light_off")
    save(dull(load("glowstone"), 0.45, (60, 50, 40), 0.25, 0.35), "glow_lamp_off")
    save(dull(load("sl2"), 0.5, (70, 74, 80), 0.3), "street_light_off")
    lan = Image.open(SHOTA + "textures/block/lantern.png").convert("RGBA")
    lan = lan.crop((0, 0, lan.width, lan.width))
    a = np.asarray(lan).astype(np.float32).copy()
    bright = a[..., :3].mean(axis=2) > 120
    a[bright, :3] = a[bright, :3] * 0.28 + 20
    save(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA"), "lantern_off")

    def cube(name, tex):
        model(name, {"parent": "minecraft:block/cube_all", "textures": {"all": tex}})

    cube("ceiling_light_off", "kokuhaku:block/ceiling_light_off")
    cube("ceiling_light", "minecraft:block/sea_lantern")
    cube("glow_lamp_off", "kokuhaku:block/glow_lamp_off")
    cube("glow_lamp", "minecraft:block/glowstone")
    cube("paper_lamp_off", "minecraft:block/redstone_lamp")
    cube("paper_lamp", "minecraft:block/redstone_lamp_on")
    for name in ("ceiling_light", "glow_lamp", "paper_lamp"):
        state(name, {"level=%d" % i: {"model": "kokuhaku:block/" + name + ("" if i else "_off")} for i in range(16)})
    # the street lamps: the town's are the shota pack's lamp on its pole; off, its lamp goes grey
    with open(SHOTA + "models/block/jack_o_lantern.json", encoding="utf-8") as f:
        jack = json.load(f)
    jack.pop("credit", None)
    jack.pop("groups", None)
    jack["parent"] = "minecraft:block/block"
    jack["textures"] = {"1": "kokuhaku:block/street_light_off", "2": "minecraft:block/sl1", "particle": "minecraft:block/sl1"}
    model("street_light_off", jack)
    model("street_light", {"parent": "minecraft:block/jack_o_lantern"})
    v = {}
    for d, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        for i in range(16):
            e = {"model": "kokuhaku:block/street_light" + ("" if i else "_off")}
            if y:
                e["y"] = y
            v["facing=%s,level=%d" % (d, i)] = e
    state("street_light", v)
    # the lanterns, standing and hanging
    for kind in ("lantern", "hanging_lantern"):
        with open(SHOTA + "models/block/%s.json" % kind, encoding="utf-8") as f:
            lm = json.load(f)
        lm["textures"] = {k: "kokuhaku:block/lantern_off" for k in lm.get("textures", {})}
        model(kind + "_off", lm)
    v = {}
    for hanging in (False, True):
        for i in range(16):
            base = "minecraft:block/" + ("lantern_hanging" if hanging else "lantern")
            v["hanging=%s,level=%d" % ("true" if hanging else "false", i)] = {"model": base if i else "kokuhaku:block/%s_off" % ("hanging_lantern" if hanging else "lantern")}
    state("lantern", v)


def check_lantern_models():
    """The pack's hanging lantern is block/hanging_lantern, not vanilla's lantern_hanging: use whichever it has."""
    have = os.path.exists(SHOTA + "models/block/hanging_lantern.json")
    path = ROOT + "blockstates/lantern.json"
    with open(path, encoding="utf-8") as f:
        st = json.load(f)
    for k, v in st["variants"].items():
        if v["model"] == "minecraft:block/lantern_hanging" and have:
            v["model"] = "minecraft:block/hanging_lantern"
    write_json(path, st)


if __name__ == "__main__":
    os.makedirs(TEX, exist_ok=True)
    tank_textures()
    tank_front()
    radiator()
    bushing()
    conservator()
    insulator()
    busbar()
    lattice()
    chainlink()
    fence_signs()
    fence_states()
    breaker_cabinet()
    breaker_panel()
    meter_panel()
    floodlight()
    light_switch()
    off_textures()
    check_lantern_models()
    print("done")
