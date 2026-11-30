package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RuntimeShader;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlyphGlassRenderTest {
    private static final int SIZE = 96;

    @Test public void nativeSkiaKeepsTheCounterAndBlursTheBevelAndBody() {
        Path path = new Path();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addCircle(48, 48, 34, Path.Direction.CW);
        path.addCircle(48, 48, 14, Path.Direction.CW);
        GlyphGlass.Geometry geometry = GlyphGlass.rasterize(path);
        assertNotNull(geometry);

        Bitmap stripes = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        int[] data = new int[SIZE * SIZE];
        for (int i = 0; i < data.length; i++) {
            int tone = i % 2 == 0 ? 56 : 200;
            data[i] = Color.rgb(tone, tone, tone);
        }
        stripes.setPixels(data, 0, SIZE, 0, 0, SIZE, SIZE);
        Bitmap solid = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        solid.eraseColor(Color.rgb(128, 128, 128));

        Bitmap stripedRender = render(path, geometry, stripes);
        Bitmap solidRender = render(path, geometry, solid);
        assertEquals(0, Color.alpha(stripedRender.getPixel(0, 48)));
        assertEquals(0, Color.alpha(stripedRender.getPixel(48, 48)));
        for (int x : new int[]{16, 17, 18, 25, 26, 30, 31, 32}) {
            int actual = stripedRender.getPixel(x, 48);
            assertEquals(255, Color.alpha(actual));
            int expected = solidRender.getPixel(x, 48);
            assertTrue("unexpected sharp stripe at x=" + x,
                    Math.abs(Color.red(expected) - Color.red(actual)) <= 4);
        }
    }

    private static Bitmap render(Path path, GlyphGlass.Geometry geometry, Bitmap wallpaper) {
        Bitmap output = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        RuntimeShader shader = GlyphGlass.create(geometry, wallpaper, SIZE, SIZE);
        assertTrue(GlyphGlass.position(shader, new Matrix(), new float[9]));
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(shader);
        new Canvas(output).drawPath(path, paint);
        return output;
    }
}
