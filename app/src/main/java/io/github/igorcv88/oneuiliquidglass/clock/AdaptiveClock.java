package io.github.igorcv88.oneuiliquidglass.clock;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.config.ProductFlags;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** A module preset using Samsung's existing rounded HEGT font and native height solver. */
final class AdaptiveClock {
    private final ThreadLocal<Object> activeProvider = new ThreadLocal<>();
    private final Method create, prepare, measure;
    private boolean primed;

    AdaptiveClock(ClassLoader loader, Class<?> provider, Class<?> clock) throws ReflectiveOperationException {
        Class<?> data = ClockContract.owned(loader, "com.samsung.android.clockpack.plugins.clock.ClockFontData");
        Class<?> pair = Class.forName("kotlin.Pair", false, loader);
        Method getData = ClockContract.method(provider, "getClockFontData", data);
        Method getType = ClockContract.method(data, "getFontType", int.class);
        Method getPath = ClockContract.method(data, "getFontPath", String.class);
        Method getHeights = ClockContract.method(data, "getFontHeights", List.class);
        Method getClockType = ClockContract.method(provider, "getLockClockType", int.class);
        Method admitted = ClockContract.method(provider, "canApplyStretchFont", boolean.class, Integer.class, int.class);
        Constructor<?> ctor = data.getDeclaredConstructor(int.class, String.class, Integer.class,
                Integer.class, List.class);
        create = ClockContract.method(provider, "getClockView", clock, int.class);
        prepare = ClockContract.method(provider, "getClockView", clock, int.class, boolean.class);
        measure = ClockContract.method(provider, "measureClockSize", pair, int.class);
        List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
        try {
            XC_MethodHook scope = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    p.setObjectExtra("oulg.clock.preset", activeProvider.get());
                    activeProvider.set(p.thisObject);
                }

                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Object previous = p.getObjectExtra("oulg.clock.preset");
                    if (previous == null) activeProvider.remove();
                    else activeProvider.set(previous);
                }
            };
            hooks.add(XposedBridge.hookMethod(create, scope));
            hooks.add(XposedBridge.hookMethod(measure, scope));
            hooks.add(XposedBridge.hookMethod(getData, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Object original = p.getResult();
                    if (original == null || activeProvider.get() != p.thisObject
                            || !ClockHooks.loaderActive(loader)
                            || !ClockHooks.enabled(ProductFlags.CLOCK_ADAPTIVE)) return;
                    try {
                        int selected = (int) getType.invoke(original);
                        int rounded = roundedType(selected);
                        String path = (String) getPath.invoke(original);
                        Object heights = getHeights.invoke(original);
                        if (rounded == 0 || (path != null && !path.isEmpty())
                                || !validHeights(heights)
                                || !Boolean.TRUE.equals(admitted.invoke(p.thisObject, rounded,
                                        getClockType.invoke(p.thisObject)))) return;
                        p.setResult(ctor.newInstance(rounded, "", 650, -1, heights == null ? null : List.copyOf((List<?>) heights)));
                        ClockHooks.event("CLOCK_PRESET_SELECTED", "style=" + rounded);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        ClockHooks.event("CLOCK_PRESET_FALLBACK", e.getClass().getSimpleName());
                    }
                }
            }));
        } catch (RuntimeException | LinkageError e) {
            for (XC_MethodHook.Unhook hook : hooks) hook.unhook();
            throw e;
        }
    }

    synchronized void prime() {
        if (primed) return;
        primed = true;
        ClockHooks.deoptimize(create);
        ClockHooks.deoptimize(prepare);
        ClockHooks.deoptimize(measure);
    }

    static int roundedType(int selected) {
        return switch (selected) {
            case 801, 804 -> 801;
            case 802, 805 -> 802;
            default -> 0;
        };
    }

    static boolean validHeights(Object raw) {
        if (raw == null) return true;
        if (!(raw instanceof List<?> heights) || heights.size() > 5) return false;
        for (Object item : heights) {
            if (!(item instanceof Float height) || !Float.isFinite(height) || height < 1f) return false;
        }
        return true;
    }
}
