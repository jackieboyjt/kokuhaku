#!/usr/bin/env python3
"""
Lays out Minamidai, the new neighbourhood in the valley south of the old town, and writes it twice:

  src/main/resources/data/kokuhaku/neighbourhood.txt  what world/town/Neighbourhood.java builds, line by line;
  src/main/resources/data/kokuhaku/town.txt           its walkways, as NODE/LINK/CROSS lines appended between markers.

Run it again after changing the layout (or after tools/MapNav rewrites town.txt): it replaces its own block, so the
two files always agree. Usage: python3 tools/neighbourhood.py
"""
import os, re

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
RES = os.path.join(ROOT, 'src/main/resources/data/kokuhaku')
TOWN = os.path.join(RES, 'town.txt')
SPEC = os.path.join(RES, 'neighbourhood.txt')
BEGIN, END = '# neighbourhood begin (tools/neighbourhood.py)', '# neighbourhood end'
Y = 22

spec = []          # lines for neighbourhood.txt
taken = set()      # (x, z) columns something's been put on


def rect(kind, x1, z1, x2, z2, *more, claim=True):
    x1, x2 = min(x1, x2), max(x1, x2)
    z1, z2 = min(z1, z2), max(z1, z2)
    spec.append(' '.join(str(v) for v in (kind, x1, z1, x2, z2) + more))
    if claim:
        for x in range(x1, x2 + 1):
            for z in range(z1, z2 + 1):
                taken.add((x, z))


def free(x1, z1, x2, z2):
    return all((x, z) not in taken for x in range(min(x1, x2), max(x1, x2) + 1) for z in range(min(z1, z2), max(z1, z2) + 1))


# ------------------------------------------------------------------ streets
# S1 runs north-south from the tunnel to the coast road; S2 crosses it east-west; S3 is the coast road out to the
# main street. Each: pavement, a seven-wide road with a ramped kerb each side, pavement.
S1_W, S1_ROAD, S1_E = (-743, -740), (-739, -733), (-732, -729)
S1_Z = (21, 113)
S2_N, S2_ROAD, S2_S = (60, 63), (64, 70), (71, 74)
S2_X = (-800, -697)
S3_N, S3_ROAD, S3_S = (113, 116), (117, 123), (124, 127)
S3_X = (-800, -660)
LANE_Z = (96, 98)          # a narrow lane west off S1, asphalt with no kerbs
LANE_X = (-800, -744)
RIVER = (-807, -804)       # the stream's water, and the path along it
RIVER_PATH = (-803, -801)
RIVER_Z = (26, 132)
TUNNEL_X = (-744, -739)    # inside: walls one further out each side
TUNNEL_Z = (-30, 20)

# The road surfaces: S1 from the square at the tunnel mouth to the coast road, S2 and S3 their whole length.
rect('ROAD', S1_ROAD[0], S1_Z[0] + 8, S1_ROAD[1], S3_ROAD[0] - 1, 'Z')
rect('ROAD', S2_X[0] + 4, S2_ROAD[0], S2_X[1], S2_ROAD[1], 'X')
rect('ROAD', S3_X[0] + 4, S3_ROAD[0], S3_X[1], S3_ROAD[1], 'X')
# Where the roads meet, plain asphalt with no kerb across the junction.
rect('JUNCTION', S1_ROAD[0], S2_ROAD[0], S1_ROAD[1], S2_ROAD[1], claim=False)
rect('JUNCTION', S1_ROAD[0], S3_ROAD[0], S1_ROAD[1], S3_ROAD[1], claim=False)
# The square in front of the tunnel, at the top of S1.
rect('PAVE', S1_W[0], S1_Z[0], S1_E[1], S1_Z[0] + 7)
# S1's pavements between the junctions, and the corners round them.
for a, b in (S1_W, S1_E):
    rect('PAVE', a, S1_Z[0] + 8, b, S2_N[1])
    rect('PAVE', a, S2_S[0], b, S3_N[1])
# S2's and S3's pavements either side of S1, and under S1 where it ends at S3.
for a, b in (S2_N, S2_S):
    rect('PAVE', S2_X[0] + 4, a, S1_W[0] - 1, b)
    rect('PAVE', S1_E[1] + 1, a, S2_X[1], b)
rect('PAVE', S3_X[0] + 4, S3_N[0], S1_W[0] - 1, S3_N[1])
rect('PAVE', S1_E[1] + 1, S3_N[0], S3_X[1], S3_N[1])
rect('PAVE', S3_X[0] + 4, S3_S[0], S3_X[1], S3_S[1])
# From the coast road up to the end of the main street's pavement.
rect('PAVE', -662, 100, -656, S3_N[0] - 1)
rect('LANE', LANE_X[0], LANE_Z[0], LANE_X[1], LANE_Z[1])
rect('STREAM', RIVER[0], RIVER_Z[0], RIVER[1], RIVER_Z[1])
rect('PATH', RIVER_PATH[0], RIVER_Z[0], RIVER_PATH[1], RIVER_Z[1])
rect('TUNNEL', TUNNEL_X[0], TUNNEL_Z[0], TUNNEL_X[1], TUNNEL_Z[1], claim=False)
# The old town's south pavement has a railing along it: a gap in it, paved through to the tunnel's mouth.
rect('OPEN', TUNNEL_X[0], -32, TUNNEL_X[1], -31)
# A small park off the square by the tunnel mouth, on the levelled foot of the hill.
# A block of flats, five storeys, at the foot of the ridge beside the park, its balconies to the south; a path from
# its doors to the riverside path.
rect('FLATS', -797, 23, -777, 34, 'S', 5)
rect('PATH', -800, 35, -793, 36)
# Two more on the old town's west edge, on the open ground past the west street, facing it across front gardens,
# with a way through the railing to each one's doors. (Pavements.java has moved that railing out by then.)
for z1, z2, storeys in ((-160, -140, 4), (-125, -103, 5)):
    rect('FLATS', -793, z1, -782, z2, 'E', storeys, claim=False)
    rect('OPEN', -781, z1 + 2, -774, z1 + 3, claim=False)
rect('PARK', -774, 24, -758, 44)


def dashes(axis, line, a, b, skip):
    """A dashed centre line: three painted, three not, clear of junctions and crossings."""
    n = a
    while n + 2 <= b:
        cells = [(n + i, line) if axis == 'X' else (line, n + i) for i in range(3)]
        if not any(lo <= c[0 if axis == 'X' else 1] <= hi for c in cells for lo, hi in skip):
            x1, z1 = cells[0]
            x2, z2 = cells[-1]
            rect('PAINT', x1, z1, x2, z2, 'dash', claim=False)
        n += 6


mid1 = (S1_ROAD[0] + S1_ROAD[1]) // 2
mid2 = (S2_ROAD[0] + S2_ROAD[1]) // 2
mid3 = (S3_ROAD[0] + S3_ROAD[1]) // 2
dashes('Z', mid1, S1_Z[0] + 10, S3_ROAD[0] - 3, [(S2_N[0] - 2, S2_S[1] + 2)])
dashes('X', mid2, S2_X[0] + 6, S2_X[1] - 2, [(S1_W[0] - 2, S1_E[1] + 2), (-718, -712)])
dashes('X', mid3, S3_X[0] + 6, S3_X[1] - 2, [(S1_W[0] - 2, S1_E[1] + 2), (-718, -712)])

# ------------------------------------------------------------------ crossings: stripes and the walkway over
crossings = []


def crossing(x1, z1, x2, z2):
    axis = 'Z' if x1 == x2 else 'X'
    # Stripes three wide, centred on the line people walk.
    if axis == 'Z':
        rect('ZEBRA', x1 - 1, z1, x1 + 1, z2, 'Z', claim=False)
    else:
        rect('ZEBRA', x1, z1 - 1, x2, z1 + 1, 'X', claim=False)
    crossings.append((x1, z1, x2, z2))


W, E = (S1_W[0] + S1_W[1]) // 2 + 1, (S1_E[0] + S1_E[1]) // 2   # the walking lines of S1's pavements
N2, S2 = (S2_N[0] + S2_N[1]) // 2, (S2_S[0] + S2_S[1]) // 2
N3, S3 = (S3_N[0] + S3_N[1]) // 2, (S3_S[0] + S3_S[1]) // 2
crossing(W, S2_ROAD[0], W, S2_ROAD[1])
crossing(E, S2_ROAD[0], E, S2_ROAD[1])
crossing(S1_ROAD[0], N2, S1_ROAD[1], N2)
crossing(S1_ROAD[0], S2, S1_ROAD[1], S2)
crossing(S1_ROAD[0], N3, S1_ROAD[1], N3)
crossing(W, S3_ROAD[0], W, S3_ROAD[1])

# ------------------------------------------------------------------ houses
# Each lot: the plot from the pavement's edge back, a low wall along the front with a gap for the gate,
# a strip of garden, and the house. Sizes and finishes vary from a seed per lot.
FACING = {'N': (0, -1), 'S': (0, 1), 'E': (1, 0), 'W': (-1, 0)}
lots = []
houses = []


def lot_row(front, edge, a, b, seed=0, most=99):
    """Lots along a street side. front: the way the houses face (towards the street); edge: the first column off the
    pavement; a..b: the run along the street. Where a full-depth lot won't fit, a shallower house is tried."""
    dx, dz = FACING[front]
    n = a
    i = 0
    while n + 7 <= b:
        h = (seed * 7919 + i * 104729 + n * 31) & 0xFFFF
        width = 8 + h % 3                 # 8..10 wide
        gap = 2 + (h >> 6) % 2
        yard = 2 + (h >> 8) % 2           # front garden
        placed = False
        width = min(width, b - n + 1)
        for depth in range(9 + (h >> 3) % 3, 6, -1):
            if n + width - 1 > b:
                break
            total = yard + depth + 1      # and a strip behind
            if total > most:
                continue
            if front in 'NS':
                z_back = edge - dz * (total - 1)
                x1, x2 = n, n + width - 1
                z1, z2 = min(edge, z_back), max(edge, z_back)
            else:
                x_back = edge - dx * (total - 1)
                z1, z2 = n, n + width - 1
                x1, x2 = min(edge, x_back), max(edge, x_back)
            if free(x1 - 1, z1, x2 + 1, z2) if front in 'NS' else free(x1, z1 - 1, x2, z2 + 1):
                rect('HOUSE', x1, z1, x2, z2, front, yard, depth, h)
                lots.append((x1, z1, x2, z2))
                houses.append((x1, z1, x2, z2, front, yard, depth, h))
                n += width + gap
                placed = True
                break
        if not placed:
            n += 2
        i += 1


# The railway runs down the valley (Create track at x -715): nothing is built within reach of it.
RAIL = (-722, -708)
for x in range(RAIL[0], RAIL[1] + 1):
    for z in range(21, 140):
        taken.add((x, z))
# And along the shore, where the line turns east at z 134 (Railway.SHORE_Z) and its way is cleared 4 either side.
for x in range(RAIL[0], -430):
    for z in range(130, 139):
        taken.add((x, z))
# Between S1 and the railway, a strip of grass and cherry trees with a fence along the line.
rect('GREEN', S1_E[1] + 1, S1_Z[0] + 1, RAIL[0] - 1, S2_N[0] - 1, 'E')
rect('GREEN', S1_E[1] + 1, S2_S[1] + 1, RAIL[0] - 1, S3_N[0] - 1, 'E')
# Along S1, both sides, between the junctions.
lot_row('E', S1_W[0] - 1, S1_Z[0] + 10, S2_N[0] - 2, seed=11)
lot_row('W', S1_E[1] + 1, S1_Z[0] + 2, S2_N[0] - 2, seed=12)
lot_row('E', S1_W[0] - 1, S2_S[1] + 2, S3_N[0] - 2, seed=13)
lot_row('W', S1_E[1] + 1, S2_S[1] + 2, S3_N[0] - 2, seed=14)
# Along S2.
lot_row('S', S2_N[0] - 1, S2_X[0] + 6, S1_W[0] - 2, seed=21)
lot_row('N', S2_S[1] + 1, S2_X[0] + 6, S1_W[0] - 2, seed=22, most=10)
lot_row('S', S2_N[0] - 1, RAIL[1] + 2, S2_X[1] - 1, seed=23)
lot_row('N', S2_S[1] + 1, RAIL[1] + 2, S2_X[1] - 1, seed=24)
# Along the lane.
lot_row('S', LANE_Z[0] - 1, LANE_X[0] + 6, LANE_X[1] - 2, seed=31, most=10)
lot_row('N', LANE_Z[1] + 1, LANE_X[0] + 2, LANE_X[1] - 2, seed=32)
# Along the coast road.
lot_row('N', S3_S[1] + 1, S3_X[0] + 6, S1_W[0] - 2, seed=41)
lot_row('N', S3_S[1] + 1, RAIL[1] + 1, S3_X[1] - 8, seed=42)
lot_row('S', S3_N[0] - 1, RAIL[1] + 1, -692, seed=43)
lot_row('S', S3_N[0] - 1, S3_X[0] + 6, S1_W[0] - 2, seed=44)


# ------------------------------------------------------------------ walkways for town.txt
nodes, links, index = [], [], {}
gates = set()


def node(x, z, y=Y, soft=0):
    k = (x, y, z)
    if k not in index:
        index[k] = len(nodes)
        nodes.append((x, y, z, soft))
    return index[k]


def line(points, step=5):
    """Nodes every few blocks along a polyline of (x, z), linked in a chain; returns the node ids."""
    ids = []
    for (ax, az), (bx, bz) in zip(points, points[1:]):
        length = max(abs(bx - ax), abs(bz - az))
        steps = max(1, round(length / step))
        for s in range(steps + (1 if (bx, bz) == points[-1] else 0)):
            t = s / steps
            ids.append(node(round(ax + (bx - ax) * t), round(az + (bz - az) * t)))
    out = []
    for i in ids:
        if not out or out[-1] != i:
            out.append(i)
    for a, b in zip(out, out[1:]):
        links.append((a, b))
    return out


def link(a, b):
    links.append((a, b))


# Through the tunnel and down S1's west pavement, from the old town's south pavement.
TX = (TUNNEL_X[0] + TUNNEL_X[1] + 1) // 2
tunnel = line([(TX, -34), (TX, TUNNEL_Z[1] + 1), (W, S1_Z[0] + 4), (W, N2)])
s1w_south = line([(W, S2), (W, N3)])
s1e_north = line([(E, S1_Z[0] + 4), (E, N2)])
s1e_south = line([(E, S2), (E, N3)])
link(node(TX, TUNNEL_Z[1] + 1), node(E, S1_Z[0] + 4))
# S2 and S3, both pavements, end to end; and the riverside path joining their west ends.
RX = (RIVER_PATH[0] + RIVER_PATH[1]) // 2
s2n = line([(RX, N2), (S2_X[1] - 1, N2)])
s2s = line([(RX, S2), (S2_X[1] - 1, S2)])
s3n = line([(RX, N3), (-659, N3), (-659, 105), (-656, 100)])
s3s = line([(RX, S3), (S3_X[1], S3)])
river = line([(RX, RIVER_Z[0] + 2), (RX, N2), (RX, S2), (RX, N3), (RX, S3), (RX, RIVER_Z[1] - 2)])
lane = line([(RX, (LANE_Z[0] + LANE_Z[1]) // 2), (W, (LANE_Z[0] + LANE_Z[1]) // 2)])
# The crossings, pavement to pavement.
for (x1, z1, x2, z2) in crossings:
    if x1 == x2:
        link(node(x1, z1 - 2), node(x1, z2 + 2))
    else:
        link(node(x1 - 2, z1), node(x2 + 2, z1))

# Homes: every other house has somebody living in it, a bed against the back wall downstairs. The way in runs from
# the hall, out through the front door and down the garden path, to the pavement past the gate.
def lot_xz(h, u, v):
    """The same frame as Neighbourhood.Lot: u along the street, v back from the front of the lot."""
    x1, z1, x2, z2, front = h[:5]
    return {'S': (x1 + u, z2 - v), 'N': (x2 - u, z1 + v), 'E': (x2 - v, z1 + u), 'W': (x1 + v, z2 - u)}[front]


home_specs = []
for n_house, h in enumerate(houses):
    if n_house % 2:
        continue
    x1, z1, x2, z2, front, yard, depth, seed = h
    w = (x2 - x1 + 1) if front in 'NS' else (z2 - z1 + 1)
    v0, v1 = yard, yard + depth - 1
    door = 1 if (seed >> 12) % 2 == 0 else w - 3
    bu = w - 2 if door <= 1 else 1
    head, foot = lot_xz(h, bu, v1 - 1), lot_xz(h, bu, v1 - 2)
    spec.append('BED %d %d %d %d' % (head + foot))
    inside = node(*lot_xz(h, door, v0 + 2))
    porch = node(*lot_xz(h, door, max(0, v0 - 2)))
    gate = node(*lot_xz(h, door, -1))
    link(inside, porch)
    link(porch, gate)
    a, b = lot_xz(h, 1, v0 + 1), lot_xz(h, w - 2, v1 - 1)
    home_specs.append((head, foot, a, b, inside))
    gates.add(gate)

# Lines that meet at a corner or a crossing's end are joined wherever two of their points are close.
linked = set(tuple(sorted(l)) for l in links)
in_lot = lambda x, z: any(l[0] <= x <= l[2] and l[1] <= z <= l[3] for l in lots)
for i, (ax, ay, az, _) in enumerate(nodes):
    for j in range(i + 1, len(nodes)):
        bx, by, bz, _ = nodes[j]
        if in_lot(ax, az) or in_lot(bx, bz):
            continue
        if ay == by and (ax - bx) ** 2 + (az - bz) ** 2 <= 16 and (i, j) not in linked:
            links.append((i, j))
            linked.add((i, j))

# ------------------------------------------------------------------ write
spec_text = ['# Minamidai, the neighbourhood in the valley: written by tools/neighbourhood.py, built by world/town/Neighbourhood.java'] + spec
open(SPEC, 'w').write('\n'.join(spec_text) + '\n')

town = open(TOWN).read().split('\n')
if BEGIN in town:
    town = town[:town.index(BEGIN)] + town[town.index(END) + 1:]
while town and town[-1] == '':
    town.pop()
base = [l for l in town if l.startswith('NODE ')]
existing = {}
for i, l in enumerate(base):
    p = l.split()
    existing[(int(p[1]), int(p[2]), int(p[3]))] = i
offset = len(base)
# Anywhere a new node lands right on an old one, it is the old one: the new lines join the old network there.
remap = {}
fresh = []
for i, (x, y, z, s) in enumerate(nodes):
    if (x, y, z) in existing:
        remap[i] = existing[(x, y, z)]
    else:
        remap[i] = offset + len(fresh)
        fresh.append((x, y, z, s))
# The tunnel's top end joins the nearest old waypoints on the town's south pavement.
def nearest_old(x, z, y=Y, within=5):
    best, d = None, within * within + 1
    for (nx, ny, nz), i in existing.items():
        if abs(ny - y) > 1:
            continue
        dd = (nx - x) ** 2 + (nz - z) ** 2
        if dd < d:
            best, d = i, dd
    return best


extra = []
for (x, z) in ((TX, -34), (-656, 100)):
    old = nearest_old(x, z)
    me = remap[index[(x, Y, z)]]
    if old is not None and old != me:
        extra.append((me, old))
out = [BEGIN]
out += ['NODE %d %d %d %d' % f for f in fresh]
out += ['LINK %d %d' % (remap[a], remap[b]) for a, b in links if remap[a] != remap[b]]
out += ['LINK %d %d' % e for e in extra]
out += ['HOME %d %d %d %d %d %d %d %d %d %d' % (hd[0], Y, hd[1], ft[0], ft[1], a[0], a[1], b[0], b[1], remap[i]) for hd, ft, a, b, i in home_specs]
out += ['CROSS %d %d %d %d' % c for c in crossings]
out += [END]
# NODE lines must come before anything that counts them: the block goes in after the old nodes... but LINK, HOME and
# CROSS lines only refer to nodes by index, so after everything is fine, as long as old indices don't move.
open(TOWN, 'w').write('\n'.join(town + out) + '\n')
print('%d homes' % len(home_specs))
print('%d spec lines, %d houses, %d new nodes, %d links, %d crossings, joined at %s' % (len(spec), len(lots), len(fresh), len(links) + len(extra), len(crossings), extra))
