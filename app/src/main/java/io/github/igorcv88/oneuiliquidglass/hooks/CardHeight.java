package io.github.igorcv88.oneuiliquidglass.hooks;

/**
 * Policy for the minimum height of a notification card (debug.oulg.cardminheight, in dp). Samsung's
 * corner radius is constant (about half of the 216 px single-row card), so a short card is a capsule
 * while one with an action row keeps straight sides. Raising the short ones gives every card the
 * second shape without touching the radius. No Android dependency; {@link CardHeightHooks} applies it.
 */
public final class CardHeight {
    private CardHeight() {}
    public static final float MAX_DP = 120f;
    /** Text lines a collapsed card may show; with the title they fit the default minimum height. */
    public static final int LINES = 3;
    /** Height an expanded card keeps above the collapsed one, at most (see {@link #expanded}). */
    public static final float STEP_DP = 2.5f;

    public static int px(float dp, float density) {
        if (!(dp > 0f) || !(density > 0f)) return 0;
        return Math.round(Math.min(dp, MAX_DP) * density);
    }

    /** Never shorter than the content: the card is only ever raised. */
    public static int raised(int natural, int min) { return Math.max(natural, min); }

    /**
     * The expanded height. SystemUI compares it with the collapsed one: at equal heights it drops the
     * expand button and always shows the expanded layout. A pair that differed natively must
     * therefore keep differing after the collapsed one is raised; a pair that was equal stays equal.
     */
    public static int expanded(int natural, int collapsedNatural, int collapsedRaised, int min, int step) {
        int out = raised(natural, min);
        if (natural <= collapsedNatural) return out;
        return Math.max(out, collapsedRaised + Math.min(natural - collapsedNatural, Math.max(1, step)));
    }

    /**
     * One content root's vertical padding: the native pair and the pair this module wrote. If someone
     * else has written the padding since, theirs is kept and becomes native.
     */
    public static final class Ledger {
        private int top, bottom, wroteTop, wroteBottom;
        private boolean active;

        /** Native padding {top, bottom} to write back, or null when ours is not on the view. */
        public int[] strip(int currentTop, int currentBottom) {
            boolean ours = active && currentTop == wroteTop && currentBottom == wroteBottom;
            active = false;
            return ours ? new int[]{top, bottom} : null;
        }
        /** Padding {top, bottom} that adds extra px around the content, centred. */
        public int[] add(int currentTop, int currentBottom, int extra) {
            top = currentTop; bottom = currentBottom;
            wroteTop = top + extra / 2; wroteBottom = bottom + extra - extra / 2;
            active = true;
            return new int[]{wroteTop, wroteBottom};
        }
    }
}
