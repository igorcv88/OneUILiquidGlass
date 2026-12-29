package io.github.igorcv88.oneuiliquidglass.glass;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShadeBrightEdgeTest {
    private final ShadePerceptualPolicy.Model model =
            new ShadePerceptualPolicy.Model(true, 0x14ffffff, 0x14ffffff, .55f, .45f, .24f, .25f);
    private final Material light = new Material(0x2effffff, true, true);
    private ShadePerceptualPolicy.Sample sample(float mean, float p90) {
        return new ShadePerceptualPolicy.Sample(1, mean, p90, mean, mean, mean);
    }

    @Test public void preservesDarkAndMiddleAndEasesIntoBrightOptics() {
        assertEquals(0f, ShadePerceptualPolicy.brightEdge(.25f, .55f), 0f);
        assertEquals("the approved colourful wallpaper", 0f, ShadePerceptualPolicy.brightEdge(.40f, .55f), 0f);
        float moderate = ShadePerceptualPolicy.brightEdge(.50f, .55f);
        assertTrue(moderate > 0f && moderate < 1f);
        assertTrue(ShadePerceptualPolicy.brightEdge(.52f, .55f) > moderate);
        assertEquals("a uniform orange", 1f, ShadePerceptualPolicy.brightEdge(.554f, .55f), 0f);
        assertEquals(1f, ShadePerceptualPolicy.brightEdge(1f, .55f), 0f);
    }

    /** The line's light is scaled into the room each channel has, not cut at a ceiling (a wide plateau). */
    @Test public void theBrightLineIsScaledNotCut() {
        assertFalse(LiquidGlassShader.SOURCE.contains("min(float3(optics.rgb), margin"));
        assertTrue(LiquidGlassShader.SOURCE.contains("float3(optics.rgb) * margin * 0.90"));
    }

    @Test public void whiteAndRecordedModerateLightKeepDarkInkWithMinimumVeil() {
        for (ShadePerceptualPolicy.Sample sample : new ShadePerceptualPolicy.Sample[]{
                sample(.557f, .779f), sample(.567f, .728f), sample(1f, 1f)}) {
            Material selected = ShadePerceptualPolicy.initial(sample, light, model);
            assertTrue(selected.swap);
            assertEquals(0, selected.veil >>> 24);
            assertTrue(ShadePerceptualPolicy.predictedLuma(sample, selected, model, 0f) >= .45f);
        }
    }
}
