package io.github.igorcv88.oneuiliquidglass.hooks;

/**
 * The QS grid's blur region, kept within half the display (WP2-D, INVESTIGACAO.md §0).
 *
 * <p>The grid's region (radius 6, profile-3 tag) is normally drawn by SurfaceFlinger's two-image
 * crossfade program (radius below 10: mix of the original and the blurred input), which the
 * compositor rewrite leaves untouched. Once the region is taller than half the display (local
 * size 1560 to 1561 on a 3120 px display) the same region is drawn by the single-image program
 * instead, which decodes the tag and applies the profile-3 optics at full opacity: the central
 * milky flash. Layers, region set and programs do not change across the switch (WP2-D trace).
 *
 * <p>Past half the display the region is sent as two abutting pieces, each within half: the
 * upper one keeps the top corners, the lower one the bottom corners, and the seam is square.
 * Both pieces sample the same screen-space images, so the seam is invisible; on pixel-aligned
 * edges antialiasing gives full coverage, so a translucent fade does not mark it either.
 */
final class QsGridRegionSplit {
    private QsGridRegionSplit() { }

    static final String PROP = "debug.oulg.qssplit";

    /** Off only with {@code setprop debug.oulg.qssplit 0} (A/B against the whole region). */
    static boolean enabled() {
        try {
            Class<?> props = Class.forName("android.os.SystemProperties");
            Object v = props.getMethod("get", String.class, String.class).invoke(null, PROP, "");
            return !"0".equals(v);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return true;
        }
    }

    /** Where to split [top, bottom), or -1 to keep the region whole. */
    static int seam(int top, int bottom, int displayH) {
        int half = displayH / 2, h = bottom - top;
        if (half <= 0 || h <= half || h > 2 * half) return -1;
        return top + h / 2;
    }

    /** Radii (tl, tr, br, bl pairs) of the upper piece: the tag on the top corners only. */
    static float[] upperRadii(float tag) { return new float[]{tag, tag, tag, tag, 0f, 0f, 0f, 0f}; }

    /** Radii of the lower piece: the tag on the bottom corners only. */
    static float[] lowerRadii(float tag) { return new float[]{0f, 0f, 0f, 0f, tag, tag, tag, tag}; }
}
