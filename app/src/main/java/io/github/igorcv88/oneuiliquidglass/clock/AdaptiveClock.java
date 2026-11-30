package io.github.igorcv88.oneuiliquidglass.clock;

import android.view.View;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.config.ProductFlags;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Applies the preset at the OEM font setter, including the offscreen measurement owner. */
final class AdaptiveClock {
    private static final String TX = "oulg.clock.font";
    private static final int WEIGHT = 650;
    private final ThreadLocal<Scope> providerScope = new ThreadLocal<>();
    private final Map<View, FontState> owners = new WeakHashMap<>();
    private final ClassLoader loader;
    private final Class<?> horizontal, vertical;
    private final Method setFont, getType, getPath, getHeights, admitted, clockType, category;
    private final Method create, prepare, measure;
    private final Constructor<?> fontData;
    private final Field currentData, slotType, slotAxes, variable;
    private boolean lastEnabled;
    private boolean primed;

    AdaptiveClock(ClassLoader loader, Class<?> provider, Class<?> clock, Class<?> horizontal,
            Class<?> vertical, Class<?> digit, Method category) throws ReflectiveOperationException {
        this.loader = loader;
        this.horizontal = horizontal;
        this.vertical = vertical;
        this.category = category;
        Class<?> data = ClockContract.owned(loader, "com.samsung.android.clockpack.plugins.clock.ClockFontData");
        Class<?> pair = Class.forName("kotlin.Pair", false, loader);
        Method getData = ClockContract.method(provider, "getClockFontData", data);
        getType = ClockContract.method(data, "getFontType", int.class);
        getPath = ClockContract.method(data, "getFontPath", String.class);
        getHeights = ClockContract.method(data, "getFontHeights", List.class);
        admitted = ClockContract.method(provider, "canApplyStretchFont", boolean.class, Integer.class, int.class);
        clockType = ClockContract.method(clock, "getClockType", int.class);
        fontData = data.getDeclaredConstructor(int.class, String.class, Integer.class, Integer.class, List.class);
        setFont = ClockContract.method(clock, "setFontType", void.class, data);
        currentData = ClockContract.field(clock, "T0", data);
        slotType = ClockContract.field(digit, "b0", int.class);
        slotAxes = ClockContract.field(digit, "d0", String.class);
        variable = ClockContract.field(digit.getSuperclass(), "G", boolean.class);
        create = ClockContract.method(provider, "getClockView", clock, int.class);
        prepare = ClockContract.method(provider, "getClockView", clock, int.class, boolean.class);
        measure = ClockContract.method(provider, "measureClockSize", pair, int.class);
        List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
        try {
            hooks.add(XposedBridge.hookMethod(create, scope("visible")));
            hooks.add(XposedBridge.hookMethod(prepare, scope("prepare")));
            hooks.add(XposedBridge.hookMethod(measure, scope("measure")));
            hooks.add(XposedBridge.hookMethod(getData, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Scope scope = providerScope.get();
                    if (scope == null || scope.provider != p.thisObject) return;
                    scope.log("CLOCK_FONT_DATA_INTERCEPTED", "stage=providerGet data=" + (p.getResult() != null));
                }
            }));
            hooks.add(XposedBridge.hookMethod(setFont, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    prepareFont(p);
                }

                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!(p.getObjectExtra(TX) instanceof FontRequest request)) return;
                    if (p.hasThrowable()) {
                        log("CLOCK_PRESET_REJECTED", request, "reason=nativeSetter");
                        return;
                    }
                    try {
                        Object actual = currentData.get(p.thisObject);
                        if (actual == null || (int) getType.invoke(actual) != request.rounded) {
                            log("CLOCK_PRESET_REJECTED", request, "reason=nativeFontData");
                            return;
                        }
                        synchronized (owners) {
                            FontState s = owners.get(p.thisObject);
                            if (s != null && s.nativeData == request.original) s.applied = request;
                        }
                        log("CLOCK_PRESET_SELECTED", request, "type=" + request.rounded);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        log("CLOCK_PRESET_REJECTED", request, "reason=" + e.getClass().getSimpleName());
                    }
                }
            }));
        } catch (RuntimeException | LinkageError e) {
            for (XC_MethodHook.Unhook hook : hooks) hook.unhook();
            throw e;
        }
    }

    private XC_MethodHook scope(String role) {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!active()) return;
                Scope outer = providerScope.get();
                String effectiveRole = outer != null && "measure".equals(outer.role) ? outer.role : role;
                Scope scope = new Scope(p.thisObject, effectiveRole,
                        outer == null ? ClockHooks.nextTraceId() : outer.id);
                p.setObjectExtra(TX, scope);
                p.setObjectExtra(TX + ".previous", outer);
                providerScope.set(scope);
                scope.log("CLOCK_PROVIDER_SCOPE_ENTER", "entry=" + role);
            }

            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra(TX) == null) return;
                Scope outer = (Scope) p.getObjectExtra(TX + ".previous");
                if (outer == null) providerScope.remove();
                else providerScope.set(outer);
            }
        };
    }

    private void prepareFont(XC_MethodHook.MethodHookParam p) {
        Object owner = p.thisObject;
        if (owner.getClass() != horizontal && owner.getClass() != vertical) return;
        Object input = p.args[0];
        if (input == null || !ClockHooks.loaderActive(loader)) return;
        try {
            Object role = category.invoke(owner);
            if (!(role instanceof Enum<?>) || !"LOCK_SCREEN".equals(((Enum<?>) role).name())) return;
            View view = (View) owner;
            FontState state;
            synchronized (owners) {
                state = owners.computeIfAbsent(view, ignored -> new FontState());
                state.remember(input);
            }
            if (!active()) return;
            Scope scope = providerScope.get();
            long id = scope == null ? ClockHooks.nextTraceId() : scope.id;
            int selected = (int) getType.invoke(input);
            int rounded = roundedType(selected, owner.getClass() == vertical);
            String context = "fontTx=" + id + " owner=" + Integer.toHexString(System.identityHashCode(owner))
                    + " family=" + owner.getClass().getSimpleName()
                    + " role=" + (scope == null ? "direct" : scope.role);
            ClockHooks.trace("CLOCK_FONT_DATA_INTERCEPTED", context, "stage=nativeSetter type=" + selected
                    + " providerScope=" + (scope != null));
            String path = (String) getPath.invoke(input);
            Object heights = getHeights.invoke(input);
            String rejection = rejection(rounded, path, heights);
            // When the same native provider is on the stack, also verify Samsung's stretch gate.
            // Outside the provider scope the untouched height payload is already the OEM policy result.
            if (rejection == null && heights instanceof List<?> values && !values.isEmpty() && scope != null
                    && !Boolean.TRUE.equals(admitted.invoke(scope.provider, rounded, clockType.invoke(owner)))) {
                rejection = "canApplyStretchFont";
            }
            if (rejection != null) {
                ClockHooks.trace("CLOCK_PRESET_REJECTED", context, "reason=" + rejection);
                return;
            }
            p.args[0] = roundedData(fontData, rounded, (List<?>) heights);
            p.setObjectExtra(TX, new FontRequest(id, rounded, input, context));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ClockHooks.event("CLOCK_PRESET_REJECTED", "reason=" + e.getClass().getSimpleName());
        }
    }

    private boolean active() {
        return ClockHooks.loaderActive(loader) && ClockHooks.enabled(ProductFlags.CLOCK_ADAPTIVE);
    }

    void prime() {
        if (primed) return;
        primed = true;
        // The body is large, but a compiled caller can still bypass the hook's method entry.
        ClockHooks.deoptimize(setFont);
        ClockHooks.deoptimize(create);
        ClockHooks.deoptimize(prepare);
        ClockHooks.deoptimize(measure);
    }

    void configurationChanged() {
        boolean on = active();
        if (lastEnabled == on) return;
        lastEnabled = on;
        List<View> snapshot;
        synchronized (owners) { snapshot = new ArrayList<>(owners.keySet()); }
        for (View view : snapshot) {
            Object original;
            synchronized (owners) {
                FontState state = owners.get(view);
                original = state == null ? null : state.nativeData;
            }
            if (original == null) continue;
            try {
                setFont.invoke(view, original);
                view.requestLayout();
                view.invalidate();
                if (!on) ClockHooks.trace("CLOCK_PRESET_RESTORED",
                        "owner=" + Integer.toHexString(System.identityHashCode(view)), "source=nativeData");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                ClockHooks.event("CLOCK_PRESET_REJECTED", "reason=configurationReplay");
            }
        }
    }

    void observe(View owner, TextView slot, String slotContext) {
        if (owner == null) return;
        synchronized (owners) {
            FontState state = owners.get(owner);
            if (state == null || state.applied == null || state.seenSlots.contains(slot.getId())) return;
            try {
                String axes = (String) slotAxes.get(slot);
                String rejection = renderRejection(slotType.getInt(slot), state.applied.rounded, axes,
                        variable.getBoolean(slot), slot.getPaint().getTypeface() != null);
                if (rejection != null) {
                    if (state.rejectedSlots.add(slot.getId())) ClockHooks.trace("CLOCK_PRESET_REJECTED",
                            slotContext + " fontTx=" + state.applied.id, "reason=" + rejection);
                    return;
                }
                state.seenSlots.add(slot.getId());
                ClockHooks.trace("CLOCK_PRESET_RENDER_APPLIED", slotContext + " fontTx=" + state.applied.id,
                        "type=" + state.applied.rounded + " variable=true hegt=" + axes.contains("HEGT"));
            } catch (IllegalAccessException | RuntimeException e) {
                ClockHooks.event("CLOCK_PRESET_REJECTED", "reason=renderInspection");
            }
        }
    }

    static String renderRejection(int slotType, int wanted, String axes, boolean variable,
            boolean hasTypeface) {
        if (slotType != wanted) return "renderFontType";
        if (axes == null || !axes.contains("wght") || !axes.contains(Integer.toString(WEIGHT))) {
            return "renderWeight";
        }
        return !variable || !hasTypeface ? "renderTypeface" : null;
    }

    static Object roundedData(Constructor<?> constructor, int rounded, List<?> heights)
            throws ReflectiveOperationException {
        return constructor.newInstance(rounded, "", WEIGHT, -1,
                heights == null ? null : new ArrayList<>(heights));
    }

    static int roundedType(int selected) {
        return switch (selected) {
            case 0, 800, 801, 803, 804 -> 801;
            case 802, 805 -> 802;
            default -> 0;
        };
    }

    static int roundedType(int selected, boolean vertical) {
        return roundedType(selected) == 0 ? 0 : vertical ? 802 : 801;
    }

    static String rejection(int rounded, String path, Object heights) {
        if (rounded == 0) return "fontType";
        if (path != null && !path.isEmpty()) return "fontPath";
        return validHeights(heights) ? null : "fontHeights";
    }

    static boolean validHeights(Object raw) {
        if (raw == null) return true;
        if (!(raw instanceof List<?> heights) || heights.size() > 5) return false;
        for (Object item : heights) {
            if (!(item instanceof Float height) || !Float.isFinite(height) || height < 1f) return false;
        }
        return true;
    }

    private static void log(String event, FontRequest r, String message) {
        ClockHooks.trace(event, r.context, message);
    }

    static final class FontState {
        Object nativeData;
        FontRequest applied;
        final Set<Integer> seenSlots = new HashSet<>();
        final Set<Integer> rejectedSlots = new HashSet<>();

        void remember(Object data) {
            nativeData = data;
            applied = null;
            seenSlots.clear();
            rejectedSlots.clear();
        }
    }

    private record FontRequest(long id, int rounded, Object original, String context) {}
    private record Scope(Object provider, String role, long id) {
        void log(String event, String message) {
            ClockHooks.trace(event, "fontTx=" + id + " role=" + role, message);
        }
    }
}
