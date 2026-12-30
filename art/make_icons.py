# Draws the KTV icon, TV banner and the start screen's little TV into app/src/main/res
# (run: python3 art/make_icons.py; needs Pillow).
#
# A simple little TV saying "KTV" on its screen (Pixelify Sans, yellow, glowing softly), on a starry navy. The same
# TV is the icon, the banner and the start screen's little TV.
import os
import random

from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, '..', 'app', 'src', 'main', 'res')
PIXEL_FONT = os.path.join(HERE, '..', 'app', 'src', 'main', 'assets', 'fonts', 'pixelify.ttf')

SS = 4
BG, PANEL, LINE, FIELD = (12, 19, 36), (20, 31, 58), (42, 60, 102), (58, 79, 128)
CREAM, CREAM_LO, INK = (247, 236, 217), (222, 209, 186), (6, 10, 22)
MUTED, YELLOW = (169, 183, 214), (255, 207, 90)
CORAL, MINT = (255, 123, 102), (98, 227, 182)
# the drawing's own box (units): the TV's body (no antennas, no shadow) and a unit of room round it
BOX_W, BOX_H = 94, 56


def vertical(w, h, top, bottom):
    g = Image.new('RGB', (1, 64))
    for y in range(64):
        t = y / 63
        g.putpixel((0, y), tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    return g.resize((max(1, w), max(1, h)), Image.BICUBIC)


def tv(scale, label='KTV'):
    """The TV on a transparent layer, `scale` pixels a unit (drawn SS times larger by the caller): a cream body, a
    dark screen saying `label` in yellow with a soft glow, two knobs. No shadow, no outline (simpler, without
    a shadow down and to the right)."""
    s = scale
    img = Image.new('RGBA', (round(BOX_W * s), round(BOX_H * s)), (0, 0, 0, 0))

    def R(x0, y0, x1, y1):
        return (x0 * s, y0 * s, x1 * s, y1 * s)

    def fill(box, radius, top, bottom):
        mask = Image.new('L', img.size, 0)
        ImageDraw.Draw(mask).rounded_rectangle(R(*box), radius=radius * s, fill=255)
        img.paste(vertical(img.width, img.height, top, bottom), (0, 0), mask)

    fill((1, 1, 93, 55), 8, (255, 249, 238), CREAM_LO)      # the body: cream, lit from above
    fill((7, 7, 65, 49), 5, (31, 47, 86), BG)               # the screen: night blue
    font = ImageFont.truetype(PIXEL_FONT, int(21 * s))
    font.set_variation_by_axes([700])
    d = ImageDraw.Draw(img)
    tb = d.textbbox((0, 0), label, font=font)
    tx, ty = 36 * s - (tb[2] - tb[0]) / 2 - tb[0], 28 * s - (tb[3] - tb[1]) / 2 - tb[1]
    glow = Image.new('RGBA', img.size, (0, 0, 0, 0))            # a soft yellow glow round the name, like a star's
    ImageDraw.Draw(glow).text((tx, ty), label, font=font, fill=YELLOW + (170,))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(2.4 * s)))
    d = ImageDraw.Draw(img)
    d.text((tx, ty), label, font=font, fill=YELLOW + (255,))
    d.ellipse(R(74, 16, 84, 26), fill=CORAL + (255,))          # the knobs
    d.ellipse(R(74, 30, 84, 40), fill=MINT + (255,))
    return img


def sky(w, h, dot, seed=11, avoid=None):
    img = Image.new('RGBA', (w, h), BG + (255,))
    d = ImageDraw.Draw(img)
    rnd = random.Random(seed)
    for _ in range(int(w * h / (dot * dot) * 0.0016)):
        x, y = rnd.randrange(w), rnd.randrange(h)
        if avoid and avoid[0] <= x <= avoid[2] and avoid[1] <= y <= avoid[3]:
            continue
        a = rnd.choice([70, 110, 160, 220])
        sz = dot if rnd.random() < 0.85 else dot * 2
        d.rectangle((x, y, x + sz - 1, y + sz - 1), fill=(CREAM if rnd.random() < 0.8 else YELLOW) + (a,))
    return img



def save(img, path, size):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.resize(size, Image.LANCZOS).save(path, optimize=True)
    print('wrote', os.path.relpath(path, os.path.join(HERE, '..')), size)


def scene(w, h, share, words):
    """The sky and the TV on it, centred, drawn SS times larger (one RGBA image)."""
    W, H = w * SS, h * SS
    scale = min(H * share / BOX_H, W * 0.9 / BOX_W)
    art = tv(scale)
    x, y = (W - art.width) // 2, (H - art.height) // 2
    pad = int(6 * scale)
    img = sky(W, H, max(SS, int(scale * 0.9)), avoid=(x - pad, y - pad, x + art.width + pad, y + art.height + pad))
    img.alpha_composite(art, (x, y))
    return img


def alone(w, h, share, words):
    """The TV alone on a transparent picture, centred (SS times larger)."""
    W, H = w * SS, h * SS
    art = tv(min(H * share / BOX_H, W * share / BOX_W))
    img = Image.new('RGBA', (W, H), (0, 0, 0, 0))
    img.alpha_composite(art, ((W - art.width) // 2, (H - art.height) // 2))
    return img


def rounded(img, radius):
    m = Image.new('L', img.size, 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, img.size[0] - 1, img.size[1] - 1), radius, fill=255)
    out = Image.new('RGBA', img.size, (0, 0, 0, 0))
    out.paste(img, (0, 0), m)
    return out


def main():
    densities = {'mdpi': 1, 'hdpi': 1.5, 'xhdpi': 2, 'xxhdpi': 3, 'xxxhdpi': 4}
    for name, k in densities.items():
        # Classic launcher icon (48 dp): a rounded square of sky with the TV saying "KTV".
        px = int(48 * k)
        icon = scene(px, px, 0.5, True)
        save(rounded(icon, int(px * SS * 0.22)), os.path.join(RES, 'mipmap-' + name, 'ic_launcher.png'), (px, px))
        # Adaptive icon layers (108 dp): the launcher cuts its own shape; the TV stays in the safe middle (66 dp).
        px = int(108 * k)
        save(sky(px * SS, px * SS, max(SS, int(px * SS / 108 * 1.2)), seed=11), os.path.join(RES, 'mipmap-' + name, 'ic_launcher_background.png'), (px, px))
        save(alone(px, px, 0.5, True), os.path.join(RES, 'mipmap-' + name, 'ic_launcher_foreground.png'), (px, px))
    # TV banner: 320 x 180 px in drawable-xhdpi, as Android TV asks: the TV saying "KTV" on the sky.
    save(scene(320, 180, 0.74, True).convert('RGB'), os.path.join(RES, 'drawable-xhdpi', 'banner.png'), (320, 180))
    # The start screen's little TV (62 x 38 dp).
    for name, k in (('xhdpi', 2), ('xxxhdpi', 4)):
        w, h = int(62 * k), int(38 * k)
        save(alone(w, h, 1.0, False), os.path.join(RES, 'drawable-' + name, 'mark.png'), (w, h))


if __name__ == '__main__':
    main()
