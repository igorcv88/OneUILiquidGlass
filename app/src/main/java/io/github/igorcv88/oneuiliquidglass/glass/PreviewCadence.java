package io.github.igorcv88.oneuiliquidglass.glass;

/**
 * R5f: the shared shade preview's capture rate while the shade is closed, driven by content.
 *
 * <p>R5e made the closed-shade preview work, and the approved opening takes its palette from it
 * before the first card is drawn (9/9 openings decision=shared-live, captureAgeMs 20-167). It ran at
 * 8 Hz whatever the screen showed: in the clean benchmark, 120-capture batches at 8.0 Hz through
 * IDLE, each a SurfaceFlinger screenshot, a software copy and a band reduction.</p>
 *
 * <p>The rate stays 8 Hz while the backdrop changes (a video, scrolling, an animation: two
 * successive grids differ) and for {@link #ACTIVE_HOLD_MS} after any event (a task change, a touch
 * on SystemUI, the shade closing). Only after {@link #STATIC_FRAMES} identical grids in a row with
 * no event, and only with the shade closed, does it fall to {@link #IDLE_HZ}. The first differing grid or any event restores 8 Hz at
 * once (CaptureHub.wake). An opening while the preview is older than LIVE_MAX_AGE_MS is served by
 * the pre-open capture at touch-down (HeadsUpHooks.preOpen, ~27 ms on the device) as before; when the
 * screen is static the fresh preview it misses is identical anyway. The opening's decision rules and
 * LIVE_MAX_AGE_MS are unchanged.</p>
 */
public final class PreviewCadence {
    public static final int ACTIVE_HZ = 8;
    public static final int IDLE_HZ = 2;
    /** Identical grids in a row before the idle rate (0.5 s at 8 Hz). */
    public static final int STATIC_FRAMES = 4;
    public static final long ACTIVE_HOLD_MS = 1500;
    /** Band difference counted as a change: under one code value in 8 bits. */
    public static final float SAME_EPS = 0.5f / 255f;

    private int staticFrames;
    /** While a shade surface is open the preview feeds its live adaptation: never idle then. */
    private boolean held;
    private long activityAt = Long.MIN_VALUE / 2;
    private long lastGridAt = -1;

    /** A grid of the preview: returns whether this ends an idle period (the caller wakes the hub). */
    public boolean frame(ToneGrid previous, ToneGrid grid, long now) {
        if (grid == null || grid.takenAt == lastGridAt) return false;
        lastGridAt = grid.takenAt;
        boolean wasIdle = idle(now);
        if (previous != null && same(previous, grid)) staticFrames++;
        else staticFrames = 0;
        return wasIdle && !idle(now);
    }

    /** An event that may change the backdrop: returns whether the rate was idle (wake the hub). */
    public boolean activity(long now) {
        boolean wasIdle = idle(now);
        activityAt = now;
        staticFrames = 0;
        return wasIdle;
    }

    public boolean idle(long now) {
        return !held && staticFrames >= STATIC_FRAMES && now - activityAt >= ACTIVE_HOLD_MS;
    }

    /** The shade opened (true) or closed (false); both count as activity. Returns whether to wake. */
    public boolean hold(boolean open, long now) {
        boolean wake = activity(now);
        held = open;
        return wake;
    }

    public int hz(long now) { return idle(now) ? IDLE_HZ : ACTIVE_HZ; }

    /** Whether two preview grids describe the same backdrop (same bands, every value within SAME_EPS). */
    public static boolean same(ToneGrid a, ToneGrid b) {
        if (a == b) return true;
        if (a == null || b == null || a.top != b.top || a.band != b.band
                || a.mean.length != b.mean.length || a.p90.length != b.p90.length
                || (a.rgb == null) != (b.rgb == null) || (a.rgb != null && a.rgb.length != b.rgb.length)) return false;
        for (int i = 0; i < a.mean.length; i++) if (Math.abs(a.mean[i] - b.mean[i]) > SAME_EPS) return false;
        for (int i = 0; i < a.p90.length; i++) if (Math.abs(a.p90[i] - b.p90[i]) > SAME_EPS) return false;
        if (a.rgb != null) for (int i = 0; i < a.rgb.length; i++) if (Math.abs(a.rgb[i] - b.rgb[i]) > SAME_EPS) return false;
        return true;
    }
}
