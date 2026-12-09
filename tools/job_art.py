#!/usr/bin/env python3
"""
Paints the little pixel pictures of what goes over the counter at a part-time job (the konbini's shopping, the
station kiosk's tickets and snacks, the library's returns) and the vending machine's drinks, in the same 16x16,
dark-outlined style as icons.png. Each picture is drawn flat, then given its outline and a touch of shading.

Run from the project root:  python3 tools/job_art.py
Writes src/main/resources/assets/kokuhaku/textures/gui/goods.png (8 across, 16 pixels each). The order is GoodsArt's.
Needs Pillow.
"""
from PIL import Image, ImageDraw

OUT = "src/main/resources/assets/kokuhaku/textures/gui/goods.png"
S = 16
COLS = 8
INK = (26, 20, 24, 255)


def c(hexv, a=255):
    return ((hexv >> 16) & 255, (hexv >> 8) & 255, hexv & 255, a)


def shade(col, k):
    return tuple(max(0, min(255, int(v * k))) for v in col[:3]) + (col[3],)


def new():
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    return im, ImageDraw.Draw(im)


def rect(d, x0, y0, x1, y1, col):
    d.rectangle([x0, y0, x1, y1], fill=col)


def px(d, x, y, col):
    d.point((x, y), fill=col)


def finish(im, light=True):
    """The dark outline round everything, and a lighter left edge and darker right edge on each colour run."""
    src = im.copy()
    w, h = im.size
    a = src.load()
    o = im.load()
    for y in range(h):
        for x in range(w):
            if a[x, y][3] != 0:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < w and 0 <= ny < h and a[nx, ny][3] != 0 and a[nx, ny][:3] != INK[:3]:
                    o[x, y] = INK
                    break
    if light:
        for y in range(h):
            for x in range(w):
                p = a[x, y]
                if p[3] == 0 or p[:3] == INK[:3]:
                    continue
                left = a[x - 1, y] if x > 0 else (0, 0, 0, 0)
                right = a[x + 1, y] if x < w - 1 else (0, 0, 0, 0)
                if left[3] == 0:
                    o[x, y] = shade(p, 1.12)
                elif right[3] == 0:
                    o[x, y] = shade(p, 0.80)
    return im


# ---------------------------------------------------------------------------------------------------- the goods

def melon_bread():
    im, d = new()
    d.ellipse([2, 4, 13, 13], fill=c(0xE8C860))
    d.ellipse([3, 4, 12, 9], fill=c(0xF2D878))
    # The crust's criss-cross, kept inside the bun.
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).ellipse([3, 5, 12, 11], fill=255)
    lines = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ld = ImageDraw.Draw(lines)
    for i in range(0, 16, 3):
        ld.line([(i, 4), (i + 7, 12)], fill=c(0xC8A040))
        ld.line([(i + 7, 4), (i, 12)], fill=c(0xC8A040))
    im.paste(lines, (0, 0), Image.composite(lines, Image.new("RGBA", (S, S)), mask).getchannel("A"))
    rect(d, 3, 12, 12, 13, c(0xC89838))
    return finish(im)


def onigiri():
    im, d = new()
    d.polygon([(8, 2), (14, 13), (2, 13)], fill=c(0xF4F0EA))
    rect(d, 5, 10, 10, 13, c(0x203028))
    px(d, 7, 5, c(0xE0D8D0))
    px(d, 9, 7, c(0xE0D8D0))
    px(d, 6, 8, c(0xE0D8D0))
    return finish(im)


def tea_bottle():
    im, d = new()
    rect(d, 6, 1, 9, 2, c(0x2E8A48))
    rect(d, 6, 3, 9, 4, c(0xD8ECE0))
    rect(d, 5, 5, 10, 14, c(0xCFE6D6))
    rect(d, 5, 7, 10, 11, c(0x3A9A58))
    px(d, 7, 8, c(0xF4F0EA))
    px(d, 8, 9, c(0xF4F0EA))
    rect(d, 6, 12, 9, 13, c(0xA8D0B4))
    return finish(im)


def ramen_cup():
    im, d = new()
    d.polygon([(3, 4), (12, 4), (11, 14), (4, 14)], fill=c(0xF0ECE4))
    rect(d, 3, 7, 12, 9, c(0xD02838))
    rect(d, 2, 2, 13, 3, c(0xE8C860))
    px(d, 7, 8, c(0xF8E070))
    px(d, 8, 8, c(0xF8E070))
    rect(d, 5, 11, 10, 11, c(0xC8C0B8))
    return finish(im)


def milk():
    im, d = new()
    d.polygon([(4, 5), (8, 1), (11, 5)], fill=c(0xE4E8F0))
    rect(d, 4, 5, 11, 14, c(0xF4F4F6))
    rect(d, 4, 8, 11, 11, c(0x3060B0))
    px(d, 6, 9, c(0xF4F4F6))
    px(d, 7, 10, c(0xF4F4F6))
    px(d, 9, 9, c(0xF4F4F6))
    rect(d, 8, 1, 8, 2, c(0xC8CCD8))
    return finish(im)


def eggs():
    im, d = new()
    rect(d, 1, 8, 14, 13, c(0xA8B0A0))
    for x in (2, 6, 10):
        d.ellipse([x, 4, x + 3, 9], fill=c(0xF0E4D0))
    rect(d, 1, 10, 14, 10, c(0x909888))
    return finish(im)


def rice():
    im, d = new()
    d.polygon([(3, 3), (12, 3), (13, 14), (2, 14)], fill=c(0xF0ECE0))
    rect(d, 4, 2, 11, 3, c(0xD8D0C0))
    rect(d, 3, 7, 12, 11, c(0xD02838))
    rect(d, 6, 8, 9, 10, c(0xF4F0EA))
    px(d, 5, 5, c(0x5A8A40))
    px(d, 6, 4, c(0x5A8A40))
    return finish(im)


def curry():
    im, d = new()
    rect(d, 2, 4, 13, 13, c(0xF0B830))
    rect(d, 2, 4, 13, 5, c(0xD89820))
    d.ellipse([6, 7, 11, 12], fill=c(0x8A4A20))
    d.ellipse([7, 8, 10, 10], fill=c(0xB06830))
    rect(d, 3, 7, 4, 8, c(0xD02838))
    return finish(im)


def pocky():
    im, d = new()
    for x in (5, 7, 9):
        rect(d, x, 1, x, 5, c(0x5A3018))
        rect(d, x, 3, x, 5, c(0x3A1C10))
    rect(d, 3, 5, 12, 14, c(0xD8202C))
    rect(d, 4, 7, 11, 8, c(0xF4F0EA))
    rect(d, 4, 10, 11, 10, c(0x7A1018))
    return finish(im)


def tofu():
    im, d = new()
    rect(d, 2, 5, 13, 13, c(0xC8D4E0))
    rect(d, 3, 6, 12, 12, c(0xF8F6EE))
    rect(d, 3, 6, 12, 7, c(0xFFFFFF))
    rect(d, 2, 9, 13, 9, c(0x4870B0))
    return finish(im)


def natto():
    im, d = new()
    rect(d, 2, 6, 13, 13, c(0xF0ECE4))
    rect(d, 2, 4, 13, 6, c(0xE4DED4))
    rect(d, 5, 8, 10, 11, c(0xE8C030))
    px(d, 7, 9, c(0xD02838))
    px(d, 8, 10, c(0xD02838))
    return finish(im)


def soy():
    im, d = new()
    rect(d, 6, 1, 9, 3, c(0xD02838))
    rect(d, 7, 4, 8, 5, c(0x3A1810))
    d.polygon([(7, 5), (8, 5), (11, 8), (11, 14), (4, 14), (4, 8)], fill=c(0x3A1810))
    rect(d, 5, 9, 10, 12, c(0xF0E8D8))
    rect(d, 7, 10, 8, 11, c(0x202020))
    return finish(im)


def ticket(paper=0xF2E6C8, mark=0xD02838, corner=0x3060B0, back=False):
    """A train ticket: the stop's colour across the top, the fare printed under it, a magnetic stripe.
    A return has a second half, torn along a perforation."""
    im, d = new()
    if back:
        rect(d, 1, 2, 12, 8, shade(c(paper), 0.9))
        rect(d, 1, 7, 12, 7, c(0x3A3438))
        rect(d, 3, 3, 6, 3, c(mark))
    rect(d, 1, 5 if back else 4, 14, 12 if back else 11, c(paper))
    top = 5 if back else 4
    rect(d, 1, top + 5, 14, top + 6, c(0x3A3438))
    rect(d, 3, top + 1, 7, top + 1, c(mark))
    rect(d, 3, top + 3, 11, top + 3, c(0x8A7A6A))
    px(d, 13, top + 1, c(corner))
    if back:
        for x in range(2, 14, 2):
            px(d, x, top, c(0xC8BCA4))
    return finish(im)


def gum():
    im, d = new()
    rect(d, 2, 6, 13, 11, c(0x40B070))
    rect(d, 2, 6, 4, 11, c(0xF4F0EA))
    rect(d, 6, 8, 11, 9, c(0xE8F8E8))
    return finish(im)


def newspaper():
    im, d = new()
    rect(d, 2, 3, 13, 13, c(0xE4E0D8))
    rect(d, 3, 4, 12, 5, c(0x2A2428))
    for y in (7, 9, 11):
        rect(d, 3, y, 7, y, c(0x8A8480))
        rect(d, 9, y, 12, y, c(0x8A8480))
    rect(d, 9, 7, 12, 9, c(0x6A6460))
    return finish(im)


def can(body, band, mark):
    im, d = new()
    rect(d, 5, 2, 10, 2, c(0xB8B8C0))
    rect(d, 4, 3, 11, 14, c(body))
    rect(d, 4, 6, 11, 10, c(band))
    px(d, 7, 8, c(mark))
    px(d, 8, 8, c(mark))
    px(d, 7, 7, c(mark))
    rect(d, 4, 13, 11, 14, c(0xA0A0A8))
    return finish(im)


def umbrella():
    im, d = new()
    d.polygon([(7, 1), (10, 3), (9, 11), (7, 11)], fill=c(0xD4DCE4))
    rect(d, 7, 2, 7, 10, c(0xB0BCC8))
    rect(d, 8, 11, 8, 13, c(0x5A4A3A))
    rect(d, 5, 13, 8, 14, c(0x5A4A3A))
    rect(d, 5, 12, 5, 12, c(0x5A4A3A))
    return finish(im)


def book(cover, band):
    im, d = new()
    rect(d, 3, 2, 12, 14, c(cover))
    rect(d, 3, 2, 4, 14, shade(c(cover), 0.7))
    rect(d, 12, 3, 13, 14, c(0xF0E8D8))
    rect(d, 6, 4, 10, 6, c(band))
    rect(d, 6, 9, 10, 9, shade(c(cover), 1.3))
    rect(d, 6, 11, 9, 11, shade(c(cover), 1.3))
    return finish(im)


def main():
    goods = [
        melon_bread(), onigiri(), tea_bottle(), ramen_cup(), milk(), eggs(), rice(), curry(),
        pocky(), tofu(), natto(), soy(), ticket(), gum(), newspaper(), can(0x6A4028, 0xE8D8B8, 0x6A4028),
        umbrella(), book(0x8A2030, 0xE8D8A8), book(0x2A4A7A, 0xF0E8D8), book(0x3A6A40, 0xE8C860),
        book(0xC8B898, 0x2A2428), book(0x404458, 0xD02838), book(0x7A5A9A, 0xF0E8D8), book(0xC86A30, 0x2A2428),
        book(0x4A7A8A, 0xF4F0EA), can(0xD02030, 0xF4F0EA, 0xD02030),
        ticket(0xE4F0DC, 0x2E8A48, 0xD02838), ticket(0xE8E4F2, 0x3060B0, 0xE8C030, back=True),
    ]
    rows = (len(goods) + COLS - 1) // COLS
    sheet = Image.new("RGBA", (COLS * S, rows * S), (0, 0, 0, 0))
    for i, g in enumerate(goods):
        sheet.paste(g, ((i % COLS) * S, (i // COLS) * S))
    sheet.save(OUT)
    print("wrote", OUT, sheet.size, len(goods), "pictures")


if __name__ == "__main__":
    main()
