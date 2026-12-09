package io.github.igorcv88.oneuiliquidglass.glass;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * PR 235 R5: the shade panel's tag for the compositor's structure operator (sfhook/struct.h).
 *
 * <p>The panel's blur is the shade window's {@code SemBlurInfo}; its draw is otherwise an untagged
 * full-window rectangle that the compositor cannot single out. With the operator compiled (sf.clear
 * st:1) and {@code shadestructpanel} on, the info's background corner radius is set to
 * {@link #RADIUS} (44.25 px, fraction 0.25: outside every profile band) while the unlocked
 * notification shade is open with Quick Settings collapsed; struct.h recognises exactly that radius
 * on a whole-pixel rect with no profile tag. Whenever the gate closes, the native corner radius is
 * put back. Nothing else of the info changes (radius, colour and curve stay with HeadsUpHooks).
 *
 * <p>The corner field's name is not part of a public ABI: it is found once, by building an info with
 * a sentinel corner radius through the firmware's own builder and looking for the field that holds
 * it ({@link #discover}). No field found: no tag, logged once.
 */
public final class PanelStructTag {
    /** struct.h OULG_STRUCT_PANEL_R. */
    public static final float RADIUS = 44.25f;
    /** An unlikely corner radius, used only to find the field the builder writes. */
    public static final float SENTINEL = 37.375f;
    /** Quick Settings counts as open above this expansion (either source). */
    static final float QS_CLOSED = 0.001f;

    /** Where the background corner radius lives in a SemBlurInfo: one float or an array of them. */
    public static final class Slot {
        public final Field field;
        public final boolean array;
        Slot(Field field, boolean array) { this.field = field; this.array = array; }
        @Override public String toString() { return field.getName() + (array ? "[]" : ""); }
    }

    /**
     * The field of {@code built} (an info built with corner radius {@code sentinel}) that holds the
     * sentinel: a float equal to it, or a float[] whose every element equals it. Null if none or more
     * than one.
     */
    public static Slot discover(Object built, float sentinel) {
        if (built == null) return null;
        Slot found = null;
        for (Class<?> c = built.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    boolean hit;
                    if (f.getType() == float.class) hit = f.getFloat(built) == sentinel;
                    else if (f.getType() == float[].class) {
                        float[] v = (float[]) f.get(built);
                        hit = v != null && v.length > 0;
                        for (int i = 0; hit && i < v.length; i++) hit = v[i] == sentinel;
                    } else continue;
                    if (!hit) continue;
                    if (found != null) return null;
                    found = new Slot(f, f.getType() == float[].class);
                } catch (ReflectiveOperationException | RuntimeException e) { /* not this one */ }
            }
        }
        return found;
    }

    /**
     * Whether the panel's blur carries the tag now: the operator compiled and wanted on the panel, the
     * shade's cards refracting (so cards and panel get the same operator), the unlocked shade open, and
     * Quick Settings known to be collapsed. An unknown Quick Settings state never tags (fails closed).
     */
    public static boolean wanted(boolean compiled, boolean panelSwitch, boolean cardsRefract, boolean unlockedShadeOpen,
                                 float ambientQs, float composeQs) {
        if (!compiled || !panelSwitch || !cardsRefract || !unlockedShadeOpen) return false;
        boolean known = ambientQs >= 0f || composeQs >= 0f;
        boolean open = ambientQs > QS_CLOSED || composeQs > QS_CLOSED;
        return known && !open;
    }

    private Slot slot;
    private Object nativeValue;
    private Object taggedInfo;

    public PanelStructTag(Slot slot) { this.slot = slot; }

    public Slot slot() { return slot; }

    /** Whether the info handed last to {@link #apply} carries the tag. */
    public boolean tagged() { return taggedInfo != null; }

    /**
     * Sets or clears the tag on {@code info} (the object about to be applied). A value other than the
     * tag found there is SystemUI's own and is what a clear restores. Returns whether the info changed.
     */
    public boolean apply(Object info, boolean want) throws IllegalAccessException {
        if (slot == null || info == null) return false;
        Object now = read(info);
        if (!isTag(now)) nativeValue = copy(now);
        if (want) {
            taggedInfo = info;
            if (isTag(now)) return false;
            write(info, RADIUS);
            return true;
        }
        taggedInfo = null;
        if (!isTag(now)) return false;
        restore(info);
        return true;
    }

    private Object read(Object info) throws IllegalAccessException {
        return slot.array ? slot.field.get(info) : (Object) slot.field.getFloat(info);
    }

    private boolean isTag(Object v) {
        if (v instanceof Float) return (Float) v == RADIUS;
        if (!(v instanceof float[]) || ((float[]) v).length == 0) return false;
        for (float f : (float[]) v) if (f != RADIUS) return false;
        return true;
    }

    private static Object copy(Object v) {
        return v instanceof float[] ? ((float[]) v).clone() : v;
    }

    private void write(Object info, float radius) throws IllegalAccessException {
        if (!slot.array) { slot.field.setFloat(info, radius); return; }
        float[] v = (float[]) slot.field.get(info);
        int n = v != null && v.length > 0 ? v.length : nativeValue instanceof float[] ? ((float[]) nativeValue).length : 0;
        if (n == 0) return;
        float[] out = new float[n];
        java.util.Arrays.fill(out, radius);
        slot.field.set(info, out);
    }

    private void restore(Object info) throws IllegalAccessException {
        if (!slot.array) {
            slot.field.setFloat(info, nativeValue instanceof Float ? (Float) nativeValue : 0f);
            return;
        }
        Object back = nativeValue instanceof float[] ? ((float[]) nativeValue).clone() : null;
        if (back == null) {
            float[] v = (float[]) slot.field.get(info);
            back = v == null ? null : Array.newInstance(float.class, v.length);
        }
        slot.field.set(info, back);
    }

    public String describe() {
        return "slot=" + (slot == null ? "none" : slot) + " tagged=" + tagged()
                + " native=" + (nativeValue instanceof float[] ? java.util.Arrays.toString((float[]) nativeValue) : String.valueOf(nativeValue));
    }
}
