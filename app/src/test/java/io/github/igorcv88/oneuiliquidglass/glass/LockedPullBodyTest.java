package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.*;
import org.junit.Test;

public final class LockedPullBodyTest {
    private static final float[] SHIRT = {0.58f, 0.565f, 0.55f};
    private static final LockedPullBody BASE = LockedPullBody.base(0.50f, 0.22f, 0.85f, 0f, 0f);
    private static final LockedPullBody CLEAR = LockedPullBody.clear(0.04f, 0.85f, 0f, 0f, 0.1f);

    private static float light(LockedPullBody b, float weight, float shade) {
        float[] l = {shade, shade, shade};
        b.blend(SHIRT, weight, l);
        return BodyLift.luma(l[0], l[1], l[2]);
    }

    @Test public void theFirstPulledFrameKeepsTheLockMaterialsLight() {
        // refract.h's oulg_material: y + flat * cap * (level - y).
        float y = BodyLift.luma(SHIRT[0], SHIRT[1], SHIRT[2]);
        assertEquals(0.11f * (0.85f - y), light(BASE, 1f, 0f), 1e-4f);
        float veiled = 0.04f * (0.85f - y);
        assertTrue("Clear Glass adds its lift over the veil", light(CLEAR, 1f, 0f) > veiled + 0.02f);
    }

    @Test public void theLightLeavesWithThePanelAndTheOpenShadeKeepsItsOwn() {
        assertEquals(1f, LockedPullBody.weight(4, 4, 52), 0f);
        assertEquals(1f, LockedPullBody.weight(0, 4, 52), 0f);
        assertEquals(0f, LockedPullBody.weight(52, 4, 52), 0f);
        assertEquals(0f, LockedPullBody.weight(51, 4, 52), 0f);
        assertEquals("panelblurcap 0", 0f, LockedPullBody.weight(0, 4, 0), 0f);
        float last = 1f, seen = light(BASE, 1f, 0f);
        for (int p = 5; p <= 52; p++) {
            float w = LockedPullBody.weight(p, 4, 52), now = light(BASE, w, 0f);
            assertTrue(w <= last && now <= seen);
            assertTrue("no step above half a level per px", seen - now < 0.5f / 255f);
            last = w; seen = now;
        }
        assertEquals("the shade's own light", 0.07f, light(BASE, 0f, 0.07f), 0f);
    }

    @Test public void withoutTheCompositorOrADarkeningMaterialNothingIsAdded() {
        assertEquals(0f, light(LockedPullBody.none(), 1f, 0f), 0f);
        assertEquals(0f, light(LockedPullBody.clear(0f, 0.85f, 0f, 0.3f, 0f), 1f, 0f), 0f);
        float[] l = {0f, 0f, 0f};
        BASE.blend(new float[] {Float.NaN, 0f, 0f}, 1f, l);
        assertEquals(0f, l[1], 0f);
    }
}
