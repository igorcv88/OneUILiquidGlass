package io.github.igorcv88.oneuiliquidglass.glass;

/**
 * WP3a (HANDOFF 9.3): the regional tonal operator that replaces TextPlate. Linear light, WCAG 2.x
 * relative luminance, the same arithmetic as the compositor's (refract.h, oulg_regional_tone):
 *
 * <ol>
 *   <li>bounds on the backdrop luminance Yb for the text's real luminance Yt and opacity a
 *       (effective text Ye = a*Yt + (1-a)*Yb), ratio k (4.5 for normal text);</li>
 *   <li>a C1 monotone quadratic knee towards the bound (identity far from it);</li>
 *   <li>a chroma-preserving gain g = Y'/Y on linear RGB (chromaticity unchanged);</li>
 *   <li>the one polarity for the whole panel is the ink whose |ln g| is least (never per card).</li>
 * </ol>
 *
 * HDR: values are relative to SDR white (Y = 1); the knee bounds any Y above 1 and g &lt; 1 there.
 * A lift that a channel cannot carry (g * max(rgb) &gt; 1) is reported, not clipped here: the
 * compositor completes it by a mix to white and the deviation is measured (sim: dxy 0.02-0.08).
 */
public final class RegionalTone {
    private RegionalTone() { }

    /** BT.709 / sRGB and Display P3 luminance weights. */
    public static final float[] W709 = {0.2126f, 0.7152f, 0.0722f};
    public static final float[] WP3 = {0.2290f, 0.6917f, 0.0793f};
    public static final float K_NORMAL = 4.5f;
    /** Knee half-width and the safety margin on the bound (relative), as simulated. */
    public static final float KNEE = 0.03f, MARGIN = 0.02f;

    public static float luminance(float[] w, float r, float g, float b) { return w[0] * r + w[1] * g + w[2] * b; }

    /** Highest backdrop luminance under light ink (Yt, opacity a) that keeps ratio k. */
    public static float lightBound(float yText, float alpha, float k) {
        return (alpha * yText + 0.05f - k * 0.05f) / (k - (1f - alpha));
    }

    /** Lowest backdrop luminance under dark ink that keeps ratio k; NaN when unreachable at this opacity. */
    public static float darkBound(float yText, float alpha, float k) {
        float d = 1f - k * (1f - alpha);
        return d <= 0f ? Float.NaN : (k * alpha * yText + k * 0.05f - 0.05f) / d;
    }

    /** C1 monotone knee: y below b-w unchanged, above b+w equal to b, quadratic between (never above b). */
    public static float kneeDown(float y, float b, float w) {
        float y0 = b - w;
        if (y <= y0) return y;
        if (y >= b + w) return b;
        float d = y - y0;
        return y - d * d / (4f * w);
    }

    /** The mirror knee: never below b, unchanged above b+w. */
    public static float kneeUp(float y, float b, float w) {
        float y1 = b + w;
        if (y >= y1) return y;
        if (y <= b - w) return b;
        float d = y1 - y;
        return y + d * d / (4f * w);
    }

    /**
     * The gain on linear RGB that brings a region's statistic to the ink's bound (1 when it already
     * holds). {@code y} is the region's p95 under light ink, its p5 under dark ink. NaN: unreachable.
     */
    public static float gain(boolean lightInk, float y, float yText, float alpha, float k) {
        if (!(y > 0f)) return lightInk ? 1f : Float.NaN;
        if (lightInk) {
            float b = lightBound(yText, alpha, k) * (1f - MARGIN);
            if (!(b > 0f)) return Float.NaN;
            return kneeDown(y, b, Math.min(KNEE, b * .5f)) / y;
        }
        float b = darkBound(yText, alpha, k);
        if (Float.isNaN(b) || b >= 1f) return Float.NaN;
        b *= 1f + MARGIN;
        return kneeUp(y, b, Math.min(KNEE, b * .5f)) / y;
    }

    /**
     * The panel's one polarity: light ink unless only dark ink is reachable or dark needs a smaller
     * change of the material (|ln g|). Inputs are the panel's region statistics, not a card's.
     */
    public static boolean lightInk(float yHigh, float yLow, float lightText, float lightAlpha,
                                   float darkText, float darkAlpha, float k) {
        float gl = gain(true, yHigh, lightText, lightAlpha, k);
        float gd = gain(false, yLow, darkText, darkAlpha, k);
        if (Float.isNaN(gd)) return true;
        if (Float.isNaN(gl)) return false;
        return Math.abs(Math.log(gl)) <= Math.abs(Math.log(gd));
    }

    /** Whether g can be carried by scaling alone (no channel above SDR white after the gain). */
    public static boolean scalesAlone(float g, float maxChannel) { return g <= 1f || g * maxChannel <= 1f; }
}
