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
    /** Bevel width as a fraction of the half stroke; clamped in local pixels. */
    static final float BEVEL_RATIO = .72f, BEVEL_MIN = 1.5f, BEVEL_MAX = 30f;
    /** Gain over the physical Snell shift (ior 1.5) of the bevel. */
    static final float REFRACTION_GAIN = 2.2f;
    static final float IOR = 1.5f;
    static final float DISPERSION = .08f;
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
            uniform float ior;
            uniform float dispersion;
            uniform float lit;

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
                float depth = float(field.r) * range / rasterScale;
                // Local half stroke -> local bevel: narrow strokes get a narrow bevel.
                float halfWidth = float(thickness.eval(uv).r) * range / rasterScale;
                float b = clamp(halfWidth * bevelRatio, bevelMin, bevelMax);
                float2 inward = float2(field.g, field.b) * 2.0 - 1.0;
                float nl = length(inward);
                inward = nl > 0.05 ? inward / nl : float2(0.0);
                float s = shiftAt(depth, b) * gain;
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
                float facing = dot(outward, normalize(float2(-0.55, -0.83)));
                float band = 1.0 - smoothstep(0.0, max(b, 1.0), depth);
                // Local adaptation from a fixed, normal-independent footprint around the pixel: the
                // backdrop is already blurred, so this is a continuous low-frequency luminance.
                float r = b + 6.0;
                float3 around = (float3(toLinearSrgb(sampleAt(p + float2(r, r))))
                        + float3(toLinearSrgb(sampleAt(p + float2(-r, r))))
                        + float3(toLinearSrgb(sampleAt(p + float2(r, -r))))
                        + float3(toLinearSrgb(sampleAt(p + float2(-r, -r))))) * 0.25;
                float ambient = dot(around, float3(0.2126, 0.7152, 0.0722));
                float adapt = mix(1.30, 0.70, clamp(ambient, 0.0, 1.0));
                float key = smoothstep(-0.25, 1.0, facing);
                float back = smoothstep(-0.25, 1.0, -facing);
                float rim = key * key * band * band * 0.50 * adapt;
                float cool = back * band * band * 0.12 * adapt;
                float fresnel = band * band * band * 0.08;
                float shade = back * band * (1.0 - band) * 0.20;

                // Clean transmission: no additive veil (blacks stay black), a slight gain and saturation.
                half l = half(luma);
                linear = mix(half3(l), linear, half(1.0 + 0.08 * lit));
                linear = linear * half((1.0 - shade * lit) * (1.0 + 0.05 * lit));
                linear += half3((rim + fresnel) * lit) * half3(1.0, 0.995, 0.985)
                        + half3(cool * lit) * half3(0.92, 0.97, 1.0);
                return half4(fromLinearSrgb(clamp(linear, 0.0, 1.0)), 1.0);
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
        float half = ContourDistance.halfStroke(field, w, h) / scale;
        float[] local = ContourDistance.thickness(field, w, h);
        int[] thick = ContourDistance.encodeLighting(signed, local, w, h);
        Bitmap thickness = Bitmap.createBitmap(thick, w, h, Bitmap.Config.ARGB_8888);
        image.setPixels(ContourDistance.encode(signed, w, h), 0, w, 0, 0, w, h);
        return new Geometry(image, thickness, left, top, scale, half);
    }

    static RuntimeShader create(Geometry geometry, Bitmap wallpaper, int width, int height) {
        return create(geometry, wallpaper, width, height, REFRACTION_GAIN, 1f);
    }

    /**
     * {@code gain} 0 removes refraction; {@code lit} 0 removes every styling term, leaving the
     * transmitted backdrop exactly (used to verify the projection pixel by pixel).
     */
    static RuntimeShader create(Geometry geometry, Bitmap wallpaper, int width, int height, float gain, float lit) {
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
        shader.setFloatUniform("bevelRatio", BEVEL_RATIO);
        shader.setFloatUniform("bevelMin", BEVEL_MIN);
        shader.setFloatUniform("bevelMax", BEVEL_MAX);
        shader.setFloatUniform("gain", gain);
        shader.setFloatUniform("ior", IOR);
        shader.setFloatUniform("dispersion", DISPERSION);
        shader.setFloatUniform("lit", lit);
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

    /** Host model of the shader's displacement, in local pixels (for field tests). */
    static float shift(float depth, float bevel) {
        if (depth >= bevel || bevel <= 0f) return 0f;
        double u = 1.0 - depth / bevel;
        double s = Math.sqrt(Math.max(1.0 - u * u, .0004));
        double t1 = Math.atan(u / s);
        double t2 = Math.asin(Math.max(-1, Math.min(1, Math.sin(t1) / IOR)));
        return (float) (bevel * s * Math.tan(t1 - t2) * REFRACTION_GAIN);
    }

    private GlyphGlass() {}
}
