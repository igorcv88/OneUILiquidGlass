package io.github.igorcv88.oneuiliquidglass.clock;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import io.github.igorcv88.oneuiliquidglass.config.ConfigClient;
import io.github.igorcv88.oneuiliquidglass.config.ProductFlags;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Only the static DZIF image engine on the primary lock wallpaper surface. */
final class ClockBackdrop {
    private static final String PACKAGE = "com.android.systemui.wallpaper.";
    private static final String IMAGE = PACKAGE + "engines.image.";
    private static final int MAIN_LOCK = 6;
    private static final int MAX_EDGE = 1440;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    record Frame(Bitmap bitmap, int width, int height, WeakReference<Object> engine) {}

    private final Field source, wallpaperType, paint, animator, animationScale, sizeWarning;
    private final Method visible, which, supplier, filterData, scrolling, nearestCrop, playing;
    private final Class<?> managerSupplier;
    private volatile Frame frame;
    private WeakReference<Bitmap> previous = new WeakReference<>(null);
    private int previousWidth;
    private int previousHeight;
    private Rect previousCrop;
    private Object previousFilter;

    ClockBackdrop(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> engine = ClockContract.owned(loader, IMAGE + "ImageEngine");
        Class<?> state = ClockContract.owned(loader, IMAGE + "ImageEngine$DrawState");
        Class<?> engineBase = ClockContract.owned(loader, PACKAGE + "engines.WallpaperEngine");
        Class<?> animation = ClockContract.owned(loader, PACKAGE + "engines.WallpaperAnimator");
        Class<?> imageSource = ClockContract.owned(loader, IMAGE + "ImageSource");
        Class<?> imageSupplier = ClockContract.owned(loader, IMAGE + "ImageSource$ImageSupplier");
        Class<?> cropHelper = ClockContract.owned(loader, PACKAGE + "utils.IntelligentCropHelper");
        managerSupplier = ClockContract.owned(loader, IMAGE + "WallpaperManagerImageSupplier");
        source = ClockContract.field(engine, "mWallpaperSource", imageSource);
        wallpaperType = ClockContract.field(imageSource, "mWallpaperType", int.class);
        paint = ClockContract.field(engine, "mBitmapPaint", Paint.class);
        animator = ClockContract.field(engine, "mWallpaperAnimator", animation);
        animationScale = ClockContract.field(animation, "mCurrentScale", float.class);
        sizeWarning = ClockContract.field(engine, "mIsWallpaperSizeWarningEnabled", boolean.class);
        visible = ClockContract.method(engineBase, "isVisible", boolean.class);
        which = ClockContract.method(engineBase, "getWhich", int.class);
        supplier = ClockContract.method(imageSource, "getSupplier", imageSupplier);
        filterData = ClockContract.method(managerSupplier, "getFilterData", String.class);
        scrolling = ClockContract.method(managerSupplier, "supportWallpaperScrolling", boolean.class);
        nearestCrop = ClockContract.method(cropHelper, "getNearestCropHint", Rect.class, Point.class, ArrayList.class);
        playing = ClockContract.method(animation, "isPlaying", boolean.class);
        Method draw = ClockContract.method(engine, "drawFrameOnCanvas", state,
                Canvas.class, long.class, Rect.class, Bitmap.class, ArrayList.class, float.class);
        Method destroy = ClockContract.method(engine, "onDestroy", void.class);
        Method whichChanged = ClockContract.method(engine, "onWhichChanged", void.class, int.class);
        Method surfaceDestroyed = ClockContract.method(engine, "onSurfaceDestroyed", void.class,
                android.view.SurfaceHolder.class);
        Method surfaceChanged = ClockContract.method(engine, "onSurfaceChanged", void.class,
                android.view.SurfaceHolder.class, int.class, int.class, int.class);
        Method dimChanged = ClockContract.method(engine, "onApplyDarkModeDimSettingChanged", void.class);
        Method scaleChanged = ClockContract.method(animation, "onTransitionScaleChanged", void.class, float.class);

        List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
        try {
            hooks.add(XposedBridge.hookMethod(draw, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.args[0] != null || !ClockHooks.enabled(ProductFlags.CLOCK_GLASS)) return;
                    try {
                        if ((int) which.invoke(p.thisObject) != MAIN_LOCK) return;
                        if (p.hasThrowable() || p.getResult() == null) {
                            clear(p.thisObject);
                            return;
                        }
                        publish(p.thisObject, (Rect) p.args[2], (Bitmap) p.args[3],
                                (ArrayList<?>) p.args[4], (float) p.args[5]);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError | OutOfMemoryError e) {
                        clear(p.thisObject);
                        ClockHooks.event("CLOCK_BACKDROP_UNAVAILABLE", e.getClass().getSimpleName());
                    }
                }
            }));
            XC_MethodHook clear = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    clear(p.thisObject);
                }
            };
            for (Method method : List.of(destroy, whichChanged, surfaceDestroyed, surfaceChanged, dimChanged)) {
                hooks.add(XposedBridge.hookMethod(method, clear));
            }
            hooks.add(XposedBridge.hookMethod(scaleChanged, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) throws IllegalAccessException {
                    Frame f = frame;
                    Object engine = f == null ? null : f.engine.get();
                    if (engine != null && animator.get(engine) == p.thisObject) notifyViews();
                }
            }));
        } catch (RuntimeException | LinkageError e) {
            for (XC_MethodHook.Unhook hook : hooks) hook.unhook();
            throw e;
        }
    }

    private synchronized void publish(Object engine, Rect bounds, Bitmap input, ArrayList<?> hints,
            float sourceScale) throws ReflectiveOperationException {
        Object image = source.get(engine);
        Object currentSupplier = supplier.invoke(image);
        if (bounds == null || bounds.left != 0 || bounds.top != 0 || bounds.isEmpty()
                || input == null || input.isRecycled() || input.getConfig() == Bitmap.Config.HARDWARE
                || input.getColorSpace() == null || !input.getColorSpace().isSrgb()
                || sourceScale != 1f || wallpaperType.getInt(image) != 0
                || sizeWarning.getBoolean(engine) || currentSupplier.getClass() != managerSupplier
                || Boolean.TRUE.equals(scrolling.invoke(currentSupplier))
                || !android.text.TextUtils.isEmpty((String) filterData.invoke(currentSupplier))) {
            clear(engine);
            return;
        }

        Rect crop = (Rect) nearestCrop.invoke(null, new Point(bounds.width(), bounds.height()), hints);
        if (crop == null) crop = new Rect(0, 0, input.getWidth(), input.getHeight());
        else {
            crop = new Rect(crop);
            if (!crop.intersect(0, 0, input.getWidth(), input.getHeight())) { clear(engine); return; }
        }

        int width = bounds.width(), height = bounds.height();
        Paint nativePaint = (Paint) paint.get(engine);
        Object filter = nativePaint.getColorFilter();
        Frame old = frame;
        if (old != null && old.engine.get() == engine && previous.get() == input
                && previousWidth == width && previousHeight == height && crop.equals(previousCrop)
                && java.util.Objects.equals(filter, previousFilter)) return;

        float reduction = Math.min(1f, MAX_EDGE / (float) Math.max(width, height));
        int w = Math.max(1, Math.round(width * reduction));
        int h = Math.max(1, Math.round(height * reduction));
        float fit = Math.max(width / (float) crop.width(), height / (float) crop.height());
        Matrix m = new Matrix();
        m.setScale(fit, fit);
        m.preTranslate(-crop.left, -crop.top);
        m.postTranslate(Math.round((width - crop.width() * fit) * .5f),
                Math.round((height - crop.height() * fit) * .5f));
        m.postScale(w / (float) width, h / (float) height);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new Canvas(bitmap).drawBitmap(input, m, new Paint(nativePaint));
        if (!ClockHooks.enabled(ProductFlags.CLOCK_GLASS)) return;
        frame = new Frame(bitmap, width, height, new WeakReference<>(engine));
        previous = new WeakReference<>(input);
        previousWidth = width;
        previousHeight = height;
        previousCrop = crop;
        previousFilter = filter;
        ClockHooks.event("CLOCK_BACKDROP_READY", "staticEngine bounds=" + width + "x" + height);
        notifyViews();
    }

    Frame forView(View view) throws ReflectiveOperationException {
        Frame current = frame;
        Object engine = current == null ? null : current.engine.get();
        if (engine == null || !Boolean.TRUE.equals(visible.invoke(engine))) return null;
        Object animation = animator.get(engine);
        if (animation != null && (animationScale.getFloat(animation) != 1f
                || Boolean.TRUE.equals(playing.invoke(animation)))) return null;
        if (view.getDisplay() == null || view.getDisplay().getDisplayId() != 0
                || view.getDisplay().getRotation() != Surface.ROTATION_0) return null;
        View root = view.getRootView();
        return root.getWidth() == current.width && root.getHeight() == current.height ? current : null;
    }

    private synchronized void clear(Object engine) {
        if (frame != null && frame.engine.get() == engine) {
            frame = null;
            previous.clear();
            previousFilter = null;
            previousCrop = null;
            notifyViews();
        }
    }

    void configurationChanged() {
        if (ConfigClient.flag(ProductFlags.CLOCK_GLASS) && "1".equals(ConfigClient.override("enabled"))) return;
        Frame old = frame;
        if (old != null) clear(old.engine.get());
    }

    private final Runnable invalidate = ClockHooks::invalidateGlyphs;
    private void notifyViews() {
        MAIN.removeCallbacks(invalidate);
        MAIN.post(invalidate);
    }
}
