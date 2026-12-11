package io.github.igorcv88.oneuiliquidglass.hooks;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class QsGridRegionSplitTest {
    private static final int DISPLAY_H = 3120; // SM-S938B, the WP2-D collection

    @Test public void atOrBelowHalfTheDisplayTheRegionStaysWhole() {
        assertEquals(-1, QsGridRegionSplit.seam(718, 718 + 1560, DISPLAY_H));
        assertEquals(-1, QsGridRegionSplit.seam(718, 718 + 924, DISPLAY_H));
    }

    @Test public void pastHalfTheDisplayBothPiecesFitWithinHalf() {
        // WP2-D: the flash starts at local size 1561 and the region set stays [50,6,6,6].
        for (int h = 1561; h <= 2 * 1560; h++) {
            int top = 718, bottom = top + h;
            int seam = QsGridRegionSplit.seam(top, bottom, DISPLAY_H);
            assertTrue("h=" + h, seam > top && seam < bottom);
            assertTrue("upper h=" + h, seam - top <= DISPLAY_H / 2);
            assertTrue("lower h=" + h, bottom - seam <= DISPLAY_H / 2);
        }
    }

    @Test public void tallerThanTheWholeDisplayIsNotSplit() {
        assertEquals(-1, QsGridRegionSplit.seam(0, 3121, DISPLAY_H));
    }

    @Test public void unknownDisplayHeightIsNotSplit() {
        assertEquals(-1, QsGridRegionSplit.seam(0, 2000, 0));
    }

    @Test public void piecesKeepTheOuterCornersOnlySoTheSeamIsSquare() {
        float t = 143.875f;
        assertArrayEquals(new float[]{t, t, t, t, 0, 0, 0, 0}, QsGridRegionSplit.upperRadii(t), 0f);
        assertArrayEquals(new float[]{0, 0, 0, 0, t, t, t, t}, QsGridRegionSplit.lowerRadii(t), 0f);
    }
}
