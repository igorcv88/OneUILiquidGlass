package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import org.junit.Test;

public class GlyphOpticsTest {
    private static final int SIZE = 65;

    @Test public void sampledDisplacementPreservesOrientationInSyntheticOutlineFixtures() {
        for (int fixture = 0; fixture < 3; fixture++) {
            int[] coverage = new int[SIZE * SIZE];
            for (int y = 2; y < SIZE - 2; y++) {
                for (int x = 2; x < SIZE - 2; x++) {
                    double r = Math.hypot(x - 32, y - 32);
                    boolean interior = switch (fixture) {
                        case 0 -> r >= 15 && r <= 28;
                        case 1 -> Math.abs(x - 32) <= 1 && y >= 6 && y <= 58;
                        default -> Math.abs(x - y) <= 3;
                    };
                    if (interior) coverage[y * SIZE + x] = -1;
                }
            }
            ContourDistance.encode(coverage, SIZE, SIZE);
            double step = .25;
            for (double y = 2; y < SIZE - 2; y += step) {
                for (double x = 2; x < SIZE - 2; x += step) {
                    double[] center = shift(coverage, x, y);
                    double[] horizontal = shift(coverage, x + step, y);
                    double[] vertical = shift(coverage, x, y + step);
                    double xx = 1 + (horizontal[0] - center[0]) / step;
                    double xy = (vertical[0] - center[0]) / step;
                    double yx = (horizontal[1] - center[1]) / step;
                    double yy = 1 + (vertical[1] - center[1]) / step;
                    assertTrue("fixture " + fixture + " x " + x + " y " + y, xx * yy - xy * yx > .10);
                    assertTrue(Math.hypot(center[0], center[1]) <= GlyphGlass.REFRACTION_PIXELS + 1e-6);
                }
            }
        }
    }

    @Test public void normalizedBackdropKernelRemovesNyquistStripingAtEdgeAndBody() {
        // Alternating wallpaper pixels. The interior has no shift and the thin bevel has .4 px.
        assertEquals(.5, blurredStripes(16), 1e-6);
        assertEquals(blurredStripes(16), blurredStripes(16.4), 1e-6);
        // Unblurred Nyquist stripes would read 0 and .4 at these coordinates.
        assertNotEquals(stripe(16), blurredStripes(16), 1e-6);
        assertNotEquals(stripe(16.4), blurredStripes(16.4), 1e-6);
    }

    private static double blurredStripes(double x) {
        double r = GlyphGlass.BLUR_RADIUS_PIXELS;
        return (stripe(x - r) + 2 * stripe(x) + stripe(x + r)) / 4;
    }

    private static double stripe(double x) {
        int left = (int) Math.floor(x);
        double t = x - left;
        return left % 2 == 0 ? t : 1 - t;
    }

    private static double[] shift(int[] mask, double x, double y) {
        double d = distance(mask, x, y);
        double gx = .5 * (distance(mask, x + 1, y) - distance(mask, x - 1, y));
        double gy = .5 * (distance(mask, x, y + 1) - distance(mask, x, y - 1));
        double band = smooth(0, 1.75, d) * (1 - smooth(2, 7, d));
        double amplitude = GlyphGlass.REFRACTION_PIXELS * band / Math.max(1, Math.hypot(gx, gy));
        return new double[]{gx * amplitude, gy * amplitude};
    }

    private static double distance(int[] mask, double x, double y) {
        int left = Math.min(SIZE - 2, (int) Math.floor(x));
        int top = Math.min(SIZE - 2, (int) Math.floor(y));
        double fx = x - left, fy = y - top;
        int i = top * SIZE + left;
        double a = (1 - fx) * (mask[i] & 255) + fx * (mask[i + 1] & 255);
        double b = (1 - fx) * (mask[i + SIZE] & 255) + fx * (mask[i + SIZE + 1] & 255);
        return ((1 - fy) * a + fy * b) * ContourDistance.RANGE / 255.0;
    }

    private static double smooth(double a, double b, double x) {
        double t = Math.min(1, Math.max(0, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }
}
