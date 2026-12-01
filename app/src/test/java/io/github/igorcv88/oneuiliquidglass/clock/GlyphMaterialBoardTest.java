package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Typeface;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * Isolated material renders (host Skia through hwui) and the rim continuity measure. With
 * OULG_RENDER_DIR set, the boards are written as PNG for the before/after comparison.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlyphMaterialBoardTest {
    private static final int W = 640, H = 420;

    interface Pattern { int at(int x, int y); }

    static Bitmap wallpaper(Pattern p) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        int[] px = new int[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) px[y * W + x] = p.at(x, y);
        b.setPixels(px, 0, W, 0, 0, W, H);
        return b;
    }

    static final Pattern UNIFORM = (x, y) -> Color.rgb(118, 122, 128);
    static final Pattern DETAIL = (x, y) -> ((x / 6 + y / 6) % 2 == 0) ? Color.rgb(235, 235, 235)
            : ((x / 18) % 2 == 0 ? Color.rgb(20, 60, 160) : Color.rgb(200, 50, 30));
    static final Pattern LIGHT = (x, y) -> Color.rgb(226 - y / 20, 230 - y / 24, 236);
    static final Pattern DARK = (x, y) -> Color.rgb(14 + x / 40, 18, 34 + y / 30);
    static final Pattern COMPLEX = (x, y) -> {
        double v = Math.sin(x * .045) * Math.cos(y * .031) + .5 * Math.sin((x + y) * .11);
        int r = (int) (128 + 90 * Math.sin(v * 2.1)), g = (int) (128 + 80 * Math.sin(v * 1.3 + 1)),
                b = (int) (128 + 100 * Math.cos(v * 1.7));
        return Color.rgb(clamp(r), clamp(g), clamp(b));
    };

    static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    static Typeface font() {
        File file = new File("src/main/resources/oulg/clock/oulg_adaptive_clock.ttf");
        return file.exists() ? new Typeface.Builder(file).build() : Typeface.DEFAULT_BOLD;
    }

    static Path digits(String text, float size) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(font());
        paint.setTextSize(size);
        Path path = new Path();
        paint.getTextPath(text, 0, text.length(), 0, 0, path);
        RectF box = new RectF();
        path.computeBounds(box, true);
        path.offset(-box.left, -box.top);
        return path;
    }

    /** Draw {@code local} as glass with its local origin at (ox, oy) scaled by s. */
    static Bitmap glass(Bitmap wallpaper, Path local, float ox, float oy, float s, float gain, float lit) {
        GlyphGlass.Geometry geometry = GlyphGlass.rasterize(local);
        RuntimeShader shader = GlyphGlass.create(geometry, wallpaper, W, H, gain, lit);
        Matrix toScreen = new Matrix();
        toScreen.setScale(s, s);
        toScreen.postTranslate(ox, oy);
        assertTrue(GlyphGlass.position(shader, toScreen, new float[9]));
        return HardwareRender.render(W, H, c -> {
            c.drawBitmap(wallpaper, 0, 0, null);
            c.translate(ox, oy);
            c.scale(s, s);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(shader);
            c.drawPath(local, p);
        });
    }

    static void save(String name, Bitmap bitmap) throws Exception {
        String dir = System.getenv("OULG_RENDER_DIR");
        if (dir == null) return;
        new File(dir).mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** 2x nearest-neighbour crop, so rim facets are visible in the board. */
    static Bitmap zoom(Bitmap source, int x, int y, int w, int h) {
        Bitmap crop = Bitmap.createBitmap(source, x, y, w, h);
        return Bitmap.createScaledBitmap(crop, w * 2, h * 2, false);
    }

    @Test public void boards() throws Exception {
        Path eight = digits("08", 330);
        Bitmap lighting = glass(wallpaper(UNIFORM), eight, 60, 40, 1f, 0f, 1f);
        save("lighting-uniform.png", lighting);
        save("lighting-uniform-zoom.png", zoom(lighting, 60, 30, 260, 200));
        save("refraction-detail.png", glass(wallpaper(DETAIL), eight, 60, 40, 1f, GlyphGlass.REFRACTION_GAIN, 0f));
        save("full-light.png", glass(wallpaper(LIGHT), eight, 60, 40, 1f, GlyphGlass.REFRACTION_GAIN, 1f));
        save("full-dark.png", glass(wallpaper(DARK), eight, 60, 40, 1f, GlyphGlass.REFRACTION_GAIN, 1f));
        save("full-complex.png", glass(wallpaper(COMPLEX), eight, 60, 40, 1f, GlyphGlass.REFRACTION_GAIN, 1f));
        // Translation (sub-pixel and whole) and expansion: the contour must not shimmer.
        Path one = digits("2", 250);
        Bitmap board = Bitmap.createBitmap(W * 2, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(board);
        float[][] steps = {{40, 60, 1f}, {40.5f, 60.5f, 1f}, {47.3f, 63.8f, 1f}, {40, 60, 1.15f}};
        for (int i = 0; i < steps.length; i++) {
            Bitmap frame = glass(wallpaper(COMPLEX), one, steps[i][0], steps[i][1], steps[i][2],
                    GlyphGlass.REFRACTION_GAIN, 1f);
            c.drawBitmap(Bitmap.createBitmap(frame, 0, 0, 320, H), i * 320, 0, null);
        }
        save("motion-translate-expand.png", board);
    }

    /**
     * Rim continuity on an analytic ring over a uniform backdrop, lighting only: the luminance along
     * a circle just inside the outer contour must vary smoothly with the angle (no facets).
     */
    @Test public void rimLuminanceIsContinuousAlongTheContour() {
        float cx = 320, cy = 210, outer = 150, inner = 60;
        Path ring = new Path();
        ring.setFillType(Path.FillType.EVEN_ODD);
        ring.addCircle(outer, outer, outer, Path.Direction.CW);
        ring.addCircle(outer, outer, inner, Path.Direction.CW);
        Bitmap out = glass(wallpaper(UNIFORM), ring, cx - outer, cy - outer, 1f, 0f, 1f);
        int samples = 720;
        double[] l = new double[samples];
        for (int i = 0; i < samples; i++) {
            double a = 2 * Math.PI * i / samples;
            l[i] = luma(out, cx + (outer - 2.5) * Math.cos(a), cy + (outer - 2.5) * Math.sin(a));
        }
        double rough = 0, range = 0, min = 1e9, max = -1e9;
        for (int i = 0; i < samples; i++) {
            double d2 = l[(i + 1) % samples] - 2 * l[i] + l[(i + samples - 1) % samples];
            rough += Math.abs(d2);
            min = Math.min(min, l[i]);
            max = Math.max(max, l[i]);
        }
        rough /= samples;
        range = max - min;
        System.out.printf("rim continuity: mean |2nd diff| %.3f levels over a %.1f-level rim swing%n", rough, range);
        assertTrue("the rim is lit and directional: " + range, range > 20);
        assertTrue("rim roughness " + rough, rough < 1.2);
    }

    static double luma(Bitmap b, double x, double y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double fx = x - x0, fy = y - y0, sum = 0;
        for (int j = 0; j <= 1; j++) {
            for (int i = 0; i <= 1; i++) {
                int c = b.getPixel(x0 + i, y0 + j);
                double w = (i == 0 ? 1 - fx : fx) * (j == 0 ? 1 - fy : fy);
                sum += w * (.2126 * Color.red(c) + .7152 * Color.green(c) + .0722 * Color.blue(c));
            }
        }
        return sum;
    }
}
