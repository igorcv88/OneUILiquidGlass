package io.github.igorcv88.oneuiliquidglass.hooks;

import android.os.Looper;

import io.github.igorcv88.oneuiliquidglass.diagnostics.Probe;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * WP1 2.1/2.2: the capsule outline follows its box's optics in the draw phase, without a corrective
 * recomposition. Device ABI (SystemUI qb/115062535, QS_BORDER_ABI): BorderModifierNode keeps the
 * public fields {@code brush} and {@code drawWithCacheModifierNode}; its setters were inlined by R8
 * into BorderModifierNodeElement.update, which does {@code node.brush = b;
 * node.drawWithCacheModifierNode.invalidateDrawCache()}. This class does exactly that, on the UI
 * thread, from the background node's optics in the same draw pass (the background draws before the
 * border's cache is read). Anything missing or failing returns false: the caller keeps recomposing.
 */
final class QsRimControl {
    private final Map<Object, QsOpticsCoverage.Token> elements = new WeakHashMap<>();
    private Field brushField, cacheField;
    private Method invalidate;
    private boolean ready;

    /** Hooks the element's create/update to learn each node's token; false leaves recomposition only. */
    boolean install(Class<?> element, ClassLoader loader) {
        try {
            Class<?> node = Class.forName("androidx.compose.foundation.BorderModifierNode", false, loader);
            Class<?> cache = Class.forName("androidx.compose.ui.draw.CacheDrawModifierNode", false, loader);
            brushField = node.getDeclaredField("brush");
            cacheField = node.getDeclaredField("drawWithCacheModifierNode");
            brushField.setAccessible(true);
            cacheField.setAccessible(true);
            invalidate = cache.getMethod("invalidateDrawCache");
            int hooked = 0;
            for (Method m : element.getDeclaredMethods()) {
                boolean create = m.getName().equals("create") && m.getParameterCount() == 0 && node.isAssignableFrom(m.getReturnType());
                boolean update = m.getName().equals("update") && m.getParameterCount() == 1;
                if (!create && !update) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        Object n = create ? p.getResult() : p.args[0];
                        QsOpticsCoverage.Token t;
                        synchronized (elements) { t = elements.get(p.thisObject); }
                        if (t != null && n != null && node.isInstance(n)) t.node = new WeakReference<>(n);
                    }
                });
                hooked++;
            }
            ready = hooked == 2;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Probe.error("QS_RIM_CONTROL_MISSING", e);
            ready = false;
        }
        Probe.log("QS_RIM_CONTROL", "ready=" + ready);
        return ready;
    }

    /** The element just built for this token's box (border constructor, after). */
    void bind(Object element, QsOpticsCoverage.Token token) {
        if (!ready || element == null || token == null) return;
        synchronized (elements) { elements.put(element, token); }
    }

    /** The outline's brush for the box's optics state: attenuated only when its optics drew. */
    static Object brushFor(boolean drawn, Object full, Object lit) {
        return drawn ? lit : full;
    }

    /** Sets the node's outline now (UI thread only); false: not possible, the caller recomposes. */
    boolean apply(QsOpticsCoverage.Token token, boolean drawn) {
        if (!ready || token == null || Looper.myLooper() != Looper.getMainLooper()) return false;
        WeakReference<Object> ref = token.node;
        Object node = ref == null ? null : ref.get();
        Object brush = brushFor(drawn, token.fullBrush, token.litBrush);
        if (node == null || brush == null) return false;
        try {
            if (brush.equals(brushField.get(node))) return true;
            brushField.set(node, brush);
            invalidate.invoke(cacheField.get(node));
            token.rimAttenuated = drawn;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Probe.error("QS_RIM_CONTROL_FAILED", e);
            return false;
        }
    }
}
