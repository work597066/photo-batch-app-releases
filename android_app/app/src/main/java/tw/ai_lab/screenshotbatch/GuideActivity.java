package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 使用說明頁（01 1434）：從工具面板「使用說明」打開。內容是 assets/guide.md（01 給的說明書原文，
 * 只拿掉開頭兩行「>」註記），這裡只負責排版：# 標題、## 小標、--- 分隔線、- 條列（兩格縮排的下一行接在同一條）、
 * **粗體**，其他行照原樣、原本的換行保留。用圖知現有配色。
 */
public final class GuideActivity extends Activity {
    static final String ASSET = "guide.md";
    static final String TAG_CONTENT = "guide_content";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        AppTheme.apply(this);
        getWindow().setStatusBarColor(AppPalette.PRIMARY); // 跟主畫面一樣的上下列顏色
        getWindow().setNavigationBarColor(AppPalette.PRIMARY);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(AppPalette.PAGE);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setTag(TAG_CONTENT);
        page.setPadding(dp(22), dp(24), dp(22), dp(56));
        page.setBackgroundColor(AppPalette.PAGE);
        for (Block b : parse(readAsset())) page.addView(view(b), params(b));
        scroll.addView(page);
        setContentView(scroll);
    }

    private String readAsset() {
        try (InputStream in = getAssets().open(ASSET)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return "說明暫時打不開：" + e.getMessage();
        }
    }

    /** 一塊內容：標題、小標、段落、條列、分隔線。 */
    static final class Block {
        static final int TITLE = 1, HEADING = 2, PARAGRAPH = 3, BULLET = 4, RULE = 5;
        final int kind;
        final String text;
        Block(int kind, String text) { this.kind = kind; this.text = text; }
    }

    /** 把說明書文字切成一塊一塊（不改任何字）。 */
    static List<Block> parse(String md) {
        List<Block> out = new ArrayList<>();
        StringBuilder para = null;
        int paraKind = 0;
        for (String raw : md.replace("\r\n", "\n").split("\n", -1)) {
            String line = raw.replaceAll("\\s+$", "");
            boolean continuation = paraKind == Block.BULLET && line.startsWith("  ") && !line.trim().isEmpty();
            if (para != null && !continuation && (line.isEmpty() || line.startsWith("#") || line.equals("---")
                    || line.startsWith("- ") || paraKind == Block.BULLET)) {
                out.add(new Block(paraKind, para.toString()));
                para = null;
            }
            if (line.isEmpty() || line.startsWith("> ")) continue;
            if (line.equals("---")) { out.add(new Block(Block.RULE, "")); continue; }
            if (line.startsWith("## ")) { out.add(new Block(Block.HEADING, line.substring(3))); continue; }
            if (line.startsWith("# ")) { out.add(new Block(Block.TITLE, line.substring(2))); continue; }
            if (continuation) { para.append('\n').append(line.trim()); continue; }
            if (line.startsWith("- ")) { para = new StringBuilder(line.substring(2)); paraKind = Block.BULLET; continue; }
            if (para == null) { para = new StringBuilder(line); paraKind = Block.PARAGRAPH; }
            else para.append('\n').append(line);
        }
        if (para != null) out.add(new Block(paraKind, para.toString()));
        return out;
    }

    /** **粗體** 變成粗體字，星號本身不顯示。 */
    static CharSequence styled(String text) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int i = 0;
        while (true) {
            int a = text.indexOf("**", i);
            int b = a < 0 ? -1 : text.indexOf("**", a + 2);
            if (a < 0 || b < 0) { sb.append(text.substring(i)); break; }
            sb.append(text, i, a);
            int start = sb.length();
            sb.append(text, a + 2, b);
            sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            i = b + 2;
        }
        return sb;
    }

    private View view(Block b) {
        switch (b.kind) {
            case Block.RULE: {
                View line = new View(this);
                line.setBackgroundColor(AppPalette.DIVIDER);
                return line;
            }
            case Block.TITLE: return text(b.text, 24, AppPalette.TEXT, true);
            case Block.HEADING: return text(b.text, 21, AppPalette.ACCENT, true);
            case Block.BULLET: {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                TextView dot = text("•", 17, AppPalette.ACCENT, true);
                row.addView(dot, new LinearLayout.LayoutParams(dp(20), LinearLayout.LayoutParams.WRAP_CONTENT));
                row.addView(text(b.text, 17, AppPalette.TEXT, false),
                        new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                return row;
            }
            default: return text(b.text, 17, AppPalette.TEXT, false);
        }
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(styled(value));
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setLineSpacing(0, 1.25f);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }

    private LinearLayout.LayoutParams params(Block b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                b.kind == Block.RULE ? Math.max(1, dp(1)) : LinearLayout.LayoutParams.WRAP_CONTENT);
        switch (b.kind) {
            case Block.RULE: p.topMargin = dp(26); p.bottomMargin = dp(10); break;
            case Block.HEADING: p.topMargin = dp(16); p.bottomMargin = dp(2); break;
            case Block.BULLET: p.topMargin = dp(10); break;
            case Block.PARAGRAPH: p.topMargin = dp(20); break; // 段落間距明顯大於行距，才看得出換段
            default: break;
        }
        return p;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
