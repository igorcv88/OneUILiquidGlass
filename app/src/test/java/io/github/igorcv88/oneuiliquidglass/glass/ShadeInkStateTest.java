package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.Test;

/**
 * Shade contrast after #239: one plan per opening. Replays of the R2 behaviour (generations 76-86)
 * with representative fixtures: the R2 logs carry aggregated scores only, so the assertions are on
 * states, times and populations, not on reconstructed pixels.
 */
public class ShadeInkStateTest {
    static final ShadeInkPolicy.Ink L = ShadeInkPolicyTest.LIGHT, D = ShadeInkPolicyTest.DARK;
    static final int[] RECT = {0, 400, 1440, 2400};

    /** A uniform backdrop lattice at relative luminance {@code y}. */
    static ShadeBackdropBaseline lattice(float y, long captured) {
        float[] v = new float[ShadeBackdropBaseline.COLS * ShadeBackdropBaseline.ROWS];
        Arrays.fill(v, y);
        return ShadeBackdropBaseline.of(RECT, v, captured);
    }

    static ShadeInkState opened(List<ShadeInkPolicy.Card> cards, float backdrop, long t) {
        ShadeInkState s = new ShadeInkState();
        s.acquire(7, cards, L, D, true, t, lattice(backdrop, t));
        return s;
    }

    static boolean offer(ShadeInkState s, List<ShadeInkPolicy.Card> cards, long t, float backdrop) {
        return s.offer(7, cards, L, D, t, lattice(backdrop, t), true, true, false);
    }

    // ---- HOME 76-80: native white from the first decision, no revision, no correction ----

    @Test public void homeRepeatedOpeningsAreWhiteFromTheStartAndStable() {
        for (int gen = 76; gen <= 80; gen++) {
            ShadeInkState s = new ShadeInkState();
            s.acquire(gen, ShadeInkPolicyTest.home(false), L, D, true, 1000, lattice(.14f, 1000));
            assertTrue("gen " + gen, s.lightInk());
            // ~3 s of 8 Hz samples, measured population with different keys (no backdrop change).
            for (long t = 1100; t < 4000; t += 125) {
                assertFalse(s.offer(gen, ShadeInkPolicyTest.home(true), L, D, t, lattice(.14f, t), true, true, false));
                assertTrue(s.lightInk());
            }
            assertEquals(0, s.revisions());
            assertEquals(0, s.exceptions());
        }
    }

    // ---- SOUND 81-83: no light->dark->light dance, no penumbra ----

    @Test public void soundOpeningsNeverReviseAndNeverDarkenTheCards() {
        ShadeInkState s = opened(ShadeInkPolicyTest.soundSplitX(false), .25f, 0);
        assertTrue(s.lightInk());
        // Samples that, before, wanted the other polarity after ~260 ms and started gains after ~770 ms.
        for (long t = 125; t < 7000; t += 125) {
            assertFalse(offer(s, ShadeInkPolicyTest.soundSplitX(true), t, .25f));
            assertFalse(s.switchPending());
        }
        assertTrue(s.lightInk());
        assertEquals(0, s.revisions());
        for (long k = 1; k <= 5; k++) assertEquals(1f, s.target(k), 0f);
    }

    // ---- GOV 84-86: dark at once, corrections only where reachable ----

    @Test public void govDarkFromTheOpeningAndTheUnreachableCardStaysIdentity() {
        ShadeInkState s = opened(ShadeInkPolicyTest.govSplitY(false, .25f), .7f, 0);
        assertFalse(s.lightInk());
        for (long t = 125; t < 3000; t += 125) offer(s, ShadeInkPolicyTest.govSplitY(true, .25f), t, .7f);
        assertFalse(s.lightInk());
        assertEquals(0, s.exceptions());
        assertEquals(1f, s.target(6), 0f);
    }

    @Test public void reachableDarkCardIsDecidedOnceOnTwoAgreeingCapturesAndNeverRetargeted() {
        ShadeInkState s = opened(ShadeInkPolicyTest.govSplitY(false, .37f), .7f, 0);
        assertFalse(s.lightInk());
        assertEquals("acquisition never corrects", 1f, s.target(6), 0f);
        offer(s, ShadeInkPolicyTest.govSplitY(true, .37f), 125, .7f);
        assertEquals("one capture is not enough", 1f, s.target(6), 0f);
        assertFalse(s.decided(6));
        offer(s, ShadeInkPolicyTest.govSplitY(true, .37f), 250, .7f);
        assertTrue(s.decided(6));
        float g = s.target(6);
        assertTrue(g > 1f && g <= ShadeInkPolicy.LIFT_MAX);
        for (long k = 1; k <= 5; k++) { assertEquals(1f, s.target(k), 0f); assertTrue(s.decided(k)); }
        // Later evidence (scroll: the card now over a darker part) never retargets it.
        offer(s, ShadeInkPolicyTest.govSplitY(true, .25f), 375, .7f);
        offer(s, ShadeInkPolicyTest.govSplitY(true, .46f), 500, .7f);
        assertEquals(g, s.target(6), 0f);
        assertEquals(1, s.exceptions());
    }

    @Test public void disagreeingSecondCaptureCommitsIdentity() {
        ShadeInkState s = opened(ShadeInkPolicyTest.govSplitY(false, .37f), .7f, 0);
        offer(s, ShadeInkPolicyTest.govSplitY(true, .37f), 125, .7f);
        offer(s, ShadeInkPolicyTest.govSplitY(true, .46f), 250, .7f); // no longer severe: no demand
        assertTrue(s.decided(6));
        assertEquals(1f, s.target(6), 0f);
        offer(s, ShadeInkPolicyTest.govSplitY(true, .37f), 375, .7f);
        assertEquals("decided once", 1f, s.target(6), 0f);
    }

    @Test public void noCorrectionWithoutTransportOrOnUnreliableEvidence() {
        ShadeInkState s = opened(ShadeInkPolicyTest.govSplitY(false, .37f), .7f, 0);
        for (long t = 125; t < 1000; t += 125)
            s.offer(7, ShadeInkPolicyTest.govSplitY(true, .37f), L, D, t, lattice(.7f, t), true, false, false);
        assertEquals(1f, s.target(6), 0f);
        ShadeInkState u = opened(ShadeInkPolicyTest.govSplitY(false, .37f), .7f, 0);
        for (long t = 125; t < 1000; t += 125)
            u.offer(7, ShadeInkPolicyTest.govSplitY(true, .37f), L, D, t, lattice(.7f, t), false, true, false);
        assertEquals(1f, u.target(6), 0f);
        assertEquals("hold:unreliable", u.note());
    }

    // ---- the exceptional revision gate ----

    @Test public void scoreOrPopulationChangesWithoutBackdropDeltaNeverRevise() {
        // Opening on HOME (white kept), then evidence that by itself prefers dark (GOV-like cards), with
        // the backdrop lattice unchanged: population, geometry and rank changed, the backdrop did not.
        ShadeInkState s = opened(ShadeInkPolicyTest.home(false), .14f, 0);
        for (long t = 125; t < 5000; t += 125) assertFalse(offer(s, ShadeInkPolicyTest.govSplitY(true, .30f), t, .14f));
        assertTrue(s.lightInk());
        assertEquals(0, s.revisions());
        assertEquals("steady:noBackdropChange", s.note());
    }

    @Test public void smallPersistentDifferenceNeverRevises() {
        ShadeInkState s = opened(ShadeInkPolicyTest.home(false), .14f, 0);
        // The backdrop brightens by ~15 L* and stays: below the extreme gate.
        for (long t = 125; t < 10000; t += 125) assertFalse(offer(s, ShadeInkPolicyTest.govSplitY(true, .30f), t, .24f));
        assertTrue(s.lightInk());
        assertEquals(0, s.revisions());
    }

    @Test public void extremeRealChangeRevisesOnceAfterConfirmationAndBack() {
        ShadeInkState s = opened(List.of(ShadeInkPolicyTest.card(1, .03f, false), ShadeInkPolicyTest.card(2, .02f, false)), .03f, 0);
        assertTrue(s.lightInk());
        List<ShadeInkPolicy.Card> white = List.of(ShadeInkPolicyTest.card(1, .85f, true), ShadeInkPolicyTest.card(2, .9f, true));
        int changes = 0;
        long t = 125;
        for (; t < 3000; t += 125) if (offer(s, white, t, .85f)) changes++;
        assertEquals(1, changes);
        assertFalse(s.lightInk());
        assertEquals(1, s.revisions());
        // The baseline followed the accepted decision: the white page itself no longer counts as change.
        for (; t < 5000; t += 125) assertFalse(offer(s, white, t, .85f));
        // And back to a dark app: one more revision, not stuck for ever.
        List<ShadeInkPolicy.Card> dark = List.of(ShadeInkPolicyTest.card(1, .03f, true), ShadeInkPolicyTest.card(2, .02f, true));
        changes = 0;
        for (; t < 8000; t += 125) if (offer(s, dark, t, .03f)) changes++;
        assertEquals(1, changes);
        assertTrue(s.lightInk());
        assertEquals(2, s.revisions());
    }

    @Test public void revisionNeedsDistinctConsistentCapturesSpanningTheWindow() {
        ShadeInkState s = opened(List.of(ShadeInkPolicyTest.card(1, .03f, false)), .03f, 0);
        List<ShadeInkPolicy.Card> white = List.of(ShadeInkPolicyTest.card(1, .85f, true));
        assertFalse(offer(s, white, 100, .85f));
        assertTrue(s.switchPending());
        // Duplicate and out-of-order captures do not count.
        assertFalse(offer(s, white, 100, .85f));
        assertEquals("hold:duplicate", s.note());
        assertFalse(offer(s, white, 50, .85f));
        assertEquals("hold:stale", s.note());
        assertFalse(offer(s, white, 200, .85f));
        assertFalse("three captures but only 200 ms", offer(s, white, 300, .85f));
        // A contrary sample (backdrop back) cancels it.
        assertFalse(offer(s, List.of(ShadeInkPolicyTest.card(1, .03f, true)), 400, .03f));
        assertFalse(s.switchPending());
        assertEquals("revision:cancelled", s.note());
        assertTrue(s.lightInk());
    }

    @Test public void noGainIsStartedWhileARevisionIsPending() {
        // Dark ink plan; the backdrop goes black (extreme) and a measured card would be lift-eligible.
        ShadeInkState s = opened(ShadeInkPolicyTest.govSplitY(false, .9f), .8f, 0);
        assertFalse(s.lightInk());
        List<ShadeInkPolicy.Card> black = List.of(ShadeInkPolicyTest.codeCard(1, .40f, true), ShadeInkPolicyTest.codeCard(2, .05f, true),
                ShadeInkPolicyTest.codeCard(3, .05f, true));
        offer(s, black, 125, .01f);
        assertTrue(s.switchPending());
        assertEquals(1f, s.target(1), 0f);
        assertFalse(s.decided(1));
    }

    @Test public void lateAcquisitionOnlyOnceAndOnlyWhenTheOpeningHadNoEvidence() {
        ShadeInkState s = new ShadeInkState();
        s.acquire(7, List.of(), L, D, true, 0, lattice(.85f, 0));
        assertEquals("noEvidence", s.planReason());
        List<ShadeInkPolicy.Card> white = List.of(ShadeInkPolicyTest.card(1, .85f, true), ShadeInkPolicyTest.card(2, .9f, true));
        assertTrue(offer(s, white, 125, .85f));
        assertFalse(s.lightInk());
        assertTrue(s.planReason().startsWith("late:"));
        // Never a second time without the gate.
        List<ShadeInkPolicy.Card> dark = List.of(ShadeInkPolicyTest.card(1, .03f, true), ShadeInkPolicyTest.card(2, .02f, true));
        assertFalse(offer(s, dark, 250, .85f));
        // With evidence at the opening there is no late acquisition at all.
        ShadeInkState e = opened(ShadeInkPolicyTest.home(false), .14f, 0);
        assertFalse(offer(e, white, 125, .14f));
    }

    @Test public void lateAcquisitionSurvivesCapturesStillShortOfCoverage() {
        ShadeInkState s = new ShadeInkState();
        s.acquire(7, List.of(), L, D, true, 0, lattice(.85f, 0));
        ShadeInkPolicy.Region bright = ShadeInkPolicy.Region.uniform(ShadeInkPolicyTest.code(.85f));
        ShadeInkPolicy.Region none = new ShadeInkPolicy.Region(null, null);
        // One known bright card, two unknown: still insufficient, the late decision is not spent.
        List<ShadeInkPolicy.Card> partial = List.of(new ShadeInkPolicy.Card(1, bright, bright, 1f, true),
                new ShadeInkPolicy.Card(2, none, none, 1f, true, false), new ShadeInkPolicy.Card(3, none, none, 1f, true, false));
        assertFalse(offer(s, partial, 125, .85f));
        assertTrue(s.lightInk());
        // The complete population, same backdrop: the late acquisition still decides.
        List<ShadeInkPolicy.Card> full = List.of(ShadeInkPolicyTest.card(1, .85f, true),
                ShadeInkPolicyTest.card(2, .85f, true), ShadeInkPolicyTest.card(3, .9f, true));
        assertTrue(offer(s, full, 250, .85f));
        assertFalse(s.lightInk());
        assertTrue(s.planReason().startsWith("late:"));
    }

    // ---- PR240: GOV mixed decided before the first draw, stable ----

    @Test public void govMixedIsDarkFromTheFirstDecisionAndNeverFlips() {
        // The resting (layout-projected) evidence at the acquisition and the measured one once still
        // describe the same population: dark from the plan, no revision, no late flip.
        ShadeInkState s = opened(ShadeInkPolicyTest.govMixedAtRest(false), .6f, 0);
        assertFalse(s.lightInk());
        assertEquals("depart:keptSevere", s.planReason());
        for (long t = 125; t < 3000; t += 125) {
            assertFalse(offer(s, ShadeInkPolicyTest.govMixedAtRest(true), t, .6f));
            assertFalse(s.lightInk());
        }
        assertEquals(0, s.revisions());
        // The near-black cards are below 3:1 for black ink and out of a lift's reach: left alone, logged.
        assertEquals(0, s.exceptions());
        assertTrue(s.reason(11).startsWith("committed:unreachable") || s.reason(11).equals("unreachable"));
        // The bright cards read: never touched.
        assertEquals(1f, s.target(1), 0f);
        assertTrue(s.reason(1).contains("legible"));
    }

    @Test public void correctionReasonsReportTransportAndPendingRevisions() {
        ShadeInkState s = opened(ShadeInkPolicyTest.govMixedAtRest(false), .6f, 0);
        assertFalse(s.offer(7, ShadeInkPolicyTest.govMixedAtRest(true), L, D, 125, lattice(.6f, 125), true, false, false));
        assertEquals("transport", s.reason(1));
        assertFalse(s.offer(7, ShadeInkPolicyTest.govMixedAtRest(true), L, D, 250, lattice(.6f, 250), false, true, false));
        assertEquals("unreliable", s.reason(1));
        assertEquals("-", s.reason(999));
    }

    // ---- PR240: successive openings over an equivalent scene ----

    /**
     * {@code n} successive openings of the mid scene, each with its own small perturbations
     * (luminance, geometry, composition), the memory chained as the hook chains it: acquisition with
     * the memory's ink kept when it matches (here the scene is always equivalent), resting evidence
     * offered, the endorsed ink remembered at close. Returns {dark openings, flips between
     * consecutive openings, first opening light (1) or dark (0)}.
     */
    static int[] sequence(float base, Random noise, int n) {
        ShadeInkMemory memory = null;
        Boolean previous = null;
        int dark = 0, flips = 0, first = -1;
        long t = 0;
        for (int i = 0; i < n; i++, t += 20_000) {
            ShadeInkState s = new ShadeInkState();
            ShadeBackdropBaseline scene = lattice(.3f, t);
            List<ShadeInkPolicy.Card> opening = ShadeInkPolicyTest.midScene(base, noise);
            ShadeInkMemory.Match m = ShadeInkMemory.match(memory, scene, opening.size(), "cfg", true, t);
            s.acquire(i, opening, L, D, m.use() ? memory.light : true, m.use() ? "memory" : null, t, lattice(.3f, t));
            for (int k = 1; k <= 3; k++)
                s.offer(i, ShadeInkPolicyTest.midScene(base, noise), L, D, t + 125L * k, lattice(.3f, t + 125L * k), true, true, false);
            boolean light = s.lightInk();
            if (!light) dark++;
            if (first < 0) first = light ? 1 : 0;
            if (previous != null && previous != light) flips++;
            previous = light;
            if (s.endorsed() != null) memory = new ShadeInkMemory(scene, opening.size(), s.endorsed(), "cfg", true, t);
        }
        return new int[]{dark, flips, first};
    }

    @Test public void successiveOpeningsOverAnEquivalentSceneNeverFlip() {
        for (float base : new float[]{.54f, .56f, .58f, .60f, .62f, .64f, .70f}) {
            for (int seed = 1; seed <= 3; seed++) {
                int[] r = sequence(base, new Random(seed), 40);
                assertEquals(base + "/" + seed, 0, r[1]);
                // Near the threshold (white about 3:1) the approved white holds from the first opening.
                if (base <= .58f) assertEquals(base + "/" + seed, 0, r[0]);
            }
        }
    }

    @Test public void aHeldInkIsLeftOnRobustEvidenceSoAMistakeIsNotPerpetuated() {
        // Memory says dark; this opening's backdrop is plainly dark (white reads, black does not).
        List<ShadeInkPolicy.Card> darkScene = new ArrayList<>();
        for (int k = 1; k <= 6; k++) darkScene.add(ShadeInkPolicyTest.card(k, .02f, false));
        ShadeInkState s = new ShadeInkState();
        s.acquire(1, darkScene, L, D, false, "memory", 0, lattice(.02f, 0));
        assertTrue(s.lightInk());
        assertTrue(s.planReason(), s.planReason().startsWith("memory:depart:"));
    }

    @Test public void restingEvidenceEndorsesTheCorrectInkWithoutRevisingTheOpening() {
        // The plan (white, kept: its evidence did not robustly depart); the still stack's measured
        // evidence robustly favours black on an unchanged backdrop: no revision now (intra-opening
        // stability), the endorsement for the next equivalent opening is black.
        ShadeInkState s = opened(ShadeInkPolicyTest.midScene(.56f, null), .3f, 0);
        assertTrue(s.lightInk());
        assertEquals(null, s.endorsed());
        for (long t = 125; t <= 500; t += 125) assertFalse(offer(s, ShadeInkPolicyTest.govMixedAtRest(true), t, .3f));
        assertTrue(s.lightInk());
        assertEquals(0, s.revisions());
        assertEquals(Boolean.FALSE, s.endorsed());
        // Projected-only evidence never endorses.
        ShadeInkState p = opened(ShadeInkPolicyTest.midScene(.56f, null), .3f, 0);
        offer(p, ShadeInkPolicyTest.govMixedAtRest(false), 125, .3f);
        assertEquals(null, p.endorsed());
    }

    @Test public void aFragileRestingCaptureIsNotEndorsedAsAChange() {
        // Measured evidence that departs only with the fresh margin (+-4 L*), not the held one (+-8).
        ShadeInkState s = opened(ShadeInkPolicyTest.midScene(.54f, null), .3f, 0);
        offer(s, ShadeInkPolicyTest.midScene(.62f, null), 125, .3f);
        assertTrue(s.lightInk());
        assertEquals(Boolean.TRUE, s.endorsed());
    }

    // ---- hygiene ----

    @Test public void generationCloseReopenAndRecycledRowsLeakNothing() {
        ShadeInkState s = opened(ShadeInkPolicyTest.govSplitY(false, .37f), .7f, 0);
        offer(s, ShadeInkPolicyTest.govSplitY(true, .37f), 125, .7f);
        offer(s, ShadeInkPolicyTest.govSplitY(true, .37f), 250, .7f);
        assertNotEquals(1f, s.target(6), 0f);
        s.forget(6);
        assertEquals(1f, s.target(6), 0f);
        assertEquals(1f, s.gain(6, 10_000), 0f);
        // An offer for another generation does nothing.
        assertFalse(s.offer(8, ShadeInkPolicyTest.govSplitY(true, .37f), L, D, 400, lattice(.7f, 400), true, true, false));
        assertEquals("hold:notStarted", s.note());
        // Reopen: a fresh plan.
        s.acquire(8, ShadeInkPolicyTest.home(false), L, D, true, 500, lattice(.14f, 500));
        assertTrue(s.planned(8));
        assertFalse(s.planned(7));
        assertEquals(0, s.exceptions());
        s.reset();
        assertFalse(s.planned(8));
        assertEquals(null, s.lightInk());
    }

    @Test public void easingIsByElapsedTimeNotCallbacks() {
        ShadeInkState a = opened(ShadeInkPolicyTest.govSplitY(false, .37f), .7f, 0), b = opened(ShadeInkPolicyTest.govSplitY(false, .37f), .7f, 0);
        for (ShadeInkState x : new ShadeInkState[]{a, b}) {
            offer(x, ShadeInkPolicyTest.govSplitY(true, .37f), 125, .7f);
            offer(x, ShadeInkPolicyTest.govSplitY(true, .37f), 250, .7f);
            assertEquals(1f, x.gain(6, 100), 0f);
        }
        for (int t = 101; t <= 200; t++) a.gain(6, t);
        assertEquals(a.gain(6, 200), b.gain(6, 200), 1e-4f);
        float target = a.target(6);
        assertEquals(target, a.gain(6, 5000), 0f);
        assertFalse(a.easing(6));
    }

    @Test public void secondaryOpacityIsFixedByThePlanNotPerSample() {
        ShadeInkState s = opened(ShadeInkPolicyTest.govSplitY(false, .9f), .8f, 0);
        float a = s.secondaryAlpha();
        List<ShadeInkPolicy.Card> varied = new ArrayList<>(ShadeInkPolicyTest.govSplitY(true, .5f));
        for (long t = 125; t < 3000; t += 125) {
            offer(s, t % 250 == 0 ? varied : ShadeInkPolicyTest.govSplitY(true, .95f), t, .8f);
            assertEquals(a, s.secondaryAlpha(), 0f);
        }
    }
}
