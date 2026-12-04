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
    private final Paint contact;
    static final float CONTACT_RANGE_PX = 8f;
    static final float CONTACT_MAX_ALPHA = .18f;
    final float[] blurBorder;
    final String diagnostics;

    static LandscapeMatte create(float[] border, byte[] strip, int w, int h, int width, int height) {
        if (strip == null || strip.length != (long) w * SkyCoverage.ROWS) return null;
        int top = h - 1, bottom = 0;
        float sx = width / (float) w, sy = height / (float) h;
        for (float y : border) {
            int start = SkyCoverage.firstRow(y);
            top = Math.min(top, start);
            bottom = Math.max(bottom, start + SkyCoverage.ROWS);
        }
        // Allow the penumbra to extend above the first alpha texel, including on a slope.
        top = Math.max(0, top - (int) Math.ceil(3f * CONTACT_RANGE_PX / sy));
        bottom = Math.min(h, bottom);
        int rows = bottom - top;
        if (rows <= 0 || (long) rows * w > MAX_PIXELS) return null;

        Bitmap bitmap = Bitmap.createBitmap(w, rows, Bitmap.Config.ALPHA_8);
        int stride = bitmap.getRowBytes();
        byte[] pixels = new byte[stride * rows];
        byte[] shade = new byte[stride * rows];
        float[] edge = new float[w];
        float[] blurBorder = new float[w];
        int partial = 0;
        for (int x = 0; x < w; x++) {
            int start = SkyCoverage.firstRow(border[x]);
            int firstCovered = start + SkyCoverage.ROWS;
            edge[x] = border[x];
            boolean foundEdge = false;
            for (int y = Math.max(top, start); y < bottom; y++) {
                int i = y - start;
                byte coverage = i < SkyCoverage.ROWS ? strip[x * SkyCoverage.ROWS + i] : (byte) 255;
                pixels[(y - top) * stride + x] = coverage;
                if (coverage != 0 && coverage != (byte) 255) partial++;
                if (coverage != 0 && y < firstCovered) firstCovered = y;
                if (!foundEdge && (coverage & 255) >= 128 && i > 0 && i < SkyCoverage.ROWS) {
                    int previous = strip[x * SkyCoverage.ROWS + i - 1] & 255;
                    float crossing = (127.5f - previous) / Math.max(1, (coverage & 255) - previous);
                    edge[x] = y - .5f + Math.max(0f, Math.min(1f, crossing));
                    foundEdge = true;
                }
            }
            // Prevent the underlying hard native blur edge from showing through the matte.
            // A half texel accounts for linear reconstruction beyond the first covered sample.
            blurBorder[x] = Math.max(0f, firstCovered - .5f);
        }
        for (int x = 0; x < w; x++) {
            int left = Math.max(0, x - 2), right = Math.min(w - 1, x + 2);
            float slope = (edge[right] - edge[left]) * sy / Math.max(sx, (right - left) * sx);
            float normalScale = sy / Math.min(3f, (float) Math.hypot(1f, slope));
            int y0 = Math.max(top, (int) Math.floor(edge[x] - CONTACT_RANGE_PX / normalScale));
            int y1 = Math.min(bottom, (int) Math.ceil(edge[x] + 1));
            for (int y = y0; y < y1; y++) {
                int index = (y - top) * stride + x;
                shade[index] = (byte) Math.round(255f * contactAlpha((edge[x] - y - .5f) * normalScale));
            }
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(pixels));
        Bitmap contactMask = Bitmap.createBitmap(w, rows, Bitmap.Config.ALPHA_8);
        contactMask.copyPixelsFromBuffer(ByteBuffer.wrap(shade));
        return new LandscapeMatte(bitmap, contactMask, top, sx, sy, width, height, blurBorder, partial);
    }

    static float contactAlpha(float distancePx) {
        float t = Math.max(0f, Math.min(1f, distancePx / CONTACT_RANGE_PX));
        return CONTACT_MAX_ALPHA * (1f - t * t * (3f - 2f * t));
    }

    private LandscapeMatte(Bitmap bitmap, Bitmap contactMask, int top, float sx, float sy, int width, int height, float[] blurBorder, int partial) {
        this.width = width;
        this.height = height;
        this.blurBorder = blurBorder;
        diagnostics = "texture=" + bitmap.getWidth() + "x" + bitmap.getHeight()
                + " top=" + top + " projected=" + width + "x" + height + " scale=" + sx + "," + sy
                + " partialTexels=" + partial + " contactPx=" + CONTACT_RANGE_PX
                + " contactAlpha=" + CONTACT_MAX_ALPHA;
        Matrix display = new Matrix();
        display.setScale(sx, sy);
        display.postTranslate(0f, top * sy);
        erase = paint(bitmap, display, Shader.TileMode.CLAMP, BlendMode.DST_OUT);
        // Decal outside the crop: a clamped penumbra could darken the entire sky.
        contact = paint(contactMask, display, Shader.TileMode.DECAL, BlendMode.SRC_ATOP);
    }

    private static Paint paint(Bitmap mask, Matrix display, Shader.TileMode vertical, BlendMode blend) {
        BitmapShader coverage = new BitmapShader(mask, Shader.TileMode.CLAMP, vertical);
        coverage.setLocalMatrix(display);
        coverage.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setColor(Color.BLACK);
        paint.setShader(coverage);
        paint.setBlendMode(blend);
        return paint;
    }

    void composite(Canvas canvas, Matrix displayToLocal) {
        composite(canvas, displayToLocal, true);
    }

    void composite(Canvas canvas, Matrix displayToLocal, boolean withContact) {
        canvas.concat(displayToLocal);
        // SRC_ATOP affects only the recorded clock. The subsequent occlusion removes
        // both the clock and its contact shade wherever the foreground is opaque.
        if (withContact) canvas.drawRect(0, 0, width, height, contact);
        canvas.drawRect(0, 0, width, height, erase);
    }
}
