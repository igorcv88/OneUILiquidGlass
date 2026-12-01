package io.github.igorcv88.oneuiliquidglass.clock;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

/**
 * Liquid glass over the OEM glyph. The OEM draw supplies coverage and antialiasing; this shader
 * supplies what is seen through it.
 *
 * <p>Optics adapted from the module's {@code LiquidGlassShader.REFRACT_SOURCE} to a glyph field:
 * the outline is a quarter-circle bevel whose width follows the glyph's own stroke (median ridge of
 * the distance field), the backdrop (already blurred once over the whole wallpaper, so body, bevel
 * and periphery share one field) is displaced by the Snell shift of that bevel along the local
 * inward normal, with a small per-channel dispersion. Light comes from the screen's upper left in
 * screen space, so it stays put when a vertical clock rotates its glyphs: a lit rim and Fresnel lift
 * on the facing side, a faint cool rim and thickness shadow opposite, scaled by the transmitted
 * luminance so dark and light wallpapers both read.</p>
 */
final class GlyphGlass {
    /**
     * Material profile. The refraction amplitude (local pixels at the bevel's steepest point) is
     * independent of the bevel width, and the specular rim has its own width: a wide bevel no longer
     * implies a tall, tube-like body.
     */
    record Profile(String name, float bevelRatio, float bevelMin, float bevelMax, float amplitude, float rimWidth,
            float rim, float cool, float fresnel, float shade, float saturation, float blurSigma, float lift,
            float ior, float dispersion, float lightAngle, float adapt, float inner, float intensity) {
        /** Calibration variant: the optical terms of the board, everything else at the defaults. */
        static Profile variant(String name, float bevelRatio, float bevelMin, float bevelMax, float amplitude,
                float rimWidth, float rim, float cool, float fresnel, float shade, float saturation, float blurSigma,
                float lift) {
            return new Profile(name, bevelRatio, bevelMin, bevelMax, amplitude, rimWidth, rim, cool, fresnel, shade,
                    saturation, blurSigma, lift, 1.5f, .06f, 236f, .30f, .22f, 1f);
        }

        /** The owner's parameters (ClockSettings keys), each falling back to its default. */
        static Profile of(java.util.Map<String, Double> v) {
            return new Profile("owner", f(v, io.github.igorcv88.oneuiliquidglass.config.ClockSettings.BEVEL_RATIO),
                    f(v, "clock.bevel.min"), f(v, "clock.bevel.max"), f(v, "clock.refract.amplitude"),
                    f(v, "clock.rim.width"), f(v, "clock.rim.key"), f(v, "clock.rim.back"), f(v, "clock.rim.fresnel"),
                    f(v, "clock.body.shade"), f(v, "clock.body.saturation"), f(v, "clock.body.blur"),
                    f(v, "clock.body.lift"), f(v, "clock.refract.ior"), f(v, "clock.refract.dispersion"),
                    f(v, "clock.light.angle"), f(v, "clock.light.adapt"), f(v, "clock.rim.inner"),
                    f(v, "clock.light.intensity"));
        }

        private static float f(java.util.Map<String, Double> v, String key) {
            Double d = v.get(key);
            return d == null ? (float) io.github.igorcv88.oneuiliquidglass.config.ClockSettings.param(key).def()
                    : d.floatValue();
        }
    }

    /**
     * Clock profile, eighth round: a flat slab with a narrow bevel, clean transmission and a thin
     * rim (variant "B" of docs/clock/renders/round8). Values are calibration results on host
     * renders, not Apple constants.
     */
    static final Profile CLOCK = Profile.of(java.util.Map.of());
    /** Calibration variants rendered against CLOCK on identical backgrounds (round 8 boards). */
    static final Profile VARIANT_A = Profile.variant("flat-a", .25f, 1.2f, 10f, 4f, 1.4f, .22f, .12f, .03f, .02f,
            1.03f, 1.5f, .04f);
    static final Profile VARIANT_B = Profile.variant("flat-b", .30f, 1.2f, 12f, 5f, 1.6f, .30f, .16f, .045f, .03f,
            1.04f, 2.2f, .06f);
    static final Profile VARIANT_C = Profile.variant("flat-c", .40f, 1.2f, 14f, 7f, 2.0f, .35f, .20f, .06f, .05f,
            1.05f, 3.0f, .10f);
    static final float BEVEL_RATIO = CLOCK.bevelRatio(), BEVEL_MIN = CLOCK.bevelMin(), BEVEL_MAX = CLOCK.bevelMax();
    /** Refraction amplitude in local pixels (decoupled from the bevel width). */
    static final float REFRACTION_GAIN = CLOCK.amplitude();
    static final float IOR = CLOCK.ior();
    static final float DISPERSION = CLOCK.dispersion();
    private static final String SOURCE = """
            uniform shader backdrop;
            uniform shader contour;
            uniform shader thickness;
            uniform float2 origin;
            uniform float rasterScale;
            uniform float range;
            uniform float2 axisX;
            uniform float2 axisY;
            uniform float2 screenOrigin;
            uniform float2 surfaceOrigin;
            uniform float2 wallpaperScale;
            uniform float bevelRatio;
            uniform float bevelMin;
            uniform float bevelMax;
            uniform float gain;
            uniform float shapeNorm;
            uniform float foldLimit;
            uniform float ior;
            uniform float dispersion;
            uniform float lit;
            uniform float rimWidth;
            uniform float4 weights;   // rim, cool, fresnel, shade
            uniform float saturation;
            uniform float lift;
            uniform float2 lightDir;
            uniform float adaptRange;
            uniform float innerLine;
            uniform float rimOnly;

            float shiftAt(float depth, float b) {
                if (depth >= b || b <= 0.0) return 0.0;
                float u = 1.0 - depth / b;
                float s = sqrt(max(1.0 - u * u, 0.0004));
                float t1 = atan(u / s);
                float t2 = asin(clamp(sin(t1) / ior, -1.0, 1.0));
                return b * s * tan(t1 - t2);
            }

            half3 sampleAt(float2 local) {
                float2 screen = screenOrigin + axisX * local.x + axisY * local.y;
                return backdrop.eval((screen - surfaceOrigin) * wallpaperScale).rgb;
            }

            half4 main(float2 p) {
                float2 uv = (p - origin) * rasterScale;
                half4 field = contour.eval(uv);
                float depth = float(field.r) * float(field.r) * range / rasterScale;  // sqrt-encoded
                // Local half stroke -> local bevel: narrow strokes get a narrow bevel.
                float halfWidth = float(thickness.eval(uv).r) * range / rasterScale;
                float b = clamp(halfWidth * bevelRatio, bevelMin, bevelMax);
                float2 inward = float2(field.g, field.b) * 2.0 - 1.0;
                float nl = length(inward);
                inward = nl > 0.05 ? inward / nl : float2(0.0);
                if (rimOnly > 0.5) {
                    // Route B: Samsung's path blur is the body; only the light of the profile is
                    // drawn, premultiplied (no refraction, no fill, no backdrop sample).
                    half4 lt = thickness.eval(uv);
                    float2 sm = float2(lt.g, lt.b) * 2.0 - 1.0;
                    float sml = length(sm);
                    sm = sml > 0.05 ? sm / sml : inward;
                    float2 outw = -(axisX * sm.x + axisY * sm.y);
                    float owl = length(outw);
                    outw = owl > 0.0001 ? outw / owl : float2(0.0);
                    float fc = dot(outw, lightDir);
                    float bd = 1.0 - smoothstep(0.0, max(b, 1.0), depth);
                    float ed = 1.0 - smoothstep(0.6 * rimWidth, 1.4 * rimWidth, depth);
                    float k = smoothstep(-0.35, 1.0, fc), bk = smoothstep(-0.35, 1.0, -fc);
                    float light = (k * k * ed * weights.x + bk * ed * weights.y + ed * ed * weights.z) * lit;
                    float shadeA = bk * bd * (1.0 - bd) * weights.w * lit;
                    float a = clamp(light + shadeA + lift * lit, 0.0, 1.0);
                    return half4(half3(clamp(light + lift * lit, 0.0, 1.0)), half(a));
                }
                // Normalised Snell profile: shape from the bevel, amplitude from the profile.
                // Fold guard: on a narrow bevel the amplitude is capped so the sample point still moves
                // monotonically with depth (no mirrored fold on thin strokes).
                float amp = min(gain, foldLimit * b);
                float s = shiftAt(depth, b) / max(b * shapeNorm, 0.0001) * amp;
                half3 c = half3(sampleAt(p + inward * (s * (1.0 - dispersion))).r,
                                sampleAt(p + inward * s).g,
                                sampleAt(p + inward * (s * (1.0 + dispersion))).b);
                if (lit <= 0.0) return half4(c, 1.0);
                half3 linear = toLinearSrgb(c);
                float luma = dot(float3(linear), float3(0.2126, 0.7152, 0.0722));

                // Lighting uses its own low-pass normal (thickness.gb), so stroke-level curvature
                // shades the rim while raster noise in the refraction normal does not.
                half4 local = thickness.eval(uv);
                float2 smooth = float2(local.g, local.b) * 2.0 - 1.0;
                float sl = length(smooth);
                smooth = sl > 0.05 ? smooth / sl : inward;
                // Screen-space outward normal; light from the upper left in display space.
                float2 outward = -(axisX * smooth.x + axisY * smooth.y);
                float ol = length(outward);
                outward = ol > 0.0001 ? outward / ol : float2(0.0);
                float facing = dot(outward, lightDir);
                float band = 1.0 - smoothstep(0.0, max(b, 1.0), depth);
                // Specular rim: its own narrow width, independent of the refracting bevel; a flat top
                // over the first ~0.6 width so every contour pixel reaches it (crisp, unaliased line).
                float edge = 1.0 - smoothstep(0.6 * rimWidth, 1.4 * rimWidth, depth);
                // Local adaptation from a fixed, normal-independent footprint around the pixel: the
                // backdrop is already blurred, so this is a continuous low-frequency luminance.
                float r = b + 6.0;
                float3 around = (float3(toLinearSrgb(sampleAt(p + float2(r, r))))
                        + float3(toLinearSrgb(sampleAt(p + float2(-r, r))))
                        + float3(toLinearSrgb(sampleAt(p + float2(r, -r))))
                        + float3(toLinearSrgb(sampleAt(p + float2(-r, -r))))) * 0.25;
                float ambient = dot(around, float3(0.2126, 0.7152, 0.0722));
                float adapt = mix(1.0 + adaptRange, 1.0 - adaptRange, clamp(ambient, 0.0, 1.0));
                float key = smoothstep(-0.35, 1.0, facing);
                float back = smoothstep(-0.35, 1.0, -facing);
                float rim = key * key * edge * weights.x * adapt;
                float cool = back * edge * weights.y * adapt;
                float fresnel = edge * edge * weights.z;
                float shade = back * band * (1.0 - band) * weights.w;

                // Clean transmission: no additive veil (blacks stay black), a slight gain and saturation.
                half l = half(luma);
                linear = mix(half3(l), linear, half(1.0 + (saturation - 1.0) * lit));
                // Adaptive inner line just inside the rim: on a bright backdrop the glass edge reads by
                // a faint darker line (legibility on light wallpapers); it fades out on dark ones.
                float inner = smoothstep(0.8 * rimWidth, 1.6 * rimWidth, depth)
                        * (1.0 - smoothstep(1.6 * rimWidth, 3.2 * rimWidth, depth));
                float darken = inner * innerLine * ambient * ambient;
                linear = linear * half((1.0 - shade * lit - darken * lit) * (1.0 + 0.03 * lit));
                // Second specular on the edges facing away from the light (both sides of a glass edge
                // catch light), neutral white like the key rim.
                linear += half3((rim + fresnel) * lit) * half3(1.0, 0.995, 0.985)
                        + half3(cool * lit) * half3(0.97, 0.985, 1.0);
                // Slight milky lift toward white in display (perceptual) space: the reference glass
                // reads a little lighter than its backdrop; a black backdrop rises by `lift` only.
                half3 shown = fromLinearSrgb(clamp(linear, 0.0, 1.0));
                return half4(mix(shown, half3(1.0), half(lift * lit)), 1.0);
            }
            """;
    static final int MAX_DIMENSION = 256;

    record Geometry(Bitmap distance, Bitmap thickness, float left, float top, float scale, float halfStroke) {
        /** Bevel in local (glyph) pixels. */
        float bevel() {
            return Math.max(BEVEL_MIN, Math.min(BEVEL_MAX, halfStroke * BEVEL_RATIO));
        }
    }

    /**
     * Glass with no contour: every pixel is deeper than any bevel, so there is no displacement and
     * no rim. Drawn while a new glyph's field is computed, so a changed digit stays glass (flat)
     * instead of switching to the solid native material; no other glyph's field is reused.
     */
    static Geometry flat() {
        Bitmap distance = Bitmap.createBitmap(new int[] {0xffff8080}, 1, 1, Bitmap.Config.ARGB_8888);
        Bitmap thickness = Bitmap.createBitmap(new int[] {0xff008080}, 1, 1, Bitmap.Config.ARGB_8888);
        return new Geometry(distance, thickness, 0f, 0f, 1f, 0f);
    }

    static Geometry rasterize(Path outline) {
        RectF box = new RectF();
        outline.computeBounds(box, true);
        if (box.isEmpty() || !Float.isFinite(box.width()) || !Float.isFinite(box.height())) return null;
        float scale = Math.min(1f, (MAX_DIMENSION - 4f) / Math.max(box.width(), box.height()));
        int w = (int) Math.ceil(box.width() * scale) + 4;
        int h = (int) Math.ceil(box.height() * scale) + 4;
        float left = box.left - 2f / scale;
        float top = box.top - 2f / scale;
        Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(scale, scale);
        canvas.translate(-left, -top);
        canvas.drawPath(outline, new Paint(Paint.ANTI_ALIAS_FLAG));
        int[] pixels = new int[w * h];
        image.getPixels(pixels, 0, w, 0, 0, w, h);
        float[] signed = ContourDistance.signed(pixels, w, h);
        float[] field = signed.clone();
        for (int i = 0; i < field.length; i++) field[i] = Math.max(0f, field[i]);
        float half = ContourDistance.halfStroke(field, w, h) / scale;  // local px
        float[] local = ContourDistance.thickness(field, w, h);
        int[] thick = ContourDistance.encodeLighting(signed, local, w, h);
        Bitmap thickness = Bitmap.createBitmap(thick, w, h, Bitmap.Config.ARGB_8888);
        image.setPixels(ContourDistance.encode(signed, w, h), 0, w, 0, 0, w, h);
        return new Geometry(image, thickness, left, top, scale, half);
    }

    static RuntimeShader create(Geometry geometry, Bitmap wallpaper, int width, int height) {
        return create(geometry, wallpaper, width, height, REFRACTION_GAIN, 1f);
    }

    static RuntimeShader create(Geometry geometry, Bitmap wallpaper, int width, int height, float gain, float lit) {
        return create(CLOCK, geometry, wallpaper, width, height, gain, lit);
    }

    /**
     * {@code gain} 0 removes refraction; {@code lit} 0 removes every styling term, leaving the
     * transmitted backdrop exactly (used to verify the projection pixel by pixel).
     */
    static RuntimeShader create(Profile profile, Geometry geometry, Bitmap wallpaper, int width, int height,
            float gain, float lit) {
        RuntimeShader shader = new RuntimeShader(SOURCE);
        BitmapShader contour = new BitmapShader(geometry.distance(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        contour.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        shader.setInputBuffer("contour", contour);
        BitmapShader local = new BitmapShader(geometry.thickness(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        local.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        shader.setInputBuffer("thickness", local);
        BitmapShader screen = new BitmapShader(wallpaper, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        screen.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        shader.setInputShader("backdrop", screen);
        shader.setFloatUniform("origin", geometry.left(), geometry.top());
        shader.setFloatUniform("rasterScale", geometry.scale());
        shader.setFloatUniform("range", ContourDistance.RANGE);
        shader.setFloatUniform("wallpaperScale", wallpaper.getWidth() / (float) width,
                wallpaper.getHeight() / (float) height);
        shader.setFloatUniform("bevelRatio", profile.bevelRatio());
        shader.setFloatUniform("bevelMin", profile.bevelMin());
        shader.setFloatUniform("bevelMax", profile.bevelMax());
        shader.setFloatUniform("gain", gain);
        float[] shape = shape(profile.ior());
        shader.setFloatUniform("shapeNorm", shape[0]);
        shader.setFloatUniform("foldLimit", shape[1]);
        double angle = Math.toRadians(profile.lightAngle());
        shader.setFloatUniform("lightDir", (float) Math.cos(angle), (float) Math.sin(angle));
        shader.setFloatUniform("adaptRange", profile.adapt());
        shader.setFloatUniform("innerLine", profile.inner());
        shader.setFloatUniform("rimOnly", 0f);
        shader.setFloatUniform("rimWidth", profile.rimWidth());
        shader.setFloatUniform("weights", profile.rim(), profile.cool(), profile.fresnel(), profile.shade());
        shader.setFloatUniform("saturation", profile.saturation());
        shader.setFloatUniform("lift", profile.lift());
        shader.setFloatUniform("ior", profile.ior());
        shader.setFloatUniform("dispersion", profile.dispersion());
        shader.setFloatUniform("lit", lit);
        return shader;
    }

    private static Bitmap blank;

    /**
     * Route B: the profile's light only, premultiplied, over a body drawn by Samsung's path blur.
     * No backdrop is sampled (a 1x1 placeholder satisfies the input).
     */
    static synchronized RuntimeShader rimOnly(Profile profile, Geometry geometry) {
        if (blank == null) blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        RuntimeShader shader = create(profile, geometry, blank, 1, 1, 0f, profile.intensity());
        shader.setFloatUniform("rimOnly", 1f);
        return shader;
    }

    static boolean position(RuntimeShader shader, Matrix localToScreen, float[] values) {
        return position(shader, localToScreen, 0, 0, values);
    }

    /**
     * {@code localToScreen}: glyph-local to display pixels; {@code surfaceLeft/Top}: display position
     * of the wallpaper surface origin. Texture = (display - surface origin) * texture/surface scale.
     */
    static boolean position(RuntimeShader shader, Matrix localToScreen, int surfaceLeft, int surfaceTop,
            float[] values) {
        localToScreen.getValues(values);
        for (float value : values) if (!Float.isFinite(value)) return false;
        if (values[6] != 0f || values[7] != 0f || values[8] != 1f) return false;
        shader.setFloatUniform("screenOrigin", values[2], values[5]);
        shader.setFloatUniform("surfaceOrigin", surfaceLeft, surfaceTop);
        shader.setFloatUniform("axisX", values[0], values[3]);
        shader.setFloatUniform("axisY", values[1], values[4]);
        return true;
    }

    /** Snell shift of a quarter-circle bevel of width 1 (shape only). */
    static double unitShift(double depth) {
        return unitShift(depth, IOR);
    }

    static double unitShift(double depth, double ior) {
        if (depth >= 1.0) return 0.0;
        double u = 1.0 - depth;
        double s = Math.sqrt(Math.max(1.0 - u * u, .0004));
        double t1 = Math.atan(u / s);
        double t2 = Math.asin(Math.max(-1, Math.min(1, Math.sin(t1) / ior)));
        return s * Math.tan(t1 - t2);
    }

    private static final java.util.Map<Float, float[]> SHAPES = new java.util.concurrent.ConcurrentHashMap<>();

    /** {peak of the unit shift, fold limit} for an index of refraction (cached). */
    static float[] shape(float ior) {
        return SHAPES.computeIfAbsent(ior, k -> {
            double peak = 0, slope = 0;
            int n = 4000;
            for (int i = 0; i <= n; i++) {
                peak = Math.max(peak, unitShift(i / (double) n, k));
                if (i > 0) slope = Math.max(slope, (unitShift((i - 1) / (double) n, k) - unitShift(i / (double) n, k)) * n);
            }
            return new float[] {(float) peak, (float) (.9 * peak / Math.max(slope, 1e-9))};
        });
    }

    /** Peak of {@link #unitShift}: the shader divides by it, so {@code gain} is the peak displacement. */
    static final float SHAPE_NORM = shape(IOR)[0];
    /**
     * Largest amplitude per bevel pixel that keeps d(shift)/d(depth) above -0.9: beyond it the
     * displaced sample would fold back on itself.
     */
    static final float FOLD_LIMIT = shape(IOR)[1];

    static float amplitude(float gain, float bevel) {
        return Math.min(gain, FOLD_LIMIT * bevel);
    }

    /** Host model of the shader's displacement, in local pixels (for field tests). */
    static float shift(float depth, float bevel) {
        return shift(depth, bevel, REFRACTION_GAIN);
    }

    static float shift(float depth, float bevel, float gain) {
        if (depth >= bevel || bevel <= 0f) return 0f;
        return (float) (unitShift(depth / bevel) / SHAPE_NORM * amplitude(gain, bevel));
    }

    private GlyphGlass() {}
}
