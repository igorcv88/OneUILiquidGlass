package io.github.igorcv88.oneuiliquidglass.hooks;

import android.database.Cursor;
import android.graphics.Point;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import io.github.igorcv88.oneuiliquidglass.Config;
import io.github.igorcv88.oneuiliquidglass.diagnostics.Probe;
import io.github.igorcv88.oneuiliquidglass.glass.Tuning;

/** Changes only the corner carrier built by Quick Tools' native blur update. */
public final class QuickToolsHooks {
    private static final String PANEL = Config.QUICK_TOOLS_PACKAGE + ".controlpanel.SGPControlPanelView";
    private static final long SUPPORTED_VERSION = 942300000L;
    private static final int CONTAINER = 0x7f0900ef;
    private static final int WINDOW_TYPE = 2280;
    private static final String TAGGED = QuickToolsHooks.class.getName() + ".tagged";
    private static final ThreadLocal<Boolean> UPDATING = new ThreadLocal<>();

    public static boolean admits(String pkg, String process) {
        return Config.QUICK_TOOLS_PACKAGE.equals(pkg) && pkg.equals(process);
    }

    public static void install(ClassLoader loader) {
        try {
            Class<?> panel = Class.forName(PANEL, false, loader);
            Class<?> builder = Class.forName("android.view.SemBlurInfo$Builder", false, loader);
            Method update = panel.getDeclaredMethod("e");
            Method open = panel.getDeclaredMethod("c", int.class, Point.class, Point.class);
            Method attach = panel.getDeclaredMethod("onAttachedToWindow");
            Method corner = builder.getDeclaredMethod("setBackgroundCornerRadius", float.class);
            if (update.getReturnType() != void.class || open.getReturnType() != void.class
                    || corner.getReturnType() != builder) return;
            update.setAccessible(true);
            XposedBridge.hookMethod(corner, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!Boolean.TRUE.equals(UPDATING.get()) || (float) p.args[0] != 81f) return;
                    p.args[0] = 81.75f;
                }
            });
            XposedBridge.hookMethod(update, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    p.setObjectExtra(TAGGED, UPDATING.get());
                    boolean enabled = enabled((View) p.thisObject);
                    UPDATING.set(enabled);
                    XposedHelpers.setAdditionalInstanceField(p.thisObject, TAGGED, enabled);
                }

                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Boolean previous = (Boolean) p.getObjectExtra(TAGGED);
                    if (previous == null) UPDATING.remove();
                    else UPDATING.set(previous);
                }
            });
            XposedBridge.hookMethod(attach, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable()) return;
                    if (enabled((View) p.thisObject) || Boolean.TRUE.equals(
                            XposedHelpers.getAdditionalInstanceField(p.thisObject, TAGGED))) {
                        refresh(update, p.thisObject);
                    }
                }
            });
            XposedBridge.hookMethod(open, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    boolean enabled = enabled((View) p.thisObject);
                    boolean tagged = Boolean.TRUE.equals(
                            XposedHelpers.getAdditionalInstanceField(p.thisObject, TAGGED));
                    if (enabled != tagged) refresh(update, p.thisObject);
                }
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Probe.error("QUICK_TOOLS_INSTALL_FAILED", e);
        }
    }

    private static void refresh(Method update, Object panel) {
        try {
            update.invoke(panel);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Probe.error("QUICK_TOOLS_REFRESH_FAILED", e);
        }
    }

    private static boolean enabled(View panel) {
        try {
            if (!PANEL.equals(panel.getClass().getName())) return false;
            if (!(panel.getLayoutParams() instanceof WindowManager.LayoutParams)) return false;
            WindowManager.LayoutParams window = (WindowManager.LayoutParams) panel.getLayoutParams();
            if (window.type != WINDOW_TYPE || !"ThumbsUpControlPanel".contentEquals(window.getTitle())
                    || !(panel.findViewById(CONTAINER) instanceof FrameLayout)) return false;
            var context = panel.getContext();
            if (context.getPackageManager().getPackageInfo(Config.QUICK_TOOLS_PACKAGE, 0)
                    .getLongVersionCode() != SUPPORTED_VERSION) return false;
            if (!Tuning.quickToolsCompositorReady()) return false;
            try (Cursor cursor = context.getContentResolver().query(
                    Config.QUICK_TOOLS_CONFIG, null, null, null, null)) {
                return cursor != null && cursor.moveToFirst() && cursor.getInt(0) == 1;
            }
        } catch (Exception | LinkageError e) {
            return false;
        }
    }

    private QuickToolsHooks() {}
}
