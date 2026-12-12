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

    // ---- Exact IEC 61966-2-1 sRGB <-> linear photometry (zero-allocation LUT) ----
    private static final float[] SRGB_TO_LINEAR = new float[256];
    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            SRGB_TO_LINEAR[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
    }

    /** Exact IEC 61966-2-1 sRGB [0..1] to linear light (HDR values > 1 extrapolate smoothly). */
    public static float srgbToLinear(float c) {
        if (c <= 0f) return 0f;
        if (c <= 0.04045f) return c / 12.92f;
        return (float) Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Exact IEC 61966-2-1 linear light to sRGB [0..1] (HDR values > 1 extrapolate smoothly). */
    public static float linearToSrgb(float y) {
        if (y <= 0f) return 0f;
        if (y <= 0.0031308f) return y * 12.92f;
        return (float) (1.055 * Math.pow(y, 1.0 / 2.4) - 0.055);
    }

    /** Linear WCAG relative luminance of an 8-bit sRGB ARGB colour under weights {@code w}. */
    public static float argbLuminance(int argb, float[] w) {
        float r = SRGB_TO_LINEAR[(argb >>> 16) & 0xff];
        float g = SRGB_TO_LINEAR[(argb >>> 8) & 0xff];
        float b = SRGB_TO_LINEAR[argb & 0xff];
        return luminance(w, r, g, b);
    }

    /** Normalized [0..1] alpha of an ARGB colour. */
    public static float argbAlpha(int argb) { return ((argb >>> 24) & 0xff) / 255f; }

    /**
     * Exact linear RGB operator matching {@code oulg_regional_tone} in {@code sfhook/refract.h}:
     * scales linear RGB by {@code g} (Δxy = 0). When lifting ({@code g > 1}) would push a channel
     * past 1.0 (SDR white), scales up to the channel ceiling and completes the remaining luminance
     * target by mixing toward neutral white {@code (1, 1, 1)}.
     */
    public static void applyLinearGain(float[] rgb, float g, float[] w) {
        if (!Float.isFinite(g) || Math.abs(g - 1f) < 1e-4f) return;
        float r = Math.max(0f, rgb[0]), gr = Math.max(0f, rgb[1]), b = Math.max(0f, rgb[2]);
        float maxC = Math.max(r, Math.max(gr, b));
        if (g <= 1f || maxC <= 1e-6f || g * maxC <= 1f) {
            rgb[0] = r * g; rgb[1] = gr * g; rgb[2] = b * g;
            return;
        }
        float yOrig = luminance(w, r, gr, b);
        float yTarget = Math.min(1f, yOrig * g);
        if (maxC >= 1f) {
            // Already at or above SDR white (HDR highlight): no lift needed.
            rgb[0] = r; rgb[1] = gr; rgb[2] = b;
            return;
        }
        float s = 1f / maxC;
        float r1 = r * s, g1 = gr * s, b1 = b * s;
        float y1 = luminance(w, r1, g1, b1);
        if (yTarget <= y1 || y1 >= 0.9999f) {
            rgb[0] = r1; rgb[1] = g1; rgb[2] = b1;
            return;
        }
        float t = Math.max(0f, Math.min(1f, (yTarget - y1) / (1f - y1)));
        rgb[0] = r1 + (1f - r1) * t;
        rgb[1] = g1 + (1f - g1) * t;
        rgb[2] = b1 + (1f - b1) * t;
    }

    // ---- FP16-safe gain channel encoded in TR corner radius (optics 30, sf.clear tm:1) ----
    // 11 exact multiples of 1/16 (0.0625) in [0.2500 .. 0.8750], exact in fp16 up to r = 128 px,
    // cleanly separated from untagged (0.00) and profile 2 rx band [0.05 .. 0.20].
    public static final float GAIN_BAND_LO = 0.25f;
    public static final float GAIN_BAND_SPAN = 0.625f;
    public static final int GAIN_SLOTS = 10; // 11 discrete values: slot 0..10
    public static final float LOG2_MIN = -2.0f;
    public static final float LOG2_SPAN = 3.5f; // g in [0.25, 2.828]

    /** Encodes {@code gain} into the fractional part of {@code baseRadius} for the TR corner. */
    public static float encodeGainRadius(float baseRadius, float gain) {
        if (baseRadius <= 42f || !Float.isFinite(gain) || Math.abs(gain - 1f) < 0.04f) return baseRadius;
        double log2 = Math.log(Math.max(0.25, Math.min(2.828427, gain))) / Math.log(2.0);
        double u = Math.max(0.0, Math.min(1.0, (log2 - LOG2_MIN) / LOG2_SPAN));
        int slot = (int) Math.round(u * GAIN_SLOTS);
        float frac = GAIN_BAND_LO + slot * (GAIN_BAND_SPAN / GAIN_SLOTS);
        float encoded = (float) Math.floor(baseRadius) + frac;
        return encoded <= baseRadius + 0.75f ? encoded : encoded - 1f;
    }

    /** Decodes the quantized gain from a corner radius {@code ry}; 1.0 when outside the gain band. */
    public static float decodeGainRadius(float ry) {
        if (ry <= 40f) return 1f;
        float frac = ry - (float) Math.floor(ry);
        if (frac < 0.22f || frac > 0.90f) return 1f;
        float u = Math.max(0f, Math.min(1f, (frac - GAIN_BAND_LO) / GAIN_BAND_SPAN));
        return (float) Math.pow(2.0, LOG2_MIN + LOG2_SPAN * u);
    }

    // ---- PR239 WP3 fine transport (sf.clear tm:2): same TR band, log2 gain in [-0.5, +0.5] ----
    // 0.1 octave (7.2 %) per slot instead of 0.35 (27 %); slot 5 is identity and is never encoded
    // (the radius keeps no gain fraction at all). Native decode: refract.h OULG_RGAIN_LOG2_LO/SPAN.
    public static final float FINE_LOG2_MIN = -0.5f;
    public static final float FINE_LOG2_SPAN = 1.0f;
    public static final float FINE_MIN = 0.7071068f, FINE_MAX = 1.4142135f;

    /** The fine slot (0..10) of {@code gain}; 5 is identity. */
    public static int fineSlot(float gain) {
        if (!Float.isFinite(gain) || gain <= 0f) return GAIN_SLOTS / 2;
        double log2 = Math.log(Math.max(FINE_MIN, Math.min(FINE_MAX, gain))) / Math.log(2.0);
        double u = Math.max(0.0, Math.min(1.0, (log2 - FINE_LOG2_MIN) / FINE_LOG2_SPAN));
        return (int) Math.round(u * GAIN_SLOTS);
    }

    /** The gain a fine slot decodes to (the compositor's exp2(lo + span * u)). */
    public static float fineGain(int slot) {
        int k = Math.max(0, Math.min(GAIN_SLOTS, slot));
        return (float) Math.pow(2.0, FINE_LOG2_MIN + FINE_LOG2_SPAN * k / (double) GAIN_SLOTS);
    }

    /** Encodes {@code gain} on the fine scale into the TR radius (identity slot: {@code baseRadius} unchanged). */
    public static float encodeGainRadiusFine(float baseRadius, float gain) {
        int slot = fineSlot(gain);
        if (baseRadius <= 42f || slot == GAIN_SLOTS / 2) return baseRadius;
        float frac = GAIN_BAND_LO + slot * (GAIN_BAND_SPAN / GAIN_SLOTS);
        float encoded = (float) Math.floor(baseRadius) + frac;
        return encoded <= baseRadius + 0.75f ? encoded : encoded - 1f;
    }

    /** Decodes the fine gain from a TR radius; 1 outside the gain band (as the compositor). */
    public static float decodeGainRadiusFine(float ry) {
        if (ry <= 40f) return 1f;
        float frac = ry - (float) Math.floor(ry);
        if (frac < 0.22f || frac > 0.90f) return 1f;
        float u = Math.max(0f, Math.min(1f, (frac - GAIN_BAND_LO) / GAIN_BAND_SPAN));
        return (float) Math.pow(2.0, FINE_LOG2_MIN + FINE_LOG2_SPAN * u);
    }

    // ---- PR240 R3 shadow toe (sf.clear tm:3): versioned, a superset of tm:2 ----
    // tm:3 keeps tm:2's TR band and its gain slots 5..10 (identity and lift, bit for bit) and gives
    // slots 0..4, tm:2's darkening (never sent: INK_ALLOW_DARKEN is false), to a shadow toe of floor
    // F = TOE_F0 - TOE_STEP * slot. The module sends a toe only after reading tm:3, so a tm:2
    // compositor never receives one, and a tm:3 compositor never advertises tm:2 (an older module
    // could otherwise send a darkening gain that tm:3 decodes as a toe). Native: refract.h
    // OULG_FS_REGIONAL_TOE. In the transport and in ShadeInkPolicy a toe is the negative number -F.
    public static final float TOE_F0 = 0.125f, TOE_STEP = 0.02f;
    public static final int TOE_SLOTS = 5;
    /** Highest chroma scale the toe applies before it adds the remaining luminance as neutral light. */
    public static final float TOE_CHROMA_MAX = 3f;

    /** The toe floor (linear Y at black) of toe slot {@code slot} (0..4): 0.125, 0.105, 0.085, 0.065, 0.045. */
    public static float toeFloor(int slot) {
        int k = Math.max(0, Math.min(TOE_SLOTS - 1, slot));
        return TOE_F0 - TOE_STEP * k;
    }

    /** Whether {@code g} (gain or -F) is a toe. */
    public static boolean isToe(float g) { return Float.isFinite(g) && g < 0f; }

    /** The toe slot whose floor is the smallest at or above {@code floor} (4 for any floor below slot 4's). */
    public static int toeSlot(float floor) {
        for (int k = TOE_SLOTS - 1; k >= 0; k--) if (toeFloor(k) >= floor - 1e-6f) return k;
        return 0;
    }

    /**
     * The toe's luminance curve: {@code y + F (1 - y/K)^2} below {@code K = 3F}, identity at and above
     * it. C1 at K, f(0) = F, slope from 1/3 (at black) to 1 (at K): monotonic, never clips.
     */
    public static float toe(float y, float floor) {
        if (!(floor > 0f) || !(y >= 0f)) return Math.max(0f, y);
        float k = 3f * floor;
        if (y >= k) return y;
        float q = 1f - y / k;
        return y + floor * q * q;
    }

    /**
     * The compositor's toe on one linear colour (oulg_regional_toe, exact mirror): luminance to
     * {@code mix(y, toe(y), bw)}; the colour scaled by min(target/y, {@link #TOE_CHROMA_MAX}, 1/max)
     * and the rest added as white (a convex mix with white: in gamut, never above 1). Identity at and
     * above K and for bw 0.
     */
    public static float[] toeRgb(float[] lin, float floor, float bw) {
        float[] out = {lin[0], lin[1], lin[2]};
        float w = Math.max(0f, Math.min(1f, bw));
        if (!(floor > 1e-4f) || w <= 0f) return out;
        float y = luminance(W709, lin[0], lin[1], lin[2]);
        if (y >= 3f * floor) return out;
        float yt = y + (toe(y, floor) - y) * w;
        float mx = Math.max(lin[0], Math.max(lin[1], lin[2]));
        float s = y > 1e-5f ? Math.min(Math.min(yt / y, TOE_CHROMA_MAX), 1f / Math.max(mx, 1e-5f)) : 0f;
        float y1 = y * s;
        float t = y1 < 0.9999f ? Math.max(0f, Math.min(1f, (yt - y1) / (1f - y1))) : 0f;
        for (int i = 0; i < 3; i++) out[i] = lin[i] * s * (1f - t) + t;
        return out;
    }

    /** The tm:3 slot of a transport value: a toe's slot (0..4), else {@link #fineSlot} (5..10 for lifts). */
    public static int slot3(float g) {
        if (isToe(g)) return toeSlot(-g);
        return Math.max(GAIN_SLOTS / 2, fineSlot(g));
    }

    /**
     * Encodes a gain (>= 1) or a toe (-F) into the TR radius for tm:3; identity (slot 5) leaves
     * {@code baseRadius} unchanged. A gain below 1 is identity here (tm:3 has no darkening).
     */
    public static float encodeRadius3(float baseRadius, float g) {
        int slot = slot3(g);
        if (baseRadius <= 42f || slot == GAIN_SLOTS / 2) return baseRadius;
        float frac = GAIN_BAND_LO + slot * (GAIN_BAND_SPAN / GAIN_SLOTS);
        float encoded = (float) Math.floor(baseRadius) + frac;
        return encoded <= baseRadius + 0.75f ? encoded : encoded - 1f;
    }

    /** Decodes a TR radius as the tm:3 compositor: a gain (slots 5..10), -F (slots 0..4), 1 outside the band. */
    public static float decodeRadius3(float ry) {
        if (ry <= 40f) return 1f;
        float frac = ry - (float) Math.floor(ry);
        if (frac < 0.22f || frac > 0.90f) return 1f;
        float u = Math.max(0f, Math.min(1f, (frac - GAIN_BAND_LO) / GAIN_BAND_SPAN));
        int k = (int) Math.floor(u * GAIN_SLOTS + 0.5f);
        if (k < TOE_SLOTS) return -toeFloor(k);
        return (float) Math.pow(2.0, FINE_LOG2_MIN + FINE_LOG2_SPAN * u);
    }

    /** Smooth temporal step between frames so quantized gain changes never jump abruptly. */
    public static float stepGain(float current, float target) {
        if (!Float.isFinite(target)) return current;
        if (!Float.isFinite(current) || current <= 0f) return target;
        if (Math.abs(target - current) < 0.02f) return target;
        return current + (target - current) * 0.25f;
    }

    /**
     * Extracts linear WCAG {@code [yLow (p5), yHigh (p95), yMean]} from a {@link ToneGrid.Region}.
     * Uses the region's colour ratio to account for saturated hues (green/cyan/yellow/blue) without
     * gamma underestimation, and clamps 8-bit saturated samples conservatively.
     */
    public static float[] regionLinearStats(ToneGrid.Region region, boolean p3) {
        if (region == null) return null;
        float[] w = p3 ? WP3 : W709;
        float yMean = luminance(w, srgbToLinear(region.r), srgbToLinear(region.g), srgbToLinear(region.b));
        float yLow = srgbToLinear(region.quantile(0.05f));
        float yHigh = srgbToLinear(region.quantile(0.95f));
        // If chromaticity shifts linear luminance relative to sRGB code luma, scale quantiles coherently.
        float sMean = srgbToLinear(region.mean);
        if (sMean > 1e-4f && yMean > 1e-4f) {
            float ratio = Math.max(0.5f, Math.min(2.0f, yMean / sMean));
            yLow = Math.max(0f, Math.min(1f, yLow * ratio));
            yHigh = Math.max(0f, Math.min(1f, yHigh * ratio));
        }
        if (yLow > yHigh) { float t = yLow; yLow = yHigh; yHigh = t; }
        return new float[]{yLow, yHigh, yMean};
    }

    /**
     * Whole-card translucent fallback tint for optics 29 (before optics 30 is active). Never draws
     * text-line blobs: applies only a minimal uniform card tint when {@code gain} deviates from 1.
     */
    public static int fallbackTintArgb(boolean lightInk, float gain) {
        if (!Float.isFinite(gain) || Math.abs(gain - 1f) < 0.06f) return 0;
        if (lightInk && gain < 1f) {
            // Darken smoothly: alpha = 1 - sqrt(gain) capped at 0.42 so glass stays translucent.
            float a = Math.max(0f, Math.min(0.42f, (1f - (float) Math.sqrt(Math.max(0.05f, gain))) * 0.85f));
            return (Math.round(a * 255f) << 24);
        }
        if (!lightInk && gain > 1f) {
            // Subtle light veil only on dark islands; capped at 0.24 so cards never look milky.
            float a = Math.max(0f, Math.min(0.24f, ((gain - 1f) / Math.max(1f, gain)) * 0.42f));
            return (Math.round(a * 255f) << 24) | 0x00ffffff;
        }
        return 0;
    }
}
