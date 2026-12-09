package io.github.igorcv88.oneuiliquidglass.glass;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** PR 235 R5: the shade panel's structure tag (PanelStructTag, sfhook/struct.h OULG_STRUCT_PANEL_R). */
public class PanelStructTagTest {
    /** Stand-ins for SemBlurInfo layouts: a scalar corner, four corners, and a decoy float. */
    static final class Scalar { int mBlurRadius = 34; float mAlpha = 1f; float mBackgroundCornerRadius; }
    static final class Four { float mDim = .17f; float[] mBackgroundCornerRadii = new float[4]; }
    static final class Ambiguous { float a; float b; }

    @Test public void radiusMatchesTheCompositorDecode() {
        // struct.h decodes 44.25 (fraction 0.25 between profile 2's band ending at .21 and profile 1's from .29).
        assertEquals(44.25f, PanelStructTag.RADIUS, 0f);
        float f = PanelStructTag.RADIUS - (float) Math.floor(PanelStructTag.RADIUS);
        assertTrue(f > 0.21f && f < 0.29f);
        // Exact in fp16 (1/32 steps between 32 and 64 px), so an fp16 radius uniform keeps it.
        assertEquals(0f, (PanelStructTag.RADIUS * 32f) % 1f, 0f);
    }

    @Test public void discoversTheFieldTheBuilderWrote() {
        Scalar s = new Scalar(); s.mBackgroundCornerRadius = PanelStructTag.SENTINEL;
        PanelStructTag.Slot slot = PanelStructTag.discover(s, PanelStructTag.SENTINEL);
        assertEquals("mBackgroundCornerRadius", slot.field.getName());
        assertFalse(slot.array);
        Four f = new Four(); java.util.Arrays.fill(f.mBackgroundCornerRadii, PanelStructTag.SENTINEL);
        slot = PanelStructTag.discover(f, PanelStructTag.SENTINEL);
        assertEquals("mBackgroundCornerRadii", slot.field.getName());
        assertTrue(slot.array);
        // Two candidates or none: no tag at all.
        Ambiguous a = new Ambiguous(); a.a = a.b = PanelStructTag.SENTINEL;
        assertNull(PanelStructTag.discover(a, PanelStructTag.SENTINEL));
        assertNull(PanelStructTag.discover(new Scalar(), PanelStructTag.SENTINEL));
        assertNull(PanelStructTag.discover(null, PanelStructTag.SENTINEL));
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
        // Applying the same tagged info again changes nothing; the native value is not overwritten by the tag.
        assertFalse(tag.apply(info, true));
        assertTrue(tag.apply(info, false));
        assertEquals(3f, info.mBackgroundCornerRadius, 0f);
        assertFalse(tag.tagged());
        // A fresh info from SystemUI carries its own corner: that is what a later clear restores.
        Scalar next = new Scalar(); next.mBackgroundCornerRadius = 0f;
        tag.apply(next, true);
        tag.apply(next, false);
        assertEquals(0f, next.mBackgroundCornerRadius, 0f);
        // Off from the start: untouched.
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
