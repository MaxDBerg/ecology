"""Draws the placeholder muskox texture. Usage: python tools/muskox_texture.py (needs Pillow)"""
import random
from pathlib import Path
from PIL import Image

random.seed(4)
img = Image.new("RGBA", (128, 64))
OUT = Path(__file__).parents[1] / "src/main/resources/assets/ecology/textures/entity/muskox.png"


def fill(x, y, w, h, colors, streaks=False):
    for i in range(w):
        column = random.choice(colors)
        for j in range(h):
            c = column if streaks and random.random() < 0.75 else random.choice(colors)
            img.putpixel((x + i, y + j), (*c, 255))


HAIR = [(58, 40, 28), (66, 46, 32), (50, 34, 24), (74, 53, 37)]
DARK = [(40, 28, 21), (46, 32, 23)]
SADDLE = [(134, 108, 78), (122, 97, 70), (145, 119, 88)]
HORN = [(196, 180, 146), (180, 163, 130)]
TIP = [(70, 58, 46), (60, 50, 40)]
LEG = [(176, 158, 130), (164, 146, 119)]

fill(0, 0, 76, 39, HAIR, True)                 # body 14x15x24
fill(24 + 2, 13, 10, 11, SADDLE)               # pale patch on the back
fill(0, 34, 76, 5, DARK, True)                 # hem of the skirt
fill(0, 39, 48, 15, HAIR, True)                # hump 12x3x12
fill(48, 39, 16, 12, LEG)                      # legs 4x8x4
fill(48, 49, 16, 2, TIP)
fill(76, 0, 34, 19, HAIR, True)                # head 8x10x9
fill(76 + 9, 15, 8, 4, [(150, 130, 105), (140, 121, 98)])   # muzzle
for x in (76 + 9, 76 + 16):                    # eyes
    img.putpixel((x, 13), (12, 9, 8, 255))
fill(76, 19, 30, 7, HORN)                      # horn plate
fill(106, 19, 10, 10, HORN)                    # drop of the horn
fill(106, 26, 10, 3, TIP)
fill(106, 29, 10, 5, TIP)
OUT.parent.mkdir(parents=True, exist_ok=True)
img.save(OUT)
