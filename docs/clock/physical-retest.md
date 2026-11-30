# DZIF clock retest — sixth round

Fifth-round evidence (`3baf9b7`): 30 glass draws were admitted and reached the body path. All were rejected `rootSize`: window 1440x3120, wallpaper surface 1442x3120 (texture 721x1560, identity matched, engine `which=7 visible=false alive=true`).

**Placement, not equal sizes.** AOSP `WallpaperController.updateWallpaperOffset` positions a wallpaper surface wider than the display at `-(int)(avail * offset + .5f)` per axis. The default LTR offset is 0, and the engine stores the same offset in `WallpaperService.Engine.mPendingX/YOffset`. Admission computes that origin and requires the placed surface to cover the window. The shader samples `(display - surfaceOrigin) * texture/surface`. Glyph-local to window (`transformMatrixToGlobal`) to display (root location on screen) is composed explicitly. Unreadable offsets reject as `placementUnknown`; a real gap rejects as `coverage`. Geometry is logged on every verdict change in `CLOCK_BACKDROP_STATE`: display, root position and size, surface origin and size, texture size, offsets. This follows AOSP. Samsung's WMS could still differ, which only the device can show.

**Post-admission audit.**
- `textLength` was a silent return and is now logged.
- `forView` retries are bounded to three per reason and generation, so there is no 400 ms invalidation loop.
- `CLOCK_GLASS_MATERIAL` is logged when the shader is positioned. `CLOCK_DRAW_COMMIT mode=2` still only follows a replaced Paint reaching the recorder call.
- Build identity: `CLOCK_LOADER_RESOLVED ... build=<commit>`, and the version name ends in `+g<commit>`.

**Material.** The bevel follows the local stroke half-width (steepest-ascent thickness map), not a global median. Every styling term is gated by `lit`. The additive veil is gone, so blacks stay black. Host renders with identical backgrounds are in `renders/material-*.png`: native fill, `3baf9b7`, this round, and controls without refraction, without lighting and with an unblurred backdrop.

**Typography.** The round-4/5 font wrote hmtx lsb = 0, so every figure sat at the left of its advance (the left-shifted clock). Outlines are now centred with equal side bearings. Following the owner's KWGT "iOS Reflection" reference (geometry only), the revised font has: a narrow footless 1 (0.72 advance), open 4/6/9 with straight stems (Inter ss01), and own circular colon dots centred on the measured digit box. The HEGT contract is unchanged. Boards: `renders/type-board.png` (before/after, min/mid/max, weights) and `renders/type-board-reflection.png` (against the reference). Limits: Inter's flat terminals remain where the reference has rounded stem ends; widths do not adapt; this is not SF Pro and not a claim of iOS parity.

Physical validation: three steps, as in the handoff `VALIDATION.md`.

# Fifth round

Fourth-round evidence (`4cbbe53`): with Samsung clock blur on, 30 fill draws committed, 30 glass draws were rejected `nativeBlur`, and 2 backdrops were ready. With blur and adaptive colour off, 15 glass draws were admitted and reached the body path. The backdrop was ready three times (`engine:fullQuality`, 1442x3120 to 721x1560 HARDWARE), but `forView` rejected it each time with `engineHidden`, so there was no commit.

- **Validity vs producer.** `mIsEngineAlive` is the ImageEngine lifecycle (onCreate to onDestroy). `isVisible` is the WallpaperService window state. Neither tells whether a published texture still shows the displayed wallpaper. `LockBackdropSource.admission` now accepts a frame when all of these hold: the selected engine is alive; the wallpaper identity (WallpaperManager lock/system ids and flags) and native state (dim, colour decor, type) match the frame; there is no keyguard zoom on a visible engine; the display is primary and unrotated; root size equals surface size. Visibility is reported in `CLOCK_BACKDROP_STATE`, with `visible`, `alive`, `preview`, `which`, the selected and frame engines, the generation and the verdict, but it no longer rejects. While a re-render runs, the last texture is served only if its identity is unchanged.
- **Engine selection.** Preview engines (picker and editor) and destroyed engines are never selected. A hidden engine never displaces a visible one. Destroying the selected engine falls back to the remaining live lock engine.
- **Re-invalidation.** A rejection schedules a clock invalidation 400 ms later. Engine visibility changes and every toggle invalidate every digit slot seen so far, not only the slots admitted earlier. That earlier restriction is the likely cause of the intermittent fill.
- **Samsung blur.** ClockBlurManager (cq0) draws the body at alpha 127 over a SemBlurInfo host that blurs the wallpaper through the same glyph paths. Glass now draws the body copy opaque, which replaces that material inside the glyph. No Samsung setting or view is changed: with glass off or not composable, the native blur and alpha return on the next frame.
- **Fill colour.** The diagnostic fill is now saturated magenta.

Steps for this round: (1) glass with Samsung clock blur off; (2) glass with Samsung clock blur on, with adaptive colour left as you use it; (3) glass with the adaptive font. Expect `CLOCK_BACKDROP_READY`, `CLOCK_BACKDROP_STATE ... verdict=admitted`, then `CLOCK_SHADER_APPLIED mode=2 ... nativeBlur=replaced|none` and `CLOCK_DRAW_COMMIT`.

The adaptive font logged `requestedHegt=false applied=wght:700`: Samsung sent no HEGT for that clock (no stretched heights). Expansion is verified on the host and still has to be confirmed on a stretched clock.

# Fourth round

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
