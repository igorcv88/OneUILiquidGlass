package io.github.igorcv88.oneuiliquidglass.config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Clock glass levels, in percent of the calibrated material (100 = calibrated default). Stored as
 * strings beside the product flags and published in the same snapshot; SystemUI reads them through
 * {@link ConfigClient#override(String)}. Out-of-range or malformed values never reach SystemUI.
 */
public final class ClockSettings {
    public static final String REFRACTION = "clock.glass.refraction";
    public static final String BLUR = "clock.glass.blur";
    public static final String LIGHT = "clock.glass.light";
    public static final List<String> KEYS = Collections.unmodifiableList(Arrays.asList(REFRACTION, BLUR, LIGHT));
    public static final int MIN = 0, MAX = 200, STEP = 10, DEFAULT = 100;

    public static boolean known(String key) {
        return KEYS.contains(key);
    }

    /** Canonical value or IllegalArgumentException. */
    public static String validate(String key, String raw) {
        if (!known(key) || raw == null) throw new IllegalArgumentException(key);
        int v = Integer.parseInt(raw.trim());
        if (v < MIN || v > MAX || v % STEP != 0) throw new IllegalArgumentException(key + "=" + raw);
        return Integer.toString(v);
    }

    /** SystemUI side: the level as a factor (1 = calibrated), default when absent or invalid. */
    public static float factor(String raw) {
        if (raw == null) return 1f;
        try {
            int v = Integer.parseInt(raw.trim());
            return v < MIN || v > MAX ? 1f : v / 100f;
        } catch (NumberFormatException e) {
            return 1f;
        }
    }

    private ClockSettings() {}
}
