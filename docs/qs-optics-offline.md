# Control Center and optics — offline baseline after #239

Reproduce with python tools/qs_archive_audit.py on the three PR239_FOCUSED
archives and the WP2D archive. Run tools/notification_shade.sql separately
on each arm's flash.pftrace with trace_processor_shell v59.1 (-q FILE TRACE).
Keep device captures private. No runtime changes in this branch.

## Grid and rim

The 11 December focused runs at 13:51:35, 14:20:24 and 15:19:38 (archive
suffixes) all report Optics 29. Their GRID snapshots contain 27, 18 and 15
radius-6 entries. Across the respective logs there are 16, 22 and 44 invalid
radius events and 44, 53 and 112 rim-owner events. Events count reports,
not distinct visible failures. The last log includes a container with raw
radius -4, effective -1 and a 4 px border. QuickSettingsEdgeLight suppresses
the rim for up to two transient invalid frames under the coherent popup
policy, then relinquishes it. Correlate by token and frame before changing
ownership. A steady-state snapshot cannot prove what was drawn at dismissal.

The two WP2D after-dumps contain 136 + 137 source records, zero lines
matching xfd_is_mix_name's [mM]ixFa substring. The archive summaries also
report zero extra-image log lines. This is a coverage gap, not evidence the
two-image path never ran. The historical 6 px transition cannot be diagnosed
by counting sampler declarations alone (second samplers also read noise or
colour lookup tables). On the #239 baseline the qsxfade property defaults to 0.
The fixed-k emulation disables the lens for profile 3. Do not enable it as a fix.

For optical continuity, compare the same bounds across the transition with
linked program generation, draw-time uniform, blending, viewport and sampler
dimensions at level zero. A level-zero textureLod read can already be
downsampled. Map screen-space deltas through the UV matrix and texture size
before estimating effective resolution. These archives do not supply that
binding history. A bias value alone does not identify the downsampling factor.

## Historical FrameTimeline

| Arm | TX slices / distinct tokens | Late / classified | App miss | SF GPU miss | Lifetime p50 / p95 ms |
| --- | --- | --- | --- | --- | --- |
| T | 2730 / 2730 | 739 / 2707 | 730 | 230 | 18.46 / 34.78 |
| P | 1169 / 1169 | 1121 / 1159 | 1121 | 300 | 41.59 / 98.53 |

Both runs have layer isolation armed. The two debug arms have different
windows, populations and instrumentation. No causal A/B inference or current
release benchmark follows. Late counts exclude unspecified presentations
from the denominator. Flags overlap. Buffer Stuffing alone accounts for
1171 on-time T slices, so counting every nonempty jank_type as late is wrong.
Compare equivalent gesture windows, refresh rate and trace overhead on a
current build before attributing misses to a hook or GPU cost.

## Independent follow-ups

* Heads-up: the 709 x 1536 reference pair 163044 → 163040 is not aligned in
  time (mean absolute RGB difference 20.97/255 over rows 280–1249 outside
  the popup). In 40 x 25 patches at y=160 the median per-pixel channel range
  moves 29 → 0 at x=45, 31 → 9 at x=560 and 20 → 24 at x=385. This localizes
  the apparent washout. It does not isolate the shader. Compare the same
  frozen backdrop with and without the popup before changing illumination.
* Panel: separate event-to-capture latency, evidence confirmation and
  foreground application. On #240 the unlocked burst interval is 100 ms,
  otherwise nextSampleMs() uses policy timing (default setting 250 ms).
  The 900 ms idle constant is not a universal unlocked polling period.
* Clock: ClockBackdrop wires capture readiness to locked + interactive.
  CaptureBackdrop.drawNative rechecks readiness after shoot only for a bound
  expectedScene. The generic fallback can accept a stable overlay twice, or
  use the final unsettled sample for a non-rotating wallpaper. Verify the
  selected route first. Test an occlusion during shoot and a stale completion
  across dismissal before changing cache invalidation. No alarm-specific
  capture in this package establishes that route D caused the reported tint.
