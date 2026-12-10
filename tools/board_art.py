#!/usr/bin/env python3
"""The suspect board on your bedroom wall: a corkboard two blocks wide with
photos, notes and red string. Writes both halves' textures, their models and
the blockstate. Run from the repository root."""
import json
import random
from PIL import Image, ImageDraw

ASSETS = "src/main/resources/assets/kokuhaku"
W, H = 64, 28  # the face, two texture pixels to a model pixel
TOP = 2        # the face starts this far down its 32x32 texture (model y 15 -> v 1)

rnd = random.Random(1987)


def cork():
    img = Image.new("RGBA", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            base = (156, 112, 70)
            n = rnd.randint(-14, 12)
            # Coarse grains of cork, some dark, a few light.
            if rnd.random() < 0.08:
                n -= rnd.randint(18, 34)
            elif rnd.random() < 0.04:
                n += rnd.randint(12, 22)
            px[x, y] = tuple(max(0, min(255, c + n)) for c in base) + (255,)
    return img


def frame(img):
    d = ImageDraw.Draw(img)
    wood, dark, light = (74, 48, 30, 255), (48, 30, 18, 255), (102, 70, 44, 255)
    d.rectangle([0, 0, W - 1, H - 1], outline=dark)
    d.rectangle([1, 1, W - 2, H - 2], outline=wood)
    d.line([1, 1, W - 2, 1], fill=light)
    for x in range(2, W - 2, 3):
        if rnd.random() < 0.5:
            img.putpixel((x, H - 2), dark)


def photo(img, x, y, hair, crossed=False):
    """A little polaroid, 9 x 11: a face and her hair, a wider strip under it."""
    d = ImageDraw.Draw(img)
    d.rectangle([x + 1, y + 1, x + 9, y + 11], fill=(40, 26, 16, 120))  # its shadow on the cork
    d.rectangle([x, y, x + 8, y + 10], fill=(232, 226, 214, 255))
    d.rectangle([x + 1, y + 1, x + 7, y + 7], fill=(58, 60, 72, 255))
    d.rectangle([x + 3, y + 3, x + 5, y + 6], fill=(226, 190, 164, 255))  # face
    d.rectangle([x + 2, y + 2, x + 6, y + 3], fill=hair)
    d.point([(x + 2, y + 4), (x + 6, y + 4), (x + 2, y + 5), (x + 6, y + 5)], fill=hair)
    d.rectangle([x + 2, y + 7, x + 6, y + 7], fill=(30, 34, 52, 255))  # shoulders
    if crossed:
        red = (178, 20, 30, 255)
        d.line([x + 1, y + 1, x + 7, y + 7], fill=red)
        d.line([x + 7, y + 1, x + 1, y + 7], fill=red)


def card(img, x, y, w, h, paper=(236, 228, 196, 255), lines=3):
    d = ImageDraw.Draw(img)
    d.rectangle([x + 1, y + 1, x + w, y + h], fill=(40, 26, 16, 110))
    d.rectangle([x, y, x + w - 1, y + h - 1], fill=paper)
    for i in range(lines):
        ly = y + 2 + i * 2
        if ly >= y + h - 1:
            break
        d.line([x + 1, ly, x + rnd.randint(w // 2, w - 2), ly], fill=(120, 116, 120, 255))


def pin(img, x, y):
    img.putpixel((x, y), (214, 32, 44, 255))
    img.putpixel((x + 1, y), (150, 16, 26, 255))
    img.putpixel((x, y + 1), (150, 16, 26, 255))


def string(img, a, b):
    d = ImageDraw.Draw(img)
    d.line([a, b], fill=(186, 24, 36, 255))


def board():
    img = cork()
    frame(img)
    hairs = [(24, 20, 20, 255), (190, 150, 70, 255), (120, 66, 34, 255), (170, 52, 40, 255),
             (210, 150, 170, 255), (190, 190, 200, 255)]
    tops = [(4, 3), (15, 3), (26, 3), (37, 3)]
    bottoms = [(8, 15), (21, 15)]
    pins = [(x + 4, y) for x, y in tops + bottoms] + [(55, 4), (53, 15), (38, 17)]
    # The string first, so it runs behind what's pinned over it and only shows between.
    hub = pins[8]
    for i in (0, 2, 4):
        string(img, pins[i], hub)
    string(img, hub, pins[7])
    string(img, pins[6], pins[7])
    # A row of girls along the top and two below, three already crossed off.
    for i, (x, y) in enumerate(tops):
        photo(img, x, y, hairs[i], crossed=i in (1, 3))
    photo(img, *bottoms[0], hairs[4])
    photo(img, *bottoms[1], hairs[5], crossed=True)
    # Notes on the right, and the one in the middle the string comes back to.
    card(img, 50, 4, 11, 8)
    card(img, 48, 15, 12, 9, paper=(226, 222, 210, 255), lines=4)
    card(img, 34, 17, 10, 7, paper=(246, 212, 214, 255), lines=2)
    for p in pins:
        pin(img, *p)
    return img


def save_halves(img):
    for name, x0 in (("suspect_board_left", 0), ("suspect_board_right", 32)):
        tex = Image.new("RGBA", (32, 32), (74, 48, 30, 255))
        tex.paste(img.crop((x0, 0, x0 + 32, H)), (0, TOP))
        tex.save(f"{ASSETS}/textures/block/{name}.png")


def model(name, edge):
    """One half: the face out front, the frame's edges round it. edge: which side has the frame's end (east or west)."""
    t = f"kokuhaku:block/{name}"
    faces = {
        "north": {"uv": [0, 1, 16, 15], "texture": "#t"},
        "up": {"uv": [0, 1, 16, 1.5], "texture": "#t"},
        "down": {"uv": [0, 14.5, 16, 15], "texture": "#t"},
        edge: {"uv": [0, 1, 0.5, 15] if edge == "east" else [15.5, 1, 16, 15], "texture": "#t"},
    }
    m = {"ambientocclusion": False, "textures": {"particle": t, "t": t},
         "elements": [{"from": [0, 1, 15], "to": [16, 15, 16], "faces": faces}]}
    with open(f"{ASSETS}/models/block/{name}.json", "w") as f:
        json.dump(m, f)


def blockstate():
    rot = {"north": 0, "east": 90, "south": 180, "west": 270}
    variants = {}
    for facing, y in rot.items():
        for right in (False, True):
            v = {"model": "kokuhaku:block/suspect_board_" + ("right" if right else "left")}
            if y:
                v["y"] = y
            variants[f"facing={facing},right={'true' if right else 'false'}"] = v
    with open(f"{ASSETS}/blockstates/suspect_board.json", "w") as f:
        json.dump({"variants": variants}, f)


if __name__ == "__main__":
    save_halves(board())
    # Facing north you look south: your left is east, so the left half's open end is west and its frame's end east.
    model("suspect_board_left", "east")
    model("suspect_board_right", "west")
    blockstate()
    import sys
    if len(sys.argv) > 1:
        rnd.seed(1987)
        board().resize((W * 8, H * 8), Image.NEAREST).save(sys.argv[1])
