package io.github.igorcv88.oneuiliquidglass.clock;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Observe OEM lifecycle without modifying arguments, results or exceptions.
 * Discover the actual SDK implementation through the provider contract, not guessed package names.
 */
final class DressroomDepthGate {
    private static final DepthSdkOwnership OWNER = new DepthSdkOwnership();
    private static final ThreadLocal<Boolean> MODULE = new ThreadLocal<>();
    private static final Set<Class<?>> OBSERVED = new HashSet<>();
    private static volatile boolean ready;
    private static boolean installed;

    static synchronized void install(ClassLoader loader) {
        if (installed) return;
        installed = true;
        try {
            XC_MethodHook open = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    OWNER.editorOpened(p.args[0]);
                }
            };
            XC_MethodHook close = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!p.hasThrowable()) OWNER.editorClosed(p.args[0]);
                }
            };
            XposedBridge.hookMethod(Instrumentation.class.getMethod("callActivityOnCreate", Activity.class, Bundle.class), open);
            XposedBridge.hookMethod(Instrumentation.class.getMethod("callActivityOnStart", Activity.class), open);
            XposedBridge.hookMethod(Instrumentation.class.getMethod("callActivityOnStop", Activity.class), close);
            XposedBridge.hookMethod(Instrumentation.class.getMethod("callActivityOnDestroy", Activity.class), close);
            Class<?> provider = Class.forName(ObjectCaptureContract.PROVIDER, false, loader);
            XposedBridge.hookMethod(provider.getMethod("getInstance", Context.class), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (!p.hasThrowable() && p.getResult() != null) observe(p.getResult().getClass());
                }
            });
            ready = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.i("OULG_CLOCK", "CLOCK_DEPTH_GUARD unavailable=" + e.getClass().getSimpleName());
        }
        Log.i("OULG_CLOCK", "CLOCK_DEPTH_GUARD lifecycle=" + ready);
    }

    private static synchronized void observe(Class<?> type) {
        if (OBSERVED.contains(type)) return;
        java.util.ArrayList<XC_MethodHook.Unhook> hooks = new java.util.ArrayList<>();
        try {
            Method init = type.getMethod("init");
            Method capture = type.getMethod("capture", Bitmap.class);
            Method release = type.getMethod("release");
            XC_MethodHook claim = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!Boolean.TRUE.equals(MODULE.get())) OWNER.nativeClaim(p.thisObject);
                }
            };
            hooks.add(XposedBridge.hookMethod(init, claim));
            hooks.add(XposedBridge.hookMethod(capture, claim));
            hooks.add(XposedBridge.hookMethod(release, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!Boolean.TRUE.equals(MODULE.get()))
                        p.setObjectExtra("oulg.depth.nativeRelease", OWNER.nativeClaim(p.thisObject));
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Object token = p.getObjectExtra("oulg.depth.nativeRelease");
                    if (!p.hasThrowable() && token instanceof Long n) OWNER.nativeReleased(p.thisObject, n);
                }
            }));
            OBSERVED.add(type);
            Log.i("OULG_CLOCK", "CLOCK_DEPTH_GUARD observed=" + type.getSimpleName());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            for (XC_MethodHook.Unhook hook : hooks) hook.unhook();
            Log.i("OULG_CLOCK", "CLOCK_DEPTH_GUARD unobserved=" + type.getSimpleName());
        }
    }

    static boolean available() { return ready && OWNER.available(); }
    static synchronized DepthSdkOwnership.Lease begin(Object engine) {
        if (!ready || !OBSERVED.contains(engine.getClass())) return null;
        DepthSdkOwnership.Lease lease = OWNER.begin(engine);
        if (lease != null) MODULE.set(true);
        return lease;
    }
    static boolean mayContinue(DepthSdkOwnership.Lease lease) { return OWNER.mayContinue(lease); }
    static boolean owns(DepthSdkOwnership.Lease lease) { return OWNER.owns(lease); }
    static void end(DepthSdkOwnership.Lease lease) { MODULE.remove(); OWNER.end(lease); }
    private DressroomDepthGate() {}
}
