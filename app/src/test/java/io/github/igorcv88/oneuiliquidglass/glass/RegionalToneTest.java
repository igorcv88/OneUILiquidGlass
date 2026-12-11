package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** WP3a 9.3: the values the host simulation (tools/sim/regional.py) produced. */
public class RegionalToneTest {
    private static float ratio(float a, float b) { return (Math.max(a, b) + .05f) / (Math.min(a, b) + .05f); }

    @Test public void wcagBoundsForTheTextsRealPolarityAndOpacity() {
        assertEquals(0.1833f, RegionalTone.lightBound(1f, 1f, 4.5f), 1e-4f);
        assertEquals(0.1250f, RegionalTone.lightBound(1f, .70f, 4.5f), 1e-4f);
        assertEquals(0.1750f, RegionalTone.darkBound(0f, 1f, 4.5f), 1e-4f);
        assertTrue(Float.isNaN(RegionalTone.darkBound(0f, .70f, 4.5f)));   // dark ink at 0.70: unreachable
    }

    @Test public void kneesAreMonotoneC1AndBounded() {
        float b = .18f, w = .03f, prev = -1f, prevSlope = 1f;
        for (int i = 0; i <= 16000; i++) {
            float y = i * 1e-4f, v = RegionalTone.kneeDown(y, b, w);
            assertTrue(v >= prev - 1e-6f);
            assertTrue(v <= b + 1e-6f);
            if (i > 0) {
                float slope = (v - prev) / 1e-4f;
                assertTrue("slope jump at " + y, Math.abs(slope - prevSlope) < 0.02f);
                prevSlope = slope;
            }
            prev = v;
            assertTrue(RegionalTone.kneeUp(y, b, w) >= b - 1e-6f);
        }
        assertEquals(.10f, RegionalTone.kneeDown(.10f, b, w), 0f);           // identity far below
    }

    @Test public void gainReachesTheRatioAndIsIdentityWhenItHolds() {
        // Physical case C, generation 30: mean luma .406 (Y .137): white ink holds without change.
        assertEquals(1f, RegionalTone.gain(true, .137f, 1f, 1f, 4.5f), 1e-6f);
        // Its p90 (Y .369): darkened to the bound, ratio >= 4.5.
        float g = RegionalTone.gain(true, .369f, 1f, 1f, 4.5f);
        assertTrue(ratio(1f, .369f * g) >= 4.5f);
        // HDR highlight 1.6x (Y 1.63): bounded, g < 1, no clipping.
        float h = RegionalTone.gain(true, 1.63f, 1f, 1f, 4.5f);
        assertTrue(h < .12f && ratio(1f, 1.63f * h) >= 4.5f);
        // Dark ink lifts a dark backdrop to its bound.
        float d = RegionalTone.gain(false, .076f, 0f, 1f, 4.5f);
        assertTrue(ratio(0f, .076f * d) >= 4.5f);
    }

    @Test public void onePanelPolarityByTheLeastChange() {
        // Case C (p95 .369 light, p5 .137 dark): white needs g .49, black g 1.30 -> black is the smaller change.
        assertFalse(RegionalTone.lightInk(.369f, .137f, 1f, 1f, 0f, 1f, 4.5f));
        // A dark scene: white holds as is.
        assertTrue(RegionalTone.lightInk(.10f, .05f, 1f, 1f, 0f, 1f, 4.5f));
        // Dark ink unreachable at 0.70 opacity: light ink.
        assertTrue(RegionalTone.lightInk(.5f, .3f, 1f, 1f, 0f, .70f, 4.5f));
    }

    @Test public void chromaIsPreservedByAPureGain() {
        float[] rgb = {.85f, .12f, .10f};
        float g = .78f;
        float y0 = RegionalTone.luminance(RegionalTone.W709, rgb[0], rgb[1], rgb[2]);
        float y1 = RegionalTone.luminance(RegionalTone.W709, rgb[0] * g, rgb[1] * g, rgb[2] * g);
        assertEquals(g, y1 / y0, 1e-5f);                      // luminance scales by g
        assertEquals(rgb[0] / rgb[1], (rgb[0] * g) / (rgb[1] * g), 1e-6f); // channel ratios unchanged
        assertTrue(RegionalTone.scalesAlone(2.36f, .85f) == false);
    }
}
