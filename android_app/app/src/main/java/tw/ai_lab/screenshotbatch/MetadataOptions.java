package tw.ai_lab.screenshotbatch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

final class MetadataOptions {
    final Set<String> selectedFields = new LinkedHashSet<>();
    final ArrayList<String> labels = new ArrayList<>();
    /**
     * 取名（相簿名稱、照片名稱、相同名稱、＋年月）只在「確認清單並取名」視窗填，只用這一次，不存進手機。
     * batchName＝相簿名稱欄的原始輸入。
     */
    String batchName = "";
    String photoName = "";
    boolean sameName = true;
    boolean withMonth = false;
    /** themetest12：勾選後匯出會另外產生 Google Takeout／Immich-Go 格式的 JSON 旁檔。畫面上預設勾（MainActivity 的 PREF_IMMICH_GO 預設 true）。 */
    boolean immichGoEnabled = false;
    /**
     * themetest14：「照片帶位置」。true＝照片原檔與旁檔都保留拍攝地點；false＝匯出前把照片裡的 GPS 欄位拿掉
     * （只動 EXIF，不重新壓縮），旁檔與相簿 JSON 也不寫位置。不寫進 JSON：每次打包前由主畫面依設定與權限決定。
     */
    boolean includeLocation = true;

    JSONObject toJson() throws Exception {
        JSONObject result = new JSONObject();
        JSONArray fields = new JSONArray();
        for (String field : selectedFields) fields.put(field);
        JSONArray labelArray = new JSONArray();
        for (String label : labels) labelArray.put(label);
        result.put("fields", fields);
        result.put("labels", labelArray);
        result.put("immich_go_enabled", immichGoEnabled);
        return result;
    }

    static MetadataOptions fromJson(String source) {
        MetadataOptions options = new MetadataOptions();
        try {
            JSONObject value = new JSONObject(source);
            JSONArray fields = value.optJSONArray("fields");
            if (fields != null) for (int i = 0; i < fields.length(); i++) options.selectedFields.add(fields.getString(i));
            JSONArray labels = value.optJSONArray("labels");
            if (labels != null) for (int i = 0; i < labels.length(); i++) options.labels.add(labels.getString(i));
            options.immichGoEnabled = value.optBoolean("immich_go_enabled", false);
        } catch (Exception ignored) { }
        return options;
    }
}
