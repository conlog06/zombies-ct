#!/usr/bin/env python3
"""Erzeugt das Zombies-Ressourcenpaket – deterministisch (fester Zufalls-Seed).

Inhalt (Namespace "zombies"):
  * Waffen-Modelle (16x16 Pixel-Art, waagerecht gehalten) + "Ultimativ"-Varianten
  * Icons: Gold, Perks, Power-Ups, Maschinen (für Menüs & schwebende Shop-Anzeigen)
  * Mob-Skins als Equipment-Assets (64x32 Rüstungs-Layout) – jeder Mob-Typ bekommt
    einen eigenen kompletten Körper-Skin, der über Helm/Brust/Hose/Schuhe getragen wird.
  * Wolf-Panzer-Skin für den Köter

Ausgabe: resourcepack/ (Quellordner) und src/main/resources/pack/ZombiesPack.zip
Aufruf:  python3 tools/generate_pack.py
"""
import io, json, os, random, zipfile
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PACK = os.path.join(ROOT, "resourcepack")
ZIP = os.path.join(ROOT, "src", "main", "resources", "pack", "ZombiesPack.zip")
NS = "zombies"
FILES = {}  # Pfad im Pack -> bytes


def put_json(path, obj):
    FILES[path] = (json.dumps(obj, indent=2, ensure_ascii=False) + "\n").encode("utf-8")


def put_png(path, im):
    b = io.BytesIO()
    im.save(b, "PNG", optimize=True)
    FILES[path] = b.getvalue()


def img(w=16, h=16):
    return Image.new("RGBA", (w, h), (0, 0, 0, 0))


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c[:3]) + (255,)


def outline(im, color=(22, 22, 26, 255)):
    src = im.copy(); out = im.copy(); w, h = im.size
    for y in range(h):
        for x in range(w):
            if src.getpixel((x, y))[3]:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < w and 0 <= ny < h and src.getpixel((nx, ny))[3]:
                    out.putpixel((x, y), color)
                    break
    return out


# ════════════════════════════════════════════════════════════════ Waffen
# Waagerechte Sprites: Lauf nach rechts, Griff unten links. Das Modell hält sie geradeaus.

def gun(body, accent, barrel_len=8, barrel_y=6, grip_x=3, stock=True, scope=False, mag=True,
        thick=False, muzzle=None, ult=False):
    im = img(); d = ImageDraw.Draw(im)
    metal = (70, 72, 80, 255)
    if ult:  # Ultimativ: grünlich-goldene Akzente
        accent = (90, 230, 110, 255)
        body = shade(body, 1.15)
    # Lauf
    by = barrel_y
    d.rectangle((15 - barrel_len, by, 15, by + (1 if thick else 0)), fill=metal)
    d.line((15 - barrel_len, by, 15, by), fill=shade(metal, 1.35))
    # Gehäuse
    d.rectangle((2, by, 10, by + 3), fill=body)
    d.line((2, by, 10, by), fill=shade(body, 1.3))
    # Griff
    d.rectangle((grip_x, by + 3, grip_x + 2, by + 7), fill=shade(body, 0.75))
    d.point((grip_x, by + 7), fill=shade(body, 0.55))
    if mag:
        d.rectangle((7, by + 3, 8, by + 6), fill=shade(metal, 0.9))
    if stock:
        d.rectangle((0, by + 1, 2, by + 4), fill=shade(body, 0.85))
    if scope:
        d.rectangle((4, by - 3, 10, by - 2), fill=(40, 40, 46, 255))
        d.point((10, by - 3), fill=(120, 200, 255, 255))
        d.line((6, by - 1, 8, by - 1), fill=(40, 40, 46, 255))
    d.line((3, by + 2, 9, by + 2), fill=accent)
    if muzzle:
        d.rectangle((14, by - 1, 15, by + 1), fill=muzzle)
    return outline(im)


def knife(ult=False):
    im = img(); d = ImageDraw.Draw(im)
    blade = (205, 210, 220, 255) if not ult else (150, 255, 170, 255)
    for i in range(8):
        d.point((6 + i, 9 - i), fill=blade)
        d.point((7 + i, 9 - i), fill=shade(blade, 0.8))
    d.point((14, 1), fill=shade(blade, 1.1))
    d.line((4, 10, 7, 13), fill=(60, 60, 64, 255))  # Parierstange
    d.line((2, 13, 5, 10), fill=(95, 60, 35, 255))   # Griff
    d.line((1, 14, 4, 11), fill=(70, 42, 22, 255))
    return outline(im)


def rocket(ult=False):
    im = img(); d = ImageDraw.Draw(im)
    tube = (85, 110, 70, 255) if not ult else (110, 150, 90, 255)
    d.rectangle((1, 5, 14, 8), fill=tube)
    d.line((1, 5, 14, 5), fill=shade(tube, 1.3))
    d.rectangle((13, 4, 15, 9), fill=(55, 55, 60, 255))
    d.rectangle((0, 4, 1, 9), fill=(55, 55, 60, 255))
    d.polygon([(14, 6), (15, 6), (15, 7), (14, 7)], fill=(230, 80, 40, 255))
    d.rectangle((5, 9, 6, 12), fill=(60, 60, 64, 255))
    d.rectangle((9, 9, 10, 11), fill=(60, 60, 64, 255))
    d.line((3, 7, 11, 7), fill=(240, 200, 60, 255) if not ult else (90, 230, 110, 255))
    return outline(im)


def flamer(ult=False):
    im = gun((160, 50, 40, 255), (255, 170, 40, 255), barrel_len=6, thick=True, stock=False,
             muzzle=(255, 140, 30, 255), ult=ult)
    d = ImageDraw.Draw(im)
    d.ellipse((2, 9, 6, 13), fill=(200, 60, 40, 255))  # Tank
    d.point((3, 10), fill=(255, 200, 160, 255))
    return outline(im)


def zapper(ult=False):
    im = img(); d = ImageDraw.Draw(im)
    body = (60, 80, 150, 255) if not ult else (60, 150, 110, 255)
    d.rectangle((2, 6, 10, 9), fill=body)
    d.line((2, 6, 10, 6), fill=shade(body, 1.4))
    d.rectangle((3, 9, 5, 13), fill=shade(body, 0.7))
    for x, y in [(11, 5), (12, 7), (13, 5), (14, 7), (15, 6)]:
        d.point((x, y), fill=(140, 230, 255, 255))
    d.line((11, 8, 14, 8), fill=(200, 245, 255, 255))
    d.rectangle((6, 4, 8, 5), fill=(170, 240, 255, 255))
    return outline(im)


def blowpipe(ult=False):
    im = img(); d = ImageDraw.Draw(im)
    wood = (120, 150, 60, 255) if not ult else (90, 200, 90, 255)
    d.line((0, 8, 15, 6), fill=wood, width=2)
    d.line((0, 8, 15, 6), fill=shade(wood, 1.3))
    for x in (3, 7, 11):
        d.line((x, 6, x, 9), fill=(80, 50, 30, 255))
    d.point((15, 5), fill=(170, 60, 200, 255))
    return outline(im)


def puncher(ult=False):
    im = img(); d = ImageDraw.Draw(im)
    c = (190, 50, 50, 255) if not ult else (60, 190, 90, 255)
    d.rectangle((6, 3, 14, 11), fill=c)
    d.line((6, 3, 14, 3), fill=shade(c, 1.35))
    for x in (8, 10, 12):
        d.line((x, 3, x, 5), fill=shade(c, 0.7))
    d.rectangle((2, 7, 6, 12), fill=(90, 90, 96, 255))
    d.rectangle((0, 9, 2, 14), fill=(60, 40, 30, 255))
    return outline(im)


WEAPONS = {
    "messer": lambda u: knife(u),
    "pistole": lambda u: gun((90, 92, 100, 255), (200, 170, 80, 255), barrel_len=5, stock=False, ult=u),
    "sturmgewehr": lambda u: gun((95, 80, 60, 255), (220, 180, 60, 255), barrel_len=9, ult=u),
    "schrotflinte": lambda u: gun((120, 75, 40, 255), (200, 200, 200, 255), barrel_len=10, thick=True, mag=False, ult=u),
    "praezisionsgewehr": lambda u: gun((60, 70, 60, 255), (160, 220, 255, 255), barrel_len=11, scope=True, ult=u),
    "raketenwerfer": lambda u: rocket(u),
    "flammenwerfer": lambda u: flamer(u),
    "blitzschleuder": lambda u: zapper(u),
    "frostkanone": lambda u: gun((80, 150, 200, 255), (220, 250, 255, 255), barrel_len=8, thick=True,
                                 muzzle=(200, 245, 255, 255), stock=False, ult=u),
    "giftpfeilrohr": lambda u: blowpipe(u),
    "wasserwerfer": lambda u: gun((60, 130, 220, 255), (255, 220, 60, 255), barrel_len=6, stock=False,
                                  muzzle=(120, 200, 255, 255), ult=u),
    "goldgraeber": lambda u: gun((200, 160, 40, 255), (255, 240, 150, 255), barrel_len=7, ult=u),
    "schockfaust": lambda u: puncher(u),
}

GUN_DISPLAY = {
    "thirdperson_righthand": {"rotation": [0, -90, 0], "translation": [0, 3, 1], "scale": [0.85, 0.85, 0.85]},
    "thirdperson_lefthand": {"rotation": [0, 90, 0], "translation": [0, 3, 1], "scale": [0.85, 0.85, 0.85]},
    "firstperson_righthand": {"rotation": [0, -90, 5], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
    "firstperson_lefthand": {"rotation": [0, 90, -5], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68]},
}


def add_item(name, im, parent="minecraft:item/generated", display=None):
    put_png(f"assets/{NS}/textures/item/{name}.png", im)
    model = {"parent": parent, "textures": {"layer0": f"{NS}:item/{name}"}}
    if display:
        model["display"] = display
    put_json(f"assets/{NS}/models/item/{name}.json", model)
    put_json(f"assets/{NS}/items/{name}.json", {"model": {"type": "minecraft:model", "model": f"{NS}:item/{name}"}})


# ════════════════════════════════════════════════════════════════ Icons

def coin():
    im = img(); d = ImageDraw.Draw(im)
    d.ellipse((1, 1, 14, 14), fill=(181, 120, 18, 255))
    d.ellipse((2, 2, 13, 13), fill=(255, 196, 40, 255))
    d.ellipse((4, 4, 11, 11), fill=(240, 170, 25, 255))
    d.rectangle((7, 5, 8, 10), fill=(255, 230, 120, 255))
    return outline(im)


def bottle(liquid, symbol):
    im = img(); d = ImageDraw.Draw(im)
    d.rectangle((6, 1, 9, 3), fill=(150, 110, 70, 255))
    d.rectangle((5, 4, 10, 5), fill=(210, 230, 240, 255))
    d.ellipse((2, 5, 13, 15), fill=(210, 230, 240, 255))
    d.ellipse((3, 7, 12, 14), fill=liquid)
    d.point((4, 8), fill=(255, 255, 255, 255))
    for x, y in symbol:
        d.point((x, y), fill=(255, 255, 255, 255))
    return outline(im)


def skull(c):
    im = img(); d = ImageDraw.Draw(im)
    d.ellipse((2, 1, 13, 11), fill=c)
    d.rectangle((4, 10, 11, 13), fill=c)
    d.rectangle((4, 5, 6, 7), fill=(20, 20, 20, 255)); d.rectangle((9, 5, 11, 7), fill=(20, 20, 20, 255))
    d.point((7, 9), fill=(20, 20, 20, 255)); d.point((8, 9), fill=(20, 20, 20, 255))
    for x in (5, 7, 9):
        d.point((x, 13), fill=(20, 20, 20, 255))
    return outline(im)


def ammo_box():
    im = img(); d = ImageDraw.Draw(im)
    d.rectangle((1, 7, 14, 14), fill=(80, 100, 60, 255))
    d.line((1, 7, 14, 7), fill=(110, 140, 85, 255))
    for x in (3, 6, 9, 12):
        d.rectangle((x, 2, x + 1, 6), fill=(220, 170, 50, 255))
        d.point((x, 2), fill=(200, 120, 40, 255))
    d.rectangle((5, 9, 10, 11), fill=(230, 220, 150, 255))
    return outline(im)


def hammer():
    im = img(); d = ImageDraw.Draw(im)
    d.line((3, 13, 10, 6), fill=(120, 80, 40, 255), width=2)
    d.polygon([(8, 2), (14, 8), (12, 10), (6, 4)], fill=(150, 150, 160, 255))
    return outline(im)


def bolt(c=(255, 220, 60, 255)):
    im = img(); d = ImageDraw.Draw(im)
    d.polygon([(9, 0), (3, 9), (7, 9), (5, 15), (13, 5), (9, 5), (11, 0)], fill=c)
    return outline(im)


def chest_icon():
    im = img(); d = ImageDraw.Draw(im)
    d.rectangle((1, 5, 14, 14), fill=(150, 100, 40, 255))
    d.rectangle((1, 3, 14, 7), fill=(180, 125, 55, 255))
    d.line((1, 8, 14, 8), fill=(90, 60, 25, 255))
    d.rectangle((7, 7, 8, 10), fill=(255, 210, 60, 255))
    d.text((5, 0), "?", fill=(255, 240, 120, 255))
    return outline(im)


def anvil():
    im = img(); d = ImageDraw.Draw(im)
    d.rectangle((1, 3, 14, 6), fill=(80, 80, 90, 255))
    d.rectangle((5, 7, 10, 10), fill=(65, 65, 75, 255))
    d.rectangle((3, 11, 12, 14), fill=(80, 80, 90, 255))
    d.line((1, 3, 14, 3), fill=(140, 140, 150, 255))
    d.point((12, 1), fill=(90, 230, 110, 255)); d.point((13, 0), fill=(90, 230, 110, 255))
    return outline(im)


def team():
    im = img(); d = ImageDraw.Draw(im)
    for i, c in enumerate([(220, 70, 70, 255), (70, 150, 230, 255), (90, 200, 90, 255)]):
        x = 1 + i * 5
        d.ellipse((x, 2, x + 4, 6), fill=(230, 190, 150, 255))
        d.rectangle((x, 7, x + 4, 13), fill=c)
    return outline(im)


def dragon():
    im = img(); d = ImageDraw.Draw(im)
    d.polygon([(1, 10), (6, 4), (14, 2), (11, 7), (15, 9), (8, 12), (4, 14)], fill=(150, 40, 170, 255))
    d.point((11, 4), fill=(255, 230, 60, 255))
    d.line((2, 13, 6, 15), fill=(255, 120, 40, 255))
    return outline(im)


def heart():
    im = img(); d = ImageDraw.Draw(im)
    d.ellipse((1, 2, 8, 9), fill=(220, 40, 50, 255)); d.ellipse((7, 2, 14, 9), fill=(220, 40, 50, 255))
    d.polygon([(1, 6), (14, 6), (8, 14)], fill=(220, 40, 50, 255))
    d.point((4, 4), fill=(255, 170, 170, 255))
    return outline(im)


ICONS = {
    "gold": coin(),
    # Perks
    "perk_schnellbelebung": bottle((240, 150, 60, 255), [(7, 9), (8, 9), (7, 10), (8, 11), (7, 12)]),
    "perk_schnellfeuer": bottle((210, 40, 40, 255), [(6, 10), (7, 9), (8, 10), (9, 9)]),
    "perk_extrawaffe": bottle((170, 170, 180, 255), [(7, 9), (7, 10), (6, 10), (8, 10), (7, 11)]),
    "perk_tempo": bottle((90, 200, 240, 255), [(6, 9), (7, 10), (8, 11), (9, 12)]),
    "perk_frostmunition": bottle((150, 220, 255, 255), [(7, 9), (7, 12), (6, 10), (8, 11), (6, 11), (8, 10)]),
    "perk_flammenmunition": bottle((255, 120, 30, 255), [(7, 9), (6, 11), (8, 10), (7, 12)]),
    "perk_zaeheit": bottle((240, 200, 40, 255), [(6, 10), (8, 10), (7, 11)]),
    # Power-Ups
    "pu_instakill": skull((235, 235, 225, 255)),
    "pu_maxammo": ammo_box(),
    "pu_doublegold": coin(),
    "pu_carpenter": hammer(),
    "pu_bonusgold": coin(),
    # Maschinen
    "power": bolt(),
    "ultimate": anvil(),
    "teammachine": team(),
    "lucky": chest_icon(),
    "dragon": dragon(),
    "revive": heart(),
    "ammo": ammo_box(),
}


# ════════════════════════════════════════════════════════════════ Mob-Skins (64x32 Rüstungs-Layout)
# Kopf (8,8 Front), Körper (20,20 Front 8x12), Arm (44,20), Bein (4,20). Hose: humanoid_leggings.

def box(im, x, y, w, h, d, faces):
    """Malt einen Quader im Minecraft-UV-Layout. faces: dict top/bottom/right/front/left/back -> Funktion(dr, rect)."""
    dr = ImageDraw.Draw(im)
    rects = {
        "top": (x + d, y, w, d), "bottom": (x + d + w, y, w, d),
        "right": (x, y + d, d, h), "front": (x + d, y + d, w, h),
        "left": (x + d + w, y + d, d, h), "back": (x + d + w + d, y + d, w, h),
    }
    for name, (rx, ry, rw, rh) in rects.items():
        faces(dr, name, rx, ry, rw, rh)


def noise_fill(im, rx, ry, rw, rh, base, var, rng, spots=None):
    for yy in range(ry, ry + rh):
        for xx in range(rx, rx + rw):
            f = 1.0 + rng.uniform(-var, var)
            c = shade(base, f)
            if spots and rng.random() < spots[0]:
                c = spots[1]
            im.putpixel((xx, yy), c)


def skin(spec, seed):
    """spec: skin, shirt, pants, shoes, eyes, mouth, extra(list)"""
    rng = random.Random(seed)
    im = img(64, 32)
    s = spec

    def head_faces(dr, name, rx, ry, rw, rh):
        noise_fill(im, rx, ry, rw, rh, s["skin"], 0.08, rng, s.get("skin_spots"))
        if name == "top" and s.get("hair"):
            noise_fill(im, rx, ry, rw, rh, s["hair"], 0.12, rng)
        if name in ("right", "left", "back") and s.get("hair"):
            noise_fill(im, rx, ry, rw, 2 if name != "back" else 4, s["hair"], 0.12, rng)
        if name == "front":
            if s.get("hair"):
                noise_fill(im, rx, ry, rw, 1, s["hair"], 0.12, rng)
            ey = ry + s.get("eye_y", 3)
            for ex in (rx + 1, rx + 5):
                im.putpixel((ex, ey), (20, 20, 20, 255))
                im.putpixel((ex + 1, ey), s["eyes"])
            if s.get("glow_eyes"):
                for ex in (rx + 1, rx + 5):
                    im.putpixel((ex, ey), s["eyes"])
            my = ry + 6
            for mx in range(rx + 2, rx + 6):
                im.putpixel((mx, my), s.get("mouth", (60, 20, 20, 255)))
            if s.get("teeth"):
                im.putpixel((rx + 3, my), (230, 230, 210, 255))
                im.putpixel((rx + 5, my - 0), (230, 230, 210, 255))
            for (px_, py_, c) in s.get("face_marks", []):
                im.putpixel((rx + px_, ry + py_), c)

    box(im, 0, 0, 8, 8, 8, head_faces)

    def body_faces(dr, name, rx, ry, rw, rh):
        noise_fill(im, rx, ry, rw, rh, s["shirt"], 0.10, rng, s.get("shirt_spots"))
        if name in ("front", "back") and s.get("belt"):
            noise_fill(im, rx, ry + rh - 2, rw, 1, s["belt"], 0.05, rng)
        if name == "front":
            for (px_, py_, c) in s.get("chest_marks", []):
                if 0 <= px_ < rw and 0 <= py_ < rh:
                    im.putpixel((rx + px_, ry + py_), c)
            if s.get("torn"):
                for _ in range(5):
                    tx, ty = rx + rng.randrange(rw), ry + rng.randrange(rh)
                    im.putpixel((tx, ty), shade(s["skin"], 0.9))

    box(im, 16, 16, 8, 12, 4, body_faces)

    def arm_faces(dr, name, rx, ry, rw, rh):
        sleeve = s.get("sleeve", 5)
        noise_fill(im, rx, ry, rw, rh, s["skin"], 0.08, rng, s.get("skin_spots"))
        if name not in ("bottom",):
            noise_fill(im, rx, ry, rw, min(rh, sleeve), s["shirt"], 0.10, rng)
        if name == "bottom" and s.get("claws"):
            for xx in range(rx, rx + rw, 2):
                im.putpixel((xx, ry), s["claws"])

    box(im, 40, 16, 4, 12, 4, arm_faces)

    def leg_faces(dr, name, rx, ry, rw, rh):
        noise_fill(im, rx, ry, rw, rh, s["pants"], 0.10, rng, s.get("pants_spots"))
        if name not in ("top",):
            noise_fill(im, rx, ry + rh - 3 if rh > 4 else ry, rw, min(3, rh), s["shoes"], 0.08, rng)

    box(im, 0, 16, 4, 12, 4, leg_faces)
    return im


def leggings(spec, seed):
    rng = random.Random(seed + 7)
    im = img(64, 32)
    s = spec

    def body_faces(dr, name, rx, ry, rw, rh):
        noise_fill(im, rx, ry, rw, rh, s["pants"], 0.10, rng)
        if s.get("belt"):
            noise_fill(im, rx, ry, rw, 1, s["belt"], 0.05, rng)

    box(im, 16, 16, 8, 12, 4, body_faces)

    def leg_faces(dr, name, rx, ry, rw, rh):
        noise_fill(im, rx, ry, rw, rh, s["pants"], 0.10, rng, s.get("pants_spots"))

    box(im, 0, 16, 4, 12, 4, leg_faces)
    return im


R = (255, 255, 255, 255)
MOBS = {
    # ── Totenstadt ──
    "streuner": dict(skin=(95, 140, 80, 255), shirt=(60, 110, 150, 255), pants=(55, 55, 110, 255), shoes=(50, 40, 35, 255),
                     eyes=(20, 20, 20, 255), hair=(45, 70, 40, 255), torn=True),
    "grunzer": dict(skin=(230, 150, 150, 255), shirt=(120, 90, 40, 255), pants=(90, 60, 30, 255), shoes=(60, 40, 20, 255),
                    eyes=(250, 70, 70, 255), skin_spots=(0.12, (120, 170, 100, 255)), teeth=True,
                    face_marks=[(3, 5, (180, 100, 110, 255)), (4, 5, (180, 100, 110, 255))]),
    "knallkopf": dict(skin=(110, 150, 70, 255), shirt=(200, 40, 40, 255), pants=(40, 40, 40, 255), shoes=(30, 30, 30, 255),
                      eyes=(255, 230, 60, 255), glow_eyes=True,
                      chest_marks=[(3, 4, R), (4, 4, R), (3, 5, R), (4, 5, R), (3, 7, R), (4, 7, R)]),
    "muskelprotz": dict(skin=(75, 115, 60, 255), shirt=(30, 30, 30, 255), pants=(60, 50, 120, 255), shoes=(25, 25, 25, 255),
                        eyes=(255, 60, 60, 255), glow_eyes=True, sleeve=0, belt=(200, 170, 40, 255),
                        chest_marks=[(1, 3, (95, 140, 75, 255)), (6, 3, (95, 140, 75, 255))]),
    "glutlaeufer": dict(skin=(150, 100, 60, 255), shirt=(60, 30, 20, 255), pants=(50, 25, 20, 255), shoes=(30, 15, 10, 255),
                        eyes=(255, 160, 30, 255), glow_eyes=True, skin_spots=(0.18, (255, 120, 30, 255)),
                        shirt_spots=(0.12, (255, 90, 20, 255))),
    "lavaklumpen": dict(skin=(70, 30, 25, 255), shirt=(90, 30, 20, 255), pants=(60, 20, 15, 255), shoes=(40, 15, 10, 255),
                        eyes=(255, 220, 60, 255), glow_eyes=True, skin_spots=(0.25, (255, 110, 20, 255)),
                        shirt_spots=(0.25, (255, 150, 30, 255)), pants_spots=(0.2, (230, 90, 20, 255))),
    "knochenschuetze": dict(skin=(215, 210, 195, 255), shirt=(70, 80, 55, 255), pants=(60, 65, 45, 255), shoes=(40, 35, 30, 255),
                            eyes=(20, 20, 20, 255), belt=(110, 70, 40, 255),
                            chest_marks=[(1, 1, (110, 70, 40, 255)), (2, 2, (110, 70, 40, 255)), (3, 3, (110, 70, 40, 255)),
                                         (4, 4, (110, 70, 40, 255)), (5, 5, (110, 70, 40, 255)), (6, 6, (110, 70, 40, 255))]),
    "tiefseewaechter": dict(skin=(80, 150, 150, 255), shirt=(40, 90, 110, 255), pants=(30, 70, 90, 255), shoes=(20, 50, 60, 255),
                            eyes=(255, 150, 40, 255), glow_eyes=True, skin_spots=(0.15, (60, 120, 90, 255)),
                            face_marks=[(0, 2, (255, 150, 40, 255)), (7, 2, (255, 150, 40, 255))]),
    "schattenwandler": dict(skin=(25, 22, 30, 255), shirt=(40, 25, 60, 255), pants=(30, 20, 45, 255), shoes=(15, 10, 20, 255),
                            eyes=(220, 90, 255, 255), glow_eyes=True, shirt_spots=(0.08, (150, 60, 200, 255)), claws=(220, 90, 255, 255)),
    # Bosse Totenstadt
    "zuender": dict(skin=(100, 140, 60, 255), shirt=(170, 30, 30, 255), pants=(35, 35, 35, 255), shoes=(25, 25, 25, 255),
                    eyes=(255, 240, 80, 255), glow_eyes=True, belt=(240, 200, 60, 255),
                    chest_marks=[(x, y, R) for x in (1, 2, 5, 6) for y in (3, 4, 5, 6)]),
    "hoellenfuerst": dict(skin=(120, 40, 25, 255), shirt=(40, 15, 10, 255), pants=(30, 10, 8, 255), shoes=(255, 120, 20, 255),
                          eyes=(255, 240, 120, 255), glow_eyes=True, skin_spots=(0.3, (255, 140, 30, 255)),
                          shirt_spots=(0.2, (255, 80, 10, 255)), hair=(255, 160, 30, 255), claws=(255, 200, 60, 255)),
    "nachtmahr": dict(skin=(40, 45, 55, 255), shirt=(20, 20, 28, 255), pants=(15, 15, 22, 255), shoes=(10, 10, 14, 255),
                      eyes=(90, 255, 220, 255), glow_eyes=True, shirt_spots=(0.1, (60, 220, 200, 255)),
                      hair=(10, 10, 14, 255), claws=(90, 255, 220, 255)),
    # ── Blutvilla ──
    "moderleiche": dict(skin=(120, 125, 95, 255), shirt=(90, 30, 35, 255), pants=(45, 40, 40, 255), shoes=(35, 30, 25, 255),
                        eyes=(200, 30, 30, 255), hair=(60, 55, 50, 255), torn=True, belt=(30, 30, 30, 255)),
    "schleimling": dict(skin=(110, 190, 90, 255), shirt=(80, 170, 70, 255), pants=(60, 140, 55, 255), shoes=(50, 120, 45, 255),
                        eyes=(20, 60, 20, 255), skin_spots=(0.2, (150, 230, 130, 255)), shirt_spots=(0.2, (140, 220, 120, 255))),
    "wolfsmensch": dict(skin=(110, 95, 80, 255), shirt=(70, 60, 55, 255), pants=(60, 45, 35, 255), shoes=(110, 95, 80, 255),
                        eyes=(255, 200, 40, 255), glow_eyes=True, hair=(85, 70, 60, 255), teeth=True,
                        skin_spots=(0.25, (85, 70, 60, 255)), claws=(230, 230, 220, 255), torn=True),
    "doerrleiche": dict(skin=(45, 45, 45, 255), shirt=(25, 25, 25, 255), pants=(35, 30, 30, 255), shoes=(20, 20, 20, 255),
                        eyes=(200, 200, 200, 255), glow_eyes=True, skin_spots=(0.15, (70, 70, 70, 255))),
    "knochenritter": dict(skin=(40, 40, 42, 255), shirt=(90, 90, 100, 255), pants=(70, 70, 80, 255), shoes=(50, 50, 55, 255),
                          eyes=(255, 120, 30, 255), glow_eyes=True, belt=(160, 30, 30, 255),
                          chest_marks=[(3, y, (160, 30, 30, 255)) for y in range(1, 10)] + [(4, y, (160, 30, 30, 255)) for y in range(1, 10)]),
    "phantomleiche": dict(skin=(200, 210, 230, 255), shirt=(180, 190, 220, 255), pants=(170, 180, 210, 255), shoes=(160, 170, 200, 255),
                          eyes=(120, 200, 255, 255), glow_eyes=True),
    "schattenjuenger": dict(skin=(60, 50, 70, 255), shirt=(25, 20, 30, 255), pants=(20, 15, 25, 255), shoes=(15, 10, 20, 255),
                            eyes=(255, 255, 255, 255), glow_eyes=True, hair=(15, 10, 20, 255), belt=(120, 30, 160, 255)),
    # Bosse Blutvilla
    "der_verdorrte": dict(skin=(30, 30, 32, 255), shirt=(15, 15, 18, 255), pants=(20, 20, 22, 255), shoes=(10, 10, 12, 255),
                          eyes=(240, 60, 60, 255), glow_eyes=True, shirt_spots=(0.12, (90, 20, 20, 255)),
                          hair=(240, 240, 240, 255), claws=(240, 60, 60, 255)),
    "der_namenlose": dict(skin=(150, 110, 80, 255), shirt=(40, 160, 170, 255), pants=(60, 50, 140, 255), shoes=(60, 60, 60, 255),
                          eyes=(255, 255, 255, 255), glow_eyes=True, hair=(50, 35, 25, 255)),
}


def wolf_skin(seed):
    rng = random.Random(seed)
    im = img(64, 32)
    for y in range(32):
        for x in range(64):
            c = shade((95, 85, 75, 255), 1 + rng.uniform(-0.15, 0.15))
            if rng.random() < 0.08:
                c = (60, 120, 55, 255)          # verfaulte Flecken
            if rng.random() < 0.02:
                c = (150, 30, 30, 255)
            im.putpixel((x, y), c)
    return im


# ════════════════════════════════════════════════════════════════ Zusammenbauen

def build():
    for name, fn in WEAPONS.items():
        disp = None if name == "messer" else GUN_DISPLAY
        parent = "minecraft:item/handheld"
        add_item(name, fn(False), parent, disp)
        add_item(name + "_ult", fn(True), parent, disp)
    for name, im in ICONS.items():
        add_item(name, im)
    for i, (name, spec) in enumerate(sorted(MOBS.items())):
        put_png(f"assets/{NS}/textures/entity/equipment/humanoid/{name}.png", skin(spec, 1000 + i))
        put_png(f"assets/{NS}/textures/entity/equipment/humanoid_leggings/{name}.png", leggings(spec, 1000 + i))
        put_json(f"assets/{NS}/equipment/{name}.json", {"layers": {
            "humanoid": [{"texture": f"{NS}:{name}"}],
            "humanoid_leggings": [{"texture": f"{NS}:{name}"}]}})
    put_png(f"assets/{NS}/textures/entity/equipment/wolf_body/koeter.png", wolf_skin(77))
    put_json(f"assets/{NS}/equipment/koeter.json", {"layers": {"wolf_body": [{"texture": f"{NS}:koeter"}]}})
    put_json("pack.mcmeta", {"pack": {
        "description": "§2CrafterTeam Zombies §7– Waffen & Mob-Skins",
        "pack_format": 46, "supported_formats": {"min_inclusive": 46, "max_inclusive": 9999},
        "min_format": 46, "max_format": 9999}})

    # Vorschau-Bild (pack.png)
    prev = img(64, 64)
    z = ICONS["pu_instakill"].resize((48, 48), Image.NEAREST)
    prev.paste(z, (8, 8), z)
    put_png("pack.png", prev)

    # Quellordner
    import shutil
    if os.path.isdir(PACK):
        shutil.rmtree(PACK)
    for path, data in FILES.items():
        full = os.path.join(PACK, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "wb") as f:
            f.write(data)
    # ZIP deterministisch (feste Zeitstempel)
    os.makedirs(os.path.dirname(ZIP), exist_ok=True)
    with zipfile.ZipFile(ZIP, "w", zipfile.ZIP_DEFLATED) as z:
        for path in sorted(FILES):
            info = zipfile.ZipInfo(path, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, FILES[path])
    print(f"{len(FILES)} Dateien -> {ZIP}")


if __name__ == "__main__":
    build()
