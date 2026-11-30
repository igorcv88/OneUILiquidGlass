package io.github.igorcv88.oneuiliquidglass.clock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * The primary lock wallpaper as a blurred texture, independent of any optical consumer.
 *
 * <p>Producer model adapted from WaEnhancerX Community (ConversationBackdropSource/BackdropEpoch):
 * one revision per wallpaper key, rendering on a single worker, stale completions dropped, the
 * last ready texture published atomically. Routes, in order of fidelity:</p>
 * <ol>
 *   <li>{@code engine}: SystemUI's ImageEngine draws its own frame into a module canvas
 *   (drawFrameOnCanvas on its in-memory down-scaled source, else drawFullQualityFrame — the path
 *   Samsung uses for wallpaper screenshots). Crop hint, cover fit, colour decor filter and dim are
 *   the native ones.</li>
 *   <li>{@code surface}: a copy of the wallpaper's own surface buffer only (never the screen).</li>
 *   <li>{@code wallpaperManager}: the stored image replayed through {@link NativeProjection} with
 *   crop hints and source scale observed from the engine's last surface draw. Without such an
 *   observation it reports unavailable rather than assuming a centre crop.</li>
 * </ol>
 * The texture is requested whenever a consumer asks for it, so enabling glass over an already drawn
 * wallpaper does not wait for the engine to redraw.
 */
final class LockBackdropSource {
    /** Texture scale relative to the wallpaper surface; the aspect ratio is kept exactly. */
    static final float TEXTURE_SCALE = .5f;
    /** Gaussian sigma of the transmitted blur, in surface pixels. */
    static final float BLUR_SIGMA_PIXELS = 7f;

    interface Engine {
        boolean mainLock();
        boolean visible();
        /** Surface frame in pixels, or null when the surface is not created. */
        int[] surfaceSize();
        /** True while the keyguard zoom animates or holds a non-identity scale. */
        boolean transforming();
        /** Everything that changes the native frame besides the image itself (dim, filter, type). */
        String stateKey();
        /** Native draw into {@code target}; returns the route used, or a "!reason" on failure. */
        String drawNative(Bitmap target);
        /** Copies the wallpaper surface buffer, scaled, into {@code target}; null or "!reason". */
        String copySurface(Bitmap target);
    }

    interface Replay {
        /** WallpaperManager replay with the observed native projection; null or "!reason". */
        String draw(Canvas canvas, Observation observation);
    }

    /** What the engine's last surface draw used: crop hints, source scale and source size. */
    record Observation(List<android.graphics.Rect> hints, float scale, int bitmapWidth, int bitmapHeight,
            int surfaceWidth, int surfaceHeight) {}

    record Frame(Bitmap bitmap, int width, int height, long revision, String route, Object engine) {}

    interface Listener {
        void backdropChanged(Frame frame);
        void backdropRejected(String stage, String reason, long revision, String route);
    }

    private final Executor worker, main;
    private final Replay replay;
    private final Listener listener;
    private final BackdropEpoch epoch = new BackdropEpoch();
    private WeakReference<Engine> engine = new WeakReference<>(null);
    private Observation observation;
    private long generation;
    private volatile Frame frame;
    private boolean working, pending, enabled;
    private int attempts;
    private String lastReason;

    LockBackdropSource(Executor worker, Executor main, Replay replay, Listener listener) {
        this.worker = worker;
        this.main = main;
        this.replay = replay;
        this.listener = listener;
    }

    /** Main thread. Any main-lock engine seen in a hook, drawn or not. */
    void attach(Engine candidate) {
        if (candidate == null || !candidate.mainLock()) return;
        if (engine.get() != candidate) {
            engine = new WeakReference<>(candidate);
            generation++;
        }
    }

    /** Main thread. A native surface draw happened: the content may have changed. */
    void nativeDrawn(Engine source, Observation seen) {
        attach(source);
        if (engine.get() != source) return;
        if (seen != null) observation = seen;
        generation++;
        if (enabled) request();
    }

    /** Main thread. Destroy, which/surface/dim change: drop the texture, rebuild on demand. */
    void invalidate(Engine source, boolean destroyed) {
        if (engine.get() != source) return;
        if (destroyed) engine = new WeakReference<>(null);
        generation++;
        frame = null;
        if (enabled && !destroyed) request();
    }

    void setEnabled(boolean on) {
        if (enabled == on) return;
        enabled = on;
        if (!on) {
            frame = null;
            epoch.update(null);
        }
    }

    /** Main thread. The ready texture for the current wallpaper key, else null (and a request). */
    Frame current() {
        if (!enabled) return null;
        Engine e = engine.get();
        if (e == null) { reject("forView", "noEngine"); return null; }
        Object key = key(e);
        if (key == null) { reject("forView", "noSurface"); return null; }
        Frame f = frame;
        if (f != null && f.engine == e && f.revision == epoch.revision() && Objects.equals(key, epoch.key())
                && epoch.ready()) return f;
        request();
        reject("forView", working ? "rendering" : attempts >= MAX_ATTEMPTS ? "producerFailed" : "stale");
        return null;
    }

    Engine engine() { return engine.get(); }

    /** Bounded retries per revision: a failed key is retried on later draws, not every frame forever. */
    static final int MAX_ATTEMPTS = 3;

    void request() {
        Engine e = engine.get();
        if (e == null || !enabled) return;
        Object key = key(e);
        if (key == null) return;
        if (epoch.update(key)) {
            frame = null;
            attempts = 0;
        } else if (epoch.ready() || attempts >= MAX_ATTEMPTS) {
            return;
        }
        if (working) {
            pending = true;
            return;
        }
        attempts++;
        start(e, key);
    }

    private Object key(Engine e) {
        int[] size = e.surfaceSize();
        if (size == null || size[0] <= 0 || size[1] <= 0) return null;
        return List.of(System.identityHashCode(e), generation, size[0], size[1], String.valueOf(e.stateKey()));
    }

    private void start(Engine e, Object key) {
        long token = epoch.revision();
        int[] size = e.surfaceSize();
        Observation seen = observation;
        working = true;
        worker.execute(() -> {
            Produced produced = produce(e, size[0], size[1], seen);
            main.execute(() -> finish(e, key, token, size, produced));
        });
    }

    private record Produced(Bitmap bitmap, String route, String reason) {}

    /** Worker thread. */
    Produced produce(Engine e, int width, int height, Observation seen) {
        android.graphics.Point t = NativeProjection.size(width, height, TEXTURE_SCALE);
        List<String> failures = new ArrayList<>(3);
        Bitmap soft;
        String route;
        try {
            soft = Bitmap.createBitmap(t.x, t.y, Bitmap.Config.ARGB_8888);
        } catch (RuntimeException | OutOfMemoryError oom) {
            return new Produced(null, null, "allocation");
        }
        route = attempt(e.drawNative(soft), soft, failures);
        if (route == null) {
            soft.eraseColor(0);
            route = attempt(e.copySurface(soft), soft, failures);
        }
        if (route == null && replay != null) {
            soft.eraseColor(0);
            route = seen == null ? fail(failures, "wallpaperManager:noProjection")
                    : attempt(replay.draw(new Canvas(soft), seen), soft, failures);
        }
        if (route == null) {
            soft.recycle();
            return new Produced(null, null, String.join(",", failures));
        }
        int[] pixels = new int[t.x * t.y];
        soft.getPixels(pixels, 0, t.x, 0, 0, t.x, t.y);
        BackdropBlur.gaussian(pixels, t.x, t.y, BLUR_SIGMA_PIXELS * TEXTURE_SCALE);
        soft.setPixels(pixels, 0, t.x, 0, 0, t.x, t.y);
        Bitmap uploaded = null;
        try {
            uploaded = soft.copy(Bitmap.Config.HARDWARE, false);
        } catch (RuntimeException unsupported) {
            // Host JVM or a missing GPU: the software texture is still a valid shader input.
        }
        if (uploaded != null) soft.recycle();
        return new Produced(uploaded != null ? uploaded : soft, route, null);
    }

    private static String fail(List<String> failures, String reason) {
        failures.add(reason);
        return null;
    }

    /** A route counts only if it produced opaque wallpaper pixels. */
    private static String attempt(String result, Bitmap target, List<String> failures) {
        if (result == null) return fail(failures, "unknown");
        if (result.startsWith("!")) return fail(failures, result.substring(1));
        if (!covered(target)) return fail(failures, result + ":empty");
        return result;
    }

    static boolean covered(Bitmap bitmap) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int[][] probes = {{w / 2, h / 2}, {w / 8, h / 8}, {w - 1 - w / 8, h - 1 - h / 8}, {w / 8, h - 1 - h / 8}};
        for (int[] p : probes) if ((bitmap.getPixel(p[0], p[1]) >>> 24) < 250) return false;
        return true;
    }

    private void finish(Engine e, Object key, long token, int[] size, Produced produced) {
        working = false;
        boolean current = Objects.equals(key, epoch.key()) && engine.get() == e;
        if (!epoch.complete(token, produced.bitmap != null) || !current) {
            if (produced.bitmap != null) produced.bitmap.recycle();
            reject("publish", "superseded", token, produced.route);
        } else if (produced.bitmap == null) {
            reject("publish", produced.reason, token, null);
        } else {
            Frame published = new Frame(produced.bitmap, size[0], size[1], token, produced.route, e);
            // The previous texture may still be referenced by a recorded display list: never recycle it.
            frame = published;
            lastReason = null;
            listener.backdropChanged(published);
        }
        if (pending) {
            pending = false;
            request();
        }
    }

    private void reject(String stage, String reason) {
        reject(stage, reason, epoch.revision(), null);
    }

    private void reject(String stage, String reason, long revision, String route) {
        String tag = stage + ":" + reason;
        if (tag.equals(lastReason)) return;
        lastReason = tag;
        listener.backdropRejected(stage, reason, revision, route);
    }

    /** Pure revision gate (WaEnhancerX Community BackdropEpoch). */
    static final class BackdropEpoch {
        private Object key;
        private long revision;
        private boolean ready;

        long revision() { return revision; }
        Object key() { return key; }
        boolean ready() { return ready && key != null; }

        boolean update(Object next) {
            if (Objects.equals(key, next)) return false;
            key = next;
            revision++;
            ready = false;
            return true;
        }

        boolean complete(long token, boolean success) {
            if (token != revision || key == null) return false;
            ready = success;
            return true;
        }
    }
}
