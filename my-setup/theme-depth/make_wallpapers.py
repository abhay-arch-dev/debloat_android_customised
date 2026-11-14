#!/usr/bin/env python3
"""Layered landscape wallpapers with a depth cut-out, drawn from nothing but code.

Every scene is written twice into wallpapers/:
    NN-name.jpg      the whole picture
    NN-name.fg.png   only its near layers (hills, trees, rocks) on transparency, same size

The launcher's depth_clock draws the big clock between the two, so the near scenery stands in front of the
lower part of the digits. The digits sit at about 25-54% of the screen height and 27-73% of its width, so each
scene puts something near (a peak, a ridge, tree tops) across roughly 40-52% in the middle.

    .venv/bin/python make_wallpapers.py          # needs Pillow and NumPy
    .venv/bin/python make_wallpapers.py lake     # only scenes whose name contains "lake"

Same seeds, same pictures. CC0: no photos, artwork or fonts are used.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

W, H = 1920, 1080
OUT = Path(__file__).resolve().parent / "wallpapers"
YY, XX = np.mgrid[0:H, 0:W].astype(np.float32)
X = np.arange(W, dtype=np.float32)


def col(c):
    return np.array(c, dtype=np.float32) / 255.0


# ---------------------------------------------------------------- noise and profiles

def noise1d(rng, period, octaves=6, persistence=0.5):
    out = np.zeros(W, np.float32)
    amp, total = 1.0, 0.0
    for o in range(octaves):
        p = max(4.0, period / (2 ** o))
        n = int(W / p) + 3
        pts = rng.uniform(-1, 1, n).astype(np.float32)
        t = X / p
        i = np.floor(t).astype(int)
        f = t - i
        f = (1 - np.cos(f * np.pi)) / 2
        out += amp * (pts[i] * (1 - f) + pts[i + 1] * f)
        total += amp
        amp *= persistence
    return out / total


def ridge(rng, base, amp, period=700, peaks=(), craggy=0.5, octaves=7):
    """A skyline: y (pixels from the top) per column. peaks = (x, height, half_width) in pixels."""
    n = noise1d(rng, period, octaves)
    ridged = 1 - np.abs(noise1d(rng, period * 0.6, octaves))
    y = base - amp * (n * (1 - craggy) + (ridged - 0.5) * craggy)
    for cx, h, w in peaks:
        d = np.clip(1 - np.abs(X - cx) / w, 0, 1)
        jag = 1 + 0.10 * noise1d(rng, 90, 4)
        y -= h * (d ** 1.35) * jag
    return y


def smooth(y, width):
    k = np.exp(-np.linspace(-2, 2, width) ** 2)
    k /= k.sum()
    pad = np.pad(y, width, mode="edge")
    return np.convolve(pad, k, mode="same")[width:-width]


def coverage(y):
    """Anti-aliased mask of everything below the skyline y(x)."""
    return np.clip(YY - y[None, :] + 0.5, 0, 1)


# ---------------------------------------------------------------- painting

class Canvas:
    def __init__(self):
        self.rgb = np.zeros((H, W, 3), np.float32)
        self.fg = np.zeros((H, W), np.float32)

    def paint(self, mask, color, front=False):
        m = mask[..., None]
        self.rgb = self.rgb * (1 - m) + color * m
        if front:
            self.fg = np.maximum(self.fg, mask)
        else:
            # a back layer painted over a front one (mist, a reflection) is part of the background there
            self.fg = self.fg * (1 - mask)

    def overlay(self, mask, color):
        """Tint over everything, front or back (light, mist in front of the near hills, the dark bottom)."""
        m = mask[..., None]
        self.rgb = self.rgb * (1 - m) + color * m


def sky(c, stops):
    t = YY / H
    out = np.zeros((H, W, 3), np.float32)
    ys = [s[0] for s in stops]
    cs = [col(s[1]) for s in stops]
    for ch in range(3):
        out[..., ch] = np.interp(t, ys, [k[ch] for k in cs])
    c.rgb = out


def glow(c, x, y, size, color, strength):
    d = np.sqrt((XX - x) ** 2 + ((YY - y) * 1.25) ** 2) / size
    a = np.exp(-d * d) * strength
    c.overlay(a, col(color))


def disc(c, x, y, r, color):
    d = np.sqrt((XX - x) ** 2 + (YY - y) ** 2)
    c.overlay(np.clip(r - d + 0.5, 0, 1), col(color))


def stars(c, rng, count, below=0.55):
    s = np.zeros((H, W), np.float32)
    xs = rng.integers(0, W, count)
    ys = (rng.uniform(0, 1, count) ** 1.5 * H * below).astype(int)
    b = rng.uniform(0.25, 1.0, count) ** 2
    s[ys, xs] = b
    img = Image.fromarray((s * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.7))
    s = np.asarray(img, np.float32) / 255 * 2.2
    c.overlay(np.clip(s, 0, 1), col((240, 244, 255)))


def aurora(c, rng, color_a, color_b, top=0.08, bottom=0.42):
    t = (YY / H - top) / (bottom - top)
    band = np.clip(t, 0, 1)
    wave = noise1d(rng, 900, 4) * 0.35
    curtain = np.clip(1 - np.abs((YY / H) - (top + (bottom - top) * (0.55 + wave[None, :]))) / 0.16, 0, 1)
    rays = 0.5 + 0.3 * noise1d(rng, 26, 2)[None, :] + 0.25 * noise1d(rng, 160, 3)[None, :]
    a = curtain * rays * (1 - band) ** 0.4 * 0.75
    mix = np.clip(YY / (H * bottom), 0, 1)[..., None]
    colr = col(color_a) * mix + col(color_b) * (1 - mix)
    c.rgb = c.rgb * (1 - a[..., None]) + colr * a[..., None]


def mountain(c, y, top, bottom, light=(1, 0), shade=0.0, snow=None, depth=260, front=False, rng=None):
    """A layer under skyline y: colour from top (at the ridge) to bottom, faces lit by the slope."""
    mask = coverage(y)
    k = np.clip((YY - y[None, :]) / depth, 0, 1)[..., None]
    rgb = col(top) * (1 - k) + col(bottom) * k
    if shade:
        slope = np.gradient(smooth(y, 41))
        lit = np.tanh(-slope * light[0] * 0.9)[None, :, None]       # faces turned to the light are brighter
        fade = np.exp(-np.clip(YY - y[None, :], 0, None) / (depth * 0.9))[..., None]
        rgb = rgb * (1 + shade * lit * fade)
    if snow is not None:
        line, amount, scol = snow
        cap = np.clip((line - y)[None, :] / 120, 0, 1)                # only where the ridge is above the snowline
        jag = noise1d(rng, 60, 4)[None, :] * 18
        within = np.clip(1 - (YY - y[None, :] + jag) / (amount * cap[0][None, :] + 1e-3), 0, 1)
        s = (within * cap)[..., None]
        slope = np.gradient(smooth(y, 25))[None, :, None]
        snowc = col(scol) * (0.78 + 0.28 * np.tanh(-slope * light[0]))
        rgb = rgb * (1 - s) + snowc * s
    m = mask[..., None]
    c.rgb = c.rgb * (1 - m) + rgb * m
    if front:
        c.fg = np.maximum(c.fg, mask)
    else:
        c.fg = c.fg * (1 - mask)
    return mask


def mist(c, y_base, height, color, amount):
    t = np.clip(1 - np.abs(YY - y_base) / height, 0, 1) ** 1.6
    c.overlay(t * amount, col(color))


def pines(rng, base_y, xs, h_range, scale2=2):
    """Anti-aliased mask of pine trees standing on base_y(x)."""
    img = Image.new("L", (W * scale2, H * scale2), 0)
    d = ImageDraw.Draw(img)
    for x in xs:
        x = float(x)
        h = rng.uniform(*h_range)
        w = h * rng.uniform(0.26, 0.36)
        b = base_y[int(np.clip(x, 0, W - 1))] + 6
        tiers = rng.integers(5, 8)
        for i in range(tiers):
            ty = b - h + h * (i / tiers) * 0.92
            tb = b - h + h * ((i + 1.6) / tiers) * 0.92
            tw = w * (0.25 + 0.75 * (i + 1) / tiers) / 2
            jit = rng.uniform(-0.15, 0.15) * tw
            d.polygon([((x) * scale2, (ty) * scale2), ((x - tw + jit) * scale2, tb * scale2),
                       ((x + tw + jit) * scale2, tb * scale2)], fill=255)
        d.rectangle([(x - w * 0.05) * scale2, (b - h * 0.12) * scale2, (x + w * 0.05) * scale2, (b + 4) * scale2],
                    fill=255)
    img = img.resize((W, H), Image.LANCZOS)
    return np.asarray(img, np.float32) / 255


def reflect(c, water_y, tint, darken=0.55, ripple=3.0, rng=None):
    """Mirror everything above water_y into a lake below it, with ripples and a darker tint."""
    wy = int(water_y)
    rows = np.arange(wy, H)
    src = np.clip(2 * wy - rows, 0, H - 1)
    out = c.rgb[src].copy()
    fgsrc = c.fg[src].copy()
    wob = (noise1d(rng, 30, 3) * ripple).astype(int)
    for i in range(out.shape[0]):
        shift = int(wob[i % W] * (0.4 + i / out.shape[0]))
        if shift:
            out[i] = np.roll(out[i], shift, axis=0)
            fgsrc[i] = np.roll(fgsrc[i], shift)
    depth = (np.arange(out.shape[0], dtype=np.float32) / max(1, out.shape[0]))[:, None, None]
    out = out * (darken * (1 - 0.45 * depth)) + col(tint) * (0.18 + 0.25 * depth)
    lines = (noise1d(rng, 6, 2)[None, :] * 0.5 + 0.5) * (np.sin(np.arange(out.shape[0])[:, None] * 0.9) > 0.92)
    out += lines[..., None] * 0.035
    c.rgb[wy:] = out
    c.fg[wy:] = 0                      # the water is background, except a near shore painted later
    edge = np.clip(1 - np.abs(YY - wy) / 2.5, 0, 1) * 0.25
    c.overlay(edge, col((255, 240, 230)))


def finish(c, rng, bottom_dark=0.45, top_dark=0.25):
    """Keep the header and the dock legible, a soft vignette, and a little grain against banding."""
    t = YY / H
    c.overlay(np.clip((t - 0.62) / 0.38, 0, 1) ** 1.3 * bottom_dark, col((4, 4, 8)))
    c.overlay(np.clip(1 - t / 0.22, 0, 1) ** 1.5 * top_dark, col((4, 4, 10)))
    v = np.sqrt(((XX - W / 2) / (W * 0.62)) ** 2 + ((YY - H / 2) / (H * 0.70)) ** 2)
    c.overlay(np.clip(v - 0.55, 0, 1) * 0.55, col((0, 0, 0)))
    c.rgb += rng.normal(0, 1.1 / 255, c.rgb.shape).astype(np.float32)


def save(c, name):
    OUT.mkdir(exist_ok=True)
    rgb = (np.clip(c.rgb, 0, 1) * 255 + 0.5).astype(np.uint8)
    Image.fromarray(rgb).save(OUT / f"{name}.jpg", quality=88, optimize=True, progressive=True)
    a = (np.clip(c.fg, 0, 1) * 255 + 0.5).astype(np.uint8)
    rgba = np.dstack([rgb, a])
    rgba[a == 0, :3] = 0                                              # transparent pixels compress to nothing
    Image.fromarray(rgba).save(OUT / f"{name}.fg.png", optimize=True)


# ---------------------------------------------------------------- scenes

def alpine_lake(c, rng, mood):
    """Twin forested shores, a central peak in front of the clock, mirrored in a still lake (like dusk in the Rockies)."""
    p = {
        "dawn": dict(sky=[(0, (22, 26, 52)), (0.25, (70, 70, 112)), (0.45, (196, 142, 160)), (0.55, (246, 196, 170))],
                     sun=(1180, 590, (255, 214, 180)), far=((176, 150, 176), (120, 104, 140)),
                     peak=((88, 86, 112), (40, 42, 60)), snow=(214, 212, 236), tint=(70, 66, 100), stars=0),
        "dusk": dict(sky=[(0, (28, 24, 48)), (0.22, (78, 64, 100)), (0.42, (188, 138, 168)), (0.53, (240, 170, 150))],
                     sun=(860, 600, (255, 178, 150)), far=((150, 120, 156), (96, 80, 118)),
                     peak=((70, 64, 92), (30, 28, 44)), snow=(206, 190, 218), tint=(60, 46, 80), stars=120),
        "night": dict(sky=[(0, (4, 6, 18)), (0.3, (10, 18, 40)), (0.52, (30, 46, 80))],
                      sun=(1660, 170, (200, 214, 255)), far=((40, 54, 86), (24, 32, 56)),
                      peak=((30, 38, 60), (12, 16, 28)), snow=(150, 168, 206), tint=(10, 18, 36), stars=1800),
    }[mood]
    sky(c, p["sky"])
    if p["stars"]:
        stars(c, rng, p["stars"])
    sx, sy, scol = p["sun"]
    if mood == "night":
        glow(c, sx, sy, 260, scol, 0.25)
        disc(c, sx, sy, 34, (236, 240, 255))
    else:
        glow(c, sx, sy, 520, scol, 0.55)
    water = 0.64 * H
    far = ridge(rng, 0.56 * H, 70, 500, peaks=[(420, 120, 260), (1500, 150, 300)], craggy=0.6)
    mountain(c, far, *p["far"], light=(1, 0), shade=0.25, snow=(0.50 * H, 40, p["snow"]), depth=160, rng=rng)
    mist(c, 0.60 * H, 40, p["sky"][-1][1], 0.35)
    peak = ridge(rng, 0.62 * H, 18, 400, peaks=[(990, 0.22 * H, 300), (790, 0.07 * H, 150), (1200, 0.08 * H, 170)],
                 craggy=0.7)
    mountain(c, peak, *p["peak"], light=(1, 0), shade=0.45, snow=(0.47 * H, 50, p["snow"]), depth=220,
             front=True, rng=rng)
    shore_l = 0.62 * H - 30 * np.clip(1 - X / 620, 0, 1) + 6 * noise1d(rng, 80, 3)
    shore_r = 0.62 * H - 30 * np.clip((X - 1300) / 620, 0, 1) + 6 * noise1d(rng, 80, 3)
    trees = pines(rng, shore_l, np.concatenate([rng.uniform(-40, 520, 60), rng.uniform(1400, 1960, 60)]),
                  (0.06 * H, 0.17 * H))
    # a few tall pines at the very edges frame the picture, well away from the digits
    edge_x = np.concatenate([rng.uniform(-30, 260, 9), rng.uniform(1680, 1950, 9)])
    trees = np.maximum(trees, pines(rng, shore_r, edge_x, (0.24 * H, 0.38 * H)))
    tcol = col(p["peak"][1]) * 0.55
    c.paint(trees, tcol, front=True)
    reflect(c, water, p["tint"], darken=0.62, rng=rng)
    # near rocks at the bottom corners stand in front of everything
    rocks = coverage(H - 40 + 80 * np.clip(np.abs(X - W / 2) / (W / 2), 0, 1) ** 3 * -1 + 10 * noise1d(rng, 120, 4))
    c.paint(rocks, col((8, 8, 14)), front=True)


def ranges(c, rng, mood):
    """Six ridges fading into the light; the nearest two, with pines, cross the clock."""
    p = {
        "mist": dict(sky=[(0, (20, 28, 42)), (0.35, (70, 92, 116)), (0.6, (150, 168, 182))], near=(30, 44, 56),
                     far=(150, 166, 180), mist=(184, 196, 204), sun=(600, 380, (255, 246, 226)), stars=0, amt=0.55),
        "golden": dict(sky=[(0, (36, 24, 40)), (0.3, (120, 70, 70)), (0.52, (236, 150, 90)), (0.62, (255, 204, 140))],
                       near=(56, 30, 36), far=(236, 160, 120), mist=(250, 190, 140), sun=(1300, 560, (255, 210, 150)),
                       stars=0, amt=0.35),
        "aurora": dict(sky=[(0, (2, 6, 14)), (0.4, (6, 20, 32)), (0.6, (14, 40, 52))], near=(4, 10, 16),
                       far=(36, 70, 82), mist=(40, 90, 96), sun=None, stars=1500, amt=0.25),
    }[mood]
    sky(c, p["sky"])
    if p["stars"]:
        stars(c, rng, p["stars"])
        aurora(c, rng, (60, 230, 150), (150, 90, 220))
    if p["sun"]:
        x, y, s = p["sun"]
        glow(c, x, y, 560, s, 0.6)
        disc(c, x, y, 26, s)
    n = 6
    for i in range(n):
        k = i / (n - 1)
        base = (0.47 + 0.16 * k) * H
        y = ridge(rng, base, 60 + 60 * k, 900 - 300 * k, craggy=0.35 + 0.3 * k)
        if i == n - 2:
            y = ridge(rng, 0.56 * H, 50, 600, peaks=[(980, 0.09 * H, 560)], craggy=0.5)
        top = col(p["far"]) * (1 - k) + col(p["near"]) * k
        mountain(c, y, tuple(top * 255), tuple(top * 255 * 0.7), shade=0.25 * k, depth=200,
                 front=i >= n - 2, rng=rng)
        if i < n - 1:
            mist(c, base + 30, 70, p["mist"], p["amt"] * (1 - k))
        if i == n - 1:
            t = pines(rng, y, rng.uniform(-40, 1960, 160), (0.06 * H, 0.16 * H))
            c.paint(t, col(p["near"]) * 0.8, front=True)


def dunes(c, rng, mood):
    """Sand dunes: soft crests lit on one side; the near crest runs across the clock."""
    p = {
        "sunrise": dict(sky=[(0, (40, 40, 80)), (0.3, (150, 110, 140)), (0.5, (250, 186, 150)), (0.6, (255, 220, 170))],
                        lit=(240, 170, 110), dark=(120, 64, 50), sun=(1450, 520, (255, 220, 170)), stars=0),
        "night": dict(sky=[(0, (2, 4, 14)), (0.35, (12, 14, 40)), (0.6, (40, 34, 70))],
                      lit=(96, 92, 140), dark=(22, 20, 40), sun=(280, 170, (220, 226, 255)), stars=2200),
    }[mood]
    sky(c, p["sky"])
    if p["stars"]:
        stars(c, rng, p["stars"], below=0.6)
        disc(c, *p["sun"][:2], 30, (240, 240, 255))
        glow(c, p["sun"][0], p["sun"][1], 300, p["sun"][2], 0.25)
    else:
        glow(c, p["sun"][0], p["sun"][1], 600, p["sun"][2], 0.7)
        disc(c, p["sun"][0], p["sun"][1], 34, (255, 236, 200))
    for i, (base, amp, period, front) in enumerate([(0.57, 40, 900, False), (0.60, 60, 700, False),
                                                    (0.50, 120, 1100, True), (0.86, 120, 900, True)]):
        y = base * H - amp * np.sin(X / period * np.pi * 2 + rng.uniform(0, 6)) - amp * 0.4 * noise1d(rng, 400, 3)
        k = i / 3
        mask = coverage(y)
        # one side of each crest catches the light, the other is in shade: the sharp line is what reads as 3D
        slope = np.gradient(y)
        side = (np.tanh(slope * 3) * 0.5 + 0.5)[None, :]
        shade_depth = np.clip((YY - y[None, :]) / (160 + 120 * k), 0, 1)
        lit = col(p["lit"]) * (1 - 0.35 * k)
        dark = col(p["dark"]) * (1 - 0.45 * k)
        rgb = lit * (side * (1 - shade_depth))[..., None] + dark * (1 - side * (1 - shade_depth))[..., None]
        m = mask[..., None]
        c.rgb = c.rgb * (1 - m) + rgb * m
        c.fg = np.maximum(c.fg, mask) if front else c.fg * (1 - mask)


def coast(c, rng, mood):
    """Sea stacks and a headland at sunset; the near cliff and its grass stand in front of the clock."""
    sky(c, [(0, (30, 22, 50)), (0.25, (110, 60, 90)), (0.45, (238, 120, 90)), (0.55, (255, 186, 120))])
    glow(c, 820, 590, 620, (255, 170, 110), 0.65)
    disc(c, 820, 590, 40, (255, 220, 170))
    horizon = 0.59 * H
    sea = np.clip((YY - horizon) / (H - horizon), 0, 1)
    seacol = col((200, 110, 90)) * (1 - sea[..., None]) + col((20, 18, 36)) * sea[..., None]
    m = (YY >= horizon).astype(np.float32)
    c.paint(m, seacol)
    sparkle = np.clip(1 - np.abs(XX - 820) / (60 + (YY - horizon) * 0.9), 0, 1) * (YY > horizon)
    sparkle *= (np.sin(YY * 1.7 + noise1d(rng, 20, 2)[None, :] * 6) > 0.6)
    c.overlay(sparkle * 0.35, col((255, 214, 160)))
    stacks = np.full(W, float(H))
    for cx, h, w in [(1330, 0.13 * H, 46), (1450, 0.08 * H, 34), (1540, 0.05 * H, 22)]:
        d = np.clip((w - np.abs(X - cx)) / 10, 0, 1)
        top = horizon - h + 8 * noise1d(rng, 30, 3)
        stacks = np.minimum(stacks, np.where(d > 0, top + (1 - d) * h, H))
    mountain(c, stacks, (96, 56, 70), (30, 20, 34), shade=0.3, depth=140, rng=rng)
    cliff = 0.40 * H + 0.22 * H * np.clip(X / 1250, 0, 1) ** 1.6 + 14 * noise1d(rng, 140, 5)
    cliff = np.where(X > 1500, H + 0 * X, cliff)
    cliff = np.minimum(cliff, np.where(X > 1150, 0.62 * H + (X - 1150) * 0.9, H))
    mountain(c, cliff, (74, 42, 46), (16, 10, 20), shade=0.45, depth=300, front=True, rng=rng)
    grass = pines(rng, cliff, rng.uniform(-30, 1180, 420), (6, 22))
    c.paint(grass, col((20, 14, 20)), front=True)


def moonlit_peaks(c, rng, mood):
    """Snow peaks under the moon; the nearest summit rises through the middle of the clock."""
    sky(c, [(0, (2, 4, 12)), (0.3, (8, 14, 34)), (0.55, (26, 40, 72))])
    stars(c, rng, 2000)
    glow(c, 300, 170, 320, (190, 206, 255), 0.30)
    disc(c, 300, 170, 30, (238, 242, 255))
    far = ridge(rng, 0.52 * H, 110, 500, peaks=[(300, 160, 280), (1600, 180, 300)], craggy=0.7)
    mountain(c, far, (70, 86, 124), (24, 30, 54), shade=0.5, snow=(0.46 * H, 70, (170, 186, 226)), depth=200, rng=rng)
    mist(c, 0.58 * H, 50, (60, 76, 110), 0.30)
    near = ridge(rng, 0.66 * H, 40, 500, peaks=[(1000, 0.25 * H, 420), (650, 0.10 * H, 240), (1350, 0.12 * H, 260)],
                 craggy=0.75)
    mountain(c, near, (60, 72, 104), (8, 10, 20), shade=0.6, snow=(0.50 * H, 90, (200, 214, 245)), depth=300,
             front=True, rng=rng)
    t = pines(rng, near + 0.12 * H, rng.uniform(-40, 1960, 120), (0.04 * H, 0.12 * H))
    c.paint(t, col((4, 6, 12)), front=True)


SCENES = {
    "01-alpine-lake-dawn": ("Alpine lake at dawn", lambda c, r: alpine_lake(c, r, "dawn"), 11),
    "02-misty-ranges": ("Mist over the ranges", lambda c, r: ranges(c, r, "mist"), 23),
    "03-dunes-sunrise": ("Dunes at sunrise", lambda c, r: dunes(c, r, "sunrise"), 37),
    "04-golden-ranges": ("Golden hour", lambda c, r: ranges(c, r, "golden"), 41),
    "05-alpine-lake-dusk": ("Alpine lake at dusk", lambda c, r: alpine_lake(c, r, "dusk"), 53),
    "06-sunset-coast": ("Sunset coast", lambda c, r: coast(c, r, "sunset"), 67),
    "07-moonlit-peaks": ("Moonlit peaks", lambda c, r: moonlit_peaks(c, r, "night"), 71),
    "08-aurora-ranges": ("Aurora over the ranges", lambda c, r: ranges(c, r, "aurora"), 83),
    "09-alpine-lake-night": ("Alpine lake at night", lambda c, r: alpine_lake(c, r, "night"), 97),
    "10-desert-night": ("Desert under the stars", lambda c, r: dunes(c, r, "night"), 101),
}


def main():
    only = sys.argv[1] if len(sys.argv) > 1 else ""
    lines = []
    for name, (caption, draw, seed) in SCENES.items():
        lines.append(f"{name}.jpg\t{caption}")
        if only not in name:
            continue
        rng = np.random.default_rng(seed)
        c = Canvas()
        draw(c, rng)
        finish(c, rng)
        save(c, name)
        print(name, f"{(OUT / (name + '.jpg')).stat().st_size // 1024} KB",
              f"fg {(OUT / (name + '.fg.png')).stat().st_size // 1024} KB")
    (OUT / "captions.txt").write_text("\n".join(lines) + "\n")


if __name__ == "__main__":
    main()
