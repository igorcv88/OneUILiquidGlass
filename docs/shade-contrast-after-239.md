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

## PR240 addendum — opening evidence and mixed backdrops

Evidence: the PR240 collection (APK `0.1.134-pr240+gdd3ba9fd97`, generations 14-24) as summarised in the
addendum, and the R2 `SHADE_STACK_GEOMETRY` rows (the only per-row geometry available). No new hardware
run has been made with this change.

| Evidence | Cause in code (`dd3ba9f`) | Change | Tests | Physical |
|---|---|---|---|---|
| GOV mixed: opening `.50/.50` (kept white) vs the same population at rest `10/14` vs `4/14` (`depart:keptSevere`), backdrop delta 0 | The opening's evidence was not the resting one; see the three rows below | — | `govMixedIsDarkFromTheFirstDecisionAndNeverFlips` (same population at acquisition and at rest → dark from the plan, no flip) | pending (GOV) |
| R2 rows at rest 390/900/1140/1395/1635/1890 vs projected 386/860/1100/1355/1595/1850: every text row 40 px high | `CardBasis.restingRowTops` walked `topPadding + Σ(h + gap)` only | The native walk at rest (`CardBasis.Rest`): ambient top padding + the first-row inset (`StackScrollAlgorithm.mNotificationScrimPadding`) + `mPaddingBetweenElements`, + `mGapHeight` before a row that begins a section (SystemUI's own `beginsSection`, else the structural media boundary). All read from SystemUI, nothing calibrated; a field not found counts 0 and is logged (`rest=[pad= inset= gap= section= sections=]`). Ink route only; the legacy route keeps its band | `nativeWalkReproducesTheR2RestingRowsPerRow` (4/24/36 → the six resting tops exactly), `legacyWalkIsTheMeasuredFortyPixelError`, `sectionGapOnlyAtABoundaryAfterARowWithHeight` | pending: `SHADE_STACK_PROJECTION` gives predicted vs resting top per key, once per opening |
| `measured=13 projected=1 coveredRows=11 stackRows=12`; R2 row 4 laid out 2281 px, drawn 231 | `recordStackRows` re-walked the stack and matched rows by height; `measure` clipped to `getGlobalVisibleRect` (layout, not `mActualHeight`) and a parent's walk also read its children's text, which their own rows read again | One walk keeps identity, order and drawn height. One vote per notification row that shows theme text: a stack row or a row nested in a group; each text belongs to its nearest row only (`ShadeInkEvidence.units`). Clipped to what each row and its enclosing rows draw (`mActualHeight`, and once still the top/bottom clips) and to the visible stack; rows outside it do not vote (`offscreen`, not `unknown`) | `parentAndChildRowsEachCountTheirOwnTextOnce`, `offscreenRowsDoNotVoteAndPartlyVisibleOnesAreClipped`, `offscreenRowsAreNotVisibleAndPartialOnesAreClipped`, `foreignColourTextIsNotAVote` | pending |
| Acquisition used a generic 18-85 % × 18-82 % band per row | Rows are invisible and translated before their first draw, so `measure` found nothing | The text's real layout (offsets inside the row, valid before the first draw, independent of the opening's fade and translation) placed at the row's resting top (role `l`); once the stack is still (same rows at the same places on two walks ≥ 60 ms apart) at its place on screen (role `m`, the only one a correction may use). The generic band only for a row with no theme-tone text (role `p`) | `restingProjectionReadsTheLayoutOfAnInvisibleFadingRow` | pending |
| Tied votes: a card at 1:1 counted like one at 2.9:1 | `departs` compares severe shares only | `departsOnTie`: on an exact tie of severe shares (≥ 0.5), the ink whose failures are at least twice as shallow (mean ln(3/main), `def=` in the logs) wins; otherwise native. Non-tied cases unchanged | `aTieDoesNotTreatOneToOneLikeTwoPointNine`, `aTieOfEquallyDeepFailuresKeepsTheNativeInk`, `addendumAggregatesKeepTheApprovedControlsAndLeaveWhiteOnStableGov` | pending |
| GOV: residual deficits, zero exceptions, no reason logged | — | Per card: role/parent/rows, contrast under both inks (`L`/`D`), gain, target and the reason (`noSample`, `notMeasured`, `legible`, `noDarken`, `unreachable`, `imperceptible`, `waitingSecond`, `disagree`, `transport`, `revisionPending`, `unreliable`, `committed:*`). `describe()` prints `candidate=` (what the sample would pick), distinct from `applied=` | `correctionReasonsNameWhyACardIsLeftAlone`, `correctionReasonsReportTransportAndPendingRevisions` | pending |

Not changed: the depart thresholds, the correction budget (×1.35), the eligibility (< 3:1) and acceptance
(≥ 3:1), the darkening switch (off), the revision gate, material, capture and cadence.

### Black ink over a dark area (GOV): what a correction can and cannot do

For opaque near-black ink (#1d1d1d, Y ≈ 0.012) the contrast is `(Y + 0.05) / 0.062`. A multiplicative lift
`g` on the body moves `Y` to `gY`. From 2.34:1 (Y ≈ 0.095) the ×1.35 budget reaches ≈ 2.9:1 (2.81 for pure black); from 1.5:1
(Y ≈ 0.043) ≈ 1.7:1 (`multiplicativeLiftCannotRescueDeepBlackInkDeficits`). Reaching 3:1 from 1.5:1 needs
Y ≥ 0.136, ×3.2 in linear light: a shadow-selective tone curve strong enough to do that lifts the whole
dark area by ~1.7 stops, which is a grey veil over the image under the card (the thing #239 removed),
not a subtle correction. A smooth shadow-lift curve therefore buys nothing over the bounded gain for
the deep cases and costs the material; no curve, shader or ABI was added. Those cards are logged as
`unreachable` and remain the residual. The only intervention that would make them read is a local,
stable foreground choice for that card, which is a design alternative to validate with the owner before
any implementation, not a default.

## PR240 addendum 2 — polarity between successive openings

Report: the same paused video scene opened twice with the build before this change gave white ink
on one opening and black on the next (white is the reference). No log of those openings was
collected, so the generations that made each choice cannot be named. This section describes what in
the code can produce such a flip and what now prevents it.

| Source of the flip | Change | Tests |
|---|---|---|
| Acquisition noise (geometry 40 px off, duplicate/hidden votes) | Removed by addendum 1 (above); it reduces the variance between openings but does not, alone, move a decision away from its threshold | as above |
| Threshold sensitivity: over a mid-tone scene where white sits at ~2.9-3.1:1 card to card, the count rule's "severe share ≥ 0.5" is decided by one card crossing 3:1. In the fixture `midScene` (7 ± 1 cards, ±2.5 L* noise per card) the rule alone departed to black on 81/200 openings at white ≈ 3.0:1 and 157/200 at ≈ 2.9:1 | A departure from the kept ink must be **robust**: it must still hold with every backdrop moved ±4 L* (luminance), and, with ≥ 5 known cards, without any single card (composition/geometry: a row more or less, a row the walk did or did not reach; there the strict halving may be met with equality). Otherwise the kept ink stays, `plan=kept:notRobust(lighter|darker|without:<key>)` | `midSceneNearTheThresholdDoesNotFlipUnderSmallPerturbations`, `robustnessKeepsRealDeparturesAndTheApprovedReferences` (HOME, SOUND white; GOV mixed dark, also under perturbed variants), `aFragileDepartureNamesTheVariantItDoesNotSurvive`, `perturbationMovesLightnessByTheGivenLstar` |
| No relation between openings: each opening decided from the native ink, so a scene on the boundary could go either way each time | **Hysteresis only over a proven-equivalent scene** (`ShadeInkMemory`): the ink kept at the next decision is the one the previous opening's *resting* evidence endorsed (stack still, real text places, robust rule with the held margin ±8 L*), never its plan. Used only when native polarity and ink configuration are equal, age ≤ 10 min, the backdrop lattice over the same screen rectangle is equivalent (mean \|ΔL*\| ≤ 6 and ≤ 25 % of cells moved ≥ 12 L*) and the population is the same within max(1, ⌈20 %⌉) rows. It is only the starting ink of the decision: robust evidence still departs from it (a wrong memory is not perpetuated), and a resting capture that is itself fragile endorses nothing. No app identity is read | `successiveOpeningsOverAnEquivalentSceneNeverFlip`, `aHeldInkIsLeftOnRobustEvidenceSoAMistakeIsNotPerpetuated`, `restingEvidenceEndorsesTheCorrectInkWithoutRevisingTheOpening`, `aFragileRestingCaptureIsNotEndorsedAsAChange`, `ShadeInkMemoryTest` |

Within an opening: the endorsement is recorded, never applied; the revision gate (extreme backdrop
change, three captures, 500 ms), its thresholds and the correction path are the same. The only
difference is that the decision a revision confirms is also the robust one, which an extreme change
(≥ 25 L* on most cells) satisfies by construction (`extremeRealChangeRevisesOnceAfterConfirmationAndBack` and the other revision tests unchanged
and passing).

Offline probe (fixture `midScene`, 200 independent openings per row; sequences of 40 openings with the
memory, three seeds):

| White typical | Count rule alone: black | Robust rule: black | 40 openings with memory |
|---|---|---|---|
| 3.23:1 | 0 | 0 | white, 0 changes |
| 3.03:1 | 81 | 0 | white, 0 changes |
| 2.93:1 | 157 | 0 | white, 0 changes |
| 2.84:1 | 195 | 0 | white, 0 changes |
| 2.67:1 | 200 | 71 | the first opening decides (2 seeds white, 1 black), 0 changes after |
| 2.51:1 | 200 | 188 | black, 0 changes |
| 2.36:1 | 200 | 200 | black, 0 changes |

Limit: between ~2.6 and ~2.75:1 (white typical) a single opening is still a real boundary; the first
opening over the scene decides and the memory holds it while the scene is equivalent. Black there is
not wrong by the rules (most cards are below 3:1 with white), only not the reference.

## Thresholds and their units

* `SEVERE` 3:1 (WCAG large text / non-text floor), `TARGET` 4.5:1 (reported only), `COVERAGE` 0.90 of a region's area.
* Departure: severe share ≥ 0.5 (majority), alternative share × 2 < kept share, typical ×1.5 (+0.4 ln); robust to ±4 L* on every backdrop and to leaving out any one of ≥ 5 known cards (±8 L* for a remembered ink and to endorse a change).
* Memory equivalence: mean |ΔL*| ≤ 6, ≤ 25 % of cells moved ≥ 12 L*, population within max(1, ⌈20 %⌉), age ≤ 10 min.
* Backdrop change: CIE L*, cell changed at |ΔL*| ≥ 25 (L*50 → L*75 moves white from 4.5:1 to 2.0:1 and #1d1d1d from 3.8:1 to 8.6:1), ≥ 50 % of ≥ 8 comparable cells, |mean signed ΔL*| ≥ 12.5 (a scroll of a mixed page has no net direction).
* Revision confirmation: 3 distinct captures, ≥ 500 ms of capture time.
* Correction: lift ≤ ×1.35 linear, eligible < 3:1, accepted only if it reaches 3:1, deadband |ln g| < 0.03, agreement between two captures |ln| ≤ 0.10, conservative of the two.

## Known limits (not hidden)

* The model reads the backdrop at cell resolution (~120 px) from the shared capture; it is not a per-glyph luminance and does not prove what SurfaceFlinger drew (no native probe in the default build).
* A mixed extreme (black and white cards at once) has no single polarity that reads everywhere; the native one is kept and the residual is logged, never a per-card polarity.
* Corrections are reachable only for dark ink on cards between ~2.2:1 and 3:1; a darker card keeps its deficit (`unreachable`).
* The resting walk reads `mNotificationScrimPadding`, `mGapHeight` and `beginsSection` by their AOSP names; on a build where they differ the walk falls back to 0 / the media boundary and the log says so. Its accuracy is proven only per key by `SHADE_STACK_PROJECTION` on the device.
* With a scrolled stack at the opening the resting walk ignores the scroll; the evidence switches to the rows' real places once the stack is still.
* The memory lives in SystemUI's process (lost on its restart) and compares the scene at cell resolution only: two different scenes with the same coarse luminance count as equivalent, which is the intended behaviour (the ink depends on that luminance) but is not identity of content.
* Whether the R2 penumbra frame (162702) came from generation 81's darkening cannot be attributed to a frame; darkening is simply no longer produced.

## Physical validation

`tools/collect-shade-contrast-final.sh` (Termux, root): stages HOME, SOUND, GOV (three openings each, ~3 s,
SOUND expands a group, GOV scrolls), REPEAT (a paused mid-tone scene opened six times; the summary
prints the first-decision ink per opening and the number of changes) and an optional EXTREME stage (local page alternating black/white
under the open shade). Enter before each opening writes an opening marker, so each generation is
attributed to one opening of one stage; 'f' ends the stage. R2 method: markers in the log buffer, one `logcat -d` per stage, both markers and
the dump's exit code checked, OULG tags only, Java trace restored on exit, no `logcat -c`, no restart, no
optical property touched. A per-generation summary (opening marker, applied ink per decision,
plan, evidence population, projection error, memory match/endorsed/stored ink, revisions, pending
samples, corrections, correction reasons) is written to `summary.txt`.
