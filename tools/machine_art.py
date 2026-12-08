#!/usr/bin/env python3
"""
Paints the street machines and props (drink machines, the cigarette machine, gachapon, the station ticket machine,
post box, recycling bins, public phone, bike rack) and writes their models and blockstates.

Every model is built from boxes. Each face of each box is painted on its own, as seen from outside and the right way
up, at a set number of pixels per model unit (4 by default: 64 to the block, the texture pack's usual density; small
detailed parts at 8). The faces are packed into one atlas per model, and the faces that light up at night (the can
rows, the headers, the screens) into a second one whose name ends in _lit: the client draws those full bright.

Run from the project root:  python3 tools/machine_art.py
Needs Pillow and numpy, and the IPA Gothic font (fonts-ipafont-gothic) for the Japanese lettering.
"""
import json
import math
import os
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = "src/main/resources/assets/kokuhaku/"
FONT_PATHS = ["/usr/share/fonts/opentype/ipafont-gothic/ipag.ttf", "/usr/share/fonts/truetype/fonts-japanese-gothic.ttf"]
FONT = next(p for p in FONT_PATHS if os.path.exists(p))
PAD = 2  # pixels of edge copied round each face in the atlas, so mipmaps don't bleed one face into the next


# ------------------------------------------------------------------------------------------------ painting helpers

def rgb(c, a=255):
    return (int(c[0]), int(c[1]), int(c[2]), a)


def mul(c, k):
    return tuple(max(0, min(255, int(v * k))) for v in c[:3])


def mix(a, b, t):
    return tuple(int(a[i] * (1 - t) + b[i] * t) for i in range(3))


def surface(w, h, c, noise=5, grad=0.10, seed=1, streak=0.0):
    """A painted metal or plastic panel: a little grain, a little lighter at the top, faint vertical brushing."""
    rnd = np.random.default_rng(seed)
    a = np.zeros((h, w, 3), np.float32)
    a[:] = c[:3]
    ys = np.linspace(1 + grad / 2, 1 - grad / 2, h)[:, None, None]
    a *= ys
    a += rnd.normal(0, noise, (h, w, 1))
    if streak:
        a += rnd.normal(0, noise * streak, (1, w, 1))
    a = np.clip(a, 0, 255).astype(np.uint8)
    im = Image.fromarray(a, "RGB").convert("RGBA")
    return im


def bevel(im, hi=22, lo=-28, t=1, box=None):
    """Light along the top and left edge, shadow along the bottom and right: the panel stands proud."""
    a = np.asarray(im).astype(np.int16).copy()
    x0, y0, x1, y1 = box if box else (0, 0, im.width, im.height)
    for i in range(t):
        a[y0 + i, x0:x1, :3] += hi
        a[y0:y1, x0 + i, :3] += hi // 2
        a[y1 - 1 - i, x0:x1, :3] += lo
        a[y0:y1, x1 - 1 - i, :3] += lo // 2
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def shade_edges(im, k=0.82, width=None):
    """Darker towards the edges, like light falling off round a box's corners."""
    w, h = im.size
    width = width or max(2, min(w, h) // 6)
    a = np.asarray(im).astype(np.float32).copy()
    xs = np.minimum(np.arange(w), np.arange(w)[::-1]) / width
    ys = np.minimum(np.arange(h), np.arange(h)[::-1]) / width
    m = np.clip(np.minimum(xs[None, :], ys[:, None]), 0, 1)
    m = k + (1 - k) * m
    a[..., :3] *= m[..., None]
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")


def rect(im, box, c, outline=None):
    d = ImageDraw.Draw(im)
    d.rectangle([box[0], box[1], box[2] - 1, box[3] - 1], fill=rgb(c), outline=rgb(outline) if outline else None)


def rrect(im, box, r, c, outline=None, ss=4):
    """A rounded rectangle, drawn large and shrunk so its corners are soft."""
    w, h = box[2] - box[0], box[3] - box[1]
    if w <= 0 or h <= 0:
        return
    layer = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle([0, 0, w * ss - 1, h * ss - 1], r * ss, fill=rgb(c), outline=rgb(outline) if outline else None, width=ss)
    layer = layer.resize((w, h), Image.LANCZOS)
    im.alpha_composite(layer, (box[0], box[1]))


def ellipse(im, box, c, ss=4):
    w, h = box[2] - box[0], box[3] - box[1]
    layer = Image.new("RGBA", (w * ss, h * ss), (0, 0, 0, 0))
    ImageDraw.Draw(layer).ellipse([0, 0, w * ss - 1, h * ss - 1], fill=rgb(c))
    im.alpha_composite(layer.resize((w, h), Image.LANCZOS), (box[0], box[1]))


def text(im, xy, s, size, c, anchor="mm", ss=4, stroke=0, stroke_c=(0, 0, 0)):
    """Lettering drawn large and shrunk, so small kana come out as print rather than noise."""
    font = ImageFont.truetype(FONT, int(size * ss))
    layer = Image.new("RGBA", (im.width * ss, im.height * ss), (0, 0, 0, 0))
    ImageDraw.Draw(layer).text((xy[0] * ss, xy[1] * ss), s, font=font, fill=rgb(c), anchor=anchor,
                               stroke_width=int(stroke * ss), stroke_fill=rgb(stroke_c))
    im.alpha_composite(layer.resize(im.size, Image.LANCZOS))


def fit_text(im, box, s, c, anchor="mm", stroke=0, stroke_c=(0, 0, 0), max_size=None):
    """The biggest the lettering will go inside a box."""
    w, h = box[2] - box[0], box[3] - box[1]
    size = max_size or h
    while size > 2:
        f = ImageFont.truetype(FONT, int(size * 4))
        l, t, r, b = f.getbbox(s)
        if (r - l) / 4 <= w and (b - t) / 4 <= h:
            break
        size -= 0.25
    text(im, ((box[0] + box[2]) / 2, (box[1] + box[3]) / 2), s, size, c, anchor, stroke=stroke, stroke_c=stroke_c)


DIGITS = {
    "0": ["111", "101", "101", "101", "111"], "1": ["010", "110", "010", "010", "111"], "2": ["111", "001", "111", "100", "111"],
    "3": ["111", "001", "011", "001", "111"], "4": ["101", "101", "111", "001", "001"], "5": ["111", "100", "111", "001", "111"],
    "6": ["111", "100", "111", "101", "111"], "7": ["111", "001", "010", "010", "010"], "8": ["111", "101", "111", "101", "111"],
    "9": ["111", "101", "111", "001", "111"], "¥": ["101", "010", "111", "010", "010"], "-": ["000", "000", "111", "000", "000"],
}


def digits(im, x, y, s, c):
    """Prices in a three-by-five pixel face, which stay sharp where a font would smear."""
    px = im.load()
    for ch in s:
        g = DIGITS.get(ch)
        if g:
            for j, row in enumerate(g):
                for i, bit in enumerate(row):
                    if bit == "1" and 0 <= x + i < im.width and 0 <= y + j < im.height:
                        px[x + i, y + j] = rgb(c)
        x += 4
    return x


def hgrad(im, box, c, k_edge=0.55, hi=0.35, hi_at=0.32):
    """A cylinder lit from the front left: dark at both sides, a highlight a third of the way across."""
    x0, y0, x1, y1 = box
    w = x1 - x0
    a = np.asarray(im).astype(np.float32).copy()
    for i in range(w):
        t = (i + 0.5) / w
        f = k_edge + (1 - k_edge) * math.sin(math.pi * t) ** 0.6
        f += hi * math.exp(-((t - hi_at) / 0.12) ** 2)
        a[y0:y1, x0 + i, :3] = np.array(c[:3], np.float32) * f
        a[y0:y1, x0 + i, 3] = 255
    im.paste(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA"))


def cyl(im, box, c, **kw):
    """Paints a cylindrical band in place."""
    x0, y0, x1, y1 = box
    sub = Image.new("RGBA", (x1 - x0, y1 - y0))
    hgrad(sub, (0, 0, x1 - x0, y1 - y0), c, **kw)
    im.alpha_composite(sub, (x0, y0))


def glow(im, strength=0.5, radius=2):
    """A soft bloom over the brightest parts, for things lit from inside."""
    blur = im.filter(ImageFilter.GaussianBlur(radius))
    a = np.asarray(im).astype(np.float32)
    b = np.asarray(blur).astype(np.float32)
    out = a.copy()
    out[..., :3] = 255 - (255 - a[..., :3]) * (255 - b[..., :3] * strength) / 255
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), "RGBA")


# ------------------------------------------------------------------------------------------------ products

def can(im, x, y, w, h, body, band, rnd, short=False):
    """A drinks can standing in the window: silver lid, the brand colour, a band and a flash of logo."""
    top = 2
    cyl(im, (x, y, x + w, y + top), (196, 200, 206))
    cyl(im, (x, y + top, x + w, y + h), body)
    by = y + top + int((h - top) * rnd.uniform(0.35, 0.55))
    bh = max(2, int((h - top) * rnd.uniform(0.18, 0.3)))
    cyl(im, (x, by, x + w, min(y + h, by + bh)), band)
    # the logo: a pale fleck across the middle
    lx = x + max(1, w // 4)
    rect(im, (lx, y + top + 2, min(x + w - 1, lx + max(2, w // 2)), y + top + 3), mix(body, (255, 255, 255), 0.7))
    if rnd.random() < 0.5:
        rect(im, (lx, by - 2, min(x + w - 1, lx + max(1, w // 3)), by - 1), mix(band, (255, 255, 255), 0.5))
    rect(im, (x, y + h - 1, x + w, y + h), mul(body, 0.5))


def bottle(im, x, y, w, h, liquid, label, cap, rnd):
    """A plastic bottle: cap, neck, shoulders, the label round its middle and the drink showing through."""
    cx = x + w // 2
    cw = max(2, w // 3)
    cyl(im, (cx - cw // 2, y, cx - cw // 2 + cw, y + 2), cap, k_edge=0.7)
    neck = y + 2
    sh = y + 2 + max(2, h // 6)
    for yy in range(neck, sh):
        t = (yy - neck) / max(1, sh - neck)
        ww = int(cw + (w - cw) * t)
        cyl(im, (cx - ww // 2, yy, cx - ww // 2 + ww, yy + 1), mix(liquid, (235, 240, 245), 0.55), k_edge=0.75)
    cyl(im, (x, sh, x + w, y + h), mix(liquid, (240, 245, 250), 0.25), k_edge=0.7)
    ly0 = sh + int((y + h - sh) * 0.22)
    ly1 = ly0 + max(3, int((y + h - sh) * 0.48))
    cyl(im, (x, ly0, x + w, ly1), label)
    rect(im, (x + 1, ly0 + 1, x + w - 1, ly0 + 2), mix(label, (255, 255, 255), 0.6))
    rect(im, (x, y + h - 1, x + w, y + h), mul(liquid, 0.6))


def pack(im, x, y, w, h, c, rnd):
    """A cigarette packet: white with a coloured block, the brand stripe, foil showing at the top."""
    rect(im, (x, y, x + w, y + h), (236, 236, 232))
    rect(im, (x, y + h // 3, x + w, y + h), c)
    rect(im, (x, y + h // 3, x + w, y + h // 3 + 1), mul(c, 0.7))
    rect(im, (x + 1, y + 1, x + w - 1, y + 2), (200, 196, 180))
    rect(im, (x + 1, y + h // 3 + 2, x + w - 1, y + h // 3 + 3), mix(c, (255, 255, 255), 0.6))
    a = np.asarray(im).astype(np.float32).copy()
    a[y:y + h, x + w - 1, :3] *= 0.7
    a[y:y + h, x, :3] *= 1.05
    im.paste(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA"))


# ------------------------------------------------------------------------------------------------ model building

class Face:
    def __init__(self, paint, key, lit=False, density=4, rotation=0):
        self.paint, self.key, self.lit, self.density, self.rotation = paint, key, lit, density, rotation


DIRS = ("north", "south", "east", "west", "up", "down")


def face_size(d, frm, to):
    dx, dy, dz = to[0] - frm[0], to[1] - frm[1], to[2] - frm[2]
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy), "up": (dx, dz), "down": (dx, dz)}[d]


class Model:
    def __init__(self, name, particle_lit=False):
        self.name = name
        self.elements = []
        self.particle_lit = particle_lit

    def box(self, frm, to, faces, rotation=None):
        """faces: direction -> Face. Faces left out aren't drawn (against a wall, the floor, inside another box)."""
        self.elements.append((frm, to, faces, rotation))

    def build(self):
        """Paints every face, packs them, and writes the atlases and the model JSON."""
        sprites = {False: {}, True: {}}
        placements = []
        for frm, to, faces, rot in self.elements:
            for d, f in faces.items():
                if f is None:
                    continue
                wu, hu = face_size(d, frm, to)
                w, h = max(1, round(wu * f.density)), max(1, round(hu * f.density))
                key = (f.key, w, h)
                if key not in sprites[f.lit]:
                    img = f.paint(w, h)
                    assert img.size == (w, h), (self.name, f.key, img.size, (w, h))
                    sprites[f.lit][key] = img
                placements.append((d, f, key))
        layout = {}
        for lit in (False, True):
            if sprites[lit]:
                layout[lit] = pack_atlas(sprites[lit], "%s%s" % (self.name, "_lit" if lit else ""))
        elems = []
        i = 0
        for frm, to, faces, rot in self.elements:
            e = {"from": [round(v, 4) for v in frm], "to": [round(v, 4) for v in to], "faces": {}}
            if rot:
                e["rotation"] = rot
            for d, f in faces.items():
                if f is None:
                    continue
                d2, f2, key = placements[i]
                i += 1
                size, rects = layout[f.lit]
                x, y, w, h = rects[key]
                s = 16 / size
                fj = {"uv": [round(x * s, 4), round(y * s, 4), round((x + w) * s, 4), round((y + h) * s, 4)], "texture": "#lit" if f.lit else "#body"}
                if f.rotation:
                    fj["rotation"] = f.rotation
                if f.lit:
                    fj["shade"] = False
                e["faces"][d] = fj
            elems.append(e)
        textures = {"particle": "kokuhaku:block/" + self.name}
        if False in layout:
            textures["body"] = "kokuhaku:block/" + self.name
        if True in layout:
            textures["lit"] = "kokuhaku:block/" + self.name + "_lit"
        model = {"textures": textures, "elements": elems}
        if True in layout:
            model["ambientocclusion"] = True
        write_json(ROOT + "models/block/" + self.name + ".json", model)


def pack_atlas(sprites, name):
    """Shelf-packs the faces into the smallest power-of-two square that takes them, edges extended by PAD."""
    items = sorted(sprites.items(), key=lambda kv: (-kv[1].height, -kv[1].width))
    size = 16
    while True:
        rects, x, y, shelf = {}, 0, 0, 0
        ok = True
        for key, img in items:
            w, h = img.width + 2 * PAD, img.height + 2 * PAD
            if w > size:
                ok = False
                break
            if x + w > size:
                x, y, shelf = 0, y + shelf, 0
            if y + h > size:
                ok = False
                break
            rects[key] = (x + PAD, y + PAD, img.width, img.height)
            x += w
            shelf = max(shelf, h)
        if ok:
            break
        size *= 2
    atlas = Image.new("RGBA", (size, size), (0, 0, 0, 255))
    for key, img in items:
        x, y, w, h = rects[key]
        img = img.convert("RGBA")
        # Opaque everywhere: these draw in the solid layer.
        flat = Image.new("RGBA", img.size, (0, 0, 0, 255))
        flat.alpha_composite(img)
        padded = Image.new("RGBA", (w + 2 * PAD, h + 2 * PAD))
        padded.paste(flat.resize((w + 2 * PAD, h + 2 * PAD), Image.NEAREST))
        padded.paste(flat, (PAD, PAD))
        # extend the real edge pixels outward, rather than a stretched copy
        a = np.asarray(padded).copy()
        a[:PAD, PAD:PAD + w] = a[PAD, PAD:PAD + w]
        a[PAD + h:, PAD:PAD + w] = a[PAD + h - 1, PAD:PAD + w]
        a[:, :PAD] = a[:, PAD:PAD + 1]
        a[:, PAD + w:] = a[:, PAD + w - 1:PAD + w]
        atlas.paste(Image.fromarray(a, "RGBA"), (x - PAD, y - PAD))
    atlas.save(ROOT + "textures/block/" + name + ".png")
    return size, rects


def write_json(path, obj):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, separators=(",", ":"), ensure_ascii=False)


def facing_state(block, model, extra=""):
    """Front on north in the model; turned for the other three."""
    return {"facing=north" + extra: {"model": model}, "facing=east" + extra: {"model": model, "y": 90},
            "facing=south" + extra: {"model": model, "y": 180}, "facing=west" + extra: {"model": model, "y": 270}}


def F(fn, key, lit=False, density=4, rotation=0):
    return Face(fn, key, lit, density, rotation)


def plain(c, noise=4, grad=0.1, seed=3, bev=True, edges=0.9, streak=0.0):
    def p(w, h):
        im = surface(w, h, c, noise, grad, seed, streak)
        if edges:
            im = shade_edges(im, edges)
        return bevel(im) if bev and w > 2 and h > 2 else im
    return p


# ------------------------------------------------------------------------------------------------ drink machines

BRANDS = {
    # body, trim, accent, header text, header colour, header text colour, slogan
    "white": dict(body=(232, 234, 233), trim=(186, 190, 194), accent=(28, 86, 168), head=(24, 78, 160), head_text=(255, 255, 255),
                  name="AQUA SUI", sub="おいしい水と、お茶", poster=(40, 120, 200), side="stripe",
                  palette=[((36, 112, 196), (236, 240, 244)), ((48, 150, 82), (230, 236, 210)), ((230, 236, 240), (40, 110, 190)),
                           ((214, 160, 40), (60, 40, 30)), ((120, 74, 46), (230, 210, 170)), ((220, 60, 50), (250, 250, 250))]),
    "red": dict(body=(196, 30, 36), trim=(150, 20, 26), accent=(250, 250, 250), head=(176, 18, 28), head_text=(255, 255, 255),
                name="SUNRISE", sub="スカッと、さわやか", poster=(210, 32, 40), side="wave",
                palette=[((200, 26, 34), (250, 250, 250)), ((30, 30, 34), (200, 30, 40)), ((240, 190, 30), (200, 30, 30)),
                         ((60, 160, 70), (250, 250, 250)), ((250, 120, 30), (250, 250, 250)), ((120, 80, 40), (240, 220, 180))]),
    "blue": dict(body=(30, 72, 150), trim=(20, 50, 110), accent=(250, 200, 40), head=(18, 40, 96), head_text=(250, 210, 60),
                 name="BLUE MOUNT", sub="朝の一本、深いコク", poster=(24, 58, 130), side="block",
                 palette=[((40, 40, 46), (210, 170, 60)), ((110, 70, 44), (240, 230, 210)), ((26, 60, 140), (240, 240, 240)),
                          ((220, 200, 160), (120, 70, 40)), ((180, 30, 40), (240, 220, 160)), ((240, 240, 236), (30, 80, 160))]),
    "green": dict(body=(42, 120, 70), trim=(28, 86, 50), accent=(240, 236, 210), head=(30, 96, 54), head_text=(255, 255, 245),
                  name="緑茶 MIDORI", sub="香りたつ、日本のお茶", poster=(52, 128, 64), side="leaf",
                  palette=[((60, 140, 60), (240, 236, 200)), ((180, 150, 60), (60, 90, 40)), ((40, 110, 60), (250, 250, 240)),
                           ((140, 90, 50), (240, 220, 180)), ((230, 230, 220), (40, 120, 60)), ((200, 60, 40), (250, 240, 220))]),
}
PRICES = ["100", "110", "120", "130", "140", "150", "160", "180"]


def can_window(brand, seed, rows=3, hot_rows=(2,)):
    """The lit window: three shelves of sample cans and bottles, a price under each, cold labels blue and hot red,
    and the little push buttons."""
    def p(w, h):
        rnd = random.Random(seed)
        im = Image.new("RGBA", (w, h))
        # the back of the window, lit from inside: bright, a little cool
        back = surface(w, h, (236, 242, 248), noise=2, grad=0.06, seed=seed)
        im.alpha_composite(back)
        pal = BRANDS[brand]["palette"]
        margin = 3
        row_h = (h - 2 * margin) / rows
        slots = 7
        sw = (w - 2 * margin) / slots
        for r in range(rows):
            y0 = int(margin + r * row_h)
            prod_h = int(row_h * 0.60)
            # the shelf behind: faint gradient and a mirrored back wall
            rect(im, (margin, y0, w - margin, y0 + prod_h + 1), (226, 234, 242))
            hot = r in hot_rows
            for s in range(slots):
                x0 = int(margin + s * sw)
                cw = int(sw) - 3
                body, band = pal[rnd.randrange(len(pal))]
                kind = rnd.random()
                if hot and kind < 0.6:
                    hh = int(prod_h * 0.72)
                    can(im, x0 + 2, y0 + prod_h - hh, cw - 1, hh, body, band, rnd, True)
                elif kind < 0.55:
                    hh = int(prod_h * 0.82)
                    can(im, x0 + 1, y0 + prod_h - hh, cw, hh, body, band, rnd)
                else:
                    bottle(im, x0 + 1, y0 + 1, cw, prod_h - 1, mix(body, (240, 240, 230), 0.3), band if rnd.random() < 0.5 else body,
                           rnd.choice([(250, 250, 250), (230, 60, 40), (40, 120, 60), (240, 200, 40), (40, 90, 180)]), rnd)
                # price tag: the temperature colour, then the price
                ty = y0 + prod_h + 1
                rect(im, (x0 + 1, ty, x0 + int(sw) - 1, ty + 4), (36, 120, 220) if not hot else (220, 36, 40))
                text(im, (x0 + sw / 2, ty + 2), "あたたか～い" if hot else "つめた～い", 3.2, (255, 255, 255))
                rect(im, (x0 + 1, ty + 4, x0 + int(sw) - 1, ty + 10), (250, 250, 250))
                pr = rnd.choice(PRICES[:5] if hot else PRICES)
                digits(im, int(x0 + sw / 2 - 6), ty + 5, pr, (30, 30, 30))
                # the button, with its little lamp
                by = ty + 11
                rrect(im, (x0 + 2, by, x0 + int(sw) - 2, by + 4), 1, (200, 204, 210), (150, 154, 160))
                rect(im, (int(x0 + sw / 2) - 1, by + 1, int(x0 + sw / 2) + 1, by + 3), (60, 200, 90) if rnd.random() < 0.9 else (230, 60, 40))
            # the shelf lip below the buttons
            ly = y0 + prod_h + 16
            rect(im, (margin, min(h - 1, ly), w - margin, min(h, ly + 1)), (170, 176, 184))
        im = glow(im, 0.25, 1.5)
        # the frame round the glass
        rect(im, (0, 0, w, 2), BRANDS[brand]["trim"])
        rect(im, (0, h - 2, w, h), BRANDS[brand]["trim"])
        rect(im, (0, 0, 2, h), BRANDS[brand]["trim"])
        rect(im, (w - 2, 0, w, h), BRANDS[brand]["trim"])
        # a reflection across the glass
        a = np.asarray(im).astype(np.float32).copy()
        for yy in range(h):
            for k in range(6):
                xx = int(w * 0.62 + yy * 0.35) + k
                if 2 <= xx < w - 2:
                    a[yy, xx, :3] = a[yy, xx, :3] * 0.9 + 25
        return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
    return p


def header(c, fg, s, sub=None):
    def p(w, h):
        im = surface(w, h, c, noise=2, grad=0.25, seed=7)
        fit_text(im, (2, 1, w * (0.62 if sub else 0.96), h - 1), s, fg, stroke=0)
        if sub:
            fit_text(im, (w * 0.62, 2, w - 3, h - 2), sub, mix(fg, c, 0.15))
        rect(im, (0, 0, w, 1), mix(c, (255, 255, 255), 0.5))
        return glow(im, 0.3, 1)
    return p


def drink_poster(brand):
    b = BRANDS[brand]

    def p(w, h):
        c = b["poster"]
        im = surface(w, h, c, noise=2, grad=0.3, seed=11)
        # a big can, slanted light behind it
        d = ImageDraw.Draw(im)
        d.polygon([(w * 0.1, h), (w * 0.45, 0), (w * 0.75, 0), (w * 0.4, h)], fill=rgb(mix(c, (255, 255, 255), 0.25)))
        rnd = random.Random(5)
        body, band = b["palette"][0]
        cw, ch = int(w * 0.24), int(h * 0.62)
        can(im, int(w * 0.12), int(h * 0.3), cw, ch, body, band, rnd)
        body, band = b["palette"][2]
        bottle(im, int(w * 0.40), int(h * 0.22), int(w * 0.16), int(h * 0.72), mix(body, (240, 240, 230), 0.3), band, (250, 250, 250), rnd)
        fit_text(im, (int(w * 0.58), int(h * 0.08), w - 2, int(h * 0.42)), b["name"].split(" ")[-1], (255, 255, 255), stroke=0.5, stroke_c=mul(c, 0.5))
        fit_text(im, (int(w * 0.58), int(h * 0.48), w - 2, int(h * 0.68)), b["sub"], (255, 255, 255))
        rrect(im, (int(w * 0.6), int(h * 0.74), w - 3, h - 3), 2, (255, 255, 255))
        fit_text(im, (int(w * 0.6) + 1, int(h * 0.74) + 1, w - 4, h - 4), "新発売", (210, 30, 30))
        im = glow(im, 0.25, 1)
        rect(im, (0, 0, w, 1), mul(c, 0.6))
        rect(im, (0, h - 1, w, h), mul(c, 0.6))
        return im
    return p


def control_panel(body, rnd_seed=1, tobacco=False):
    """The coin and note slots, the little red counter, the change lever and the e-money reader."""
    def p(w, h):
        im = surface(w, h, mul(body, 0.38) if sum(body) > 300 else (54, 56, 60), noise=3, grad=0.15, seed=rnd_seed)
        im = bevel(im, 30, -30, 1)
        # counter
        rect(im, (3, 3, w - 3, 11), (20, 14, 14))
        digits(im, w - 16, 5, "--0", (255, 70, 50))
        # coin slot plate
        rrect(im, (4, 14, w - 4, 26), 1, (176, 180, 186), (120, 124, 130))
        rect(im, (w // 2 - 1, 16, w // 2 + 1, 24), (20, 20, 22))
        text(im, (w / 2, 28.5), "硬貨", 3, (220, 220, 220))
        # note slot, its green arrow
        rrect(im, (3, 31, w - 3, 39), 1, (30, 30, 32), (100, 100, 104))
        rect(im, (5, 34, w - 5, 36), (8, 8, 8))
        rect(im, (w // 2 - 1, 37, w // 2 + 1, 38), (80, 230, 110))
        text(im, (w / 2, 41), "千円札", 3, (220, 220, 220))
        # e-money pad or the age-card reader
        rrect(im, (4, 44, w - 4, h - 3), 2, (36, 96, 190) if not tobacco else (210, 150, 30), (20, 50, 110))
        text(im, ((w) / 2, (44 + h - 3) / 2), "IC" if not tobacco else "成人識別", 4 if not tobacco else 2.8, (255, 255, 255))
        return im
    return p


def flap(body, label="取出口"):
    """The take-out flap: a frame, the smoked plastic door hung from the top, and a label."""
    def p(w, h):
        im = surface(w, h, (150, 154, 160), noise=3, grad=0.2, seed=21, streak=0.5)
        im = bevel(im, 30, -40, 1)
        inner = surface(w - 6, h - 8, (26, 26, 30), noise=2, grad=0.5, seed=22)
        im.alpha_composite(inner, (3, 5))
        rect(im, (3, 5, w - 3, 6), (70, 72, 78))
        # the push mark
        rrect(im, (w // 2 - 5, h - 9, w // 2 + 5, h - 5), 1, (60, 62, 68))
        text(im, (w / 2, 2.6), label, 3.2, (40, 40, 44) if sum(body) > 400 else (240, 240, 240))
        return im
    return p


def change_cup():
    def p(w, h):
        im = surface(w, h, (160, 164, 170), noise=3, grad=0.2, seed=31, streak=0.5)
        im = bevel(im, 30, -40, 1)
        ellipse(im, (3, 6, w - 3, h - 3), (30, 30, 34))
        ellipse(im, (4, 7, w - 4, h - 6), (60, 60, 66))
        text(im, (w / 2, 3), "おつり", 3, (40, 40, 44))
        return im
    return p


def machine_side(brand, seed=41):
    """The side: the body colour with seams, a vent near the foot, and the brand's livery."""
    b = BRANDS[brand]

    def p(w, h):
        im = surface(w, h, b["body"], noise=3, grad=0.12, seed=seed)
        d = ImageDraw.Draw(im)
        style = b["side"]
        if style == "stripe":
            d.polygon([(0, h * 0.55), (w, h * 0.38), (w, h * 0.48), (0, h * 0.65)], fill=rgb(b["accent"]))
            d.polygon([(0, h * 0.68), (w, h * 0.51), (w, h * 0.54), (0, h * 0.71)], fill=rgb(mix(b["accent"], (255, 255, 255), 0.5)))
        elif style == "wave":
            pts = [(x, h * 0.45 + math.sin(x / w * math.pi * 1.5) * h * 0.06) for x in range(0, w + 1)]
            d.line(pts, fill=rgb(b["accent"]), width=max(2, w // 12))
            pts = [(x, h * 0.5 + math.sin(x / w * math.pi * 1.5 + 0.6) * h * 0.05) for x in range(0, w + 1)]
            d.line(pts, fill=rgb(b["accent"]), width=1)
        elif style == "block":
            rect(im, (0, int(h * 0.12), w, int(h * 0.42)), mul(b["body"], 0.7))
            fit_text(im, (2, int(h * 0.15), w - 2, int(h * 0.39)), "COFFEE", b["accent"])
        elif style == "leaf":
            for i in range(5):
                cx, cy = w * (0.2 + 0.15 * i), h * (0.3 + 0.05 * (i % 2))
                ellipse(im, (int(cx - 4), int(cy - 9), int(cx + 4), int(cy + 9)), mix(b["body"], (180, 220, 120), 0.5))
            fit_text(im, (2, int(h * 0.5), w - 2, int(h * 0.62)), "お茶", b["accent"])
        # seams
        rect(im, (0, int(h * 0.94), w, int(h * 0.94) + 1), mul(b["body"], 0.75))
        # vent
        for i in range(5):
            rect(im, (int(w * 0.6), h - 14 + i * 2, w - 4, h - 13 + i * 2), mul(b["body"], 0.55))
        # the sticker with the operator's number
        rect(im, (4, int(h * 0.80), 4 + 14, int(h * 0.80) + 9), (246, 246, 240), (150, 150, 150))
        for i in range(3):
            rect(im, (6, int(h * 0.80) + 2 + i * 2, 15, int(h * 0.80) + 3 + i * 2), (120, 120, 120))
        im = shade_edges(im, 0.85, 3)
        return im
    return p


def build_upright(name, brand, window, head, poster, panel, flap_label="取出口", sides=None):
    """A drinks machine (or the cigarette machine, which is built the same): two blocks tall, back to the wall."""
    b = BRANDS[brand] if brand in BRANDS else brand
    body = b["body"]
    trim = b["trim"]
    m = Model(name)
    side = sides or machine_side(brand)
    front = plain(body, 3, 0.12, 51, bev=False, edges=0.92)
    trimf = plain(trim, 3, 0.1, 52, bev=False, edges=0)
    dark = plain((44, 46, 50), 3, 0.1, 53, bev=False, edges=0)
    top = plain(mul(body, 0.92), 3, 0.0, 54, bev=False, edges=0.9)
    back = plain(mul(body, 0.8), 3, 0.0, 55, bev=False, edges=0)
    # the black foot
    m.box([1, 0, 4.4], [15, 1, 15.6], {"north": F(dark, "foot"), "east": F(dark, "foot"), "west": F(dark, "foot")})
    # the cabinet
    m.box([0.5, 1, 4], [15.5, 30, 16], {"north": F(front, "front"), "east": F(side, "side_e"), "west": F(side, "side_w"),
                                        "south": F(back, "back"), "down": F(dark, "under")})
    # the lid, overhanging a little
    m.box([0.2, 30, 3.7], [15.8, 30.8, 16], {"north": F(trimf, "lid"), "east": F(trimf, "lid"), "west": F(trimf, "lid"),
                                             "up": F(top, "top"), "down": F(trimf, "lid"), "south": F(back, "back")})
    # the header, lit
    m.box([1, 28.3, 3.5], [15, 29.8, 4], {"north": F(head, "head", True, 8), "east": F(trimf, "t"), "west": F(trimf, "t"),
                                         "up": F(trimf, "t"), "down": F(trimf, "t")})
    # the window, lit
    m.box([1.4, 14.2, 3.3], [14.6, 28, 4], {"north": F(window, "window", True, 8), "east": F(trimf, "t"), "west": F(trimf, "t"),
                                           "up": F(trimf, "t"), "down": F(trimf, "t")})
    # the poster, lit
    m.box([1.4, 6.4, 3.6], [10, 13.6, 4], {"north": F(poster, "poster", True, 8), "east": F(trimf, "t"), "west": F(trimf, "t"),
                                          "up": F(trimf, "t"), "down": F(trimf, "t")})
    # coins, notes, the counter
    m.box([10.6, 6.4, 3.4], [14.6, 13.6, 4], {"north": F(panel, "panel", False, 8), "east": F(dark, "d"), "west": F(dark, "d"),
                                             "up": F(dark, "d"), "down": F(dark, "d")})
    # the change lever
    m.box([12.9, 8.6, 3.0], [13.7, 9.4, 3.4], {"north": F(plain((200, 204, 210), 2), "lever", False, 8), "east": F(plain((150, 154, 160), 2), "lv"),
                                              "west": F(plain((150, 154, 160), 2), "lv"), "up": F(plain((210, 214, 220), 2), "lvu"), "down": F(plain((120, 124, 130), 2), "lvd")})
    # the take-out flap and the change cup
    m.box([1.6, 1.8, 3.0], [10.6, 5.8, 4], {"north": F(flap(body, flap_label), "flap", False, 8), "east": F(dark, "d"), "west": F(dark, "d"),
                                           "up": F(plain((130, 134, 140), 2), "flu"), "down": F(dark, "d")})
    m.box([11.2, 2.0, 3.2], [14.4, 5.4, 4], {"north": F(change_cup(), "cup", False, 8), "east": F(dark, "d"), "west": F(dark, "d"),
                                            "up": F(plain((130, 134, 140), 2), "flu"), "down": F(dark, "d")})
    m.build()


def drink_machines():
    for brand in ("white", "red", "blue", "green"):
        b = BRANDS[brand]
        hot = (2,) if brand != "blue" else (1, 2)
        build_upright("drink_machine_" + brand, brand, can_window(brand, {"white": 3, "red": 17, "blue": 29, "green": 41}[brand], 3, hot),
                      header(b["head"], b["head_text"], b["name"], "つめた～い・あたたか～い"), drink_poster(brand), control_panel(b["body"]))


# ------------------------------------------------------------------------------------------------ cigarette machine

def tobacco_window(seed):
    def p(w, h):
        rnd = random.Random(seed)
        im = surface(w, h, (238, 236, 230), noise=2, grad=0.06, seed=seed)
        rows, slots, margin = 5, 8, 3
        row_h = (h - 2 * margin) / rows
        sw = (w - 2 * margin) / slots
        colours = [(30, 60, 140), (200, 30, 40), (40, 40, 44), (230, 230, 230), (60, 130, 70), (200, 160, 40), (120, 40, 110), (70, 140, 200)]
        for r in range(rows):
            y0 = int(margin + r * row_h)
            ph = int(row_h * 0.55)
            for s in range(slots):
                x0 = int(margin + s * sw)
                pack(im, x0 + 2, y0 + 1, int(sw) - 4, ph, rnd.choice(colours), rnd)
                ty = y0 + ph + 2
                rect(im, (x0 + 1, ty, x0 + int(sw) - 1, ty + 5), (250, 250, 250))
                digits(im, int(x0 + sw / 2 - 6), ty, rnd.choice(["520", "580", "600", "540", "560"]), (30, 30, 30))
                rrect(im, (x0 + 2, ty + 6, x0 + int(sw) - 2, ty + 9), 1, (220, 200, 120), (150, 130, 70))
            rect(im, (margin, int(y0 + row_h) - 1, w - margin, int(y0 + row_h)), (176, 170, 160))
        im = glow(im, 0.25, 1.5)
        for bx in ((0, 0, w, 2), (0, h - 2, w, h), (0, 0, 2, h), (w - 2, 0, w, h)):
            rect(im, bx, (90, 26, 24))
        return im
    return p


def warning_poster():
    def p(w, h):
        im = surface(w, h, (246, 244, 236), noise=2, grad=0.1, seed=61)
        rect(im, (0, 0, w, int(h * 0.36)), (150, 30, 30))
        fit_text(im, (3, 2, w - 3, int(h * 0.36) - 2), "成人識別ICカード", (255, 255, 255))
        fit_text(im, (3, int(h * 0.42), w - 3, int(h * 0.62)), "20歳未満の喫煙は", (40, 40, 40))
        fit_text(im, (3, int(h * 0.64), w - 3, int(h * 0.84)), "法律で禁止されています", (40, 40, 40))
        rect(im, (3, h - 5, w - 3, h - 4), (150, 30, 30))
        return glow(im, 0.2, 1)
    return p


def cigarette_machine():
    BRANDS["tobacco"] = dict(body=(120, 32, 30), trim=(80, 20, 18), accent=(240, 220, 180), side="block", palette=[])
    b = BRANDS["tobacco"]

    def side(w, h):
        im = surface(w, h, b["body"], noise=3, grad=0.12, seed=71)
        rect(im, (0, int(h * 0.1), w, int(h * 0.35)), (200, 180, 140))
        fit_text(im, (2, int(h * 0.12), w - 2, int(h * 0.33)), "たばこ", (110, 30, 28))
        for i in range(5):
            rect(im, (int(w * 0.6), h - 14 + i * 2, w - 4, h - 13 + i * 2), mul(b["body"], 0.55))
        return shade_edges(im, 0.85, 3)
    build_upright("cigarette_machine", "tobacco", tobacco_window(77), header((60, 16, 14), (250, 230, 190), "たばこ", "TOBACCO"),
                  warning_poster(), control_panel(b["body"], 2, True), sides=side)


# ------------------------------------------------------------------------------------------------ gachapon

def capsule_window(seed, card, card_text):
    """The clear box full of capsules, and the picture card slid in at the top showing what's inside."""
    def p(w, h):
        rnd = random.Random(seed)
        im = surface(w, h, (40, 44, 52), noise=2, grad=0.2, seed=seed)
        cols = [(230, 60, 60), (60, 140, 230), (250, 210, 50), (90, 200, 110), (240, 130, 200), (250, 250, 250), (250, 150, 40)]
        r = max(3, w // 8)
        for i in range(26):
            cx = rnd.randrange(3, w - 3)
            cy = int(h * 0.48) + int(rnd.random() ** 0.6 * (h * 0.52 - 2))
            c = rnd.choice(cols)
            ellipse(im, (cx - r, cy - r, cx + r, cy + r), (150, 160, 172))
            ellipse(im, (cx - r, cy - r + 1, cx + r, cy + 1), c)
            rect(im, (cx - r // 2, cy - r + 1, cx - r // 2 + 1, cy - r + 2), (255, 255, 255))
        # the card
        ch = int(h * 0.42)
        card_im = surface(w - 4, ch - 3, card, noise=2, grad=0.2, seed=seed + 1)
        d = ImageDraw.Draw(card_im)
        cw2 = card_im.width
        ellipse(card_im, (cw2 // 2 - 7, 4, cw2 // 2 + 7, 18), (255, 236, 210))
        ellipse(card_im, (cw2 // 2 - 4, 9, cw2 // 2 - 2, 11), (30, 30, 30))
        ellipse(card_im, (cw2 // 2 + 2, 9, cw2 // 2 + 4, 11), (30, 30, 30))
        rect(card_im, (cw2 // 2 - 1, 14, cw2 // 2 + 2, 15), (220, 90, 90))
        fit_text(card_im, (2, card_im.height - 9, cw2 - 2, card_im.height - 1), card_text, (255, 255, 255), stroke=0.4, stroke_c=mul(card, 0.4))
        im.alpha_composite(card_im, (2, 2))
        # glass glare
        a = np.asarray(im).astype(np.float32).copy()
        a[:, 2:4, :3] = a[:, 2:4, :3] * 0.7 + 70
        im = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA")
        return bevel(im, 40, -30, 1)
    return p


def capsule_side(seed):
    def p(w, h):
        rnd = random.Random(seed)
        im = surface(w, h, (40, 44, 52), noise=2, grad=0.2, seed=seed)
        r = 4
        for i in range(40):
            cx = rnd.randrange(2, w - 2)
            cy = int(h * 0.3) + rnd.randrange(0, int(h * 0.7))
            ellipse(im, (cx - r, cy - r, cx + r, cy + r), rnd.choice([(230, 60, 60), (60, 140, 230), (250, 210, 50), (90, 200, 110), (240, 240, 240)]))
        a = np.asarray(im).astype(np.float32).copy()
        a[..., :3] = a[..., :3] * 0.8 + 30
        return bevel(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), "RGBA"), 30, -30, 1)
    return p


def gacha_cabinet(c, price):
    """The lower half: the coin slot plate, the price, and the door the capsule drops out of."""
    def p(w, h):
        im = surface(w, h, c, noise=3, grad=0.15, seed=91)
        im = bevel(im, 30, -40, 1)
        rrect(im, (w - 12, 3, w - 3, 13), 1, (200, 204, 210), (120, 124, 130))
        rect(im, (w - 8, 5, w - 7, 11), (20, 20, 22))
        rrect(im, (2, 2, 14, 8), 1, (250, 250, 250))
        digits(im, 3, 3, "¥" + price, (210, 30, 30))
        # the door at the foot
        rrect(im, (w // 2 - 7, h - 10, w // 2 + 7, h - 2), 2, (30, 30, 34), (90, 90, 96))
        rect(im, (w // 2 - 5, h - 8, w // 2 + 5, h - 7), (70, 70, 76))
        return im
    return p


def dial():
    def p(w, h):
        im = Image.new("RGBA", (w, h), (90, 90, 96, 255))
        ellipse(im, (0, 0, w, h), (196, 200, 206))
        ellipse(im, (2, 2, w - 2, h - 2), (220, 224, 230))
        ellipse(im, (w // 2 - 2, h // 2 - 2, w // 2 + 2, h // 2 + 2), (150, 154, 160))
        return im
    return p


def gachapon(name, cabinets, cards, seed):
    m = Model(name)
    dark = plain((52, 54, 60), 3, 0.1, 101, bev=False, edges=0.9)
    red = plain((190, 40, 40), 3, 0.15, 102, bev=True, edges=0.9)
    steel = plain((180, 184, 190), 3, 0.1, 103, bev=False, edges=0, streak=0.5)

    def head(w, h):
        im = surface(w, h, (200, 36, 36), noise=2, grad=0.3, seed=104)
        fit_text(im, (3, 2, w - 3, h - 2), "カプセルトイ  ガチャ", (255, 240, 120), stroke=0.6, stroke_c=(120, 10, 10))
        return bevel(im, 30, -40, 1)
    # the stand and its sign
    m.box([0, 0, 2], [16, 2.5, 15], {"north": F(dark, "base"), "east": F(dark, "base"), "west": F(dark, "base"), "up": F(dark, "base_up")})
    m.box([0, 2.5, 14], [16, 29, 16], {"north": F(dark, "backboard"), "east": F(dark, "bb_side"), "west": F(dark, "bb_side"), "south": F(dark, "bb_back")})
    m.box([0, 29, 1.5], [16, 32, 16], {"north": F(head, "head", False, 8), "east": F(red, "hside"), "west": F(red, "hside"),
                                      "up": F(red, "hup"), "down": F(red, "hdown"), "south": F(red, "hback")})
    for row in range(2):
        y0 = 2.5 + row * 13.25
        for col in range(2):
            x0 = 0.4 + col * 7.8
            x1 = x0 + 7.4
            k = row * 2 + col
            cab, price = cabinets[k]
            cabf = plain(cab, 3, 0.12, 110 + k, bev=False, edges=0.9)
            m.box([x0, y0, 3.5], [x1, y0 + 5.5, 14], {"north": F(gacha_cabinet(cab, price), "cab%d" % k, False, 8), "east": F(cabf, "cs%d" % k),
                                                     "west": F(cabf, "cs%d" % k), "up": F(cabf, "cu%d" % k)})
            # the crank: a silver dial with a bar across it
            m.box([x0 + 2.2, y0 + 2.2, 2.6], [x0 + 5.0, y0 + 5.0, 3.5], {"north": F(dial(), "dial", False, 8), "east": F(steel, "ds"),
                                                                        "west": F(steel, "ds"), "up": F(steel, "ds"), "down": F(steel, "ds")})
            m.box([x0 + 3.35, y0 + 2.3, 2.0], [x0 + 3.85, y0 + 4.9, 2.6], {"north": F(steel, "bar"), "east": F(steel, "bar"),
                                                                          "west": F(steel, "bar"), "up": F(steel, "bar"), "down": F(steel, "bar")})
            card, label = cards[k]
            m.box([x0, y0 + 5.5, 3.5], [x1, y0 + 12.8, 14], {"north": F(capsule_window(seed + k, card, label), "win%d" % k, False, 8),
                                                            "east": F(capsule_side(seed + 10 + k), "ws%d" % k), "west": F(capsule_side(seed + 20 + k), "ww%d" % k),
                                                            "up": F(cabf, "wu%d" % k)})
            m.box([x0, y0 + 12.8, 3.5], [x1, y0 + 13.25, 14], {"north": F(cabf, "lid%d" % k), "east": F(cabf, "lid%d" % k), "west": F(cabf, "lid%d" % k),
                                                              "up": F(cabf, "lu%d" % k)})
    m.build()


def gachapons():
    gachapon("gachapon", [((236, 236, 236), "200"), ((236, 236, 236), "300"), ((230, 60, 60), "300"), ((236, 236, 236), "100")],
             [((240, 130, 180), "ねこ"), ((60, 140, 220), "でんしゃ"), ((250, 200, 40), "おすし"), ((90, 190, 110), "かえる")], 200)
    gachapon("gachapon_alt", [((40, 120, 210), "300"), ((236, 236, 236), "200"), ((236, 236, 236), "400"), ((250, 200, 40), "200")],
             [((150, 80, 200), "おばけ"), ((240, 100, 60), "きょうりゅう"), ((60, 160, 160), "うさぎ"), ((230, 60, 60), "ロボ")], 300)


# ------------------------------------------------------------------------------------------------ ticket machine

def ticket_screen():
    def p(w, h):
        im = surface(w, h, (230, 238, 246), noise=1, grad=0.1, seed=121)
        rect(im, (0, 0, w, 11), (20, 90, 60))
        fit_text(im, (2, 1, w * 0.6, 10), "きっぷ  Tickets", (255, 255, 255))
        rrect(im, (int(w * 0.66), 2, w - 2, 9), 2, (250, 200, 40))
        fit_text(im, (int(w * 0.66) + 1, 2, w - 3, 9), "English", (40, 40, 40))
        fares = ["150", "190", "220", "260", "310", "350", "400", "450", "520"]
        bw, bh = (w - 10) // 3, (h - 30) // 3
        for i, f in enumerate(fares):
            x = 3 + (i % 3) * (bw + 2)
            y = 14 + (i // 3) * (bh + 2)
            rrect(im, (x, y, x + bw, y + bh), 2, (255, 255, 255), (120, 150, 190))
            digits(im, x + bw // 2 - 8, y + bh // 2 - 2, f, (20, 40, 90))
        y = h - 12
        rrect(im, (3, y, w // 2 - 2, h - 3), 2, (60, 170, 90))
        fit_text(im, (4, y + 1, w // 2 - 3, h - 4), "ICチャージ", (255, 255, 255))
        rrect(im, (w // 2 + 2, y, w - 3, h - 3), 2, (220, 70, 60))
        fit_text(im, (w // 2 + 3, y + 1, w - 4, h - 4), "とりけし", (255, 255, 255))
        im = glow(im, 0.2, 1.2)
        rect(im, (0, 0, w, 1), (30, 30, 30))
        rect(im, (0, h - 1, w, h), (30, 30, 30))
        return im
    return p


def ticket_sign():
    def p(w, h):
        im = surface(w, h, (24, 92, 58), noise=2, grad=0.25, seed=131)
        fit_text(im, (3, 1, int(w * 0.62), h - 1), "きっぷうりば", (255, 255, 255))
        fit_text(im, (int(w * 0.64), 2, w - 3, h - 2), "Tickets", (240, 240, 200))
        return glow(im, 0.3, 1)
    return p


def ticket_lower(c):
    """The lower front: the coin tray and where tickets and change come out, the note slot, the IC card slot."""
    def p(w, h):
        im = surface(w, h, c, noise=3, grad=0.1, seed=141)
        # route sticker strip
        rect(im, (4, 4, w - 4, 12), (30, 100, 60))
        fit_text(im, (6, 5, w - 6, 11), "ちねつ線  きっぷ・ICカードチャージ", (255, 255, 255))
        # the ticket and change outlet
        rrect(im, (6, h - 40, w - 6, h - 14), 3, (176, 180, 186), (110, 114, 120))
        rrect(im, (10, h - 34, w - 10, h - 18), 3, (36, 36, 40))
        text(im, (w / 2, h - 37), "きっぷ・おつり", 3.6, (30, 30, 30))
        # note slot and card slot, side by side
        rrect(im, (6, 18, w // 2 - 4, 34), 2, (40, 40, 44), (110, 110, 116))
        rect(im, (10, 25, w // 2 - 8, 27), (6, 6, 6))
        rect(im, (w // 4 - 1, 29, w // 4 + 2, 30), (80, 230, 110))
        text(im, (w / 4, 37), "お札", 3.6, (40, 40, 40))
        rrect(im, (w // 2 + 4, 18, w - 6, 34), 2, (40, 90, 170), (20, 50, 110))
        rect(im, (w // 2 + 8, 25, w - 10, 27), (6, 6, 6))
        text(im, (w * 0.75, 37), "ICカード", 3.6, (40, 40, 40))
        # receipt and call buttons
        rrect(im, (6, 42, 26, 50), 2, (250, 200, 40), (160, 120, 20))
        text(im, (16, 46), "よびだし", 3, (40, 30, 10))
        rrect(im, (30, 42, 50, 50), 2, (230, 230, 230), (140, 140, 140))
        text(im, (40, 46), "領収書", 3, (40, 40, 40))
        im = bevel(im, 20, -30, 1)
        return shade_edges(im, 0.9, 4)
    return p


def ticket_console(c):
    """Round the screen: the coin slot and a speaker grille on the sloping face."""
    def p(w, h):
        im = surface(w, h, mul(c, 0.9), noise=3, grad=0.1, seed=151)
        return bevel(im, 25, -25, 1)
    return p


def ticket_machine():
    c = (204, 206, 202)
    m = Model("ticket_machine")
    body = plain(c, 3, 0.12, 161, bev=False, edges=0.9)
    side = plain(mul(c, 0.95), 3, 0.12, 162, bev=False, edges=0.9, streak=0.3)
    dark = plain((50, 52, 56), 3, 0.1, 163, bev=False, edges=0)
    green = plain((24, 92, 58), 3, 0.1, 164, bev=False, edges=0)
    m.box([1, 0, 4.6], [15, 0.8, 15.6], {"north": F(dark, "foot"), "east": F(dark, "foot"), "west": F(dark, "foot")})
    # the lower cabinet, with the slots and the outlet
    m.box([0.5, 0.8, 4], [15.5, 14, 16], {"north": F(ticket_lower(c), "lower", False, 8), "east": F(side, "ls"), "west": F(side, "ls"),
                                          "south": F(body, "back")})
    # a ledge where the console starts
    m.box([0.3, 14, 3.6], [15.7, 14.8, 16], {"north": F(dark, "ledge"), "east": F(dark, "ledge"), "west": F(dark, "ledge"), "up": F(dark, "ledge_up"),
                                             "down": F(dark, "ledge")})
    # the upper cabinet, set back behind the console
    m.box([0.5, 14.8, 9], [15.5, 27.5, 16], {"north": F(body, "upper"), "east": F(side, "us"), "west": F(side, "us"), "south": F(body, "back")})
    # the cheeks either side of the sloping screen
    for x0, x1 in ((0.5, 2), (14, 15.5)):
        m.box([x0, 14.8, 4.2], [x1, 22, 9], {"north": F(body, "cheek"), "east": F(side, "ch"), "west": F(side, "ch"), "up": F(body, "chu")})
    # the screen, leaning back
    m.box([2, 15, 5.5], [14, 23.5, 6.3], {"north": F(ticket_screen(), "screen", True, 8), "east": F(dark, "sd"), "west": F(dark, "sd"),
                                         "up": F(dark, "sd"), "down": F(dark, "sd"), "south": F(dark, "sd")},
          rotation={"angle": -22.5, "axis": "x", "origin": [8, 15, 6]})
    # the coin slot box beside the screen top
    m.box([2, 22.2, 7.6], [14, 23.2, 9], {"north": F(dark, "slot"), "east": F(dark, "slot"), "west": F(dark, "slot"), "up": F(body, "slotu")})
    # the sign on top, lit
    m.box([0.3, 27.5, 7.6], [15.7, 31, 16], {"north": F(ticket_sign(), "sign", True, 8), "east": F(green, "gs"), "west": F(green, "gs"),
                                             "up": F(green, "gu"), "down": F(green, "gd"), "south": F(green, "gb")})
    m.build()


# ------------------------------------------------------------------------------------------------ post box

def post_front():
    def p(w, h):
        red = (200, 30, 32)
        im = surface(w, h, red, noise=3, grad=0.18, seed=171)
        # the two slots, labelled
        for i, (lab, x0, x1) in enumerate((("手紙・はがき", 4, w // 2 - 2), ("大型・速達", w // 2 + 2, w - 4))):
            text(im, ((x0 + x1) / 2, 6), lab, 4.4, (255, 255, 255))
            rrect(im, (x0, 11, x1, 18), 1, (36, 10, 10), (120, 20, 20))
            rect(im, (x0 + 1, 11, x1 - 1, 12), (10, 4, 4))
        # 〒 and POST
        fit_text(im, (w * 0.2, 30, w * 0.8, 62), "〒", (255, 255, 255))
        fit_text(im, (w * 0.25, 64, w * 0.75, 74), "POST", (255, 255, 255))
        # the collection times
        rect(im, (8, 82, w - 8, h - 14), (248, 246, 240), (150, 150, 150))
        fit_text(im, (10, 83, w - 10, 90), "取集時刻", (40, 40, 40))
        for i in range(4):
            rect(im, (12, 93 + i * 4, w - 12, 94 + i * 4), (90, 90, 90))
        # the keyhole
        rect(im, (w // 2 - 1, h - 9, w // 2 + 1, h - 5), (40, 10, 10))
        im = bevel(im, 30, -40, 1)
        return shade_edges(im, 0.86, 4)
    return p


def post_box():
    m = Model("post_box")
    red = plain((200, 30, 32), 3, 0.18, 181, bev=True, edges=0.86)
    redt = plain((210, 36, 36), 3, 0.05, 182, bev=False, edges=0.9)
    grey = plain((120, 122, 126), 3, 0.1, 183, bev=False, edges=0.9, streak=0.3)

    def side(w, h):
        im = surface(w, h, (200, 30, 32), noise=3, grad=0.18, seed=184)
        fit_text(im, (w * 0.2, h * 0.25, w * 0.8, h * 0.55), "〒", (255, 255, 255))
        return shade_edges(bevel(im, 30, -40, 1), 0.86, 3)
    m.box([5.5, 0, 6.5], [10.5, 6, 11.5], {"north": F(grey, "post"), "south": F(grey, "post"), "east": F(grey, "post"), "west": F(grey, "post")})
    m.box([4.5, 0, 5.5], [11.5, 0.6, 12.5], {"north": F(grey, "pl"), "south": F(grey, "pl"), "east": F(grey, "pl"), "west": F(grey, "pl"), "up": F(grey, "plu")})
    m.box([3, 6, 4.5], [13, 22, 12], {"north": F(post_front(), "front", False, 8), "south": F(red, "back"), "east": F(side, "side"), "west": F(side, "side"),
                                     "down": F(red, "under")})
    m.box([2.6, 22, 4.1], [13.4, 23, 12.4], {"north": F(redt, "lid"), "south": F(redt, "lid"), "east": F(redt, "lid"), "west": F(redt, "lid"),
                                             "up": F(red, "top"), "down": F(redt, "lid")})
    # hoods over the slots
    for x0, x1 in ((3.5, 7.7), (8.3, 12.5)):
        m.box([x0, 19.7, 3.8], [x1, 20.1, 4.5], {"north": F(redt, "hood"), "up": F(redt, "hood"), "down": F(plain((80, 14, 14), 2), "hood_d"),
                                                "east": F(redt, "hood"), "west": F(redt, "hood")})
    m.build()


# ------------------------------------------------------------------------------------------------ recycling bins

def bin_front(c, label, icon):
    def p(w, h):
        im = surface(w, h, (226, 230, 234), noise=3, grad=0.12, seed=191)
        # the hole, with its rubber rim
        ellipse(im, (w // 2 - 9, 4, w // 2 + 9, 18), c)
        ellipse(im, (w // 2 - 7, 6, w // 2 + 7, 16), (14, 14, 16))
        # the label
        rect(im, (3, 22, w - 3, 34), c)
        fit_text(im, (4, 23, w - 4, 33), label, (255, 255, 255))
        # the icon
        if icon == "can":
            cyl(im, (w // 2 - 4, 38, w // 2 + 4, 52), (190, 196, 204))
            rect(im, (w // 2 - 4, 43, w // 2 + 4, 46), c)
        else:
            bottle(im, w // 2 - 4, 37, 8, 17, (200, 220, 236), c, (250, 250, 250), random.Random(3))
        text(im, (w / 2, h - 4), "ここにすてないでね" if icon == "bottle" else "リサイクル", 3.2, (90, 90, 90))
        im = bevel(im, 25, -35, 1)
        return shade_edges(im, 0.86, 4)
    return p


def recycle_bins():
    m = Model("recycle_bin")
    for (x0, x1, c, label, icon, k) in ((0.8, 7.6, (30, 100, 190), "あきかん", "can", "c"), (8.4, 15.2, (40, 150, 80), "ペットボトル", "bottle", "b")):
        body = plain((226, 230, 234), 3, 0.12, 201, bev=True, edges=0.88)
        lid = plain(c, 3, 0.1, 202 if k == "c" else 203, bev=True, edges=0.9)
        m.box([x0, 0, 5], [x1, 13, 13], {"north": F(bin_front(c, label, icon), "front_" + k, False, 8), "east": F(body, "side"), "west": F(body, "side"),
                                        "south": F(body, "side")})
        m.box([x0 - 0.2, 13, 4.8], [x1 + 0.2, 14.2, 13.2], {"north": F(lid, "lid_" + k), "east": F(lid, "lid_" + k), "west": F(lid, "lid_" + k),
                                                           "south": F(lid, "lid_" + k), "up": F(lid, "lidu_" + k), "down": F(lid, "lid_" + k)})
    m.build()


# ------------------------------------------------------------------------------------------------ public phone

def phone_front():
    def p(w, h):
        g = (52, 150, 84)
        im = surface(w, h, g, noise=3, grad=0.16, seed=211)
        rect(im, (0, 0, w, 10), (238, 238, 232))
        fit_text(im, (3, 1, w - 3, 9), "公衆電話", (30, 110, 60))
        # the little screen
        rect(im, (8, 14, w - 8, 24), (30, 34, 30))
        rect(im, (10, 16, w - 10, 22), (120, 160, 110))
        digits(im, 12, 17, "10", (30, 50, 30))
        # coin slot and card slot
        rrect(im, (w - 18, 28, w - 6, 40), 2, (190, 194, 200), (120, 124, 130))
        rect(im, (w - 13, 30, w - 11, 38), (20, 20, 22))
        text(im, (w - 12, 43), "10円・100円", 2.8, (250, 250, 250))
        rrect(im, (6, 28, 30, 36), 2, (36, 36, 40))
        rect(im, (9, 31, 27, 33), (8, 8, 8))
        text(im, (18, 39.5), "テレホンカード", 2.8, (250, 250, 250))
        # keypad
        k0x, k0y = 14, 48
        keys = "123456789*0#"
        for i, kk in enumerate(keys):
            x = k0x + (i % 3) * 10
            y = k0y + (i // 3) * 9
            rrect(im, (x, y, x + 8, y + 7), 1, (236, 236, 232), (150, 150, 150))
            if kk.isdigit():
                digits(im, x + 3, y + 1, kk, (40, 40, 40))
        # the coin return and an emergency button
        rrect(im, (w - 18, 50, w - 6, 60), 2, (200, 40, 40))
        text(im, (w - 12, 55), "緊急", 3, (255, 255, 255))
        rrect(im, (w - 18, h - 18, w - 6, h - 6), 2, (40, 40, 44), (150, 150, 150))
        im = bevel(im, 30, -40, 1)
        return shade_edges(im, 0.86, 4)
    return p


def public_phone():
    m = Model("public_phone")
    g = plain((52, 150, 84), 3, 0.16, 221, bev=True, edges=0.86)
    gd = plain((36, 110, 60), 3, 0.1, 222, bev=True, edges=0.9)
    grey = plain((150, 152, 156), 3, 0.1, 223, bev=False, edges=0.9, streak=0.3)
    ivory = plain((236, 234, 226), 3, 0.1, 224, bev=True, edges=0.9)
    # the stand, the shelf
    m.box([5, 0, 6], [11, 10, 11], {"north": F(grey, "stand"), "east": F(grey, "stand"), "west": F(grey, "stand"), "south": F(grey, "stand")})
    m.box([4, 0, 5], [12, 0.6, 12], {"north": F(grey, "pl"), "east": F(grey, "pl"), "west": F(grey, "pl"), "south": F(grey, "pl"), "up": F(grey, "plu")})
    m.box([2.5, 10, 3.5], [13.5, 11, 12], {"north": F(ivory, "shelf"), "east": F(ivory, "shelf"), "west": F(ivory, "shelf"), "south": F(ivory, "shelf"),
                                           "up": F(ivory, "shelfu"), "down": F(ivory, "shelfd")})
    # the phone
    m.box([3.5, 11, 6], [12.5, 24, 11.5], {"north": F(phone_front(), "front", False, 8), "east": F(g, "side"), "west": F(g, "side"),
                                           "south": F(g, "back"), "up": F(g, "top")})
    # the handset on its cradle at the left
    m.box([2, 13.5, 6.6], [3.5, 22.5, 9.4], {"north": F(gd, "hs"), "east": F(gd, "hs"), "west": F(gd, "hsw"), "south": F(gd, "hs"),
                                             "up": F(gd, "hsu"), "down": F(gd, "hsu")})
    m.box([1.6, 20.5, 6.2], [3.5, 23.5, 9.8], {"north": F(gd, "ear"), "east": F(gd, "ear"), "west": F(gd, "ear"), "south": F(gd, "ear"),
                                               "up": F(gd, "earu"), "down": F(gd, "earu")})
    m.box([1.6, 12.5, 6.2], [3.5, 15.5, 9.8], {"north": F(gd, "ear"), "east": F(gd, "ear"), "west": F(gd, "ear"), "south": F(gd, "ear"),
                                               "up": F(gd, "earu"), "down": F(gd, "earu")})
    # the cord, in a loop below
    m.box([2.4, 8, 7.6], [3, 12.5, 8.2], {"north": F(plain((30, 30, 30), 2), "cord"), "east": F(plain((30, 30, 30), 2), "cord"),
                                          "west": F(plain((30, 30, 30), 2), "cord"), "south": F(plain((30, 30, 30), 2), "cord")})
    m.build()


# ------------------------------------------------------------------------------------------------ bike rack

def bike_rack():
    """Front-wheel slots in galvanised steel, four bikes' worth, with the number plates on the rail."""
    m = Model("bike_rack")
    steel = plain((168, 172, 176), 4, 0.1, 231, bev=False, edges=0, streak=0.6)
    dsteel = plain((120, 124, 128), 4, 0.1, 232, bev=False, edges=0, streak=0.6)

    def plate(n):
        def p(w, h):
            im = surface(w, h, (250, 210, 40), noise=2, grad=0.1, seed=233 + n)
            digits(im, w // 2 - 2, h // 2 - 2, str(n), (30, 30, 30))
            return im
        return p
    all6 = lambda f: {d: f for d in DIRS}
    # the rails along the ground
    m.box([0, 0, 1], [16, 0.8, 2.2], all6(F(steel, "rail")))
    m.box([0, 0, 12.5], [16, 0.8, 13.7], all6(F(steel, "rail")))
    # the back bar, on posts at the ends
    m.box([0, 6, 13], [16, 6.8, 13.8], all6(F(steel, "bar")))
    for x in (0.3, 15):
        m.box([x, 0.8, 13], [x + 0.7, 6, 13.8], all6(F(dsteel, "post")))
    for i in range(4):
        x = 2 + i * 4
        # the two guides a front wheel drops between, rising towards the back
        for gx in (x - 0.75, x + 0.35):
            m.box([gx, 0.8, 2], [gx + 0.4, 1.4, 12.6], all6(F(steel, "guide")))
            m.box([gx, 1.4, 8], [gx + 0.4, 5.2, 8.6], all6(F(steel, "up")))
            m.box([gx, 5.2, 8], [gx + 0.4, 5.8, 13], all6(F(steel, "top")))
        m.box([x - 0.75, 0.8, 1.2], [x + 0.75, 2.4, 1.6], {"north": F(plate(i + 1), "plate%d" % i, False, 8), "up": F(steel, "pu"),
                                                         "east": F(steel, "pu"), "west": F(steel, "pu")})
    m.build()


# ------------------------------------------------------------------------------------------------ the rest

def empty(name, particle):
    write_json(ROOT + "models/block/" + name + ".json", {"textures": {"particle": particle}})


def states():
    machines = ["drink_machine_white", "drink_machine_red", "drink_machine_blue", "drink_machine_green", "cigarette_machine",
                "ticket_machine", "post_box", "recycle_bin", "public_phone", "bike_rack"]
    for name in machines:
        write_json(ROOT + "blockstates/" + name + ".json", {"variants": facing_state(name, "kokuhaku:block/" + name)})
    v = {}
    v.update(facing_state("gachapon", "kokuhaku:block/gachapon", ",alt=false"))
    v.update(facing_state("gachapon", "kokuhaku:block/gachapon_alt", ",alt=true"))
    write_json(ROOT + "blockstates/gachapon.json", {"variants": v})
    empty("machine_top", "kokuhaku:block/drink_machine_white")
    vt = {}
    for lit in ("false", "true"):
        for d in ("north", "east", "south", "west"):
            vt["facing=%s,lit=%s" % (d, lit)] = {"model": "kokuhaku:block/machine_top"}
    write_json(ROOT + "blockstates/machine_top.json", {"variants": vt})
    # The first vending machine, which had no facing: now the white drinks machine, front to the south as before.
    write_json(ROOT + "blockstates/vending_machine.json", {"variants": {"": {"model": "kokuhaku:block/drink_machine_white", "y": 180}}})


if __name__ == "__main__":
    os.makedirs(ROOT + "textures/block", exist_ok=True)
    drink_machines()
    cigarette_machine()
    gachapons()
    ticket_machine()
    post_box()
    recycle_bins()
    public_phone()
    bike_rack()
    states()
    print("done")
