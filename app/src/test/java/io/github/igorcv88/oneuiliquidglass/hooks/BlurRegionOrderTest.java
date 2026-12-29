package io.github.igorcv88.oneuiliquidglass.hooks;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class BlurRegionOrderTest {
    /** Android 17's 14 values: radius, alpha, bounds, two radii per corner. */
    private static float[] region(int radius, float corner, float l, float t, float r, float b) {
        return new float[]{radius, 1f, l, t, r, b, corner, corner, corner, corner, corner, corner, corner, corner};
    }
    private static float[][] ordered(float[]... list) {
        return BlurRegionOrder.move(list, BlurRegionOrder.panelIndex(BlurRegionOrder.rects(list)));
    }
    private final float[] panel = region(38, 0, 0, 0, 1440, 3120), other = region(32, 0, 0, 1858, 1440, 2848);
    private final float[] lower = region(12, 86.34f, 50, 654, 1390, 894), upper = region(12, 86.34f, 50, 390, 1390, 630);

    /** The list of the device's dump (28/12/2026, 22:00): both held cards before the panel. */
    @Test public void panelGoesUnderTheHeldCards() {
        assertArrayEquals(new float[][]{panel, lower, upper}, ordered(lower, upper, panel));
        assertArrayEquals(new float[][]{panel, other, lower, upper}, ordered(other, lower, upper, panel));
        assertArrayEquals(new float[][]{panel, lower, upper}, ordered(lower, panel, upper));
        float[] leaving = region(12, 86.34f, 900, 3000, 2240, 3240);
        assertArrayEquals("a card sliding off", new float[][]{panel, leaving}, ordered(leaving, panel));
        float[] undrawn = region(12, 86.34f, 0, 0, 0, 0);
        assertArrayEquals("a card not drawn yet", new float[][]{panel, undrawn}, ordered(undrawn, panel));
    }

    @Test public void anyOtherListIsSentAsIs() {
        float[][] right = {panel, lower, upper}, one = {panel}, cards = {lower, region(12, 0, 100, 0, 300, 2000)};
        assertSame(right, ordered(right));
        assertSame(one, ordered(one));
        assertSame("no region under all others", cards, ordered(cards));
        float[][] unknown = {lower, new float[]{1f, 2f}};
        assertSame("unknown format", unknown, ordered(unknown));
    }
}
