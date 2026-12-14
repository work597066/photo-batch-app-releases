package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 01 1434：工具面板「使用說明」→ 說明頁；說明頁文字跟說明書原文一字不差（只去掉 # - ** 等排版記號）。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class GuideTest {
    private static void collect(View v, StringBuilder sb) {
        if (v instanceof TextView) sb.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), sb);
    }

    private static String plain(String s) { return s.replaceAll("\\s+", ""); }

    @Test public void guidePageShowsEveryLineOfTheManual() throws Exception {
        String md = new String(Files.readAllBytes(new File("src/main/assets/guide.md").toPath()), StandardCharsets.UTF_8);
        assertFalse("開頭「>」註記不放", md.contains("\n> ") || md.startsWith("> "));
        Activity a = Robolectric.buildActivity(GuideActivity.class).setup().get();
        StringBuilder sb = new StringBuilder();
        collect(a.getWindow().getDecorView().findViewWithTag(GuideActivity.TAG_CONTENT), sb);
        String shown = plain(sb.toString());
        assertFalse("畫面上不該出現 ** 記號", shown.contains("**"));
        // 原文每一行（去掉 # / - / ** / --- 記號）都要依序出現在畫面上
        int from = 0;
        for (String line : md.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.equals("---")) continue;
            t = t.replaceFirst("^#+ ", "").replaceFirst("^- ", "").replace("**", "");
            int at = shown.indexOf(plain(t), from);
            assertTrue("畫面缺這一行或順序不對：" + t, at >= 0);
            from = at + plain(t).length();
        }
        assertEquals("全文都在、沒有多出來的字", from, shown.length());
    }

    @Test public void sidePanelGuideButtonOpensGuide() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        SideDrawer drawer = new SideDrawer(a, null);
        assertEquals("使用說明", drawer.guideButton().getText().toString());
        drawer.guideButton().performClick();
        Intent started = shadowOf(a).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(GuideActivity.class.getName(), started.getComponent().getClassName());
    }
}
