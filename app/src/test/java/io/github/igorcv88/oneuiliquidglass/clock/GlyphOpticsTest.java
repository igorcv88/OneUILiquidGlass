package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import org.junit.Test;

/** Field properties of the glyph lens (host model of the shader's displacement). */
public class GlyphOpticsTest {
    @Test public void bevelShiftIsPerceptibleContinuousAndFoldFree() {
        for (float bevel : new float[] {2f, 6f, 14f, 30f}) {
            float peak = 0f;
            float previous = GlyphGlass.shift(0f, bevel);
            for (float depth = .01f; depth <= bevel + 1f; depth += .01f) {
                float s = GlyphGlass.shift(depth, bevel);
                peak = Math.max(peak, s);
                // Moving one pixel inward never moves the sample point outward: no fold, no tearing.
                assertTrue("bevel " + bevel + " depth " + depth, (s - previous) / .01f > -.95f);
                previous = s;
            }
            assertEquals("flat body beyond the bevel", 0f, GlyphGlass.shift(bevel, bevel), 0f);
            assertTrue("continuous at the bevel boundary", GlyphGlass.shift(bevel - .01f, bevel) < .05f * bevel);
            // Amplitude is the profile's, independent of the bevel width, except where the fold
            // guard caps it on a narrow bevel.
            assertEquals("peak for bevel " + bevel, GlyphGlass.amplitude(GlyphGlass.REFRACTION_GAIN, bevel), peak, .02f);
        }
        assertEquals("wide bevels share one amplitude", GlyphGlass.REFRACTION_GAIN,
                GlyphGlass.amplitude(GlyphGlass.REFRACTION_GAIN, 30f), 0f);
        for (float bevel = 1f; bevel < 30f; bevel += .5f) {
            float before = GlyphGlass.shift(0f, bevel);
            for (float depth = .01f; depth < bevel; depth += .01f) {
                float now = GlyphGlass.shift(depth, bevel);
                assertTrue("fold-free at bevel " + bevel, (now - before) / .01f > -.95f);
                before = now;
            }
        }
    }

    @Test public void bevelFollowsTheStrokeWidthWithinBounds() {
        GlyphGlass.Geometry thin = new GlyphGlass.Geometry(null, null, 0, 0, 1, 1f);
        GlyphGlass.Geometry regular = new GlyphGlass.Geometry(null, null, 0, 0, 1, 18f);
        GlyphGlass.Geometry huge = new GlyphGlass.Geometry(null, null, 0, 0, 1, 200f);
        assertEquals(GlyphGlass.BEVEL_MIN, thin.bevel(), 0f);
        assertEquals(18f * GlyphGlass.BEVEL_RATIO, regular.bevel(), 1e-4f);
        assertEquals(GlyphGlass.BEVEL_MAX, huge.bevel(), 0f);
    }

    @Test public void ridgeMedianMeasuresTheStrokeNotTheJunction() {
        int w = 80, h = 80;
        int[] mask = new int[w * h];
        // A plus sign: two 13-px bars. The junction centre is deeper than either bar.
        for (int y = 5; y < 75; y++) for (int x = 34; x < 47; x++) mask[y * w + x] = 0xff000000;
        for (int y = 34; y < 47; y++) for (int x = 5; x < 75; x++) mask[y * w + x] = 0xff000000;
        float[] field = ContourDistance.field(mask, w, h);
        float half = ContourDistance.halfStroke(field, w, h);
        assertEquals(6.5f, half, 1.0f);
        float max = 0;
        for (float v : field) max = Math.max(max, v);
        assertTrue(max > half + 1f);
    }

    @Test public void encodedNormalsPointInwardOnBothSidesOfAStroke() {
        int w = 40, h = 20;
        int[] mask = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 10; x < 30; x++) mask[y * w + x] = 0xff000000;
        ContourDistance.encode(mask, w, h);
        int left = mask[10 * w + 12], right = mask[10 * w + 27];
        assertTrue("left edge normal points +x", ((left >> 8) & 255) > 200);
        assertTrue("right edge normal points -x", ((right >> 8) & 255) < 55);
    }
}
