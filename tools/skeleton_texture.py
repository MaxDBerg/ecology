"""Draws the texture of old bones. Usage: python tools/skeleton_texture.py (needs Pillow)"""
import random
from pathlib import Path
from PIL import Image

random.seed(7)
BONE = [(222, 214, 190), (210, 201, 176), (230, 224, 203), (198, 188, 162)]
STAIN = [(170, 158, 130), (156, 145, 116)]
HOLE = (52, 46, 38, 255)
img = Image.new("RGBA", (64, 32))
for x in range(64):
    for y in range(32):
        img.putpixel((x, y), (*random.choice(STAIN if random.random() < 0.12 else BONE), 255))
# eyes on both sides of the skull (box 5x5x6 at 0, 20) and the nose at the front of the snout (box 3x3x4 at 24, 20)
for x in (3, 4, 13, 12):
    for y in (27, 28):
        img.putpixel((x, y), HOLE)
for x in (28, 30):
    img.putpixel((x, 25), HOLE)
img.save(Path(__file__).parents[1] / "src/main/resources/assets/ecology/textures/entity/skeleton.png")
