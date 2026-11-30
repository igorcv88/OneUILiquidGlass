package io.github.igorcv88.oneuiliquidglass.clock;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.ViewParent;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.config.ClockSettings;
import io.github.igorcv88.oneuiliquidglass.config.ConfigClient;
import io.github.igorcv88.oneuiliquidglass.config.ProductFlags;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicLong;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class ClockHooks {
    private static final String TAG = "OULG_CLOCK";
    private static final String PLUGIN_MANAGER = "com.android.systemui.facewidget.plugin.PluginFaceWidgetManager";
    private static final String PLUGIN_INTERFACE = "com.android.systemui.plugins.Plugin";
    private static final String PLUGIN = "com.samsung.android.app.facewidget.plugin.PluginKeyguardStatusViewImpl";
    private static final AtomicLong TRACE_IDS = new AtomicLong();
    private static final String TRANSACTION = "oulg.clock.draw";
    private static final String SCOPE = "oulg.clock.widgetScope";
    private static final Set<String> TIME_IDS = Set.of("common_hour", "common_minute", "common_colon",
            "common_sec_colon", "common_second", "common_hourMin", "common_hourMinSec", "common_hour10th",
            "common_hour1st", "common_minute10th", "common_minute1st", "common_stretch_hour10th",
            "common_stretch_hour1st", "common_stretch_colon", "common_stretch_minute10th", "common_stretch_minute1st");
    private static final Map<View, Glyph> GLYPHS = new WeakHashMap<>();
    /** Every digit slot that reached onDraw, admitted or not: a toggle must re-record all of them. */
    private static final Map<View, Boolean> SEEN = new WeakHashMap<>();
    private static final Map<String, Long> LAST_EVENTS = new HashMap<>();
    private static final Paint OUTLINE = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor DISTANCE = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), runnable -> new Thread(runnable, "oulg-clock-path"));
    private static final int VISIBLE_GLYPH_LIMIT = 16;
    private static volatile ClockBackdrop backdrop;
    private static volatile Binding binding;
    private static boolean installed;

    static {
        OUTLINE.setStyle(Paint.Style.STROKE);
        OUTLINE.setStrokeWidth(1.5f);
        OUTLINE.setColor(0xff50f7ce);
    }

    public static synchronized void install(ClassLoader systemUi) {
        if (installed || !ClockContract.supportedDevice()) return;
        installed = true;
        try {
            Class<?> manager = ClockContract.owned(systemUi, PLUGIN_MANAGER);
            Class<?> plugin = ClockContract.owned(systemUi, PLUGIN_INTERFACE);
            Class<?> wrapper = ClockContract.owned(systemUi, "com.android.systemui.plugins.PluginWrapper");
            Method unwrap = ClockContract.method(wrapper, "getPlugin", Object.class);
            Method connected = ClockContract.method(manager, "onPluginConnected", void.class,
                    plugin, Context.class);
            Method disconnected = ClockContract.method(manager, "onPluginDisconnected", void.class, plugin);
            XposedBridge.hookMethod(connected, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Context context = (Context) p.args[1];
                    Object instance = p.args[0];
                    if (instance == null || context == null || !ClockContract.AOD.equals(context.getPackageName())) return;
                    ClassLoader loader = pluginLoader(instance, wrapper, unwrap);
                    if (loader != null) bind(context, loader);
                }
            });
            XposedBridge.hookMethod(disconnected, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.args[0] == null) return;
                    Binding current = binding;
                    if (current != null && current.loader == pluginLoader(p.args[0], wrapper, unwrap)) {
                        current.active = false;
                        MAIN.post(() -> {
                            current.prime();
                            GLYPHS.values().forEach(Glyph::clearOptics);
                            invalidateGlyphs();
                        });
                    }
                }
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            event("CLOCK_LOADER_UNAVAILABLE", e.getClass().getSimpleName());
            return;
        }
        try {
            backdrop = new ClockBackdrop(systemUi);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            event("CLOCK_BACKDROP_UNAVAILABLE", e.getClass().getSimpleName());
        }
    }

    private static ClassLoader pluginLoader(Object instance, Class<?> wrapper, Method unwrap) {
        try {
            Object original = wrapper.isInstance(instance) ? unwrap.invoke(instance) : instance;
            return original != null && PLUGIN.equals(original.getClass().getName())
                    ? original.getClass().getClassLoader() : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            event("CLOCK_LOADER_UNAVAILABLE", e.getClass().getSimpleName());
            return null;
        }
    }

    static void deoptimize(Method method) {
        try {
            XposedBridge.class.getMethod("deoptimizeMethod", Member.class).invoke(null, method);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            event("CLOCK_DEOPT_UNAVAILABLE", method.getName());
        }
    }

    static boolean loaderActive(ClassLoader loader) {
        Binding current = binding;
        return current != null && current.active && current.loader == loader;
    }

    @SuppressWarnings("deprecation")
    private static synchronized void bind(Context context, ClassLoader instanceLoader) {
        ClassLoader loader = context.getClassLoader();
        if (loader == null || loader != instanceLoader) return;
        if (binding != null && binding.loader == loader) {
            binding.active = true;
            binding.prime();
            return;
        }
        if (binding != null) {
            event("CLOCK_LOADER_UNAVAILABLE", "changedLoader");
            return;
        }
        try {
            long version = context.getPackageManager().getPackageInfo(ClockContract.AOD, 0).getLongVersionCode();
            if (version != ClockContract.AOD_VERSION) return;
            ClockContract.owned(loader, PLUGIN);
            binding = new Binding(loader);
            binding.prime();
            event("CLOCK_LOADER_RESOLVED", "pluginVersion=" + version + " build=" + BuildId.get());
        } catch (ReflectiveOperationException | PackageManager.NameNotFoundException | RuntimeException | LinkageError e) {
            event("CLOCK_LOADER_UNAVAILABLE", e.getClass().getSimpleName());
        }
    }

    static boolean enabled(String flag) {
        return "1".equals(ConfigClient.override("enabled")) && ConfigClient.flag(flag);
    }

    public static void onConfigChanged() {
        if (!installed) return;
        Binding current = binding;
        if (current != null) {
            current.prime();
            if (current.adaptive != null) current.adaptive.configurationChanged();
        }
        ClockBackdrop source = backdrop;
        if (source != null) source.configurationChanged();
        invalidateGlyphs();
    }

    static void invalidateGlyphs() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(ClockHooks::invalidateGlyphs);
            return;
        }
        boolean clearGlass = !enabled(ProductFlags.CLOCK_GLASS);
        GLYPHS.forEach((view, state) -> {
            if (clearGlass) state.clearOptics();
            view.invalidate();
        });
        SEEN.keySet().forEach(View::invalidate);
    }

    static void event(String name, String detail) {
        long now = SystemClock.uptimeMillis();
        synchronized (LAST_EVENTS) {
            Long last = LAST_EVENTS.get(name);
            if (last != null && now - last < 2000) return;
            LAST_EVENTS.put(name, now);
        }
        Log.i(TAG, name + " " + detail);
    }

    static long nextTraceId() { return TRACE_IDS.incrementAndGet(); }

    static void trace(String event, String context, String details) {
        Log.i(TAG, event + " " + context + " " + details);
    }

    private static final class Binding {
        final ClassLoader loader;
        volatile boolean active = true;
        final Class<?> horizontal, vertical, abs, noPadding, basic;
        final Field dozing, dozeAmount, mediaExpanded, blur, paddingMode, rotate, translateX, translateY, stroked,
                nativeOutline;
        final Method category, noPaddingPath, basicPath, parentDraw, glyphDraw;
        final AdaptiveClock adaptive;
        final Method recorderText, recorderPath;
        final List<XC_MethodHook.Unhook> recorderHooks = new ArrayList<>(2);
        volatile boolean recordingHooks;
        private boolean recorderRequested;
        private boolean prepared;
        final GlyphRouter router = new GlyphRouter();

        Binding(ClassLoader loader) throws ReflectiveOperationException {
            this.loader = loader;
            abs = ClockContract.owned(loader, ClockContract.ABS);
            horizontal = ClockContract.owned(loader, ClockContract.WIDGET + "clock.DigitalHorizontalClockView");
            vertical = ClockContract.owned(loader, ClockContract.WIDGET + "clock.DigitalVerticalClockView");
            noPadding = ClockContract.owned(loader, ClockContract.WIDGET + "ClockNonePaddingTextView");
            basic = ClockContract.owned(loader, ClockContract.WIDGET + "ClockTextView");
            Class<?> parent = ClockContract.owned(loader, ClockContract.WIDGET + "NonePaddingTextView");
            if (noPadding.getSuperclass() != parent || basic.getSuperclass() != TextView.class) {
                throw new ClassNotFoundException("renderer lineage");
            }
            Class<?> type = ClockContract.owned(loader, "com.samsung.android.clockpack.plugins.Category");
            category = ClockContract.method(abs, "getCategory", type);
            dozing = ClockContract.field(abs, "s0", boolean.class);
            dozeAmount = ClockContract.field(abs, "t0", float.class);
            blur = ClockContract.field(abs, "u", Boolean.class);
            mediaExpanded = ClockContract.field(abs, "d1", boolean.class);
            paddingMode = ClockContract.field(parent, "o", boolean.class);
            rotate = ClockContract.field(parent, "A", boolean.class);
            stroked = ClockContract.field(parent, "S", boolean.class);
            nativeOutline = ClockContract.field(parent, "U", Path.class);
            translateX = ClockContract.field(parent, "O", float.class);
            translateY = ClockContract.field(parent, "P", float.class);
            noPaddingPath = ClockContract.method(noPadding, "getPathForBlur", Path.class);
            basicPath = ClockContract.method(basic, "getPathForBlur", Path.class);
            parentDraw = ClockContract.method(parent, "onDraw", void.class, Canvas.class);
            glyphDraw = ClockContract.method(noPadding, "onDraw", void.class, Canvas.class);
            Method plainDraw = ClockContract.method(basic, "onDraw", void.class, Canvas.class);
            List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
            try {
                hooks.add(XposedBridge.hookMethod(parentDraw, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        begin(p);
                    }

                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        end(p);
                    }
                }));
                hooks.add(XposedBridge.hookMethod(glyphDraw, new XC_MethodHook() {
                    // Captures the OEM palette shader before the shadow pass removes it.
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (!active || Looper.myLooper() != Looper.getMainLooper()
                                || (!enabled(ProductFlags.CLOCK_GLASS) && !enabled(ProductFlags.CLOCK_FILL))) return;
                        TextView view = (TextView) p.thisObject;
                        p.setObjectExtra(SCOPE, Boolean.TRUE);
                        p.setObjectExtra(SCOPE + ".previous", router.enterWidget(view, view.getPaint()));
                    }

                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (p.getObjectExtra(SCOPE) == null) return;
                        router.exitWidget((GlyphFill.Scope) p.getObjectExtra(SCOPE + ".previous"));
                    }
                }));
                hooks.add(XposedBridge.hookMethod(plainDraw, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (!active || p.hasThrowable() || !enabled(ProductFlags.CLOCK_GEOMETRY)) return;
                        TextView view = (TextView) p.thisObject;
                        try {
                            if (glyph(view) != null) tracePath(view, (Canvas) p.args[0], basicPath, false);
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                            event("CLOCK_FALLBACK_NATIVE", e.getClass().getSimpleName());
                        }
                    }
                }));
            } catch (RuntimeException | LinkageError e) {
                for (XC_MethodHook.Unhook hook : hooks) hook.unhook();
                throw e;
            }
            Method text = null, path = null;
            try {
                Class<?> recorder = Class.forName("android.graphics.BaseRecordingCanvas", false, null);
                if (RecordingCanvas.class.getSuperclass() != recorder) {
                    throw new ClassNotFoundException("recording canvas lineage");
                }
                text = ClockContract.method(recorder, "drawText", void.class,
                        String.class, float.class, float.class, Paint.class);
                path = ClockContract.method(recorder, "drawPath", void.class, Path.class, Paint.class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                event("CLOCK_DRAW_REJECTED", "reason=recorderContract detail=" + e.getClass().getSimpleName());
            }
            recorderText = text;
            recorderPath = path;
            AdaptiveClock preset = null;
            try {
                preset = new AdaptiveClock(loader, ClockContract.owned(loader, ClockContract.PROVIDER),
                        abs, horizontal, vertical, noPadding, category);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                event("CLOCK_PRESET_FALLBACK", "contract:" + e.getClass().getSimpleName());
            }
            adaptive = preset;
        }

        synchronized void prime() {
            updateRecorderHooks(active && (enabled(ProductFlags.CLOCK_GLASS) || enabled(ProductFlags.CLOCK_FILL)));
            if (!prepared && (enabled(ProductFlags.CLOCK_GLASS) || enabled(ProductFlags.CLOCK_FILL)
                    || enabled(ProductFlags.CLOCK_GEOMETRY))) {
                prepared = true;
                // Keep the audited widget-to-recorder calls observable under ART inlining.
                deoptimize(glyphDraw);
                deoptimize(parentDraw);
            }
            if (active && adaptive != null && enabled(ProductFlags.CLOCK_ADAPTIVE)) adaptive.prime();
        }

        private void updateRecorderHooks(boolean wanted) {
            if (wanted == recorderRequested) return;
            recorderRequested = wanted;
            if (wanted && recorderText != null && recorderPath != null) {
                try {
                    recorderHooks.add(XposedBridge.hookMethod(recorderText, primitive(false)));
                    recorderHooks.add(XposedBridge.hookMethod(recorderPath, primitive(true)));
                    recordingHooks = true;
                    // Attaching the recorder hooks after the diagnostic ran must re-deoptimize the caller.
                    if (prepared) deoptimize(parentDraw);
                    return;
                } catch (RuntimeException | LinkageError e) {
                    event("CLOCK_DRAW_REJECTED", "reason=recorderHook detail=" + e.getClass().getSimpleName());
                }
            }
            recordingHooks = false;
            for (XC_MethodHook.Unhook hook : recorderHooks) hook.unhook();
            recorderHooks.clear();
        }

        private void begin(XC_MethodHook.MethodHookParam p) {
            if (!active || p.thisObject.getClass() != noPadding || Looper.myLooper() != Looper.getMainLooper()) return;
            if (SEEN.size() < 64) SEEN.put((View) p.thisObject, Boolean.TRUE);
            boolean diagnostic = enabled(ProductFlags.CLOCK_GEOMETRY);
            int mode = enabled(ProductFlags.CLOCK_GLASS) ? 2 : enabled(ProductFlags.CLOCK_FILL) ? 1 : 0;
            boolean preset = adaptive != null && enabled(ProductFlags.CLOCK_ADAPTIVE);
            if (!diagnostic && mode == 0 && !preset) return;
            TextView view = (TextView) p.thisObject;
            Canvas canvas = (Canvas) p.args[0];
            try {
                Paint paint = view.getPaint();
                diagnostic &= canvas.isHardwareAccelerated() && paint.getShader() == null;
                if (!diagnostic && mode == 0 && !preset) return;
                Glyph glyph = glyph(view);
                if (glyph == null) {
                    if (mode != 0) event("CLOCK_DRAW_REJECTED", "reason=ownerOrVisibility");
                    return;
                }
                if (preset) adaptive.observe(glyph.owner.get(), view, glyph.context);
                GlyphFill.Role role = router.role(view, paint);
                // The OEM shadow pass is native output by contract; only the body pass is requested.
                boolean requested = mode != 0 && role != GlyphFill.Role.SHADOW;
                String rejection = !requested ? null : !recordingHooks ? "recorderContract"
                        : GlyphFill.drawRejection(mode, canvas instanceof RecordingCanvas,
                                paddingMode.getBoolean(view), glyph.nativeBlur, role);
                int admitted = requested && rejection == null ? mode : 0;
                Draw draw = new Draw(view, glyph, canvas, diagnostic, admitted,
                        requested && glyph.shouldTrace(mode, rejection));
                if (requested) {
                    draw.log("CLOCK_MODE_REQUESTED", "mode=" + mode + " pass=" + role.name().toLowerCase());
                    draw.log(rejection == null ? "CLOCK_DRAW_ADMITTED" : "CLOCK_DRAW_REJECTED",
                            rejection == null ? "mode=" + mode : "reason=" + rejection);
                }
                if (!diagnostic && draw.mode == 0) return;
                draw.pass = router.begin(view, canvas, paint, role, draw.mode);
                draw.pass.opaque = draw.mode == 2 && glyph.nativeBlur;
                draw.pass.tag = draw;
                p.setObjectExtra(TRANSACTION, draw);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                event("CLOCK_FALLBACK_NATIVE", e.getClass().getSimpleName());
            }
        }

        private XC_MethodHook primitive(boolean path) {
            int paintIndex = path ? 1 : 3;
            return new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    GlyphRouter.Pass pass = router.active();
                    if (pass == null || pass.mode == 0 || pass.reached || p.thisObject != pass.canvas
                            || !(pass.tag instanceof Draw draw)) return;
                    Paint paint = (Paint) p.args[paintIndex];
                    try {
                        Object[] nativeArgs = p.args.clone();
                        Paint replacement = router.primitive(p.thisObject, paint, path,
                                path ? p.args[0] : null,
                                path ? 0f : (float) p.args[1], path ? 0f : (float) p.args[2],
                                stroked.getBoolean(draw.view), (Path) nativeOutline.get(draw.view),
                                (target, nativePaint, outline) -> material(draw, nativePaint, outline),
                                () -> XposedBridge.invokeOriginalMethod(p.method, p.thisObject, nativeArgs));
                        if (!pass.reached) return;
                        draw.log("CLOCK_PREPARE_HOOK_REACHED", "primitive=" + pass.primitive);
                        if (replacement == null) {
                            if (pass.outcome != null) {
                                draw.outcome(pass.outcome);
                                draw.log("CLOCK_PAINT_REJECTED", "reason=" + pass.outcome);
                            }
                            return;
                        }
                        p.args[paintIndex] = replacement;
                        p.setObjectExtra(TRANSACTION, draw);
                        draw.outcome("shader");
                        draw.log("CLOCK_SHADER_APPLIED", "mode=" + draw.mode + " pass="
                                + pass.role.name().toLowerCase() + " nativeShadow=" + pass.nativeShadowDrawn
                                + " nativeBlur=" + (pass.opaque ? "replaced" : "none"));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError | OutOfMemoryError e) {
                        draw.glyph.clearOptics();
                        draw.glyph.retryAt = SystemClock.uptimeMillis() + 1000L;
                        draw.outcome(e.getClass().getSimpleName());
                        draw.log("CLOCK_DRAW_REJECTED", "reason=" + e.getClass().getSimpleName());
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.getObjectExtra(TRANSACTION) instanceof Draw draw && !p.hasThrowable()) {
                        draw.log("CLOCK_DRAW_COMMIT", "mode=" + draw.mode + " drawNs="
                                + (SystemClock.elapsedRealtimeNanos() - draw.started));
                    }
                }
            };
        }

        private Glyph glyph(TextView view) throws ReflectiveOperationException {
            if (!view.isAttachedToWindow() || !view.isShown() || view.getDisplay() == null
                    || view.getDisplay().getState() != Display.STATE_ON || view.getDisplay().getDisplayId() != 0) return null;
            View owner = null;
            for (ViewParent parent = view.getParent(); parent instanceof View ancestor; parent = ancestor.getParent()) {
                if (ancestor.getAlpha() != 1f) return null;
                if (owner != null || !abs.isInstance(ancestor)) continue;
                if (ancestor.getClass() != horizontal && ancestor.getClass() != vertical) return null;
                if (dozing.getBoolean(ancestor) || dozeAmount.getFloat(ancestor) != 0f
                        || mediaExpanded.getBoolean(ancestor)) return null;
                Object role = category.invoke(ancestor);
                if (!(role instanceof Enum<?>) || !"LOCK_SCREEN".equals(((Enum<?>) role).name())) return null;
                owner = ancestor;
            }
            if (owner == null || view.getAlpha() != 1f) return null;
            Glyph state = GLYPHS.get(view);
            if (state == null) {
                KeyguardManager lock = view.getContext().getSystemService(KeyguardManager.class);
                if (lock == null || GLYPHS.size() >= VISIBLE_GLYPH_LIMIT) return null;
                String id = view.getResources().getResourceEntryName(view.getId());
                if (!TIME_IDS.contains(id)) return null;
                state = new Glyph(lock, owner, id);
                GLYPHS.put(view, state);
                view.addOnAttachStateChangeListener(DETACH);
                event("CLOCK_OWNER_ATTACH", "family=" + owner.getClass().getSimpleName() + " slot=" + id);
            }
            if (!state.lock.isKeyguardLocked()) return null;
            state.nativeBlur = Boolean.TRUE.equals(blur.get(owner));
            return state;
        }

        private Shader material(Draw draw, Paint paint, Path outline) throws ReflectiveOperationException {
            TextView view = draw.view;
            if (draw.mode == 1) return GlyphFill.diagnosticFill(view.getTextSize());
            ClockBackdrop source = backdrop;
            ClockBackdrop.Placed placed = source == null ? null : source.forView(view);
            LockBackdropSource.Frame frame = placed == null ? null : placed.frame();
            Glyph glyph = draw.glyph;
            if (frame == null) {
                glyph.shader = null;
                glyph.frame = null;
                draw.outcome("wallpaper");
                draw.log("CLOCK_DRAW_REJECTED", "reason=wallpaper");
                return null;
            }
            Shape key = new Shape(view.getText().toString(), paint.getTypeface(), paint.getTextSize(),
                    paint.getTextScaleX(), paint.getTextSkewX(), paint.getFlags(),
                    paint.getTextAlign(), paint.getTextLocales(), paint.isElegantTextHeight(),
                    view.getFontFeatureSettings(), view.getLetterSpacing(), paint.getStrokeWidth(), paint.getStyle());
            if (key.text().isEmpty() || key.text().length() > 16) {
                draw.outcome("textLength");
                draw.log("CLOCK_DRAW_REJECTED", "reason=textLength");
                return null;
            }
            if (!key.equals(glyph.shape) && SystemClock.uptimeMillis() >= glyph.retryAt) {
                requestGeometry(view, glyph, key, paint, outline);
            }
            if (glyph.geometry == null) {
                draw.outcome("distancePending");
                draw.log("CLOCK_DRAW_REJECTED", "reason=distancePending");
                return null;
            }
            float gain = GlyphGlass.REFRACTION_GAIN * ClockSettings.factor(ConfigClient.override(ClockSettings.REFRACTION));
            float lit = ClockSettings.factor(ConfigClient.override(ClockSettings.LIGHT));
            if (glyph.shader == null || glyph.frame != frame || glyph.gain != gain || glyph.lit != lit) {
                glyph.shader = GlyphGlass.create(glyph.geometry, frame.bitmap(), frame.width(), frame.height(), gain, lit);
                glyph.frame = frame;
                glyph.gain = gain;
                glyph.lit = lit;
            }
            Matrix transform = glyph.matrix;
            transform.reset();
            // Glyph-local -> window (transformMatrixToGlobal) -> display (root location on screen).
            view.transformMatrixToGlobal(transform);
            transform.postTranslate(placed.rootLeft(), placed.rootTop());
            if (rotate.getBoolean(view)) {
                transform.preTranslate(view.getWidth(), 0);
                transform.preRotate(90f);
            }
            transform.preTranslate(translateX.getFloat(view), translateY.getFloat(view));
            if (GlyphGlass.position(glyph.shader, transform, placed.surfaceLeft(), placed.surfaceTop(),
                    glyph.matrixValues)) {
                draw.log("CLOCK_GLASS_MATERIAL", "gen=" + frame.revision() + " route=" + frame.route()
                        + " surface=" + placed.surfaceLeft() + "," + placed.surfaceTop() + " bevel="
                        + Math.round(glyph.geometry.bevel() * 10) / 10f);
                return glyph.shader;
            }
            draw.outcome("transform");
            draw.log("CLOCK_DRAW_REJECTED", "reason=transform");
            return null;
        }

        private void end(XC_MethodHook.MethodHookParam p) {
            Object extra = p.getObjectExtra(TRANSACTION);
            if (!(extra instanceof Draw draw)) return;
            router.end(draw.pass);
            if (draw.mode != 0 && !draw.pass.reached) {
                draw.outcome("recordingPrimitiveNotReached");
                draw.log("CLOCK_DRAW_REJECTED", "reason=recordingPrimitiveNotReached");
            }
            if (draw.diagnostic && !p.hasThrowable()) {
                try {
                    tracePath(draw.view, draw.canvas, noPaddingPath, rotate.getBoolean(draw.view));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    event("CLOCK_FALLBACK_NATIVE", e.getClass().getSimpleName());
                }
            }
        }

        private void tracePath(TextView view, Canvas canvas, Method path, boolean rotated)
                throws ReflectiveOperationException {
            Path nativePath = (Path) path.invoke(view);
            if (nativePath == null || nativePath.isEmpty()) return;
            int save = canvas.save();
            try {
                if (rotated) {
                    canvas.translate(view.getWidth(), 0);
                    canvas.rotate(90f);
                }
                canvas.drawPath(nativePath, OUTLINE);
            } finally {
                canvas.restoreToCount(save);
            }
            event("CLOCK_GLYPH_PATH_READY", "overlay=true");
        }
    }

    private static void requestGeometry(View view, Glyph glyph, Shape key, Paint paint, Path outline) {
        glyph.clearOptics();
        glyph.shape = key;
        Path path = new Path();
        if (outline == null) paint.getTextPath(key.text(), 0, key.text().length(), 0f, 0f, path);
        else if (!paint.getFillPath(outline, path)) path.set(outline);
        if (path.isEmpty()) return;
        WeakReference<View> reference = new WeakReference<>(view);
        DISTANCE.execute(() -> {
            GlyphGlass.Geometry result;
            try {
                result = GlyphGlass.rasterize(path);
            } catch (RuntimeException | OutOfMemoryError e) {
                event("CLOCK_FALLBACK_NATIVE", "distanceBudget");
                return;
            }
            if (result == null) return;
            MAIN.post(() -> {
                View active = reference.get();
                if (active == null || GLYPHS.get(active) != glyph || glyph.shape != key) return;
                glyph.geometry = result;
                active.invalidate();
            });
        });
    }

    private record Shape(String text, Typeface typeface, float size, float scale, float skew,
            int flags, Paint.Align align, android.os.LocaleList locales, boolean elegant,
            String features, float spacing, float strokeWidth, Paint.Style style) {}

    private static final class Draw {
        final TextView view;
        final Glyph glyph;
        final Canvas canvas;
        GlyphRouter.Pass pass;
        final long started = SystemClock.elapsedRealtimeNanos();
        final boolean diagnostic;
        final int mode;
        long traceId;

        Draw(TextView view, Glyph glyph, Canvas canvas, boolean diagnostic, int mode, boolean tracing) {
            this.view = view;
            this.glyph = glyph;
            this.canvas = canvas;
            this.diagnostic = diagnostic;
            this.mode = mode;
            traceId = tracing ? nextTraceId() : 0;
        }

        void outcome(String outcome) {
            if (outcome.equals(glyph.lastOutcome)) return;
            glyph.lastOutcome = outcome;
            if (traceId != 0) return;
            traceId = nextTraceId();
            glyph.tracedAt = SystemClock.uptimeMillis();
            log("CLOCK_MODE_REQUESTED", "mode=" + mode);
            log("CLOCK_DRAW_ADMITTED", "mode=" + mode);
            if (pass != null && pass.reached) log("CLOCK_PREPARE_HOOK_REACHED", "primitive=" + pass.primitive);
        }

        void log(String event, String details) {
            if (traceId != 0) trace(event, glyph.context + " tx=" + traceId, details);
        }
    }

    private static final class Glyph {
        final KeyguardManager lock;
        final WeakReference<View> owner;
        final String context;
        long tracedAt;
        int lastMode;
        String lastRejection;
        String lastOutcome;
        final Matrix matrix = new Matrix();
        final float[] matrixValues = new float[9];
        boolean nativeBlur;
        long retryAt;
        Shape shape;
        GlyphGlass.Geometry geometry;
        RuntimeShader shader;
        LockBackdropSource.Frame frame;
        float gain, lit;

        Glyph(KeyguardManager lock, View owner, String slot) {
            this.lock = lock;
            this.owner = new WeakReference<>(owner);
            context = "owner=" + Integer.toHexString(System.identityHashCode(owner)) + " family="
                    + owner.getClass().getSimpleName() + " slot=" + slot;
        }

        boolean shouldTrace(int mode, String rejection) {
            long now = SystemClock.uptimeMillis();
            if (lastMode == mode && java.util.Objects.equals(lastRejection, rejection)
                    && now - tracedAt < 3000) return false;
            tracedAt = now;
            lastMode = mode;
            lastRejection = rejection;
            return true;
        }

        void clearOptics() {
            shape = null;
            geometry = null;
            shader = null;
            frame = null;
        }
    }

    private static final View.OnAttachStateChangeListener DETACH = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View v) {}

        @Override public void onViewDetachedFromWindow(View v) {
            GLYPHS.remove(v);
            v.removeOnAttachStateChangeListener(this);
            event("CLOCK_OWNER_RELEASED", "detached");
        }
    };

    private ClockHooks() {}
}
