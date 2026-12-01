package io.github.igorcv88.oneuiliquidglass.clock;

import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import java.lang.reflect.Method;

/**
 * The scene the lock wallpaper shows now, as an opaque token for texture and mask identities
 * (round 12, rotating wallpapers).
 *
 * <p>A rotating collection (custompack, {@code UnifiedWallpaperService}, type 3) keeps the same
 * wallpaper ids while the photo changes: round-12 evidence showed three scene ids over 18 queries
 * with every composition served from one generation, i.e. the previous photo refracted. Contract
 * (AOD {@code GetWallpaperSceneIdUseCase}): {@code WallpaperManager.semGetWallpaperSceneId(which,
 * userId)} with {@code which = FLAG_LOCK | FLAG_DISPLAY_PHONE} (6); the reply is a String or
 * null.</p>
 *
 * <p>When the API is unavailable or answers nothing, the token is a wake epoch (incremented on every
 * screen-on), so a rotating wallpaper's texture and mask are never reused across a lock/wake cycle.
 * Only the token is logged, hashed; never an image.</p>
 */
final class WallpaperScene {
    static final int WHICH_LOCK_PHONE = 2 | 4;
    private static final long CACHE_MS = 250L;
    private static String cached;
    private static long cachedAt;
    private static volatile int wakeEpoch;
    private static boolean registered;
    private static String lastLogged;

    /** Raw scene id or null (API missing, or no scene). */
    static String sceneId(Context context) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context);
            Method m = WallpaperManager.class.getMethod("semGetWallpaperSceneId", int.class, int.class);
            int user = android.os.Process.myUserHandle().hashCode();
            Object id = m.invoke(wm, WHICH_LOCK_PHONE, user);
            if (id == null) id = m.invoke(wm, ManagerBackdrop.FLAG_LOCK, user);
            String s = id == null ? null : String.valueOf(id);
            return s == null || s.isEmpty() || "null".equals(s) ? null : s;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    /**
     * Identity token: "s" + hash of the scene id, or "w" + wake epoch when there is none. Cached for
     * a quarter second (several draws per frame ask).
     */
    static synchronized String token(Context context) {
        register(context);
        long now = SystemClock.uptimeMillis();
        if (cached != null && now - cachedAt < CACHE_MS) return cached;
        String scene = sceneId(context);
        cached = scene != null ? "s" + Integer.toHexString(scene.hashCode()) : "w" + wakeEpoch;
        cachedAt = now;
        if (!cached.equals(lastLogged)) {
            lastLogged = cached;
            ClockHooks.trace("CLOCK_SCENE", "token=" + cached, "source=" + (scene != null ? "sceneId" : "wakeEpoch"));
        }
        return cached;
    }

    static synchronized void forget() {
        cached = null;
    }

    static int wakeEpoch() {
        return wakeEpoch;
    }

    private static void register(Context context) {
        if (registered || context == null) return;
        registered = true;
        try {
            Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) wakeEpoch++;
                    forget();
                }
            }, filter, Context.RECEIVER_NOT_EXPORTED);
        } catch (RuntimeException e) {
            // No receiver: the scene id alone (or the wallpaper ids) identify the texture.
        }
    }

    /** Wallpaper types whose photo changes without an id change (custompack / multipack). */
    static boolean rotating(int type) {
        return type == 3;
    }

    private WallpaperScene() {}
}
