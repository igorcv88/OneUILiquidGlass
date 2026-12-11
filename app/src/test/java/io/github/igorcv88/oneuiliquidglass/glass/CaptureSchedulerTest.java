package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CaptureSchedulerTest {
    @Test public void classifiesClientsByRequestShape() {
        // Prefetch one-shot (60 Hz, evenHidden, fullDisplay) -> ACQUISITION
        assertEquals(CaptureScheduler.CaptureClass.ACQUISITION,
                CaptureScheduler.classify(true, true, 60, 0.125f));
        // Card measurement one-shot (30 Hz, evenHidden, local) -> ACQUISITION
        assertEquals(CaptureScheduler.CaptureClass.ACQUISITION,
                CaptureScheduler.classify(true, false, 30, 0.5f));
        // R5g 8 Hz full-display low-res preview -> PREVIEW
        assertEquals(CaptureScheduler.CaptureClass.PREVIEW,
                CaptureScheduler.classify(true, true, PreviewGate.HZ, 0.125f));
        // Local high-Hz lens -> LENS
        assertEquals(CaptureScheduler.CaptureClass.LENS,
                CaptureScheduler.classify(false, false, 80, 0.5f));
    }

    @Test public void acquisitionAlwaysWinsAndIsNeverDeferred() {
        assertEquals(CaptureScheduler.CaptureClass.ACQUISITION,
                CaptureScheduler.pickDue(1000L, true, 8, 950L, 80, 990L, true, true));
    }

    @Test public void previewDeferralDuringQsAnimationIsBoundedToOnePeriod() {
        // Last preview 80 ms ago (< 125 ms) during QS animation -> deferred
        assertTrue(CaptureScheduler.shouldDeferPreview(true, true, 1080L, 1000L));
        // Last preview 125 ms ago (>= 125 ms) -> NOT deferred (preserves R5g freshness)
        assertFalse(CaptureScheduler.shouldDeferPreview(true, true, 1125L, 1000L));
        // First preview ever (lastServedAt == 0) -> NOT deferred
        assertFalse(CaptureScheduler.shouldDeferPreview(true, true, 1000L, 0L));
        // Kill-switch off -> NOT deferred
        assertFalse(CaptureScheduler.shouldDeferPreview(false, true, 1080L, 1000L));
    }

    @Test public void lensAndPreviewKeepSeparateCadencesWithoutCrossInflation() {
        // At t=1020: preview served at 1000 (not due until 1125), lens served at 1000 (due at 1012 for 80 Hz)
        assertEquals(CaptureScheduler.CaptureClass.LENS,
                CaptureScheduler.pickDue(1020L, false, 8, 1000L, 80, 1000L, true, false));
        // During QS animation, lens is deferred so RenderThread copyImageInto doesn't block animation frames
        assertNull(CaptureScheduler.pickDue(1020L, false, 8, 1000L, 80, 1000L, true, true));
        // At t=1125: preview is due and wins priority over lens
        assertEquals(CaptureScheduler.CaptureClass.PREVIEW,
                CaptureScheduler.pickDue(1125L, false, 8, 1000L, 80, 1100L, true, false));
    }

    @Test public void mergeRequiresLensAreaAtLeastHalfDisplay() {
        long display = 1440L * 3120L;
        assertFalse(CaptureScheduler.shouldMergePreviewAndLens(display / 4, display));
        assertTrue(CaptureScheduler.shouldMergePreviewAndLens(display / 2, display));
    }
}
