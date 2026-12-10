package io.github.igorcv88.oneuiliquidglass.hooks;

import org.junit.Test;
import static org.junit.Assert.*;

public class QsLitRimsTest {
    /** No box is attenuated before its own optics drew; the first success recomposes it once. */
    @Test public void outlineIsFullUntilThisBoxDrewAndChangesOnce() {
        QsLitRims r = new QsLitRims();
        Object a = new Object(), b = new Object();
        assertFalse(r.lit(a)); assertFalse(r.lit(b)); assertFalse(r.lit(null));
        assertTrue(r.report(a, true, 1));
        assertTrue(r.lit(a));
        assertFalse("another box is not attenuated by a's draw", r.lit(b));
        for (int i = 0; i < 100; i++) assertFalse("repeated draws do not recompose", r.report(a, true, 1));
        assertFalse(r.report(null, true, 1));
    }

    /** A failed draw hands the full outline back and is not retried in the same session. */
    @Test public void failureRestoresFullOutlineWithoutOscillation() {
        QsLitRims r = new QsLitRims();
        Object a = new Object();
        assertFalse("a first failure leaves the full outline as it is", r.report(a, false, 1));
        assertFalse(r.report(a, true, 1));
        assertFalse(r.lit(a));
        assertTrue("next session: one more chance", r.report(a, true, 2));
        assertTrue(r.lit(a));
        assertTrue("lit then failed: recompose to full", r.report(a, false, 2));
        assertFalse(r.lit(a));
        assertFalse(r.report(a, true, 2));
        assertFalse(r.report(a, false, 2));
    }

    @Test public void processFailureClearsEveryBox() {
        QsLitRims r = new QsLitRims();
        Object a = new Object(), b = new Object();
        r.report(a, true, 1); r.report(b, true, 1);
        assertEquals(2, r.litCount());
        r.clear();
        assertFalse(r.lit(a)); assertFalse(r.lit(b));
        assertEquals(0, r.litCount());
    }

    /**
     * Transient zero-corner frames when closing Wi-Fi / Bluetooth popups restore the full rim
     * for that frame, then allow the box to re-attenuate in the same session once valid geometry
     * returns, while bounding per-session recovery against infinite oscillation.
     */
    @Test public void transientInvalidCornerAllowsSameSessionRecoveryAcrossSubmenuCycles() {
        QsLitRims r = new QsLitRims();
        Object wifiTile = new Object(), btTile = new Object();
        assertTrue(r.report(wifiTile, true, 12));
        assertTrue(r.report(btTile, true, 12));

        // Wi-Fi closes -> 1 transient flat frame -> real shape arrives -> recovers.
        assertTrue(r.report(wifiTile, false, 12, true));
        assertFalse(r.lit(wifiTile));
        assertTrue(r.report(wifiTile, true, 12, false));
        assertTrue(r.lit(wifiTile));

        // Bluetooth closes -> 1 transient flat frame -> real shape arrives -> recovers.
        assertTrue(r.report(btTile, false, 12, true));
        assertFalse(r.lit(btTile));
        assertTrue(r.report(btTile, true, 12, false));
        assertTrue(r.lit(btTile));

        // Reverse order in the same session still recovers.
        assertTrue(r.report(btTile, false, 12, true));
        assertTrue(r.report(btTile, true, 12, false));
        assertTrue(r.report(wifiTile, false, 12, true));
        assertTrue(r.report(wifiTile, true, 12, false));
        assertTrue(r.lit(wifiTile));
        assertTrue(r.lit(btTile));

        // Non-transient hardware/shader failure still permanently blocks the session.
        assertTrue(r.report(wifiTile, false, 12, false));
        assertFalse(r.lit(wifiTile));
        assertFalse(r.report(wifiTile, true, 12, false));
        assertFalse(r.lit(wifiTile));
    }

    @Test public void transientRecoveryIsBoundedPerSessionToPreventOscillation() {
        QsLitRims r = new QsLitRims();
        Object tile = new Object();
        assertTrue(r.report(tile, true, 5));
        int recoveries = 0;
        for (int i = 0; i < 20; i++) {
            r.report(tile, false, 5, true);
            if (r.report(tile, true, 5, false)) recoveries++;
        }
        assertTrue("at least 2 recoveries allowed", recoveries >= 2);
        assertTrue("bounded per session", recoveries <= 6);
        assertFalse("stopped oscillating after cap", r.lit(tile));
        assertTrue("new session resets recovery budget", r.report(tile, true, 6, false));
        assertTrue(r.lit(tile));
    }
}
