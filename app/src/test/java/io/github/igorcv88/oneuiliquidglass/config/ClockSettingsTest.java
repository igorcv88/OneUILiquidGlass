package io.github.igorcv88.oneuiliquidglass.config;

import static org.junit.Assert.*;

import android.content.Context;
import io.github.igorcv88.oneuiliquidglass.Config;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 33)
public class ClockSettingsTest {
    @Test public void levelsAreValidatedPercentSteps() {
        assertEquals("120", ClockSettings.validate(ClockSettings.REFRACTION, " 120"));
        assertThrows(IllegalArgumentException.class, () -> ClockSettings.validate(ClockSettings.BLUR, "105"));
        assertThrows(IllegalArgumentException.class, () -> ClockSettings.validate(ClockSettings.LIGHT, "210"));
        assertThrows(IllegalArgumentException.class, () -> ClockSettings.validate("clock.other", "100"));
        assertEquals(1f, ClockSettings.factor(null), 0f);
        assertEquals(1.5f, ClockSettings.factor("150"), 0f);
        assertEquals(0f, ClockSettings.factor("0"), 0f);
        assertEquals(1f, ClockSettings.factor("garbage"), 0f);
    }

    @Test public void levelsReachTheSnapshotAndSurviveReplaceAndClear() {
        Context context = RuntimeEnvironment.getApplication();
        Config.open(context).edit().clear().commit();
        ConfigRepository repo = new ConfigRepository(context);
        repo.clockLevel(ClockSettings.REFRACTION, "150");
        repo.clockLevel(ClockSettings.BLUR, "50");
        assertEquals("150", repo.snapshotValues().overrides.get(ClockSettings.REFRACTION));
        assertEquals("50", repo.overrides().get(ClockSettings.BLUR));
        // Undo, styles and imports pass overrides back through replace(): clock keys must be accepted.
        Map<String, String> back = new HashMap<>(repo.overrides());
        back.put(ClockSettings.LIGHT, "70");
        repo.replace(back, false, null, ConfigRepository.Source.STYLE);
        assertEquals("70", repo.overrides().get(ClockSettings.LIGHT));
        repo.replace(new HashMap<>(), true, null, ConfigRepository.Source.STYLE);
        assertNull(repo.overrides().get(ClockSettings.REFRACTION));
        // Corrupt storage never reaches SystemUI.
        Config.open(context).edit().putString(ClockSettings.BLUR, "333").commit();
        assertNull(repo.snapshotValues().overrides.get(ClockSettings.BLUR));
    }

    @Test public void physicalParametersAreExactAndCanonical() {
        assertEquals("5.0", ClockSettings.validate(ClockSettings.AMPLITUDE, "5"));
        assertEquals("7.3", ClockSettings.validate(ClockSettings.AMPLITUDE, " 7.30 "));
        assertEquals("0.045", ClockSettings.validate(ClockSettings.FRESNEL, ".045"));
        assertEquals("236", ClockSettings.validate(ClockSettings.ANGLE, "236"));
        assertThrows("off the step grid", IllegalArgumentException.class,
                () -> ClockSettings.validate(ClockSettings.AMPLITUDE, "5.05"));
        assertThrows("out of range", IllegalArgumentException.class,
                () -> ClockSettings.validate(ClockSettings.BEVEL_RATIO, "1.2"));
        assertThrows(IllegalArgumentException.class, () -> ClockSettings.validate(ClockSettings.IOR, "abc"));
        ClockSettings.Param ratio = ClockSettings.param(ClockSettings.BEVEL_RATIO);
        assertEquals(.30, ratio.snap(.304), 1e-9);
        assertEquals(1.0, ratio.snap(9), 1e-9);
        assertEquals("0.30", ratio.defaultText());
        for (ClockSettings.Param p : ClockSettings.params()) {
            assertEquals(p.key(), p.defaultText(), ClockSettings.validate(p.key(), p.defaultText()));
            assertTrue(p.key(), ClockSettings.GROUPS.contains(p.group()));
        }
    }

    @Test public void valuesFallBackToDefaultsAndLegacyLevels() {
        Map<String, String> stored = new HashMap<>();
        assertEquals(5.0, ClockSettings.value(ClockSettings.AMPLITUDE, stored::get), 1e-9);
        // An older backup with the round-6 levels: scales the default while the parameter is unset.
        stored.put(ClockSettings.REFRACTION, "150");
        stored.put(ClockSettings.BLUR, "50");
        assertEquals(7.5, ClockSettings.value(ClockSettings.AMPLITUDE, stored::get), 1e-6);
        assertEquals(1.1, ClockSettings.value(ClockSettings.BLUR_SIGMA, stored::get), 1e-6);
        stored.put(ClockSettings.AMPLITUDE, "3.2");
        assertEquals("explicit value wins", 3.2, ClockSettings.value(ClockSettings.AMPLITUDE, stored::get), 1e-9);
        stored.put(ClockSettings.IOR, "9");
        assertEquals("corrupt -> default", 1.5, ClockSettings.value(ClockSettings.IOR, stored::get), 1e-9);
    }

    @Test public void parametersReachTheSnapshotAsOneUndoStep() {
        Context context = RuntimeEnvironment.getApplication();
        Config.open(context).edit().clear().commit();
        ConfigRepository repo = new ConfigRepository(context);
        repo.clockLevel(ClockSettings.AMPLITUDE, "6.4");
        Map<String, String> group = new HashMap<>();
        group.put(ClockSettings.RIM_KEY, "0.25");
        group.put(ClockSettings.ANGLE, "200");
        repo.clockValues(group);
        Map<String, String> published = repo.snapshotValues().overrides;
        assertEquals("6.4", published.get(ClockSettings.AMPLITUDE));
        assertEquals("0.25", published.get(ClockSettings.RIM_KEY));
        assertEquals("200", published.get(ClockSettings.ANGLE));
        Config.open(context).edit().putString(ClockSettings.RIM_WIDTH, "99").commit();
        assertNull("corrupt storage never reaches SystemUI", repo.snapshotValues().overrides.get(ClockSettings.RIM_WIDTH));
    }
}
