package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import org.junit.Test;

public class ContourDistanceTest {
    @Test public void bothCountersAndOutsideSeedAnInwardBevel() {
        int side = 25;
        int[] mask = new int[side * side];
        for (int y = 2; y <= 22; y++) {
            for (int x = 2; x <= 22; x++) {
                if (x < 10 || x > 14 || y < 10 || y > 14) mask[y * side + x] = 0xff000000;
            }
        }
        ContourDistance.encode(mask, side, side);
        assertEquals(0, at(mask, side, 0, 12));
        assertEquals(0, at(mask, side, 12, 12));
        assertEquals(at(mask, side, 2, 12), at(mask, side, 9, 12));
        assertTrue(at(mask, side, 6, 12) > at(mask, side, 9, 12));
        // Mirror the normal across the counter.
        assertTrue(at(mask, side, 8, 12) > at(mask, side, 10, 12));
        assertTrue(at(mask, side, 16, 12) > at(mask, side, 14, 12));
    }

    @Test public void thinColonStrokesKeepSeparateContours() {
        int[] mask = new int[80];
        mask[2 * 8 + 4] = -1;
        mask[7 * 8 + 4] = -1;
        ContourDistance.encode(mask, 8, 10);
        assertTrue(at(mask, 8, 4, 2) > 0);
        assertEquals(at(mask, 8, 4, 2), at(mask, 8, 4, 7));
        assertEquals(0, at(mask, 8, 4, 4));
    }

    private static int at(int[] mask, int width, int x, int y) {
        return mask[y * width + x] >> 16 & 0xff;
    }
}
