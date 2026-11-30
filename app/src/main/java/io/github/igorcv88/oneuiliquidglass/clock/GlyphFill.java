package io.github.igorcv88.oneuiliquidglass.clock;

import android.graphics.Paint;
import android.graphics.Shader;

final class GlyphFill {
    static String drawRejection(int mode, boolean recorder, boolean noPadding, boolean nativeBlur,
            boolean nativeShader) {
        if (!recorder) return "recordingCanvas";
        if (!noPadding) return "textLayout";
        if (nativeShader) return "nativeShader";
        if (mode == 2 && nativeBlur) return "nativeBlur";
        return null;
    }

    static boolean matches(Object canvas, Object actualCanvas, Paint paint, Paint actualPaint) {
        return canvas == actualCanvas && paint == actualPaint;
    }

    static String paintRejection(Paint paint, boolean path) {
        if (paint.getShader() != null) return "existingShader";
        if (paint.getAlpha() == 0) return "transparent";
        if (paint.getColorFilter() != null) return "colorFilter";
        Paint.Style style = paint.getStyle();
        if (style != Paint.Style.FILL && !(path && style == Paint.Style.FILL_AND_STROKE)) return "paintStyle";
        return null;
    }

    static Paint withShader(Paint nativePaint, Shader shader) {
        Paint replacement = new Paint(nativePaint);
        replacement.setShader(shader);
        return replacement;
    }

    private GlyphFill() {}
}
