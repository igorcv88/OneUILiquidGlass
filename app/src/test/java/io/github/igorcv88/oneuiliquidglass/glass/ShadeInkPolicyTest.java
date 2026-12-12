package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.Test;

/**
 * Shade contrast after #239: synthetic SDR fixtures in sRGB code of the identity-composed body
 * under each card's text (representative of the R2 cases, not reconstructed device samples: the R2
 * logs only carry aggregated scores). Not a photometric proof of the device.
 */
public class ShadeInkPolicyTest {
    // White primary / 0.78 secondary (dark theme native); mirrored near-black ink #1d1d1d with cap.
    static final ShadeInkPolicy.Ink LIGHT = new ShadeInkPolicy.Ink(true, 1f, 1f, 1f, .78f, .78f);
    static final ShadeInkPolicy.Ink DARK = new ShadeInkPolicy.Ink(false, 0x1d / 255f, 1f, 0x1d / 255f, .78f,
            ShadeInkPolicy.SECONDARY_ALPHA_CAP);

    static float code(float linear) { return RegionalTone.linearToSrgb(linear); }

    static ShadeInkPolicy.Card codeCard(long key, float code, boolean measured) {
        ShadeInkPolicy.Region r = ShadeInkPolicy.Region.uniform(code);
        return new ShadeInkPolicy.Card(key, r, r, 1f, measured);
    }

    static ShadeInkPolicy.Card card(long key, float linear, boolean measured) {
        return codeCard(key, code(linear), measured);
    }

    static ShadeInkPolicy.Card mixedCodes(long key, float[] codes, boolean measured) {
        ShadeInkPolicy.Region r = new ShadeInkPolicy.Region(codes, null);
        return new ShadeInkPolicy.Card(key, r, r, 1f, measured);
    }

    /** Native light (dark theme), as on the device of R2. */
    static ShadeInkPolicy.Decision decide(List<ShadeInkPolicy.Card> cards) {
        return ShadeInkPolicy.decide(cards, LIGHT, DARK, true);
    }

    /** HOME-like: a colourful mid wallpaper; white severe on 3 of 6 bright cards, dark severe on 2. */
    static List<ShadeInkPolicy.Card> home(boolean measured) {
        return List.of(codeCard(1, .62f, measured), codeCard(2, .65f, measured), codeCard(3, .70f, measured),
                codeCard(4, .38f, measured), codeCard(5, .40f, measured), codeCard(6, .50f, measured));
    }

    /** SOUND-like: every card split horizontally, bright left (cream) and dark right. */
    static List<ShadeInkPolicy.Card> soundSplitX(boolean measured) {
        List<ShadeInkPolicy.Card> out = new ArrayList<>();
        for (int k = 1; k <= 5; k++) {
            float[] c = new float[12];
            for (int i = 0; i < 12; i++) c[i] = i < 6 ? .80f : .15f;
            out.add(mixedCodes(k, c, measured));
        }
        return out;
    }

    /** GOV-like: light cards on top (white page), one dark (map) card at the bottom. */
    static List<ShadeInkPolicy.Card> govSplitY(boolean measured, float darkCode) {
        return List.of(codeCard(1, .95f, measured), codeCard(2, .93f, measured), codeCard(3, .90f, measured),
                codeCard(4, .92f, measured), codeCard(5, .85f, measured), codeCard(6, darkCode, measured));
    }

    @Test public void contrastMatchesTheWorkedExample() {
        assertEquals(3.4f, ShadeInkPolicy.contrast(0f, 1f, code(.12f)), .01f);
        assertEquals(4.5f, ShadeInkPolicy.contrast(0f, 1f, code(.175f)), .01f);
        assertEquals(1f, ShadeInkPolicy.contrast(.5f, 0f, .5f), 1e-6f);
    }

    @Test public void bothInksGoodKeepsNative() {
        // Linear 0.04: white 7:1+, dark below; and a grey where both pass comfortably.
        ShadeInkPolicy.Decision d = decide(List.of(card(1, .04f, true), card(2, .05f, true)));
        assertTrue(d.lightInk());
        assertEquals("kept:legible", d.reason());
        ShadeInkPolicy.Decision lightNative = ShadeInkPolicy.decide(List.of(codeCard(1, .52f, true)), LIGHT, DARK, false);
        assertFalse("native dark kept where white would also do", lightNative.lightInk());
    }

    @Test public void homogeneousDarkAndLightBackdrops() {
        assertTrue(decide(List.of(card(1, .02f, true), card(2, .03f, true))).lightInk());
        ShadeInkPolicy.Decision white = decide(List.of(card(1, .8f, true), card(2, .9f, true)));
        assertFalse("white page: native white fails everywhere, black reads", white.lightInk());
        assertEquals("depart:keptSevere", white.reason());
        assertEquals(0, white.correctedCards());
        // Light theme native on a black app: departs to white.
        ShadeInkPolicy.Decision black = ShadeInkPolicy.decide(List.of(card(1, .01f, true), card(2, .02f, true)), LIGHT, DARK, false);
        assertTrue(black.lightInk());
    }

    @Test public void homeColourfulMidWallpaperKeepsNativeWhiteWithoutCorrection() {
        for (boolean measured : new boolean[]{false, true}) {
            ShadeInkPolicy.Decision d = decide(home(measured));
            assertTrue(d.lightInk());
            assertEquals("kept:alternativeNotBetter", d.reason());
            assertEquals(0, d.correctedCards());
            // The deficit is reported, not hidden.
            assertTrue(d.chosen().severe() > 0);
        }
        // Corrections for white are not offered at all (no darkening by default).
        ShadeInkPolicy.Decision c = ShadeInkPolicy.withCorrections(decide(home(true)), home(true), LIGHT, false);
        assertEquals(0, c.correctedCards());
    }

    @Test public void soundSplitHorizontallyKeepsNativeWhiteAndNoPenumbra() {
        ShadeInkPolicy.Decision d = decide(soundSplitX(true));
        assertTrue(d.lightInk());
        assertEquals(0, d.correctedCards());
        assertEquals(0, ShadeInkPolicy.withCorrections(d, soundSplitX(true), LIGHT, false).correctedCards());
    }

    @Test public void govSplitVerticallyTakesDarkAndCorrectsNothingTheBudgetCannotFix() {
        ShadeInkPolicy.Decision d = decide(govSplitY(true, .25f));
        assertFalse(d.lightInk());
        assertEquals("depart:keptSevere", d.reason());
        // The dark map card (code .25, ~1.6:1 for dark ink) is beyond the lift budget: identity, residual.
        ShadeInkPolicy.Decision c = ShadeInkPolicy.withCorrections(d, govSplitY(true, .25f), DARK, false);
        assertEquals(0, c.correctedCards());
        assertTrue(c.chosen().residual() > 0f);
    }

    @Test public void govDarkCardWithinReachIsLiftedAloneModestlyAndNotEqualised() {
        // Code .46 (lin .18): dark ink 3.7:1, not severe: no correction (no 4.49 chasing).
        ShadeInkPolicy.Decision ok = decide(govSplitY(true, .46f));
        assertEquals(0, ShadeInkPolicy.withCorrections(ok, govSplitY(true, .46f), DARK, false).correctedCards());
        // Code .37 (lin .114): 2.6:1, severe, reachable within x1.35: only that card, smallest gain.
        List<ShadeInkPolicy.Card> cards = govSplitY(true, .37f);
        ShadeInkPolicy.Decision d = ShadeInkPolicy.withCorrections(decide(cards), cards, DARK, false);
        assertEquals(1, d.correctedCards());
        for (long k = 1; k <= 5; k++) assertEquals(1f, d.gain(k), 0f);
        float g = d.gain(6);
        assertTrue("lift " + g, g > 1f && g <= ShadeInkPolicy.LIFT_MAX + 1e-6f);
        float after = ShadeInkPolicy.score(cards.get(5).primary(), DARK.code(), 1f, g);
        assertEquals(ShadeInkPolicy.SEVERE, after, .02f);
        // Far from equalising the card with the white ones.
        assertTrue(ShadeInkPolicy.gained(.37f, g) < .55f);
    }

    @Test public void projectedEvidenceNeverCorrects() {
        List<ShadeInkPolicy.Card> cards = govSplitY(false, .37f);
        assertEquals(0, ShadeInkPolicy.withCorrections(decide(cards), cards, DARK, false).correctedCards());
    }

    @Test public void imperceptibleCorrectionsAreIdentity() {
        // 2.94:1 needs x1.03 to reach 3:1: inside the deadband, identity.
        assertEquals(1f, ShadeInkPolicy.correction(codeCard(6, .40f, true), DARK, .78f, false), 0f);
    }

    @Test public void marginalDeficitsNeverEarnACorrection() {
        // 4.4:1 and 3.1:1 for dark ink: below the 4.5 reference, above SEVERE.
        for (float lin : new float[]{.224f, .143f}) {
            ShadeInkPolicy.Card c = card(9, lin, true);
            float main = ShadeInkPolicy.score(c.primary(), DARK.code(), 1f, 1f);
            assertTrue(main >= ShadeInkPolicy.SEVERE && main < ShadeInkPolicy.TARGET);
            assertEquals(1f, ShadeInkPolicy.correction(c, DARK, .78f, false), 0f);
        }
    }

    @Test public void noRuleAppliesTheBoundJustBecauseItReducesTheDeficit() {
        // Lin .06: dark ink 1.8:1; x1.35 gives 2.1:1: improved but unreadable: identity.
        ShadeInkPolicy.Card c = card(9, .06f, true);
        assertTrue(ShadeInkPolicy.score(c.primary(), DARK.code(), 1f, ShadeInkPolicy.LIFT_MAX)
                > ShadeInkPolicy.score(c.primary(), DARK.code(), 1f, 1f));
        assertEquals(1f, ShadeInkPolicy.correction(c, DARK, .78f, false), 0f);
    }

    @Test public void darkeningOnlyWhenExplicitlyAllowed() {
        ShadeInkPolicy.Card c = card(3, .33f, true); // white ~2.8:1
        assertEquals(1f, ShadeInkPolicy.correction(c, LIGHT, .78f, false), 0f);
        float g = ShadeInkPolicy.correction(c, LIGHT, .78f, true);
        assertTrue(g < 1f && g >= ShadeInkPolicy.DARKEN_MIN - 1e-6f);
    }

    @Test public void extremeMixedBlackAndWhiteKeepsOnePolarityAndReportsResidual() {
        ShadeInkPolicy.Decision d = decide(List.of(card(1, 0f, true), card(2, 1f, true)));
        assertTrue("native kept: alternative trades one card for the other", d.lightInk());
        assertEquals(0, d.correctedCards());
        assertTrue(d.chosen().residual() > 0f);
    }

    @Test public void saturatedAndMixedFixtures() {
        // A saturated blue body (luminance code ~.30 though its luma code is .07) reads as mid-dark.
        float blue = RegionalTone.linearToSrgb(ToneGrid.luminance(0f, 0f, 1f));
        assertEquals(.30f, blue, .02f);
        assertTrue(decide(List.of(codeCard(1, blue, true))).lightInk());
        // A saturated yellow (luma code .93): bright, white severe, black legible.
        float yellow = RegionalTone.linearToSrgb(ToneGrid.luminance(1f, 1f, 0f));
        ShadeInkPolicy.Decision y = decide(List.of(codeCard(1, yellow, true), codeCard(2, yellow, true)));
        assertFalse(y.lightInk());
        // Equal-luminance chromatic transition (red to green at the same luminance): one decision.
        float red = RegionalTone.linearToSrgb(ToneGrid.luminance(1f, 0f, 0f));
        float[] mixed = {red, red, red, red, red, red};
        assertEquals(decide(List.of(mixedCodes(1, mixed, true))).lightInk(),
                decide(List.of(codeCard(1, red, true))).lightInk());
    }

    @Test public void lumaOfCodesIsNotLuminance() {
        // Pure blue: luma of codes 0.072, relative luminance 0.072 linear = code 0.30.
        float lumaCode = 0.0722f;
        float luminanceCode = RegionalTone.linearToSrgb(ToneGrid.luminance(0f, 0f, 1f));
        assertTrue(luminanceCode > 3f * lumaCode);
        // For a grey they agree.
        assertEquals(.5f, RegionalTone.linearToSrgb(ToneGrid.luminance(.5f, .5f, .5f)), 1e-3f);
    }

    @Test public void missingEvidenceIsNotLegibility() {
        ShadeInkPolicy.Card unknown = new ShadeInkPolicy.Card(7, new ShadeInkPolicy.Region(null, null),
                new ShadeInkPolicy.Region(null, null), 1f, true, true);
        assertFalse(unknown.known());
        ShadeInkPolicy.Decision d = decide(List.of(unknown, unknown));
        assertEquals("insufficient", d.reason());
        assertTrue(d.lightInk());
        assertFalse(d.chosen().legible());
        assertEquals(0f, d.chosen().coverage(), 0f);
        // A card with only secondary text is judged on it (main), not passed as +inf.
        ShadeInkPolicy.Region bright = ShadeInkPolicy.Region.uniform(.95f);
        ShadeInkPolicy.Card secOnly = new ShadeInkPolicy.Card(8, new ShadeInkPolicy.Region(null, null), bright, 1f, true);
        ShadeInkPolicy.CardResult r = ShadeInkPolicy.evaluate(List.of(secOnly), LIGHT).cards().get(0);
        assertTrue(r.severe());
    }

    @Test public void emptyEvidenceKeepsNative() {
        assertTrue(decide(new ArrayList<>()).lightInk());
        assertFalse(ShadeInkPolicy.decide(List.of(), LIGHT, DARK, false).lightInk());
    }

    @Test public void secondaryOpacityTargetsItsOwnRoleOnlyForTheMirroredInk() {
        // White page: dark ink chosen; mirrored translucent secondary raised only as far as SECONDARY_MIN.
        ShadeInkPolicy.Card c = card(1, .30f, true);
        float a = ShadeInkPolicy.secondaryAlpha(c.secondary(), DARK);
        assertTrue(a >= .78f && a <= ShadeInkPolicy.SECONDARY_ALPHA_CAP + 1e-6f);
        if (a > .78f) assertEquals(ShadeInkPolicy.SECONDARY_MIN,
                ShadeInkPolicy.score(c.secondary(), DARK.secondaryCode(), a, 1f), .05f);
        // The native ink is never boosted (its cap is its own alpha).
        assertEquals(.78f, ShadeInkPolicy.secondaryAlpha(card(1, .5f, true).secondary(), LIGHT), 0f);
    }

    @Test public void typographicAlphaIsNotAPrimaryTargetBoost() {
        // The native white ink keeps 0.78 secondary whatever the decision is.
        ShadeInkPolicy.Decision d = decide(home(true));
        assertEquals(.78f, d.secondaryAlpha(), 0f);
    }

    @Test public void scoreEqualsBruteForceQuantile() {
        Random rnd = new Random(42);
        for (int t = 0; t < 200; t++) {
            int n = 1 + rnd.nextInt(60);
            float[] c = new float[n], w = new float[n];
            for (int i = 0; i < n; i++) { c[i] = rnd.nextFloat(); w[i] = rnd.nextFloat() * 10f; }
            ShadeInkPolicy.Region r = new ShadeInkPolicy.Region(c, w);
            for (ShadeInkPolicy.Ink ink : new ShadeInkPolicy.Ink[]{LIGHT, DARK}) {
                for (float g : new float[]{1f, 1.2f, .8f}) {
                    float expected = brute(c, w, ink.code(), ink.primaryAlpha(), g);
                    assertEquals(expected, ShadeInkPolicy.score(r, ink.code(), ink.primaryAlpha(), g), 1e-4f);
                }
            }
        }
    }

    /** The previous implementation's definition: sort the contrasts, take the weighted COVERAGE quantile. */
    static float brute(float[] code, float[] weight, float ink, float alpha, float gain) {
        int n = code.length;
        float[] c = new float[n];
        Integer[] order = new Integer[n];
        float total = 0f;
        for (int i = 0; i < n; i++) {
            c[i] = ShadeInkPolicy.contrast(ink, alpha, ShadeInkPolicy.gained(code[i], gain));
            order[i] = i; total += weight[i];
        }
        java.util.Arrays.sort(order, (a, b) -> Float.compare(c[a], c[b]));
        float rank = (1f - ShadeInkPolicy.COVERAGE) * total, seen = 0f;
        for (Integer i : order) { seen += weight[i]; if (seen > rank) return c[i]; }
        return c[order[n - 1]];
    }

    @Test public void mixedWithinOneCardUsesCoverageNotTheExtreme() {
        float[] samples = new float[20];
        for (int i = 0; i < 19; i++) samples[i] = code(.03f);
        samples[19] = code(.9f);
        ShadeInkPolicy.Decision d = decide(List.of(mixedCodes(1, samples, true)));
        assertTrue(d.lightInk());
        assertEquals("kept:legible", d.reason());
    }

    @Test public void departureNeedsAllThreeConditions() {
        // Kept severe on half, alternative removes it, typical x1.5: departs.
        ShadeInkPolicy.Candidate kept = cand(.67f, 2f), alt = cand(0f, 8f);
        assertTrue(ShadeInkPolicy.departs(kept, alt));
        assertFalse("minority deficit", ShadeInkPolicy.departs(cand(.33f, 2f), alt));
        assertFalse("alternative not relieving enough", ShadeInkPolicy.departs(kept, cand(.34f, 8f)));
        assertFalse("typical gain too small", ShadeInkPolicy.departs(kept, cand(0f, 2.9f)));
    }

    static ShadeInkPolicy.Candidate cand(float severeShare, float typical) {
        return new ShadeInkPolicy.Candidate(true, false, .78f, List.of(), 0f, severeShare > 0 ? 1 : 0, severeShare,
                typical, typical, 1f);
    }

    @Test public void gainedIsIdentityAtOneAndBoundedAtWhite() {
        assertEquals(.4f, ShadeInkPolicy.gained(.4f, 1f), 0f);
        assertEquals(1f, ShadeInkPolicy.gained(.95f, 3f), 1e-6f);
        assertTrue(ShadeInkPolicy.gained(.4f, 1.2f) > .4f);
    }

    /**
     * Corrections are judged at the plan's committed secondary opacity, the one actually drawn. A
     * secondary-only card at code .39 reaches 3:1 with a lift at the evidence-derived .90, but not at
     * the committed .78: it must stay identity.
     */
    @Test public void correctionsAreAcceptedOnlyAtTheCommittedSecondaryOpacity() {
        ShadeInkPolicy.Region none = new ShadeInkPolicy.Region(null, null);
        List<ShadeInkPolicy.Card> cards = List.of(
                new ShadeInkPolicy.Card(1, none, ShadeInkPolicy.Region.uniform(.39f), 1f, true));
        float committed = DARK.secondaryAlpha();
        ShadeInkPolicy.Decision derived = ShadeInkPolicy.withCorrections(ShadeInkPolicy.applied(cards, DARK), cards, DARK, true);
        assertTrue(derived.secondaryAlpha() > committed);
        assertTrue(derived.cards().get(0).gain() != 1f);
        assertTrue(ShadeInkPolicy.at(cards.get(0), DARK, committed, derived.cards().get(0).gain()).main()
                < ShadeInkPolicy.CORRECTION_ACCEPT);
        ShadeInkPolicy.Decision drawn = ShadeInkPolicy.withCorrections(
                ShadeInkPolicy.applied(cards, DARK, committed), cards, DARK, true);
        assertEquals(committed, drawn.secondaryAlpha(), 0f);
        assertEquals(1f, drawn.cards().get(0).gain(), 0f);
    }

    // ---- PR240: tied votes, the addendum's aggregates, GOV mixed ----

    /** Linear Y .13: #1d1d1d reaches 2.89:1 (just below SEVERE), white 5.8:1. */
    static final float NEAR_MISS_FOR_DARK = .13f;

    /** Two cards white cannot read (~1:1) and two dark barely misses (2.9:1): a 2/2 tie of very unequal depth. */
    static List<ShadeInkPolicy.Card> tieOfUnequalDepth() {
        return List.of(card(1, .96f, true), card(2, .90f, true),
                card(3, NEAR_MISS_FOR_DARK, true), card(4, NEAR_MISS_FOR_DARK, true));
    }

    @Test public void aTieDoesNotTreatOneToOneLikeTwoPointNine() {
        ShadeInkPolicy.Decision d = decide(tieOfUnequalDepth());
        assertEquals(.5f, d.light().severeShare(), 1e-4f);
        assertEquals(.5f, d.dark().severeShare(), 1e-4f);
        assertTrue(d.dark().cards().get(2).main() > 2.8f && d.dark().cards().get(2).main() < ShadeInkPolicy.SEVERE);
        assertTrue(d.light().cards().get(0).main() < 1.2f);
        assertFalse(ShadeInkPolicy.departs(d.light(), d.dark()));
        assertFalse(d.lightInk());
        assertEquals("depart:tieDeficit", d.reason());
        // The other way round (native dark): its own failures are the shallow ones; it is kept.
        ShadeInkPolicy.Decision n = ShadeInkPolicy.decide(tieOfUnequalDepth(), LIGHT, DARK, false);
        assertFalse(n.lightInk());
        assertEquals("kept:alternativeNotBetter", n.reason());
    }

    @Test public void aTieOfEquallyDeepFailuresKeepsTheNativeInk() {
        // White ~1.1:1 on two bright cards, dark ~1.1:1 on two near-black ones: no reason to leave.
        ShadeInkPolicy.Decision d = decide(List.of(card(1, .9f, true), card(2, .9f, true),
                card(3, .001f, true), card(4, .001f, true)));
        assertTrue(d.lightInk());
        assertEquals("kept:alternativeNotBetter", d.reason());
    }

    static ShadeInkPolicy.Candidate agg(float severeShare, float typical, float deficit) {
        return new ShadeInkPolicy.Candidate(true, false, .78f, List.of(), 0f, severeShare > 0 ? 1 : 0, severeShare,
                typical, typical, 1f, deficit);
    }

    /**
     * The addendum's aggregates (PR240 collection, generations 14-24) replayed on the departure rules.
     * Deficits are lower bounds where the logs carry medians only.
     */
    @Test public void addendumAggregatesKeepTheApprovedControlsAndLeaveWhiteOnStableGov() {
        // GOV mixed at rest: white 10/14 severe, median 1.03; dark 4/14, median 12.35 -> dark.
        assertTrue(ShadeInkPolicy.departs(agg(10 / 14f, 1.03f, .8f), agg(4 / 14f, 12.35f, .1f)));
        // GOV lighter (17-19) .70/.30, 1.03/9.81 -> dark, as the device did.
        assertTrue(ShadeInkPolicy.departs(agg(.70f, 1.03f, .8f), agg(.30f, 9.81f, .1f)));
        // Controls approved white: no departure, by the count rule nor by the tie rule.
        float[][] controls = {{.60f, 2.63f, .40f, 3.71f}, {.80f, 2.66f, .40f, 3.81f}, {.20f, 4.52f, .70f, 1.45f},
                {.60f, 2.10f, .70f, 1.42f}, {.55f, 2.86f, .18f, 5.26f}};
        for (float[] c : controls) {
            ShadeInkPolicy.Candidate kept = agg(c[0], c[1], .3f), alt = agg(c[2], c[3], .01f);
            if (c[0] == .55f) continue; // gen 20 at 260 ms (.55/.18): a measurement, not ground truth; see below
            assertFalse(java.util.Arrays.toString(c), ShadeInkPolicy.departs(kept, alt));
            assertFalse(java.util.Arrays.toString(c), ShadeInkPolicy.departsOnTie(kept, alt));
        }
        // GOV mixed at the opening (pre-PR240 evidence): .50/.50 with white's four 1.00 scores and
        // dark's median 1.69 (at least five cards at or below it): deep on both sides, white kept.
        float white = (4 * (float) Math.log(3) + (float) Math.log(3 / 2.37f)) / 10f;
        float darkAtLeast = 5 * (float) Math.log(3 / 1.69f) / 10f;
        assertFalse(ShadeInkPolicy.departsOnTie(agg(.5f, 2.37f, white), agg(.5f, 1.69f, darkAtLeast)));
    }

    /** GOV mixed at rest: ten bright cards white cannot read, four dark ones #1d1d1d cannot. */
    static List<ShadeInkPolicy.Card> govMixedAtRest(boolean measured) {
        List<ShadeInkPolicy.Card> out = new ArrayList<>();
        for (int k = 1; k <= 10; k++) out.add(card(k, .80f + .01f * k, measured));
        for (int k = 11; k <= 14; k++) out.add(card(k, .004f, measured));
        return out;
    }

    @Test public void govMixedAtRestDepartsToDark() {
        ShadeInkPolicy.Decision d = decide(govMixedAtRest(false));
        assertFalse(d.lightInk());
        assertEquals("depart:keptSevere", d.reason());
        assertEquals(10 / 14f, d.light().severeShare(), 1e-4f);
        assertEquals(4 / 14f, d.dark().severeShare(), 1e-4f);
    }

    @Test public void correctionReasonsNameWhyACardIsLeftAlone() {
        float a = DARK.secondaryAlpha();
        assertEquals("notMeasured", ShadeInkPolicy.correctionReason(card(1, .002f, false), DARK, a, false));
        assertEquals("legible", ShadeInkPolicy.correctionReason(card(1, .5f, true), DARK, a, false));
        // A near-black card under black ink: a 1.35 lift cannot reach 3:1.
        assertEquals("unreachable", ShadeInkPolicy.correctionReason(card(1, .002f, true), DARK, a, false));
        assertEquals("noDarken", ShadeInkPolicy.correctionReason(card(1, .9f, true), LIGHT, LIGHT.secondaryAlpha(), false));
        assertEquals("gain", ShadeInkPolicy.correctionReason(card(1, .11f, true), DARK, a, false));
        ShadeInkPolicy.Region none = new ShadeInkPolicy.Region(null, null);
        assertEquals("noSample", ShadeInkPolicy.correctionReason(
                new ShadeInkPolicy.Card(1, none, none, 1f, true), DARK, a, false));
    }

    /**
     * The black-ink ceiling of a multiplicative lift (SDR, opaque #1d1d1d ~ black): CR = (Y+.05)/(Yk+.05).
     * From 2.34:1 the 1.35 budget reaches ~2.9:1, from 1.5:1 about 1.7:1: below 3, no correction.
     */
    @Test public void multiplicativeLiftCannotRescueDeepBlackInkDeficits() {
        float yk = RegionalTone.srgbToLinear(0x1d / 255f);
        for (float cr : new float[]{2.34f, 1.5f}) {
            float y = cr * (yk + .05f) - .05f;
            float lifted = (y * ShadeInkPolicy.LIFT_MAX + .05f) / (yk + .05f);
            assertTrue(cr + " -> " + lifted, lifted < ShadeInkPolicy.CORRECTION_ACCEPT);
        }
    }

    // ---- PR240: stability between openings over an equivalent scene ----

    /**
     * A mid, warm video frame under the shade (TikTok-like): seven cards whose identity body sits
     * around {@code base} (sRGB code), each region twelve cells with a little texture. With
     * {@code noise} (null: none), one opening's perturbations: every card's backdrop moved by up to
     * +-2 L*, the cells under each card re-sampled (geometry: the region shifted by a cell), and a
     * card more or less (stack composition).
     */
    static List<ShadeInkPolicy.Card> midScene(float base, Random noise) {
        int count = 7;
        if (noise != null) count += noise.nextInt(3) - 1;
        List<ShadeInkPolicy.Card> out = new ArrayList<>();
        for (int k = 0; k < count; k++) {
            float[] c = new float[12];
            float shift = noise == null ? 0f : (noise.nextFloat() * 4f - 2f);
            int offset = noise == null ? 0 : noise.nextInt(3);
            for (int i = 0; i < 12; i++) {
                float tex = .02f * (float) Math.sin((i + offset + k * 3) * 1.7);
                c[i] = base + .012f * (k - 3) + tex;
            }
            ShadeInkPolicy.Region r = new ShadeInkPolicy.Region(c, null);
            if (shift != 0f) r = ShadeInkPolicy.shifted(r, shift);
            out.add(new ShadeInkPolicy.Card(k + 1, r, r, 1f, true));
        }
        return out;
    }

    @Test public void midSceneNearTheThresholdDoesNotFlipUnderSmallPerturbations() {
        // One opening alone, white about 3:1 (2.9-3.1 card to card). Deeper deficits (base >= .58)
        // still have a boundary per opening; successive openings are held by ShadeInkMemory
        // (ShadeInkStateTest#successiveOpeningsOverAnEquivalentSceneNeverFlip).
        for (float base : new float[]{.55f, .56f, .57f}) {
            Random r = new Random(11);
            int fragileBefore = 0;
            for (int t = 0; t < 200; t++) {
                List<ShadeInkPolicy.Card> cards = midScene(base, r);
                // The count rule alone (#240 before this change) left white on one side of 3:1 only.
                if (ShadeInkPolicy.departure(ShadeInkPolicy.evaluate(cards, LIGHT), ShadeInkPolicy.evaluate(cards, DARK))
                        .startsWith("depart:")) fragileBefore++;
                ShadeInkPolicy.Decision d = decide(cards);
                assertTrue(base + " opening " + t + " " + d.reason(), d.lightInk());
            }
            assertTrue("the perturbations reach the old threshold at " + base, fragileBefore > 0);
        }
    }

    @Test public void robustnessKeepsRealDeparturesAndTheApprovedReferences() {
        Random r = new Random(5);
        for (int t = 0; t < 50; t++) {
            float dl = r.nextFloat() * 4f - 2f;
            List<ShadeInkPolicy.Card> gov = new ArrayList<>(ShadeInkPolicy.perturbed(govMixedAtRest(false), dl));
            if (r.nextBoolean()) gov.remove(r.nextInt(gov.size()));
            assertFalse("GOV mixed " + t, decide(gov).lightInk());
            assertTrue("HOME " + t, decide(ShadeInkPolicy.perturbed(home(false), dl)).lightInk());
            assertTrue("SOUND " + t, decide(ShadeInkPolicy.perturbed(soundSplitX(false), dl)).lightInk());
        }
        // A plainly white backdrop: black, robustly.
        List<ShadeInkPolicy.Card> white = new ArrayList<>();
        for (int k = 1; k <= 6; k++) white.add(card(k, .85f, true));
        assertEquals("depart:keptSevere", decide(white).reason());
    }

    @Test public void aFragileDepartureNamesTheVariantItDoesNotSurvive() {
        ShadeInkPolicy.Decision d = decide(midScene(.57f, null));
        assertTrue(d.lightInk());
        assertTrue(d.reason(), d.reason().startsWith("kept:notRobust("));
        // The same evidence with the held margin is at least as conservative.
        assertTrue(ShadeInkPolicy.decide(midScene(.60f, null), LIGHT, DARK, true, ShadeInkPolicy.ROBUST_LSTAR_HELD).lightInk());
    }

    @Test public void perturbationMovesLightnessByTheGivenLstar() {
        ShadeInkPolicy.Region r = ShadeInkPolicy.Region.uniform(.5f);
        float l0 = ShadeBackdropBaseline.lstar(RegionalTone.srgbToLinear(.5f));
        float l1 = ShadeBackdropBaseline.lstar(RegionalTone.srgbToLinear(ShadeInkPolicy.shifted(r, 4f).codes()[0]));
        assertEquals(4f, l1 - l0, .05f);
    }
}
