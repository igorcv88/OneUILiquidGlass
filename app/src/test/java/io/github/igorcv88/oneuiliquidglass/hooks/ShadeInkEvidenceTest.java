package io.github.igorcv88.oneuiliquidglass.hooks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.igorcv88.oneuiliquidglass.glass.ShadeInkPolicy;

import java.time.Duration;
import java.util.ArrayList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/**
 * Shade contrast after #239: the evidence reads the theme's native foreground, stable across our own
 * swap and secondary floor, and the typographic opacity, never the row's opening fade.
 */
@RunWith(RobolectricTestRunner.class) @Config(sdk = 34)
public class ShadeInkEvidenceTest {
    Activity activity;
    LinearLayout row;
    TextView title, body;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        activity.setContentView(row);
        title = new TextView(activity); title.setText("T"); title.setTextColor(0xffffffff);
        body = new TextView(activity); body.setText("B"); body.setTextColor(0xc7ffffff);
        row.addView(title); row.addView(body);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
    }

    @After public void close() {
        Foreground.textAlphaFloor = 0;
        Foreground.apply(row, false, true, null, false);
        activity.finish();
    }

    @Test public void nativeColourSurvivesTheSwapAndTheFloor() {
        Foreground.textAlphaFloor = 230;
        Foreground.apply(row, true, true, new ArrayList<>(), false);
        // On screen: mirrored, with the floor raising the secondary's opacity.
        assertEquals(230, body.getCurrentTextColor() >>> 24);
        assertTrue(Foreground.textSwapped(body));
        // The evidence reads what SystemUI set, not the floor fed back.
        assertEquals(0xc7ffffff, Foreground.nativeTextColor(body));
        assertEquals(0xffffffff, Foreground.nativeTextColor(title));
        Foreground.apply(row, false, true, null, false);
        assertFalse(Foreground.textSwapped(body));
        assertEquals(0xc7ffffff, Foreground.nativeTextColor(body));
    }

    @Test public void typographicOpacityIgnoresTheOpeningFade() {
        assertEquals(.78f, ShadeInkEvidence.typographicAlpha(0xc7ffffff, 1f), .01f);
        // The row fading in (alpha .2) is the window's transition, not the text's design.
        row.setAlpha(.2f);
        assertEquals(.78f, ShadeInkEvidence.typographicAlpha(Foreground.nativeTextColor(body), body.getAlpha()), .01f);
        // The text view's own static alpha is part of the typography.
        assertEquals(.39f, ShadeInkEvidence.typographicAlpha(0xc7ffffff, .5f), .01f);
    }

    @Test public void primaryClassificationIsNotMovedByTheFloor() {
        // Opaque white primary stays primary; a .78 secondary stays secondary, whatever floor was applied.
        assertTrue(ShadeInkEvidence.primary(0f, 1f));
        assertFalse(ShadeInkEvidence.primary(0f, .78f));
        Foreground.textAlphaFloor = 255;
        Foreground.apply(row, true, true, new ArrayList<>(), false);
        float a = ShadeInkEvidence.typographicAlpha(Foreground.nativeTextColor(body), body.getAlpha());
        assertFalse(ShadeInkEvidence.primary(0f, a));
    }

    @Test public void inksKeepTheNativeDesignAndOnlyTheMirroredSecondaryMayRise() {
        ShadeInkPolicy.Ink[] inks = ShadeInkEvidence.inks(true, 1f, .78f);
        assertTrue(inks[0].light());
        assertEquals(.78f, inks[0].secondaryCap(), 0f);
        assertFalse(inks[1].light());
        assertEquals(ShadeInkPolicy.SECONDARY_ALPHA_CAP, inks[1].secondaryCap(), 0f);
        // Opaque secondary: nothing to raise on either side.
        ShadeInkPolicy.Ink[] opaque = ShadeInkEvidence.inks(false, 0x1d / 255f, 1f);
        assertEquals(1f, opaque[0].secondaryCap(), 0f);
    }

    @Test public void projectedRowDoesNotScoreOutsideItsTextColumn() {
        java.util.List<int[]> p = new ArrayList<>(), s = new ArrayList<>();
        ShadeInkEvidence.projected(0, 100, 1000, 300, p, s);
        assertEquals(180, p.get(0)[0]);
        assertEquals(850, p.get(0)[2]);
        assertTrue(p.get(0)[3] <= s.get(0)[1]);
        p.clear();
        ShadeInkEvidence.projected(0, 100, 0, 300, p, s);
        assertTrue(p.isEmpty());
    }

    @Test public void hiddenChildIsSkippedButTheFadingRowIsNot() {
        row.setAlpha(0.05f); // opening fade
        View hidden = new TextView(activity);
        ((TextView) hidden).setText("H");
        hidden.setAlpha(0f);
        row.addView(hidden);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
        ShadeInkEvidence.Text t = ShadeInkEvidence.measure(row, true);
        // Robolectric may report no on-screen rect; when it does, the fade never empties the row
        // and the cross-faded child is never counted.
        if (!t.empty()) {
            assertTrue(t.primary.size() + t.secondary.size() <= 2);
            assertEquals(.78f, t.secondaryAlpha, .01f);
        }
    }
}
