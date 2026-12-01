package io.github.igorcv88.oneuiliquidglass.clock;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Depth as a collection-wide layout policy, applied per scene (round 13, P0-A).
 *
 * <p>Physical round 13: in a rotating collection only the photo shown when the edit was saved kept
 * Depth; the others showed Samsung's subject-avoiding stretch. Samsung's stretch heights are solved
 * and persisted per scene ({@code fontHeights} of the scene's wallpaper bundle, see
 * {@link StretchExclusion}); the module re-measured only on a Depth toggle, i.e. only the scene on
 * screen then. Every other scene kept the heights measured without the policy (the editor ran on
 * default flags and Samsung's manager skips scenes it already measured). The log showed one solver
 * call for scene {@code a79e9f36} and none for the three other scenes, although each got its own
 * mask.</p>
 *
 * <p>Here the preference (Depth on/off) is separate from the per-scene state: the solver hook
 * records which layout each scene was last measured with ({@link #solved}); when a scene is shown
 * (scene token change, mask publication) whose layout differs from the requested one, Samsung's own
 * manager measures it again ({@link #needsMeasure}). With Depth on, no scene keeps subject avoidance,
 * whether its mask is pending, absent or too large to occlude; with Depth off, a scene measured with
 * Depth gets Samsung's native heights back the first time it is shown. Attempts per scene and
 * layout are bounded (no loop when the manager does not answer). Tokens are
 * {@link WallpaperScene#token} values: "s" + hash of the scene id, the same hash the solver's scene
 * argument gives. Wake-epoch tokens ("w…") carry no scene id and are left to the toggle path.</p>
 */
final class DepthPolicy {
    static final String DEPTH = "depth", SAMSUNG = "samsung";
    static final int MAX_ATTEMPTS = 2;
    private static final int MAX_SCENES = 64;

    private final Map<String, String> measured = lru();
    private final Map<String, Integer> attempts = lru();

    private static <V> Map<String, V> lru() {
        return new LinkedHashMap<>(16, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > MAX_SCENES;
            }
        };
    }

    /** Token of the solver's scene argument (same namespace as {@link WallpaperScene#token}). */
    static String token(Object solverScene) {
        return solverScene == null ? null : "s" + Integer.toHexString(String.valueOf(solverScene).hashCode());
    }

    static String mode(boolean depth) {
        return depth ? DEPTH : SAMSUNG;
    }

    /** The solver measured this scene with this layout. */
    synchronized void solved(String token, String mode) {
        if (token == null) return;
        measured.put(token, mode);
        attempts.remove(token + "|" + mode);
    }

    /** Layout the scene was last measured with by this process, or null. */
    synchronized String measured(String token) {
        return measured.get(token);
    }

    /** Whether the scene must be measured again for the requested layout (counts one attempt). */
    synchronized boolean needsMeasure(String token, boolean depth) {
        return needsMeasure(token, depth, true);
    }

    /**
     * {@code depthUsed}: the owner has ever saved a Depth value. With Depth off, a scene this
     * process has not seen is left to Samsung unless Depth was used (it may carry Depth heights
     * persisted before a SystemUI restart); a module that never used Depth never re-measures.
     */
    synchronized boolean needsMeasure(String token, boolean depth, boolean depthUsed) {
        if (token == null || !token.startsWith("s")) return false;
        String want = mode(depth);
        String had = measured.get(token);
        if (want.equals(had)) return false;
        if (!depth && had == null && !depthUsed) return false;
        String key = token + "|" + want;
        Integer n = attempts.get(key);
        int next = n == null ? 1 : n + 1;
        attempts.put(key, next);
        return next <= MAX_ATTEMPTS;
    }
}
