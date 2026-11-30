# Native Clock Depth Effect — feasibility audit (DZIF)

Status: audit only. No depth code ships in this round; the Clock page shows the option as unavailable. Liquid Glass stays the priority.

Goal: the native clock may overlap the wallpaper subject, and only the clock pixels that should sit behind the subject are hidden. Three behaviours are preserved: Samsung's own adaptation (stretch_ui avoidance), adaptation with partial overlap, and manual expansion.

## Contracts confirmed in the DZIF APKs (decompiled here)

| Contract | Where | What it gives |
| --- | --- | --- |
| `WallpaperManager.semGetWallpaperBackgroundRegion(int which, int userId, String sceneId, int rotation)` → `Bundle` | AOD `aod.d26.C` (reflection wrapper; `FLAG_DISPLAY_PHONE=4`, `FLAG_DISPLAY_SUB=16`, `FLAG_MODE_MASK=60`) | `bundle.getParcelable("background_region")` → `android.graphics.Region` (read in `aod.w06.B`). The same call is used in `aod.t68` for `expand_offset_x` / `expand_offset_y` (`WallpaperExpandInfo`: Left/Right/Top/None). |
| `WallpaperManager.semGetWallpaperSceneId(int which, int userId)` → `String` | AOD `aod.vu2` (`GetWallpaperSceneIdUseCase[stretch_ui]`), also present in SystemUI and Dressroom | Scene key for region caches and stale-scene checks (`runStretchMeasureProcess: skip stale scene before save`). |
| `WallpaperBgRegionProvider[clock_position]` | AOD `aod.k49` (+ cache clear in `aod.w49`) | Region cache keyed by `sceneId:rotation:which:WxH`; evicts a cached Region whose bounds no longer match the display `SizeF`, so the region lives in display-size space. |
| `WallpaperRegionRepositoryImpl_<category>[stretch_ui]` | AOD `aod.g59` | Holds the `WallpaperManager` used by the region/expand calls per clock category. |
| `GetClockMovableAreaRegionUseCase[clock_position]` | AOD `aod.bt2` | Movable area, shortcut area and widget container exclusions for the clock: the lock-screen constraints the effect must respect. |
| `RunStretchMeasureProcessUseCase` / `runStretchMeasureProcess` | AOD `aod.fa6`, `aod.rt2` | Feeds `background_region` and the expand info into `PositionSuggestionConfig` (region, movable area, size constraints, stretch data); the suggester resizes/moves the clock to avoid the subject. |
| `ObjectCaptureProvider.getInstance(Context)` → `ObjectCapture` | Dressroom `com.samsung.android.app.sdk.deepsky.objectcapture` (deepsky SDK 8.5.13; SRIB or ArcSoft backend) | `MaskedObjectResult(isCaptured, maskedObject: Bitmap, mask: int[], boundingBox: Rect, ...)`, `ObjectInfo(objBitmap, boundRect)`. Runs in the Dressroom process, not SystemUI. |

Not confirmed here: the Region's granularity on device (rectangle runs per row or coarse blocks); whether `background_region` is the subject's complement at pixel or block resolution; the exact display/crop transform for non-default crops. The AOD logs `[PRINT_REGION]` from `WallpaperBgRegionProvider`, which gives that evidence on device without new code.

## Reference: BlueOutside/Dressroom-Advanced (external, read, not imported)

`docs/research/ONE_UI_DEPTH_DEEP_DIVE.md` and `DEPTH_RESEARCH.md` reach the same conclusion: One UI uses the region for stretch_ui avoidance, not z-depth. They describe their subject mask as a union of non-zero runs of the ObjectCapture bitmap, in wallpaper-source space, which still needs crop/scale mapping. Their claim that the Region is "coarse" and "too jagged" for hairline edges is plausible but unverified on this firmware.

## Proposed architecture (separated)

1. **Segmentation** (`DepthMask`): primary source `semGetWallpaperBackgroundRegion` for the current `sceneId` (native, no model). Subject = display bounds minus background region. Optional second source: the deepsky SDK mask, which needs a Dressroom-side producer and IPC; out of scope until the native Region is measured. No mask, or a stale sceneId, means native fallback.
2. **Expansion**: unchanged native paths. *Samsung adaptation* keeps stretch_ui. *Partial overlap* lets the native stretch run without the subject region, and the occlusion hides what overlaps. *Manual* keeps the editor heights. Selection is a module setting; Samsung's persisted values are not edited.
3. **Composition** (occlusion, no overlay, no wallpaper copy):
   - For each digit slot, `canvas.clipOutPath(subject)` around the whole `NonePaddingTextView.onDraw` transaction (the begin/end hooks already wrap every pass). Shadow pass, body (fill, glass refraction and bevel), outline and the stroked path are all clipped together.
   - The Samsung blur host (`SemBlurInfo` path from `tx0`/`cq0`) gets the same subject subtracted from its glyph-path union, so no blur residue remains on the subject.
   - The subject path is mapped with the same placement the GlyphGlass backdrop uses (`surfaceOrigin`, display ← window ← glyph-local, crop/fit from the native engine). It follows burn-in SelfMove and keyguard zoom by being re-applied per draw.
   - Legibility guard: if more than a set fraction of a digit would be hidden, or notifications or other lock-screen components overlap, fall back to the native avoidance.

## Next steps (after glass is confirmed on device)

1. Log the native Region once per sceneId (bounds, rect count, display size) to measure granularity. Bounded, no pixels.
2. Implement the `DepthMask` cache keyed by sceneId and display size, plus the clipOut composition with host tests on synthetic regions: the clip affects fill, glass, shadow and outline together, and fallback is native.
3. Wire the blur-host subtraction and the three behaviour modes on the Clock page.
