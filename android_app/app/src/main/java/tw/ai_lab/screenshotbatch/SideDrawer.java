package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collections;

/**
 * 右邊常駐小把手＋滑出的小面板（themetest7，給 99 實機試）。
 * 疊在主畫面「外面」（不在 ScrollView 裡），所以不管主畫面怎麼捲，把手都留在原位。
 * 小米的邊緣滑動是「返回」：把手離邊緣內縮 6dp，主要操作是「點一下」；拉一下（往左拖）是加分，
 * 並向系統申請把手範圍不當作返回手勢（API 29 以上）。收起：點把手、點面板外、按「收起」、按返回鍵。
 * 沒有 Android 以外的依賴，面板內容：「合併相簿」、「使用說明」兩個按鈕。
 */
final class SideDrawer extends FrameLayout {
    static final String HANDLE_DESCRIPTION = "開啟工具面板";
    static final String MERGE_LABEL = "合併相簿";
    static final String GUIDE_LABEL = "使用說明";
    static final String MERGE_HINT = "把多個圖知 ZIP 合成一本。";

    // 面板色碼照美術定稿（01 1955）；藍色跟著主題色（預設就是 #116087）
    private static final int PAPER = 0xFFFAF6EE, PAPER_LINE = 0xFFDDD5C6, CARD_WHITE = 0xFFFFFCF8,
            INK = 0xFF1F2328, GRAY = 0xFF4A5058, PALE_BLUE = 0xFFE1EDF3, PALE_BLUE_PRESSED = 0xFFD3E3EC,
            DEEP_BLUE = 0xFF0E4F70, YELLOW = 0xFFF5C400;
    static final int SCRIM = 0x731F2328; // 45%

    private final View handle;
    private final View scrim;
    private final LinearLayout panel;
    private final Button mergeButton;
    private final Button guideButton;
    private final float density;
    private boolean open;

    SideDrawer(Context context, Runnable onMerge) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClipChildren(false);

        // 面板外的透明層：點它就收起。收起時隱藏，不擋底下的畫面。
        scrim = new View(context);
        scrim.setBackgroundColor(SCRIM);
        scrim.setVisibility(GONE);
        scrim.setContentDescription("收起工具面板");
        scrim.setOnClickListener(v -> close());
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 把手：右邊緣、垂直置中。
        TextView h = new TextView(context);
        h.setText("‹");
        h.setTextSize(24);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextColor(AppPalette.ON_PRIMARY);
        h.setGravity(Gravity.CENTER);
        h.setContentDescription(HANDLE_DESCRIPTION);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor((AppPalette.PRIMARY & 0x00FFFFFF) | 0xE6000000);
        pill.setCornerRadius(dp(14));
        h.setBackground(pill);
        h.setElevation(dp(4));
        handle = h;
        LayoutParams hp = new LayoutParams(dp(30), dp(84), Gravity.END | Gravity.CENTER_VERTICAL);
        hp.rightMargin = dp(6);
        addView(handle, hp);
        attachHandleTouch();

        // 面板（01 1955 定稿）：紙色圓角卡片，平時藏在右邊外面。
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(20), dp(20), dp(24));
        GradientDrawable card = rounded(PAPER, 24);
        card.setStroke(Math.max(1, dp(1)), PAPER_LINE);
        panel.setBackground(card);
        panel.setElevation(dp(12));
        panel.setClickable(true); // 點到面板本身不要穿透到「收起」層
        panel.setVisibility(INVISIBLE);
        panel.setClipToPadding(false);
        panel.setClipChildren(false);

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipToPadding(false);
        head.setClipChildren(false);
        LinearLayout titleColumn = new LinearLayout(context);
        titleColumn.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setText("工具");
        title.setTextColor(INK);
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(1f / 28);
        title.setIncludeFontPadding(false);
        titleColumn.addView(title);
        View line = new View(context); // 標題下的黃色短線，只是裝飾
        line.setBackground(rounded(YELLOW, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(4));
        lp.topMargin = dp(6);
        titleColumn.addView(line, lp);
        head.addView(titleColumn, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        Button close = flatButton(context, "收起", 20, AppPalette.ACCENT);
        close.setBackground(pressable(rounded(PALE_BLUE, 28), rounded(PALE_BLUE_PRESSED, 28)));
        close.setMinimumWidth(dp(88));
        close.setMinWidth(dp(88));
        close.setPadding(dp(12), 0, dp(12), 0);
        close.setCompoundDrawables(null, null, icon(context, R.drawable.ic_tool_chevron, 20, AppPalette.ACCENT), null);
        close.setCompoundDrawablePadding(dp(4));
        close.setContentDescription("收起工具面板");
        close.setOnClickListener(v -> close());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(56));
        cp.rightMargin = -dp(8); // 膠囊往右突出一點，文字看起來和左邊內距對稱
        head.addView(close, cp);
        panel.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(56)));

        mergeButton = entry(context, MERGE_LABEL, AppPalette.ON_PRIMARY, R.drawable.ic_tool_merge,
                0x29FFFFFF, AppPalette.ON_PRIMARY);
        mergeButton.setBackground(pressable(rounded(AppPalette.PRIMARY, 20), rounded(DEEP_BLUE, 20)));
        mergeButton.setElevation(dp(3));
        mergeButton.setOnClickListener(v -> {
            close();
            if (onMerge != null) onMerge.run();
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(80));
        bp.topMargin = dp(20);
        panel.addView(mergeButton, bp);

        TextView hint = new TextView(context);
        hint.setText(MERGE_HINT);
        hint.setTextColor(GRAY);
        hint.setTextSize(18);
        hint.setGravity(Gravity.CENTER_VERTICAL);
        hint.setCompoundDrawables(icon(context, R.drawable.ic_tool_info, 18, AppPalette.ACCENT), null, null, null);
        hint.setCompoundDrawablePadding(dp(6));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(12);
        tp.leftMargin = dp(4);
        tp.rightMargin = -dp(8);
        panel.addView(hint, tp);

        // 01 1434：「合併相簿」下面是「使用說明」（次要樣式：白底藍框）。
        guideButton = entry(context, GUIDE_LABEL, AppPalette.ACCENT, R.drawable.ic_tool_guide,
                PALE_BLUE, AppPalette.ACCENT);
        GradientDrawable normal = rounded(CARD_WHITE, 20), pressed = rounded(PALE_BLUE, 20);
        normal.setStroke(dp(2), AppPalette.ACCENT);
        pressed.setStroke(dp(2), AppPalette.ACCENT);
        guideButton.setBackground(pressable(normal, pressed));
        guideButton.setOnClickListener(v -> {
            close();
            context.startActivity(new android.content.Intent(context, GuideActivity.class));
        });
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(80));
        gp.topMargin = dp(24);
        panel.addView(guideButton, gp);

        // 寬在 onMeasure 依螢幕決定；高依內容；上下和把手一樣置中。
        LayoutParams pp = new LayoutParams(dp(280), LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
        pp.rightMargin = dp(PANEL_RIGHT_MARGIN_DP);
        addView(panel, pp);
        panel.setTranslationX(hiddenOffset());

        addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> excludeFromBackGesture());
    }

    private Button flatButton(Context context, String label, float sp, int color) {
        Button b = new Button(context);
        b.setText(label);
        b.setTextSize(sp);
        b.setTextColor(color);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    /** 面板的大按鈕：左邊圓底圖示、文字靠左、右邊 ›。 */
    private Button entry(Context context, String label, int color, int iconRes, int circle, int iconColor) {
        Button b = flatButton(context, label, 24, color);
        b.setLetterSpacing(1f / 24);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(16), 0, dp(16), 0);
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(circle);
        LayerDrawable badge = new LayerDrawable(new Drawable[]{oval, icon(context, iconRes, 28, iconColor)});
        badge.setLayerInset(1, dp(10), dp(10), dp(10), dp(10));
        badge.setBounds(0, 0, dp(48), dp(48));
        b.setCompoundDrawables(badge, null, icon(context, R.drawable.ic_tool_chevron, 20, color), null);
        b.setCompoundDrawablePadding(dp(12));
        return b;
    }

    private Drawable icon(Context context, int res, int sizeDp, int color) {
        Drawable d = context.getDrawable(res).mutate();
        d.setTintList(ColorStateList.valueOf(color));
        d.setBounds(0, 0, dp(sizeDp), dp(sizeDp));
        return d;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private static Drawable pressable(Drawable normal, Drawable pressed) {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, pressed);
        d.addState(new int[0], normal);
        return d;
    }

    /** 打開面板時，上下系統列跟畫面一樣壓暗；收起還原。 */
    private void dimSystemBars(boolean dim) {
        if (!(getContext() instanceof Activity)) return;
        int base = AppPalette.PRIMARY, color = base;
        if (dim) {
            float a = (SCRIM >>> 24) / 255f;
            color = 0xFF000000;
            for (int shift = 0; shift <= 16; shift += 8)
                color |= Math.round(((base >> shift) & 0xFF) * (1 - a) + ((SCRIM >> shift) & 0xFF) * a) << shift;
        }
        ((Activity) getContext()).getWindow().setStatusBarColor(color);
        ((Activity) getContext()).getWindow().setNavigationBarColor(color);
    }

    /** 遮罩蓋住整個畫面，包含避開系統列用的內距。 */
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        scrim.layout(0, 0, r - l, b - t);
    }

    boolean isOpen() { return open; }
    View handleView() { return handle; }
    View scrimView() { return scrim; }
    View panelView() { return panel; }
    Button mergeButton() { return mergeButton; }
    Button guideButton() { return guideButton; }

    void open() {
        if (open) return;
        open = true;
        scrim.setVisibility(VISIBLE);
        dimSystemBars(true);
        panel.setVisibility(VISIBLE);
        handle.animate().alpha(0f).setDuration(120).start();
        handle.setClickable(false);
        panel.animate().translationX(0f).setDuration(180).start();
    }

    void close() {
        if (!open) return;
        open = false;
        scrim.setVisibility(GONE);
        dimSystemBars(false);
        handle.setClickable(true);
        handle.animate().alpha(1f).setDuration(120).start();
        panel.animate().translationX(hiddenOffset()).setDuration(160).withEndAction(() -> {
            if (!open) panel.setVisibility(INVISIBLE);
        }).start();
    }

    void toggle() { if (open) close(); else open(); }

    static final float PANEL_WIDTH_FRACTION = 0.78f;
    static final int PANEL_MIN_WIDTH_DP = 272, PANEL_MAX_WIDTH_DP = 320;
    private static final int PANEL_RIGHT_MARGIN_DP = 12;

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int screen = MeasureSpec.getSize(widthSpec);
        if (screen > 0) {
            LayoutParams pp = (LayoutParams) panel.getLayoutParams();
            int width = Math.max(dp(PANEL_MIN_WIDTH_DP), Math.min(dp(PANEL_MAX_WIDTH_DP), Math.round(screen * PANEL_WIDTH_FRACTION)));
            if (pp.width != width) {
                pp.width = width;
                panel.setLayoutParams(pp);
                if (!open) panel.setTranslationX(hiddenOffset());
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private float hiddenOffset() {
        int width = panel.getLayoutParams() == null ? dp(280) : panel.getLayoutParams().width;
        return width + dp(PANEL_RIGHT_MARGIN_DP + 24);
    }

    private int dp(float v) { return Math.round(v * density); }

    /** 點一下＝開；往左拉超過一小段＝開（拉的起點在把手上）。 */
    private void attachHandleTouch() {
        final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        handle.setOnTouchListener(new OnTouchListener() {
            float downX;
            boolean pulled;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        pulled = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!pulled && downX - e.getRawX() > Math.max(slop, dp(24))) {
                            pulled = true;
                            open();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!pulled && Math.abs(downX - e.getRawX()) <= Math.max(slop, dp(24))) {
                            toggle();
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
        handle.setOnClickListener(v -> toggle()); // 無障礙服務「點兩下」走這裡；一般觸控由上面的 OnTouchListener 處理
    }

    /** 小米等手機邊緣滑動＝返回：請系統不要把把手與面板範圍當返回手勢（API 29 以上；系統可能忽略）。 */
    private void excludeFromBackGesture() {
        if (Build.VERSION.SDK_INT < 29) return;
        handle.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, handle.getWidth(), handle.getHeight())));
        panel.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, panel.getWidth(), panel.getHeight())));
    }
}
