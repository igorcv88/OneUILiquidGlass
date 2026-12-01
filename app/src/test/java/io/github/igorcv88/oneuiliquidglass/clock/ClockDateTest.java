package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.TextView;
import io.github.igorcv88.oneuiliquidglass.config.ProductFlags;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** Apple-style date: applied over Samsung's own state, follows Samsung's colour changes, restores exactly. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ClockDateTest {
    @Test public void stylesFollowsSamsungAndRestores() {
        TextView date = new TextView(RuntimeEnvironment.getApplication());
        Typeface samsung = Typeface.create("serif", Typeface.NORMAL);
        date.setTypeface(samsung);
        date.setTextColor(Color.WHITE);
        ClockDate.style(date, true);
        assertSame(ClockDate.face(), date.getTypeface());
        assertEquals(Math.round(255 * ClockDate.GLASS_ALPHA), Color.alpha(date.getCurrentTextColor()));
        ClockDate.style(date, true);
        assertEquals("idempotent", Math.round(255 * ClockDate.GLASS_ALPHA), Color.alpha(date.getCurrentTextColor()));
        // Samsung's adaptive colour changes the date: its choice is kept, the treatment re-applied.
        date.setTextColor(Color.BLACK);
        ClockDate.style(date, true);
        assertEquals(ClockDate.alphaColor(Color.BLACK, true), date.getCurrentTextColor());
        // Glass off: opaque, font kept.
        ClockDate.style(date, false);
        assertEquals(Color.BLACK, date.getCurrentTextColor());
        ClockDate.restore(date);
        assertSame(samsung, date.getTypeface());
        assertEquals(Color.BLACK, date.getCurrentTextColor());
    }

    @Test public void dateFlagIsKnownAndOffByDefault() {
        assertTrue(ProductFlags.known(ProductFlags.CLOCK_DATE));
        assertFalse("Samsung's date unless the owner opts in", ProductFlags.defaultEnabled(ProductFlags.CLOCK_DATE));
    }
}
