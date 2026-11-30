package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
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

    @Test public void nativePathRasterizationKeepsTheCounterAndExteriorClear() {
        Bitmap output = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        new Canvas(output).drawPath(ring(), new Paint(Paint.ANTI_ALIAS_FLAG));
        assertEquals(0, Color.alpha(output.getPixel(0, 48)));
        assertEquals(0, Color.alpha(output.getPixel(48, 48)));
        assertEquals(255, Color.alpha(output.getPixel(25, 48)));
    }

    @Test public void androidCompilesAndRecordsTheRuntimeShaderWithBothInputs() {
        Path path = ring();
        GlyphGlass.Geometry geometry = GlyphGlass.rasterize(path);
        assertNotNull(geometry);
        Bitmap wallpaper = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        wallpaper.eraseColor(Color.GRAY);
        RuntimeShader shader = GlyphGlass.create(geometry, wallpaper, SIZE, SIZE);
        assertTrue(GlyphGlass.position(shader, new Matrix(), new float[9]));

        RenderNode node = new RenderNode("clock-glyph");
        node.setPosition(0, 0, SIZE, SIZE);
        RecordingCanvas canvas = node.beginRecording();
        try {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(shader);
            canvas.drawPath(path, paint);
        } finally {
            node.endRecording();
        }
        assertTrue(node.hasDisplayList());
    }

    private static Path ring() {
        Path path = new Path();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addCircle(48, 48, 34, Path.Direction.CW);
        path.addCircle(48, 48, 14, Path.Direction.CW);
        return path;
    }
}
