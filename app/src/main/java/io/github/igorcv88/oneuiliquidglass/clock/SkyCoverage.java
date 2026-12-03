package io.github.igorcv88.oneuiliquidglass.clock;

/** Fractional foreground coverage in a narrow strip around the detected ridge. */
final class SkyCoverage {
    static final int RADIUS = 4;
    static final int ROWS = 2 * RADIUS + 1;
    private static final float[] LINEAR = new float[256];

    static {
        for (int i = 0; i < LINEAR.length; i++) {
            float v = i / 255f;
            LINEAR[i] = v <= .04045f ? v / 12.92f : (float) Math.pow((v + .055f) / 1.055f, 2.4);
        }
    }

    static int firstRow(float border) {
        return (int) Math.floor(border) - RADIUS;
    }

    /** Column-major strip. No photo colours cross the process boundary. */
    static byte[] estimate(int[] pixels, int width, int height, float[] border) {
        byte[] coverage = new byte[width * ROWS];
        for (int x = 0; x < width; x++) {
            int start = firstRow(border[x]), end = start + ROWS;
            int sky = pixels[Math.max(0, Math.min(height - 1, start - 1)) * width + x];
            int ground = pixels[Math.max(0, Math.min(height - 1, end)) * width + x];
            int offset = x * ROWS;
            for (int i = 0; i < ROWS; i++) {
                int y = start + i;
                float geometric = clamp(y + 1f - border[x]);
                if (y >= 0 && y < height && i > 0 && i < ROWS - 1) {
                    // Constrain recovery to the immediate ridge. The strip can keep disconnected
                    // partial pixels (branches, haze) that a one-y-per-column contour discards.
                    float proximity = clamp((4f - Math.abs(y + .5f - border[x])) * .5f);
                    geometric = alpha(pixels[y * width + x], sky, ground, geometric, proximity);
                }
                coverage[offset + i] = (byte) Math.round(255 * geometric);
            }
        }
        return coverage;
    }

    static float alpha(int pixel, int sky, int ground, float geometric, float proximity) {
        float sr = channel(sky, 16), sg = channel(sky, 8), sb = channel(sky, 0);
        float dr = channel(ground, 16) - sr, dg = channel(ground, 8) - sg, db = channel(ground, 0) - sb;
        float lengthSquared = dr * dr + dg * dg + db * db;
        if (lengthSquared < .0025f) return geometric;
        float pr = channel(pixel, 16) - sr, pg = channel(pixel, 8) - sg, pb = channel(pixel, 0) - sb;
        float observed = clamp((pr * dr + pg * dg + pb * db) / lengthSquared);
        float er = pr - observed * dr, eg = pg - observed * dg, eb = pb - observed * db;
        float residual = (er * er + eg * eg + eb * eb) / lengthSquared;
        float confidence = clamp((lengthSquared - .0025f) / .02f) * clamp(1f - 4f * residual);
        return geometric + (observed - geometric) * confidence * proximity;
    }

    private static float channel(int rgb, int shift) {
        return LINEAR[(rgb >> shift) & 255];
    }

    private static float clamp(float a) {
        return Math.max(0f, Math.min(1f, a));
    }

    private SkyCoverage() {}
}
