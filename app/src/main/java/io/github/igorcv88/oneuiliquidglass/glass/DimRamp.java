package io.github.igorcv88.oneuiliquidglass.glass;

/**
 * PR 235 R5: the panel dim's onset (debug.oulg.paneldimramp). Device R5 gen 20: the opening's
 * acquisition decided the light palette 61 ms after the shade opened, and the panel's applied colour
 * went from 0 to 0x2b000000 (paneldim 0.17) in one blur update, a global step over a light app. The
 * dim now rises over rampMs from the decision, a smoothstep in time (zero slope at both ends, so no
 * visible start or stop), re-applied every frame until it is whole. The decision itself is not
 * delayed: the foreground and the cards' material take it at once; only the panel colour eases in.
 *
 * <p>The refracting cards continue the panel's dim through a discrete level of profile 2's strength
 * channel (gain 1 - srdim, compiled): they switch at the ramp's midpoint, when the panel's dim is
 * half way, so neither surface leads the other by more than half the ramp.
 */
public final class DimRamp {
    private DimRamp() {}

    /** Default onset in ms; 0 restores the R4 step. */
    public static final int DEFAULT_MS = 240;
    public static final int MAX_MS = 600;

    /** The share of the dim applied {@code now} for a ramp that started at {@code start}. */
    public static float level(long now, long start, int rampMs) {
        if (rampMs <= 0) return 1f;
        if (now <= start) return 0f;
        float t = Math.min(1f, (now - start) / (float) rampMs);
        return t * t * (3f - 2f * t);
    }

    /** The panel dim's alpha (0-255) at a level: rounded, never above the target, 0 only at level 0. */
    public static int alpha(float dim, float level) {
        if (dim <= 0f || level <= 0f) return 0;
        int full = Math.round(255f * dim);
        return Math.max(1, Math.min(full, Math.round(full * level)));
    }

    /** Whether the refracting cards take their dim level (profile 2's strength channel) at this level. */
    public static boolean cardsDimmed(float level) { return level >= 0.5f; }
}
