package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Round 8 (alternatives C and B): one spatial basis for a shade card's whole material, the rows its
 * background draws, and no commitment while the card moves. Numbers from R7B MATERIAL_BASIS.
 */
public class CardBasisTest {
    @Test public void drawnRowsAreTheBackgroundsNotTheViews() {
        int[] r = new int[2];
        // R7B generation 19 at rest: a 403 px view whose background draws 216 px.
        CardBasis.drawnRows(226, 403, 216, 0, 0, r);
        assertArrayEquals(new int[] {226, 442}, r);
        // Generation 11 (unlocked): clipped under the header, 15 rows drawn.
        CardBasis.drawnRows(1125, 324, 216, 201, 0, r);
        assertArrayEquals(new int[] {1326, 1341}, r);
        // Unknown actual height: the view's; a clip larger than the card still leaves one row.
        CardBasis.drawnRows(10, 100, 0, 0, 30, r);
        assertArrayEquals(new int[] {10, 80}, r);
        CardBasis.drawnRows(10, 100, 50, 60, 0, r);
        assertArrayEquals(new int[] {70, 71}, r);
    }

    @Test public void unionCoversTheStack() {
        int[] acc = new int[2];
        assertFalse(CardBasis.union(acc, 5, 5));
        assertTrue(CardBasis.union(acc, 226, 442));
        assertTrue(CardBasis.union(acc, 460, 676));
        assertArrayEquals(new int[] {226, 676}, acc);
        assertTrue(CardBasis.union(acc, 300, 310));
        assertArrayEquals(new int[] {226, 676}, acc);
    }

    @Test public void staleOrOtherOpeningBandsAreNotTheStack() {
        assertTrue(CardBasis.fresh(19, 1000, 19, 1000 + CardBasis.FRESH_MS));
        assertFalse(CardBasis.fresh(19, 1000, 19, 1001 + CardBasis.FRESH_MS));
        assertFalse(CardBasis.fresh(18, 1000, 19, 1000));
        assertFalse(CardBasis.fresh(19, 0, 19, 10));
    }

    @Test public void aMovingCardCommitsNothingUntilStill() {
        CardBasis.Tracker t = new CardBasis.Tracker();
        // The R7B generation-19 opening: the stack slides 1323 -> 226.
        assertFalse(t.observe(19, 1323, 0));
        assertFalse(t.observe(19, 1293, 16));
        assertFalse(t.observe(19, 226, 120));
        assertEquals(CardBasis.SETTLE_MS - 10, t.left(130));
        // Sub-pixel layout wobble counts as still.
        assertFalse(t.observe(19, 227, 200));
        assertTrue(t.observe(19, 226, 120 + CardBasis.SETTLE_MS));
        assertFalse(t.committed());
        t.commit();
        assertTrue(t.committed());
        // A later move (a scroll) unsettles but keeps the commitment of this opening ...
        assertFalse(t.observe(19, 300, 1000));
        assertTrue(t.committed());
        // ... and a new opening starts over.
        assertFalse(t.observe(20, 300, 1001));
        assertFalse(t.committed());
    }

    @Test public void onTheDrawnRowsGeneration19TakesLightGlassWithDarkText() {
        // whole 0.462 -> dark material, white text at 2.22:1 over the rows actually drawn (0.710).
        assertFalse(VeilMath.classify(0.462f, false, 0.48f, 0.62f));
        assertTrue(VeilMath.classify(0.710f, false, 0.48f, 0.62f));
        // White text over those rows (before the card's own layers, which made it 2.22:1 in R7B).
        assertTrue(MaterialBasis.contrast(new float[] {0.693f, 0.715f, 0.709f}, true) < 3.0);
        assertTrue(MaterialBasis.contrast(new float[] {0.693f, 0.715f, 0.709f}, false) > 4.5);
    }

    @org.junit.Test public void stackRowsAddTheirDrawnHeightOnly() {
        // WP3a 4.2: a collapsed card laid out at 1074 px but drawn at 216 adds 216.
        org.junit.Assert.assertEquals(216, CardBasis.stackRowHeight(1074, 216));
        org.junit.Assert.assertEquals(500, CardBasis.stackRowHeight(500, 0));     // unknown: layout
        org.junit.Assert.assertEquals(500, CardBasis.stackRowHeight(500, 900));   // never past layout
        org.junit.Assert.assertEquals(0, CardBasis.stackRowHeight(0, 216));
    }

    @org.junit.Test public void acquisitionBeforeTheFirstFrameUsesTheLaidOutRows() {
        // PR239 C: no row VISIBLE yet at the acquisition: the session's laid-out rows decide.
        org.junit.Assert.assertTrue(CardBasis.stackRowEligible(false, false));
        // Once any row is VISIBLE, hidden ones (shelf, INVISIBLE) stay out.
        org.junit.Assert.assertFalse(CardBasis.stackRowEligible(false, true));
        org.junit.Assert.assertTrue(CardBasis.stackRowEligible(true, true));
    }

    @Test public void restingStackBandReproducesStabilizedPositionsFromAmbientTopPadding() {
        // Exact numbers from physical collection 20261211_151938:
        // Initial collapsed ty = 4, 144, 144, 144, 144; amb.topPadding = 386, gap = 24;
        // Stabilized positions = 390, 630, 870, 1110, 1350 (+231 = 1581).
        int[] collapsedTops = {4, 144, 144, 144, 144};
        int[] heights = {216, 216, 216, 216, 231};
        boolean[] media = {false, false, false, false, false};
        assertTrue(CardBasis.rowsOverlapping(collapsedTops, heights, 5));

        int[] stabilizedTops = {390, 630, 870, 1110, 1350};
        assertFalse(CardBasis.rowsOverlapping(stabilizedTops, heights, 5));

        int[] band = CardBasis.restingStackBand(0, 386, 24, heights, media, 5, 3120);
        // 386 + 4*(216+24) + 231 = 386 + 960 + 231 = 1577 (within 4 px of stabilized 390..1581).
        assertArrayEquals(new int[]{386, 1577}, band);

        // Leading media row pushes the first text row down without joining the text band.
        int[] withMediaH = {420, 216, 216};
        boolean[] withMedia = {true, false, false};
        int[] bandWithMedia = CardBasis.restingStackBand(0, 386, 24, withMediaH, withMedia, 3, 3120);
        assertArrayEquals(new int[]{386 + 420 + 24, 386 + 420 + 24 + 216 + 24 + 216}, bandWithMedia);
    }

    @Test public void restingRowTopsFollowTheBandWalk() {
        // Device gen 42-45: topPadding 386, gap 24, rows of 216/216/231/216 drawn px: tops 386, 626, 866, 1121.
        int[] h = {216, 216, 231, 216}, tops = new int[4];
        CardBasis.restingRowTops(0, 386, 24, h, 4, tops);
        org.junit.Assert.assertArrayEquals(new int[]{386, 626, 866, 1121}, tops);
        int[] band = CardBasis.restingStackBand(0, 386, 24, h, new boolean[4], 4, 3000);
        org.junit.Assert.assertEquals(tops[0], band[0]);
        org.junit.Assert.assertEquals(tops[3] + h[3], band[1]);
    }

    // ---- PR240: the native walk at rest (R2 gen 14 SHADE_STACK_GEOMETRY) ----

    static final int[] R2_HEIGHTS = {450, 216, 231, 216, 231, 231};
    static final boolean[] R2_MEDIA = {true, false, false, false, false, false};

    @Test public void nativeWalkReproducesTheR2RestingRowsPerRow() {
        // Inset 4 before the first row, gap 24, section gap 36 where the media section ends.
        CardBasis.Rest rest = new CardBasis.Rest(0, 386, 4, 24, 36);
        boolean[] begins = {false, true, false, false, false, false};
        int[] tops = new int[6];
        CardBasis.restingRowTops(rest, begins, R2_HEIGHTS, 6, tops);
        assertArrayEquals(new int[]{390, 900, 1140, 1395, 1635, 1890}, tops);
        int[] band = CardBasis.restingStackBand(rest, begins, R2_HEIGHTS, R2_MEDIA, 6, 3120);
        assertArrayEquals(new int[]{900, 1890 + 231}, band);
    }

    @Test public void legacyWalkIsTheMeasuredFortyPixelError() {
        // The walk without the native inset and section gap: every text row 40 px above its rest.
        int[] tops = new int[6];
        CardBasis.restingRowTops(0, 386, 24, R2_HEIGHTS, 6, tops);
        int[] rest = {390, 900, 1140, 1395, 1635, 1890};
        assertEquals(-4, tops[0] - rest[0]);
        for (int i = 1; i < 6; i++) assertEquals(-40, tops[i] - rest[i]);
        // The legacy API is unchanged.
        assertArrayEquals(CardBasis.restingStackBand(0, 386, 24, R2_HEIGHTS, R2_MEDIA, 6, 3120),
                CardBasis.restingStackBand(new CardBasis.Rest(0, 386, 0, 24, 0), null, R2_HEIGHTS, R2_MEDIA, 6, 3120));
    }

    @Test public void sectionGapOnlyAtABoundaryAfterARowWithHeight() {
        CardBasis.Rest rest = new CardBasis.Rest(100, 0, 0, 10, 50);
        int[] tops = new int[3];
        // The first row never takes the section gap; a zero-height row keeps the cursor.
        CardBasis.restingRowTops(rest, new boolean[]{true, true, false}, new int[]{0, 20, 30}, 3, tops);
        assertArrayEquals(new int[]{100, 100, 130}, tops);
        CardBasis.restingRowTops(rest, new boolean[]{false, false, true}, new int[]{20, 30, 40}, 3, tops);
        assertArrayEquals(new int[]{100, 130, 220}, tops);
    }

    @Test public void offscreenRowsAreNotVisibleAndPartialOnesAreClipped() {
        assertEquals(null, CardBasis.visible(new int[]{0, 3200, 100, 3400}, 0, 3120));
        assertEquals(null, CardBasis.visible(new int[]{0, -300, 100, -10}, 0, 3120));
        assertArrayEquals(new int[]{0, 3000, 100, 3120}, CardBasis.visible(new int[]{0, 3000, 100, 3300}, 0, 3120));
    }
}
