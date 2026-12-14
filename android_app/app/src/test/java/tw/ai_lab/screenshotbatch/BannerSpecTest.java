package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

public class BannerSpecTest {
    private static File project() {
        File here = new File(System.getProperty("user.dir"));
        return new File(here, "modules.properties").isFile() ? here : here.getParentFile();
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(project(), path).toPath()), StandardCharsets.UTF_8);
    }

    @Test public void bannerDefaultsOffInWorkOrder() throws Exception {
        assertEquals("off", ModulesFile.value(read("modules.properties"), "modules.banner"));
    }

    @Test public void buildScriptDefaultIsOff() throws Exception {
        assertTrue(read("app/build.gradle").contains("moduleEnabled(\"modules.banner\", \"off\")"));
    }

    @Test public void showsOnlyWhenSwitchOnAndImagePresent() {
        assertFalse(BannerSpec.shouldShow(false, true));
        assertFalse("缺圖＝關閉", BannerSpec.shouldShow(true, false));
        assertFalse(BannerSpec.shouldShow(false, false));
        assertTrue(BannerSpec.shouldShow(true, true));
    }

    @Test public void fixedHeightAndAssetPath() {
        assertEquals(120, BannerSpec.HEIGHT_DP);
        assertEquals("banner/banner.png", BannerSpec.ASSET_PATH);
        assertFalse("沒設定圖就不帶任何橫幅（01 1955）",
                new File(project(), "module-banner/assets/" + BannerSpec.ASSET_PATH).isFile());
    }

    @Test public void sampleSizeNeverUpscalesOrOvershrinks() {
        assertEquals(1, BannerSpec.sampleSize(1080, 360, 1080, 330));
        assertEquals(4, BannerSpec.sampleSize(4320, 1440, 1080, 330)); // 縮到剛好 1080 寬
        assertEquals(2, BannerSpec.sampleSize(2400, 800, 1080, 330));
        assertEquals(1, BannerSpec.sampleSize(0, 0, 1080, 330));
    }

    @Test public void bannerDoesNotTouchThemeOrSeal() throws Exception {
        String base = "app/src/main/java/tw/ai_lab/screenshotbatch/";
        for (String f : new String[]{"BannerSpec.java", "BannerSlot.java"}) {
            String code = ModulesFile.code(read(base + f));
            assertFalse(f, code.contains("AppPalette") || code.contains("ThemeSpec") || code.contains("AppTheme"));
            assertFalse(f, code.contains("Seal"));
            assertFalse("橫幅不可開網址：" + f, code.contains("ACTION_VIEW") || code.contains("setOnClickListener"));
        }
    }

    @Test public void mainLayoutNumbersUnchanged() throws Exception {
        String main = read("app/src/main/java/tw/ai_lab/screenshotbatch/MainActivity.java");
        assertTrue(main.contains("Math.max(360, Math.min(680, Math.round(screenHeightDp * 0.60f)))"));
        assertTrue(main.contains("namesParams.height = dp(280);"));
        String lock = main.substring(main.indexOf("private void toggleOuterScrollLock()"));
        lock = lock.substring(0, lock.indexOf("private void applyLockButtonState()"));
        assertFalse("鎖外層不可自動捲動", lock.contains("scrollTo"));
    }
}
