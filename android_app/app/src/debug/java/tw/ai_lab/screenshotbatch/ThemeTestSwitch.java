package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;

import java.util.List;

/**
 * 【只在測試版（debug）】主題色手動切換。正式版（release）用的是同名空殼，沒有任何入口。
 * 入口：右上角齒輪 → 設定頁上方「🎨 主題色（測試用）」→ 三選一 → 回主畫面立刻重畫並記住。
 * 與點章換色分開：不同按鈕、不同存檔（theme_test_prefs ≠ seal_theme_prefs）。
 */
final class ThemeTestSwitch {
    private static final String PREFS = "theme_test_prefs";
    private static final String KEY = "palette_key";

    private ThemeTestSwitch() { }

    /** 記住的色票（建置設定裡那一行），沒切過或已不存在就回 null。 */
    static String savedPalette(Context context) {
        String key = prefs(context).getString(KEY, null);
        if (key == null) return null;
        for (String line : BuildConfig.THEME_TEST_PALETTES.split("\\|")) {
            if (line.startsWith("key=" + key + ";")) return line;
        }
        return null;
    }

    /** 把按鈕設成入口；回 false 表示這版沒有可切換的色票。 */
    static boolean attach(Activity activity, Button button, Runnable onChanged) {
        List<ThemeSpec> themes = ThemeSpec.decodeAll(BuildConfig.THEME_TEST_PALETTES);
        if (themes.isEmpty()) return false;
        ThemeSpec current = AppTheme.apply(activity);
        button.setText("🎨 主題色（測試用）：" + current.name);
        button.setContentDescription("主題色（測試用），目前：" + current.name + "；點一下可切換三組色票");
        button.setOnClickListener(v -> {
            String[] names = new String[themes.size()];
            int checked = 0;
            for (int i = 0; i < themes.size(); i++) {
                names[i] = themes.get(i).name;
                if (themes.get(i).key.equals(current.key)) checked = i;
            }
            ForceDarkGuard.dialog(activity)
                    .setTitle("主題色（測試用）")
                    .setSingleChoiceItems(names, checked, (dialog, which) -> {
                        prefs(activity).edit().putString(KEY, themes.get(which).key).apply();
                        dialog.dismiss();
                        onChanged.run();
                    })
                    .setNegativeButton("取消", null)
                    .show();
        });
        return true;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
