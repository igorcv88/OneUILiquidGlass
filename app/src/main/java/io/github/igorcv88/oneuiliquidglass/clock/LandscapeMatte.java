package io.github.igorcv88.oneuiliquidglass.clock;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;

import java.nio.ByteBuffer;

/** Immutable, scene-owned alpha texture, built on the Depth worker and drawn in display space. */
final class LandscapeMatte {
    private static final int MAX_PIXELS = 2 * 1024 * 1024;
    private final int width;
    private final int height;
    private final Paint erase;
    final float[] blurBorder;
    final String diagnostics;

    static LandscapeMatte create(float[] border, byte[] strip, int w, int h, int width, int height) {
        if (strip == null || strip.length != (long) w * SkyCoverage.ROWS) return null;
        int top = h - 1, bottom = 0;
        for (float y : border) {
            int start = SkyCoverage.firstRow(y);
            top = Math.min(top, start);
            bottom = Math.max(bottom, start + SkyCoverage.ROWS);
        }
        top = Math.max(0, top);
        bottom = Math.min(h, bottom);
        int rows = bottom - top;
        if (rows <= 0 || (long) rows * w > MAX_PIXELS) return null;

        Bitmap bitmap = Bitmap.createBitmap(w, rows, Bitmap.Config.ALPHA_8);
        int stride = bitmap.getRowBytes();
        byte[] pixels = new byte[stride * rows];
        float[] blurBorder = new float[w];
        int partial = 0;
        for (int x = 0; x < w; x++) {
            int start = SkyCoverage.firstRow(border[x]);
            int firstCovered = start + SkyCoverage.ROWS;
            for (int y = Math.max(top, start); y < bottom; y++) {
                int i = y - start;
                byte coverage = i < SkyCoverage.ROWS ? strip[x * SkyCoverage.ROWS + i] : (byte) 255;
                pixels[(y - top) * stride + x] = coverage;
                if (coverage != 0 && coverage != (byte) 255) partial++;
                if (coverage != 0 && y < firstCovered) firstCovered = y;
            }
            // Prevent the underlying hard native blur edge from showing through the matte.
            // A half texel accounts for linear reconstruction beyond the first covered sample.
            blurBorder[x] = Math.max(0f, firstCovered - .5f);
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels));
        return new LandscapeMatte(bitmap, top, width / (float) w, height / (float) h, width, height, blurBorder, partial);
    }

    private LandscapeMatte(Bitmap bitmap, int top, float sx, float sy, int width, int height, float[] blurBorder, int partial) {
        this.width = width;
        this.height = height;
        this.blurBorder = blurBorder;
        diagnostics = "texture=" + bitmap.getWidth() + "x" + bitmap.getHeight()
                + " top=" + top + " projected=" + width + "x" + height + " scale=" + sx + "," + sy
                + " partialTexels=" + partial;
        BitmapShader coverage = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix display = new Matrix();
        display.setScale(sx, sy);
        display.postTranslate(0f, top * sy);
        coverage.setLocalMatrix(display);
        coverage.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        erase = new Paint(Paint.FILTER_BITMAP_FLAG);
        erase.setColor(Color.BLACK);
        erase.setShader(coverage);
        erase.setBlendMode(BlendMode.DST_OUT);
    }

    void erase(Canvas canvas, Matrix displayToLocal) {
        canvas.concat(displayToLocal);
        canvas.drawRect(0, 0, width, height, erase);
    }
}
