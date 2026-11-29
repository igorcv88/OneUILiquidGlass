package io.github.igorcv88.oneuiliquidglass.clock;

/** Bounded chamfer distance in raster pixels. Both exterior and counters are distance seeds. */
final class ContourDistance {
    static final int RANGE = 16;
    private static final float DIAGONAL = 1.41421356f;

    static int[] encode(int[] coverage, int width, int height) {
        float[] d = new float[coverage.length];
        for (int i = 0; i < d.length; i++) d[i] = coverage[i] >>> 24 >= 128 ? RANGE : 0f;
        for (int y = 1; y + 1 < height; y++) {
            for (int x = 1; x + 1 < width; x++) {
                int i = y * width + x;
                d[i] = Math.min(d[i], Math.min(1f + Math.min(d[i - 1], d[i - width]),
                        DIAGONAL + Math.min(d[i - width - 1], d[i - width + 1])));
            }
        }
        for (int y = height - 2; y > 0; y--) {
            for (int x = width - 2; x > 0; x--) {
                int i = y * width + x;
                d[i] = Math.min(d[i], Math.min(1f + Math.min(d[i + 1], d[i + width]),
                        DIAGONAL + Math.min(d[i + width - 1], d[i + width + 1])));
            }
        }
        for (int i = 0; i < coverage.length; i++) {
            float distance = Math.max(0f, d[i] - .5f);
            int value = Math.round(distance * 255f / RANGE);
            coverage[i] = 0xff000000 | value * 0x010101;
        }
        return coverage;
    }

    private ContourDistance() {}
}
