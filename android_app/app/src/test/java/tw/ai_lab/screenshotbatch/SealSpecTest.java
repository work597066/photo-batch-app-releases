package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SealSpecTest {
    private static double lin(int c) {
        double v = c / 255.0;
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }
    private static double lum(int argb) {
        return 0.2126 * lin((argb >> 16) & 0xFF) + 0.7152 * lin((argb >> 8) & 0xFF) + 0.0722 * lin(argb & 0xFF);
    }
    static double contrast(int a, int b) {
        double l1 = lum(a), l2 = lum(b);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    @Test public void fiveThemesMatchSpec() {
        assertEquals(5, SealSpec.THEMES.length);
        String[] plates = {"116087", "F5C400", "2C3A4A", "18623F", "9E3224"};
        for (int i = 0; i < 5; i++) {
            assertEquals(plates[i], String.format("%06X", SealSpec.THEMES[i].plate & 0xFFFFFF));
        }
        SealSpec.Theme yellow = SealSpec.theme("yellow");
        assertEquals(0xFF1F1B00, yellow.glyph);
        assertEquals(0xFF1F1B00, yellow.tab);
        assertEquals("blue", SealSpec.theme("unknown").key);
    }

    @Test public void glyphContrastAtLeastAaOnEveryPlate() {
        double[] expected = {6.89, 10.52, 10.91, 7.35, 7.15};
        for (int i = 0; i < 5; i++) {
            SealSpec.Theme t = SealSpec.THEMES[i];
            double c = contrast(t.glyph, t.plate);
            assertTrue(t.key + " " + c, c >= 4.5);
            assertEquals(t.key, expected[i], c, 0.01);
            assertTrue(t.key + " chip", contrast(t.tab, t.plate) >= 3.0);
        }
        // 白字不能出現在黃底
        assertTrue(contrast(0xFFFFFFFF, SealSpec.YELLOW) < 2.0);
    }

    @Test public void variantsBySize() {
        assertEquals(SealSpec.Variant.FULL, SealSpec.variantForDp(48));
        assertEquals(SealSpec.Variant.SMALL, SealSpec.variantForDp(36));
        assertEquals(SealSpec.Variant.MICRO, SealSpec.variantForDp(24));
        assertEquals(SealSpec.Variant.MICRO, SealSpec.variantForDp(14));
        assertEquals(4 + 7, SealSpec.carveRects(SealSpec.Variant.FULL).size());
        assertEquals(4 + 1, SealSpec.carveRects(SealSpec.Variant.MICRO).size());
    }

    @Test public void footerPlanDropsInOrder() {
        SealSpec.FooterPlan wide = SealSpec.planFooter(594, 30, 110, 24);
        assertTrue(wide.showSeal && wide.showLabel && wide.showPage && !wide.compactPage);
        SealSpec.FooterPlan mid = SealSpec.planFooter(180, 30, 110, 24);
        assertFalse(mid.showLabel);
        assertTrue(mid.showPage && !mid.compactPage);
        SealSpec.FooterPlan narrow = SealSpec.planFooter(90, 30, 110, 24);
        assertTrue(narrow.compactPage && narrow.showPage && narrow.showSeal);
        SealSpec.FooterPlan tiny = SealSpec.planFooter(50, 30, 110, 24);
        assertTrue(tiny.showSeal);
        assertFalse(tiny.showPage || tiny.showLabel);
    }
}
