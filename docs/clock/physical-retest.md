# DZIF clock retest — fourth round

Third-round evidence (`5106b85`): fill and the font preset confirmed on device; 20 glass requests admitted and routed to the body primitive, all rejected `reason=wallpaper`, with no `CLOCK_BACKDROP_*` event.

## Backdrop (cause and fix)

Decompiled SystemUI 17 `ImageEngine`:

- `drawFrameOnCanvas(Canvas, long, Rect, Bitmap, ArrayList, float)` draws to the surface when the canvas is null and into the given canvas otherwise. The earlier adapter only copied a frame from inside the surface-draw hook, and only if glass was already on at that moment. A wallpaper drawn before glass was enabled was never published. The adapter also silently refused down-scaled sources (`scale != 1`), non-sRGB images and colour-decor filters.
- `useBitmap` recycles the full-quality source right after the draw, so a bitmap reference kept from the hook is not a usable backdrop.
- `WallpaperAnimator.mCurrentScale` is 0 until the first keyguard transition. `forView` treated 0 as a zoom and rejected every draw.

`LockBackdropSource` (producer model from WaEnhancerX Community: epoch per wallpaper key, one worker, stale completions dropped, bounded retries) now asks for the texture whenever glass needs it. Routes:

1. The engine draws its own frame into a module canvas: `drawFrameOnCanvas` on the in-memory down-scaled source, else `drawFullQualityFrame` (Samsung's screenshot path). Crop hint, cover fit, colour decor and dim are native.
2. A copy of the wallpaper surface buffer only.
3. WallpaperManager image replayed with the crop hints and source scale observed from the engine's last surface draw. Without an observation it stays unavailable; no centre crop is assumed.

The texture is half the surface resolution with the exact aspect, Gaussian-blurred once (sigma 7 px) over the whole wallpaper and uploaded as a hardware bitmap. Rejections are logged as `CLOCK_BACKDROP_REJECTED stage=publish|forView reason=... gen=... route=...`; success as `CLOCK_BACKDROP_READY route=... gen=...`.

## Material

`GlyphGlass`: the bevel follows the glyph's own stroke (0.72 x median ridge half-width, 1.5–30 px), the Snell shift of a quarter-circle bevel (ior 1.5, gain 2.2, about 0.46 x bevel at peak; previously a fixed 0.55 px), per-channel dispersion, screen-space light from the upper left with luminance-adaptive rim, Fresnel and thickness shadow. Counters are distance seeds, so inner edges bend too.

## Apple-style Adaptive Clock

The adaptive switch now draws **OULG Adaptive Clock**: tabular digits and the case colon of Inter (SIL OFL 1.1), rescaled and given a HEGT axis that reproduces the 804/805 contract measured on `9_One_Stretch_Clock_H.ttf`. Digits are 0.80 em at HEGT 1 and grow 2.189 em downward at 1000, linearly, with the top fixed. Height is inserted only in bands crossed by narrow steep strokes, so bars, bowls and terminals keep their shape and the stem width does not change. Colon dots stay centred. Samsung's data is moved to 804/805 (from 0/800–802) so its p35 converter computes HEGT, and the font is swapped after `ClockNonePaddingTextView.i()` with the exact variation string Samsung built. Measurement and drawing use the same Typeface. It is an Apple-inspired design built from an open font, not SF Pro.

## Physical steps

Start with every clock flag off. Collection commands are in the handoff `VALIDATION.md`.

| Step | Action | Expected evidence |
| --- | --- | --- |
| T01_GLASS | Glass on only, detailed static lock wallpaper, Samsung clock blur off. Horizontal normal, stretch, vertical; lock/unlock; toggle glass while locked. | `CLOCK_BACKDROP_READY route=engine:...` without a wallpaper change, then per slot `CLOCK_SHADER_APPLIED mode=2` and `CLOCK_DRAW_COMMIT`. Visible refraction at the glyph edges, lit upper-left rims, wallpaper aligned behind the digits. |
| T02_ADAPTIVE | Adaptive on only, any stock stretch font. Change the heights in the editor (manual) and leave automatic expansion on. Toggle off. | `CLOCK_PRESET_SELECTED ... font=OULGAdaptiveClock`, `CLOCK_PRESET_RENDER_APPLIED effective=true bytes=... crc=... applied=wght:...,HEGT:...`. Wide Apple-style digits that stretch per slot. Off: `CLOCK_PRESET_RESTORED ... adaptiveSlots=0`. |
| T03_BOTH | Adaptive and glass on together. | Both chains on the same slots. Glass bevel follows the tall strokes. |

Known limits: the native shadow pass still paints a solid body under the material, so edges can show a faint rim of the text colour. Wide-gamut wallpapers are converted to the sRGB texture. Host tests use Robolectric hwui/Skia, not the device GPU. Animated clocks, the editor, AOD glass and P3/HDR stay native. The PR stays in draft.
