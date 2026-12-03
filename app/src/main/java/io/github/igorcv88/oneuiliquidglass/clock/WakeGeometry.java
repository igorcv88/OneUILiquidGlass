package io.github.igorcv88.oneuiliquidglass.clock;

import android.app.KeyguardManager;
import android.graphics.Point;
import android.os.Looper;
import android.view.Display;
import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.config.ClockSettings;
import io.github.igorcv88.oneuiliquidglass.config.ConfigClient;
import io.github.igorcv88.oneuiliquidglass.config.ProductFlags;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Warm wake geometry. A successful solver alone is not a cache entry: Samsung's save must
 * confirm the same heights, and a visible native FontData must subsequently corroborate them.
 * The setter/spring receives a new instance through the existing verified constructor; no
 * writes to Samsung's fields, no override in Dressroom, AOD or off-keyguard.
 */
final class WakeGeometry {
    record Saved(String token, String layout, List<Float> heights) {}
    record Key(String identity, String layout, String projection, String font) {}
    private static final Map<String, Saved> SAVED = bounded();
    private static final Map<Key, Saved> OBSERVED = bounded();
    private static Saved latest;
    private static String lastLayout;
    private static long generation;
    private record Observation(Object data, String identity, String layout, long generation) {}
    private static final Map<View, Observation> OBSERVATIONS = new java.util.WeakHashMap<>();

    /** Never resurrect a height from an earlier setting after the user changes it back. */
    static synchronized boolean layoutChanged() {
        String next = layoutKey();
        if (next.equals(lastLayout)) return false;
        boolean changed = lastLayout != null;
        lastLayout = next;
        if (changed) clear();
        return changed;
    }

    private static <K,V> Map<K,V> bounded() {
        return new LinkedHashMap<>(16, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K,V> e) { return size() > 32; }
        };
    }

    static String layoutKey() {
        StringBuilder key = new StringBuilder();
        for (String flag : List.of(ProductFlags.CLOCK_DEPTH, ProductFlags.CLOCK_GLASS,
                ProductFlags.CLOCK_ADAPTIVE, ProductFlags.CLOCK_DATE, ClockSettings.DEPTH_EXPANSION,
                ClockSettings.CLOCK_TOP, ClockSettings.LOCK_ICON_HIDDEN, ClockSettings.DATE_SIZE,
                ClockSettings.DATE_WEIGHT, ClockSettings.DATE_GAP, ClockSettings.NOTIF_ANCHOR))
            key.append(flag).append('=').append(ConfigClient.override(flag)).append('|');
        return key.toString();
    }

    static synchronized void clear() {
        SAVED.clear();
        OBSERVED.clear();
        latest = null;
        generation++;
    }

    static List<Float> validHeights(List<?> values) {
        if (values == null || values.size() != 5) return null;
        ArrayList<Float> copy = new ArrayList<>(5);
        for (Object o : values) {
            if (!(o instanceof Number n)) return null;
            float v = n.floatValue();
            if (!Float.isFinite(v) || v <= .5f || v >= 4f) return null;
            copy.add(v);
        }
        return List.copyOf(copy);
    }

    static boolean equal(List<Float> a, List<Float> b) {
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (Math.abs(a.get(i) - b.get(i)) > .03f) return false;
        return true;
    }

    static synchronized void persisted(String token, List<?> heights) {
        if (ClockHooks.editorProcess || !ClockHooks.enabled(ProductFlags.CLOCK_DEPTH)
                || token == null || !DepthPolicy.DEPTH.equals(ClockHooks.DEPTH_POLICY.measured(token))) return;
        rememberSaved(token, layoutKey(), heights);
    }

    static synchronized void rememberSaved(String token, String layout, List<?> heights) {
        List<Float> values = validHeights(heights);
        if (token == null || layout == null || values == null) return;
        Saved next = new Saved(token, layout, values);
        Saved previous = SAVED.put(token, next);
        latest = next;
        generation++;
        if (previous != null && !previous.equals(next))
            OBSERVED.values().removeIf(v -> v.token().equals(token));
    }

    /** Only a matching native payload can admit a new font/projection to the wake cache. */
    static synchronized List<Float> choose(Key key, String scene, boolean staticScene,
            List<?> incoming, boolean waking) {
        List<Float> got = validHeights(incoming);
        if (got == null || key == null || scene == null) return null;
        Saved saved = SAVED.get(scene);
        if (saved == null && staticScene) saved = latest;
        if (saved == null || !saved.layout().equals(key.layout())) return null;
        if (equal(got, saved.heights())) {
            OBSERVED.put(key, saved);
            return null;
        }
        Saved confirmed = OBSERVED.get(key);
        if (!waking || confirmed == null || !confirmed.equals(saved)) return null;
        return saved.heights();
    }

    private static ClassLoader loader;
    private static Method getType, getPath, getWeight, getCorners, getHeights, category, clockType;
    private static Field currentData, mediaExpanded;
    private static Constructor<?> fontData;
    private static Class<?> horizontal;

    static void install(ClassLoader cl, Class<?> abs, Class<?> horizontalClass, Method role) {
        if (ClockHooks.editorProcess || cl == loader) return;
        try {
            Class<?> data = ClockContract.api(cl, StretchBounce.FONT_DATA);
            getType = ClockContract.method(data, "getFontType", int.class);
            getPath = ClockContract.method(data, "getFontPath", String.class);
            getWeight = ClockContract.method(data, "getFontWeight", Integer.class);
            getCorners = ClockContract.method(data, "getFontRoundedCorners", Integer.class);
            getHeights = ClockContract.method(data, "getFontHeights", List.class);
            clockType = ClockContract.method(abs, "getClockType", int.class);
            currentData = ClockContract.field(abs, "T0", data);
            mediaExpanded = ClockContract.field(abs, "d1", boolean.class);
            fontData = data.getDeclaredConstructor(int.class, String.class, Integer.class, Integer.class, List.class);
            category = role;
            horizontal = horizontalClass;
            clear();
            Method setter = ClockContract.method(abs, "setFontType", void.class, data);
            XposedBridge.hookMethod(setter, hook(cl, "setter"));
            loader = cl;
            try {
                Method spring = ClockContract.method(abs, "startSpringAnimation", void.class, data);
                XposedBridge.hookMethod(spring, hook(cl, "spring"));
                ClockHooks.event("CLOCK_WAKE_GEOMETRY", "spring installed");
            } catch (ReflectiveOperationException | RuntimeException e) {
                ClockHooks.event("CLOCK_WAKE_GEOMETRY", "spring unavailable " + e.getClass().getSimpleName());
            }
            ClockHooks.event("CLOCK_WAKE_GEOMETRY", "setter installed");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ClockHooks.event("CLOCK_WAKE_GEOMETRY", "unavailable " + e.getClass().getSimpleName());
        }
    }

    private static XC_MethodHook hook(ClassLoader cl, String stage) {
        return new XC_MethodHook(100) {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (cl != loader || !ClockHooks.loaderActive(cl) || !(p.thisObject instanceof View owner)) return;
                try {
                    Object input = p.args[0];
                    Object replacement = process(owner, input, stage, true);
                    if (replacement != null) p.args[0] = replacement;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    ClockHooks.event("CLOCK_WAKE_GEOMETRY", stage + " fallback=" + e.getClass().getSimpleName());
                }
            }
        };
    }

    /** Corroborate the current data once the visible composition has reached its native rest. */
    static void observe(View owner) {
        if (loader == null || !ClockHooks.loaderActive(loader) || WallpaperScene.wakeAgeMs() < 600L) return;
        try {
            DepthSource.Frame frame = DepthSource.current();
            if (frame == null) return;
            Object data = currentData.get(owner);
            if (data == null) return;
            String layout = layoutKey();
            synchronized (WakeGeometry.class) {
                Observation last = OBSERVATIONS.get(owner);
                if (last != null && last.data() == data && last.identity().equals(frame.identity())
                        && last.layout().equals(layout) && last.generation() == generation) return;
                OBSERVATIONS.put(owner, new Observation(data, frame.identity(), layout, generation));
            }
            process(owner, data, "observed", false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    private static Object process(View owner, Object data, String stage, boolean replace)
            throws ReflectiveOperationException {
        if (ClockHooks.editorProcess || !ClockHooks.enabled(ProductFlags.CLOCK_DEPTH)
                || !ClockHooks.enabled(ProductFlags.CLOCK_GLASS) || data == null
                || Looper.myLooper() != Looper.getMainLooper() || owner.getClass() != horizontal
                || !owner.isAttachedToWindow() || !owner.isShown() || mediaExpanded.getBoolean(owner)) return null;
        Display display = owner.getDisplay();
        if (display == null || display.getState() != Display.STATE_ON) return null;
        KeyguardManager lock = owner.getContext().getSystemService(KeyguardManager.class);
        if (lock == null || !lock.isKeyguardLocked() || !"LOCK_SCREEN".equals(String.valueOf(category.invoke(owner))))
            return null;
        String scene = WallpaperScene.token(owner.getContext());
        DepthSource.Frame frame = DepthSource.current();
        if (frame == null || !scene.equals(frame.scene())) return null;
        // The uncached scene-id read prevents a stale 250 ms scene token during rotation.
        String rawScene = WallpaperScene.sceneId(owner.getContext());
        boolean staticScene = WallpaperScene.staticWithoutScene() && scene.startsWith("w") && rawScene == null;
        if (!staticScene && (rawScene == null || !scene.equals(DepthPolicy.token(rawScene)))) return null;
        Point real = new Point();
        display.getRealSize(real);
        if (frame.width() != real.x || frame.height() != real.y || frame.rotation() != display.getRotation()) return null;
        int type = (int) getType.invoke(data);
        String path = (String) getPath.invoke(data);
        Integer weight = (Integer) getWeight.invoke(data), corners = (Integer) getCorners.invoke(data);
        Key key = new Key(frame.identity(), layoutKey(), real.x + "x" + real.y + "/" + display.getRotation()
                + "/" + owner.getResources().getDisplayMetrics().densityDpi,
                owner.getClass().getName() + "|" + clockType.invoke(owner) + "|" + type + "|" + path + "|" + weight + "|" + corners);
        Object input = getHeights.invoke(data);
        if (!(input instanceof List<?> heights)) return null;
        long age = WallpaperScene.wakeAgeMs();
        List<Float> use = choose(key, scene, staticScene, heights, replace && age >= 0 && age < 1_500L);
        if (use == null) return null;
        Object result = fontData.newInstance(type, path, weight, corners, new ArrayList<>(use));
        ClockHooks.trace("CLOCK_WAKE_GEOMETRY", stage + " scene=" + scene,
                "cache=hit ageMs=" + age + " incoming=" + heights + " saved=" + use);
        return result;
    }

    private WakeGeometry() {}
}
