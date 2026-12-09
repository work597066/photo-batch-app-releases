package tw.ai_lab.screenshotbatch;

/**
 * 圖知章（APP-9 定稿：白文方印＋崩角）的幾何與配色，照美術 1 號 logo_spec.md。
 * 純 Java、沒有 Android 依賴：App 畫章（SealDrawable）、PDF 頁尾與單元測試渲染共用同一份數字。
 * 座標一律是 108 格 adaptive 畫布；單獨使用時取 18–90 的 72 格可見區（圓角 16.5）。
 */
final class SealSpec {
    private SealSpec() { }

    /** 一個主題＝一個底色 token；印體色與殘角色由它推出（不可整張單色 tint）。 */
    static final class Theme {
        final String key;
        final String name;
        final int plate;
        final int glyph;
        final int tab;
        Theme(String key, String name, int plate, int glyph, int tab) {
            this.key = key; this.name = name; this.plate = plate; this.glyph = glyph; this.tab = tab;
        }
    }

    static final int YELLOW = 0xFFF5C400;
    static final int INK = 0xFF1F1B00;

    static final Theme[] THEMES = {
            new Theme("blue", "預設藍", 0xFF116087, 0xFFFFFFFF, YELLOW),
            new Theme("yellow", "抓圖黃", YELLOW, INK, INK),
            new Theme("steel", "鋼青", 0xFF2C3A4A, 0xFFF7F8FA, YELLOW),
            new Theme("green", "森綠", 0xFF18623F, 0xFFFFFFFF, YELLOW),
            new Theme("red", "磚紅", 0xFF9E3224, 0xFFFFFFFF, YELLOW),
    };

    static final String DEFAULT_THEME = "blue";

    static Theme theme(String key) {
        for (Theme t : THEMES) if (t.key.equals(key)) return t;
        return THEMES[0];
    }

    /** 尺寸版本：>36dp 定稿版；≤36dp 小尺寸版；≤24dp 極小版（只留囗＋中央 15×15 方孔）。 */
    enum Variant { FULL, SMALL, MICRO }

    static Variant variantForDp(float dp) {
        if (dp <= 24f) return Variant.MICRO;
        if (dp <= 36f) return Variant.SMALL;
        return Variant.FULL;
    }

    // 可見區（單獨使用時的章面）
    static final float VIS_MIN = 18f;
    static final float VIS_SIZE = 72f;
    static final float VIS_RADIUS = 16.5f;

    // 印體 30→78，圓角 3；右上鋸齒崩角。
    static final float BODY_MIN = 30f;
    static final float BODY_MAX = 78f;
    static final float BODY_RADIUS = 3f;
    /** 崩角鋸齒點（第一點在上緣、最後一點在右緣）。 */
    static final float[][] CUT = {{58, 30}, {63, 34}, {61, 38}, {68, 42}, {78, 47}};
    /** 黃碎片＝同一塊區域外移 (+2.2, −2.2)，再裁進印體框（30–78，圓角 3）。 */
    static final float CHIP_DX = 2.2f;
    static final float CHIP_DY = -2.2f;

    static float[][] chipPolygon() {
        float[][] pts = new float[CUT.length + 1][];
        for (int i = 0; i < CUT.length; i++) pts[i] = new float[]{CUT[i][0] + CHIP_DX, CUT[i][1] + CHIP_DY};
        pts[CUT.length] = new float[]{80.2f, 27.8f};
        return pts;
    }

    /** 鏤空的方框：中線座標 (x, y, 邊長, 線寬)。 */
    static float[] carveFrame(Variant v) {
        switch (v) {
            case FULL: return new float[]{37.25f, 37.25f, 33.5f, 3.5f};
            default: return new float[]{37.5f, 37.5f, 33f, 4.5f};
        }
    }

    /** 回紋（方形螺旋）中線折點與線寬；極小版沒有回紋，回傳 null。最後一個元素是線寬。 */
    static float[] carveSpiral(Variant v) {
        switch (v) {
            case FULL: return new float[]{43.75f, 43.75f, 64.25f, 43.75f, 64.25f, 64.25f, 43.75f, 64.25f,
                    43.75f, 50.25f, 57.75f, 50.25f, 57.75f, 57.75f, 50.25f, 57.75f, 3.5f};
            case SMALL: return new float[]{44.75f, 44.75f, 63.25f, 44.75f, 63.25f, 63.25f, 44.75f, 63.25f,
                    44.75f, 51.75f, 56.25f, 51.75f, 56.25f, 56.25f, 51.75f, 56.25f, 4f};
            default: return null;
        }
    }


    /**
     * 要從印體挖掉的區塊，全部化成軸對齊矩形 {left, top, right, bottom}（聯集＝鏤空的字）。
     * 方框＝四條邊；回紋＝每段線各一個矩形（平頭端點、直角接頭補滿＝SVG miter 效果）。
     */
    static java.util.List<float[]> carveRects(Variant v) {
        java.util.ArrayList<float[]> out = new java.util.ArrayList<>();
        float[] f = carveFrame(v);
        float w = f[3];
        float ol = f[0] - w / 2f, ot = f[1] - w / 2f, or = f[0] + f[2] + w / 2f, ob = f[1] + f[2] + w / 2f;
        out.add(new float[]{ol, ot, or, ot + w});
        out.add(new float[]{ol, ob - w, or, ob});
        out.add(new float[]{ol, ot, ol + w, ob});
        out.add(new float[]{or - w, ot, or, ob});
        if (v == Variant.MICRO) {
            out.add(new float[]{MICRO_HOLE[0], MICRO_HOLE[1], MICRO_HOLE[0] + MICRO_HOLE[2], MICRO_HOLE[1] + MICRO_HOLE[2]});
            return out;
        }
        float[] sp = carveSpiral(v);
        float sw = sp[sp.length - 1];
        int n = (sp.length - 1) / 2;
        float h = sw / 2f;
        for (int i = 0; i < n - 1; i++) {
            float x1 = sp[i * 2], y1 = sp[i * 2 + 1], x2 = sp[i * 2 + 2], y2 = sp[i * 2 + 3];
            boolean extStart = i > 0, extEnd = i < n - 2;
            float l, t, r, b;
            if (y1 == y2) { // 水平段
                float a = Math.min(x1, x2), c = Math.max(x1, x2);
                boolean startIsLeft = x1 <= x2;
                float extA = (startIsLeft ? extStart : extEnd) ? h : 0f;
                float extC = (startIsLeft ? extEnd : extStart) ? h : 0f;
                l = a - extA; r = c + extC; t = y1 - h; b = y1 + h;
            } else { // 垂直段
                float a = Math.min(y1, y2), c = Math.max(y1, y2);
                boolean startIsTop = y1 <= y2;
                float extA = (startIsTop ? extStart : extEnd) ? h : 0f;
                float extC = (startIsTop ? extEnd : extStart) ? h : 0f;
                t = a - extA; b = c + extC; l = x1 - h; r = x1 + h;
            }
            out.add(new float[]{l, t, r, b});
        }
        return out;
    }

    /** 極小版中央方孔 (x, y, 邊長)。 */
    static final float[] MICRO_HOLE = {46.5f, 46.5f, 15f};

    // PDF 頁尾帶（設計稿 09：36 高、底 #F4F1EB、字 #1A1E24、章 22、間距 8、左右留白 12）
    static final int PDF_BAND_HEIGHT = 36;
    static final int PDF_BAND_COLOR = 0xFFF4F1EB;
    static final int PDF_BAND_TEXT = 0xFF1A1E24;
    static final int PDF_SEAL_SIZE = 22;
    static final int PDF_PADDING = 12;
    static final int PDF_GAP = 8;
    static final int PDF_LABEL_SIZE = 15;
    static final int PDF_PAGE_TEXT_SIZE = 14;
    static final String PDF_LABEL = "圖知";

    static String pdfPageText(int page, int total) {
        return "第 " + page + " 頁／共 " + total + " 頁";
    }

    /** 頁尾版面決定（純計算，App 與測試共用）。 */
    static final class FooterPlan {
        final boolean showSeal, showLabel, showPage, compactPage;
        FooterPlan(boolean showSeal, boolean showLabel, boolean showPage, boolean compactPage) {
            this.showSeal = showSeal; this.showLabel = showLabel; this.showPage = showPage; this.compactPage = compactPage;
        }
    }

    /** 太窄放不下時依序省略：名稱 → 頁碼改「N/M」→ 只留章。寬度單位＝PDF 點。 */
    static FooterPlan planFooter(float pageWidth, float labelWidth, float pageTextWidth, float compactPageTextWidth) {
        float avail = pageWidth - 2f * PDF_PADDING;
        boolean showSeal = avail >= PDF_SEAL_SIZE;
        boolean showLabel = PDF_SEAL_SIZE + PDF_GAP + labelWidth + PDF_GAP * 2 + pageTextWidth <= avail;
        boolean compact = !showLabel && PDF_SEAL_SIZE + PDF_GAP * 2 + pageTextWidth > avail;
        float pw = compact ? compactPageTextWidth : pageTextWidth;
        boolean showPage = PDF_SEAL_SIZE + PDF_GAP * 2 + pw <= avail;
        return new FooterPlan(showSeal, showLabel, showPage, compact);
    }

    static String pdfCompactPageText(int page, int total) {
        return page + "/" + total;
    }

    /** 標題列下方小字（白標共同品牌信用行的寫法：14dp 小章＋12sp 灰字 #4A5560）。 */
    static final String CREDIT_TEXT = "由圖知整理";
    static final int CREDIT_TEXT_COLOR = 0xFF4A5560;
}
