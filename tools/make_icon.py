"""Generates the app icon (PNG + multi-size ICO) with Pillow - no downloads. Outputs are checked in.
Usage: python tools/make_icon.py"""
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent


def draw(size: int) -> Image.Image:
    s = size / 256
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([8 * s, 8 * s, 248 * s, 248 * s], radius=52 * s, fill="#0B3C5D")
    # sun
    d.ellipse([132 * s, 40 * s, 212 * s, 120 * s], fill="#FFC857")
    # cloud
    for box in ([44, 96, 124, 176], [92, 72, 180, 160], [140, 108, 212, 180]):
        d.ellipse([v * s for v in box], fill="#EEF1F6")
    d.rectangle([84 * s, 136 * s, 176 * s, 180 * s], fill="#EEF1F6")
    # house line at the bottom
    d.polygon([(64 * s, 214 * s), (128 * s, 190 * s), (192 * s, 214 * s)], fill="#4CC9F0")
    d.rectangle([80 * s, 212 * s, 176 * s, 232 * s], fill="#4CC9F0")
    return img


def main():
    big = draw(256)
    for out in (ROOT / "desktop/icons/home-dashboard.png", ROOT / "desktop/src/main/resources/home-dashboard.png"):
        out.parent.mkdir(parents=True, exist_ok=True)
        big.save(out)
    big.save(ROOT / "desktop/icons/home-dashboard.ico", sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    print("icons written")


if __name__ == "__main__":
    main()
