"""Рисует флаги сразу под круглый значок: главное стоит в середине и не обрезается. Нужен Pillow.

Флаги с гербами, которые в таком размере не прочитать, сюда не входят: для них приложение берёт системный шрифт.
"""
from math import cos, pi, sin
from pathlib import Path
from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/flags"
SIDE, K = 256, 5            # Рисуем впятеро крупнее и уменьшаем: края получаются гладкими.
U = SIDE * K / 512          # Координаты ниже — на поле 512×512.
WHITE, BLACK = "#ffffff", "#15171c"


class Flag:
    def __init__(self, base=WHITE):
        self.image = Image.new("RGB", (SIDE * K, SIDE * K), base)
        self.pen = ImageDraw.Draw(self.image)

    def box(self, x, y, w, h, color):
        self.pen.rectangle([x * U, y * U, (x + w) * U - 1, (y + h) * U - 1], fill=color); return self

    def poly(self, points, color):
        self.pen.polygon([(x * U, y * U) for x, y in points], fill=color); return self

    def disk(self, x, y, r, color):
        self.pen.ellipse([(x - r) * U, (y - r) * U, (x + r) * U, (y + r) * U], fill=color); return self

    def ring(self, x, y, r, width, color):
        self.pen.ellipse([(x - r) * U, (y - r) * U, (x + r) * U, (y + r) * U], outline=color, width=round(width * U)); return self

    def line(self, x1, y1, x2, y2, width, color):
        d = ((x2 - x1) ** 2 + (y2 - y1) ** 2) ** 0.5
        nx, ny = (y1 - y2) / d * width / 2, (x2 - x1) / d * width / 2
        return self.poly([(x1 + nx, y1 + ny), (x2 + nx, y2 + ny), (x2 - nx, y2 - ny), (x1 - nx, y1 - ny)], color)

    def star(self, x, y, r, color, tips=5, inner=0.382, turn=0.0):
        points = []
        for i in range(tips * 2):
            a = -pi / 2 + turn + i * pi / tips
            q = r if i % 2 == 0 else r * inner
            points.append((x + q * cos(a), y + q * sin(a)))
        return self.poly(points, color)

    def moon(self, x, y, r, color, back, shift, cut):
        return self.disk(x, y, r, color).disk(x + shift, y, cut, back)

    def save(self, code):
        self.image.resize((SIDE, SIDE), Image.LANCZOS).save(OUT / f"{code}.webp", quality=94, method=6)


def rows(*parts):
    """Полосы сверху вниз: цвет или пара «цвет, доля»."""
    parts = [p if isinstance(p, tuple) else (p, 1) for p in parts]
    whole, y, flag = sum(p[1] for p in parts), 0, Flag()
    for color, share in parts:
        h = 512 * share / whole
        flag.box(0, y, 512, h + 1, color); y += h
    return flag


def cols(*parts):
    flag = rows(*parts)
    flag.image = flag.image.transpose(Image.TRANSPOSE)
    flag.pen = ImageDraw.Draw(flag.image)
    return flag


def nordic(field, cross, edge=None):
    flag = Flag(field)
    if edge: flag.box(128, 0, 144, 512, edge).box(0, 184, 512, 144, edge)
    w = 72 if edge else 96
    return flag.box(200 - w / 2, 0, w, 512, cross).box(0, 256 - w / 2, 512, w, cross)


def union(flag, x, y, s):
    """Британский флаг в квадрате со стороной s."""
    part = Flag("#0a2f83")
    for a, b in (((-40, -40), (552, 552)), ((552, -40), (-40, 552))): part.line(*a, *b, 104, WHITE)
    red = "#d2122e"
    part.poly([(0, 0), (52, 0), (256, 204), (256, 256)], red).poly([(512, 0), (512, 52), (308, 256), (256, 256)], red)
    part.poly([(512, 512), (460, 512), (256, 308), (256, 256)], red).poly([(0, 512), (0, 460), (204, 256), (256, 256)], red)
    part.box(176, 0, 160, 512, WHITE).box(0, 176, 512, 160, WHITE).box(208, 0, 96, 512, red).box(0, 208, 512, 96, red)
    size = round(s * U)
    flag.image.paste(part.image.resize((size, size), Image.LANCZOS), (round(x * U), round(y * U)))
    return flag


def usa():
    flag = Flag()
    for i in range(7): flag.box(0, i * 512 / 6.5, 512, 512 / 13, "#c8203a")
    flag.box(0, 0, 268, 512 / 13 * 7, "#26346f")
    for row in range(5):
        for col in range(4): flag.star(56 + col * 54 + (27 if row % 2 else 0) - 8, 50 + row * 47, 17, WHITE)
    return flag


def canada():
    red = "#d8232f"
    flag = Flag().box(0, 0, 116, 512, red).box(396, 0, 116, 512, red)
    half = [(0, -140), (26, -92), (54, -106), (42, -34), (78, -70), (86, -48), (124, -54), (110, -16), (128, -4), (66, 48), (74, 74), (8, 64), (8, 132), (0, 132)]
    return flag.poly([(256 + x, 262 + y) for x, y in half] + [(256 - x, 262 + y) for x, y in reversed(half)], red)


def korea():
    red, blue = "#cd2e3a", "#0f4da2"
    big = Flag()
    p, r = big.pen, 116
    span = lambda x, y, q: [(x - q) * U, (y - q) * U, (x + q) * U, (y + q) * U]
    tilt = 33.7
    p.pieslice(span(256, 256, r), 180 + tilt, 360 + tilt, fill=red)
    p.pieslice(span(256, 256, r), tilt, 180 + tilt, fill=blue)
    a = tilt * pi / 180
    big.disk(256 - cos(a) * r / 2, 256 - sin(a) * r / 2, r / 2, red).disk(256 + cos(a) * r / 2, 256 + sin(a) * r / 2, r / 2, blue)
    for sx, sy, broken in ((-1, -1, "000"), (1, 1, "111"), (1, -1, "101"), (-1, 1, "010")):
        d = 1 / 2 ** 0.5
        ux, uy = sx * d, sy * d
        for i, cut in enumerate(broken):
            at = 156 + i * 25
            x, y = 256 + ux * at, 256 + uy * at
            for lo, hi in (((-44, -5), (5, 44)) if cut == "1" else ((-44, 44),)):
                big.line(x - uy * lo, y + ux * lo, x - uy * hi, y + ux * hi, 16, BLACK)
    return big


def china():
    flag, gold = Flag("#de2910"), "#ffde00"
    flag.star(190, 230, 92, gold)
    for x, y, t in ((312, 118, 0.4), (362, 182, 0.15), (362, 262, 0), (312, 326, 0.45)): flag.star(x, y, 31, gold, turn=t)
    return flag


def hongkong():
    flag = Flag("#de2910")
    for i in range(5):
        a = -pi / 2 + i * 2 * pi / 5
        at = lambda along, side: (256 + cos(a) * along - sin(a) * side, 256 + sin(a) * along + cos(a) * side)
        shape = [at(168 * t, 52 * sin(pi * t ** 0.8) + 26 * sin(pi * t)) for t in [j / 24 for j in range(25)]]
        shape += [at(168 * t, -40 * sin(pi * t ** 1.3) + 26 * sin(pi * t)) for t in [j / 24 for j in range(24, -1, -1)]]
        flag.poly(shape, WHITE)
        flag.star(*at(104, 24), 13, "#de2910", turn=a + pi / 2)
    return flag


def greece():
    flag, blue = Flag(), "#0d5eaf"
    for i in range(0, 9, 2): flag.box(0, i * 512 / 9, 512, 512 / 9 + 1, blue)
    s = 512 / 9 * 5
    return flag.box(0, 0, s, s, blue).box(s / 2 - 28, 0, 56, s, WHITE).box(0, s / 2 - 28, s, 56, WHITE)


def israel():
    flag, blue = Flag(), "#1c4ab8"
    flag.box(0, 74, 512, 66, blue).box(0, 372, 512, 66, blue)
    for sign in (1, -1):
        tri = lambda r: [(256 + r * sin(i * 2 * pi / 3), 256 - sign * r * cos(i * 2 * pi / 3)) for i in range(3)]
        points = tri(92)
        for i in range(3): flag.line(*points[i], *points[(i + 1) % 3], 15, blue)
    return flag


def georgia():
    flag, red = Flag(), "#e8112d"
    flag.box(212, 0, 88, 512, red).box(0, 212, 512, 88, red)
    for x in (130, 382):
        for y in (130, 382): flag.box(x - 13, y - 42, 26, 84, red).box(x - 42, y - 13, 84, 26, red)
    return flag


def india():
    flag, blue = rows("#ff9933", WHITE, "#128807"), "#0a3a82"
    flag.ring(256, 256, 72, 11, blue).disk(256, 256, 15, blue)
    for i in range(12): flag.line(256, 256, 256 + 66 * cos(i * pi / 6), 256 + 66 * sin(i * pi / 6), 5, blue)
    return flag


def singapore():
    red = "#ee2536"
    flag = rows(red, WHITE).moon(176, 138, 84, WHITE, red, 38, 78)
    for i in range(5): flag.star(274 + 46 * sin(i * 2 * pi / 5), 140 - 46 * cos(i * 2 * pi / 5), 20, WHITE)
    return flag


def kazakhstan():
    flag, gold = Flag("#00abc2"), "#ffe100"
    for i in range(32):
        a = i * pi / 16
        flag.poly([(256 + 74 * cos(a - 0.05), 214 + 74 * sin(a - 0.05)), (256 + 118 * cos(a), 214 + 118 * sin(a)), (256 + 74 * cos(a + 0.05), 214 + 74 * sin(a + 0.05))], gold)
    flag.disk(256, 214, 66, gold)
    wing = [(0, 372), (20, 340), (54, 350), (92, 338), (134, 302), (160, 262), (156, 308), (134, 346), (96, 378), (50, 392), (22, 398)]
    return flag.poly([(256 + x, y) for x, y in wing] + [(256 - x, y) for x, y in reversed(wing)], gold)


def australia(red=False):
    flag = union(Flag("#0a2f83"), 0, 0, 256)
    flag.star(140, 372, 58, WHITE, 7, 0.45)
    for x, y, r in ((372, 116, 28), (312, 226, 28), (430, 206, 28), (372, 384, 28), (398, 268, 17)): flag.star(x, y, r, WHITE, 7 if r > 20 else 5, 0.45)
    return flag


def zealand():
    flag = union(Flag("#0a2f83"), 0, 0, 256)
    for x, y, r in ((372, 126, 34), (316, 236, 31), (428, 216, 31), (372, 376, 38)): flag.star(x, y, r, WHITE).star(x, y, r * 0.7, "#cc142b")
    return flag


def brazil():
    flag = Flag("#009b3a").poly([(256, 66), (478, 256), (256, 446), (34, 256)], "#fedf00").disk(256, 256, 104, "#0b2a7a")
    mask = Image.new("L", flag.image.size)
    ImageDraw.Draw(mask).ellipse([152 * U, 152 * U, 360 * U, 360 * U], fill=255)
    top = Flag("#0b2a7a").ring(212, 480, 262, 26, WHITE)
    for x, y in ((196, 300), (236, 318), (276, 310), (312, 288), (254, 344), (214, 270)): top.star(x, y, 10, WHITE)
    flag.image.paste(top.image, mask=mask)
    return flag


def africa():
    green = "#007a4d"
    flag = Flag().box(0, 0, 512, 170, "#de3831").box(0, 342, 512, 170, "#002395")
    flag.poly([(-40, -90), (60, -60), (300, 200), (512, 200), (512, 312), (300, 312), (60, 572), (-40, 602)], WHITE)
    flag.poly([(-60, -60), (40, -40), (280, 222), (512, 222), (512, 290), (280, 290), (40, 552), (-60, 572)], green)
    return flag.poly([(0, 60), (200, 256), (0, 452)], "#ffb612").poly([(0, 104), (154, 256), (0, 408)], BLACK)


def qatar():
    flag = Flag("#8a1538")
    points = [(0, 0), (150, 0)]
    for i in range(9): points += [(150, i * 512 / 9), (212, (i + 0.5) * 512 / 9), (150, (i + 1) * 512 / 9)]
    return flag.poly(points + [(0, 512)], WHITE)


def belarus():
    red = "#ce1720"
    flag = rows((red, 2), ("#007c30", 1)).box(0, 0, 118, 512, WHITE)
    for i in range(5):
        y = 51 + i * 102.4
        flag.poly([(72, y - 44), (106, y), (72, y + 44), (38, y)], red).poly([(72, y - 18), (86, y), (72, y + 18), (58, y)], WHITE)
    return flag


def croatia():
    flag = rows("#e8112d", WHITE, "#171796")
    flag.box(172, 138, 168, 196, WHITE)
    for r in range(5):
        for c in range(5): flag.box(176 + c * 32, 144 + r * 36, 32, 36, "#e8112d" if (r + c) % 2 == 0 else WHITE)
    return flag


def portugal():
    flag = Flag("#da291c").box(0, 0, 200, 512, "#046a38").disk(200, 256, 92, "#ffd42e")
    flag.poly([(148, 196), (252, 196), (252, 268), (200, 324), (148, 268)], "#da291c")
    return flag.poly([(168, 214), (232, 214), (232, 262), (200, 298), (168, 262)], WHITE)


def spain():
    return rows(("#c60b1e", 1), ("#ffc400", 2), ("#c60b1e", 1))


def europe():
    flag = Flag("#0a3aa3")
    for i in range(12): flag.star(256 + 156 * sin(i * pi / 6), 256 - 156 * cos(i * pi / 6), 35, "#ffcc00")
    return flag


def uzbekistan():
    blue = "#0099b5"
    flag = rows((blue, 10), ("#ce1126", 0.7), (WHITE, 10), ("#ce1126", 0.7), ("#1eb53a", 10))
    flag.moon(150, 92, 50, WHITE, blue, 20, 46)
    for y, xs in ((130, (226, 266, 306, 346, 386)), (92, (266, 306, 346, 386)), (54, (306, 346))):
        for x in xs: flag.star(x, y, 14, WHITE)
    return flag


def taiwan():
    flag = Flag("#fe0000").box(0, 0, 280, 262, "#000095")
    return flag.star(160, 150, 84, WHITE, 12, 0.62).disk(160, 150, 48, "#000095").disk(160, 150, 40, WHITE)


def argentina():
    return rows("#74acdf", WHITE, "#74acdf").star(256, 256, 72, "#f6b40e", 16, 0.62).disk(256, 256, 42, "#f6b40e")


def malaysia():
    flag = Flag()
    for i in range(7): flag.box(0, i * 512 / 7, 512, 512 / 14, "#cc0001")
    flag.box(0, 0, 292, 512 / 14 * 8, "#010066")
    return flag.moon(138, 156, 76, "#ffcc00", "#010066", 30, 66).star(202, 156, 52, "#ffcc00", 14, 0.55)


FLAGS = {
    "de": rows(BLACK, "#dd1f26", "#ffce00"), "ru": rows(WHITE, "#0b3fa8", "#d62a1e"), "nl": rows("#b8202e", WHITE, "#21468b"),
    "lu": rows("#ea141d", WHITE, "#00a3dd"), "at": rows("#dc1f33", WHITE, "#dc1f33"), "hu": rows("#ce2939", WHITE, "#477050"),
    "bg": rows(WHITE, "#00966e", "#d62612"), "ee": rows("#2f7fd6", BLACK, WHITE), "lt": rows("#fdb913", "#006a44", "#c1272d"),
    "lv": rows(("#9e3039", 2), (WHITE, 1), ("#9e3039", 2)), "pl": rows(WHITE, "#dc143c"), "ua": rows("#0057b7", "#ffd700"),
    "am": rows("#d90012", "#0033a0", "#f2a800"), "id": rows("#e70011", WHITE), "mc": rows("#ce1126", WHITE),
    "co": rows(("#fcd116", 2), ("#003893", 1), ("#ce1126", 1)), "th": rows("#a51931", WHITE, ("#2d2a4a", 2), WHITE, "#a51931"), "es": spain(),
    "fr": cols("#1f3f9e", WHITE, "#ef3340"), "it": cols("#008c45", WHITE, "#cd212a"), "be": cols(BLACK, "#fdda24", "#ef3340"),
    "ie": cols("#169b62", WHITE, "#ff883e"), "ro": cols("#002b7f", "#fcd116", "#ce1126"), "ng": cols("#008751", WHITE, "#008751"), "pe": cols("#d91023", WHITE, "#d91023"),
    "fi": nordic(WHITE, "#0a3a8c"), "se": nordic("#0a5ea8", "#fecb00"), "dk": nordic("#c8102e", WHITE),
    "no": nordic("#ba0c2f", "#00205b", WHITE), "is": nordic("#02529c", "#dc1e35", WHITE),
    "cz": rows(WHITE, "#d7141a").poly([(0, 0), (256, 256), (0, 512)], "#11457e"),
    "ch": Flag("#da291c").box(212, 122, 88, 268, WHITE).box(122, 212, 268, 88, WHITE),
    "gb": union(Flag(), 0, 0, 512), "ge": georgia(), "gr": greece(), "us": usa(), "ca": canada(), "eu": europe(),
    "tr": Flag("#e30a17").moon(212, 256, 126, WHITE, "#e30a17", 32, 101).star(346, 256, 58, WHITE, turn=-pi / 2),
    "az": rows("#00b5e2", "#ef3340", "#509e2f").moon(240, 256, 62, WHITE, "#ef3340", 18, 52).star(312, 256, 34, WHITE, 8, 0.5),
    "jp": Flag().disk(256, 256, 134, "#bc002d"), "kr": korea(), "cn": china(), "hk": hongkong(), "tw": taiwan(), "sg": singapore(),
    "my": malaysia(), "vn": Flag("#da251d").star(256, 264, 146, "#ffff00"), "in": india(), "kz": kazakhstan(), "uz": uzbekistan(),
    "ae": rows("#00732f", WHITE, BLACK).box(0, 0, 150, 512, "#e8112d"), "qa": qatar(), "il": israel(),
    "by": belarus(), "au": australia(), "nz": zealand(), "br": brazil(), "ar": argentina(), "za": africa(),
    "cl": rows(WHITE, "#d52b1e").box(0, 0, 220, 256, "#0039a6").star(130, 146, 62, WHITE), "hr": croatia(), "pt": portugal(),
    "ma": Flag("#c1272d").star(256, 264, 132, "#006233").star(256, 264, 96, "#c1272d"),
    "tn": Flag("#e70013").disk(256, 256, 138, WHITE).moon(244, 256, 96, "#e70013", WHITE, 28, 78).star(280, 256, 52, "#e70013", turn=-pi / 2),
    "pk": Flag("#01411c").box(0, 0, 130, 512, WHITE).moon(292, 262, 108, WHITE, "#01411c", 30, 96).star(360, 196, 42, WHITE, turn=0.6),
}

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for code, flag in FLAGS.items(): flag.save(code)
    print(len(FLAGS), "флагов,", sum(f.stat().st_size for f in OUT.glob("*.webp")) // 1024, "КБ")
