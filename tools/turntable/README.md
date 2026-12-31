# Turntable hero art — sources & pipeline

Final shipped asset: `app/src/main/res/drawable-nodpi/earbuds_turntable.webp`
(900×390, 208 frames, 33 ms/frame, loop, ~1.65 MB) — built **from the user-provided
reference recording** (`D:\下载\Screenrecorder-2026-12-31-18-23-07-848.mp4`, Huawei AI Life
card, 1220×2712@90fps HEVC). The short self-built three.js render was rejected for low
model fidelity and is kept only as an alternative pipeline below.

## How the final loop is built (`build_reference_loop.py`)

1. Extract 30 fps frames for 4.15–11.25 s; for each frame detect the card top edge
   (#363636 at x=150/600/1050) and `delta = cardTop - 1592`.
2. The card is fully visible from ~4.38 s to ~10.98 s, but its art is already visible while
   it slides in (4.25–4.38 s) and it rotates until it fades just before sliding out
   (~10.98 s). Crop the art following the card offset: (60,1690+delta,1160,2166+delta)
   -> 900×390, keep frames where delta <= 546 and the art is present → **202 real rotating
   frames** (≈349.6° at 51.92°/s = 1.7308°/frame).
3. The remaining 10.4° (6 of 208 frames) is filled by a **horizontal-displacement morph**:
   block matching (24 px blocks, step 12, shift ±44 px) estimates the horizontal
   displacement field between the last and the first real frames (rotation about the
   vertical axis is mostly horizontal motion); both frames are warped toward each other
   and cross-faded. No mirrored frames and no pasted text — the HUAWEI logo and stem
   lettering stay readable and move with the product across the seam.
4. Loop frame k = k·360/208°; k=0 front (~0°), 52 side, 104 back, 156 other side, 207
   near 360°. Frame diffs: head 2.2–2.4, warp-filled tail 1.45–1.68, seam ~1.5–2.0.

Previous failed variant (mirrored frames about wrong axis + static text patches) caused two
visible jumps per loop at t≈0.77 s / 1.20 s in the user's screen recording — do not use.

Regenerate: `python build_reference_loop.py` (needs imageio-ffmpeg, Pillow, numpy).
Intermediate screen frames live in `D:\Dev\tools\vidframes\full30`, aligned loop frames in
`D:\Dev\tools\vidframes\loop_out`.

## Self-built 3D alternative (not shipped)

`render.html` / `server.py` / `driver.py`: three.js r160 (MIT, loaded from unpkg) scene with
our own geometry (lavender earbuds + pebble case, RoomEnvironment IBL, ACES, 900×397,
208 frames = 360°) rendered through Playwright + system Chrome headless (SwiftShader).
Kept for reference only.

App playback: `ui/AnimatedProductArt.kt` decodes the WebP with `ImageDecoder`
(`AnimatedImageDrawable`, REPEAT_INFINITE) inside an `AndroidView(ImageView)`; aspect ratio
900/390; API < 28 falls back to the vector `BudsArtwork`. Card background is fixed #363636.

## HD / 60 fps upgrade (`build_hd_loop.py`, current shipped asset)

- Real frames are now cropped at native 1100×476 and upscaled to **1320×572** (Lanczos +
  UnsharpMask 1.3/70%/2), encoded with ffmpeg `libwebp_anim -quality 85`.
- 30 fps → **60 fps (416 frames)**: for each adjacent pair A,B a midpoint is generated from a
  global horizontal shift estimate (downscaled 330×143 search ±14 px, parabolic refine,
  clamped ±8 px, fallback to plain crossfade when the gain < 2 % or at search bounds), then
  A/B are warped ±½·d and blended 50/50. Validation: 416-frame mean frame diff 1.19,
  no duplicates, every pair satisfied da≈db≈½·dab.
- ffmpeg `-framerate 62.5` (16 ms/frame) → 416 frames = 6.656 s per 360° turn.
- Asset: `earbuds_turntable.webp` 6,072,052 bytes; APK ~18.5 MB. On-device screenrecord
  (720×1600, 269 frames) frame-diff mean 1.92 / median 2.06 / max 4.50, no spikes.
- Aspect ratio unchanged (1320/572 = 900/390); `AnimatedProductArt.kt` needs no change.
