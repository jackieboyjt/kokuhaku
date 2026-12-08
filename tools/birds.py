"""Writes the bird models for the countryside (crows, herons, gulls) and the broom, and their textures.
Every bird is a handful of boxes painted from one 16x16 sheet of colour swatches. Run from the project root:
    python3 tools/birds.py
"""
import json, random
from PIL import Image

ROOT = 'src/main/resources/assets/kokuhaku'
SWATCH = {  # name: (column, row) on the sheet, 4x4 pixels each
    'black': (0, 0), 'grey': (1, 0), 'white': (2, 0), 'beak': (3, 0),
    'dark': (0, 1), 'leg': (1, 1), 'pink': (2, 1), 'gull': (3, 1),
    'tip': (0, 2), 'crest': (1, 2),
}
COLOUR = {'black': 0x1C1C24, 'grey': 0x9CA0A8, 'white': 0xF0F0EC, 'beak': 0xE0A42C, 'dark': 0x50545C, 'leg': 0xA48C5C,
          'pink': 0xD4A098, 'gull': 0xB8BEC8, 'tip': 0x141416, 'crest': 0x26262A}


def sheet():
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    rnd = random.Random(7)
    for name, (cx, cy) in SWATCH.items():
        c = COLOUR[name]
        for y in range(4):
            for x in range(4):
                v = 0.92 + rnd.random() * 0.14
                img.putpixel((cx * 4 + x, cy * 4 + y), tuple(min(255, int(((c >> s) & 255) * v)) for s in (16, 8, 0)) + (255,))
    img.save(f'{ROOT}/textures/item/bird.png')


def box(frm, to, colour, rot=None):
    cx, cy = SWATCH[colour]
    uv = [cx * 4 + 0.5, cy * 4 + 0.5, cx * 4 + 3.5, cy * 4 + 3.5]
    e = {'from': frm, 'to': to, 'faces': {f: {'texture': '#t', 'uv': uv} for f in ('north', 'south', 'east', 'west', 'up', 'down')}}
    if rot:
        axis, angle, origin = rot
        e['rotation'] = {'axis': axis, 'angle': angle, 'origin': origin}
    return e


def model(name, elements):
    m = {'textures': {'t': 'kokuhaku:item/bird', 'particle': 'kokuhaku:item/bird'}, 'elements': elements,
         'display': {'gui': {'rotation': [20, 135, 0], 'scale': [1.2, 1.2, 1.2]}}}
    with open(f'{ROOT}/models/item/{name}.json', 'w') as f:
        json.dump(m, f, indent=1)


# Everything faces +z (south), feet at y 0, centred on x 8. The display puts y 0 half a block under the entity.

def crow(flying):
    e = [box([7, 2, 5], [9, 4.5, 10.5], 'black', ('x', -22.5, [8, 3, 8])),           # body, tail end low
         box([7.2, 3.8, 9.4], [8.8, 5.6, 11.4], 'black'),                              # head
         box([7.6, 4.1, 11.4], [8.4, 4.9, 13.2], 'dark'),                              # beak
         box([7.3, 1.8, 2.2], [8.7, 2.5, 5.6], 'black', ('x', -22.5, [8, 2, 5]))]      # tail
    if flying:
        e += [box([0.5, 3.6, 6.5], [7, 4.1, 9.5], 'black', ('z', -22.5, [7, 4, 8])),
              box([9, 3.6, 6.5], [15.5, 4.1, 9.5], 'black', ('z', 22.5, [9, 4, 8]))]
    else:
        e += [box([7.3, 0, 7.4], [7.7, 2.2, 7.8], 'dark'), box([8.3, 0, 7.4], [8.7, 2.2, 7.8], 'dark')]
    return e


def heron(feeding):
    e = [box([7.4, 0, 7.6], [7.9, 7, 8.1], 'leg'), box([8.1, 0, 7.6], [8.6, 7, 8.1], 'leg'),      # legs
         box([6.6, 6.6, 4.5], [9.4, 9.6, 10.5], 'grey', ('x', 22.5, [8, 8, 8])),                # body, tail low
         box([6.8, 7.2, 1.5], [9.2, 8.2, 5], 'dark', ('x', 22.5, [8, 8, 5]))]                   # tail feathers
    if feeding:
        e += [box([7.5, 6.5, 10], [8.5, 9.5, 11], 'white', ('x', -45, [8, 9, 10.5])),            # neck reaching down
              box([7.3, 4.3, 12.3], [8.7, 6, 14.3], 'white'),                                   # head, low
              box([7.4, 5.4, 12.6], [8.6, 6.1, 14], 'crest'),
              box([7.75, 3, 14], [8.25, 4.8, 15], 'beak', ('x', -45, [8, 4.8, 14]))]
    else:
        e += [box([7.5, 9, 9], [8.5, 14, 10], 'white', ('x', 22.5, [8, 9, 9.5])),               # neck
              box([7.3, 13.5, 10.6], [8.7, 15.2, 12.6], 'white'),                               # head
              box([7.4, 14.6, 9.4], [8.6, 15.3, 12.4], 'crest'),                                # black crest
              box([7.75, 13.9, 12.6], [8.25, 14.4, 15.8], 'beak')]                               # dagger beak
    return e


def gull(flying):
    e = [box([6.8, 2, 4.6], [9.2, 4.6, 10.4], 'white'),                    # body
         box([6.6, 4.2, 3.8], [9.4, 4.9, 9.6], 'gull'),                    # folded wings on the back
         box([7, 4.2, 9.2], [9, 6.2, 11.2], 'white'),                      # head
         box([7.6, 4.7, 11.2], [8.4, 5.3, 12.8], 'beak'),                  # beak
         box([7.1, 2.8, 2.8], [8.9, 3.6, 4.6], 'tip')]                     # tail tip
    if flying:
        e += [box([0, 4.2, 6], [6.8, 4.6, 8.8], 'gull', ('z', -22.5, [6.8, 4.4, 7])),
              box([9.2, 4.2, 6], [16, 4.6, 8.8], 'gull', ('z', 22.5, [9.2, 4.4, 7])),
              box([0, 4.2, 6], [2, 4.7, 8.8], 'tip', ('z', -22.5, [6.8, 4.4, 7])),
              box([14, 4.2, 6], [16, 4.7, 8.8], 'tip', ('z', 22.5, [9.2, 4.4, 7]))]
    else:
        e += [box([7.4, 0, 7.2], [7.8, 2, 7.6], 'pink'), box([8.2, 0, 7.2], [8.6, 2, 7.6], 'pink')]
    return e


def broom():
    # A temple broom: a bamboo handle, a fat bundle of twigs at the end. Drawn diagonally like any tool.
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    for i in range(0, 10):
        img.putpixel((i, 15 - i), (150, 128, 70, 255) if i % 3 == 0 else (196, 168, 96, 255))
    rnd = random.Random(3)
    for y in range(0, 8):
        for x in range(8, 16):
            d = (x - 8) + (7 - y)
            if d < 4 or d > 11:
                continue
            v = rnd.randint(0, 40)
            img.putpixel((x, y), (120 + v, 92 + v, 46 + v // 2, 255))
    img.putpixel((9, 6), (90, 60, 30, 255))
    img.putpixel((10, 5), (90, 60, 30, 255))
    img.save(f'{ROOT}/textures/item/broom.png')
    m = {'parent': 'minecraft:item/handheld', 'textures': {'layer0': 'kokuhaku:item/broom'},
         'display': {'thirdperson_righthand': {'rotation': [0, -90, -15], 'translation': [0, 1, -2], 'scale': [1.6, 1.6, 1.6]}}}
    with open(f'{ROOT}/models/item/broom.json', 'w') as f:
        json.dump(m, f, indent=1)


sheet()
model('crow', crow(False))
model('crow_flying', crow(True))
model('heron', heron(False))
model('heron_feeding', heron(True))
model('gull', gull(False))
model('gull_flying', gull(True))
broom()
print('birds and broom written')
