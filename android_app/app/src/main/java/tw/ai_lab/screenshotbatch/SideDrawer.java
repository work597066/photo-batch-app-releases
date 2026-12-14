package tw.ai_lab.screenshotbatch;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
        scrim.setBackgroundColor(0x33000000);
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

        // 面板：寬 230dp，平時藏在右邊外面。
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(16), dp(20), dp(20));
        panel.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable card = new GradientDrawable();
        card.setColor(AppPalette.CARD);
        card.setCornerRadius(dp(16));
        card.setStroke(Math.max(1, dp(1)), AppPalette.DIVIDER);
        panel.setBackground(card);
        panel.setElevation(dp(8));
        panel.setClickable(true); // 點到面板本身不要穿透到「收起」層
        panel.setVisibility(INVISIBLE);

        LinearLayout head = new LinearLayout(context);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(context);
        title.setText("工具");
        title.setTextColor(AppPalette.TEXT);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        Button close = new Button(context);
        close.setText("收起 ›");
        close.setTextSize(18);
        close.setTextColor(AppPalette.ACCENT);
        close.setAllCaps(false);
        close.setBackground(null);
        close.setMinWidth(0);
        close.setMinHeight(0);
        close.setPadding(dp(12), dp(8), dp(4), dp(8));
        close.setContentDescription("收起工具面板");
        close.setOnClickListener(v -> close());
        head.addView(close, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(52)));
        panel.addView(head, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        mergeButton = new Button(context);
        mergeButton.setText(MERGE_LABEL);
        mergeButton.setTextSize(24);
        mergeButton.setTextColor(AppPalette.ON_PRIMARY);
        mergeButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(AppPalette.PRIMARY));
        mergeButton.setOnClickListener(v -> {
            close();
            if (onMerge != null) onMerge.run();
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(84));
        bp.topMargin = dp(16);
        panel.addView(mergeButton, bp);

        TextView hint = new TextView(context);
        hint.setText("把多個圖知 ZIP 合成一本；原本的 ZIP 不會被改動。");
        hint.setTextColor(AppPalette.TEXT_MUTED);
        hint.setTextSize(17);
        hint.setPadding(0, dp(16), 0, 0);
        panel.addView(hint, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        // 01 1434：「合併相簿」下面加「使用說明」，樣式照面板現有按鈕，按下打開說明頁。
        guideButton = new Button(context);
        guideButton.setText(GUIDE_LABEL);
        guideButton.setTextSize(24);
        guideButton.setTextColor(AppPalette.ON_PRIMARY);
        guideButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(AppPalette.PRIMARY));
        guideButton.setOnClickListener(v -> {
            close();
            context.startActivity(new android.content.Intent(context, GuideActivity.class));
        });
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(84));
        gp.topMargin = dp(16);
        panel.addView(guideButton, gp);

        // 大小在 onMeasure 依螢幕決定：寬約 55%、高約 40%，上緣對齊版本號那一行（約 31% 處）。
        LayoutParams pp = new LayoutParams(dp(260), dp(300), Gravity.END | Gravity.TOP);
        pp.rightMargin = dp(PANEL_RIGHT_MARGIN_DP);
        addView(panel, pp);
        panel.setTranslationX(hiddenOffset());

        addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> excludeFromBackGesture());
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
        panel.setVisibility(VISIBLE);
        handle.animate().alpha(0f).setDuration(120).start();
        handle.setClickable(false);
        panel.animate().translationX(0f).setDuration(180).start();
    }

    void close() {
        if (!open) return;
        open = false;
        scrim.setVisibility(GONE);
        handle.setClickable(true);
        handle.animate().alpha(1f).setDuration(120).start();
        panel.animate().translationX(hiddenOffset()).setDuration(160).withEndAction(() -> {
            if (!open) panel.setVisibility(INVISIBLE);
        }).start();
    }

    void toggle() { if (open) close(); else open(); }

    static final float PANEL_WIDTH_FRACTION = 0.55f;
    static final float PANEL_HEIGHT_FRACTION = 0.40f;
    static final float PANEL_TOP_FRACTION = 0.31f;
    private static final int PANEL_RIGHT_MARGIN_DP = 12;

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int h = MeasureSpec.getSize(heightSpec);
        if (w > 0 && h > 0) {
            LayoutParams pp = (LayoutParams) panel.getLayoutParams();
            int width = Math.round(w * PANEL_WIDTH_FRACTION);
            int top = Math.max(0, Math.round(h * PANEL_TOP_FRACTION) - getPaddingTop());
            // 至少約 40% 高；內容（themetest17 多了「使用說明」）放不下就長高到剛好放下，但不超出螢幕底。
            panel.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int height = Math.min(Math.max(Math.round(h * PANEL_HEIGHT_FRACTION), panel.getMeasuredHeight()),
                    Math.max(0, h - top - getPaddingTop() - dp(PANEL_RIGHT_MARGIN_DP)));
            if (pp.width != width || pp.height != height || pp.topMargin != top) {
                pp.width = width;
                pp.height = height;
                pp.topMargin = top;
                panel.setLayoutParams(pp);
                if (!open) panel.setTranslationX(hiddenOffset());
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private float hiddenOffset() {
        int width = panel.getLayoutParams() == null ? dp(260) : panel.getLayoutParams().width;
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
