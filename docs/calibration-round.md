# Perceptual and aesthetic calibration: Notification Shade and heads-up

Base: `main` at `dd322fe` (PRs #230 and #233, physically approved). No later approved change exists on
`main`. Optics stays 29, compositor v0.50.1/52: **this round changes no compositor code and no GLSL**.

Order of the request: stage 1 (shade aesthetics) → physical validation → stage 2 (heads-up policy) →
physical validation → stage 3 (heads-up optics). Each stage is a separate, live, reversible property.
Stage 1 is on by default; stage 2 is off by default; stage 3 is designed here and not implemented,
because it depends on the validation of the first two.

## 1. Stage 1 — Notification Shade

### 1.1 Audit of the approved transition

What changes on a card when the open shade revises its material (`ShadePerceptualPolicy.offer` accepts,
`adoptGrid(…, "legibility", …)`, `State.setTone(…, decision)`), on the device's route (`sfrefract=1`,
`live=0`, `shaderefract=1`, native filter, `rm:1`):

| element | before the switch → after | timing | verdict |
|---|---|---|---|
| veil (region colour) | native (semalpha 0: none) ↔ light glass `shadelightglass` 0.05 × tone opacity (white 13/255), or a small black/white repair ≤ 24/255 | `VeilRamp` over `REVISION_RAMP_MS` 360 ms | already minimal; unchanged |
| text and icon polarity | native light ↔ dark | at the veil's midpoint (`flushPendingSwap`) | text stays legible: the swap happens when the veil is half-way; unchanged |
| glass light style | `setLightStyle` at the midpoint | step | on this route it changes only `outline()` and the thickness shadow, both gated by `Tuning.live`, and `SharedGlassFill` (shared backdrop only): **no visible step here**; unchanged |
| **Body brightness** (`shadebodylift` 0.15 × weight) | **weight frozen at the opening** | `BodyRamp` 360 ms, started at the midpoint | **defect, fixed (1.2)** |
| bright-edge boundary (`brightEdge`) | continuous smoothstep of the card's own mean/p90 | every draw | continuous; unchanged |
| edge diffusion | 0 on refracting cards (`rm:1` owns the rim) | — | unchanged |
| compositor rim (`srrim`), field, chromatic influence | from the sampled colour, per pixel | live | unchanged |
| panel dim (`paneldim` 0.17) | held for the opening | — | unchanged (section 10.2 of `shade-refraction.md`) |

The defect: `ShadePerceptualPolicy.start` computes Body brightness's weight once,
`BodyLift.adaptiveWeight(mean, p90)` of the opening's sample (1 up to effective luma 0.30, smoothstep to
0 at 0.75), and `accept` never recomputed it. `pushBodyLift` reads `shadePolicy.bodyWeight()` for every
unlocked card, so after a revision the card is lit for the opening's backdrop, not the one it shows:

| revision | weight kept (PR 233) | weight of an opening over the new backdrop | body light (predicted body luma, `ShadePerceptualPolicy.predictedLuma`, validated model) |
|---|---|---|---|
| opened dark (0.10) → light (0.72), light glass + dark ink | 1.00 | 0.0015 | 0.802 instead of 0.755: +0.047 of white that this round removes |
| opened light (0.72) → dark (0.10), native light ink | 0.0015 | 1.00 | 0.189 instead of 0.214: the approved dark look's +0.025 missing, restored by this round |

The first row is the "material whitens when the ink inverts" seen on the device: the light glass itself
adds 13/255 white; the frozen lift added roughly three times that. The second row is the opposite:
after switching back over a dark app the card is flatter than any dark opening.

### 1.2 Change (`shadelightadapt`, default 1, live)

- `ShadePerceptualPolicy.accept`: with `reweighOnRevision(true)` the weight becomes
  `BodyLift.adaptiveWeight(sample.mean, sample.p90)` of the accepted sample, and the baseline deficit is
  measured with that weight, exactly as `start()` would for an opening over that sample
  (`ShadeLightCalibrationTest.revisedWeightEqualsAnOpeningOnTheSameSample`). The decision logic, the
  constants and the cadence are unchanged; only what is drawn after a decision changes.
- `State.setTone`: on an in-session revision the body lift starts easing with the veil instead of at the
  midpoint, so veil, body and text finish within the same 360 ms (before: the lift started at 180 ms and
  ended at 540 ms).
- Polarity and illumination are decoupled: the weight depends on the backdrop's luminance only, never on
  the ink. The ink's role stays where it was: under light ink the lifted body is held under `shadecap`
  (`BodyLift.delta`), under dark ink it only gains contrast.
- Continuity: the weight is a smoothstep of the effective luma; the test sweeps 0–1 in 0.005 steps and
  finds no weight step above 0.02 and no added-light step above 0.004 luma; at 1.0 the added light is
  below 0.001 (no white saturation). The regimes requested (dark: full approved lift; intermediate:
  proportional; light: progressively less; extremely light: none, with the existing `brightEdge`
  boundary keeping the outline) are this one function.
- `shadelightadapt=0` restores PR 233 exactly (the weight stays the opening's, lift starts at the
  midpoint).

Not changed, with the reason:
- `REVISION_RAMP_MS` 360 ms: no defect attributable to its duration was found; the desynchronised lift
  was the only element outside it.
- `shadelightglass`, `shadebodylift`, `shadelinegain`, `shadediffuse`, `shadediffreach`, `paneldim`,
  `panelblurcap`, `shaderefractradius`, `sf.srfilter`, `sf.srlong`, `sf.srrim`: the approved reference.
- The light-style step: invisible on the device's route (table above).
- The policy's timing, dead band and relevance (approved).

## 2. Stage 2 — heads-up perceptual policy (`hupolicy`, default 0, live)

### 2.1 Audit

- A heads-up measures the backdrop under itself every 50 ms while it enters or after a touch, every
  250 ms otherwise (`popupTone`). The first sample decides its look; later ones go through `ToneGate`
  (`popuplock=1`): a reading of the other class (`stylelo`/`stylehi` hysteresis) is confirmed by a second
  one 100 ms later (dwell 220 ms), and a **strong** reading (|luma − 0.55| ≥ 0.2) applies **at once, from
  one sample**.
- Sources of the excess sensitivity:
  1. one bright frame of a feed (an image scrolling under a dark-backdrop heads-up) is "strong" and
     swaps the ink (`HeadsUpPerceptualPolicyTest.aSingleBrightFrameNeverSwapsTheInk` shows the gate
     flipping on that sample);
  2. the decision is a class (light/dark), not a legibility deficit: a mid-tone drift across a threshold
     swaps although the ink in use is still legible;
  3. geometry and contrast are mixed: a sample taken while the heads-up slides or is dragged is a
     different region and can confirm or start a change.
- On the device's route (`sfrefract=1`, `live=0`) the heads-up's veil is **not drawn** into the body
  (`BackgroundBlurBridge`: the lens route draws `popupVeil` only with `live`); it only drives the text
  and edge transition. This is why `lightglass` 0.75 → 0.05 changed nothing visible: the light glass
  of the heads-up does not exist on that route. A legibility model must not count that veil.

### 2.2 Design

- `ShadePerceptualPolicy` gains a `Timing` (the shade's is `SHADE`, the PR 233 constants, unchanged and
  tested) and a `Model.veilDrawn` flag. The decision rules are shared; each surface keeps its own
  controller (the shade's in `updateShadeGrid`, the heads-up's in `popupPolicySample`).
- `HeadsUpPerceptualPolicy` (pure): one per heads-up row, reset on each arrival.
  - **Acquisition** (unchanged): the first sample and samples taken while the heads-up enters decide
    through the existing first decision and gate. The policy records the look and the sample it was
    chosen with.
  - **Revision**: from the first sample taken while the heads-up is still and opaque, the policy starts
    from the acquisition's sample (so a look acquired mid-slide that is wrong for the settled backdrop is
    still repaired, `aLookAcquiredMidSlideIsRepairedOnceSettled`) and decides on the predicted deficit of
    the ink in use.
  - **Geometry**: a sample taken while the heads-up moves (alpha < 0.99 or > 8 px since the previous
    sample) decides nothing and drops a pending change.
- Timing (`HeadsUpPerceptualPolicy.TIMING`), chosen for a surface that lives a few seconds:

  | | shade | heads-up |
  |---|---|---|
  | persistent worsening (severity ≤ 0.05) | 900 ms | 450 ms |
  | extreme (≥ 0.12) | 300 ms | 150 ms (three samples at 50 ms: one transient frame never confirms) |
  | removal of an unneeded correction | 1800 ms | 900 ms |
  | sampling while pending / idle | 100 / 900 ms | 50 / 250 ms (the existing cadences) |

- On the device's route (`veilDrawn=false`) a repair by veil is predicted to change nothing, so the
  policy degrades to ink changes with hysteresis: light ink is replaced once the backdrop passes
  `shadecap` + 0.03 (0.58) for the confirmation, dark ink once it falls under `shadelift` − 0.03 (0.42).
  On the Live route the veil repairs small deficits and is removed when no longer needed.
- Trace (`debug.oulg.trace=1`): `HU_POLICY_SAMPLE … settled=… decision=… reason=… confirm=…` per
  sample, never per frame; acquisition gate lines carry `phase=acquisition`.

Known limit: the prediction ignores the compositor's heads-up material (`sf.hclift` 0.30 lifts the body;
`hcneutral` desaturates highlights). The previous classifier ignored it too. Stage 3 is where that
belongs.

### 2.3 Transitions heads-up → shade → app (audit, no change)

- A heads-up pulled into the shade: the row's surface becomes `shade` and `setNative()` resets it at
  once; the shade's own opening decision then applies. The heads-up policy is reset with the next
  arrival, so no heads-up decision leaks into the shade.
- The refraction route excludes a card while a heads-up shows (`surface`) and during scaling (`scaled`,
  `pending`); the collapse `panel → surface → lens` route change (section 10.3 of
  `shade-refraction.md`) is unchanged.
- Opening an app from the shade: unchanged; the PR 233 grid fix holds (no diagnostic block without
  `sf.srdiag=1`).

## 3. Stage 3 — heads-up optical material (design only)

Facts from the code: `sf.hclift` is `rgb = 1 − (1 − rgb)^(1 + hclift)` on every heads-up body pixel
after the material (`OULG_FS_LIFT_FMT` in `oulg_material_hu`), independent of the ink; its largest
absolute effect is on mid tones. `hcneutral` pulls light, unsaturated pixels toward grey.

Proposal for the next round, once stages 1 and 2 are approved:
- an adaptive heads-up lift: `k_eff = hclift × (1 − smoothstep(a, b, Y))`, with `Y` the body's wide
  local mean that the adaptive body kernel already computes (`oulg_hu_adapt`), not the pixel itself
  (a per-pixel `Y` can invert local contrast); dark backdrops keep `hclift` exactly (`Y < a`);
- the light-ink bound the shade uses (`BodyLift.delta`: never above `shadecap`), as a compositor clamp,
  so the lift cannot erode light-ink contrast;
- emitted only when a new `debug.oulg.sf.hcliftadapt` is set: unset, the generated GLSL must stay byte
  identical to optics 29 (`inactive_identity_check.sh`), no extra texture read, compile-time
  (userspace restart).
It is not implemented here: it is a compositor change that needs its own identity, glslang and physical
checks, and the request orders it after the validation of stages 1 and 2.

## 4. Checks run on host

- Unit tests: `ShadeLightCalibrationTest` (revision weights both ways, identity with an opening,
  continuity of the light, PR 233 clock), `HeadsUpPerceptualPolicyTest` (stable backdrops, oscillations
  at every threshold, one bright frame vs `ToneGate`, flashes shorter than the confirmation, extreme and
  moderate latencies, the way back, legible drift, motion, mid-slide acquisition, ink-only repair and
  hysteresis on the compositor route, relaxation on the Live route), the existing
  `ShadeAdaptationReplayTest`, `ShadePerceptualPolicyTest`, `ShadeRevisionTransitionTest`, the
  registry/matrix contracts (`CONTROL_MATRIX` regenerated); full `testDebugUnitTest`; `lintDebug`.
- Generators (`tools/generate-*.py`), `test-distribution.py`, `live_check.sh`.
- `sfhook/tools/check.sh` is unaffected: no compositor file changed (the CI runs it).
- Not measurable on host: the look, the perceived stability, cost (no new per-frame work: the heads-up
  sample adds a 256-bin histogram and channel sums to the existing every-third-pixel pass).

## 5. Physical validation (short, manual)

Install the PR's signed APK. No compositor update, **no userspace restart** for anything in this round:
both properties are module properties, read live.

Stage 1 (default on). Compare on the same content, shade open, backdrop changed by hand dark → light →
dark:

    su -c 'setprop debug.oulg.shadelightadapt 0'   # PR 233 reference
    su -c 'setprop debug.oulg.shadelightadapt 1'   # this round (same as empty)

Expected with 1: after a dark → light switch the light glass is not whiter than a shade opened directly
over the light app; after light → dark the cards match a shade opened over the dark app. With
`debug.oulg.trace=1`, `BODY_LIFT … weight=` follows the revision's luma (≈1 over dark, ≈0 over light),
`phase=later-ease rampMs=360` at the veil's start.

Stage 2 (only after stage 1 is approved):

    su -c 'setprop debug.oulg.hupolicy 1'   # policy
    su -c 'setprop debug.oulg.hupolicy 0'   # previous gate (same as empty)

Test: heads-ups over a dark feed scrolled past bright images (no swap expected), over a mid-tone app
(no swap), an app switched dark ↔ white while a heads-up shows (swap within about 0.2–0.5 s), a
heads-up dragged (no change while moving).

Optional read-only collector, three stages (shade, heads-up, transitions), each started and ended with
Enter; it sets nothing:

    bash /storage/emulated/0/Download/collect-calibration.sh

| property | default | effect | restart |
|---|---|---|---|
| `debug.oulg.shadelightadapt` | 1 | stage 1: body light follows the revised backdrop | no (live) |
| `debug.oulg.hupolicy` | 0 | stage 2: heads-up perceptual policy (needs `popuplock=1`) | no (live) |
| everything else | unchanged | approved PR 233 values | — |

No merge or release without physical approval.
