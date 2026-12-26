"""Draws the ear tag of domesticated animals: yellow plastic with a darker rim."""
import random
from pathlib import Path

from PIL import Image

random.seed(3)
image = Image.new("RGBA", (16, 16))
for x in range(16):
    for y in range(16):
        shade = random.choice((0, 0, 14))
        image.putpixel((x, y), (242 - shade, 186 - shade, 38, 255))
image.save(Path(__file__).parent.parent / "src/main/resources/assets/ecology/textures/entity/ear_tag.png")
