package io.github.igorcv88.oneuiliquidglass.clock;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Region;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.config.ProductFlags;
import java.lang.reflect.Method;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Subject segmentation for the depth effect, from Samsung's own wallpaper analysis.
 *
 * <p>Source: {@code WallpaperManager.semGetWallpaperBackgroundRegion(which, userId, sceneId,
 * rotation)} (the call the AOD's stretch solver makes through {@code aod.d26.C}), keyed by
 * {@code semGetWallpaperSceneId}. It runs on a worker, once per scene/display/rotation identity, and is
 * reused until that identity changes: no segmentation per frame. The deepsky ObjectCapture SDK lives
 * in the Dressroom process; here it is only probed and reported (no IPC producer in this build).</p>
 *
 * <p>The same framework method is hooked to relax the solver's obstacle ({@link DepthMask#relax}) for
 * every caller in SystemUI except this class, only while the depth flag is on.</p>
 */
final class DepthSource {
    static final int FLAG_LOCK = 2, FLAG_DISPLAY_PHONE = 4;
    record Mask(String identity, Region subject, Path path, Rect bounds, int width, int height) {}

    private static final ThreadLocal<Boolean> OWN_CALL = new ThreadLocal<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), r -> new Thread(r, "oulg-clock-depth"),
            new ThreadPoolExecutor.DiscardPolicy());
    private static final long CHECK_MS = 1000L;

    private static volatile Mask current;
    private static volatile String failedIdentity;
    private static long checkedAt;
    private static String lastSolverLog;

    static Mask current() {
        return current;
    }

    /** Main thread. Throttled identity check; the segmentation itself only runs on a new identity. */
    static void refresh(Context context, int width, int height, int rotation) {
        long now = SystemClock.uptimeMillis();
        if (now - checkedAt < CHECK_MS) return;
        checkedAt = now;
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        WORKER.execute(() -> load(app, width, height, rotation));
    }

    private static void load(Context context, int width, int height, int rotation) {
        WallpaperManager manager = WallpaperManager.getInstance(context);
        int user = android.os.Process.myUserHandle().hashCode();
        String scene;
        try {
            Method sceneId = WallpaperManager.class.getMethod("semGetWallpaperSceneId", int.class, int.class);
            scene = String.valueOf(sceneId.invoke(manager, FLAG_LOCK, user));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            report("noSceneApi", e.getClass().getSimpleName());
            return;
        }
        String identity = scene + "|" + width + "x" + height + "|r" + rotation;
        Mask mask = current;
        if (mask != null && mask.identity().equals(identity)) return;
        if (identity.equals(failedIdentity)) return;
        Region background = null;
        for (int which : new int[] {FLAG_LOCK, FLAG_LOCK | FLAG_DISPLAY_PHONE}) {
            background = region(manager, which, user, scene, rotation);
            if (background != null) break;
        }
        String rejection = rejection(background, width, height);
        if (rejection != null) {
            failedIdentity = identity;
            MAIN.post(() -> {
                current = null;
                ClockHooks.invalidateGlyphs();
            });
            report(rejection, "scene#" + Integer.toHexString(scene.hashCode()) + " display=" + width + "x" + height
                    + (background == null ? "" : " bounds=" + background.getBounds().toShortString()));
            return;
        }
        Region subject = DepthMask.subject(background);
        Mask next = new Mask(identity, subject, subject.getBoundaryPath(), subject.getBounds(), width, height);
        failedIdentity = null;
        // Geometry only: scene hash, rectangle count and subject bounds. No pixels.
        ClockHooks.event("CLOCK_DEPTH_MASK", "scene#" + Integer.toHexString(scene.hashCode()) + " rects="
                + DepthMask.rects(background) + " subject=" + next.bounds().toShortString() + " display=" + width
                + "x" + height + " objectCapture=" + objectCapture(context.getClassLoader()));
        MAIN.post(() -> {
            current = next;
            ClockHooks.invalidateGlyphs();
        });
    }

    /** Why a native region cannot serve as a mask, or null. */
    static String rejection(Region background, int width, int height) {
        if (background == null) return "noRegion";
        Rect bounds = background.getBounds();
        if (bounds.left != 0 || bounds.top != 0 || bounds.width() != width || bounds.height() != height) {
            return "regionSize";
        }
        Region subject = DepthMask.subject(background);
        if (subject.isEmpty()) return "noSubject";
        return null;
    }

    private static Region region(WallpaperManager manager, int which, int user, String scene, int rotation) {
        OWN_CALL.set(Boolean.TRUE);
        try {
            Method call = WallpaperManager.class.getMethod("semGetWallpaperBackgroundRegion",
                    int.class, int.class, String.class, int.class);
            Object bundle = call.invoke(manager, which, user, scene, rotation);
            return bundle instanceof Bundle b ? b.getParcelable("background_region", Region.class) : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        } finally {
            OWN_CALL.remove();
        }
    }

    static String objectCapture(ClassLoader loader) {
        try {
            Class.forName("com.samsung.android.app.sdk.deepsky.objectcapture.ObjectCaptureProvider", false, loader);
            return "present";
        } catch (ClassNotFoundException | LinkageError e) {
            return "absent";
        }
    }

    /**
     * Relax the stretch solver's obstacle for SystemUI's callers (AOD clock position/stretch); the
     * module's own mask query gets the native region. Off: the native result is returned untouched.
     */
    static void installSolverHook() {
        try {
            Method method = WallpaperManager.class.getMethod("semGetWallpaperBackgroundRegion",
                    int.class, int.class, String.class, int.class);
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (Boolean.TRUE.equals(OWN_CALL.get()) || p.hasThrowable()
                            || !ClockHooks.enabled(ProductFlags.CLOCK_DEPTH)) return;
                    if (!(p.getResult() instanceof Bundle in)) return;
                    Region background = in.getParcelable("background_region", Region.class);
                    if (background == null || DepthMask.subject(background).isEmpty()) return;
                    Bundle out = new Bundle(in);
                    out.putParcelable("background_region", DepthMask.relax(background, DepthMask.OVERLAP));
                    p.setResult(out);
                    String scene = String.valueOf(p.args[2]);
                    if (!scene.equals(lastSolverLog)) {
                        lastSolverLog = scene;
                        ClockHooks.event("CLOCK_DEPTH_SOLVER", "relaxed scene#" + Integer.toHexString(scene.hashCode())
                                + " overlap=" + DepthMask.OVERLAP);
                    }
                }
            });
        } catch (NoSuchMethodException | RuntimeException | LinkageError e) {
            report("noRegionApi", e.getClass().getSimpleName());
        }
    }

    private static void report(String reason, String detail) {
        ClockHooks.event("CLOCK_DEPTH_FALLBACK_NATIVE", "reason=" + reason + " " + detail);
    }

    private DepthSource() {}
}
