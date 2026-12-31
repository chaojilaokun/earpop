"""Build the popup hero art WebP from the user-provided reference recording.

Input : reference mp4 (default D:/下载/Screenrecorder-2026-12-31-18-23-07-848.mp4)
Output: app/src/main/res/drawable-nodpi/earbuds_turntable.webp (208 frames, 33 ms, loop)

Pipeline (all pixels come from the recording; nothing is redrawn)
-----------------------------------------------------------------
1. Extract every screen frame at 30 fps for 4.15..11.25 s (1220x2712).
2. For each frame detect the card top edge (bg #363636 at x=150/600/1050) and its offset
   delta = top - 1592. The card slides in (delta 403..18 at indices 3..6) and out
   (delta 4..467 at 205..208, art already blank -> excluded).
3. Frames with art present and delta <= 546 (art bottom still on screen) are aligned by
   cropping (60, 1690+delta, 1160, 2166+delta) -> resized 900x390. Result: 202 real
   rotating frames (indices 3..204, 349.6 deg at 51.92 deg/s = 1.7308 deg/frame).
4. The missing 6 frames (10.4 deg) to complete 360 deg / 208 frames are synthesized by a
   horizontal-displacement morph between the last real frame (angle ~350 deg) and the
   first real frame (0 deg): a block-matched horizontal displacement field (rotation is
   about a vertical axis) warps both ends toward each other while cross-fading.
   No mirrored frames, no pasted text: the HUAWEI logo/stem text stay readable and move
   with the object across the seam.
5. Encode 208 frames x 33 ms, loop=0, 900x390 WebP (~1.65 MB).

Requires: imageio-ffmpeg, Pillow, numpy.
"""
import glob
import os
import subprocess

import imageio_ffmpeg
import numpy as np
from PIL import Image

VIDEO = r"D:\下载\Screenrecorder-2026-12-31-18-23-07-848.mp4"
WORK = r"D:\Dev\tools\vidframes\full30"
OUT_DIR = r"D:\Dev\tools\vidframes\loop_out"
WEBP = r"D:\Dev\earpop\app\src\main\res\drawable-nodpi\earbuds_turntable.webp"

T0, T1 = 4.15, 11.25
N = 208
CROP_X0, CROP_X1 = 60, 1160
CROP_Y0, CROP_Y1 = 1690, 2166
CARD_TOP = 1592
MAX_DELTA = 546  # art bottom (2166+delta) must stay on the 2712-px screen


def extract():
    os.makedirs(WORK, exist_ok=True)
    for f in glob.glob(os.path.join(WORK, "*.jpg")):
        os.remove(f)
    subprocess.run(
        [imageio_ffmpeg.get_ffmpeg_exe(), "-v", "error", "-y", "-ss", str(T0), "-to", str(T1),
         "-i", VIDEO, "-vf", "fps=30", "-q:v", "2", os.path.join(WORK, "%03d.jpg")],
        check=True,
    )


def card_top(path):
    a = np.asarray(Image.open(path).convert("RGB")).astype(np.int16)
    run = 0
    for y in range(1300, 2712):
        ok = all(abs(a[y, x, 0] - 54) < 8 and abs(a[y, x, 1] - 54) < 8 and abs(a[y, x, 2] - 54) < 8
                 for x in (150, 600, 1050))
        run = run + 1 if ok else 0
        if run >= 25:
            return y - run + 1
    return None


def art_mean(im):
    return float(np.asarray(im.convert("L").resize((90, 39)), dtype=np.float32).mean())


def bilinear(img, sx, sy, W, H):
    sx = np.clip(sx, 0, W - 1.001)
    sy = np.clip(sy, 0, H - 1.001)
    x0 = np.floor(sx).astype(np.int32)
    y0 = np.floor(sy).astype(np.int32)
    fx = (sx - x0)[..., None]
    fy = (sy - y0)[..., None]
    a = img[y0, x0] * (1 - fx) + img[y0, x0 + 1] * fx
    b = img[y0 + 1, x0] * (1 - fx) + img[y0 + 1, x0 + 1] * fx
    return a * (1 - fy) + b * fy


def fill_gap(last, first, count):
    """Horizontal block-matched displacement + warp + crossfade (count intermediate frames)."""
    H, W = last.shape[:2]
    L = last.mean(axis=2)
    R = first.mean(axis=2)
    BS, STEP, MAXS = 24, 12, 44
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
    for _ in range(80):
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
    d = np.clip(d.astype(np.float32), -MAXS, MAXS)
    Y, X = np.mgrid[0:H, 0:W].astype(np.float32)
    out = []
    for j in range(1, count + 1):
        t = j / (count + 1.0)
        wl = bilinear(last, X - t * d, Y, W, H)
        wf = bilinear(first, X + (1 - t) * d, Y, W, H)
        out.append(np.clip((1 - t) * wl + t * wf, 0, 255).astype(np.uint8))
    return out


def main():
    extract()
    files = sorted(glob.glob(os.path.join(WORK, "*.jpg")))
    real = []
    for f in files:
        top = card_top(f)
        if top is None:
            continue
        delta = top - CARD_TOP
        if delta < 0 or delta > MAX_DELTA:
            continue
        im = Image.open(f).convert("RGB").crop((CROP_X0, CROP_Y0 + delta, CROP_X1, CROP_Y1 + delta))
        if art_mean(im) < 80:
            continue  # art faded out (slide-out tail) or not yet visible
        real.append(np.asarray(im.resize((900, 390), Image.LANCZOS), dtype=np.float32))
    print("real rotating frames", len(real))
    frames = [np.clip(x, 0, 255).astype(np.uint8) for x in real]
    gap = N - len(frames)
    if gap > 0:
        frames += fill_gap(real[-1], real[0], gap)
    frames = frames[:N]
    A = [x.astype(np.float32) for x in frames]
    ds = [round(float(np.mean(np.abs(A[i] - A[i - 1]))), 2) for i in range(1, N)]
    print("frames", len(frames), "gap filled", gap)
    print("tail diffs", ds[-8:], "seam", round(float(np.mean(np.abs(A[-1] - A[0]))), 2))
    os.makedirs(OUT_DIR, exist_ok=True)
    for f in glob.glob(os.path.join(OUT_DIR, "*.png")):
        os.remove(f)
    images = []
    for i, arr in enumerate(frames):
        im = Image.fromarray(arr)
        im.save(os.path.join(OUT_DIR, "g%03d.png" % i))
        images.append(im)
    images[0].save(WEBP, save_all=True, append_images=images[1:], duration=33, loop=0, quality=84, method=4)
    print("webp bytes", os.path.getsize(WEBP))


if __name__ == "__main__":
    main()
