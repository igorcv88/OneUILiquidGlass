package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.Random;

import org.junit.Test;

/** The preview's cheaper reduction must give exactly the grid the full one gives. */
public class GridReducerTest {
    private static final int W = 180, H = 390;

    private static int[] image(long seed, int colours) {
        Random r = new Random(seed);
        int[] palette = new int[colours], px = new int[W * H];
        for (int i = 0; i < colours; i++) palette[i] = 0xff000000 | r.nextInt(1 << 24);
        for (int i = 0; i < px.length; i++) px[i] = palette[r.nextInt(colours)];
        return px;
    }
    private static ToneGrid full(int[] px, float blur) {
        return ToneGrid.reduce((y, row) -> System.arraycopy(px, y * W, row, 0, W), W, H, 1, 32, 0, 0, .125f, blur, 3, 1000);
    }
    private static ToneGrid cheap(GridReducer reducer, int[] px, float blur, int generation, long at) {
        return reducer.reduce(out -> System.arraycopy(px, 0, out, 0, px.length), W, H, 32, 0, 0, .125f, blur, generation, at);
    }
    private static void same(ToneGrid a, ToneGrid b) {
        assertEquals(a.top, b.top);
        assertEquals(a.band, b.band);
        assertArrayEquals(a.mean, b.mean, 0f);
        assertArrayEquals(a.p90, b.p90, 0f);
        assertArrayEquals(a.rgb, b.rgb, 0f);
        assertArrayEquals(a.cells.count, b.cells.count);
        assertArrayEquals(a.cells.luma, b.cells.luma, 0f);
        assertArrayEquals(a.cells.rgb, b.cells.rgb, 0f);
        assertArrayEquals(a.cells.hist, b.cells.hist);
        assertArrayEquals(a.cells.lo, b.cells.lo, 0f);
        assertArrayEquals(a.cells.hi, b.cells.hi, 0f);
    }

    @Test public void theNthValueIsTheSortedOne() {
        Random r = new Random(7);
        for (int run = 0; run < 2000; run++) {
            int n = 1 + r.nextInt(300), extra = r.nextInt(5), distinct = 1 + r.nextInt(run % 3 == 0 ? 3 : 1000);
            float[] v = new float[n + extra];
            for (int i = 0; i < v.length; i++) v[i] = r.nextInt(distinct) / 1000f;
            float[] sorted = Arrays.copyOf(v, n);
            Arrays.sort(sorted);
            int k = r.nextInt(n);
            assertEquals(sorted[k], ToneGrid.nth(v, n, k), 0f);
        }
    }

    @Test public void aSequenceOfCapturesGivesTheFullReduction() {
        GridReducer reducer = new GridReducer();
        int[][] frames = {image(1, 5000), image(2, 1), image(2, 1), image(3, 4), image(1, 5000)};
        for (int[] px : frames) for (float blur : new float[] {0f, 40f}) same(full(px, blur), cheap(reducer, px, blur, 3, 1000));
    }

    @Test public void samePixelsKeepTheReductionAndTakeTheNewTime() {
        GridReducer reducer = new GridReducer();
        int[] px = image(4, 200);
        ToneGrid first = cheap(reducer, px, 40f, -1, 1000);
        ToneGrid second = cheap(reducer, px, 40f, 9, 1125);
        assertSame(first.cells, second.cells);
        assertEquals(1125, second.takenAt);
        assertEquals(9, second.generation);
        assertEquals(1000, first.takenAt);
        same(full(px, 40f), second);
    }

    @Test public void onePixelBlurOrADropReduceAgain() {
        GridReducer reducer = new GridReducer();
        int[] px = image(5, 200);
        ToneGrid first = cheap(reducer, px, 40f, -1, 1000);
        ToneGrid otherBlur = cheap(reducer, px, 30f, -1, 1100);
        assertNotSame(first.cells, otherBlur.cells);
        px[W * H - 1] ^= 0x00ffffff;
        ToneGrid changed = cheap(reducer, px, 30f, -1, 1200);
        assertNotSame(otherBlur.cells, changed.cells);
        same(full(px, 30f), changed);
        reducer.clear();
        assertNotSame(changed.cells, cheap(reducer, px, 30f, -1, 1300).cells);
    }

    @Test public void aFailedReadDoesNotLeaveAStaleResult() {
        GridReducer reducer = new GridReducer();
        int[] a = image(6, 200), b = image(8, 200);
        cheap(reducer, a, 40f, -1, 1000);
        try {
            reducer.reduce(out -> { out[0] = 1; throw new IllegalStateException(); }, W, H, 32, 0, 0, .125f, 40f, -1, 1100);
        } catch (IllegalStateException expected) { }
        same(full(b, 40f), cheap(reducer, b, 40f, -1, 1200));
        same(full(a, 40f), cheap(reducer, a, 40f, -1, 1300));
    }
}
