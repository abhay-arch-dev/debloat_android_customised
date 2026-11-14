#!/usr/bin/env python3
"""Turn your own photos into depth wallpapers for theme-depth.

For each photo listed in PHOTOS below it writes, into wallpapers/:
    NN-name.jpg      the photo cropped to 16:9 at 1920x1080, with the top bar and dock areas gently darkened
    NN-name.fg.png   a cut-out of everything that is not sky (mountains, trees, buildings), same size

The cut-out comes from a sky-segmentation model (U^2-Net "skyseg", ../../tools-shared/models/skyseg.onnx).
For each column, everything below the first solid stretch of non-sky is kept, so a lake reflecting the sky
does not punch holes in it. Photos marked depth=False (space pictures, no horizon) get no cut-out: the clock
sits in front of them.

    ../.venv/bin/python make_photo_wallpapers.py              # all photos
    ../.venv/bin/python make_photo_wallpapers.py fuji         # only names containing "fuji"

Needs Pillow, NumPy and onnxruntime (in ../.venv). Afterwards: add the names to config.json's wallpaper_moods
and push the theme with tools/theme.sh.
"""
import os
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

HERE = Path(__file__).resolve().parent
OUT = HERE / "wallpapers"
SRC = Path(os.environ.get("PHOTOS_DIR", HERE / "photos"))   # your own photos (not in the repo)
# U^2-Net sky segmentation, 176 MB: download it once (see my-setup/README.md) or set SKYSEG_MODEL.
MODEL = Path(os.environ.get("SKYSEG_MODEL", HERE / "skyseg.onnx"))
W, H = 1920, 1080
# Where depth_clock draws the digits (DepthClock.java): about 27-73% across, 25-54% down.
CLOCK_BOX = (int(0.27 * W), int(0.255 * H), int(0.73 * W), int(0.535 * H))
# Like Apple's depth effect: keep the cut-out only if it hides less than this share of the clock area,
# otherwise the clock would vanish behind the scenery; then the clock sits in front instead.
MAX_COVER = 0.45
# Below this the scenery barely touches the digits: no visible depth, so skip the cut-out and its memory.
MIN_COVER = 0.05
FONT = HERE.parent.parent / "launcher" / "app" / "src" / "main" / "res" / "font" / "outfit.ttf"


def clock_glyphs():
    """The digits as depth_clock draws them (Outfit ExtraLight, 0.40 H, condensed 0.86), as a 0..1 mask."""
    from PIL import ImageDraw, ImageFont
    font = ImageFont.truetype(str(FONT), int(0.40 * H))
    font.set_variation_by_axes([200])
    text = "10:47"
    tmp = Image.new("L", (int(font.getlength(text)) + 10, int(0.5 * H)), 0)
    ImageDraw.Draw(tmp).text((0, 0), text, font=font, fill=255, anchor="la")
    tmp = tmp.resize((int(tmp.width * 0.86), tmp.height))
    mask = Image.new("L", (W, H), 0)
    mask.paste(tmp, (int(W / 2 - tmp.width / 2), int(0.19 * H) + int(0.040 * H * 1.28) - int(0.11 * H)))
    return np.asarray(mask, np.float32) / 255

# file in SRC, output name, caption, cut-out?, vertical crop anchor (0 top .. 1 bottom), extra overall dim
PHOTOS = [
    # Add one line per photo in photos/, for example:
    # ("lake.jpg", "11-my-lake", "My favourite lake", True, 0.5, 0.0),
    # ("space.webp", "12-galaxy", "A galaxy", False, 0.5, 0.0),   # False: no depth cut-out
]


def cover(img, anchor):
    """Scale to cover 1920x1080 and crop, keeping the vertical anchor (0 = top, 1 = bottom)."""
    s = max(W / img.width, H / img.height)
    img = img.resize((round(img.width * s), round(img.height * s)), Image.LANCZOS)
    x = (img.width - W) // 2
    y = round((img.height - H) * anchor)
    return img.crop((x, y, x + W, y + H))


def grade(rgb, dim):
    """Keep the white clock, pills and dock legible on bright photos: a soft dark top, a darker dock area."""
    a = rgb.astype(np.float32) / 255
    t = np.linspace(0, 1, H, dtype=np.float32)[:, None, None]
    lum = float((a * np.array([0.299, 0.587, 0.114], np.float32)).sum(-1).mean())
    dim = dim + max(0.0, lum - 0.42) * 0.6          # brighter photos get a little more
    a *= 1 - dim
    # A soft dark halo behind the clock, as strong as the clock area is bright (snow, glowing rings).
    x0, y0, x1, y1 = CLOCK_BOX
    clock_lum = float((a[y0:y1, x0:x1] * np.array([0.299, 0.587, 0.114], np.float32)).sum(-1).mean())
    halo = min(0.5, max(0.0, (clock_lum - 0.25) * 1.4))
    if halo > 0:
        yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
        d = ((xx - W / 2) / (W * 0.30)) ** 2 + ((yy - 0.40 * H) / (H * 0.22)) ** 2
        a *= (1 - halo * np.exp(-d))[..., None]
    a *= 1 - 0.30 * np.clip(1 - t / 0.20, 0, 1) ** 1.5       # top bar
    a *= 1 - 0.45 * np.clip((t - 0.64) / 0.36, 0, 1) ** 1.3  # dock
    return (np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8)


def sky_probability(session, rgb):
    x = np.asarray(Image.fromarray(rgb).resize((320, 320), Image.BILINEAR), np.float32) / 255
    x = (x - np.array([0.485, 0.456, 0.406], np.float32)) / np.array([0.229, 0.224, 0.225], np.float32)
    x = x.transpose(2, 0, 1)[None]
    out = session.run(None, {session.get_inputs()[0].name: x})[0][0, 0]
    out = (out - out.min()) / max(1e-6, out.max() - out.min())
    return np.asarray(Image.fromarray((out * 255).astype(np.uint8)).resize((W, H), Image.BILINEAR), np.float32) / 255


def cutout(sky):
    """Non-sky alpha, filled downward from the first solid non-sky stretch in each column, softly feathered."""
    fg = np.clip((0.55 - sky) / 0.2, 0, 1)
    solid = fg > 0.5
    run = 10
    acc = np.zeros(W, int)
    start = np.full(W, H)
    for y in range(H):                     # first row where `run` consecutive rows are non-sky
        acc = np.where(solid[y], acc + 1, 0)
        hit = (acc >= run) & (start == H)
        start[hit] = y - run + 1
    rows = np.arange(H)[:, None]
    filled = np.maximum(fg, (rows >= start[None, :] + run).astype(np.float32))
    filled[rows < np.minimum(start, H)[None, :] - 2] = 0      # nothing floating in the sky above it
    img = Image.fromarray((filled * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(1.2))
    return np.asarray(img)


def main():
    only = sys.argv[1] if len(sys.argv) > 1 else ""
    session = None
    OUT.mkdir(exist_ok=True)
    captions = {}
    cap_file = OUT / "captions.txt"
    if cap_file.exists():
        for line in cap_file.read_text().splitlines():
            if "\t" in line:
                k, v = line.split("\t", 1)
                captions[k] = v
    for src, name, caption, depth, anchor, dim in PHOTOS:
        captions[f"{name}.jpg"] = caption
        if only not in name:
            continue
        img = Image.open(SRC / src).convert("RGB")
        rgb = grade(np.asarray(cover(img, anchor)), dim)
        Image.fromarray(rgb).save(OUT / f"{name}.jpg", quality=88, optimize=True, progressive=True)
        fg = OUT / f"{name}.fg.png"
        if depth:
            if session is None:
                import onnxruntime as ort
                session = ort.InferenceSession(str(MODEL), providers=["CPUExecutionProvider"])
            alpha = cutout(sky_probability(session, rgb))
            glyphs = clock_glyphs()
            cover_share = float((glyphs * alpha / 255).sum() / glyphs.sum())
            print(f"  {name}: scenery hides {cover_share:.0%} of the digits")
            if cover_share > MAX_COVER or cover_share < MIN_COVER:
                depth = False
        if depth:
            rgba = np.dstack([rgb, alpha])
            rgba[alpha == 0, :3] = 0
            Image.fromarray(rgba).save(fg, optimize=True)
        elif fg.exists():
            fg.unlink()
        print(name, f"{(OUT / (name + '.jpg')).stat().st_size // 1024} KB",
              f"fg {fg.stat().st_size // 1024} KB" if fg.exists() else "no cut-out")
    cap_file.write_text("".join(f"{k}\t{v}\n" for k, v in sorted(captions.items())))


if __name__ == "__main__":
    main()
