# DZIF clock retest — third round

Second-round evidence (`4b7f125`): 20 fill/glass requests, 20 `reason=nativeShader`, zero admissions. The decompiled `ClockNonePaddingTextView.onDraw` explains it: with the Samsung palette shader (`cj1.r0`, a `LinearGradient` on a white Paint) it draws a shadow pass with the shader removed, then the body pass with the shader restored. The adapter rejected any draw whose widget carried a shader, so every palette clock was excluded. It now captures the shader at the widget entry, leaves the shadow pass native and replaces the Paint only for the body primitive whose Paint still carries that exact shader. Without a palette shader, a TextView shadow is drawn natively first and the body copy drops it, so the material never tints the shadow. Glass uses the same route.

The preset previously selected the file the clock already used (see [font axes](font-axis-report.md#effective-font-third-round)).

Use the new signed PR artifact and the existing SystemUI scope. Start with all four clock flags off; keep the contour diagnostic off. Collection commands are in the handoff `VALIDATION.md`.

| Step | Action | Expected evidence |
| --- | --- | --- |
| T01_FILL | Fill on only. Horizontal normal, stretch and vertical. Turn it off. | Cyan/blue digits, native geometry and shadow, original colours after off. Same `tx`: `CLOCK_MODE_REQUESTED pass=body` (palette) or `pass=single`, `CLOCK_DRAW_ADMITTED`, `CLOCK_PREPARE_HOOK_REACHED`, `CLOCK_SHADER_APPLIED`, `CLOCK_DRAW_COMMIT`. |
| T02_GLASS | Glass on only, detailed static lock wallpaper, Samsung clock blur off. Normal, stretch, vertical; lock/unlock. | Same chain with `mode=2`. Transient `distancePending` or `wallpaper` before the first commit is expected. With Samsung clock blur on, `reason=nativeBlur` and native output (no second material). |
| T03_ADAPTIVE | Adaptive on only. In the Samsung editor pick a stretch font of the OneUISans family (wide digits, flat stroke ends) — not the condensed round-ended One Stretch, which is a no-op. Recreate the clock if needed. Check the change and min/max expansion, then add glass, then turn both off. | `CLOCK_FONT_DATA_INTERCEPTED type=800/801/802` (or 0), `CLOCK_PRESET_SELECTED type=804` (805 vertical), `CLOCK_PRESET_RENDER_APPLIED effective=true bytes=9240 crc=7f2f8c87 ... applied=wght:...,HEGT:...`. A starting One Stretch font logs `CLOCK_PRESET_NOOP reason=sameFamily`. Off: `CLOCK_PRESET_RESTORED ... roundedSlots=0`. |

Rejections keep their reason on the same draw ID: `foreignShader`, `untrackedWidget`, `nativeBlur`, `wallpaper`, `distancePending`, `recordingPrimitiveNotReached`, and `CLOCK_PRESET_RENDER_MISMATCH reason=fontIdentity|fallback|hegtAxis|renderFontType`. `ownerOrVisibility` stays a legitimate rejection during AOD, transitions and unlocked states.

Known limits: the native shadow pass also paints a solid body under the material, as the OEM does under its gradient; antialiased edges therefore keep a faint rim of the native text colour. Host tests use Robolectric's hwui/Skia, not the device GPU. Animated clocks, the editor, AOD glass and P3/HDR stay native and out of scope. The PR stays in draft.
