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

/** Glyph-space distance feeds the lens. The OEM glyph draw supplies coverage and antialiasing. */
final class GlyphGlass {
    static final float REFRACTION_PIXELS = .55f;
    static final float BLUR_RADIUS_PIXELS = 3f;
    private static final String SOURCE = """
            uniform shader backdrop;
            uniform shader contour;
            uniform float2 origin;
            uniform float rasterScale;
            uniform float2 axisX;
            uniform float2 axisY;
            uniform float2 screenOrigin;
            uniform float2 wallpaperScale;
            uniform float refractionPixels;
            uniform float blurRadius;

            float distanceAt(float2 p) { return contour.eval(p).r * 16.0; }

            half4 sampleAt(float2 screenPoint) {
                return backdrop.eval(screenPoint * wallpaperScale);
            }

            half4 blurAt(float2 p) {
                // The same kernel samples both the bevel and the body, in wallpaper space.
                float r = blurRadius;
                half4 sum = sampleAt(p) * 0.25;
                sum += (sampleAt(p + float2(r, 0.0)) + sampleAt(p - float2(r, 0.0))
                      + sampleAt(p + float2(0.0, r)) + sampleAt(p - float2(0.0, r))) * 0.125;
                sum += (sampleAt(p + float2(r, r)) + sampleAt(p - float2(r, r))
                      + sampleAt(p + float2(-r, r)) + sampleAt(p + float2(r, -r))) * 0.0625;
                return sum;
            }

            half4 main(float2 p) {
                float2 uv = (p - origin) * rasterScale;
                float d = distanceAt(uv);
                float2 gradient = 0.5 * float2(
                        distanceAt(uv + float2(1.0, 0.0)) - distanceAt(uv - float2(1.0, 0.0)),
                        distanceAt(uv + float2(0.0, 1.0)) - distanceAt(uv - float2(0.0, 1.0)));
                // Bounded vector fades at medial-axis cancellations and at either band junction.
                float band = smoothstep(0.0, 1.75, d) * (1.0 - smoothstep(2.0, 7.0, d));
                float2 shift = gradient * (refractionPixels * band / max(1.0, length(gradient)));
                float2 q = p + shift;
                float2 screen = screenOrigin + axisX * q.x + axisY * q.y;
                half3 transmitted = blurAt(screen).rgb;
                half3 transmission = toLinearSrgb(transmitted);
                float rim = (1.0 - smoothstep(0.15, 3.0, d))
                        * clamp(dot(gradient, float2(-0.48, -0.86)), -0.6, 0.85);
                float luma = dot(transmission, half3(0.2126, 0.7152, 0.0722));
                transmission = mix(transmission, half3(0.28), 0.10);
                transmission += half3(rim * (0.13 + 0.17 * luma));
                return half4(fromLinearSrgb(clamp(transmission, 0.0, 1.0)), 1.0);
            }
            """;
    static final int MAX_DIMENSION = 256;

    record Geometry(Bitmap distance, float left, float top, float scale) {}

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
        ContourDistance.encode(pixels, w, h);
        image.setPixels(pixels, 0, w, 0, 0, w, h);
        return new Geometry(image, left, top, scale);
    }

    static RuntimeShader create(Geometry geometry, Bitmap wallpaper, int width, int height) {
        RuntimeShader shader = new RuntimeShader(SOURCE);
        BitmapShader contour = new BitmapShader(geometry.distance(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        contour.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        shader.setInputBuffer("contour", contour);
        BitmapShader screen = new BitmapShader(wallpaper, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        screen.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        shader.setInputShader("backdrop", screen);
        shader.setFloatUniform("refractionPixels", REFRACTION_PIXELS);
        shader.setFloatUniform("blurRadius", BLUR_RADIUS_PIXELS);
        shader.setFloatUniform("origin", geometry.left(), geometry.top());
        shader.setFloatUniform("rasterScale", geometry.scale());
        shader.setFloatUniform("wallpaperScale", wallpaper.getWidth() / (float) width,
                wallpaper.getHeight() / (float) height);
        return shader;
    }

    static boolean position(RuntimeShader shader, Matrix localToScreen, float[] values) {
        localToScreen.getValues(values);
        for (float value : values) if (!Float.isFinite(value)) return false;
        if (values[6] != 0f || values[7] != 0f || values[8] != 1f) return false;
        shader.setFloatUniform("screenOrigin", values[2], values[5]);
        shader.setFloatUniform("axisX", values[0], values[3]);
        shader.setFloatUniform("axisY", values[1], values[4]);
        return true;
    }

    private GlyphGlass() {}
}
