"""Makes the Android launcher icons and splash screens from packaging/icon.png (the computer installer's icon).

Usage: python3 scripts/make-icons.py   (from the mobile folder, after `npx cap add android`)
"""
from pathlib import Path

from PIL import Image

mobile = Path(__file__).resolve().parent.parent
res = mobile / "android" / "app" / "src" / "main" / "res"
source = Image.open(mobile.parent / "packaging" / "icon.png").convert("RGBA")
background = source.getpixel((128, 20))[:3]

# The rupee sign alone: everything that is not the dark background, cropped tight.
mask = Image.new("L", source.size, 0)
pixels = source.load()
for y in range(source.height):
    for x in range(source.width):
        r, g, b, a = pixels[x, y]
        if a > 0 and r + g + b > 300:
            mask.putpixel((x, y), 255)
box = mask.getbbox()
sign = Image.new("RGBA", source.size, (0, 0, 0, 0))
sign.paste(source, (0, 0), mask)
sign = sign.crop(box)

densities = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def centred(canvas_size, image, height):
    canvas = Image.new("RGBA", canvas_size, (0, 0, 0, 0))
    scale = height / image.height
    resized = image.resize((max(1, round(image.width * scale)), max(1, round(height))), Image.LANCZOS)
    canvas.paste(resized, ((canvas_size[0] - resized.width) // 2, (canvas_size[1] - resized.height) // 2), resized)
    return canvas


for name, factor in densities.items():
    folder = res / ("mipmap-" + name)
    legacy = round(48 * factor)
    source.resize((legacy, legacy), Image.LANCZOS).save(folder / "ic_launcher.png")
    round_icon = Image.new("RGBA", (legacy, legacy), (0, 0, 0, 0))
    circle = Image.new("L", (legacy * 4, legacy * 4), 0)
    from PIL import ImageDraw
    ImageDraw.Draw(circle).ellipse((0, 0, legacy * 4 - 1, legacy * 4 - 1), fill=255)
    filled = Image.new("RGBA", (legacy, legacy), background + (255,))
    filled.alpha_composite(centred((legacy, legacy), sign, legacy * 0.5))
    round_icon.paste(filled, (0, 0), circle.resize((legacy, legacy), Image.LANCZOS))
    round_icon.save(folder / "ic_launcher_round.png")
    # Adaptive icon: 108dp canvas, the sign inside the 66dp safe zone.
    fg = round(108 * factor)
    centred((fg, fg), sign, 40 * factor).save(folder / "ic_launcher_foreground.png")

(res / "values" / "ic_launcher_background.xml").write_text(
    '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">#%02X%02X%02X</color>\n</resources>\n'
    % background)

# Splash screens: the app's dark green with the rupee sign in the middle.
for folder in res.glob("drawable*"):
    splash = folder / "splash.png"
    if splash.exists():
        size = Image.open(splash).size
        image = Image.new("RGBA", size, background + (255,))
        image.alpha_composite(centred(size, sign, min(size) * 0.18))
        image.convert("RGB").save(splash)

print("Icons and splash screens written; background #%02X%02X%02X" % background)
