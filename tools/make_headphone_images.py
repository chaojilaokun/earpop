from PIL import Image, ImageDraw, ImageFilter
import numpy as np, os, math

OUT = r"D:\Dev\earpop\app\src\main\res\drawable-nodpi"
os.makedirs(OUT, exist_ok=True)


def chroma_transparent(img, bg=(54, 54, 54), tol=10):
    """Make the flat #363636 background transparent via flood fill from the borders."""
    a = np.asarray(img.convert("RGB")).astype(np.int16)
    h, w = a.shape[:2]
    close = (np.abs(a - np.array(bg)).sum(axis=2) <= tol)
    from collections import deque
    seen = np.zeros((h, w), dtype=bool)
    dq = deque()
    for x in range(w):
        for y in (0, h - 1):
            if close[y, x] and not seen[y, x]:
                seen[y, x] = True
                dq.append((y, x))
    for y in range(h):
        for x in (0, w - 1):
            if close[y, x] and not seen[y, x]:
                seen[y, x] = True
                dq.append((y, x))
    while dq:
        y, x = dq.popleft()
        for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            ny, nx = y + dy, x + dx
            if 0 <= ny < h and 0 <= nx < w and close[ny, nx] and not seen[ny, nx]:
                seen[ny, nx] = True
                dq.append((ny, nx))
    rgba = np.dstack([a.astype(np.uint8), np.where(seen, 0, 255).astype(np.uint8)])
    return Image.fromarray(rgba, "RGBA")


# ---------- 1. over-ear: FreeAIPics soft 3D render (free for personal/commercial use) ----------
ov = Image.open(r"D:\Dev\tools\hp_over_ear_src.png").convert("RGBA")
ov.thumbnail((520, 520), Image.LANCZOS)
ov.save(os.path.join(OUT, "hp_over_ear.png"))
print("over-ear", ov.size)

# ---------- 2. in-ear: static frame from our existing turntable render (buds only) ----------
tt = Image.open(r"D:\Dev\tools\tt_100.png").convert("RGB")
a = np.asarray(tt).astype(np.int16)
mask = (np.abs(a - 54).sum(axis=2) > 26)
cols = mask.sum(axis=0)
# find left cluster (the two buds) — scan first cluster of columns with content
runs = []
in_run = False
for x, c in enumerate(cols):
    if c > 3 and not in_run:
        start = x
        in_run = True
    elif c <= 3 and in_run:
        runs.append((start, x - 1))
        in_run = False
if in_run:
    runs.append((start, len(cols) - 1))
print("column runs:", runs[:4])
x0, x1 = runs[0]
seg = mask[:, x0:x1 + 1]
ys = np.where(seg.any(axis=1))[0]
y0, y1 = int(ys.min()), int(ys.max())
pad = 26
box = (max(0, x0 - pad), max(0, y0 - pad), min(tt.width, x1 + pad), min(tt.height, y1 + pad))
print("in-ear crop box", box)
buds = tt.crop(box)
buds = chroma_transparent(buds)
# pad to square so aspect is neutral in the card
side = max(buds.size)
sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
sq.paste(buds, ((side - buds.width) // 2, (side - buds.height) // 2))
sq.thumbnail((520, 520), Image.LANCZOS)
sq.save(r"D:\Dev\tools\hp_in_ear_old_reference.png")  # superseded by tools/render_inear.py (space-grey 3D render)
print("in-ear", sq.size)

# ---------- 3. clip-on (ear-clip / open-ear): custom lavender soft render matching the style ----------
S = 3
W, H = 900 * S, 470 * S
canvas = Image.new("RGBA", (W, H), (0, 0, 0, 0))


def lavender_grad(w, h, c1=(203, 191, 238), c2=(141, 124, 204), angle=35):
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    t = (xx / max(w - 1, 1)) * math.cos(math.radians(angle)) + (yy / max(h - 1, 1)) * math.sin(math.radians(angle))
    t = np.clip(t, 0, 1)[..., None]
    g = np.array(c1, dtype=np.float32) * (1 - t) + np.array(c2, dtype=np.float32) * t
    return Image.fromarray(g.astype("uint8"), "RGB")


def soft_shadow(layer):
    a = layer.split()[3].point(lambda p: int(p * 0.55))
    sh = Image.new("RGBA", layer.size, (0, 0, 0, 0))
    sh.putalpha(a)
    return sh.filter(ImageFilter.GaussianBlur(16 * S))


def draw_clip(cx, cy, mirror=False, tilt=-10):
    g = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(g)
    # C-shaped ear hook
    hook_box = [cx - 150 * S, cy - 150 * S, cx + 150 * S, cy + 150 * S]
    hook = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    hd = ImageDraw.Draw(hook)
    hd.arc(hook_box, start=200, end=520, fill=(185, 172, 230, 255), width=int(52 * S))
    # hook highlight
    hd.arc([cx - 132 * S, cy - 132 * S, cx + 132 * S, cy + 132 * S], start=215, end=330, fill=(226, 218, 250, 255), width=int(10 * S))
    # outer slim dark seam on hook
    hd.arc([cx - 176 * S, cy - 176 * S, cx + 176 * S, cy + 176 * S], start=250, end=350, fill=(120, 105, 175, 255), width=int(5 * S))
    g.alpha_composite(hook)
    # bean speaker pod at the bottom end of the hook
    pod = lavender_grad(int(210 * S), int(150 * S))
    pm = Image.new("L", pod.size, 0)
    ImageDraw.Draw(pm).ellipse([0, 0, pod.width - 1, pod.height - 1], fill=255)
    podr = pod.convert("RGBA")
    podr.putalpha(pm)
    # highlights
    hl = Image.new("RGBA", pod.size, (0, 0, 0, 0))
    ImageDraw.Draw(hl).ellipse([int(28 * S), int(18 * S), int(120 * S), int(52 * S)], fill=(246, 242, 255, 150))
    hl = hl.filter(ImageFilter.GaussianBlur(7 * S))
    podr.alpha_composite(hl)
    px, py = cx - 65 * S, cy + 80 * S
    g.alpha_composite(podr, (px, py))
    # dark speaker mesh circle
    d = ImageDraw.Draw(g)
    mesh = [cx - 12 * S, cy + 120 * S, cx + 48 * S, cy + 180 * S]
    d.ellipse(mesh, fill=(44, 40, 66, 255))
    d.ellipse([mesh[0] + 8 * S, mesh[1] + 8 * S, mesh[2] - 8 * S, mesh[3] - 8 * S], fill=(84, 76, 122, 255))
    for i in range(4):
        for j in range(4):
            mx = mesh[0] + 16 * S + i * 10 * S
            my = mesh[1] + 16 * S + j * 10 * S
            d.ellipse([mx, my, mx + 5 * S, my + 5 * S], fill=(30, 27, 48, 255))
    # small status LED
    d.ellipse([cx + 44 * S, cy + 98 * S, cx + 54 * S, cy + 108 * S], fill=(150, 235, 190, 255))
    if mirror:
        g = g.transpose(Image.FLIP_LEFT_RIGHT)
        g = g.transpose(Image.FLIP_TOP_BOTTOM) if False else g
    g = g.rotate(tilt, resample=Image.BICUBIC, center=(cx, cy))
    return g


left = draw_clip(int(270 * S), int(250 * S), mirror=False, tilt=-8)
# subtle shadow below
sh = soft_shadow(left)
base = Image.new("RGBA", (W, H), (0, 0, 0, 0))
base.alpha_composite(sh, (0, int(22 * S)))
base.alpha_composite(left)
# second earbud mirrored (and tinted slightly darker for depth)
right = draw_clip(int(630 * S), int(235 * S), mirror=False, tilt=8)
sh2 = soft_shadow(right)
base.alpha_composite(sh2, (0, int(26 * S)))
base.alpha_composite(right)
final = base.resize((900, 470), Image.LANCZOS)
final.save(os.path.join(OUT, "hp_clip.png"))
print("clip-on", final.size)

# preview sheet for inspection
prev = Image.new("RGB", (900, 620), (54, 54, 54))
p1 = Image.open(os.path.join(OUT, "hp_over_ear.png")); p1.thumbnail((220, 220))
p2 = Image.open(os.path.join(OUT, "hp_in_ear.png")); p2.thumbnail((220, 220))
p3 = Image.open(os.path.join(OUT, "hp_clip.png")); p3.thumbnail((420, 220))
prev.paste(p1, (20, 20), p1)
prev.paste(p2, (260, 20), p2)
prev.paste(p3, (20, 300), p3)
prev.save(r"D:\Dev\tools\hp_types_preview.jpg", quality=90)
print("preview saved")
