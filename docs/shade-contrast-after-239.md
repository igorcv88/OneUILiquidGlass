# Shade contrast after #239 — one plan per opening, native first

Scope: contrast of the unlocked Shade's notifications on the ink-only route (`debug.oulg.shadeinkonly`).
The optical material approved in #239 (refraction, saturation, chroma, thin rim, transparency, Body
brightness, panel) is unchanged. QS, heads-up, lockscreen, Now Bar, global capture and shaders are not
touched. Evidence: the R2 collection (generations 76-86, APK `0.1.134-pr239+g79612bf123`, SF v0.55.0
optics 30, `tm:2`). Raw logs and screenshots stay private and are not in the repository.

## Cause → change → test → physical state

| R2 evidence | Cause in code (#239 merge) | Change | Tests | Physical |
|---|---|---|---|---|
| HOME 76-80: black from start to end; projected `neither:darkBetter` (light sev 3, dark sev 2) | `ShadeInkPolicy.decide` ranked by severe count first; native was only the last tie-break | Native ink kept unless it is severely deficient on ≥ 50 % of the known cards AND the alternative leaves < half of that AND raises the typical (median) contrast ×1.5 (`departs`); 4.5:1 is reported, never a trigger | `homeColourfulMidWallpaperKeepsNativeWhiteWithoutCorrection`, `homeRepeatedOpeningsAreWhiteFromTheStartAndStable`, `departureNeedsAllThreeConditions` | pending (stage HOME) |
| SOUND 81: dark → light (+1050 ms) with gains darkening/lifting; 82/83: light → dark (+1026 ms); penumbra in 162702 | `ShadeInkState.offer` accepted any opposite candidate persistent 600 ms, with no comparison of the backdrop; gains retargeted every sample; `changed` cleared cards and started again | One immutable plan per opening. Revision only when the raw backdrop lattice changed extremely (`ShadeBackdropBaseline`, ≥ 50 % of cells by ≥ 25 L* with a net direction), the applied ink departs on the new evidence, on 3 distinct captures over ≥ 500 ms; any other sample cancels. No gain while a revision is pending | `soundOpeningsNeverReviseAndNeverDarkenTheCards`, `scoreOrPopulationChangesWithoutBackdropDeltaNeverRevise`, `smallPersistentDifferenceNeverRevises`, `extremeRealChangeRevisesOnceAfterConfirmationAndBack`, `revisionNeedsDistinctConsistentCapturesSpanningTheWindow`, `noGainIsStartedWhileARevisionIsPending` | pending (SOUND, EXTREME) |
| SOUND: gain .74 on five views, a dark semi-veil in the middle of the cards | Darkening of a light-ink body (`DARKEN_MIN`) applied whenever it reduced the residual, also at the bound | Darkening not offered (`HeadsUpHooks.INK_ALLOW_DARKEN = false`): the body multiply keeps the rim and reads as a dark layer | `darkeningOnlyWhenExplicitlyAllowed`, `soundSplitHorizontallyKeepsNativeWhiteAndNoPenumbra` | pending |
| GOV 84-86: dark correct; one card lifted to 1.35 with p2.57 after it | `correction` returned the bound when the bound only reduced the residual; any `!legible` (even 4.49) was a candidate | A correction only for a measured, known card whose main text is severe (< 3:1), only if the budget brings it to ≥ 3:1, smallest such gain, outside a 3 % deadband; decided once per card per plan on two agreeing captures, never retargeted | `govSplitVerticallyTakesDarkAndCorrectsNothingTheBudgetCannotFix`, `govDarkCardWithinReachIsLiftedAloneModestlyAndNotEqualised`, `noRuleAppliesTheBoundJustBecauseItReducesTheDeficit`, `marginalDeficitsNeverEarnACorrection`, `reachableDarkCardIsDecidedOnceOnTwoAgreeingCapturesAndNeverRetargeted` | pending (GOV) |
| Acquisition population: media row scored as a notification (`media=false` transiently); 6 projected keys, only 2 equal to the measured ones | `stackRegion` classified media by `shadeArtAlpha` (transient); projected evidence was dropped as soon as one row was measured | Media by structure (`MediaArtGlass.shadeMediaRow`: registered player or its root/art id), cached per opening; evidence = measured rows ∪ projected stack rows not covered by a measured row (itself or a child: groups), one entry per surface; cards weigh equally (no area domains mixed) | `ShadeInkStateTest` populations with different keys; log `evidence=[measured= projected= coveredRows= merged=]` | pending |
| `floor230` → `floor115` after a switch; `pInfinity` cards | `ShadeInkEvidence.measure` mirrored the colour on screen (floor fed back) and multiplied the opening fade (chain alpha); empty region = +inf | Native colour from `Foreground.nativeTextColor` (what the swap saved); opacity = colour alpha × the TextView's own alpha (never the row's fade); secondary raised only to 3:1 and only for the mirrored ink; empty evidence is `unknown`, not legible; a card without primary is judged on its secondary | `ShadeInkEvidenceTest`, `missingEvidenceIsNotLegibility`, `secondaryOpacityTargetsItsOwnRoleOnlyForTheMirroredInk` | pending |
| Luma of codes ≠ luminance for saturated colours | `ToneGrid.cellMeans` (mean of BT.709 luma of codes) | Cell mean colour → relative luminance in linear light, body composed per channel (`identityBodyLuminance`) | `ToneGridLuminanceTest`, `saturatedAndMixedFixtures`, `lumaOfCodesIsNotLuminance` | n/a |
| Reacquisition inside the same generation | `adoptGrid` acquired on every call (tuning tick, config, palette) | One plan per generation; re-plan only when `inkConfigKey` (ink-only, exceptional flag, `tm:2`, native polarity) changes, logged `cause=config:` | `generationCloseReopenAndRecycledRowsLeakNothing` | pending |
| Player | `mediaInk` returned the stack scene while the art alpha read 1 | On the ink route a structural media row with opaque/unknown art keeps its native foreground; translucent art keeps `SurfaceInk.media` | — (hook) | pending (SOUND) |
| Text commit | `setTone` could hold the text for a veil ramp's midpoint (`pendingSwap`) | Identity route: foreground committed at once, stale `pendingSwap`/light style dropped | — (hook) | pending |

`debug.oulg.shadeinkprefer` is read only by `ShadePerceptualPolicy` (the legacy route); it has no effect on the ink route.

## Thresholds and their units

* `SEVERE` 3:1 (WCAG large text / non-text floor), `TARGET` 4.5:1 (reported only), `COVERAGE` 0.90 of a region's area.
* Departure: severe share ≥ 0.5 (majority), alternative share × 2 < kept share, typical ×1.5 (+0.4 ln).
* Backdrop change: CIE L*, cell changed at |ΔL*| ≥ 25 (L*50 → L*75 moves white from 4.5:1 to 2.0:1 and #1d1d1d from 3.8:1 to 8.6:1), ≥ 50 % of ≥ 8 comparable cells, |mean signed ΔL*| ≥ 12.5 (a scroll of a mixed page has no net direction).
* Revision confirmation: 3 distinct captures, ≥ 500 ms of capture time.
* Correction: lift ≤ ×1.35 linear, eligible < 3:1, accepted only if it reaches 3:1, deadband |ln g| < 0.03, agreement between two captures |ln| ≤ 0.10, conservative of the two.

## Known limits (not hidden)

* The model reads the backdrop at cell resolution (~120 px) from the shared capture; it is not a per-glyph luminance and does not prove what SurfaceFlinger drew (no native probe in the default build).
* A mixed extreme (black and white cards at once) has no single polarity that reads everywhere; the native one is kept and the residual is logged, never a per-card polarity.
* Corrections are reachable only for dark ink on cards between ~2.2:1 and 3:1; a darker card keeps its deficit.
* Whether the R2 penumbra frame (162702) came from generation 81's darkening cannot be attributed to a frame; darkening is simply no longer produced.

## Physical validation

`tools/collect-shade-contrast-final.sh` (Termux, root): stages HOME, SOUND, GOV (three openings each, ~3 s,
SOUND expands a group, GOV scrolls) and an optional EXTREME stage (local page alternating black/white
under the open shade). R2 method: markers in the log buffer, one `logcat -d` per stage, both markers and
the dump's exit code checked, OULG tags only, Java trace restored on exit, no `logcat -c`, no restart, no
optical property touched. A per-generation summary (decisions, revisions, pending samples, corrections)
is written to `summary.txt`.
