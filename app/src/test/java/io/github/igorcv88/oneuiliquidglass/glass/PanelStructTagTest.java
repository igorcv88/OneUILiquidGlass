package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** PR 235 R5: the shade panel's structure tag (PanelStructTag, sfhook/struct.h OULG_STRUCT_PANEL_R). */
public class PanelStructTagTest {
    /** Stand-ins for SemBlurInfo layouts: a scalar corner, four corners (array / fields), and decoys. */
    static final class Scalar { int mBlurRadius = 34; float mAlpha = 1f; float mBackgroundCornerRadius; }
    static final class Four { float mDim = .17f; float[] mBackgroundCornerRadii = new float[4]; }
    /** A single-radius setter that fans out to four fields (rejected as ambiguous before the R5 fix). */
    static final class Fields { float mAlpha = 1f; float mTl, mTr, mBr, mBl; }
    static final class Mixed { float mCorner; float[] mCorners = new float[4]; }
    static final class TwoArrays { float[] a = new float[4]; float[] b = new float[4]; }

    private static Fields fields(float tl, float tr, float br, float bl) {
        Fields f = new Fields(); f.mTl = tl; f.mTr = tr; f.mBr = br; f.mBl = bl; return f;
    }

    @Test public void radiusMatchesTheCompositorDecode() {
        assertEquals(44.25f, PanelStructTag.RADIUS, 0f);
        float f = PanelStructTag.RADIUS - (float) Math.floor(PanelStructTag.RADIUS);
        assertTrue(f > 0.21f && f < 0.29f);
        assertEquals(0f, (PanelStructTag.RADIUS * 32f) % 1f, 0f);
        // The four-corner sentinels are distinct, exact in fp32 and none is the tag.
        for (int i = 0; i < 4; i++) {
            assertTrue(PanelStructTag.SENTINELS4[i] != PanelStructTag.RADIUS);
            for (int j = i + 1; j < 4; j++) assertTrue(PanelStructTag.SENTINELS4[i] != PanelStructTag.SENTINELS4[j]);
        }
    }

    @Test public void singleProbeFindsScalarArrayAndFanOut() {
        Scalar s = new Scalar(); s.mBackgroundCornerRadius = PanelStructTag.SENTINEL;
        PanelStructTag.Slot slot = PanelStructTag.discover(s, PanelStructTag.SENTINEL);
        assertEquals("mBackgroundCornerRadius", slot.toString());
        assertFalse(slot.isArray());
        Four f = new Four(); java.util.Arrays.fill(f.mBackgroundCornerRadii, PanelStructTag.SENTINEL);
        slot = PanelStructTag.discover(f, PanelStructTag.SENTINEL);
        assertEquals("mBackgroundCornerRadii[]", slot.toString());
        float x = PanelStructTag.SENTINEL;
        slot = PanelStructTag.discover(fields(x, x, x, x), x);
        assertEquals(4, slot.fields.length);
        // Nothing, an array and fields at once, or two arrays: no tag.
        assertNull(PanelStructTag.discover(new Scalar(), x));
        Mixed m = new Mixed(); m.mCorner = x; java.util.Arrays.fill(m.mCorners, x);
        assertNull(PanelStructTag.discover(m, x));
        TwoArrays t = new TwoArrays(); java.util.Arrays.fill(t.a, x); java.util.Arrays.fill(t.b, x);
        assertNull(PanelStructTag.discover(t, x));
        assertNull(PanelStructTag.discover(null, x));
    }

    @Test public void fourProbeMapsEachCornerAndAgreesWithTheSingleProbe() {
        float[] s4 = PanelStructTag.SENTINELS4;
        PanelStructTag.Slot four = PanelStructTag.discoverFour(fields(s4[0], s4[1], s4[2], s4[3]), s4);
        assertEquals("mTl+mTr+mBr+mBl", four.toString());
        Four a = new Four(); a.mBackgroundCornerRadii = s4.clone();
        assertEquals("mBackgroundCornerRadii[]", PanelStructTag.discoverFour(a, s4).toString());
        // A corner missing, or held twice: no mapping.
        assertNull(PanelStructTag.discoverFour(fields(s4[0], s4[1], s4[2], 0f), s4));
        assertNull(PanelStructTag.discoverFour(fields(s4[0], s4[0], s4[2], s4[3]), s4));
        // Both setters present: the probes must name the same storage.
        float x = PanelStructTag.SENTINEL;
        PanelStructTag.Slot single = PanelStructTag.discover(fields(x, x, x, x), x);
        assertEquals(four, PanelStructTag.reconcile(single, four, true, true));
        Scalar elsewhere = new Scalar(); elsewhere.mBackgroundCornerRadius = x;
        assertNull(PanelStructTag.reconcile(PanelStructTag.discover(elsewhere, x), four, true, true));
        // Only one setter: its own result. A probe that found nothing with the other absent: nothing.
        assertEquals(single, PanelStructTag.reconcile(single, null, true, false));
        assertEquals(four, PanelStructTag.reconcile(null, four, false, true));
        assertNull(PanelStructTag.reconcile(null, null, true, true));
    }

    @Test public void tagsAndRestoresTheNativeCorner() throws Exception {
        Scalar probe = new Scalar(); probe.mBackgroundCornerRadius = PanelStructTag.SENTINEL;
        PanelStructTag tag = new PanelStructTag(PanelStructTag.discover(probe, PanelStructTag.SENTINEL));
        Scalar info = new Scalar(); info.mBackgroundCornerRadius = 3f;
        assertTrue(tag.apply(info, true));
        assertEquals(PanelStructTag.RADIUS, info.mBackgroundCornerRadius, 0f);
        assertEquals(34, info.mBlurRadius);
        assertEquals(1f, info.mAlpha, 0f);
        assertTrue(tag.tagged());
        assertFalse(tag.apply(info, true));
        assertTrue(tag.apply(info, false));
        assertEquals(3f, info.mBackgroundCornerRadius, 0f);
        assertFalse(tag.tagged());
        Scalar next = new Scalar(); next.mBackgroundCornerRadius = 0f;
        tag.apply(next, true);
        tag.apply(next, false);
        assertEquals(0f, next.mBackgroundCornerRadius, 0f);
        Scalar untouched = new Scalar(); untouched.mBackgroundCornerRadius = 5f;
        assertFalse(tag.apply(untouched, false));
        assertEquals(5f, untouched.mBackgroundCornerRadius, 0f);
    }

    @Test public void tagsAllFourCornersAndRestoresThem() throws Exception {
        Four probe = new Four(); java.util.Arrays.fill(probe.mBackgroundCornerRadii, PanelStructTag.SENTINEL);
        PanelStructTag tag = new PanelStructTag(PanelStructTag.discover(probe, PanelStructTag.SENTINEL));
        Four info = new Four(); info.mBackgroundCornerRadii = new float[] {1f, 2f, 3f, 4f};
        assertTrue(tag.apply(info, true));
        assertArrayEquals(new float[] {44.25f, 44.25f, 44.25f, 44.25f}, info.mBackgroundCornerRadii, 0f);
        assertEquals(.17f, info.mDim, 0f);
        assertTrue(tag.apply(info, false));
        assertArrayEquals(new float[] {1f, 2f, 3f, 4f}, info.mBackgroundCornerRadii, 0f);
    }

    @Test public void tagsFieldGroupsAndRestoresEachCorner() throws Exception {
        float[] s4 = PanelStructTag.SENTINELS4;
        PanelStructTag tag = new PanelStructTag(PanelStructTag.discoverFour(fields(s4[0], s4[1], s4[2], s4[3]), s4));
        Fields info = fields(1f, 2f, 3f, 4f);
        assertTrue(tag.apply(info, true));
        assertArrayEquals(new float[] {44.25f, 44.25f, 44.25f, 44.25f}, tag.read(info), 0f);
        assertEquals(1f, info.mAlpha, 0f);
        assertTrue(tag.apply(info, false));
        assertArrayEquals(new float[] {1f, 2f, 3f, 4f}, new float[] {info.mTl, info.mTr, info.mBr, info.mBl}, 0f);
    }

    @Test public void dumpShowsTheFirmwareFieldsBounded() {
        String d = PanelStructTag.dump(fields(1f, 2f, 3f, 4f));
        assertTrue(d, d.contains("mTl=1.0") && d.contains("mBl=4.0") && d.contains("mAlpha=1.0"));
        assertEquals("null", PanelStructTag.dump(null));
    }

    @Test public void failedDiscoveryRetriesOncePerOpeningWithinBudget() {
        PanelStructTag.Attempts a = new PanelStructTag.Attempts(3);
        assertTrue(a.take(0));
        // Every further blur update of the same opening (per frame): no retry.
        for (int i = 0; i < 100; i++) assertFalse(a.take(0));
        assertTrue(a.take(1));
        assertFalse(a.take(1));
        assertTrue(a.take(2));
        // Budget spent: never again in this process.
        assertFalse(a.take(3));
        assertFalse(a.take(4));
        assertEquals(3, a.used());
    }

    @Test public void gateReasonsAreExplicit() {
        assertNull(PanelStructTag.reason(true, true, true, true, 0f, 0f));
        assertEquals("qsUnknown", PanelStructTag.reason(true, true, true, true, -1f, -1f));
        assertEquals("qsOpen", PanelStructTag.reason(true, true, true, true, 0f, 0.4f));
        assertEquals("notCompiled", PanelStructTag.reason(false, true, true, true, 0f, 0f));
        assertEquals("panelSwitchOff", PanelStructTag.reason(true, false, true, true, 0f, 0f));
        assertEquals("cardsNotRefracting", PanelStructTag.reason(true, true, false, true, 0f, 0f));
        assertEquals("shadeNotOpen", PanelStructTag.reason(true, true, true, false, 0f, 0f));
    }

    @Test public void gateFailsClosedAndExcludesQuickSettings() {
        // Everything on, Quick Settings collapsed by both sources: tagged.
        assertTrue(PanelStructTag.wanted(true, true, true, true, 0f, 0f));
        // One known source suffices; the unknown one is ignored.
        assertTrue(PanelStructTag.wanted(true, true, true, true, -1f, 0f));
        assertTrue(PanelStructTag.wanted(true, true, true, true, 0f, -1f));
        // Quick Settings opening by either source, or unknown by both: never tagged.
        assertFalse(PanelStructTag.wanted(true, true, true, true, 0.01f, 0f));
        assertFalse(PanelStructTag.wanted(true, true, true, true, 0f, 0.5f));
        assertFalse(PanelStructTag.wanted(true, true, true, true, -1f, -1f));
        // Not compiled (no st:1), switched off, cards not refracting, or not the open unlocked shade.
        assertFalse(PanelStructTag.wanted(false, true, true, true, 0f, 0f));
        assertFalse(PanelStructTag.wanted(true, false, true, true, 0f, 0f));
        assertFalse(PanelStructTag.wanted(true, true, false, true, 0f, 0f));
        assertFalse(PanelStructTag.wanted(true, true, true, false, 0f, 0f));
    }

    @Test public void compiledStateComesOnlyFromSt1() {
        assertTrue(Tuning.compiledShadeStruct("hu:0,kg:0,hl:0.000,kl:0.000,o:29,t:3,sr:1,rf:0,rm:1,st:1"));
        assertFalse(Tuning.compiledShadeStruct("hu:0,kg:0,hl:0.000,kl:0.000,o:29,t:3,sr:1,rf:0,rm:1"));
        assertFalse(Tuning.compiledShadeStruct("st:0"));
        assertFalse(Tuning.compiledShadeStruct(""));
        assertFalse(Tuning.compiledShadeStruct(null));
    }
}
