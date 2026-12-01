package io.github.igorcv88.oneuiliquidglass.clock;

import android.content.ContentProvider;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Binder;
import android.os.Bundle;
import android.util.Log;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Dressroom-process side of the depth effect. The deepsky ObjectCapture SDK ships inside
 * Dressroom (not SystemUI), so segmentation runs there, on request.
 *
 * <p>Entry point: {@code DressRoomProvider} (exported, guarded by WRITE_SECURE_SETTINGS, which
 * SystemUI holds). A {@code call(METHOD, identity, null)} on it is answered here before the
 * provider sees it; any other method goes to Dressroom untouched. The caller must be SystemUI's uid.
 * The image is the lock wallpaper projected onto the display exactly like the glass backdrop
 * ({@link ManagerBackdrop}), so the mask needs no further alignment. Reply: an 8-bit coverage mask
 * (deflated) with its size; one result is cached per identity. Nothing of the image or the mask is
 * logged.</p>
 */
public final class DepthProducer {
    public static final String PACKAGE = "com.samsung.android.app.dressroom";
    static final String AUTHORITY = "com.samsung.android.app.dressroom.provider";
    static final String PROVIDER = "com.samsung.android.app.dressroom.provider.DressRoomProvider";
    static final String METHOD = "oulg.clock.subjectMask";
    static final String CAPTURE = "com.samsung.android.app.sdk.deepsky.objectcapture.ObjectCaptureProvider";
    /** Mask resolution relative to the display: half, as a compromise of segmentation cost and edge. */
    static final float SCALE = .5f;
    private static final String TAG = "OULG_CLOCK";

    private static String cachedIdentity;
    private static Bundle cached;
    private static boolean installed;

    public static synchronized void install(ClassLoader dressroom) {
        if (installed) return;
        installed = true;
        try {
            XposedHelpers.findAndHookMethod(ContentProvider.class, "call", String.class, String.class, String.class,
                    Bundle.class, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            if (!METHOD.equals(p.args[1]) || !PROVIDER.equals(p.thisObject.getClass().getName())) return;
                            Context context = ((ContentProvider) p.thisObject).getContext();
                            p.setResult(answer(context, dressroom, (String) p.args[2]));
                        }
                    });
            // DressRoomProvider overrides the 3-argument call(); hook it too in case a caller path
            // reaches it without the base 4-argument method.
            XposedHelpers.findAndHookMethod(PROVIDER, dressroom, "call", String.class, String.class, Bundle.class,
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            if (!METHOD.equals(p.args[0])) return;
                            Context context = ((ContentProvider) p.thisObject).getContext();
                            p.setResult(answer(context, dressroom, (String) p.args[1]));
                        }
                    });
            Log.i(TAG, "CLOCK_DEPTH_PRODUCER installed");
        } catch (RuntimeException | LinkageError e) {
            Log.i(TAG, "CLOCK_DEPTH_PRODUCER unavailable " + e.getClass().getSimpleName());
        }
    }

    static Bundle error(String reason) {
        Bundle b = new Bundle();
        b.putString("error", reason);
        return b;
    }

    private static synchronized Bundle answer(Context context, ClassLoader loader, String identity) {
        if (context == null) return error("noContext");
        String[] callers = context.getPackageManager().getPackagesForUid(Binder.getCallingUid());
        boolean systemUi = false;
        if (callers != null) for (String c : callers) systemUi |= "com.android.systemui".equals(c);
        if (!systemUi) return error("caller");
        if (identity != null && identity.equals(cachedIdentity) && cached != null) return cached;
        long token = Binder.clearCallingIdentity();
        try {
            Bundle result = segment(context, loader);
            if (!result.containsKey("error")) {
                cachedIdentity = identity;
                cached = result;
            }
            return result;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static Bundle segment(Context context, ClassLoader loader) {
        ManagerBackdrop source = new ManagerBackdrop(context);
        int[] display = source.surfaceSize();
        if (display == null) return error("noDisplay");
        int w = Math.max(1, Math.round(display[0] * SCALE)), h = Math.max(1, Math.round(display[1] * SCALE));
        Bitmap image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Object capture = null;
        try {
            String route = source.drawNative(image);
            if (route == null || route.startsWith("!")) return error("wallpaper:" + route);
            Class<?> provider = Class.forName(CAPTURE, true, loader);
            capture = provider.getMethod("getInstance", Context.class).invoke(null, context.getApplicationContext());
            Method supported = capture.getClass().getMethod("isObjectCaptureSupported");
            if (!Boolean.TRUE.equals(supported.invoke(capture))) return error("unsupported");
            capture.getClass().getMethod("init").invoke(capture);
            Object result = capture.getClass().getMethod("capture", Bitmap.class).invoke(capture, image);
            if (result == null || !Boolean.TRUE.equals(result.getClass().getMethod("getIsCaptured").invoke(result))) {
                return error("noSubject");
            }
            byte[] mask = new byte[w * h];
            Object output = result.getClass().getMethod("getOutput").invoke(result);
            List<?> objects = (List<?>) result.getClass().getMethod("getObjects").invoke(result);
            if (output != null) merge(mask, output, w, h);
            else if (objects != null) for (Object o : objects) merge(mask, o, w, h);
            float covered = SubjectMask.coverage(mask);
            if (covered <= 0f) return error("emptyMask");
            Bundle b = new Bundle();
            b.putInt("width", w);
            b.putInt("height", h);
            b.putInt("displayWidth", display[0]);
            b.putInt("displayHeight", display[1]);
            b.putByteArray("mask", SubjectMask.deflate(mask));
            b.putString("route", "objectCapture+" + route);
            b.putFloat("coverage", covered);
            return b;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError | OutOfMemoryError e) {
            return error("capture:" + e.getClass().getSimpleName());
        } finally {
            image.recycle();
            if (capture != null) {
                try {
                    capture.getClass().getMethod("release").invoke(capture);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // The SDK frees its model on its own when the process goes.
                }
            }
        }
    }

    private static void merge(byte[] mask, Object info, int w, int h) throws ReflectiveOperationException {
        Bitmap cutout = (Bitmap) info.getClass().getMethod("getObjBitmap").invoke(info);
        Rect bounds = (Rect) info.getClass().getMethod("getBoundRect").invoke(info);
        byte[] part = SubjectMask.fromCutout(cutout, bounds, w, h);
        for (int i = 0; i < mask.length; i++) if ((part[i] & 0xff) > (mask[i] & 0xff)) mask[i] = part[i];
    }

    private DepthProducer() {}
}
