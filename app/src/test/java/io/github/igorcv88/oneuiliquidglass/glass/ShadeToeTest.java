package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/**
 * PR240 R3 section 3: the localized shadow toe (sf.clear tm:3) for dark-ink cards whose body the
 * multiplicative lift budget cannot make readable (GOV's dark cards). The curve, its exact compositor
 * mirror, the versioned transport and its compatibility with tm:2, and the policy's choice of the
 * smallest sufficient intervention.
 */
public class ShadeToeTest {
    static final ShadeInkPolicy.Ink WHITE = ShadeR3ReplayTest.WHITE;
    static final ShadeInkPolicy.Ink BLACK = ShadeR3ReplayTest.BLACK;

    // ---- the curve ----

    @Test public void theCurveIsAC1MonotonicToeWithIdentityFromK() {
        for (int k = 0; k < RegionalTone.TOE_SLOTS; k++) {
            float f = RegionalTone.toeFloor(k), knee = 3f * f;
            assertEquals(f, RegionalTone.toe(0f, f), 1e-6f);
            float prev = -1f;
            for (int i = 0; i <= 1000; i++) {
                float y = i / 1000f;
                float t = RegionalTone.toe(y, f);
                assertTrue("monotonic", t > prev);
                assertTrue("never below the input", t >= y);
                assertTrue("never clips", t <= 1f);
                if (y >= knee) assertEquals("identity from K", y, t, 0f);
                prev = t;
            }
            // C1 at K: the slope just below K tends to 1; at black it is 1/3 (contrast inside the shadow kept).
            float h = 1e-3f;
            assertEquals(1f, (RegionalTone.toe(knee, f) - RegionalTone.toe(knee - h, f)) / h, 2e-2f);
            assertEquals(1f / 3f, (RegionalTone.toe(h, f) - RegionalTone.toe(0f, f)) / h, 2e-2f);
        }
        assertEquals(.3f, RegionalTone.toe(.3f, 0f), 0f);
    }

    @Test public void theFloorsAreTheFiveVersionedSlots() {
        float[] want = {.125f, .105f, .085f, .065f, .045f};
        for (int k = 0; k < want.length; k++) {
            assertEquals(want[k], RegionalTone.toeFloor(k), 1e-6f);
            assertEquals(k, RegionalTone.toeSlot(want[k]));
        }
        assertEquals("a floor between slots rounds up to the next stronger one", 1, RegionalTone.toeSlot(.09f));
    }

    // ---- the colour operator (oulg_regional_toe mirror) ----

    @Test public void theColourOperatorStaysInGamutAndReachesItsTarget() {
        float f = RegionalTone.toeFloor(0);
        float[][] colours = {
                {0f, 0f, 0f}, {.01f, .01f, .01f}, {.05f, 0f, 0f}, {0f, 0f, .3f}, {0f, 0f, 1f},
                {1f, 0f, 0f}, {0f, .2f, 0f}, {.02f, .05f, .2f}, {.3f, .01f, .3f}, {.9f, .9f, 0f}};
        for (float[] c : colours) {
            float y = RegionalTone.luminance(RegionalTone.W709, c[0], c[1], c[2]);
            float[] o = RegionalTone.toeRgb(c, f, 1f);
            for (float v : o) assertTrue("in gamut " + java.util.Arrays.toString(c), v >= 0f && v <= 1f + 1e-6f);
            float yo = RegionalTone.luminance(RegionalTone.W709, o[0], o[1], o[2]);
            if (y >= 3f * f) assertTrue("identity at and above K", java.util.Arrays.equals(c, o));
            else assertEquals("luminance target " + java.util.Arrays.toString(c), RegionalTone.toe(y, f), yo, 2e-4f);
        }
    }

    @Test public void chromaIsKeptUpToTheCapAndHueNeverTurns() {
        float f = RegionalTone.toeFloor(1);
        float[] navy = {.010f, .020f, .080f};
        float[] o = RegionalTone.toeRgb(navy, f, 1f);
        // Scaled by at most 3, the rest neutral: the channel order (hue) is kept, saturation reduced, not inverted.
        assertTrue(o[2] > o[1] && o[1] > o[0]);
        float y = RegionalTone.luminance(RegionalTone.W709, navy[0], navy[1], navy[2]);
        float s = Math.min(RegionalTone.toe(y, f) / y, RegionalTone.TOE_CHROMA_MAX);
        assertEquals("chroma (b - r) scaled by the capped factor, white adds none", (navy[2] - navy[0]) * s * (1f - t(navy, f, s)),
                o[2] - o[0], 1e-4f);
        // A colour just below K moves less than one code step: the transition into identity is seamless.
        float[] mid = {.30f, .30f, .30f};
        float[] m = RegionalTone.toeRgb(mid, f, 1f);
        assertEquals(RegionalTone.linearToSrgb(.30f), RegionalTone.linearToSrgb(m[0]), 1f / 255f);
    }

    private static float t(float[] c, float f, float s) {
        float y = RegionalTone.luminance(RegionalTone.W709, c[0], c[1], c[2]);
        float yt = RegionalTone.toe(y, f), y1 = y * s;
        return Math.max(0f, Math.min(1f, (yt - y1) / (1f - y1)));
    }

    @Test public void bodyWeightZeroAndNoFloorAreExactIdentity() {
        float[] c = {.01f, .02f, .03f};
        assertTrue(java.util.Arrays.equals(c, RegionalTone.toeRgb(c, .125f, 0f)));
        assertTrue(java.util.Arrays.equals(c, RegionalTone.toeRgb(c, 0f, 1f)));
        float[] half = RegionalTone.toeRgb(new float[]{0f, 0f, 0f}, .1f, .5f);
        assertEquals("bw mixes the luminance target", .05f, half[0], 1e-6f);
    }

    @Test public void p3AndExtendedRangeInputsAreBoundedOrUntouched() {
        // P3 green expressed in linear BT.709 has a negative red: the operator must not produce NaN or
        // leave the [0, 1] range it writes (the shader clamps the body before the tone anyway).
        float[] p3Green = {0f, .02f, 0f};
        float[] o = RegionalTone.toeRgb(p3Green, .125f, 1f);
        for (float v : o) assertTrue(Float.isFinite(v) && v >= 0f && v <= 1f);
        // Extended range (HDR, > 1) is far above K: identity, bit for bit.
        float[] hdr = {1.6f, 1.2f, 1.1f};
        assertTrue(java.util.Arrays.equals(hdr, RegionalTone.toeRgb(hdr, .125f, 1f)));
    }

    // ---- transport ----

    @Test public void tm3KeepsTm2LiftSlotsAndCarriesTheToeInTheDarkeningSlots() {
        float base = 84.07f;
        for (int k = 5; k <= RegionalTone.GAIN_SLOTS; k++) {
            float g = RegionalTone.fineGain(k);
            float r2 = RegionalTone.encodeGainRadiusFine(base, g), r3 = RegionalTone.encodeRadius3(base, g);
            assertEquals("tm:3 encodes a lift exactly as tm:2", r2, r3, 0f);
            assertEquals(RegionalTone.decodeGainRadiusFine(r2), RegionalTone.decodeRadius3(r3), 1e-6f);
        }
        for (int k = 0; k < RegionalTone.TOE_SLOTS; k++) {
            float g = -RegionalTone.toeFloor(k);
            float r = RegionalTone.encodeRadius3(base, g);
            assertTrue(Math.abs(r - base) <= .75f);
            assertEquals(g, RegionalTone.decodeRadius3(r), 1e-6f);
        }
        assertEquals("identity leaves the radius untouched", base, RegionalTone.encodeRadius3(base, 1f), 0f);
        assertEquals("tm:3 has no darkening: a gain below 1 is identity", base, RegionalTone.encodeRadius3(base, .8f), 0f);
        assertEquals("small radii never carry a slot", 30f, RegionalTone.encodeRadius3(30f, -.125f), 0f);
    }

    @Test public void theCapabilityIsVersioned() {
        assertTrue(Tuning.compiledShadeTonemapToe("o:30,st:1,qsst:1,tm:3"));
        assertFalse(Tuning.compiledShadeTonemapToe("o:30,st:1,qsst:1,tm:2"));
        assertFalse(Tuning.compiledShadeTonemapToe(null));
        assertFalse(Tuning.compiledShadeTonemapToe("tm:30"));
        assertTrue("tm:3's lift slots are tm:2's", Tuning.compiledShadeTonemapFine("o:30,tm:3"));
        assertTrue(Tuning.compiledShadeTonemap("o:30,tm:3"));
        assertFalse(Tuning.compiledShadeTonemapFine("o:30,tm:1"));
    }

    // ---- policy: the smallest sufficient intervention ----

    /** GOV g15's dark cards (black-ink score 1.28-1.64 at decision, 1.23-1.99 at rest). */
    static final float[][] GOV_DARK = {{6.83f, 1.34f}, {5.01f, 1.64f}, {4.97f, 1.28f}, {10.52f, 1.31f},
            {2.49f, 1.99f}, {6.73f, 1.23f}, {12.83f, 1.22f}, {3.31f, 2.40f}};

    @Test public void govDarkCardsAreUnreachableByGainAndReadableWithTheSmallestToe() {
        for (float[] ld : GOV_DARK) {
            ShadeInkPolicy.Card c = ShadeR3ReplayTest.card(1, ld[0], ld[1]);
            String name = "L" + ld[0] + "/D" + ld[1];
            float gainOnly = ShadeInkPolicy.correction(c, BLACK, .78f, false, false);
            float g = ShadeInkPolicy.correction(c, BLACK, .78f, false, true);
            boolean gainReaches = ShadeInkPolicy.at(c, BLACK, .78f, ShadeInkPolicy.LIFT_MAX).main() >= ShadeInkPolicy.CORRECTION_ACCEPT;
            if (gainReaches) {
                assertEquals(name + ": the approved gain stays the first choice", gainOnly, g, 0f);
                assertEquals("gain", ShadeInkPolicy.correctionReason(c, BLACK, .78f, false, true));
                continue;
            }
            assertEquals(name, 1f, gainOnly, 0f);
            assertEquals("unreachable", ShadeInkPolicy.correctionReason(c, BLACK, .78f, false, false));
            assertTrue(name + " takes a toe", RegionalTone.isToe(g));
            assertEquals("toe", ShadeInkPolicy.correctionReason(c, BLACK, .78f, false, true));
            assertTrue(name + " readable", ShadeInkPolicy.at(c, BLACK, .78f, g).main() >= ShadeInkPolicy.CORRECTION_ACCEPT);
            int slot = RegionalTone.toeSlot(-g);
            if (slot < RegionalTone.TOE_SLOTS - 1) {
                float weaker = -RegionalTone.toeFloor(slot + 1);
                assertTrue(name + " the next weaker floor does not suffice",
                        ShadeInkPolicy.at(c, BLACK, .78f, weaker).main() < ShadeInkPolicy.CORRECTION_ACCEPT);
            }
        }
    }

    @Test public void theToeIsNeverOfferedToLightInkLegibleCardsOrRestingProjections() {
        ShadeInkPolicy.Card dark = ShadeR3ReplayTest.card(1, 4.97f, 1.28f);
        assertEquals(1f, ShadeInkPolicy.correction(dark, WHITE, .78f, false, true), 0f);
        ShadeInkPolicy.Card legible = ShadeR3ReplayTest.card(2, 1.0f, 17f);
        assertEquals(1f, ShadeInkPolicy.correction(legible, BLACK, .78f, false, true), 0f);
        ShadeInkPolicy.Card c = dark;
        ShadeInkPolicy.Card rest = new ShadeInkPolicy.Card(c.key(), c.primary(), c.secondary(), 1f, false);
        assertEquals("notMeasured", ShadeInkPolicy.correctionReason(rest, BLACK, .78f, false, true));
        assertEquals(1f, ShadeInkPolicy.correction(rest, BLACK, .78f, false, true), 0f);
    }

    @Test public void aCardNoFloorMakesReadableKeepsIdentityAndSaysSo() {
        // Near-black text area AND black ink at a low opacity: even the strongest floor does not reach 3:1.
        ShadeInkPolicy.Ink faint = new ShadeInkPolicy.Ink(false, 0f, .35f, 0f, .3f, .3f);
        ShadeInkPolicy.Region r = ShadeInkPolicy.Region.uniform(0f);
        ShadeInkPolicy.Card c = new ShadeInkPolicy.Card(1, r, r, 1f, true);
        assertEquals(1f, ShadeInkPolicy.correction(c, faint, .3f, false, true), 0f);
        assertEquals("unreachable:toe", ShadeInkPolicy.correctionReason(c, faint, .3f, false, true));
    }

    @Test public void onlyTheDarkCardsOfAMixedGovStackAreTreated() {
        ShadeR3ReplayTest.Case gov = ShadeR3ReplayTest.CASES[7]; // g15
        List<ShadeInkPolicy.Card> cards = ShadeR3ReplayTest.cards(gov.decision());
        ShadeInkPolicy.Decision d = ShadeInkPolicy.applied(cards, BLACK, .78f);
        d = ShadeInkPolicy.withCorrections(d, cards, BLACK, false, true);
        int treated = 0;
        for (int i = 0; i < cards.size(); i++) {
            float black = gov.decision()[i][1];
            float g = d.cards().get(i).gain();
            if (black >= ShadeInkPolicy.CORRECTION_ELIGIBLE) assertEquals("light card untouched", 1f, g, 0f);
            else { assertTrue("dark card treated", g != 1f); treated++; }
        }
        assertEquals(4, treated);
    }

    // ---- state: agreement, ramp ----

    @Test public void twoCapturesAgreeOnAToeAtMostOneSlotApartAndKeepTheWeaker() {
        assertTrue(ShadeInkState.agree(-.105f, -.125f));
        assertFalse(ShadeInkState.agree(-.045f, -.125f));
        assertFalse("a lift and a toe never agree", ShadeInkState.agree(1.3f, -.105f));
        assertEquals(-.105f, ShadeInkState.conservative(-.105f, -.125f), 0f);
        assertEquals(1.1f, ShadeInkState.conservative(1.1f, 1.2f), 0f);
        assertTrue(ShadeInkState.agree(1.2f, 1.25f));
    }

    @Test public void theToeRampsOneSlotAtATimeAndIsOnlyOfferedWithTm3() {
        ShadeR3ReplayTest.Case gov = ShadeR3ReplayTest.CASES[7];
        List<ShadeInkPolicy.Card> cards = ShadeR3ReplayTest.cards(gov.decision());
        for (boolean toe : new boolean[]{false, true}) {
            ShadeInkState s = new ShadeInkState();
            s.setToeAvailable(toe);
            ShadeBackdropBaseline light = ShadeInkStateTest.lattice(.8f, 0L);
            s.acquire(1, cards, WHITE, BLACK, true, light.scene(), null, 0L, light);
            assertFalse("GOV mixed is admitted to black", s.lightInk());
            s.offer(1, cards, WHITE, BLACK, 100L, ShadeInkStateTest.lattice(.8f, 100L), light.scene(), true, true, false);
            s.offer(1, cards, WHITE, BLACK, 200L, ShadeInkStateTest.lattice(.8f, 200L), light.scene(), true, true, false);
            long key = cards.get(3).key(); // black score 1.34: no lift reaches 3:1
            float target = s.target(key);
            if (!toe) { assertEquals(1f, target, 0f); continue; }
            assertTrue(s.reason(key), RegionalTone.isToe(target));
            float applied = s.gain(key, 1000L);
            assertEquals("first frame keeps identity", 1f, applied, 0f);
            int steps = 0;
            long now = 1000L;
            while (s.easing(key) && steps < 10) {
                now += ShadeInkState.TOE_STEP_MS;
                float next = s.gain(key, now);
                int was = RegionalTone.isToe(applied) ? RegionalTone.toeSlot(-applied) : RegionalTone.TOE_SLOTS;
                int is = RegionalTone.toeSlot(-next);
                assertEquals("one slot per step", 1, was - is);
                applied = next;
                steps++;
            }
            assertEquals(target, applied, 0f);
            assertEquals(RegionalTone.TOE_SLOTS - RegionalTone.toeSlot(-target), steps);
        }
    }
}
