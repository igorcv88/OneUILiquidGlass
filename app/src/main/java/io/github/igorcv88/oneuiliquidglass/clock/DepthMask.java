package io.github.igorcv88.oneuiliquidglass.clock;

import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.RegionIterator;

/**
 * Geometry of the native clock depth effect, all in display pixels (the space of Samsung's
 * {@code background_region}, whose bounds are the display size).
 *
 * <ul>
 *   <li>{@link #subject}: display minus the native background region.</li>
 *   <li>{@link #relax}: what the stretch solver is shown. The top {@link #OVERLAP} of the subject
 *   becomes background, so the figures may grow over the top of the subject and no further; the rest
 *   of the subject stays an obstacle, which bounds the overlap.</li>
 *   <li>{@link #hiddenFraction}: legibility guard per digit slot.</li>
 *   <li>{@link #local}: the subject in a slot's own coordinates, through the same display transform
 *   the glass backdrop uses.</li>
 * </ul>
 */
final class DepthMask {
    /** Fraction of the subject's height (from its top) that the solver may place figures over. */
    static final float OVERLAP = .30f;
    /** A slot whose box would be hidden beyond this fraction is drawn whole (time stays readable). */
    static final float MAX_HIDDEN = .55f;

    static Region subject(Region background) {
        Region subject = new Region(background.getBounds());
        subject.op(background, Region.Op.DIFFERENCE);
        return subject;
    }

    static Region relax(Region background, float overlap) {
        Region subject = subject(background);
        Region relaxed = new Region(background);
        if (subject.isEmpty() || overlap <= 0f) return relaxed;
        Rect box = subject.getBounds();
        int bottom = box.top + Math.round(box.height() * Math.min(1f, overlap));
        Region band = new Region(box.left, box.top, box.right, bottom);
        band.op(subject, Region.Op.INTERSECT);
        relaxed.op(band, Region.Op.UNION);
        return relaxed;
    }

    static long area(Region region) {
        long area = 0;
        RegionIterator it = new RegionIterator(region);
        Rect r = new Rect();
        while (it.next(r)) area += (long) r.width() * r.height();
        return area;
    }

    static int rects(Region region) {
        int count = 0;
        RegionIterator it = new RegionIterator(region);
        Rect r = new Rect();
        while (it.next(r)) count++;
        return count;
    }

    static float hiddenFraction(Region subject, Rect box) {
        if (box.isEmpty()) return 0f;
        Region covered = new Region(box);
        covered.op(subject, Region.Op.INTERSECT);
        return area(covered) / (float) ((long) box.width() * box.height());
    }

    /** {@code displayPath} mapped into the space where {@code localToDisplay} starts; null if singular. */
    static Path local(Path displayPath, Matrix localToDisplay) {
        Matrix inverse = new Matrix();
        if (!localToDisplay.invert(inverse)) return null;
        Path local = new Path();
        displayPath.transform(inverse, local);
        return local;
    }

    /** Display box of a local rectangle (axis-aligned bounds). */
    static Rect displayBox(Matrix localToDisplay, float width, float height) {
        android.graphics.RectF box = new android.graphics.RectF(0, 0, width, height);
        localToDisplay.mapRect(box);
        Rect out = new Rect();
        box.roundOut(out);
        return out;
    }

    private DepthMask() {}
}
