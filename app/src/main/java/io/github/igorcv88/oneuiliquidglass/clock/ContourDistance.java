package io.github.igorcv88.oneuiliquidglass.clock;

/**
 * Bounded chamfer distance in raster pixels. Both exterior and counters are distance seeds. The
 * encoded texture carries the distance in R and the inward unit normal in G/B (derived from the
 * float field, so it does not inherit 8-bit quantisation).
 */
final class ContourDistance {
    static final int RANGE = 32;
    private static final float DIAGONAL = 1.41421356f;

    /** Raw inside distance field; 0 outside. */
    static float[] field(int[] coverage, int width, int height) {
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
        for (int i = 0; i < d.length; i++) d[i] = Math.max(0f, d[i] - .5f);
        return d;
    }

    static int[] encode(int[] coverage, int width, int height) {
        float[] d = field(coverage, width, height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                float gx = .5f * (at(d, width, height, x + 1, y) - at(d, width, height, x - 1, y))
                        + .25f * (at(d, width, height, x + 1, y - 1) - at(d, width, height, x - 1, y - 1)
                        + at(d, width, height, x + 1, y + 1) - at(d, width, height, x - 1, y + 1));
                float gy = .5f * (at(d, width, height, x, y + 1) - at(d, width, height, x, y - 1))
                        + .25f * (at(d, width, height, x - 1, y + 1) - at(d, width, height, x - 1, y - 1)
                        + at(d, width, height, x + 1, y + 1) - at(d, width, height, x + 1, y - 1));
                float length = (float) Math.hypot(gx, gy);
                float nx = length > 1e-4f ? gx / length : 0f, ny = length > 1e-4f ? gy / length : 0f;
                int value = Math.round(Math.min(d[i], RANGE) * 255f / RANGE);
                int g = Math.round((nx * .5f + .5f) * 255f), b = Math.round((ny * .5f + .5f) * 255f);
                coverage[i] = 0xff000000 | value << 16 | g << 8 | b;
            }
        }
        return coverage;
    }

    /**
     * Typical half stroke width: the median distance on the ridge (pixels not exceeded by any
     * neighbour). Junctions and terminals do not dominate it the way the maximum would.
     */
    static float halfStroke(float[] d, int width, int height) {
        java.util.ArrayList<Float> ridge = new java.util.ArrayList<>();
        for (int y = 1; y + 1 < height; y++) {
            for (int x = 1; x + 1 < width; x++) {
                float v = d[y * width + x];
                if (v < 1f) continue;
                boolean top = true;
                for (int j = -1; j <= 1 && top; j++) {
                    for (int i = -1; i <= 1; i++) {
                        if (d[(y + j) * width + x + i] > v + 1e-4f) { top = false; break; }
                    }
                }
                if (top) ridge.add(v);
            }
        }
        if (ridge.isEmpty()) return 1f;
        java.util.Collections.sort(ridge);
        return ridge.get(ridge.size() / 2) + .5f;
    }

    /**
     * Local half stroke width per inside pixel: the ridge value reached by climbing the distance
     * field. A narrow stroke keeps its own (small) width next to a wide one, unlike a global median.
     */
    static float[] thickness(float[] d, int width, int height) {
        int n = d.length;
        Integer[] order = new Integer[n];
        int count = 0;
        for (int i = 0; i < n; i++) if (d[i] > 0f) order[count++] = i;
        Integer[] inside = java.util.Arrays.copyOf(order, count);
        // Descending depth, so every ascent target is resolved before the pixels below it.
        java.util.Arrays.sort(inside, (a, b) -> Float.compare(d[b], d[a]));
        float[] h = new float[n];
        for (int i : inside) {
            int x = i % width, y = i / width;
            // Steepest ascent: follow the neighbour with the greatest depth to the nearest ridge.
            int up = -1;
            for (int j = -1; j <= 1; j++) {
                for (int k = -1; k <= 1; k++) {
                    int xx = x + k, yy = y + j;
                    if ((j == 0 && k == 0) || xx < 0 || yy < 0 || xx >= width || yy >= height) continue;
                    int q = yy * width + xx;
                    if (d[q] > d[i] && (up < 0 || d[q] > d[up])) up = q;
                }
            }
            h[i] = up >= 0 ? h[up] : d[i] + .5f;  // a ridge pixel: its own depth is the half width
        }
        return h;
    }

    private static float at(float[] d, int w, int h, int x, int y) {
        return d[Math.min(h - 1, Math.max(0, y)) * w + Math.min(w - 1, Math.max(0, x))];
    }

    private ContourDistance() {}
}
