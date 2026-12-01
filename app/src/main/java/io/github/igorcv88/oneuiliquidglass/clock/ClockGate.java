package io.github.igorcv88.oneuiliquidglass.clock;

import android.view.Display;
import android.view.View;

/**
 * Admission of a digit slot, with one reason per cause (the device log used to fold all of them into
 * "ownerOrVisibility").
 *
 * <p>Alpha is deliberately not a cause. Gestures, notifications and the bottom shortcuts animate the
 * clock's alpha (or an ancestor's) on the RenderNode; the recorded glass is multiplied by that alpha
 * exactly like the native paint, so there is no double transparency, and rejecting it re-recorded the
 * slot with the solid native material until the next text change.</p>
 */
final class ClockGate {
    static String view(View view) {
        if (!view.isAttachedToWindow()) return "detached";
        if (!view.isShown()) return "visibility";
        Display display = view.getDisplay();
        if (display == null) return "noDisplay";
        if (display.getDisplayId() != Display.DEFAULT_DISPLAY) return "displayId";
        if (display.getState() != Display.STATE_ON) return "displayState";
        return null;
    }

    /** Owner widget state; {@code category} is the enum name of the widget category, or null. */
    static String owner(boolean dozing, float dozeAmount, boolean mediaExpanded, String category) {
        if (dozing) return "doze";
        if (dozeAmount != 0f) return "dozeAmount";
        if (mediaExpanded) return "mediaExpanded";
        if (!"LOCK_SCREEN".equals(category)) return "category";
        return null;
    }

    /** Reasons that end by themselves; the slot is re-recorded a few times so glass comes back. */
    static boolean transientReason(String reason) {
        return switch (reason) {
            case "visibility", "displayState", "dozeAmount", "mediaExpanded", "keyguard" -> true;
            default -> false;
        };
    }

    private ClockGate() {}
}
