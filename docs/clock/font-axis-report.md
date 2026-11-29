# DZIF clock font axes

| AOD asset | fvar axes |
| --- | --- |
| `OneUISansClockHRd.ttf` | wght 100–900, HEGT 0–1000 |
| `9_One_Stretch_Clock_H.ttf` | wght 1–1000, HEGT 1–1000 |
| Default/Mono NumVF | wght 100–900, RNDN 0–100 |
| Compact rounded and Modex/Stamp/Trimex variable variants | wght 100–900 |
| Non-height OneStretch | wght 1–1000 |

At weight 650, fontTools variable-font instantiation produced these outline heights (font units).

| Glyph and font | HEGT min | mid | max | advance at each point |
| --- | ---: | ---: | ---: | ---: |
| Rounded `0` | 747 | 1827 | 2907 | 552 |
| Rounded `:` | 497 | 935 | 1366 | 239 |
| OneStretch `0` | 800 | 1893 | 2987 | 433 |
| OneStretch `:` | 589 | 1441 | 2294 | 249 |

Digits 6, 8 and 9 also retained the same advance across the three samples in each family. Neither height font contains an avar or HVAR table. The colon varies differently from the zero. This rules out a uniform affine height multiplier as a substitute for the OEM axes.

AOD classes.dex qn1.D constructs per-slot variation settings. AOD classes3.dex vo1.E maps native view-height ratios as roughly round(max(0, ratio−1) × baseMinHeight / baseDelta + axisMin). vo1.L clamps the axis value at the native minimum and 1000 for measurement and scales using the source font configuration. The rounded preset returns the native 801/802 equivalents of compatible HEGT presets, retains the native ratios and uses a fixed weight of 650. An imported font or a style that fails the native stretch capability stays native. No Apple/Samsung font files are distributed.
