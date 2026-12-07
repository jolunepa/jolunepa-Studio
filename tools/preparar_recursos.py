"""
Prepara los recursos que no se guardan en el repositorio:
- Emojis Fluent 3D (Microsoft, MIT) en WebP 256 px con nombres en español (Emojibase, MIT).
- Fuentes de Google Fonts (OFL).

Uso: python tools/preparar_recursos.py <carpeta_fluentui_emoji> <emojibase_es.json> <carpeta_fuentes_descargadas>
"""
import json
import os
import sys
from PIL import Image

fluent_dir, emojibase_path, fonts_src = sys.argv[1], sys.argv[2], sys.argv[3]
assets = os.path.join("app", "src", "main", "assets")
emoji_out = os.path.join(assets, "emoji")
fonts_out = os.path.join(assets, "fonts")
os.makedirs(emoji_out, exist_ok=True)
os.makedirs(fonts_out, exist_ok=True)


def norm_hex(h):
    parts = [p for p in h.lower().replace("_", "-").replace(" ", "-").split("-") if p and p != "fe0f"]
    return "-".join(parts)


es = {}
with open(emojibase_path, encoding="utf-8") as f:
    for e in json.load(f):
        es[norm_hex(e["hexcode"])] = e
        for sk in e.get("skins", []) or []:
            pass

GROUP_MAP = {
    "Smileys & Emotion": "caras",
    "People & Body": "personas",
    "Animals & Nature": "animales",
    "Food & Drink": "comida",
    "Travel & Places": "viajes",
    "Activities": "actividades",
    "Objects": "objetos",
    "Symbols": "simbolos",
    "Flags": "banderas",
}
BIRD_WORDS = {"bird", "eagle", "owl", "duck", "flamingo", "parrot", "swan", "peacock", "penguin", "dove",
              "rooster", "chicken", "chick", "turkey", "feather", "dodo", "egg", "nest", "goose", "hatching"}
NATURE_WORDS = {"plant", "tree", "flower", "leaf", "sun", "moon", "star", "cloud", "rain", "snow", "water",
                "wave", "mountain", "volcano", "rainbow", "herb", "cactus", "mushroom", "seedling", "blossom",
                "rose", "tulip", "sunflower", "hibiscus", "maple", "fallen", "shamrock", "clover", "globe",
                "earth", "droplet", "fire", "lightning", "snowflake", "tornado", "fog", "comet", "rock", "wood",
                "coral", "lotus", "hyacinth", "sparkles", "beach", "desert", "island", "camping", "national park"}

index = []
count = 0
assets_dir = os.path.join(fluent_dir, "assets")
for name in sorted(os.listdir(assets_dir)):
    d = os.path.join(assets_dir, name)
    meta_path = os.path.join(d, "metadata.json")
    if not os.path.isfile(meta_path):
        continue
    with open(meta_path, encoding="utf-8") as f:
        meta = json.load(f)
    uni = meta.get("unicode")
    if not uni:
        continue
    png_dir = os.path.join(d, "3D")
    if not os.path.isdir(png_dir):
        png_dir = os.path.join(d, "Default", "3D")
    if not os.path.isdir(png_dir):
        continue
    pngs = [p for p in os.listdir(png_dir) if p.endswith(".png")]
    if not pngs:
        continue
    hexkey = norm_hex(uni.replace(" ", "-"))
    try:
        im = Image.open(os.path.join(png_dir, pngs[0])).convert("RGBA")
        im.thumbnail((256, 256), Image.LANCZOS)
        im.save(os.path.join(emoji_out, hexkey + ".webp"), "WEBP", quality=82, method=6)
    except Exception as ex:
        print("Saltado", name, ex)
        continue
    group = GROUP_MAP.get(meta.get("group", ""), "objetos")
    en_words = " ".join([meta.get("cldr", ""), name] + meta.get("keywords", [])).lower()
    if group == "animales" and any(w in en_words.split() or w in en_words for w in BIRD_WORDS):
        group = "aves"
    elif group == "animales" and any(w in en_words for w in NATURE_WORDS):
        group = "naturaleza"
    elif group == "viajes" and any(w in en_words for w in NATURE_WORDS):
        group = "naturaleza"
    e = es.get(hexkey)
    label = (e.get("label") if e else None) or meta.get("cldr", name)
    tags = " ".join((e.get("tags") or []) if e else [])
    index.append({"h": hexkey, "n": label, "k": (tags + " " + en_words).strip(), "g": group})
    count += 1

with open(os.path.join(emoji_out, "index.json"), "w", encoding="utf-8") as f:
    json.dump(index, f, ensure_ascii=False, separators=(",", ":"))
print("Emojis preparados:", count)

n = 0
for fn in sorted(os.listdir(fonts_src)):
    if fn.lower().endswith((".ttf", ".otf")) and os.path.getsize(os.path.join(fonts_src, fn)) > 1000:
        with open(os.path.join(fonts_src, fn), "rb") as a, open(os.path.join(fonts_out, fn), "wb") as b:
            b.write(a.read())
        n += 1
print("Fuentes copiadas:", n)
