package io.github.igorcv88.oneuiliquidglass.clock;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import io.github.igorcv88.oneuiliquidglass.glass.LayerCapture;
import java.util.function.BooleanSupplier;

/**
 * Backdrop route D: the composited layers below every SystemUI window ({@link LayerCapture}), i.e.
 * the wallpaper as SurfaceFlinger shows it, whatever service draws it. Display space, so the
 * texture is the display (origin 0). Taken once per wallpaper identity and display size, only on
 * the shown, unlocked-transition-free lock screen, and reused while that identity holds: no capture
 * per frame. Secure frames are refused. Full refraction (the texture feeds GlyphGlass).
 */
final class CaptureBackdrop implements LockBackdropSource.Engine {
    interface Capturer {
        LayerCapture.Result capture(int displayId, Rect crop, float scale);
    }

    static final long TIMEOUT_MS = 600;
    private final Context context;
    private final BooleanSupplier ready;
    private final Capturer capturer;
    private String idCache;
    private long idAt;
    /** Last capture latency, for the route log. */
    volatile long lastMs = -1;

    CaptureBackdrop(Context context, BooleanSupplier ready, Capturer capturer) {
        this.context = context;
        this.ready = ready;
        this.capturer = capturer;
    }

    static CaptureBackdrop of(Context context, BooleanSupplier ready) {
        return new CaptureBackdrop(context, ready, (display, crop, scale) ->
                LayerCapture.belowProcess(display, crop, scale, TIMEOUT_MS));
    }

    @Override public boolean mainLock() { return true; }
    @Override public boolean visible() { return false; }
    @Override public boolean alive() { return true; }
    @Override public boolean preview() { return false; }
    @Override public float[] wallpaperOffsets() { return new float[] {0f, 0f}; }
    @Override public boolean transforming() { return false; }
    @Override public String stateKey() { return "capture"; }

    @Override public String wallpaperIdentity() {
        long now = SystemClock.uptimeMillis();
        if (idCache != null && now - idAt < 1000) return idCache;
        String id;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context);
            id = "cap:" + wm.getWallpaperId(WallpaperManager.FLAG_LOCK) + ":" + wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        } catch (RuntimeException e) {
            id = "cap:unknown";
        }
        idCache = id;
        idAt = now;
        return id;
    }

    void forgetIdentity() {
        idCache = null;
    }

    @Override public int[] surfaceSize() {
        android.hardware.display.DisplayManager dm = context.getSystemService(android.hardware.display.DisplayManager.class);
        android.view.Display display = dm == null ? null : dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
        if (display == null) return null;
        android.graphics.Point real = new android.graphics.Point();
        display.getRealSize(real);
        return real.x > 0 && real.y > 0 ? new int[] {real.x, real.y} : null;
    }

    @Override public String drawNative(Bitmap target) {
        if (!ready.getAsBoolean()) return "!capture:notOnLockScreen";
        int[] size = surfaceSize();
        if (size == null) return "!capture:noDisplay";
        long t0 = SystemClock.uptimeMillis();
        LayerCapture.Result r = capturer.capture(android.view.Display.DEFAULT_DISPLAY, new Rect(0, 0, size[0], size[1]),
                target.getWidth() / (float) size[0]);
        lastMs = SystemClock.uptimeMillis() - t0;
        if (r == null || r.bitmap() == null) return "!capture:" + (r == null ? "unknown" : r.error());
        Bitmap shot = r.bitmap();
        Bitmap soft = shot.getConfig() == Bitmap.Config.HARDWARE ? shot.copy(Bitmap.Config.ARGB_8888, false) : shot;
        try {
            if (soft == null) return "!capture:readback";
            new Canvas(target).drawBitmap(soft, new Rect(0, 0, soft.getWidth(), soft.getHeight()),
                    new Rect(0, 0, target.getWidth(), target.getHeight()), new Paint(Paint.FILTER_BITMAP_FLAG));
            return "capture:belowSystemUi";
        } finally {
            if (soft != null && soft != shot) soft.recycle();
            shot.recycle();
        }
    }

    @Override public String copySurface(Bitmap target) {
        return "!capture:noSurface";
    }
}
