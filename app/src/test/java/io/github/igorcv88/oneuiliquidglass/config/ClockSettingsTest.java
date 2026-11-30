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
}
