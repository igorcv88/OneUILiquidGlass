package io.github.igorcv88.oneuiliquidglass.diagnostics;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Window discovery restricted to the two Settings connectivity activities. */
public final class ConnectivityDialogProbe {
    private static boolean installed;

    private ConnectivityDialogProbe() {}

    public static synchronized void install(ClassLoader loader) {
        if (installed) return;
        installed = true;
        installOwner(loader, "com.samsung.android.settings.bluetooth.BluetoothScanDialog");
        installOwner(loader, "com.samsung.android.settings.wifi.WifiPickerDialog");
    }

    private static void installOwner(ClassLoader loader, String owner) {
        try {
            Class<?> type = Class.forName(owner, false, loader);
            if (!Activity.class.isAssignableFrom(type)) {
                Probe.log("CONNECTIVITY_DIALOG_HOOK", "owner=" + owner + " installed=false reason=not-activity");
                return;
            }
            XposedBridge.hookAllConstructors(type, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || p.thisObject.getClass() != type) return;
                    Activity activity = (Activity) p.thisObject;
                    if (de.robv.android.xposed.XposedHelpers.getAdditionalInstanceField(activity, KEY) != null) return;
                    Observer observer = new Observer();
                    de.robv.android.xposed.XposedHelpers.setAdditionalInstanceField(activity, KEY, observer);
                    activity.registerActivityLifecycleCallbacks(observer);
                }
            });
            Probe.log("CONNECTIVITY_DIALOG_HOOK", "owner=" + owner + " installed=true");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Probe.log("CONNECTIVITY_DIALOG_HOOK", "owner=" + owner + " installed=false error=" + e.getClass().getSimpleName());
        }
    }

    private static final String KEY = ConnectivityDialogProbe.class.getName();

    private static final class Observer implements android.app.Application.ActivityLifecycleCallbacks,
            View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        Activity activity;
        View decor;
        ViewTreeObserver traversal;
        boolean reported;

        @Override public void onActivityPostResumed(Activity resumed) {
            if (reported) return;
            activity = resumed;
            Window window = resumed.getWindow();
            View candidate = window == null ? null : window.peekDecorView();
            Probe.log("CONNECTIVITY_DIALOG_RESUMED", "owner=" + resumed.getClass().getName()
                    + " decor=" + (candidate != null));
            if (candidate == null || candidate == decor) return;
            stop();
            decor = candidate;
            decor.addOnAttachStateChangeListener(this);
            if (decor.isAttachedToWindow()) onViewAttachedToWindow(decor);
        }

        @Override public void onViewAttachedToWindow(View view) {
            ViewTreeObserver current = view.getViewTreeObserver();
            if (current == traversal || !current.isAlive()) return;
            if (traversal != null && traversal.isAlive()) traversal.removeOnPreDrawListener(this);
            traversal = current;
            traversal.addOnPreDrawListener(this);
        }

        @Override public void onViewDetachedFromWindow(View view) { stop(); }

        @Override public boolean onPreDraw() {
            if (activity.isFinishing()) { stop(); return true; }
            if (!decor.isLaidOut() || decor.getWidth() <= 0 || decor.getHeight() <= 0) return true;
            reported = true;
            Intent intent = activity.getIntent();
            try { report(activity, activity.getWindow(), decor, intent == null ? null : intent.getAction()); }
            catch (RuntimeException | LinkageError e) { Probe.error("CONNECTIVITY_DIALOG_DISCOVERY_FAILED", e); }
            finally { stop(); }
            return true;
        }

        private void stop() {
            if (traversal != null && traversal.isAlive()) traversal.removeOnPreDrawListener(this);
            if (decor != null) decor.removeOnAttachStateChangeListener(this);
            traversal = null;
            decor = null;
        }

        @Override public void onActivityDestroyed(Activity destroyed) {
            stop();
            destroyed.unregisterActivityLifecycleCallbacks(this);
            de.robv.android.xposed.XposedHelpers.removeAdditionalInstanceField(destroyed, KEY);
            activity = null;
        }
        @Override public void onActivityCreated(Activity a, Bundle state) {}
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityResumed(Activity a) {}
        @Override public void onActivityPaused(Activity a) {}
        @Override public void onActivityStopped(Activity a) {}
        @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
    }

    private static void report(Activity activity, Window window, View decor, String action) {
        Drawable background = decor.getBackground();
        WindowManager.LayoutParams attrs = window.getAttributes();
        StringBuilder shape = new StringBuilder();
        Drawable fill = background;
        if (fill instanceof InsetDrawable) fill = ((InsetDrawable) fill).getDrawable();
        if (fill instanceof GradientDrawable)
            shape.append(" radius=").append(((GradientDrawable) fill).getCornerRadius());
        if (background != null) {
            Outline outline = new Outline();
            background.getOutline(outline);
            Rect bounds = new Rect();
            if (outline.getRect(bounds)) shape.append(" outline=").append(bounds.toShortString());
        }
        View panel = decor.findViewById(android.R.id.content);
        Probe.log("CONNECTIVITY_DIALOG_DISCOVERY", "action=" + action + " activity=" + activity.getClass().getName()
                + " window=" + window.getClass().getName() + " type=" + attrs.type + " dim=" + attrs.dimAmount
                + " decor=" + decor.getClass().getName() + " size=" + decor.getWidth() + "x" + decor.getHeight()
                + " clip=" + decor.getClipToOutline() + " background="
                + (background == null ? "none" : background.getClass().getName()) + " fill="
                + (fill == null ? "none" : fill.getClass().getName()) + " content="
                + (panel == null ? "none" : panel.getClass().getName()) + shape + " surfaces=" + surfaces(decor, 0, new int[]{18}));
    }
    private static String surfaces(View view, int depth, int[] budget) {
        if (depth > 5 || budget[0]-- <= 0 || view.getWidth() <= 0 || view.getHeight() <= 0) return "";
        Drawable bg = view.getBackground();
        String out = "";
        if (bg != null) {
            Outline outline = new Outline();
            bg.getOutline(outline);
            Rect bounds = new Rect();
            out = view.getClass().getSimpleName() + "/" + bg.getClass().getSimpleName() + "/"
                    + view.getWidth() + "x" + view.getHeight() + "/" + view.getClipToOutline()
                    + (outline.getRect(bounds) ? "/" + bounds.toShortString() + "/r" + outline.getRadius() : "") + ";";
        }
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount() && budget[0] > 0; i++)
                out += surfaces(group.getChildAt(i), depth + 1, budget);
        }
        return out;
    }
}
