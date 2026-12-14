package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 使用說明頁（01 1900 定稿）：一條由上往下捲的長卷軸。文字在 assets/guide/text_map.json（美術交付原檔），
 * 插圖和小圖示在同一個資料夾；這裡只照定稿的順序和文字樣式排版。改字換圖只要換 assets，不用改程式。
 * 尺寸照美術 README：以 1080 寬為準，換算 dp／sp 約 ÷2.7。
 */
public final class GuideActivity extends Activity {
    static final String DIR = "guide/";
    static final String TEXT_MAP = DIR + "text_map.json";
    static final String TITLE = "圖知 使用說明";
    static final String TAG_CONTENT = "guide_content";

    // 色碼照定稿 colors.md（插圖是照這組畫的，不跟著測試版換主題色）
    private static final int PAPER = 0xFFFAF6EE, BLUE = 0xFF116087, DEEP_BLUE = 0xFF0E4F70, INK = 0xFF1F2328,
            BODY = 0xFF2E343B, GRAY = 0xFF4A5058, YELLOW = 0xFFF5C400, UNDERLINE = 0xFFB9C9D2;

    private LinearLayout page;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        AppTheme.apply(this);
        getWindow().setStatusBarColor(AppPalette.PRIMARY); // 跟主畫面一樣的上下列顏色
        getWindow().setNavigationBarColor(AppPalette.PRIMARY);
        // 上下列的位置留在捲動區外面，往下捲時字不會跑到狀態列、導覽列底下
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(AppPalette.PRIMARY);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setTag(TAG_CONTENT);
        page.setPadding(0, dp(22), 0, dp(32));
        page.setBackground(new Paper(bitmap("paper.png", 1)));
        build();
        scroll.addView(page);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                return insets;
            });
            root.requestApplyInsets();
        }
    }

    private void build() {
        addText(page, text(TITLE, 24, INK, true, 1f), 0);
        try {
            JSONArray screens = new JSONArray(read(TEXT_MAP));
            for (int i = 0; i < screens.length(); i++) {
                JSONObject screen = screens.getJSONObject(i);
                header(screen.getJSONObject("header"), i == 0 ? 16 : 48);
                JSONArray blocks = screen.getJSONArray("blocks");
                String previous = "";
                for (int j = 0; j < blocks.length(); j++) {
                    JSONObject block = blocks.getJSONObject(j);
                    previous = block(block, previous);
                }
            }
        } catch (IOException | JSONException e) {
            addText(page, text("說明暫時打不開：" + e.getMessage(), 15, BODY, false, 1.2f), 16);
        }
        Button back = new Button(this);
        back.setText("返回");
        // 樣式跟設定頁的「返回」一樣
        back.setTextColor(AppPalette.ACCENT);
        back.setBackgroundTintList(ColorStateList.valueOf(AppPalette.PANEL_ALT));
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(20), dp(32), dp(20), 0);
        page.addView(back, p);
    }

    /** 每屏頁首：章圖示＋小標＋標題＋一條短藍線。封面沒有圖示。 */
    private void header(JSONObject header, int topDp) {
        LinearLayout row = row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (!header.isNull("icon")) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(68), dp(68));
            p.rightMargin = dp(10);
            row.addView(icon(header.optString("icon")), p);
        }
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView kicker = text(header.optString("kicker"), 13.3f, BLUE, true, 1f);
        kicker.setLetterSpacing(0.16f);
        words.addView(kicker);
        words.addView(text(header.optString("title"), 29.6f, INK, true, 1f));
        View line = new View(this);
        line.setBackgroundColor(BLUE);
        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(dp(44), dp(2));
        lineParams.topMargin = dp(4);
        words.addView(line, lineParams);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        addText(page, row, topDp);
    }

    /** 一個區塊：插圖或一段文字。回傳這塊的角色，用來決定下一塊的間距。 */
    private String block(JSONObject b, String previous) throws JSONException {
        if ("illustration".equals(b.getString("type"))) {
            ImageView image = new ImageView(this);
            // 打包用的檔名不放中文：屏NN_… 在 assets 裡叫 sNN_…
            image.setImageBitmap(bitmap(b.getString("file").replace('屏', 's'), 1));
            image.setAdjustViewBounds(true);
            image.setContentDescription(b.optString("alt"));
            image.setTag(b.getString("file"));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); // 插圖貼齊左右
            p.topMargin = dp(14);
            page.addView(image, p);
            return "illustration";
        }
        String role = b.getString("role");
        String value = b.getString("text");
        switch (role) {
            case "lead": addText(page, text(value, 16.3f, INK, true, 1.1f), 16); break;
            case "step": addText(page, numbered(b, text(value, 14.8f, INK, false, 1.15f), 25), 12); break;
            case "caption": {
                TextView v = text(value, 13.3f, INK, true, 1.1f);
                addText(page, b.has("n") ? numbered(b, v, 21) : v, 10);
                break;
            }
            case "legend": addText(page, marked(b.optString("n"), INK, text(value, 13.3f, INK, false, 1.08f)), 10); break;
            case "question": addText(page, marked(b.optString("marker"), GRAY, text(value, 18.5f, INK, true, 1.05f)), 18); break;
            case "answer": addText(page, marked(b.optString("marker"), GRAY, text(value, 14.8f, BODY, false, 1.18f)), 8); break;
            case "end": addText(page, text(value, 14.8f, DEEP_BLUE, true, 1.1f), 20); break;
            case "note": addText(page, note(b), 14); break;
            case "toc": {
                LinearLayout row = row();
                row.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(31), dp(31));
                p.rightMargin = dp(8);
                row.addView(icon(b.getString("icon")), p);
                row.addView(text(value, 13.3f, INK, true, 1f));
                addText(page, row, 6);
                break;
            }
            default: addText(page, text(value, 14.8f, BODY, false, 1.18f), "illustration".equals(previous) ? 14 : 10);
        }
        return role;
    }

    private View numbered(JSONObject b, TextView value, int boxDp) {
        TextView number = text(String.valueOf(b.opt("n")), boxDp > 22 ? 15 : 13, 0xFFFFFFFF, true, 1f);
        number.setGravity(Gravity.CENTER);
        number.setBackground(new NumberBox());
        LinearLayout row = row();
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(boxDp), dp(boxDp));
        p.rightMargin = dp(9);
        row.addView(number, p);
        row.addView(value, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    /** 左邊一個記號（①～⑤、問、答）＋右邊文字。 */
    private View marked(String mark, int color, TextView value) {
        LinearLayout row = row();
        row.setBaselineAligned(true);
        TextView m = text(mark, 14.8f, color, false, 1f);
        row.addView(m, new LinearLayout.LayoutParams(dp(28), -2));
        row.addView(value, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    /** 提示框：左邊圖示，右邊粗體小標＋內文，虛線框。 */
    private View note(JSONObject b) throws JSONException {
        LinearLayout box = row();
        box.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xB3FFFFFF);
        bg.setCornerRadius(dp(11));
        bg.setStroke(Math.max(1, dp(1)), UNDERLINE, dp(4), dp(3));
        box.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(21), dp(21));
        p.rightMargin = dp(8);
        box.addView(icon(b.getString("icon")), p);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(b.getString("head"), 14.8f, DEEP_BLUE, true, 1f));
        words.addView(text(b.getString("text"), 14f, INK, false, 1.1f));
        box.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
        return box;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    /** 文字區塊左右內距 64px。 */
    private void addText(LinearLayout parent, View view, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2);
        p.setMargins(dp(24), dp(topDp), dp(24), 0);
        parent.addView(view, p);
    }

    private ImageView icon(String name) {
        ImageView image = new ImageView(this);
        image.setImageBitmap(bitmap(name + ".png", 2));
        return image;
    }

    private TextView text(String value, float sp, int color, boolean bold, float spacing) {
        TextView v = new QuoteTextView(this);
        v.setText(quoted(value));
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setLineSpacing(0, spacing);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }

    /** 「」包起來的是畫面按鈕或欄位名稱：粗體深藍、底下一條淡藍線。 */
    static final class Quote extends ForegroundColorSpan {
        Quote() { super(DEEP_BLUE); }
    }

    static CharSequence quoted(String value) {
        SpannableString s = new SpannableString(value);
        for (int a = value.indexOf('「'); a >= 0; a = value.indexOf('「', a + 1)) {
            int b = value.indexOf('」', a);
            if (b < 0) break;
            s.setSpan(new Quote(), a, b + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new StyleSpan(Typeface.BOLD), a, b + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    private final class QuoteTextView extends TextView {
        private final Paint paint = new Paint();
        QuoteTextView(Context context) { super(context); paint.setColor(UNDERLINE); }

        @Override protected void onDraw(Canvas canvas) {
            Layout layout = getLayout();
            CharSequence value = getText();
            if (layout != null && value instanceof Spanned) {
                Spanned s = (Spanned) value;
                for (Quote q : s.getSpans(0, s.length(), Quote.class)) {
                    int start = s.getSpanStart(q), end = s.getSpanEnd(q);
                    for (int line = layout.getLineForOffset(start); line <= layout.getLineForOffset(end - 1); line++) {
                        int from = Math.max(start, layout.getLineStart(line));
                        float left = layout.getPrimaryHorizontal(from);
                        float right = end >= layout.getLineEnd(line) ? layout.getLineRight(line) : layout.getPrimaryHorizontal(end);
                        float y = getTotalPaddingTop() + layout.getLineBaseline(line) + dp(4);
                        canvas.drawRect(getTotalPaddingLeft() + left, y, getTotalPaddingLeft() + right, y + dp(1.5f), paint);
                    }
                }
            }
            super.onDraw(canvas);
        }
    }

    /** 編號點：藍底圓角，右上一個黃色小角。 */
    private final class NumberBox extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(Canvas canvas) {
            RectF r = new RectF(getBounds());
            paint.setColor(BLUE);
            canvas.drawRoundRect(r, dp(3), dp(3), paint);
            float c = r.width() * 0.3f;
            Path corner = new Path();
            corner.moveTo(r.right - c, r.top);
            corner.lineTo(r.right, r.top);
            corner.lineTo(r.right, r.top + c);
            corner.close();
            paint.setColor(YELLOW);
            canvas.drawPath(corner, paint);
        }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 紙紋背景：依畫面寬度縮放，往下重複鋪。 */
    private static final class Paper extends Drawable {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Bitmap tile;
        Paper(Bitmap tile) { this.tile = tile; }
        @Override public void draw(Canvas canvas) {
            canvas.drawColor(PAPER);
            if (tile == null) return;
            BitmapShader shader = new BitmapShader(tile, Shader.TileMode.CLAMP, Shader.TileMode.REPEAT);
            Matrix m = new Matrix();
            float scale = getBounds().width() / (float) tile.getWidth();
            m.setScale(scale, scale);
            shader.setLocalMatrix(m);
            paint.setShader(shader);
            canvas.drawRect(getBounds(), paint);
        }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    private Bitmap bitmap(String name, int sample) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        try (InputStream in = getAssets().open(DIR + name)) {
            return BitmapFactory.decodeStream(in, null, options);
        } catch (IOException e) {
            return null; // 缺一張圖不擋整頁
        }
    }

    private String read(String asset) throws IOException {
        try (InputStream in = getAssets().open(asset)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
