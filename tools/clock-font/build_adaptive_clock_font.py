#!/usr/bin/env python3
"""Builds OULG Adaptive Clock: digits and colon derived from Inter (SIL OFL 1.1) with the
Samsung DZIF stretch contract (fvar wght + HEGT).

Run: python3 -I build_adaptive_clock_font.py Inter[opsz,wght].ttf out.ttf
Source: https://github.com/google/fonts/tree/main/ofl/inter (Inter 4.001, OFL 1.1).

HEGT contract, measured on the AOD 8.9.67.3 asset fonts/9_One_Stretch_Clock_H.ttf (slot types
804/805, the type the preset selects, whose height converter p35 Samsung applies):
  - axis HEGT 1..1000, default 1; height grows linearly with the axis;
  - the top of every digit stays put and the glyph extends below the baseline;
  - at HEGT 1000 every digit is 2.189 em taller (upm-relative), the colon stays centred on them.
Digits are 0.80 em tall at HEGT 1, as in that font, so Samsung's slot measurement sees the same
box. Stretching inserts height only in horizontal bands crossed by steep strokes (no shallow
segment), so bars, bowls' tops and bottoms and terminals keep their thickness and shape; colon
dots move apart rigidly. This is an Apple-inspired design built from an open font, not SF Pro.
"""
import sys
from fontTools.ttLib import TTFont, newTable
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.pens.transformPen import TransformPen
from fontTools.designspaceLib import DesignSpaceDocument, AxisDescriptor, SourceDescriptor
from fontTools import varLib
from fontTools.subset import Subsetter, Options
import io, tempfile, os

# Owner-supplied reference (KWGT "iOS Reflection" tall numerals, geometry only): a narrow footless
# 1 with a flag, an open 4, 6 and 9 with straight stems, round independent colon dots. Inter's
# default "one" (one.tf adds a foot serif) and its open-digit alternates (ss01) match those forms;
# the colon dots are drawn here as circles.
DIGITS = ["zero.tf", "one", "two.tf", "three.tf", "four.tf.ss01", "five.tf", "six.tf.ss01", "seven.tf",
          "eight.tf", "nine.tf.ss01"]
ONE_ADVANCE = 0.72      # the reference 1 is ~0.70 of the other figures' width
DOT_DIAMETER = 1.20     # x the stem width
DOT_CENTRES = (0.25, 0.75)  # fractions of the digit height
COLON = "colon.case.tf"
KEEP = [".notdef", "space"] + DIGITS + [COLON]
CMAP = {0x20: "space", 0x3A: COLON, **{0x30 + i: g for i, g in enumerate(DIGITS)}}
DIGIT_HEIGHT_EM = 0.800
GROWTH_EM = 2.189
X_SCALE = 0.92          # mild condensation to stay near the OEM slot widths
WEIGHTS = [100, 700, 900]
DEFAULT_WEIGHT = 700
MIN_BAND = 0.04         # fraction of the digit height


def static_master(source, weight):
    font = instantiateVariableFont(TTFont(source), {"opsz": 32, "wght": weight})
    # Map the clock characters to the tabular figures and the case colon, then keep only those.
    for table in font["cmap"].tables:
        if table.isUnicode():
            table.cmap = dict(CMAP)
    options = Options()
    options.glyph_names = True
    options.notdef_outline = True
    options.layout_features = []
    options.name_IDs = ["*"]
    options.drop_tables += ["GSUB", "GPOS", "GDEF", "STAT", "kern", "DSIG"]
    subsetter = Subsetter(options)
    subsetter.populate(glyphs=KEEP)
    subsetter.subset(font)
    return font


def outline(font, name):
    glyphs = font.getGlyphSet()
    pen = DecomposingRecordingPen(glyphs)
    glyphs[name].draw(pen)
    return pen.value


def rebuild(font, name, commands, advance):
    pen = TTGlyphPen(font.getGlyphSet())
    for op, args in commands:
        getattr(pen, op)(*args)
    glyph = pen.glyph()
    font["glyf"][name] = glyph
    # hmtx lsb must equal the outline's xMin: rasterisers place xMin at lsb (head flags bit 1), so a
    # stale 0 here shifts every figure left inside its advance (the round-4 left-shifted clock).
    glyph.recalcBounds(font["glyf"])
    font["hmtx"][name] = (advance, getattr(glyph, "xMin", 0))


def transform(commands, fn):
    out = []
    for op, args in commands:
        out.append((op, tuple(fn(p) for p in args)))
    return out


def shallow_rows(commands, top):
    """Rows (in font units, 0..top) crossed by a segment with |dy| < |dx|."""
    rows = set()
    cur = start = None
    def mark(a, b):
        (x0, y0), (x1, y1) = a, b
        if abs(y1 - y0) < abs(x1 - x0):
            for y in range(int(min(y0, y1)) - 2, int(max(y0, y1)) + 3):
                rows.add(y)
    for op, args in commands:
        if op == "moveTo":
            cur = start = args[0]
        elif op == "lineTo":
            mark(cur, args[0]); cur = args[0]
        elif op == "qCurveTo":
            pts = [cur] + list(args)
            # Expand the implied on-curve points, then sample each quadratic.
            seq = [pts[0]]
            for i in range(1, len(pts) - 1):
                seq.append(pts[i])
                if i + 1 < len(pts) - 1:
                    a, b = pts[i], pts[i + 1]
                    seq.append(((a[0] + b[0]) / 2, (a[1] + b[1]) / 2))
            seq.append(pts[-1])
            for i in range(0, len(seq) - 2, 2):
                p0, p1, p2 = seq[i], seq[i + 1], seq[i + 2]
                prev = p0
                for k in range(1, 9):
                    t = k / 8
                    q = ((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
                         (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1])
                    mark(prev, q); prev = q
            cur = args[-1]
        elif op == "curveTo":
            raise ValueError("cubic outlines are not expected in a TrueType master")
        elif op in ("closePath", "endPath"):
            if cur is not None and start is not None:
                mark(cur, start)
            cur = start
    return rows


def polygons(commands):
    """Contours flattened to polylines (quadratics sampled)."""
    polys, cur, poly = [], None, []
    for op, args in commands:
        if op == "moveTo":
            poly = [args[0]]; cur = args[0]
        elif op == "lineTo":
            poly.append(args[0]); cur = args[0]
        elif op == "qCurveTo":
            pts = [cur] + list(args)
            seq = [pts[0]]
            for i in range(1, len(pts) - 1):
                seq.append(pts[i])
                if i + 1 < len(pts) - 1:
                    a, b = pts[i], pts[i + 1]
                    seq.append(((a[0] + b[0]) / 2, (a[1] + b[1]) / 2))
            seq.append(pts[-1])
            for i in range(0, len(seq) - 2, 2):
                p0, p1, p2 = seq[i], seq[i + 1], seq[i + 2]
                for k in range(1, 9):
                    t = k / 8
                    poly.append(((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
                                 (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1]))
            cur = args[-1]
        elif op in ("closePath", "endPath"):
            if poly:
                polys.append(poly)
            poly = []
    return polys


def runs(polys, y):
    """Ink runs (nonzero winding) on the horizontal line at y."""
    crossings = []
    for poly in polys:
        for i in range(len(poly)):
            (x0, y0), (x1, y1) = poly[i], poly[(i + 1) % len(poly)]
            if (y0 <= y < y1) or (y1 <= y < y0):
                x = x0 + (y - y0) * (x1 - x0) / (y1 - y0)
                crossings.append((x, 1 if y1 > y0 else -1))
    crossings.sort()
    out, winding, start = [], 0, None
    for x, d in crossings:
        before = winding
        winding += d
        if before == 0 and winding != 0:
            start = x
        elif before != 0 and winding == 0:
            out.append(x - start)
    return out


STEM = {}


def bands(commands, height):
    rows = shallow_rows(commands, height)
    polys = polygons(commands)
    limit = STEM["width"] * 1.7
    for y in range(0, height + 1):
        if any(width > limit for width in runs(polys, y + .5)):
            rows.add(y)
    lo, hi = int(height * .12), int(height * .88)
    found, begin = [], None
    for y in range(lo, hi + 1):
        free = y not in rows and y < hi
        if free and begin is None:
            begin = y
        elif not free and begin is not None:
            if y - begin >= MIN_BAND * height:
                found.append((begin, y))
            begin = None
    if not found:  # no clean band: stretch the central third
        found = [(int(height / 3), int(2 * height / 3))]
    return found


def stretch_digit(commands, height, growth):
    spans = bands(commands, height)
    total = sum(b - a for a, b in spans)
    share = [(a, b, growth * (b - a) / total) for a, b in spans]
    def fn(p):
        x, y = p
        shift = 0.0
        for a, b, d in share:
            shift += d * min(1.0, max(0.0, (b - y) / (b - a)))
        return (x, y - shift)
    return transform(commands, fn), spans


def stretch_colon(commands, box, growth):
    """Dots keep their shape; their centres follow the measured digit box, top fixed, growing down."""
    bottom, top = box
    contours, current = [], []
    for op, args in commands:
        current.append((op, args))
        if op in ("closePath", "endPath"):
            contours.append(current); current = []
    out = []
    for contour in contours:
        ys = [pt[1] for _, args in contour for pt in args]
        centre = (min(ys) + max(ys)) / 2
        target = top - (top - centre) * (top - bottom + growth) / (top - bottom)
        out += transform(contour, lambda p, d=target - centre: (p[0], p[1] + d))
    return out


def normalise(font):
    """Scale to 0.80 em digits, set every digit on one tabular advance and centre each glyph's ink
    in its advance (equal side bearings), so the OEM slot layout centres the visible figure."""
    upm = font["head"].unitsPerEm
    gs = font.getGlyphSet()
    from fontTools.pens.boundsPen import BoundsPen
    b = BoundsPen(gs); gs["zero.tf"].draw(b)
    k = DIGIT_HEIGHT_EM * upm / (b.bounds[3] - b.bounds[1])
    tabular = round(font["hmtx"]["zero.tf"][0] * k * X_SCALE)
    for name in KEEP:
        if name not in font["glyf"]:
            continue
        cmds = transform(outline(font, name), lambda p: (p[0] * k * X_SCALE, p[1] * k))
        adv = (round(tabular * ONE_ADVANCE) if name == DIGITS[1] else tabular) if name in DIGITS \
            else round(font["hmtx"][name][0] * k * X_SCALE)
        xs = [pt[0] for _, args in cmds for pt in args]
        if xs and name != ".notdef":
            shift = (adv - (max(xs) - min(xs))) / 2 - min(xs)
            cmds = transform(cmds, lambda p, d=shift: (p[0] + d, p[1]))
        rebuild(font, name, transform(cmds, lambda p: (round(p[0]), round(p[1]))), adv)
    height = round(DIGIT_HEIGHT_EM * upm)
    round_colon(font, height)
    return height, round(GROWTH_EM * upm)


def circle(pen, cx, cy, r):
    """A circle as eight quadratic arcs (TrueType), counter-clockwise like Inter's outer contours."""
    import math
    k = math.tan(math.pi / 8)
    pts = [(cx + r * math.cos(a * math.pi / 4), cy + r * math.sin(a * math.pi / 4)) for a in range(8)]
    ctrl = [(cx + r * (math.cos(a * math.pi / 4) - k * math.sin(a * math.pi / 4)),
             cy + r * (math.sin(a * math.pi / 4) + k * math.cos(a * math.pi / 4))) for a in range(8)]
    rnd = lambda q: (round(q[0]), round(q[1]))
    pen.moveTo(rnd(pts[0]))
    for i in range(8):
        pen.qCurveTo(rnd(ctrl[i]), rnd(pts[(i + 1) % 8]))
    pen.closePath()


def round_colon(font, height):
    """Own colon: two circular dots sized from the stem, centred on the digit box and advance."""
    d = stem_width(font, height) * DOT_DIAMETER
    advance = round(d * 2.2)
    from fontTools.pens.boundsPen import BoundsPen
    box = BoundsPen(font.getGlyphSet()); font.getGlyphSet()["eight.tf"].draw(box)
    bottom, top = box.bounds[1], box.bounds[3]   # real digit box (overshoot included)
    pen = TTGlyphPen(font.getGlyphSet())
    for frac in DOT_CENTRES:
        circle(pen, advance / 2, bottom + (top - bottom) * frac, d / 2)
    glyph = pen.glyph()
    font["glyf"][COLON] = glyph
    glyph.recalcBounds(font["glyf"])
    font["hmtx"][COLON] = (advance, glyph.xMin)

def stem_width(font, height):
    polys = polygons(outline(font, DIGITS[1]))
    widths = sorted(w for y in range(int(height * .4), int(height * .6)) for w in runs(polys, y + .5))
    return widths[len(widths) // 2]


def tall(font, height, growth, report):
    STEM["width"] = stem_width(font, height)
    tall_font = TTFont()
    buf = io.BytesIO(); font.save(buf); buf.seek(0); tall_font = TTFont(buf)
    for name in DIGITS:
        cmds, spans = stretch_digit(outline(tall_font, name), height, growth)
        report[name] = spans
        rebuild(tall_font, name, [(op, tuple((round(x), round(y)) for x, y in args)) for op, args in cmds],
                tall_font["hmtx"][name][0])
    from fontTools.pens.boundsPen import BoundsPen
    pen = BoundsPen(tall_font.getGlyphSet()); font.getGlyphSet()["eight.tf"].draw(pen)
    cmds = stretch_colon(outline(tall_font, COLON), (pen.bounds[1], pen.bounds[3]), growth)
    rebuild(tall_font, COLON, [(op, tuple((round(x), round(y)) for x, y in args)) for op, args in cmds],
            tall_font["hmtx"][COLON][0])
    return tall_font


def main(source, output):
    tmp = tempfile.mkdtemp()
    doc = DesignSpaceDocument()
    for tag, name, lo, default, hi in (("wght", "Weight", 100, DEFAULT_WEIGHT, 900), ("HEGT", "Height", 1, 1, 1000)):
        axis = AxisDescriptor(); axis.tag, axis.name = tag, name
        axis.minimum, axis.default, axis.maximum = lo, default, hi
        doc.addAxis(axis)
    report = {}
    for weight in WEIGHTS:
        base = static_master(source, weight)
        height, growth = normalise(base)
        for hegt, font in ((1, base), (1000, tall(base, height, growth, report))):
            path = os.path.join(tmp, f"m{weight}_{hegt}.ttf")
            font.save(path)
            src = SourceDescriptor(); src.path = path
            src.location = {"Weight": weight, "Height": hegt}
            if weight == DEFAULT_WEIGHT and hegt == 1:
                src.copyInfo = True
            doc.addSource(src)
    font, _, _ = varLib.build(doc)
    name = font["name"]
    family = "OULG Adaptive Clock"
    for record in list(name.names):
        if record.nameID in (1, 3, 4, 6, 16, 17, 25):
            name.removeNames(nameID=record.nameID)
    name.setName(family, 1, 3, 1, 0x409)
    name.setName("Regular", 2, 3, 1, 0x409)
    name.setName(family + " 1.0", 3, 3, 1, 0x409)
    name.setName(family, 4, 3, 1, 0x409)
    name.setName("OULGAdaptiveClock", 6, 3, 1, 0x409)
    name.setName("Copyright 2020 The Inter Project Authors (https://github.com/rsms/inter). "
                 "Clock digits and HEGT axis derived for OneUILiquidGlass.", 0, 3, 1, 0x409)
    name.setName("This Font Software is licensed under the SIL Open Font License, Version 1.1.", 13, 3, 1, 0x409)
    name.setName("https://openfontlicense.org", 14, 3, 1, 0x409)
    for table in ("STAT",):
        if table in font:
            del font[table]
    font.save(output)
    for glyph, spans in sorted(report.items()):
        print(glyph, "bands", spans)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
