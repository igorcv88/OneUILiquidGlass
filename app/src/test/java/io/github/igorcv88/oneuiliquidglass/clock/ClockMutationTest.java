package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import java.util.ArrayList;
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
    @Test public void nativeFontPayloadIsReversibleAndVisiblePaintAttestsThePreset() throws Exception {
        List<Float> heights = new ArrayList<>(List.of(1f, 1.6f, 1.1f, 1.2f));
        FontDataFixture original = new FontDataFixture(805, "", 500, -1, heights);
        AdaptiveClock.FontState state = new AdaptiveClock.FontState();
        state.remember(original);
        FontDataFixture preset = (FontDataFixture) AdaptiveClock.roundedData(
                FontDataFixture.class.getDeclaredConstructor(int.class, String.class,
                        Integer.class, Integer.class, List.class), 802, heights);
        assertEquals(802, preset.type());
        assertEquals(Integer.valueOf(650), preset.weight());
        assertEquals(heights, preset.heights());
        assertNotSame(heights, preset.heights());

        Paint paint = new Paint();
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, original.weight(), false));
        Typeface originalTypeface = paint.getTypeface();
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, preset.weight(), false));
        assertNotEquals(originalTypeface, paint.getTypeface());
        assertNull(AdaptiveClock.renderRejection(preset.type(), 802, "'wght' 650, 'HEGT' 200",
                true, paint.getTypeface() != null));
        assertEquals("renderTypeface", AdaptiveClock.renderRejection(preset.type(), 802,
                "'wght' 650", false, paint.getTypeface() != null));

        FontDataFixture restored = (FontDataFixture) state.nativeData;
        assertSame(original, restored);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, restored.weight(), false));
        assertEquals(originalTypeface, paint.getTypeface());
        assertEquals(List.of(1f, 1.6f, 1.1f, 1.2f), restored.heights());
    }

    public record FontDataFixture(int type, String path, Integer weight, Integer roundedCorners,
            List<Float> heights) {}
}
