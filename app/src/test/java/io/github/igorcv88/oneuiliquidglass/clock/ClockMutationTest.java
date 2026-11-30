package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ClockMutationTest {
    @Test public void admitsDirectRecorderButKeepsNativeOwnersForUnsupportedStates() {
        assertNull(GlyphFill.drawRejection(1, true, true, true, false));
        assertEquals("nativeBlur", GlyphFill.drawRejection(2, true, true, true, false));
        assertEquals("nativeShader", GlyphFill.drawRejection(1, true, true, false, true));
        assertEquals("textLayout", GlyphFill.drawRejection(1, true, false, false, false));
        assertEquals("recordingCanvas", GlyphFill.drawRejection(1, false, true, false, false));
    }

    @Test public void substitutesOnlyTheExactCanvasAndPaintWithoutMutatingNativeState() {
        Object canvas = new Object();
        Paint nativePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        nativePaint.setStyle(Paint.Style.FILL_AND_STROKE);
        nativePaint.setStrokeWidth(.5f);
        nativePaint.setTypeface(Typeface.DEFAULT_BOLD);
        nativePaint.setAlpha(150);

        assertTrue(GlyphFill.matches(canvas, canvas, nativePaint, nativePaint));
        assertFalse(GlyphFill.matches(canvas, new Object(), nativePaint, nativePaint));
        assertFalse(GlyphFill.matches(canvas, canvas, nativePaint, new Paint()));
        assertNull(GlyphFill.paintRejection(nativePaint, true));
        assertEquals("paintStyle", GlyphFill.paintRejection(nativePaint, false));

        Shader shader = new LinearGradient(0, 0, 10, 0, Color.RED, Color.BLUE, Shader.TileMode.CLAMP);
        Paint replacement = GlyphFill.withShader(nativePaint, shader);
        assertNotSame(nativePaint, replacement);
        assertSame(shader, replacement.getShader());
        assertNull(nativePaint.getShader());
        assertSame(nativePaint.getTypeface(), replacement.getTypeface());
        assertEquals(nativePaint.getAlpha(), replacement.getAlpha());
        assertEquals(nativePaint.getStrokeWidth(), replacement.getStrokeWidth(), 0);
        assertEquals(nativePaint.getStyle(), replacement.getStyle());
        assertEquals("existingShader", GlyphFill.paintRejection(replacement, true));
    }

    @Test public void mapsNativeFontByRendererAndRejectsImportedOrCorruptData() {
        assertEquals(801, AdaptiveClock.roundedType(0, false));
        assertEquals(802, AdaptiveClock.roundedType(804, true));
        assertEquals(801, AdaptiveClock.roundedType(805, false));
        assertNull(AdaptiveClock.rejection(802, "", List.of(1f, 1.4f, 1f, 1.2f)));
        assertEquals("fontType", AdaptiveClock.rejection(0, "", null));
        assertEquals("fontPath", AdaptiveClock.rejection(801, "imported", null));
        assertEquals("fontHeights", AdaptiveClock.rejection(801, "", List.of(Float.NaN)));
    }
}
