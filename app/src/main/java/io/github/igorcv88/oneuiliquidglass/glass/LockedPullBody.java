package io.github.igorcv88.oneuiliquidglass.glass;

/**
 * The body brightness of a card while the shade is pulled over the lock screen.
 *
 * <p>The compositor's lock-screen material lights the card's body (sfhook/refract.h: the flattening
 * toward kglevel, or Clear Glass' veil and kclift). The shade's surface has none of it, and the card
 * changes surface in one frame at the pull's start: captures of 28/12 read the body 12 levels above the
 * wallpaper before it and 1 below after it, with the panel behind unchanged. The card keeps that light
 * and gives it up with the panel's blur, so the open shade's look is untouched.
 */
public final class LockedPullBody {
    private static final LockedPullBody NONE = new LockedPullBody(false, 0f, 0f, 0f, 0f, 0f);

    private final boolean on;
    private final float pull, level, knee, dim, lift;

    private LockedPullBody(boolean on, float pull, float level, float knee, float dim, float lift) {
        this.on = on; this.pull = pull; this.level = level; this.knee = knee; this.dim = dim; this.lift = lift;
    }

    /** No compositor lens compiled: the lock screen's cards carry no light to keep. */
    static LockedPullBody none() { return NONE; }

    /** The established material (oulg_material): a capped share of the distance to the level. */
    static LockedPullBody base(float flat, float cap, float level, float tone, float dim) {
        return new LockedPullBody(true, flat * Math.min(1f, cap), level, tone, dim, 0f);
    }

    /** Clear Glass (oulg_material_clear): the veil toward the level, then the lift. */
    static LockedPullBody clear(float veil, float level, float knee, float dim, float lift) {
        return new LockedPullBody(true, veil, level, knee, dim, lift);
    }

    /**
     * How much of the lock screen's body is left under a panel blurred by panelPx on its way to fullPx:
     * 1 where the card changes surface (startPx), 0 with the panel open.
     */
    static float weight(int panelPx, int startPx, int fullPx) {
        float end = LockedPullBlur.FULL_SHARE * fullPx;
        if (fullPx <= 0 || panelPx >= end || end <= startPx) return 0f;
        return Math.min(1f, (end - panelPx) / (end - startPx));
    }

    /** Moves the shade's own body light toward the lock screen's over the same body, by weight. */
    void blend(float[] body, float weight, float[] light) {
        if (!on || !(weight > 0f)) return;
        for (int i = 0; i < 3; i++) if (!Float.isFinite(body[i])) return;
        float y = BodyLift.luma(body[0], body[1], body[2]);
        float s = Math.min(1f, Math.max(0f, (y - 0.65f) / 0.35f));
        float gain = 1f - knee * s * s * (3f - 2f * s);
        float seen = y * gain, add = pull * (level - seen);
        // Lifting adds light, darkening is a gain, as in the shader.
        float scale = add < 0f ? (seen + add) / Math.max(seen, 1e-3f) : 1f;
        for (int i = 0; i < 3; i++) {
            float c = (body[i] * gain * scale + Math.max(0f, add)) * (1f - dim);
            if (lift > 0f) c = BodyLift.lift(c, lift);
            // The edge program only adds light: a lock material darker than the backdrop gives none.
            float lock = Math.max(0f, Math.min(1f, c) - body[i]);
            light[i] += (lock - light[i]) * Math.min(1f, weight);
        }
    }
}
