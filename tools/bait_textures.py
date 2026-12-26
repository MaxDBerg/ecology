"""Draws the feed bag and the baits: the same open leather bag, filled with ground feed. Usage: python tools/bait_textures.py (needs Pillow)"""
import random
from pathlib import Path
from PIL import Image

OUT = Path(__file__).parents[1] / "src/main/resources/assets/ecology/textures/item"
BAG = """
................
................
................
....oooooooo....
...oiiiiiiiio...
...oiiiiiiiio...
...hllllllllh...
....ssssssss....
...hlllmmmmdo...
..hlllmmmmmmdo..
..hllmmmmmmmdo..
..hlmmmmmmmmdo..
..hlmmmmmmmddo..
...ommmmmmddo...
....oooooooo....
................
""".split()
LEATHER = {"o": (84, 48, 28), "h": (150, 94, 56), "l": (178, 116, 72), "m": (156, 98, 60), "d": (120, 72, 43), "i": (58, 34, 22),
           "s": (226, 210, 172)}
# heap of feed: which pixels, and per bait the colours in it (first ones most common)
HEAP = [(x, 2) for x in range(6, 10)] + [(x, 3) for x in range(5, 11)] + [(x, y) for y in (4, 5) for x in range(4, 12)]
FEED = {
    "muskox": [(140, 158, 122), (112, 132, 92), (168, 184, 150), (86, 106, 66)],
    "cow": [(228, 190, 92), (206, 164, 66), (244, 214, 128), (176, 134, 50)],
    "sheep": [(222, 188, 96), (124, 164, 70), (198, 160, 70), (92, 132, 50)],
    "pig": [(226, 130, 48), (150, 40, 66), (218, 186, 120), (190, 98, 34)],
    "chicken": [(214, 198, 150), (96, 124, 56), (240, 230, 200), (74, 56, 38)],
    "horse": [(228, 190, 92), (204, 52, 46), (230, 134, 48), (206, 164, 66)],
}


def bag():
    img = Image.new("RGBA", (16, 16))
    for y, row in enumerate(BAG):
        for x, c in enumerate(row):
            if c in LEATHER:
                img.putpixel((x, y), (*LEATHER[c], 255))
    return img


OUT.mkdir(parents=True, exist_ok=True)
bag().save(OUT / "feed_bag.png")
for name, colours in FEED.items():
    random.seed(name)
    img = bag()
    for x, y in HEAP:
        img.putpixel((x, y), (*random.choices(colours, (4, 3, 3, 2))[0], 255))
    for x, y in ((5, 9), (6, 10), (5, 10), (6, 9)):  # a patch in the colour of the feed, to tell full bags apart
        img.putpixel((x, y), (*colours[(x + y) % 2], 255))
    img.save(OUT / f"{name}_bait.png")
