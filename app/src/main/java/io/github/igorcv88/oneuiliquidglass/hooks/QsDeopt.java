package io.github.igorcv88.oneuiliquidglass.hooks;

import io.github.igorcv88.oneuiliquidglass.diagnostics.Probe;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * WP1 §2.3 (2b): the broad ART deoptimizations stay the default until an A/B shows the hooks still
 * fire without them. {@code setprop debug.oulg.qsdeopt 0} before SystemUI starts keeps only the
 * deoptimizations of the direct callers (box, border, background): no deoptimization of
 * ComposableLambdaImpl.invoke, of every BasicText overload or of the secondary element constructors.
 * The deferred tile lambda hits are counted in both modes (QS_TILE_DEFERRED_HITS) so the two runs
 * can be compared on the same gesture.
 */
final class QsDeopt {
    private QsDeopt() { }

    static final String PROP = "debug.oulg.qsdeopt";
    private static volatile Boolean broad;
    private static final AtomicInteger HITS = new AtomicInteger();

    /** True (default) keeps the historical broad deoptimizations. Read once per process. */
    static boolean broad() {
        Boolean b = broad;
        if (b == null) {
            String v = "";
            try {
                Class<?> props = Class.forName("android.os.SystemProperties");
                v = (String) props.getMethod("get", String.class, String.class).invoke(null, PROP, "");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
            broad = b = !"0".equals(v);
            Probe.log("QS_DEOPT_MODE", "broad=" + b);
        }
        return b;
    }

    /** One deferred tile lambda reached its hook; logged at 1, 2, 4, 8 … hits. */
    static void hit() {
        int n = HITS.incrementAndGet();
        if (Integer.bitCount(n) == 1) Probe.log("QS_TILE_DEFERRED_HITS", "hits=" + n + " broad=" + broad());
    }
}
