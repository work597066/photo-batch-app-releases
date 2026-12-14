package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** 工具面板「使用說明」→ 說明頁；文字照 01 1900 定稿的 text_map.json 一字不差、順序一致。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class GuideTest {
    private static void collect(View v, StringBuilder sb) {
        if (v instanceof TextView) sb.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), sb);
    }

    private static String plain(String s) { return s.replaceAll("\\s+", ""); }

    private static View content(Activity a) {
        return a.getWindow().getDecorView().findViewWithTag(GuideActivity.TAG_CONTENT);
    }

    @Test public void guidePageShowsEveryTextOfTheFinalDraftInOrder() throws Exception {
        JSONArray screens = new JSONArray(new String(Files.readAllBytes(
                new File("src/main/assets/" + GuideActivity.TEXT_MAP).toPath()), StandardCharsets.UTF_8));
        Activity a = Robolectric.buildActivity(GuideActivity.class).setup().get();
        StringBuilder sb = new StringBuilder();
        collect(content(a), sb);
        List<String> expected = new ArrayList<>();
        expected.add(GuideActivity.TITLE);
        int pictures = 0;
        for (int i = 0; i < screens.length(); i++) {
            JSONObject header = screens.getJSONObject(i).getJSONObject("header");
            expected.add(header.getString("kicker"));
            expected.add(header.getString("title"));
            JSONArray blocks = screens.getJSONObject(i).getJSONArray("blocks");
            for (int j = 0; j < blocks.length(); j++) {
                JSONObject b = blocks.getJSONObject(j);
                if (b.getString("type").equals("illustration")) {
                    ImageView image = content(a).findViewWithTag(b.getString("file"));
                    assertNotNull("插圖打不開：" + b.getString("file"), image.getDrawable());
                    assertNotNull("解不開：" + b.getString("file"), ((BitmapDrawable) image.getDrawable()).getBitmap());
                    pictures++;
                    continue;
                }
                for (String key : new String[]{"n", "marker", "head", "text"})
                    if (b.has(key)) expected.add(b.getString(key));
            }
        }
        expected.add("返回");
        assertEquals(25, pictures);
        String shown = plain(sb.toString());
        int from = 0;
        for (String t : expected) {
            int at = shown.indexOf(plain(t), from);
            assertTrue("畫面缺這段或順序不對：" + t, at >= 0);
            from = at + plain(t).length();
        }
        assertEquals("沒有多出來的字", from, shown.length());
    }

    @Test public void backButtonAtTheEndClosesGuide() {
        Activity a = Robolectric.buildActivity(GuideActivity.class).setup().get();
        ViewGroup page = (ViewGroup) content(a);
        Button back = (Button) page.getChildAt(page.getChildCount() - 1);
        assertEquals("返回", back.getText().toString());
        back.performClick();
        assertTrue(a.isFinishing());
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
