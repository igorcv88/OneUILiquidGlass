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
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Applies the preset at the OEM font setter, including the offscreen measurement owner.
 *
 * <p>AOD 8.9.67.3 stretch routing (DigitalHorizontalClockView/DigitalVerticalClockView.g0):
 * rl2.u(type) (0/800/801/802) draws slot type 801/802 = fonts/OneUISansClockHRd.ttf (wght, HEGT;
 * flat terminals) and rl2.t(type) (803/804/805) draws 804/805 = fonts/9_One_Stretch_Clock_H.ttf
 * (wght, HEGT; round terminals). The earlier preset mapped everything to 801, which is the same file
 * a 0/800/801/802 clock already uses: a no-op apart from the weight. The preset now moves the
 * flat-terminal family to the round-terminal HEGT family and leaves the latter untouched.
 */
final class AdaptiveClock {
    private static final String TX = "oulg.clock.font";
    /** The selected family already is the rounded HEGT file: legitimate no-op. */
    static final int SAME_FAMILY = -1;
    private final ThreadLocal<Scope> providerScope = new ThreadLocal<>();
    private final Map<View, FontState> owners = new WeakHashMap<>();
    private final ClassLoader loader;
    private final Class<?> horizontal, vertical;
    private final Method setFont, getType, getPath, getHeights, getWeight, getCorners, admitted, clockType,
            category;
    private final Class<?> digit;
    private FontProbe.Fingerprint target;
    private boolean targetResolved;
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
        getWeight = ClockContract.method(data, "getFontWeight", Integer.class);
        getCorners = ClockContract.method(data, "getFontRoundedCorners", Integer.class);
        this.digit = digit;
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
            if (rounded == SAME_FAMILY) {
                ClockHooks.event("CLOCK_PRESET_NOOP", "reason=sameFamily type=" + selected);
                return;
            }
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
            p.args[0] = roundedData(fontData, rounded, (Integer) getWeight.invoke(input),
                    (Integer) getCorners.invoke(input), (List<?>) heights);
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
                // The OEM setter rebuilds the slot Typeface synchronously (ClockNonePaddingTextView.h -> i).
                if (!on) ClockHooks.trace("CLOCK_PRESET_RESTORED",
                        "owner=" + Integer.toHexString(System.identityHashCode(view)),
                        "source=nativeData " + slotSummary(view));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                ClockHooks.event("CLOCK_PRESET_REJECTED", "reason=configurationReplay");
            }
        }
    }

    /**
     * Visible draw: corroborates the preset with the font that actually shapes the slot. Re-runs
     * whenever the slot's Typeface object changes, so a later OEM rewrite is reported.
     */
    void observe(View owner, TextView slot, String slotContext) {
        if (owner == null) return;
        synchronized (owners) {
            FontState state = owners.get(owner);
            if (state == null || state.applied == null) return;
            android.graphics.Typeface typeface = slot.getPaint().getTypeface();
            if (state.verified.get(slot.getId()) == typeface) return;
            state.verified.put(slot.getId(), typeface);
            try {
                int type = slotType.getInt(slot);
                FontProbe.Fingerprint rendered = FontProbe.rendered(slot.getPaint(), slot.getText());
                String rejection = type != state.applied.rounded ? "renderFontType"
                        : FontProbe.effectiveRejection(rendered, target(slot));
                String requested = (String) slotAxes.get(slot);
                String detail = "type=" + type + " variable=" + variable.getBoolean(slot)
                        + " requestedHegt=" + (requested != null && requested.contains("HEGT")) + " "
                        + (rendered == null ? "font=none" : rendered.describe());
                // HEGT animation rebuilds the Typeface per frame: log only a change of file or verdict.
                String verdict = (rejection == null ? "applied" : rejection) + "/"
                        + (rendered == null ? "none" : Long.toHexString(rendered.crc()));
                if (verdict.equals(state.verdicts.put(slot.getId(), verdict))) return;
                if (rejection != null) {
                    ClockHooks.trace("CLOCK_PRESET_RENDER_MISMATCH", slotContext + " fontTx=" + state.applied.id,
                            "reason=" + rejection + " " + detail);
                    return;
                }
                ClockHooks.trace("CLOCK_PRESET_RENDER_APPLIED", slotContext + " fontTx=" + state.applied.id,
                        "effective=true " + detail);
            } catch (IllegalAccessException | RuntimeException e) {
                ClockHooks.event("CLOCK_PRESET_REJECTED", "reason=renderInspection");
            }
        }
    }

    private FontProbe.Fingerprint target(TextView slot) {
        if (!targetResolved) {
            targetResolved = true;
            try {
                target = FontProbe.asset(slot.getContext().getAssets(), FontProbe.ROUNDED_ASSET);
            } catch (java.io.IOException | RuntimeException e) {
                ClockHooks.event("CLOCK_PRESET_REJECTED", "reason=targetAsset");
            }
        }
        return target;
    }

    /** Counts visible digit slots shaped by the rounded file versus another file. */
    private String slotSummary(View owner) {
        int rounded = 0, other = 0, unknown = 0;
        List<View> pending = new ArrayList<>(List.of(owner));
        while (!pending.isEmpty()) {
            View view = pending.remove(pending.size() - 1);
            if (view instanceof android.view.ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) pending.add(group.getChildAt(i));
            } else if (digit.isInstance(view) && view.getVisibility() == View.VISIBLE) {
                TextView slot = (TextView) view;
                FontProbe.Fingerprint rendered;
                try {
                    rendered = FontProbe.rendered(slot.getPaint(), slot.getText());
                } catch (RuntimeException e) {
                    rendered = null;
                }
                FontProbe.Fingerprint wanted = target(slot);
                if (rendered == null || wanted == null) unknown++;
                else if (rendered.sameFile(wanted)) rounded++;
                else other++;
            }
        }
        return "roundedSlots=" + rounded + " otherSlots=" + other + " unknownSlots=" + unknown;
    }

    /** Same OEM payload with the family switched: weight, RNDN request and per-slot heights preserved. */
    static Object roundedData(Constructor<?> constructor, int rounded, Integer weight, Integer corners,
            List<?> heights) throws ReflectiveOperationException {
        return constructor.newInstance(rounded, "", weight, corners,
                heights == null ? null : new ArrayList<>(heights));
    }

    /**
     * Horizontal 804 / vertical 805 select fonts/9_One_Stretch_Clock_H.ttf through rl2.o. The
     * flat-terminal OneUISans family is moved there; the round family itself is left native.
     */
    static int roundedType(int selected, boolean vertical) {
        return switch (selected) {
            case 0, 800, 801, 802 -> vertical ? 805 : 804;
            case 803, 804, 805 -> SAME_FAMILY;
            default -> 0;
        };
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
        /** Slot id -> Typeface already verified for the current request. */
        final Map<Integer, Object> verified = new java.util.HashMap<>();
        /** Slot id -> last logged verdict for the current request. */
        final Map<Integer, String> verdicts = new java.util.HashMap<>();

        void remember(Object data) {
            nativeData = data;
            applied = null;
            verified.clear();
            verdicts.clear();
        }
    }

    private record FontRequest(long id, int rounded, Object original, String context) {}
    private record Scope(Object provider, String role, long id) {
        void log(String event, String message) {
            ClockHooks.trace(event, "fontTx=" + id + " role=" + role, message);
        }
    }
}
