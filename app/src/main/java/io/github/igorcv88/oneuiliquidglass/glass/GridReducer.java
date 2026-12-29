package io.github.igorcv88.oneuiliquidglass.glass;

import java.util.Arrays;

/**
 * Reduces the low-resolution captures of the shared preview (ShadeTone), 8 a second even with the
 * panel closed, and keeps the last result: a capture with the same pixels, geometry and blur has the
 * same bands and cells, so it takes them with its own time and generation instead of blurring and
 * ordering them again. The pixels are read once per capture. One thread only (the tone worker).
 */
final class GridReducer {
    /** The whole capture into {@code out}, row after row ({@code w} apart). */
    interface Pixels { void read(int[] out); }

    private int[] now = new int[0], last = new int[0];
    private int w, h, bands, left, top;
    private float scale, blurPx;
    private ToneGrid grid;

    ToneGrid reduce(Pixels pixels, int w, int h, int bands, int left, int top, float scale, float blurPx,
                    int generation, long takenAt) {
        int size = w * h;
        if (now.length != size) now = new int[size];
        pixels.read(now);
        if (grid != null && w == this.w && h == this.h && bands == this.bands && left == this.left && top == this.top
                && scale == this.scale && blurPx == this.blurPx && Arrays.equals(now, last)) {
            return grid.retaken(generation, takenAt);
        }
        // Dropped first: a reduction that throws must not leave an older result paired with these pixels.
        grid = null;
        int[] source = now;
        ToneGrid reduced = ToneGrid.reduce((y, row) -> System.arraycopy(source, y * w, row, 0, w), w, h, 1, bands,
                left, top, scale, blurPx, generation, takenAt);
        now = last; last = source;
        this.w = w; this.h = h; this.bands = bands; this.left = left; this.top = top;
        this.scale = scale; this.blurPx = blurPx;
        grid = reduced;
        return reduced;
    }

    /** Frees the kept pixels and result (no capture was asked for in a while). */
    void clear() { now = new int[0]; last = new int[0]; grid = null; }
}
