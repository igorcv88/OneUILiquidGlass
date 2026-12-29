package io.github.igorcv88.oneuiliquidglass.hooks;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class BlurRegionOrderTest {
    private static float[] region(int radius, float l, float t, float r, float b) {
        return new float[]{radius, 1f, l, t, r, b, 40f, 40f, 40f, 40f};
    }
    private final float[] panel = region(47, 0, 0, 1440, 3120);
    private final float[] first = region(12, 54, 395, 1386, 788), second = region(12, 54, 800, 1386, 1040);

    /** 28/12/2026: a held card is listed before the panel, which then blurred its finished lens. */
    @Test public void panelGoesUnderTheHeldCards() {
        assertArrayEquals(new float[][]{panel, first, second}, BlurRegionOrder.panelFirst(new float[][]{first, panel, second}));
        assertArrayEquals(new float[][]{panel, first, second}, BlurRegionOrder.panelFirst(new float[][]{first, second, panel}));
        float[] leaving = region(12, 900, 3000, 2232, 3393);
        assertArrayEquals("a card sliding off", new float[][]{panel, leaving}, BlurRegionOrder.panelFirst(new float[][]{leaving, panel}));
    }

    @Test public void anyOtherListIsSentAsIs() {
        float[][] right = {panel, first, second}, one = {panel}, cards = {second, region(12, 100, 0, 300, 2000)};
        assertSame(right, BlurRegionOrder.panelFirst(right));
        assertSame(one, BlurRegionOrder.panelFirst(one));
        assertSame("no region under all others", cards, BlurRegionOrder.panelFirst(cards));
        float[][] unknown = {first, new float[]{1f, 2f}};
        assertSame("unknown format", unknown, BlurRegionOrder.panelFirst(unknown));
        assertSame(null, BlurRegionOrder.panelFirst(null));
    }
}
