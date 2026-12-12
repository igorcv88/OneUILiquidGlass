package io.github.igorcv88.oneuiliquidglass.glass;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Shade contrast after #239: the photometric judgement of one Shade opening's text polarity, its
 * secondary-text opacity and the exceptional per-card tonal correction. Pure: no Android, no clocks.
 *
 * <p>Contract (foreground first, native first):</p>
 * <ol>
 *   <li>Both inks are judged on the SAME identity material and the SAME population, without any
 *       correction: the first evaluation never contains an optical intervention.</li>
 *   <li>A card is judged on the backdrop under its own text regions; a region's score is the contrast
 *       {@link #COVERAGE} of its area-weighted samples reach (robust to a few outliers, not the extreme).
 *       Cards weigh equally (one notification, one unit; normalised), never by raw pixel area, so a
 *       projected row and a measured text extent are comparable.</li>
 *   <li>The theme's native ink is kept unless it fails SEVERELY on a large share of the stack's main
 *       text AND the alternative removes most of that failure AND raises the typical contrast clearly
 *       ({@link #departs}). WCAG 4.5:1 is a reference reported in the logs, never a trigger: a native
 *       ink that is only below 4.5 (but above {@link #SEVERE}) stays.</li>
 *   <li>Secondary opacity is raised (mirrored ink only, within its cap) to {@link #SECONDARY_MIN}, the
 *       secondary text's own role, not to the primary target.</li>
 *   <li>The exceptional correction is computed only AFTER the polarity is fixed, only for that
 *       polarity, only for a measured card whose main text is severely deficient
 *       ({@link #CORRECTION_ELIGIBLE}), and only when the budget really makes it readable
 *       ({@link #CORRECTION_ACCEPT}); otherwise 1 and the residual is reported. Darkening a light-ink
 *       card's body (the R2 penumbra) is not offered unless the caller explicitly allows it.</li>
 *   <li>Missing evidence is not legibility: a card whose text regions fall outside the capture is
 *       unknown, excluded from the shares and reported in {@link Candidate#coverage}.</li>
 * </ol>
 */
public final class ShadeInkPolicy {
    private ShadeInkPolicy() { }

    /** Reference contrast for normal text (WCAG 2.x): reported, never a trigger of an intervention. */
    public static final float TARGET = 4.5f;
    /** Below this a card's main text is severely deficient (WCAG's large-text / non-text floor). */
    public static final float SEVERE = 3.0f;
    /** Secondary text is legible at this contrast (its role: metadata, not the body). */
    public static final float SECONDARY_MIN = 3.0f;
    /** Share of a region's samples that must reach the contrast (its score is that quantile). */
    public static final float COVERAGE = 0.90f;
    /** Highest opacity mirrored secondary text is raised to: primary stays visibly stronger. */
    public static final float SECONDARY_ALPHA_CAP = 0.90f;
    /**
     * Budget of the exceptional correction (linear-light gain on the card's body): lifting a dark card
     * for dark ink, darkening a light card for light ink (the latter only when allowed).
     */
    public static final float LIFT_MAX = 1.35f, DARKEN_MIN = 0.74f;
    /** A needed correction closer to identity than this (|ln g|) is not applied: identity holds. */
    public static final float IDENTITY_DEADBAND = 0.03f;

    /**
     * Departure from the native ink (or, in a session revision, from the applied one). All three:
     * <ul>
     *   <li>the kept ink leaves at least {@code DEPART_SEVERE_SHARE} of the known cards severely
     *       deficient (a majority rule: below it, a switch only trades one minority deficit for
     *       another, and the theme's own design is kept);</li>
     *   <li>the alternative strictly less than {@code 1/DEPART_RELIEF} of that share (it removes most of it);</li>
     *   <li>the alternative's typical (median card) main contrast is at least {@code DEPART_TYPICAL}
     *       times the kept one's (+0.4 in ln: a visible gain, not a count flipping at 2.99/3.01).</li>
     * </ul>
     */
    public static final float DEPART_SEVERE_SHARE = 0.5f, DEPART_RELIEF = 2f, DEPART_TYPICAL = 1.5f;
    /**
     * PR240, tied votes: when both inks leave the same share of cards severe (within this), the count
     * alone treats a card at 1:1 like one at 2.9:1. Then the ink whose severe failures are at least
     * {@code DEPART_RELIEF} times shallower ({@link Candidate#deficit}, mean ln(SEVERE / main) over the
     * known cards) is the better one; the native ink still wins any tie that is not that lopsided.
     * Only an exact tie: a lower or higher share is decided by the rules above, unchanged.
     */
    public static final float TIE_SHARE = 1e-3f;
    /** Below this share of known cards the evidence is insufficient: native identity, no correction. */
    public static final float MIN_COVERAGE = 0.5f;
    /**
     * A card is a correction candidate only when its main text is SEVERELY deficient: a marginal
     * deficit (3.x, even 4.49 against the 4.5 reference) never earns an optical change.
     */
    public static final float CORRECTION_ELIGIBLE = SEVERE;
    /**
     * A correction is accepted only if the budget brings the main text to at least this (an acceptable
     * reading); one that would only reduce the deficit is discarded and the residual reported. With
     * the lift budget (x1.35 linear) a dark-ink card is therefore correctable only from about 2.2:1;
     * a darker card keeps its deficit (no heavier veil to hide it).
     */
    public static final float CORRECTION_ACCEPT = SEVERE;

    /**
     * An ink: the sRGB code (grey) and opacity of its primary text, and of its secondary text (the
     * weakest measured secondary colour); {@code secondaryCap} the opacity the foreground can reach.
     */
    public record Ink(boolean light, float code, float primaryAlpha, float secondaryCode, float secondaryAlpha,
                      float secondaryCap) {
        public Ink {
            code = clamp(code);
            secondaryCode = Float.isFinite(secondaryCode) ? clamp(secondaryCode) : code;
            primaryAlpha = alphaOr(primaryAlpha, 1f);
            secondaryAlpha = alphaOr(secondaryAlpha, primaryAlpha);
            secondaryCap = Float.isFinite(secondaryCap) ? Math.max(secondaryAlpha, Math.min(1f, secondaryCap)) : secondaryAlpha;
        }
        public Ink(boolean light, float code, float primaryAlpha, float secondaryCode, float secondaryAlpha) {
            this(light, code, primaryAlpha, secondaryCode, secondaryAlpha, SECONDARY_ALPHA_CAP);
        }
        public Ink(boolean light, float code, float primaryAlpha, float secondaryAlpha) {
            this(light, code, primaryAlpha, code, secondaryAlpha);
        }
    }

    /**
     * Backdrop under a text region as the identity material composes it: luminance as sRGB codes (0-1)
     * with their weights. Sorted once at construction (no allocation when scored).
     */
    public static final class Region {
        final float[] code, weight;
        final float total;
        public Region(float[] code, float[] weight) {
            int n = code == null ? 0 : code.length;
            float[] c = new float[n], w = new float[n];
            for (int i = 0; i < n; i++) {
                c[i] = clamp(code[i]);
                w[i] = weight != null && weight.length == n ? Math.max(0f, finiteOr(weight[i], 0f)) : 1f;
            }
            // Sort by code (insertion: regions hold at most ~100 samples), weights along.
            for (int i = 1; i < n; i++) {
                float kc = c[i], kw = w[i];
                int j = i - 1;
                while (j >= 0 && c[j] > kc) { c[j + 1] = c[j]; w[j + 1] = w[j]; j--; }
                c[j + 1] = kc; w[j + 1] = kw;
            }
            float t = 0f;
            for (float x : w) t += x;
            this.code = c; this.weight = w; this.total = t;
        }
        public static Region uniform(float code) { return new Region(new float[]{code}, new float[]{1f}); }
        public boolean empty() { return !(total > 0f); }
        public int size() { return code.length; }
        public float[] codes() { return code.clone(); }
        /** The weighted {@code q} quantile of the codes (lower: the darker side). */
        public float quantile(float q) {
            if (empty()) return Float.NaN;
            float rank = Math.max(0f, Math.min(1f, q)) * total, seen = 0f;
            for (int i = 0; i < code.length; i++) {
                seen += weight[i];
                if (seen >= rank && weight[i] > 0f) return code[i];
            }
            return code[code.length - 1];
        }
    }

    /**
     * One card. {@code key}: its row for the caller. {@code relevance}: its weight (normalised by the
     * policy). {@code measured}: regions from the card's real text views (true) or the projected
     * resting layout (false: never enough for an optical correction). {@code known}: its regions were
     * on the capture (false: unknown, excluded and reported).
     */
    public record Card(long key, Region primary, Region secondary, float relevance, boolean measured, boolean known) {
        public Card {
            relevance = Float.isFinite(relevance) && relevance > 0f ? relevance : 1f;
            if (primary == null) primary = new Region(null, null);
            if (secondary == null) secondary = new Region(null, null);
            known = known && !(primary.empty() && secondary.empty());
        }
        public Card(long key, Region primary, Region secondary, float relevance, boolean measured) {
            this(key, primary, secondary, relevance, measured, true);
        }
    }

    /** One card under one polarity. {@code gain}: the correction (1: identity). */
    public record CardResult(long key, float primaryContrast, float secondaryContrast, float secondaryAlpha,
                             boolean legible, float gain, float residual, boolean severe, boolean known) {
        public boolean corrected() { return gain != 1f; }
        /** The contrast of the card's main text: its primary, or its secondary when it has no primary. */
        public float main() { return Float.isFinite(primaryContrast) ? primaryContrast : secondaryContrast; }
    }

    /** One polarity for the whole set, at identity. */
    public record Candidate(boolean lightInk, boolean legible, float secondaryAlpha, List<CardResult> cards,
                            float residual, int severe, float severeShare, float typical, float worstPrimary,
                            float coverage, float deficit) {
        /** Without a deficit (NaN: the tie rule cannot apply). */
        public Candidate(boolean lightInk, boolean legible, float secondaryAlpha, List<CardResult> cards,
                         float residual, int severe, float severeShare, float typical, float worstPrimary,
                         float coverage) {
            this(lightInk, legible, secondaryAlpha, cards, residual, severe, severeShare, typical, worstPrimary,
                    coverage, Float.NaN);
        }
        /** Kept for log compatibility: identity candidates carry no correction. */
        public int modified() {
            int n = 0;
            for (CardResult c : cards) if (c.corrected()) n++;
            return n;
        }
    }

    /** The decision. {@code reason}: why this polarity; {@code light}/{@code dark}: both candidates. */
    public record Decision(boolean lightInk, float secondaryAlpha, List<CardResult> cards, String reason,
                           Candidate light, Candidate dark) {
        public Candidate chosen() { return lightInk ? light : dark; }
        public float gain(long key) {
            for (CardResult c : cards) if (c.key == key) return c.gain;
            return 1f;
        }
        public int correctedCards() {
            int n = 0;
            for (CardResult c : cards) if (c.corrected()) n++;
            return n;
        }
        public String describe() {
            Candidate c = chosen();
            return String.format(java.util.Locale.ROOT,
                    "candidate=%s reason=%s cards=%d corrected=%d secAlpha=%.3f residual=%.4f severe=%d coverage=%.2f"
                            + " light[ok=%s worst=%.2f typ=%.2f sevShare=%.2f res=%.4f sev=%d def=%.3f]"
                            + " dark[ok=%s worst=%.2f typ=%.2f sevShare=%.2f res=%.4f sev=%d def=%.3f]",
                    lightInk ? "light" : "dark", reason, cards.size(), correctedCards(), secondaryAlpha,
                    c.residual, c.severe, c.coverage,
                    light.legible, light.worstPrimary, light.typical, light.severeShare, light.residual, light.severe, light.deficit,
                    dark.legible, dark.worstPrimary, dark.typical, dark.severeShare, dark.residual, dark.severe, dark.deficit);
        }
    }

    // ---- photometry ----

    /** WCAG contrast of text {@code ink} at opacity {@code alpha} over backdrop code {@code back} (sRGB-space blend). */
    public static float contrast(float ink, float alpha, float back) {
        float b = clamp(back);
        float e = alpha * clamp(ink) + (1f - alpha) * b;
        float yb = RegionalTone.srgbToLinear(b), ye = RegionalTone.srgbToLinear(e);
        float hi = Math.max(yb, ye), lo = Math.min(yb, ye);
        return (hi + .05f) / (lo + .05f);
    }

    /** The backdrop code after a linear-light gain (white completes a lift past SDR white, as the compositor). */
    public static float gained(float code, float gain) {
        if (gain == 1f) return code;
        float y = RegionalTone.srgbToLinear(clamp(code)) * gain;
        return RegionalTone.linearToSrgb(Math.min(1f, Math.max(0f, y)));
    }

    /**
     * The contrast {@link #COVERAGE} of the region's weighted samples reach (NaN for an empty region:
     * no text of that kind, never "legible by default"). Exact and allocation-free: over the codes
     * (sorted once in {@link Region}) the contrast is unimodal, 1 where the gained backdrop equals the
     * ink's blended colour and rising monotonically on each side, so the contrasts in ascending order
     * are the merge of the two sides walked outwards from that pivot.
     */
    public static float score(Region r, float ink, float alpha, float gain) {
        if (r.empty()) return Float.NaN;
        int n = r.code.length;
        float target = clamp(ink);
        int pivot = 0;
        while (pivot < n && gained(r.code[pivot], gain) < target) pivot++;
        int lo = pivot - 1, hi = pivot;
        float rank = (1f - COVERAGE) * r.total, seen = 0f, last = Float.NaN;
        while (lo >= 0 || hi < n) {
            float cl = lo >= 0 ? contrast(ink, alpha, gained(r.code[lo], gain)) : Float.POSITIVE_INFINITY;
            float ch = hi < n ? contrast(ink, alpha, gained(r.code[hi], gain)) : Float.POSITIVE_INFINITY;
            int i;
            if (cl <= ch) { i = lo--; last = cl; } else { i = hi++; last = ch; }
            seen += r.weight[i];
            if (seen > rank) return last;
        }
        return last;
    }

    // ---- per card ----

    /** Smallest secondary opacity in [base, cap] reaching {@link #SECONDARY_MIN} (cap when it cannot). */
    static float secondaryAlpha(Region r, Ink ink) {
        float base = ink.secondaryAlpha;
        if (r.empty() || ink.secondaryCap <= base) return base;
        if (score(r, ink.secondaryCode, base, 1f) >= SECONDARY_MIN) return base;
        float cap = ink.secondaryCap;
        if (score(r, ink.secondaryCode, cap, 1f) < SECONDARY_MIN) return cap;
        float lo = base, hi = cap;
        for (int i = 0; i < 12; i++) {
            float mid = (lo + hi) * .5f;
            if (score(r, ink.secondaryCode, mid, 1f) >= SECONDARY_MIN) hi = mid; else lo = mid;
        }
        return hi;
    }

    private static float shortfall(float have, float want) {
        return Float.isFinite(have) && have < want ? (float) Math.log(want / Math.max(1f, have)) : 0f;
    }

    /** A card at gain {@code g} with the secondary opacity {@code alpha}. */
    static CardResult at(Card card, Ink ink, float alpha, float g) {
        if (!card.known) return new CardResult(card.key, Float.NaN, Float.NaN, alpha, false, 1f, 0f, false, false);
        float p = score(card.primary, ink.code, ink.primaryAlpha, g);
        float s = score(card.secondary, ink.secondaryCode, alpha, g);
        float main = Float.isFinite(p) ? p : s;
        boolean legible = (!Float.isFinite(p) || p >= TARGET) && (!Float.isFinite(s) || s >= SECONDARY_MIN);
        float res = shortfall(p, TARGET) + shortfall(s, SECONDARY_MIN);
        return new CardResult(card.key, p, s, alpha, legible, g, res, Float.isFinite(main) && main < SEVERE, true);
    }

    /**
     * The exceptional correction of {@code card} under the decided {@code ink}: 1 unless the card is
     * measured, known, its main text below {@link #CORRECTION_ELIGIBLE}, the direction is allowed
     * (lift for dark ink; darken for light ink only with {@code allowDarken}), and the budget brings the
     * main text to {@link #CORRECTION_ACCEPT}; then the smallest such gain (never the bound "because it
     * reduces the residual").
     */
    public static float correction(Card card, Ink ink, float alpha, boolean allowDarken) {
        if (!card.measured || !card.known) return 1f;
        if (ink.light && !allowDarken) return 1f;
        CardResult none = at(card, ink, alpha, 1f);
        float main = none.main();
        if (!Float.isFinite(main) || main >= CORRECTION_ELIGIBLE) return 1f;
        float bound = ink.light ? DARKEN_MIN : LIFT_MAX;
        if (!(at(card, ink, alpha, bound).main() >= CORRECTION_ACCEPT)) return 1f;
        double lo = 0, hi = Math.log(bound);
        for (int i = 0; i < 16; i++) {
            double mid = (lo + hi) * .5;
            if (at(card, ink, alpha, (float) Math.exp(mid)).main() >= CORRECTION_ACCEPT) hi = mid; else lo = mid;
        }
        return Math.abs(hi) < IDENTITY_DEADBAND ? 1f : (float) Math.exp(hi);
    }

    /**
     * Why {@code card} takes (or not) an exceptional correction under {@code ink} (SHADE_INK_* logs):
     * noSample (no capture under its text), notMeasured (resting projection), noText, legible (main
     * at or above {@link #CORRECTION_ELIGIBLE}), noDarken (light ink, darkening disabled),
     * unreachable (the budget does not bring it to {@link #CORRECTION_ACCEPT}: a multiplicative lift
     * cannot make a black-on-near-black card readable), imperceptible (inside the deadband) or gain.
     */
    public static String correctionReason(Card card, Ink ink, float alpha, boolean allowDarken) {
        if (!card.known) return "noSample";
        if (!card.measured) return "notMeasured";
        float main = at(card, ink, alpha, 1f).main();
        if (!Float.isFinite(main)) return "noText";
        if (main >= CORRECTION_ELIGIBLE) return "legible";
        if (ink.light && !allowDarken) return "noDarken";
        float bound = ink.light ? DARKEN_MIN : LIFT_MAX;
        if (!(at(card, ink, alpha, bound).main() >= CORRECTION_ACCEPT)) return "unreachable";
        return correction(card, ink, alpha, allowDarken) == 1f ? "imperceptible" : "gain";
    }

    /** Evaluates one polarity for every card at identity (no correction). */
    public static Candidate evaluate(List<Card> cards, Ink ink) {
        return evaluate(cards, ink, Float.NaN);
    }

    /**
     * {@code fixedAlpha}: the secondary opacity actually drawn (a committed plan); NaN derives it
     * from the evidence (an opening's decision).
     */
    static Candidate evaluate(List<Card> cards, Ink ink, float fixedAlpha) {
        // One secondary opacity for the whole panel (one hierarchy): the highest any known card needs.
        float alpha = ink.secondaryAlpha;
        if (Float.isFinite(fixedAlpha)) alpha = clamp(fixedAlpha);
        else for (Card c : cards) if (c.known && !c.secondary.empty()) alpha = Math.max(alpha, secondaryAlpha(c.secondary, ink));
        List<CardResult> out = new ArrayList<>(cards.size());
        float weight = 0f, severeWeight = 0f, residual = 0f, worst = Float.POSITIVE_INFINITY, deficit = 0f;
        int severe = 0, known = 0;
        boolean all = true;
        float[] mains = new float[cards.size()], mainW = new float[cards.size()];
        int m = 0;
        for (Card c : cards) {
            CardResult r = at(c, ink, alpha, 1f);
            out.add(r);
            if (!r.known) continue;
            known++;
            weight += c.relevance;
            all &= r.legible;
            residual += r.residual * c.relevance;
            if (r.severe) { severe++; severeWeight += c.relevance; }
            float main = r.main();
            if (Float.isFinite(main) && main < SEVERE) deficit += c.relevance * (float) Math.log(SEVERE / Math.max(1f, main));
            if (Float.isFinite(main)) { worst = Math.min(worst, main); mains[m] = main; mainW[m++] = c.relevance; }
        }
        float share = weight > 0f ? severeWeight / weight : 0f;
        float typical = weightedMedian(mains, mainW, m);
        float coverage = cards.isEmpty() ? 0f : known / (float) cards.size();
        return new Candidate(ink.light, all && known > 0, alpha, java.util.Collections.unmodifiableList(out),
                weight > 0f ? residual / weight : 0f, severe, share, typical, worst, coverage,
                weight > 0f ? deficit / weight : Float.NaN);
    }

    private static float weightedMedian(float[] v, float[] w, int n) {
        if (n == 0) return Float.NaN;
        float[] c = Arrays.copyOf(v, n), ww = Arrays.copyOf(w, n);
        for (int i = 1; i < n; i++) {
            float kc = c[i], kw = ww[i];
            int j = i - 1;
            while (j >= 0 && c[j] > kc) { c[j + 1] = c[j]; ww[j + 1] = ww[j]; j--; }
            c[j + 1] = kc; ww[j + 1] = kw;
        }
        float total = 0f;
        for (int i = 0; i < n; i++) total += ww[i];
        float seen = 0f;
        for (int i = 0; i < n; i++) { seen += ww[i]; if (seen >= total * .5f) return c[i]; }
        return c[n - 1];
    }

    /** Whether {@code alt} justifies leaving {@code kept} (see {@link #DEPART_SEVERE_SHARE}). */
    public static boolean departs(Candidate kept, Candidate alt) {
        if (!(kept.severeShare >= DEPART_SEVERE_SHARE)) return false;
        if (!(alt.severeShare * DEPART_RELIEF < kept.severeShare)) return false;
        if (!Float.isFinite(alt.typical)) return false;
        float k = Float.isFinite(kept.typical) ? kept.typical : 1f;
        return alt.typical >= k * DEPART_TYPICAL;
    }

    /**
     * A tie of severe shares (at least {@link #DEPART_SEVERE_SHARE}, equal within {@link #TIE_SHARE})
     * is broken by how deep the failures are: {@code alt} when its {@link Candidate#deficit} is less
     * than {@code 1/DEPART_RELIEF} of the kept one's.
     */
    public static boolean departsOnTie(Candidate kept, Candidate alt) {
        if (!(kept.severeShare >= DEPART_SEVERE_SHARE)) return false;
        if (!(Math.abs(alt.severeShare - kept.severeShare) <= TIE_SHARE)) return false;
        if (!Float.isFinite(kept.deficit) || !Float.isFinite(alt.deficit)) return false;
        return alt.deficit * DEPART_RELIEF < kept.deficit;
    }

    /**
     * The polarity decision of an opening (identity material, no correction): the {@code kept} ink
     * (native at an opening, the applied one in a session revision) unless it {@link #departs}.
     */
    public static Decision decide(List<Card> cards, Ink light, Ink dark, boolean keptLight) {
        return decide(cards, light, dark, keptLight, ROBUST_LSTAR);
    }

    /**
     * {@link #decide(List, Ink, Ink, boolean)} with the robustness margin {@code robustLstar}:
     * {@link #ROBUST_LSTAR} for a fresh decision, {@link #ROBUST_LSTAR_HELD} to leave an ink held
     * across openings (ShadeInkMemory) or to endorse leaving the applied one.
     */
    public static Decision decide(List<Card> cards, Ink light, Ink dark, boolean keptLight, float robustLstar) {
        if (cards == null) cards = List.of();
        Candidate l = evaluate(cards, light), d = evaluate(cards, dark);
        Candidate kept = keptLight ? l : d, alt = keptLight ? d : l;
        boolean pick;
        String reason;
        if (cards.isEmpty()) { pick = keptLight; reason = "noEvidence"; }
        else if (kept.coverage < MIN_COVERAGE) { pick = keptLight; reason = "insufficient"; }
        else {
            reason = departure(kept, alt);
            pick = reason.startsWith("depart:") != keptLight;
            if (pick != keptLight) {
                String fragile = fragility(cards, light, dark, keptLight, robustLstar);
                if (fragile != null) { pick = keptLight; reason = "kept:notRobust(" + fragile + ")"; }
            }
        }
        Candidate c = pick ? l : d;
        return new Decision(pick, c.secondaryAlpha, c.cards, reason, l, d);
    }

    /** The departure rules on two candidates of enough coverage: a {@code depart:} or {@code kept:} reason. */
    static String departure(Candidate kept, Candidate alt) {
        if (kept.legible) return "kept:legible";
        if (kept.severe == 0) return "kept:tolerable";
        if (departs(kept, alt)) return "depart:keptSevere";
        if (departsOnTie(kept, alt)) return "depart:tieDeficit";
        return "kept:alternativeNotBetter";
    }

    /**
     * PR240, stability between openings: lightness every card's backdrop may move between two openings
     * over an equivalent scene (another frame of a video, another capture instant) without the
     * decision moving. A departure from the kept ink must hold with every card's backdrop
     * {@code ROBUST_LSTAR} lighter and darker, and, with at least {@code ROBUST_MIN_UNITS} known cards,
     * without any single one of them (a notification more or less, a row the walk did or did not
     * reach; there the strict halving of the severe share may be met with equality). A departure that only exists on one side of a threshold (white at 2.9:1 or 3.1:1 on
     * a mid backdrop) is not taken: the kept ink stays, so equivalent openings decide alike.
     */
    public static final float ROBUST_LSTAR = 4f;
    /**
     * Hysteresis between openings: leaving an ink held from an equivalent previous opening, or
     * endorsing a change of the applied ink from resting evidence, needs twice the margin. Between
     * {@code ROBUST_LSTAR} and this, a held ink is kept; a fresh opening without memory decides with
     * the smaller margin.
     */
    public static final float ROBUST_LSTAR_HELD = 8f;
    public static final int ROBUST_MIN_UNITS = 5;
    /** At most this many leave-one-out variants are checked (larger stacks: the first ones). */
    static final int ROBUST_MAX_LEAVE = 24;

    /** The variant a departure does not survive (null: it survives all of them). */
    static String fragility(List<Card> cards, Ink light, Ink dark, boolean keptLight, float margin) {
        if (!survives(perturbed(cards, margin), light, dark, keptLight)) return "lighter";
        if (!survives(perturbed(cards, -margin), light, dark, keptLight)) return "darker";
        int known = 0;
        for (Card c : cards) if (c.known) known++;
        if (known < ROBUST_MIN_UNITS) return null;
        int checked = 0;
        for (int i = 0; i < cards.size() && checked < ROBUST_MAX_LEAVE; i++) {
            if (!cards.get(i).known) continue;
            checked++;
            List<Card> less = new ArrayList<>(cards);
            less.remove(i);
            if (!survivesWithout(less, light, dark, keptLight)) return "without:" + Long.toHexString(cards.get(i).key);
        }
        return null;
    }

    private static boolean survives(List<Card> cards, Ink light, Ink dark, boolean keptLight) {
        Candidate l = evaluate(cards, light), d = evaluate(cards, dark);
        Candidate kept = keptLight ? l : d, alt = keptLight ? d : l;
        return !cards.isEmpty() && kept.coverage >= MIN_COVERAGE && departure(kept, alt).startsWith("depart:");
    }

    /**
     * A departure without one card: the kept ink still severely deficient on a majority, the
     * alternative relieving at least half of it (equality allowed: the strict halving is the rule's
     * own step, not robustness) and its typical gain intact; or the tie rule.
     */
    private static boolean survivesWithout(List<Card> cards, Ink light, Ink dark, boolean keptLight) {
        Candidate l = evaluate(cards, light), d = evaluate(cards, dark);
        Candidate kept = keptLight ? l : d, alt = keptLight ? d : l;
        if (cards.isEmpty() || kept.coverage < MIN_COVERAGE || kept.legible || kept.severe == 0) return false;
        if (departsOnTie(kept, alt)) return true;
        if (!(kept.severeShare >= DEPART_SEVERE_SHARE) || !(alt.severeShare * DEPART_RELIEF <= kept.severeShare + 1e-6f)) return false;
        if (!Float.isFinite(alt.typical)) return false;
        float k = Float.isFinite(kept.typical) ? kept.typical : 1f;
        return alt.typical >= k * DEPART_TYPICAL;
    }

    /** Every card's backdrop moved by {@code dLstar} CIE L* (composition and geometry unchanged). */
    public static List<Card> perturbed(List<Card> cards, float dLstar) {
        List<Card> out = new ArrayList<>(cards.size());
        for (Card c : cards) out.add(new Card(c.key, shifted(c.primary, dLstar), shifted(c.secondary, dLstar),
                c.relevance, c.measured, c.known));
        return out;
    }

    static Region shifted(Region r, float dLstar) {
        float[] c = new float[r.code.length];
        for (int i = 0; i < c.length; i++) {
            float y = RegionalTone.srgbToLinear(r.code[i]);
            c[i] = RegionalTone.linearToSrgb(fromLstar(ShadeBackdropBaseline.lstar(y) + dLstar));
        }
        return new Region(c, r.weight);
    }

    static float fromLstar(float l) {
        double v = Math.max(0, Math.min(100, l));
        double f = (v + 16) / 116;
        double y = f > 6.0 / 29 ? f * f * f : (v / (24389.0 / 27));
        return (float) Math.max(0, Math.min(1, y));
    }

    /** The applied polarity {@code ink} at identity, as a decision (for its corrections). */
    public static Decision applied(List<Card> cards, Ink ink) {
        return applied(cards, ink, Float.NaN);
    }

    /**
     * The applied polarity at the plan's committed secondary opacity {@code alpha} (the one drawn),
     * so a correction is accepted only if the rendered foreground reaches the threshold.
     */
    public static Decision applied(List<Card> cards, Ink ink, float alpha) {
        Candidate c = evaluate(cards == null ? List.of() : cards, ink, alpha);
        return new Decision(ink.light, c.secondaryAlpha, c.cards, "applied", c, c);
    }

    /**
     * The exceptional corrections of an already decided polarity: one gain per card (1 for most),
     * computed only for that polarity. Returns a decision with the corrected results; the polarity,
     * the reason and the candidates are unchanged.
     */
    public static Decision withCorrections(Decision d, List<Card> cards, Ink ink, boolean allowDarken) {
        if (d == null || cards == null || ink.light != d.lightInk()) return d;
        List<CardResult> out = new ArrayList<>(d.cards().size());
        for (int i = 0; i < cards.size() && i < d.cards().size(); i++) {
            Card c = cards.get(i);
            CardResult r = d.cards().get(i);
            float g = correction(c, ink, d.secondaryAlpha(), allowDarken);
            out.add(g == 1f ? r : at(c, ink, d.secondaryAlpha(), g));
        }
        return new Decision(d.lightInk(), d.secondaryAlpha(), java.util.Collections.unmodifiableList(out), d.reason(),
                d.light(), d.dark());
    }

    static float clamp(float v) { return Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0f; }
    private static float finiteOr(float v, float f) { return Float.isFinite(v) ? v : f; }
    private static float alphaOr(float a, float fallback) { return Float.isFinite(a) && a > 0f ? Math.min(1f, a) : fallback; }
}
