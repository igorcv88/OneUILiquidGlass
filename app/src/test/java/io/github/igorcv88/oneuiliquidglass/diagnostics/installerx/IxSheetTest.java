package io.github.igorcv88.oneuiliquidglass.diagnostics.installerx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The Miuix sheet on the target display (1440x3120, 3.5 px/dp), measured on the reporter's screenshot. */
public class IxSheetTest {
    private static final int W = 1440, H = 3120;
    private static final float D = 3.5f;
    private static final int SHEET = 0xff1d1f25, CARD = 0xff15161a, CANCEL = 0xff363c4c, INSTALL = 0xffbbc3eb;

    @Test public void onlyTheBottomFlushFullWidthSurfaceIsTheSheet() {
        assertTrue(IxSheet.surface(0, 1868, W, H - 1868, W, H, D));
        // A tall sheet (permission list) stops at the status bar.
        assertTrue(IxSheet.surface(0, 128, W, H - 128, W, H, D));
        // Full-window boxes, a WindowDialog (margins all around), the overscroll strip, a centred card.
        assertFalse(IxSheet.surface(0, 0, W, H, W, H, D));
        assertFalse(IxSheet.surface(42, 2000, W - 84, H - 2000 - 42, W, H, D));
        assertFalse(IxSheet.surface(0, H - 100, W, 100, W, H, D));
        assertFalse(IxSheet.surface(240, 1100, 960, 1030, W, H, D));
    }

    @Test public void aWideWindowCentresTheSheetAtItsMaximumWidth() {
        float w = 640 * D;
        assertTrue(IxSheet.surface((H - w) / 2, 200, w, W - 200, H, W, D));
        assertFalse(IxSheet.surface(0, 200, w, W - 200, H, W, D));
    }

    @Test public void theScrimIsTranslucentBlackOverTheWholeHost() {
        assertTrue(IxSheet.scrim(W, H, W, H, 0x99000000));
        assertTrue(IxSheet.scrim(W, H, W, H, 0x00000000));
        assertFalse(IxSheet.scrim(W, H, W, H, 0xff000000));
        assertFalse(IxSheet.scrim(W, H, W, H, 0x99ffffff));
        assertFalse(IxSheet.scrim(W, 1252, W, H, 0x99000000));
    }

    @Test public void theCarrierHoldsTheSheetsRadiusAndTheRegionHidesItsLowerCorners() {
        float r = IxSheet.CORNER_DP * D; // 98
        assertEquals(97.75f, IxLook.ixTag(r), 0f);
        // The same sheet at the FHD+ density.
        assertTrue(IxLook.ixTag(IxSheet.CORNER_DP * 2.625f) > 0);
        // Corner, bevel (56 px) and edge light (64 px) all lie past the screen, with room to drag up.
        assertTrue(IxSheet.below(r, D) >= r + 64);
    }

    @Test public void cardsAndCancelBecomeFilmsAndTheAccentStays() {
        assertTrue(IxSheet.neutral(CARD, SHEET));
        assertTrue(IxSheet.neutral(CANCEL, SHEET));
        assertFalse(IxSheet.neutral(INSTALL, SHEET));
        assertFalse(IxSheet.neutral(0xffe94634, SHEET));
        // Light theme: white card, grey button, Miuix blue.
        assertTrue(IxSheet.neutral(0xffffffff, 0xfff7f7f7));
        assertTrue(IxSheet.neutral(0xffe6e6e6, 0xfff7f7f7));
        assertFalse(IxSheet.neutral(0xff3482ff, 0xfff7f7f7));
    }

    @Test public void filmsFollowTheInkThenTheTheme() {
        assertEquals(0x14ffffff, IxSheet.film(IxInk.LIGHT_INK, 0xfff7f7f7, false));
        assertEquals(0x26141414, IxSheet.film(IxInk.DARK_INK, SHEET, true));
        assertEquals(0x14ffffff, IxSheet.film(IxInk.UNKNOWN, SHEET, false));
        assertEquals(0x14141414, IxSheet.film(IxInk.PENDING, 0xfff7f7f7, false));
    }

    @Test public void theOverscrollStripHasTheSheetsFillAndWidth() {
        assertTrue(IxSheet.overscroll(W, 60, W, D, SHEET, SHEET));
        assertFalse(IxSheet.overscroll(W, 60, W, D, CARD, SHEET));
        assertFalse(IxSheet.overscroll(W, 1252, W, D, SHEET, SHEET));
    }
}
