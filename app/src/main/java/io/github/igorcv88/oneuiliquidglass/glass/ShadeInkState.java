package io.github.igorcv88.oneuiliquidglass.glass;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shade contrast after #239: the plan of ONE Shade opening (one generation) and its application.
 * Pure; every time is passed in (capture timestamps for decisions, frame uptime for easing).
 *
 * <p>Three separate things:</p>
 * <ol>
 *   <li><b>Evidence</b> (the caller's): cards, inks, a backdrop lattice ({@link ShadeBackdropBaseline}),
 *       reliability. Samples observe; they never publish a decision by default.</li>
 *   <li><b>The plan</b>, fixed by {@link #acquire} before the first draw: polarity, secondary opacity
 *       and the backdrop baseline. It changes only through
 *       <ul>
 *         <li>an <b>exceptional revision</b>: the raw backdrop changed extremely against the baseline
 *             ({@link ShadeBackdropBaseline.Delta#extreme}) and the fresh decision on it (native, or the
 *             other ink {@link ShadeInkPolicy#admission admitted}) differs from the applied ink, on
 *             {@link #REVISION_CONFIRM} distinct, fresh, reliable captures spanning
 *             {@link #REVISION_SPAN_MS}, all wanting the same ink; any other sample cancels it. A
 *             changed score, population, geometry, alpha or sample rank without a backdrop delta can
 *             never revise. The baseline then becomes the revising capture;</li>
 *         <li>one <b>late acquisition</b>, only when the opening had no usable evidence
 *             ({@code noEvidence}/{@code insufficient}) and the first reliable sample admits the other
 *             ink.</li>
 *       </ul></li>
 *   <li><b>Application</b>: per-card exceptional gains. A card's correction is decided ONCE per plan:
 *       identity at its first reliable measured evaluation unless the policy asks for one, and then
 *       only if the next distinct capture asks for the same within {@link #AGREE} (else identity). It
 *       is never retargeted afterwards (no monitoring loop), never started while a revision is pending,
 *       released when the card is forgotten, and cleared with the plan.</li>
 * </ol>
 */
public final class ShadeInkState {
    /** Exceptional revision: distinct confirming captures and the capture-time span they must cover. */
    public static final int REVISION_CONFIRM = 3;
    public static final long REVISION_SPAN_MS = 500;
    /** Easing time constant of an entering/leaving correction (log space, elapsed time). */
    public static final long TAU_MS = 160;
    /** Two demands of one card agree when their gains differ by at most this in |ln g|. */
    public static final float AGREE = .10f;
    /** A toe moves one slot (0.02 of floor) per this many ms: about 200 ms from identity to the strongest. */
    public static final long TOE_STEP_MS = 40;
    /** |ln g| below which the applied gain snaps onto its target. */
    static final float SNAP = .004f;

    /**
     * PR240 R3: whether the compositor decodes the shadow toe (sf.clear tm:3). Only then may a dark-ink
     * card the gain budget cannot make readable take a toe (-F); otherwise it stays "unreachable".
     */
    private boolean toeAvailable;

    public void setToeAvailable(boolean available) { toeAvailable = available; }

    public boolean toeAvailable() { return toeAvailable; }

    /**
     * Two demands agree: both lifts within {@link #AGREE} in |ln g|, or both toes at most one slot
     * apart. A lift and a toe never agree (the card sits at the budget's edge: identity).
     */
    static boolean agree(float a, float b) {
        if (a == 1f || b == 1f) return false;
        boolean ta = RegionalTone.isToe(a), tb = RegionalTone.isToe(b);
        if (ta != tb) return false;
        if (ta) return Math.abs(RegionalTone.toeSlot(-a) - RegionalTone.toeSlot(-b)) <= 1;
        return (a - 1f) * (b - 1f) > 0f && Math.abs(Math.log(a / b)) <= AGREE;
    }

    /** The more conservative of two agreeing demands: the smaller lift, or the smaller toe floor. */
    static float conservative(float a, float b) {
        if (RegionalTone.isToe(a)) return Math.max(a, b); // -F: the larger value is the smaller floor
        return Math.abs(Math.log(a)) < Math.abs(Math.log(b)) ? a : b;
    }

    private static final class Corr {
        boolean committed;
        float wanted = 1f;
        float target = 1f;
        float applied = 1f;
        long appliedAt = -1;
        /** Why a card committed at identity (its policy reason, or disagree). */
        String why;
    }

    private void mark(List<ShadeInkPolicy.Card> evidence, String why) {
        reasons.clear();
        if (evidence != null) for (ShadeInkPolicy.Card c : evidence) reasons.put(c.key(), why);
    }

    private int generation = -1;
    private Boolean ink;
    private float secondaryAlpha = Float.NaN;
    private ShadeBackdropBaseline baseline;
    private String planReason = "none";
    private boolean lateAvailable;
    private int revisions;
    private long pendingSince = -1;
    private int pendingCount;
    private boolean pendingLight;
    private long lastCaptured = -1;
    private ShadeInkPolicy.Decision last;
    private ShadeBackdropBaseline.Delta lastDelta;
    private String note = "none";
    private final Map<Long, Corr> cards = new HashMap<>();
    /**
     * PR240 R3, positive endorsement from the opening's own measured evidence (the stack still, its
     * real text places): the other ink only when robustly admitted, the native ink only when the
     * other is not even holdable; the last such capture wins. Null: nothing endorsed.
     */
    private Boolean endorsed;
    private boolean nativeLight = true;
    private String fresh = "none", holdNote = "none";
    private long endorsedAt = -1;
    /** Why each card of the last offer has (or has not) a correction; see {@link #reason}. */
    private final Map<Long, String> reasons = new HashMap<>();

    public int generation() { return generation; }
    public Boolean lightInk() { return ink; }
    public float secondaryAlpha() { return secondaryAlpha; }
    public ShadeInkPolicy.Decision last() { return last; }
    public ShadeBackdropBaseline baseline() { return baseline; }
    public ShadeBackdropBaseline.Delta lastDelta() { return lastDelta; }
    public String planReason() { return planReason; }
    public int revisions() { return revisions; }
    public String note() { return note; }
    public boolean switchPending() { return pendingSince >= 0; }
    /** Whether the plan of {@code gen} exists (an opening acquires once; callers never re-acquire it). */
    public boolean planned(int gen) { return generation == gen && ink != null; }

    public void reset() {
        generation = -1; ink = null; secondaryAlpha = Float.NaN; baseline = null; planReason = "none";
        lateAvailable = false; revisions = 0; lastCaptured = -1; last = null; lastDelta = null;
        clearPending(); note = "reset"; cards.clear(); reasons.clear(); endorsed = null; endorsedAt = -1;
        fresh = "none"; holdNote = "none";
    }

    /** The endorsed ink (null: no measured, reliable capture this opening). */
    public Boolean endorsed() { return endorsed; }
    /** Capture time of the endorsing capture (-1: none). */
    public long endorsedAt() { return endorsedAt; }

    /**
     * Why {@code key} has its current correction (SHADE_INK_* logs): the policy's reason
     * ({@link ShadeInkPolicy#correctionReason}), or transport (no correction may be carried),
     * revisionPending, unreliable, waitingSecond (one capture so far), disagree (the second capture
     * did not confirm), committed (decided once for this plan); "-" when the last offer did not see it.
     */
    public String reason(long key) {
        String r = reasons.get(key);
        return r == null ? "-" : r;
    }

    private void clearPending() { pendingSince = -1; pendingCount = 0; }

    /** The opening's plan without a scene or memory (the other ink is never admitted without a scene). */
    public ShadeInkPolicy.Decision acquire(int gen, List<ShadeInkPolicy.Card> evidence, ShadeInkPolicy.Ink light,
                                           ShadeInkPolicy.Ink dark, boolean nativeLight, long captured,
                                           ShadeBackdropBaseline baseline) {
        return acquire(gen, evidence, light, dark, nativeLight, null, null, captured, baseline);
    }

    /**
     * PR240 R3: the opening's plan. The fresh decision is always made on this opening's evidence and
     * {@code scene} from the native ink ({@link ShadeInkPolicy#decide}); {@code held} (ShadeInkMemory
     * over an equivalent scene, null: none) can only KEEP the other ink when the fresh decision is
     * native and the other ink is still {@link ShadeInkPolicy#holdable}; it never promotes it and a
     * held native ink has no effect.
     */
    public ShadeInkPolicy.Decision acquire(int gen, List<ShadeInkPolicy.Card> evidence, ShadeInkPolicy.Ink light,
                                           ShadeInkPolicy.Ink dark, boolean nativeLight, ShadeInkPolicy.Scene scene,
                                           Boolean held, long captured, ShadeBackdropBaseline baseline) {
        reset();
        generation = gen;
        this.nativeLight = nativeLight;
        ShadeInkPolicy.Decision d = ShadeInkPolicy.decide(evidence, light, dark, nativeLight, scene);
        fresh = d.reason();
        holdNote = "none";
        if (held != null && held != nativeLight && d.lightInk() == nativeLight) {
            ShadeInkPolicy.Admission h = ShadeInkPolicy.holdable(evidence, nativeLight ? light : dark,
                    nativeLight ? dark : light, scene);
            holdNote = (h.admitted() ? "held " : "released ") + h.describe();
            if (h.admitted()) {
                ShadeInkPolicy.Candidate c = ShadeInkPolicy.evaluate(evidence == null ? List.of() : evidence, held ? light : dark);
                d = new ShadeInkPolicy.Decision(held, c.secondaryAlpha(), c.cards(), "hold", d.light(), d.dark(), d.admission());
            }
        } else if (held != null) holdNote = held == nativeLight ? "native" : "freshAgrees";
        ink = d.lightInk();
        secondaryAlpha = d.secondaryAlpha();
        this.baseline = baseline;
        planReason = d.reason();
        lateAvailable = "noEvidence".equals(fresh) || "insufficient".equals(fresh);
        lastCaptured = captured;
        last = d;
        note = "acquire:" + d.reason();
        return d;
    }

    /** The opening's fresh decision reason (before any hold): admit, native:&lt;why&gt;, noEvidence... */
    public String freshReason() { return fresh; }
    /** What the memory did at the acquisition: none, native, freshAgrees, held .../released .... */
    public String holdNote() { return holdNote; }

    /** {@link #offer(int, List, ShadeInkPolicy.Ink, ShadeInkPolicy.Ink, long, ShadeBackdropBaseline, ShadeInkPolicy.Scene, boolean, boolean, boolean)} without a scene. */
    public boolean offer(int gen, List<ShadeInkPolicy.Card> evidence, ShadeInkPolicy.Ink light, ShadeInkPolicy.Ink dark,
                         long captured, ShadeBackdropBaseline sample, boolean reliable, boolean allowCorrection,
                         boolean allowDarken) {
        return offer(gen, evidence, light, dark, captured, sample, null, reliable, allowCorrection, allowDarken);
    }

    /**
     * A later capture of the same opening. {@code sample}: the same lattice as the baseline on this
     * capture. {@code reliable}: fresh, non-secure, spatial evidence. {@code allowCorrection}: the
     * policy flag and a transport that can carry a gain. Returns true only when the polarity changed
     * (the caller re-applies the foreground; the material stays identity).
     */
    public boolean offer(int gen, List<ShadeInkPolicy.Card> evidence, ShadeInkPolicy.Ink light, ShadeInkPolicy.Ink dark,
                         long captured, ShadeBackdropBaseline sample, ShadeInkPolicy.Scene scene, boolean reliable,
                         boolean allowCorrection, boolean allowDarken) {
        if (gen != generation || ink == null) { note = "hold:notStarted"; return false; }
        if (captured <= lastCaptured) { note = captured == lastCaptured ? "hold:duplicate" : "hold:stale"; return false; }
        lastCaptured = captured;
        if (!reliable || evidence == null || evidence.isEmpty()) {
            clearPending();
            note = "hold:unreliable";
            mark(evidence, "unreliable");
            return false;
        }
        ShadeBackdropBaseline.Delta delta = baseline == null ? null : baseline.delta(sample);
        lastDelta = delta;
        ShadeInkPolicy.Decision d = ShadeInkPolicy.decide(evidence, light, dark, nativeLight, scene);
        last = d;
        // Late acquisition stays available until the evidence clears the coverage floor: a capture
        // still short of it must not spend the one late decision of the opening.
        if (lateAvailable && !"noEvidence".equals(d.reason()) && !"insufficient".equals(d.reason())) {
            lateAvailable = false;
            if (d.lightInk() != ink) {
                ink = d.lightInk(); secondaryAlpha = d.secondaryAlpha(); baseline = sample; planReason = "late:" + d.reason();
                revisions++; cards.clear(); clearPending();
                note = "late:" + d.reason();
                return true;
            }
        }
        boolean wantsOther = d.lightInk() != ink;
        boolean measured = false;
        for (ShadeInkPolicy.Card c : evidence) if (c.measured() && c.known()) { measured = true; break; }
        if (measured && pendingSince < 0 && !"insufficient".equals(d.reason()) && !"noEvidence".equals(d.reason())) {
            // Positive endorsement only: the other ink when it is robustly admitted on this measured
            // capture; the native ink when the other is not even holdable. In between (not admitted,
            // still holdable) nothing is endorsed and a remembered ink only ages: keeping the applied
            // ink, or failing to prove a change, is not evidence that it is right.
            if (d.lightInk() != nativeLight) { endorsed = d.lightInk(); endorsedAt = captured; }
            else if (!ShadeInkPolicy.holdable(evidence, nativeLight ? light : dark, nativeLight ? dark : light, scene).admitted()) {
                endorsed = nativeLight; endorsedAt = captured;
            }
        }
        if (wantsOther && delta != null && delta.extreme()) {
            if (pendingSince < 0 || pendingLight != d.lightInk()) {
                pendingSince = captured; pendingCount = 1; pendingLight = d.lightInk();
                note = "revision:pending";
            } else if (++pendingCount >= REVISION_CONFIRM && captured - pendingSince >= REVISION_SPAN_MS) {
                ink = d.lightInk(); secondaryAlpha = d.secondaryAlpha(); baseline = sample;
                planReason = "revision:" + d.reason();
                revisions++; cards.clear(); clearPending();
                note = planReason;
                return true;
            } else note = "revision:confirming";
            mark(evidence, "revisionPending");
            return false; // no correction is planned while a revision is pending
        }
        note = pendingSince >= 0 ? "revision:cancelled"
                : wantsOther ? "steady:noBackdropChange" : delta != null && delta.extreme() ? "steady:extremeKept" : "steady";
        clearPending();
        if (allowCorrection) planCorrections(evidence, ink ? light : dark, allowDarken);
        else mark(evidence, "transport");
        return false;
    }

    /** One decision per card per plan; see the class comment. */
    private void planCorrections(List<ShadeInkPolicy.Card> evidence, ShadeInkPolicy.Ink applied, boolean allowDarken) {
        ShadeInkPolicy.Decision a = ShadeInkPolicy.applied(evidence, applied, secondaryAlpha);
        a = ShadeInkPolicy.withCorrections(a, evidence, applied, allowDarken, toeAvailable);
        reasons.clear();
        for (int i = 0; i < evidence.size() && i < a.cards().size(); i++) {
            ShadeInkPolicy.Card card = evidence.get(i);
            String why = ShadeInkPolicy.correctionReason(card, applied, secondaryAlpha, allowDarken, toeAvailable);
            if (!card.measured() || !card.known()) { reasons.put(card.key(), why); continue; }
            ShadeInkPolicy.CardResult r = a.cards().get(i);
            Corr c = cards.get(card.key());
            if (c != null && c.committed) {
                reasons.put(card.key(), c.target != 1f ? (RegionalTone.isToe(c.target) ? "committed:toe" : "committed:gain")
                        : "committed:" + (c.why == null ? why : c.why));
                continue;
            }
            float g = r.gain();
            if (c == null) {
                c = new Corr();
                cards.put(card.key(), c);
                if (g == 1f) { c.committed = true; c.why = why; reasons.put(card.key(), why); }
                else { c.wanted = g; reasons.put(card.key(), "waitingSecond"); }
                continue;
            }
            // Second distinct capture: commit the agreeing, more conservative gain, or identity.
            c.committed = true;
            if (agree(g, c.wanted)) {
                float t = conservative(g, c.wanted);
                retarget(c, t);
                reasons.put(card.key(), RegionalTone.isToe(t) ? "toe" : "gain");
            }
            else { c.why = "disagree"; reasons.put(card.key(), "disagree"); }
        }
    }

    private static void retarget(Corr c, float target) {
        if (c.target == target) return;
        c.target = target;
        c.appliedAt = -1;
    }

    /** The committed target of {@code key} (1: identity or undecided). */
    public float target(long key) {
        Corr c = cards.get(key);
        return c == null ? 1f : c.target;
    }

    /** Whether {@code key}'s correction is decided for this plan. */
    public boolean decided(long key) {
        Corr c = cards.get(key);
        return c != null && c.committed;
    }

    /** Number of cards with a committed correction other than identity (exceptions of the plan). */
    public int exceptions() {
        int n = 0;
        for (Corr c : cards.values()) if (c.committed && c.target != 1f) n++;
        return n;
    }

    /**
     * The gain to draw {@code key} with at frame time {@code uptime}: eased towards the target by
     * elapsed time. Exactly 1 for an unknown or identity card.
     */
    public float gain(long key, long uptime) {
        Corr c = cards.get(key);
        if (c == null) return 1f;
        if (c.applied == c.target) return c.applied;
        if (c.appliedAt < 0 || uptime <= c.appliedAt) { if (c.appliedAt < 0) c.appliedAt = uptime; return c.applied; }
        long dt = uptime - c.appliedAt;
        c.appliedAt = uptime;
        // A toe is a discrete curve slot, not a gain: it ramps one slot per TOE_STEP_MS through the
        // weaker floors (identity -> F 0.045 -> ... -> target, and back), never one jump of the floor.
        if (RegionalTone.isToe(c.target) || RegionalTone.isToe(c.applied)) {
            if (!RegionalTone.isToe(c.applied) && c.applied != 1f) { c.applied = 1f; return c.applied; }
            if (dt < TOE_STEP_MS) { c.appliedAt = uptime - dt; return c.applied; }
            int cur = RegionalTone.isToe(c.applied) ? RegionalTone.toeSlot(-c.applied) : RegionalTone.TOE_SLOTS;
            int to = RegionalTone.isToe(c.target) ? RegionalTone.toeSlot(-c.target) : RegionalTone.TOE_SLOTS;
            cur += Integer.compare(to, cur);
            c.applied = cur == to ? c.target : cur >= RegionalTone.TOE_SLOTS ? 1f : -RegionalTone.toeFloor(cur);
            return c.applied;
        }
        double from = Math.log(c.applied), to = Math.log(c.target);
        double k = Math.exp(-dt / (double) TAU_MS);
        double next = to + (from - to) * k;
        c.applied = Math.abs(next - to) < SNAP ? c.target : (float) Math.exp(next);
        return c.applied;
    }

    /** Whether {@code key}'s applied gain is still moving (the caller schedules another frame). */
    public boolean easing(long key) {
        Corr c = cards.get(key);
        return c != null && c.applied != c.target;
    }

    /** A row detached, recycled, changed owner or left the shade: nothing of it survives. */
    public void forget(long key) { cards.remove(key); }
}
