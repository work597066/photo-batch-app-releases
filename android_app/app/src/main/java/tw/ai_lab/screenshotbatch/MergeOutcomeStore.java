package tw.ai_lab.screenshotbatch;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * themetest14：合併的結果先存起來，等使用者回到圖知再領取。
 * 合併在背景執行緒做完（成功、取消、失敗都一樣）就立刻寫進 SharedPreferences；
 * 原本的畫面還在就當場領取並清掉；畫面已經被系統收掉，下次 MainActivity 回到前景時再跳出結果。
 */
final class MergeOutcomeStore {
    static final String PREFS = "tuzhi_merge_outcome";
    static final String KEY = "outcome";
    static final String OK = "ok";
    static final String CANCELLED = "cancelled";
    static final String FAILED = "failed";

    /** 目前在前景的主畫面（onResume 設、onPause 清）；背景合併做完、原畫面已不在時用它通知。 */
    static volatile Runnable liveListener;

    static final class Outcome {
        final String kind;
        final AlbumMerger.Result result;
        final String failureText;
        Outcome(String kind, AlbumMerger.Result result, String failureText) {
            this.kind = kind;
            this.result = result;
            this.failureText = failureText;
        }
    }

    private MergeOutcomeStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void saveOk(Context context, AlbumMerger.Result r) {
        try {
            JSONObject o = new JSONObject();
            o.put("kind", OK);
            o.put("zip_path", r.zipFile.getAbsolutePath());
            o.put("album_name", r.albumName);
            o.put("batch_id", r.batchId);
            o.put("photo_count", r.photoCount);
            o.put("duplicates_skipped", r.duplicatesSkipped);
            o.put("undated_count", r.undatedCount);
            o.put("source_count", r.sourceCount);
            JSONArray warnings = new JSONArray();
            for (String w : r.warnings) warnings.put(w);
            o.put("warnings", warnings);
            write(context, o);
        } catch (Exception ignored) { }
    }

    static void saveCancelled(Context context) {
        try { write(context, new JSONObject().put("kind", CANCELLED)); } catch (Exception ignored) { }
    }

    static void saveFailed(Context context, String failureText) {
        try { write(context, new JSONObject().put("kind", FAILED).put("failure_text", failureText)); } catch (Exception ignored) { }
    }

    /** commit（不是 apply）：背景執行緒寫完才回來，程序隨後被系統結束也不會掉。 */
    private static void write(Context context, JSONObject o) {
        prefs(context).edit().putString(KEY, o.toString()).commit();
    }

    static Outcome load(Context context) {
        String raw = prefs(context).getString(KEY, null);
        if (raw == null) return null;
        try {
            JSONObject o = new JSONObject(raw);
            String kind = o.getString("kind");
            if (OK.equals(kind)) {
                List<String> warnings = new ArrayList<>();
                JSONArray w = o.optJSONArray("warnings");
                if (w != null) for (int i = 0; i < w.length(); i++) warnings.add(w.getString(i));
                AlbumMerger.Result r = new AlbumMerger.Result(o.getString("batch_id"), o.getString("album_name"),
                        new File(o.getString("zip_path")), o.getInt("photo_count"), o.optInt("duplicates_skipped"),
                        o.optInt("undated_count"), o.optInt("source_count"), warnings);
                return new Outcome(OK, r, null);
            }
            if (FAILED.equals(kind)) return new Outcome(FAILED, null, o.optString("failure_text", "合併沒有完成。"));
            if (CANCELLED.equals(kind)) return new Outcome(CANCELLED, null, null);
        } catch (Exception ignored) { }
        return null;
    }

    static void clear(Context context) {
        prefs(context).edit().remove(KEY).commit();
    }

    /** 還沒領取的成功結果放在哪個 exports/ 批次資料夾（沒有就回傳 null）。啟動清快取時要跳過它。 */
    static String pendingBatchFolder(Context context) {
        Outcome o = load(context);
        if (o == null || o.result == null) return null;
        File parent = o.result.zipFile.getParentFile();
        return parent == null ? null : parent.getName();
    }

    static void notifyLive() {
        Runnable r = liveListener;
        if (r != null) r.run();
    }
}
