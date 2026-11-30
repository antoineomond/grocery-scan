"""Generates the synthetic test receipts in receipts_tests/synthetics/.

Usage: python3 receipts_tests/make_synthetics.py
Needs Pillow and the DejaVu fonts. The output is deterministic (fixed random seed), so rerunning
it reproduces the committed images. Expected results are in receipts_tests/expected_results.yaml.
"""
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = Path(__file__).resolve().parent / "synthetics"
OUT.mkdir(parents=True, exist_ok=True)
MONO = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf"
MONO_BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf"
random.seed(7)


def receipt(lines, width=720, size=30, bold_rows=(), big_rows=(), price_offset=0.0):
    """Draws a receipt. A line is either a centered string or a (label, price) tuple.

    big_rows are drawn 1.6x larger. price_offset shifts prices up by that fraction of a line,
    like receipts whose amounts are printed slightly above their labels.
    """
    font = ImageFont.truetype(MONO, size)
    bold = ImageFont.truetype(MONO_BOLD, size)
    big = ImageFont.truetype(MONO_BOLD, int(size * 1.6))
    line_h = int(size * 1.6)
    heights = [line_h * (1.6 if i in big_rows else 1) for i in range(len(lines))]
    img = Image.new("RGB", (width, int(80 + sum(heights))), "white")
    d = ImageDraw.Draw(img)
    y = 40
    for i, line in enumerate(lines):
        f = big if i in big_rows else bold if i in bold_rows else font
        if isinstance(line, tuple):  # (label, price): price right-aligned
            label, price = line
            d.text((40, y), label, fill="black", font=f)
            w = d.textlength(price, font=f)
            d.text((width - 40 - w, y - price_offset * line_h), price, fill="black", font=f)
        else:
            w = d.textlength(line, font=f)
            d.text(((width - w) / 2, y), line, fill="black", font=f)
        y += heights[i]
    return img


def photo_like(img, angle=4.0, bg=(90, 80, 70)):
    """Puts the receipt on a table: slight rotation, background, blur, noise."""
    img = img.rotate(angle, expand=True, fillcolor=bg, resample=Image.BICUBIC)
    canvas = Image.new("RGB", (img.width + 300, img.height + 300), bg)
    canvas.paste(img, (150, 150))
    canvas = canvas.filter(ImageFilter.GaussianBlur(1.2))
    px = canvas.load()
    for _ in range(canvas.width * canvas.height // 12):
        x, y = random.randrange(canvas.width), random.randrange(canvas.height)
        v = random.randint(-40, 40)
        r, g, b = px[x, y]
        px[x, y] = (max(0, min(255, r + v)), max(0, min(255, g + v)), max(0, min(255, b + v)))
    return canvas


FR = [
    "SUPERMARCHE DU CENTRE",
    "12 RUE DE LA PAIX 75002 PARIS",
    "14/11/2026  18:42",
    "",
    ("LAIT DEMI ECREME 1L", "1,15"),
    ("PAIN DE MIE", "2,30"),
    ("BANANES 1KG", "1,99"),
    ("CAMEMBERT", "3,45"),
    ("POULET FERMIER", "8,90"),
    ("REMISE FIDELITE", "-1,00"),
    "",
    ("SOUS-TOTAL", "16,79"),
    ("TOTAL", "16,79 EUR"),
    ("CB", "16,79"),
    ("TVA 5,5%", "0,87"),
]

NO = [
    "NAERBUTIKKEN TROMSØ",
    "Org.nr 999 999 999 MVA",
    "30.11.2026  17:05",
    "",
    ("Lettmelk 1L", "24,90"),
    ("Grovbrød", "39,90"),
    ("Gulost 500g", "89,90"),
    ("Epler 1,2 kg", "42,00"),
    ("Kyllingfilet 400g", "79,90"),
    ("Rabatt", "-10,00"),
    "",
    ("Subtotal", "266,60"),
    ("Mva 15%", "34,77"),
    ("Totalt", "266,60"),
    ("Bankkort", "266,60"),
]

NO_KR = [
    "KIOSKEN CAMPUS",
    "Kvittering",
    "01.12.2026  08:15",
    "",
    ("Kaffe stor", "kr 32,00"),
    ("Rundstykke m/ost", "kr 45,00"),
    ("Yoghurt", "kr 19,50"),
    ("Vannflaske 0,5L", "kr 25,00"),
    "",
    ("Å betale", "kr 121,50"),
    ("Vipps", "kr 121,50"),
]

DASHES = "-" * 38
NO_OFFSET = [
    "Salgskvittering",
    "KANTINA TEST",
    "01.12.2026 12:10",
    DASHES,
    ("Dagens suppe", "65,00"),
    ("0,42 Salat ENGANGS (@239,00)", "100,38"),
    ("Kaffe", "28,00"),
    DASHES,
    ("Subtotal:", "193,38"),
    ("Mva (0%)", "0,00"),
    ("Netto totalt", "193,38"),
    DASHES,
    ("Betalingsterminal", "193,38"),
    ("Totalt betalt", "193,38"),
    ("Veksel", "0,00"),
    DASHES,
    ("Total:", "193,38"),
]

ACCENTS = [
    "ÉPICERIE BIO",
    "02.10.2026",
    ("Crème fraîche", "2,10 €"),
    ("Pâtes complètes", "1,75 €"),
    ("Pêches", "3,20 €"),
    ("Céleri", "1,05 €"),
    ("À PAYER", "8,10 €"),
]

SHOPPING_LIST = ["Shopping list", "", "- milk", "- eggs", "- tomatoes", "- rice", "- coffee", "- yoghurt"]

fr = receipt(FR, bold_rows=(0, 12))
fr.save(OUT / "01_fr_clean.jpg", quality=92)
no = receipt(NO, bold_rows=(0, 13))
no.save(OUT / "02_no_clean.jpg", quality=92)
photo_like(fr, angle=4).save(OUT / "03_fr_photo_tilted.jpg", quality=85)
fr.rotate(180, expand=True).save(OUT / "04_fr_upside_down.jpg", quality=92)

# Pixels stored rotated 90° clockwise, EXIF Orientation=6 tells viewers to rotate back.
exif = Image.Exif()
exif[0x0112] = 6
fr.rotate(90, expand=True).save(OUT / "05_fr_exif_rot90.jpg", quality=92, exif=exif.tobytes())

receipt(ACCENTS, bold_rows=(0, 6)).save(OUT / "06_accents.jpg", quality=92)
receipt(SHOPPING_LIST, size=34).save(OUT / "07_shopping_list.jpg", quality=92)
Image.new("RGB", (800, 1200), (235, 235, 230)).save(OUT / "08_blank.jpg", quality=92)

# Large 12 MP photo, as a phone camera would produce (tests downsampling path)
big = photo_like(fr, angle=-2).resize((3000, 4000), Image.LANCZOS)
big.save(OUT / "09_fr_12mp.jpg", quality=90)

# Norwegian receipts (NOK)
photo_like(receipt(NO_KR, bold_rows=(0, 9)), angle=-3).save(OUT / "10_no_kr_tilted.jpg", quality=85)
receipt(NO_OFFSET, size=28, bold_rows=(0,), big_rows=(16,), price_offset=0.45).save(
    OUT / "11_no_offset_prices.jpg", quality=92)
no.rotate(180, expand=True).save(OUT / "12_no_upside_down.jpg", quality=92)

for p in sorted(OUT.iterdir()):
    print(p.name, Image.open(p).size, f"{p.stat().st_size // 1024} KB")
