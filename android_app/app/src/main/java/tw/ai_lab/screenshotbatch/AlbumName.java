package tw.ai_lab.screenshotbatch;

import java.util.Locale;

/**
 * 相簿名稱規則（純 Java，不碰 Android API，單元測試直接呼叫）。
 * ZIP、解開的資料夾、PDF、JSON、Immich 相簿都用相簿名稱；照片是「照片名稱_001.jpg」，
 * 選了「＋年月」時是「照片名稱_202612_001.jpg」（年月只加在照片檔名）。
 * 清理順序：①去掉手機不接受的字元 ②去掉前後空白與點 ③超過 20 個 code point 只留前 20 個
 * ④截斷後再去一次前後空白與點 ⑤清完是空的就用預設名「圖知」。
 */
final class AlbumName {
    static final int MAX_CODE_POINTS = 20;
    static final String DEFAULT_NAME = "圖知";
    private static final int MIN_DIGITS = 3;

    private AlbumName() {}

    /** 只做清理，不套預設名。結果可能是空字串。 */
    static String sanitize(String raw) {
        if (raw == null) return "";
        StringBuilder kept = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (isForbidden(cp)) continue;
            kept.appendCodePoint(cp);
        }
        String text = trimEdges(kept.toString());
        if (text.codePointCount(0, text.length()) > MAX_CODE_POINTS) {
            text = trimEdges(truncate(text, MAX_CODE_POINTS));
        }
        return text;
    }

    /** 清理後的名字；空的就用預設名「圖知」。相簿名稱、照片名稱同一套。 */
    static String resolve(String raw) {
        String cleaned = sanitize(raw);
        return cleaned.isEmpty() ? DEFAULT_NAME : cleaned;
    }

    /**
     * 這張照片要加的年月（yyyyMM）；不加回傳 null。只有「真正的拍攝時間」才加：
     * 檔案修改時間（第 4 層）與沒有時間的都不算。captureTimeLocal 是牆上時間 yyyy-MM-dd…。
     */
    static String monthOf(String captureTimeLocal, String timeSource) {
        if (captureTimeLocal == null || captureTimeLocal.length() < 7 || timeSource == null) return null;
        if ("document_last_modified_fallback".equals(timeSource) || "selection_order_fallback".equals(timeSource)) return null;
        return captureTimeLocal.substring(0, 4) + captureTimeLocal.substring(5, 7);
    }

    /** 張數 999 以內 3 位（001），1000 張起自動加位數，所有照片同一位數。 */
    static int digitsFor(int count) {
        return Math.max(MIN_DIGITS, String.valueOf(Math.max(1, count)).length());
    }

    /** 照片檔名：日本之旅_001.jpg，有年月時 日本之旅_202612_001.jpg。extension 不含點，大小寫照原檔。 */
    static String photoFileName(String photoName, String yearMonth, int sequence, int digits, String extension) {
        String prefix = yearMonth == null ? photoName : photoName + "_" + yearMonth;
        return String.format(Locale.US, "%s_%0" + digits + "d.%s", prefix, sequence, extension);
    }

    private static boolean isForbidden(int cp) {
        switch (cp) {
            case '/': case '\\': case ':': case '*': case '?': case '"': case '<': case '>': case '|':
                return true;
            default:
        }
        int type = Character.getType(cp);
        if (type == Character.CONTROL || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR
                || type == Character.SURROGATE) return true;
        // 雙向文字控制字元（會讓檔名顯示順序錯亂）。不動 U+200D（emoji 組合用）。
        return (cp >= 0x202A && cp <= 0x202E) || (cp >= 0x2066 && cp <= 0x2069);
    }

    private static boolean isEdge(int cp) {
        return cp == '.' || Character.isWhitespace(cp) || Character.isSpaceChar(cp);
    }

    private static String trimEdges(String text) {
        int start = 0;
        int end = text.length();
        while (start < end) {
            int cp = text.codePointAt(start);
            if (!isEdge(cp)) break;
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = text.codePointBefore(end);
            if (!isEdge(cp)) break;
            end -= Character.charCount(cp);
        }
        return text.substring(start, end);
    }

    /** 以 code point 為單位截斷；不拆代理對，也不把 emoji 的修飾字元、旗幟半邊或結尾 ZWJ 留成殘件。 */
    private static String truncate(String text, int maxCodePoints) {
        int end = text.offsetByCodePoints(0, maxCodePoints);
        // 後面緊貼著的組合記號、變體選擇符、膚色修飾符，屬於前一個字，一起保留。
        while (end < text.length()) {
            int cp = text.codePointAt(end);
            if (!isAttached(cp)) break;
            end += Character.charCount(cp);
        }
        String cut = text.substring(0, end);
        // 結尾的 ZWJ 後面接的字已被截掉，留著會變殘件。
        while (cut.endsWith("\u200D")) cut = cut.substring(0, cut.length() - 1);
        // 旗幟由兩個區域指示符組成：只剩一半就去掉。
        int regional = 0;
        for (int i = cut.length(); i > 0; ) {
            int cp = cut.codePointBefore(i);
            if (cp < 0x1F1E6 || cp > 0x1F1FF) break;
            regional++;
            i -= Character.charCount(cp);
        }
        if (regional % 2 == 1) cut = cut.substring(0, cut.length() - 2);
        return cut;
    }

    private static boolean isAttached(int cp) {
        if (cp == 0xFE0F || cp == 0xFE0E) return true;
        if (cp >= 0x1F3FB && cp <= 0x1F3FF) return true;
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK;
    }
}
