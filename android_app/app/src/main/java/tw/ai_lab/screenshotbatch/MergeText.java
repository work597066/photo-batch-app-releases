package tw.ai_lab.screenshotbatch;

import java.util.ArrayList;
import java.util.List;

/** 合併畫面上的白話文字與進度百分比（純 Java，單元測試直接呼叫）。 */
final class MergeText {
    private MergeText() {}

    /** 結果頁那一句：「已合併 3 包，共 66 張，去掉 4 張重複」。 */
    static String resultSentence(int sources, int photos, int duplicates) {
        return "已合併 " + sources + " 包，共 " + photos + " 張，"
                + (duplicates > 0 ? "去掉 " + duplicates + " 張重複" : "沒有重複");
    }

    static String resultSentence(AlbumMerger.Result r) {
        return resultSentence(r.sourceCount, r.photoCount, r.duplicatesSkipped);
    }

    /** 句子下面的補充（沒拍攝時間、JSON 與檔案不符的提示）；最多列 5 則。 */
    static List<String> extraLines(AlbumMerger.Result r) {
        ArrayList<String> lines = new ArrayList<>();
        if (r.undatedCount > 0) lines.add("有 " + r.undatedCount + " 張沒有拍攝時間，已排在最後。");
        int shown = 0;
        for (String w : r.warnings) {
            if (shown == 5) break;
            lines.add(w);
            shown++;
        }
        if (r.warnings.size() > 5) lines.add("還有 " + (r.warnings.size() - 5) + " 則提示沒有列出。");
        return lines;
    }

    /** 選到不是 .zip 的檔案時的白話提示。 */
    static final String NOT_ZIP_MESSAGE = "請選擇圖知 ZIP 檔";

    /** 檔名是 .zip（大小寫不拘）才算。 */
    static boolean isZipName(String name) {
        return name != null && name.trim().toLowerCase(java.util.Locale.ROOT).endsWith(".zip");
    }

    /**
     * themetest13：把手機選檔器自動加的重複序號去掉，例如「相簿 (1).zip」「相簿(2).zip」
     * 都變成「相簿.zip」，方便比對使用者選到的是不是同一個相簿重複加入。
     */
    static String normalizeZipName(String name) {
        if (name == null) return "";
        return name.replaceAll("\\s*\\((\\d+)\\)(\\.[^.]*)?$", "$2");
    }

    /** themetest13：已選的 ZIP，忽略手機自動加的重複序號後，是否有名稱相同的。 */
    static boolean hasDuplicateNames(List<String> displayNames) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String name : displayNames) {
            if (!seen.add(normalizeZipName(name))) return true;
        }
        return false;
    }

    /** 失敗時給使用者看的話：合併自己的說明（已是白話）直接用，其他錯誤包一層。 */
    static String failureText(Exception e) {
        if (e instanceof AlbumMerger.MergeException) return e.getMessage();
        String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return "合併失敗：" + detail + "\n原本的相簿 ZIP 沒有被改動。";
    }

    /**
     * 進度條百分比：檢查 0–10%、讀取 10–50%、重做 PDF 50–97%、寫入 ZIP 97–100%。
     * 依 AlbumMerger 回報的訊息開頭判斷階段。
     */
    static int percent(int current, int total, String message) {
        int t = Math.max(1, total);
        int c = Math.max(0, Math.min(current, t));
        if (message == null) return 0;
        if (message.startsWith(AlbumMerger.MSG_CHECK)) return c * 10 / t;
        if (message.startsWith(AlbumMerger.MSG_READ)) return 10 + c * 40 / t;
        if (message.startsWith(AlbumMerger.MSG_PDF)) return 50 + c * 47 / t;
        if (message.startsWith(AlbumMerger.MSG_WRITE)) return 97;
        return 0;
    }

    /** 檔案大小的白話寫法。 */
    static String size(long bytes) {
        if (bytes < 0) return "";
        if (bytes >= 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f GB", bytes / 1024.0 / 1024 / 1024);
        return Math.max(1, bytes / 1024 / 1024) + " MB";
    }
}
