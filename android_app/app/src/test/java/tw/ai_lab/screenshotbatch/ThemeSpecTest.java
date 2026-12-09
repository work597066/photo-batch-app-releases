package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class ThemeSpecTest {
    private static File project() {
        File here = new File(System.getProperty("user.dir"));
        return new File(here, "module-theme").isDirectory() ? here : here.getParentFile();
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(project(), path).toPath()), StandardCharsets.UTF_8);
    }

    private static ThemeSpec.Rules rules() throws Exception {
        return ThemeSpec.Rules.parse(read("module-theme/contrast_rules.txt"));
    }

    private static ThemeSpec theme(String key) throws Exception {
        return ThemeSpec.fromMap(ThemeSpec.parseProperties(read("module-theme/themes/" + key + ".properties")));
    }

    @Test public void rulesFileListsSameFieldsAsCode() throws Exception {
        assertEquals(Arrays.asList(ThemeSpec.FIELDS), rules().fields);
    }

    @Test public void rulesUseWcagThresholds() throws Exception {
        boolean sawText = false, sawLarge = false;
        for (ThemeSpec.Rule r : rules().checks) {
            assertTrue("規則只能是 4.5 或 3.0：" + r.label, r.minimum == 4.5 || r.minimum == 3.0);
            if (r.foreground.startsWith("text") || r.foreground.equals("onPrimary")) assertEquals(4.5, r.minimum, 0);
            if (r.minimum == 4.5) sawText = true; else sawLarge = true;
        }
        assertTrue(sawText && sawLarge);
    }

    @Test public void allThreePalettesPassContrast() throws Exception {
        for (String key : new String[]{"d1", "d2", "xmas"}) {
            List<String> problems = theme(key).problems(rules());
            assertTrue(key + " 不合格：" + problems, problems.isEmpty());
        }
    }

    @Test public void designer1KeepsFinalPrimary() throws Exception {
        assertEquals("#116087", ThemeSpec.hex(theme("d1").primary()));
    }

    @Test public void designer2PrimaryOnlyDarkenedSameHue() throws Exception {
        int original = ThemeSpec.parseColor("#1681B1");
        int fixed = theme("d2").primary();
        assertTrue("原色白字應不合格", ThemeSpec.contrast(original, 0xFFFFFFFF) < 4.5);
        assertTrue("新色白字應合格", ThemeSpec.contrast(fixed, 0xFFFFFFFF) >= 4.5);
        float[] a = hsl(original), b = hsl(fixed);
        assertEquals("色相不變", a[0], b[0], 1.0f);
        assertEquals("飽和度不變", a[1], b[1], 0.02f);
        assertTrue("只降亮度", b[2] < a[2]);
    }

    @Test public void deliberatelyBadPaletteFails() throws Exception {
        Map<String, String> bad = ThemeSpec.parseProperties(read("module-theme/themes/d1.properties"));
        bad.put("key", "bad");
        bad.put("primary", "#57BEDC");   // 淺水藍＋白字 ≈ 2.1:1
        bad.put("textMuted", "#A0A8B0"); // 淺灰小字
        List<String> problems = ThemeSpec.fromMap(bad).problems(rules());
        assertFalse("故意不合格的色票一定要被擋下", problems.isEmpty());
        assertTrue(problems.toString().contains("onPrimary"));
        assertTrue(problems.toString().contains("textMuted"));
    }

    @Test public void missingFieldIsRejectedNotFilled() throws Exception {
        for (String field : ThemeSpec.FIELDS) {
            Map<String, String> raw = new LinkedHashMap<>(ThemeSpec.parseProperties(read("module-theme/themes/xmas.properties")));
            raw.remove(field);
            try {
                ThemeSpec.fromMap(raw);
                fail("缺 " + field + " 應失敗");
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains(field));
            }
        }
    }

    @Test public void badColorFormatRejected() {
        try { ThemeSpec.parseColor("#12345"); fail(); } catch (IllegalArgumentException expected) { }
        try { ThemeSpec.parseColor("116087"); fail(); } catch (IllegalArgumentException expected) { }
    }

    @Test public void buildConfigLineRoundTrips() throws Exception {
        ThemeSpec d2 = theme("d2");
        StringBuilder line = new StringBuilder("key=d2;name=" + d2.name);
        for (String f : ThemeSpec.FIELDS) line.append(';').append(f).append('=').append(ThemeSpec.hex(d2.color(f)));
        List<ThemeSpec> all = ThemeSpec.decodeAll(line + "|" + line);
        assertEquals(2, all.size());
        for (String f : ThemeSpec.FIELDS) assertEquals(d2.color(f), all.get(0).color(f));
    }

    @Test public void knownWcagValues() {
        assertEquals(21.0, ThemeSpec.contrast(0xFF000000, 0xFFFFFFFF), 0.01);
        assertEquals(6.89, ThemeSpec.contrast(ThemeSpec.parseColor("#116087"), 0xFFFFFFFF), 0.01);
        assertEquals(4.37, ThemeSpec.contrast(ThemeSpec.parseColor("#1681B1"), 0xFFFFFFFF), 0.01);
    }

    @Test public void productionDefaultThemeIsValidKey() throws Exception {
        String theme = ModulesFile.value(read("modules.properties"), "modules.theme");
        String key = theme.equals("default") ? "d1" : theme;
        assertTrue(new File(project(), "module-theme/themes/" + key + ".properties").isFile());
    }

    @Test public void themeAndSealStayIndependent() throws Exception {
        String base = "app/src/main/java/tw/ai_lab/screenshotbatch/";
        for (String f : new String[]{"ThemeSpec.java", "AppPalette.java", "AppTheme.java"}) {
            String code = ModulesFile.code(read(base + f));
            assertFalse(f + " 不可碰點章換色", code.contains("Seal"));
            assertFalse(f + " 不可碰橫幅", code.contains("Banner"));
        }
        String debugSwitch = ModulesFile.code(read("app/src/debug/java/tw/ai_lab/screenshotbatch/ThemeTestSwitch.java"));
        assertFalse(debugSwitch.contains("Seal"));
        assertFalse(debugSwitch.contains("Banner"));
        for (String f : new String[]{"SealSpec.java", "SealDrawable.java", "SealThemeStore.java"}) {
            String code = ModulesFile.code(read(base + f));
            assertFalse(f + " 不可依賴主題色", code.contains("AppPalette") || code.contains("ThemeSpec") || code.contains("AppTheme"));
        }
    }

    private static float[] hsl(int c) {
        float r = ((c >> 16) & 0xFF) / 255f, g = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f, h, s;
        if (max == min) { h = 0; s = 0; }
        else {
            float d = max - min;
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) h = (g - b) / d + (g < b ? 6 : 0);
            else if (max == g) h = (b - r) / d + 2;
            else h = (r - g) / d + 4;
            h *= 60f;
        }
        return new float[]{h, s, l};
    }
}
