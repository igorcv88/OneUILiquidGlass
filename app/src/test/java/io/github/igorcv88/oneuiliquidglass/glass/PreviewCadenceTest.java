package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** R5f: the closed-shade preview keeps 8 Hz on any change or event and idles only on a static screen. */
public class PreviewCadenceTest {
    private static ToneGrid grid(float luma, long at) {
        float[] mean = new float[32], p90 = new float[32], rgb = new float[96];
        java.util.Arrays.fill(mean, luma); java.util.Arrays.fill(p90, luma); java.util.Arrays.fill(rgb, luma);
        return new ToneGrid(0, 98, mean, p90, rgb, -1, at);
    }

    /** Feeds grids at the current rate; returns the uptime at which the rate first went idle (-1 never). */
    private static long run(PreviewCadence c, java.util.function.LongFunction<Float> backdrop, long from, long to) {
        ToneGrid prev = null;
        long idleAt = -1;
        for (long t = from; t < to; t += 1000 / c.hz(t)) {
            ToneGrid g = grid(backdrop.apply(t), t);
            c.frame(prev, g, t);
            prev = g;
            if (idleAt < 0 && c.idle(t)) idleAt = t;
        }
        return idleAt;
    }

    @Test public void aStaticScreenIdlesAfterTheHoldAndFourIdenticalGrids() {
        PreviewCadence c = new PreviewCadence();
        c.activity(0);
        long idleAt = run(c, t -> 0.4f, 0, 5000);
        assertTrue(idleAt >= PreviewCadence.ACTIVE_HOLD_MS);
        assertTrue(idleAt <= PreviewCadence.ACTIVE_HOLD_MS + 1000 / PreviewCadence.ACTIVE_HZ);
        assertEquals(PreviewCadence.IDLE_HZ, c.hz(5000));
    }

    @Test public void aVideoNeverIdles() {
        PreviewCadence c = new PreviewCadence();
        // A backdrop that changes on every capture (a video, scrolling): one code value is enough.
        assertEquals(-1, run(c, t -> 0.4f + ((t / 125) % 2) * (1f / 255f), 0, 20_000));
        assertEquals(PreviewCadence.ACTIVE_HZ, c.hz(20_000));
    }

    @Test public void theFirstChangedGridEndsIdleAndAsksForAWake() {
        PreviewCadence c = new PreviewCadence();
        ToneGrid prev = null;
        long t = 0;
        for (; t < 4000; t += 1000 / c.hz(t)) { ToneGrid g = grid(0.4f, t); c.frame(prev, g, t); prev = g; }
        assertTrue(c.idle(t));
        assertTrue("wake", c.frame(prev, grid(0.8f, t), t));
        assertEquals(PreviewCadence.ACTIVE_HZ, c.hz(t));
    }

    @Test public void anEventRestoresTheFullRateAtOnce() {
        PreviewCadence c = new PreviewCadence();
        run(c, t -> 0.4f, 0, 5000);
        assertTrue(c.idle(5000));
        assertTrue(c.activity(5000));
        assertFalse(c.idle(5000));
        assertFalse("a second event while active needs no wake", c.activity(5010));
    }

    @Test public void neverIdleWhileTheShadeIsOpen() {
        PreviewCadence c = new PreviewCadence();
        c.hold(true, 0);
        assertEquals(-1, run(c, t -> 0.4f, 0, 10_000));
        c.hold(false, 10_000);
        assertTrue(run(c, t -> 0.4f, 10_000, 15_000) >= 10_000 + PreviewCadence.ACTIVE_HOLD_MS);
    }

    @Test public void theFreshestPreviewAtAnOpeningIsNeverOlderThanTheIdlePeriod() {
        // At the idle rate the preview is up to 500 ms old: older than LIVE_MAX_AGE_MS, so the opening
        // falls back to the pre-open capture taken at touch-down (unchanged rule); the touch also wakes.
        assertTrue(1000 / PreviewCadence.IDLE_HZ > ShadeTone.LIVE_MAX_AGE_MS);
        assertTrue(1000 / PreviewCadence.ACTIVE_HZ <= ShadeTone.LIVE_MAX_AGE_MS);
    }

    @Test public void sameComparesEveryBand() {
        ToneGrid a = grid(0.4f, 1), b = grid(0.4f, 2);
        assertTrue(PreviewCadence.same(a, b));
        b.mean[31] += 1f / 255f;
        assertFalse(PreviewCadence.same(a, b));
        ToneGrid c = grid(0.4f, 3);
        c.rgb[95] += 1f / 255f;
        assertFalse(PreviewCadence.same(a, c));
        assertFalse(PreviewCadence.same(a, null));
    }
}
