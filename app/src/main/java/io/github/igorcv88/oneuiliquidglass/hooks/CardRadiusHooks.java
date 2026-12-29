package io.github.igorcv88.oneuiliquidglass.hooks;

import android.content.res.Resources;
import android.view.View;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.diagnostics.Probe;
import io.github.igorcv88.oneuiliquidglass.glass.Tuning;

/**
 * Lowers the corner radius of notification cards (debug.oulg.cardradius). RoundableState.maxRadius is
 * the one value SystemUI derives the outline, the content clip and the background's mCornerRadii from,
 * and the glass, its blur region and the compositor tag read mCornerRadii, so all of them follow.
 * SystemUI hands the radius over when a card is created, and the module's own state is only known once
 * the first card is attached: every native radius is kept, and {@link #refresh} applies it again.
 */
final class CardRadiusHooks {
    private static final String STATE = "com.android.systemui.statusbar.notification.RoundableState";
    private final BooleanSupplier enabled;
    /** Native radius per state. Rows are also inflated off the main thread, hence the lock on it. */
    private final Map<Object, Float> natives = new WeakHashMap<>();
    private boolean logged;

    CardRadiusHooks(BooleanSupplier enabled) { this.enabled = enabled; }

    void install(ClassLoader loader) {
        try {
            Class<?> state = Class.forName(STATE, false, loader);
            XC_MethodHook lower = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    for (int i = 0; i < p.args.length; i++) {
                        if (!(p.args[i] instanceof Float)) continue;
                        p.args[i] = admit(p.thisObject, (Float) p.args[i]);
                        return;
                    }
                }
            };
            int constructors = XposedBridge.hookAllConstructors(state, lower).size();
            int setters = XposedBridge.hookAllMethods(state, "setMaxRadius", lower).size();
            Probe.log("CARD_RADIUS", "constructors=" + constructors + " setters=" + setters);
        } catch (ClassNotFoundException | RuntimeException | LinkageError e) { Probe.error("CARD_RADIUS_INSTALL_FAILED", e); }
    }

    /** Records a card's native radius and returns the one to use now. */
    float admit(Object state, float nativePx) {
        synchronized (natives) { natives.put(state, nativePx); }
        float next = wanted(nativePx);
        if (!logged && next != nativePx) { logged = true; Probe.log("CARD_RADIUS_APPLIED", "native=" + nativePx + " px=" + next); }
        return next;
    }

    private float wanted(float nativePx) {
        return enabled.getAsBoolean() ? CardHeight.radius(nativePx, Tuning.get().cardRadius, Resources.getSystem().getDisplayMetrics().density) : nativePx;
    }

    /** Main thread. Gives every existing card the radius of the current settings, or its native one. */
    int refresh() {
        List<Map.Entry<Object, Float>> all = new ArrayList<>();
        synchronized (natives) { for (Map.Entry<Object, Float> e : natives.entrySet()) if (e.getKey() != null) all.add(Map.entry(e.getKey(), e.getValue())); }
        int changed = 0;
        try {
            for (Map.Entry<Object, Float> e : all) {
                Object state = e.getKey();
                Field max = Reflect.field(state.getClass(), "maxRadius");
                if (max == null) {
                    // Field renamed on this firmware: the hooked setter turns the native value into ours.
                    state.getClass().getMethod("setMaxRadius", float.class).invoke(state, e.getValue());
                    changed++;
                    continue;
                }
                float next = wanted(e.getValue());
                if (max.getFloat(state) == next) continue;
                max.setFloat(state, next);
                changed++;
                // What setMaxRadius does after storing the value.
                Object view = Reflect.read(state, "targetView");
                if (view instanceof View) Reflect.call(view, "applyRoundnessAndInvalidate");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { Probe.error("CARD_RADIUS_REFRESH_FAILED", e); }
        return changed;
    }
}
