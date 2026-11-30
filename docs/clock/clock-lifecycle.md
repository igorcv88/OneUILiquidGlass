# Clock lifecycle and draw ownership

Base `6118efe7f6b142ece6d58eb2d3b2434ca9258032`. The SHA-256 of the full APK ZIP matched the draft-release metadata. All 17 supplied reduced DEX files matched their full APK entries byte for byte. The wallpaper service supplied in the archive is SpriteWallpaper. APK resources and manifests were decoded with JADX 1.5.7. The target app versions are SystemUI 17/37, AOD 8.9.67.3/896703000 and Dressroom 3.0.10.38/301038000.

## Plugin and provider

The SystemUI manifest puts the wallpaper service in the main process. The AOD manifest exposes the FaceWidget plugin entry, and SystemUI's PluginInstance plugin factory creates a dedicated PathClassLoader and wraps the plugin when protection applies. PluginFaceWidgetManager.onPluginConnected receives the plugin and its context before queuing initialization. The hook unwraps PluginWrapper if present, matches the expected implementation and requires the context loader to match the object loader and AOD version. Hook descriptors include return types. The covariant getClockView bridge is intentionally excluded.

KeyguardClockProvider.getClockView(int) requests color and native placement through the typed path. Its two-argument sibling is shared with measureClockSize and prepares the font data for both. The measurement instance is cached and measured offscreen. The glass adapter checks actual visible lockscreen view ancestry, category, display state and paint rather than inferring roles from provider callbacks.

## Foreground

ClockNonePaddingTextView can make two passes when the native paint has a shader. Its base NonePaddingTextView sets current text color, chooses locale-specific typeface when necessary, applies rotation and baseline translation, calls its empty virtual draw preparation method, and then draws using the real Paint. It also updates path readiness. The preparation hook lends a shader to that exact paint and restores it after the base method, including exception unwinding. The native draw retains glyph coverage, shaping, alpha, shadow, transform and accessibility. Unsupported paint modes use native drawing. No offscreen clock copy or screen capture is involved.

ClockNonePaddingTextView.getPathForBlur clones the native stroked path or builds a fill outline after the first successful draw. Its companion ClockTextView prepares its path from the native TextView layout. Both are used for diagnostics. The optical distance texture uses the active fill Paint and rasterizes a padded copy on a bounded worker. The cache key includes the current text and Paint geometry as internal values. Logs never output text. Detach releases the per-view cache.

AOD classes3.dex AbsClockView passes supported digit/other views to its blur manager (tag ClockBlurManager, actual helper cq0). The combined strategy in AOD classes2.dex tx0 gathers current paths, uses root-relative or screen-space alignment by role, includes weather art when supported, and passes the union to Samsung SemBlurInfo via the path setter bridge. It uses separate hosts for ordinary lock, inline Lock Editor and standalone editor preview. The preview does not mutate this path, host, alpha, blur settings or Samsung settings.

## Wallpaper and optics

The static image engine's native crop-hint selection, fit and rounded center translation are used with its bitmap and color filter. The prototype requires the full-size primary portrait lock surface, a regular still-image supplier and a stable surface/scale. It allocates a bounded in-memory texture only when the native source/crop/color changes. Lost or ineligible sources restore native glyph rendering. The existing WallpaperBackdrop assumes a center crop and other OULG shaders use rectangular distance and compositor ownership, so they remain independent of this path. No SurfaceFlinger tag or shader generator changed.

The glyph distance transform is a bounded 8-neighbor approximation. The native glyph supplies coverage. The contour gradient includes counter edges and drives local, bounded refraction. The same normalized nine-tap kernel applies at the bevel and in the body. The material is a fixed SDR preview. Host fixtures check a ring with a counter, a three-pixel stem and a diagonal using the quantized distance texture and quarter-pixel finite differences. At 0.55 local pixels of maximum displacement, the tested determinant stays above 0.10. A Nyquist-stripe fixture checks that a displaced bevel and a flat interior use the same kernel. These fixtures do not give a global bound or establish device GPU parity. P3/HDR, clipping under animation and the precise screen transform remain physical validation items.

## Editor

Dressroom's ClockData/ClockFontData, ClockStretchData and LockProfileData are distinct model roles behind its own editor application. LockProfileData exposes font type/weight/path/roundedness, stretch enablement and serialized height ratios. The external Dressroom Advanced diagrams helped compare roles. Its source-available code was not imported. Apply/cancel transaction ownership and Samsung picker extension require confirmation before editing those models. The prototype constructs an independent ClockFontData return value for the module preset only in provider creation/measurement scope. Native persisted values stay authoritative.
