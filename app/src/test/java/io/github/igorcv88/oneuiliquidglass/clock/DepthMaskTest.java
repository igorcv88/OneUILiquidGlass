package io.github.igorcv88.oneuiliquidglass.clock;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Region;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * Depth effect over a synthetic native region: a 1440x3120 display whose subject is a "person"
 * (head disc + shoulders) under a clock band, the shape the native background_region describes.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DepthMaskTest {
    static final int W = 1440, H = 3120;
    static final Rect HEAD = new Rect(520, 700, 920, 1100), BODY = new Rect(300, 1100, 1140, H);

    static Region background() {
        Region subject = new Region(HEAD);
        subject.op(BODY, Region.Op.UNION);
        Region background = new Region(0, 0, W, H);
        background.op(subject, Region.Op.DIFFERENCE);
        return background;
    }

    @Test public void subjectIsTheComplementOfTheNativeBackground() {
        Region subject = DepthMask.subject(background());
        assertTrue(subject.contains(700, 800));
        assertTrue(subject.contains(700, 2000));
        assertFalse(subject.contains(100, 400));
        assertNull(DepthSource.rejection(background(), W, H));
        assertEquals("regionSize", DepthSource.rejection(background(), 1442, H));
        assertEquals("noSubject", DepthSource.rejection(new Region(0, 0, W, H), W, H));
        assertEquals("noRegion", DepthSource.rejection(null, W, H));
    }

    @Test public void solverMayCoverOnlyTheTopOfTheSubject() {
        Region relaxed = DepthMask.relax(background(), DepthMask.OVERLAP);
        assertEquals("bounds stay the display (AOD cache check)", new Rect(0, 0, W, H), relaxed.getBounds());
        int allowedBottom = HEAD.top + Math.round((H - HEAD.top) * DepthMask.OVERLAP);
        assertTrue("top of the head is open to the figures", relaxed.contains(700, HEAD.top + 10));
        assertTrue(relaxed.contains(700, allowedBottom - 2));
        assertFalse("below the overlap band the subject stays an obstacle", relaxed.contains(700, allowedBottom + 2));
        assertFalse(relaxed.contains(700, 3000));
        assertTrue("background unchanged", relaxed.contains(100, 400));
        // Off / no subject: the native region is returned as is.
        assertEquals(background().getBounds(), DepthMask.relax(background(), 0f).getBounds());
        Region native0 = DepthMask.relax(background(), 0f);
        assertFalse(native0.contains(700, HEAD.top + 10));
    }

    @Test public void legibilityGuardMeasuresHiddenFraction() {
        Region subject = DepthMask.subject(background());
        assertEquals(0f, DepthMask.hiddenFraction(subject, new Rect(0, 0, 200, 200)), 0f);
        assertEquals(1f, DepthMask.hiddenFraction(subject, new Rect(600, 800, 700, 900)), 0f);
        // Half of a slot over the head's left edge.
        float half = DepthMask.hiddenFraction(subject, new Rect(420, 750, 620, 850));
        assertEquals(.5f, half, .01f);
        assertTrue(half < DepthMask.MAX_HIDDEN);
    }

    /** A slot moved by an ancestor animation: the clip still lands on the same display pixels. */
    @Test public void maskFollowsTheSlotTransformAcrossTranslationAndScale() {
        Path subject = DepthMask.subject(background()).getBoundaryPath();
        for (float[] t : new float[][] {{300, 600, 1f}, {300, 640, 1f}, {280, 610, .92f}}) {
            Matrix toDisplay = new Matrix();
            toDisplay.setScale(t[2], t[2]);
            toDisplay.postTranslate(t[0], t[1]);
            Path local = DepthMask.local(subject, toDisplay);
            Region clip = new Region();
            clip.setPath(local, new Region(-2000, -2000, 4000, 4000));
            // Local point whose display position is inside the head: must be inside the local subject.
            float[] p = {700, 800};
            Matrix inverse = new Matrix();
            assertTrue(toDisplay.invert(inverse));
            inverse.mapPoints(p);
            assertTrue(clip.contains(Math.round(p[0]), Math.round(p[1])));
            float[] q = {150, 650};
            inverse.mapPoints(q);
            assertFalse(clip.contains(Math.round(q[0]), Math.round(q[1])));
        }
        Matrix singular = new Matrix();
        singular.setScale(0f, 0f);
        assertNull(DepthMask.local(subject, singular));
    }

    /**
     * Partial occlusion of a slot: fill and its shadow are both clipped where the subject is, and
     * untouched elsewhere (the same clip covers the glass shader, which is drawn in the same pass).
     */
    @Test public void clipHidesEveryPassOnTheSubjectOnly() {
        Matrix toDisplay = new Matrix();
        toDisplay.setTranslate(420, 700);
        Path local = DepthMask.local(DepthMask.subject(background()).getBoundaryPath(), toDisplay);
        Bitmap slot = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(slot);
        int save = canvas.save();
        canvas.clipOutPath(local);
        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        shadow.setColor(Color.argb(120, 0, 0, 0));
        canvas.drawRect(4, 4, 300, 200, shadow);
        Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(Color.WHITE);
        canvas.drawRect(0, 0, 296, 196, body);
        canvas.restoreToCount(save);
        assertEquals("left of the head: drawn", Color.WHITE, slot.getPixel(50, 100));
        assertEquals("over the head: nothing of the glyph", 0, Color.alpha(slot.getPixel(200, 100)));
        assertEquals("shadow too", 0, Color.alpha(slot.getPixel(298, 198)));
        assertEquals("left edge: drawn", Color.WHITE, slot.getPixel(10, 10));
    }

    @Test public void blurPathLosesTheSubject() {
        Matrix toDisplay = new Matrix();
        toDisplay.setTranslate(420, 700);
        Path local = DepthMask.local(DepthMask.subject(background()).getBoundaryPath(), toDisplay);
        Path blur = new Path();
        blur.addRect(0, 0, 300, 200, Path.Direction.CW);
        Path out = new Path(blur);
        assertTrue(out.op(local, Path.Op.DIFFERENCE));
        Region r = new Region();
        r.setPath(out, new Region(0, 0, 300, 200));
        assertTrue(r.contains(50, 100));
        assertFalse(r.contains(200, 100));
        Region original = new Region();
        original.setPath(blur, new Region(0, 0, 300, 200));
        assertTrue("native path object untouched", original.contains(200, 100));
    }
}
