package io.github.igorcv88.oneuiliquidglass.glass;

/**
 * The blur of a card while the shade is pulled over the lock screen.
 *
 * <p>At rest a lock-screen card blurs the wallpaper by itself: its region (kgblurradius) and the
 * compositor lens' disc. A shade card has none of that (semradius 0): the panel's blur shows through
 * it. The card takes the shade's surface from the pull's first frames, when the panel is still almost
 * sharp, so for the whole drag it was a clear pane with a rim. Until the panel's blur is worth the
 * lock screen's, the card's region supplies the difference.
 *
 * <p>The card's region blurs the panel's image again (SemBlurBridge.cascadeSigmaRatio, measured on the
 * device), so variances add: region = sqrt(target^2 - panel^2).
 */
public final class LockedPullBlur {
    private LockedPullBlur() {}

    /** Share of the panel's full radius from which the open shade's own look (no region) is due. */
    private static final float FULL_SHARE = ShadePanelState.SETTLED_SHARE;

    /** AOSP's region radius to standard deviation. */
    static double sigma(double px) { return px > 0 ? 0.57735 * px + 0.5 : 0; }

    /**
     * The lens' disc radius on a lock-screen card, in px: Clear Glass has its own core; otherwise the
     * core under its cap. Both take the kgblur multiplier. 0 when the compositor lens is not compiled.
     */
    static float disc(boolean compiled, boolean clear, float clearCore, float core, float cap, float gain) {
        if (!compiled) return 0f;
        float px = (clear ? clearCore : Math.min(core, cap)) * gain;
        return Float.isFinite(px) ? Math.max(0f, px) : 0f;
    }

    /** Whether the compositor draws Clear Glass at this lens strength (sf.kgclear 2 selects by the tag's, refract.h). */
    static boolean clear(int mode, float strength) { return mode == 1 || (mode == 2 && strength >= 1.035f); }

    /** The resting lock-screen card's blur: its region and, uniform over a disc, the lens' (sigma = R / 2). */
    static double lockSigma(int regionPx, float discPx) {
        return Math.hypot(sigma(regionPx), Math.max(0f, discPx) * 0.5);
    }

    /**
     * The card's region radius under a panel blurred by panelPx on its way to fullPx. The total never
     * falls below the lock screen's while the panel is behind it; when the lock screen's is the
     * stronger one, the total eases to the open panel's instead. 0 once the panel carries it alone.
     * Never 1-9 px, where RenderEngine crossfades in the sharp backdrop.
     */
    static int regionPx(double lock, int panelPx, int fullPx) {
        // A panel set to no blur (panelblurcap 0) never takes over: the card keeps the shade's look.
        if (!(lock > 0) || fullPx <= 0) return 0;
        double panel = sigma(panelPx), full = sigma(fullPx), target = lock;
        if (panelPx >= FULL_SHARE * fullPx) return 0;
        if (lock > full) target = lock + (full - lock) * Math.min(1.0, panel / full);
        if (panel >= target) return 0;
        double own = Math.sqrt(target * target - panel * panel);
        return Math.max(ShadeExitDim.MIN_PX, (int) Math.ceil((own - 0.5) / 0.57735));
    }
}
