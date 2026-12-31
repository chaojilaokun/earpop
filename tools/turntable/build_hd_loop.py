"""HD + 60 fps rebuild of the popup hero loop from the reference screen recording.

Source frames: D:/Dev/tools/vidframes/full30/*.jpg (30 fps, 1220x2712, 4.15..11.25 s)
Output frames: D:/Dev/tools/vidframes/loop_hd/g000..g415.png (1320x572)
Final WebP  : app/src/main/res/drawable-nodpi/earbuds_turntable.webp

Steps
1. 202 real rotating frames (video indices 3..204) aligned by card-top offset, cropped at
   native resolution (1100x476), Lanczos-upscaled to 1320x572 + mild unsharp mask.
2. The 6-frame gap (10.4 deg) between the last and first real frames is filled with a
   block-matched horizontal displacement warp + crossfade.
3. 30 fps -> 60 fps: midpoint of each consecutive pair (A,B) via global horizontal shift
   estimate + warp + crossfade (motion is almost purely horizontal).
4. ffmpeg libwebp_anim: 416 frames at 62.5 fps (16 ms), loop, quality 85.
"""
import glob
import os
import subprocess
import time

import imageio_ffmpeg
import numpy as np
from PIL import Image, ImageFilter

SRC = r"D:\Dev\tools\vidframes\full30"
OUT = r"D:\Dev\tools\vidframes\loop_hd"
WEBP = r"D:\Dev\earpop\app\src\main\res\drawable-nodpi\earbuds_turntable.webp"

N = 208
W, H = 1320, 572
CROP = (60, 1690, 1160, 2166)
T_IDX = (3, 204)
DELTA = {3: 403, 4: 220, 5: 92, 6: 18}
for _i in range(7, 205):
    DELTA[_i] = 0


def load_aligned(i):
    d = DELTA[i]
    im = Image.open(os.path.join(SRC, "%03d.jpg" % (i + 1))).convert("RGB")
    im = im.crop((CROP[0], CROP[1] + d, CROP[2], CROP[3] + d))
    im = im.resize((W, H), Image.LANCZOS)
    im = im.filter(ImageFilter.UnsharpMask(radius=1.3, percent=70, threshold=2))
    return np.asarray(im, dtype=np.uint8)


def bilinear(img, sx, sy):
    sx = np.clip(sx, 0, W - 1.001)
    sy = np.clip(sy, 0, H - 1.001)
    x0 = np.floor(sx).astype(np.int32)
    y0 = np.floor(sy).astype(np.int32)
    fx = (sx - x0)[..., None]
    fy = (sy - y0)[..., None]
    a = img[y0, x0] * (1 - fx) + img[y0, x0 + 1] * fx
    b = img[y0 + 1, x0] * (1 - fx) + img[y0 + 1, x0 + 1] * fx
    return a * (1 - fy) + b * fy


Y, X = np.mgrid[0:H, 0:W].astype(np.float32)


def block_field(last, first, BS=32, STEP=24, MAXS=72):
    L = last.mean(axis=2)
    R = first.mean(axis=2)
    ys = np.arange(0, H - BS + 1, STEP)
    xs = np.arange(0, W - BS + 1, STEP)
    T = np.stack([R[y:y + BS, x:x + BS].reshape(-1) for y in ys for x in xs])
    best_s = np.zeros(len(T), dtype=np.float32)
    best_e = np.full(len(T), 1e9, dtype=np.float32)
    for s in range(-MAXS, MAXS + 1):
        cand = []
        for y in ys:
            for x in xs:
                xx = x - s
                cand.append(L[y:y + BS, xx:xx + BS].reshape(-1) if 0 <= xx <= W - BS
                            else np.full(BS * BS, 255.0, dtype=np.float32))
        e = np.mean(np.abs(T - np.stack(cand)), axis=1)
        m = e < best_e
        best_e[m] = e[m]
        best_s[m] = s
    grid = best_s.reshape(len(ys), len(xs))
    err = best_e.reshape(len(ys), len(xs))
    tex = T.reshape(len(ys), len(xs), -1).std(axis=2)
    valid = (tex > 6) & (err < 60) & (np.abs(grid) < MAXS - 2)
    fld = grid.copy()
    fld[~valid] = np.nan
    for _ in range(120):
        nan = np.isnan(fld)
        if not nan.any():
            break
        p = np.pad(fld, 1, mode="edge")
        st = np.stack([p[0:-2, 0:-2], p[0:-2, 1:-1], p[0:-2, 2:], p[1:-1, 0:-2], p[1:-1, 1:-1],
                       p[1:-1, 2:], p[2:, 0:-2], p[2:, 1:-1], p[2:, 2:]])
        with np.errstate(invalid="ignore"):
            m = np.nanmean(st, axis=0)
        fld[nan] = m[nan]
    fld = np.nan_to_num(fld, nan=0.0)
    for _ in range(2):
        fld = (fld + np.roll(fld, 1, 0) + np.roll(fld, -1, 0) + np.roll(fld, 1, 1) + np.roll(fld, -1, 1)) / 5.0
    d = np.asarray(Image.fromarray(fld.astype(np.float32), mode="F").resize((W, H), Image.BILINEAR))
    return np.clip(d.astype(np.float32), -MAXS, MAXS)


def fill_gap(last, first, count):
    d = block_field(last, first)
    out = []
    for j in range(1, count + 1):
        t = j / (count + 1.0)
        wl = bilinear(last, X - t * d, Y)
        wf = bilinear(first, X + (1 - t) * d, Y)
        out.append(np.clip((1 - t) * wl + t * wf, 0, 255).astype(np.uint8))
    return out


def est_shift(A, B, maxs=14):
    a = np.asarray(Image.fromarray(A.mean(axis=2).astype(np.uint8)).resize((330, 143)), dtype=np.float32)
    b = np.asarray(Image.fromarray(B.mean(axis=2).astype(np.uint8)).resize((330, 143)), dtype=np.float32)
    errs = []
    for s in range(-maxs, maxs + 1):
        bb = np.roll(b, s, axis=1)
        errs.append(float(np.mean(np.abs(a[:, 30:-30] - bb[:, 30:-30]))))
    errs = np.array(errs)
    k = int(np.argmin(errs))
    # No clear horizontal motion (duplicate / flat frame): a zero-shift crossfade is safe.
    if k == 0 or k == len(errs) - 1:
        return 0.0
    gain = (errs[maxs] - errs[k]) / max(errs[maxs], 1e-3)
    if gain < 0.02:
        return 0.0
    d = k - maxs
    if 0 < k < len(errs) - 1:
        e0, e1, e2 = errs[k - 1], errs[k], errs[k + 1]
        den = e0 - 2 * e1 + e2
        if den > 1e-6:
            d += 0.5 * (e0 - e2) / den
    # adjacent loop frames differ by ~1.7 deg -> shift is at most a few px; clamp to guard
    # against flat-region mis-matches that would smear the midpoint frame.
    return float(max(-8.0, min(8.0, d)))


def midpoint(Af, Bf):
    d = est_shift(Af, Bf)
    wl = bilinear(Af, X - 0.5 * d, Y)
    wf = bilinear(Bf, X + 0.5 * d, Y)
    return np.clip(0.5 * wl + 0.5 * wf, 0, 255).astype(np.uint8), d


def save(arr, i):
    Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8)).save(os.path.join(OUT, "g%03d.png" % i))


def main():
    t0 = time.time()
    real = [load_aligned(i) for i in range(T_IDX[0], T_IDX[1] + 1)]
    print("real", len(real), round(time.time() - t0, 1), flush=True)
    gap = N - len(real)
    gapf = fill_gap(real[-1].astype(np.float32), real[0].astype(np.float32), gap)
    frames = real + gapf
    print("gap filled", gap, round(time.time() - t0, 1), flush=True)

    os.makedirs(OUT, exist_ok=True)
    for f in glob.glob(os.path.join(OUT, "*.png")):
        os.remove(f)
    shifts = []
    idx = 0
    for k in range(N):
        A = frames[k]
        B = frames[(k + 1) % N]
        mid, d = midpoint(A.astype(np.float32), B.astype(np.float32))
        shifts.append(d)
        save(A, idx)
        save(mid, idx + 1)
        idx += 2
        if k % 26 == 0:
            print("midpoints", k, round(time.time() - t0, 1), flush=True)
    print("shifts", round(min(shifts), 2), round(max(shifts), 2), "saved", idx, flush=True)

    ff = imageio_ffmpeg.get_ffmpeg_exe()
    subprocess.run(
        [ff, "-v", "error", "-y", "-framerate", "62.5", "-i", os.path.join(OUT, "g%03d.png"),
         "-c:v", "libwebp_anim", "-loop", "0", "-quality", "85", "-compression_level", "4", WEBP],
        check=True,
    )
    print("webp bytes", os.path.getsize(WEBP), "total", round(time.time() - t0, 1), "s")


if __name__ == "__main__":
    main()
