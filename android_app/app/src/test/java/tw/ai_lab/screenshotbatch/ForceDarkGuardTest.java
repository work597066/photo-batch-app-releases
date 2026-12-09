package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/** 確認主題關掉強制深色、父主題是淺色，且這項修正不綁在主題色或橫幅模組裡。 */
public class ForceDarkGuardTest {
    private static File project() {
        File here = new File(System.getProperty("user.dir"));
        return new File(here, "app/src/main/res/values/themes.xml").isFile() ? here : here.getParentFile();
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(project(), path).toPath()), StandardCharsets.UTF_8);
    }

    @Test public void valuesThemeForbidsForceDarkAndIsLight() throws Exception {
        String xml = read("app/src/main/res/values/themes.xml");
        assertLightParents(xml);
        assertTrue(xml.contains("android:forceDarkAllowed\">false"));
        assertTrue("對話框也要關掉強制深色", xml.contains("Theme.Tuzhi.Dialog")
                && xml.contains("Theme.Material.Light.Dialog.Alert"));
    }

    @Test public void valuesV31ThemeForbidsForceDarkAndIsLight() throws Exception {
        String xml = read("app/src/main/res/values-v31/themes.xml");
        assertLightParents(xml);
        assertTrue(xml.contains("android:forceDarkAllowed\">false"));
        assertTrue(xml.contains("Theme.Tuzhi.Dialog"));
    }

    @Test public void noNightResourceQualifier() {
        assertFalse(new File(project(), "app/src/main/res/values-night").exists());
    }

    @Test public void applicationRegistersGuard() throws Exception {
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("android:name=\".TuzhiApp\""));
        String app = read("app/src/main/java/tw/ai_lab/screenshotbatch/TuzhiApp.java");
        assertTrue(app.contains("ForceDarkGuard.callbacks()"));
        String guard = read("app/src/main/java/tw/ai_lab/screenshotbatch/ForceDarkGuard.java");
        assertTrue(guard.contains("setForceDarkAllowed(false)"));
        assertTrue(guard.contains("SDK_INT < 29") || guard.contains("SDK_INT >= 29"));
    }

    @Test public void guardIsSharedNotBoundToModules() throws Exception {
        String guard = ModulesFile.code(read("app/src/main/java/tw/ai_lab/screenshotbatch/ForceDarkGuard.java"));
        String app = ModulesFile.code(read("app/src/main/java/tw/ai_lab/screenshotbatch/TuzhiApp.java"));
        for (String src : new String[]{guard, app}) {
            assertFalse(src.contains("AppPalette") || src.contains("ThemeSpec") || src.contains("AppTheme"));
            assertFalse(src.contains("Banner"));
            assertFalse(src.contains("Seal"));
        }
    }

    @Test public void dialogsUseSharedLightBuilder() throws Exception {
        String main = read("app/src/main/java/tw/ai_lab/screenshotbatch/MainActivity.java");
        assertFalse("主畫面對話框應走 ForceDarkGuard.dialog", main.contains("new AlertDialog.Builder"));
        assertTrue(main.contains("ForceDarkGuard.dialog("));
        String sw = read("app/src/debug/java/tw/ai_lab/screenshotbatch/ThemeTestSwitch.java");
        assertFalse(sw.contains("new AlertDialog.Builder"));
        assertTrue(sw.contains("ForceDarkGuard.dialog("));
    }

    /** 只檢查 parent 屬性，註解裡提到這個詞不算。 */
    private static void assertLightParents(String xml) {
        Matcher m = Pattern.compile("parent=\"([^\"]+)\"").matcher(xml);
        int n = 0;
        while (m.find()) {
            n++;
            String parent = m.group(1);
            assertTrue("父主題應為淺色：" + parent, parent.contains("Light"));
            assertFalse("父主題不可為 DayNight：" + parent, parent.contains("DayNight"));
        }
        assertTrue("themes.xml 應至少有一個 parent", n > 0);
    }
}
