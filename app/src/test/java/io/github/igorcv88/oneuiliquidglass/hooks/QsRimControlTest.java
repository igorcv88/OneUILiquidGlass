package io.github.igorcv88.oneuiliquidglass.hooks;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class QsRimControlTest {
    @Test public void outlineIsAttenuatedOnlyWhenTheBoxOpticsDrew() {
        Object full = new Object(), lit = new Object();
        assertSame(lit, QsRimControl.brushFor(true, full, lit));
        assertSame(full, QsRimControl.brushFor(false, full, lit));
    }

    @Test public void noAttenuatedBrushMeansNoDirectSwitch() {
        // Optics unavailable at build: no lit brush, so apply() falls back to recomposition.
        assertNull(QsRimControl.brushFor(true, new Object(), null));
    }
}
