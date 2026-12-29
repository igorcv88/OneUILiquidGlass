package io.github.igorcv88.oneuiliquidglass.hooks;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.diagnostics.Probe;

/**
 * Keeps the shade panel's blur region under the cards' regions. All of them belong to one layer, and the
 * compositor draws them in the order of the list ViewRootImpl sends, each one blurring what is already
 * drawn (docs/shade-refraction.md, section 8.6). A card that keeps the lock screen's lens
 * (LockedShadeTone.holdsLock) can be listed before the panel: the panel then blurred the finished lens,
 * body light and lit edge included, more and more as it opened (28/12/2026 capture: the card's light
 * spreads about 40 px outside its outline, and only the edge the app draws stays sharp).
 *
 * <p>Only the order of the list changes, only from the moment a card is held until the panel's blur is gone.
 */
final class BlurRegionOrder {
    private BlurRegionOrder() {}

    /** BackgroundBlurDrawable.BlurRegion.toFloatArray: radius, alpha, left, top, right, bottom, corners. */
    private static final int LEFT = 2, TOP = 3, RIGHT = 4, BOTTOM = 5, LENGTH = 10;

    private static volatile boolean installed, active;
    private static volatile boolean moveLogged;

    /** Whether the order can be kept: without it a held card would end up under the panel's blur. */
    static boolean installed() { return installed; }

    static void setActive(boolean on) {
        if (active == on) return;
        active = on;
        if (on) moveLogged = false;
    }

    static void install() {
        if (installed) return;
        try {
            Class<?> root = Class.forName("android.view.ViewRootImpl");
            java.lang.reflect.Method target = null;
            for (java.lang.reflect.Method m : root.getDeclaredMethods()) {
                Class<?>[] types = m.getParameterTypes();
                if (m.getName().equals("dispatchBlurRegions") && types.length > 0 && types[0] == float[][].class) target = m;
            }
            if (target != null) XposedBridge.hookMethod(target, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!active) return;
                    float[][] sent = (float[][]) p.args[0], ordered = panelFirst(sent);
                    if (ordered == sent) return;
                    p.args[0] = ordered;
                    if (!moveLogged) { moveLogged = true; Probe.log("BLUR_ORDER", "panelMoved=true regions=" + sent.length); }
                }
            });
            installed = target != null;
            Probe.log("BLUR_ORDER", "hooked=" + installed);
        } catch (ClassNotFoundException | RuntimeException | LinkageError e) { Probe.error("BLUR_ORDER_FAILED", e); }
    }

    /**
     * The same list with the region as large as every other one, in both axes, first, the rest in their order; the list
     * itself when that region already is first, when there is none, or when an entry is not a region.
     */
    static float[][] panelFirst(float[][] regions) {
        if (regions == null || regions.length < 2) return regions;
        int panel = 0;
        for (int i = 0; i < regions.length; i++) {
            if (regions[i] == null || regions[i].length < LENGTH) return regions;
            if (area(regions[i]) > area(regions[panel])) panel = i;
        }
        if (panel == 0) return regions;
        for (float[] r : regions) if (area(r) > 0f && !covers(regions[panel], r)) return regions;
        float[][] out = new float[regions.length][];
        out[0] = regions[panel];
        for (int i = 0, n = 1; i < regions.length; i++) if (i != panel) out[n++] = regions[i];
        return out;
    }

    private static float area(float[] r) {
        return Math.max(0f, r[RIGHT] - r[LEFT]) * Math.max(0f, r[BOTTOM] - r[TOP]);
    }

    /** At least as large in both axes. Not its position: a card sliding off the screen is still over the panel. */
    private static boolean covers(float[] panel, float[] r) {
        return panel[RIGHT] - panel[LEFT] >= r[RIGHT] - r[LEFT] && panel[BOTTOM] - panel[TOP] >= r[BOTTOM] - r[TOP];
    }
}
