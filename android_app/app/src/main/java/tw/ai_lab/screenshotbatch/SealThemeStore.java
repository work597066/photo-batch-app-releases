package tw.ai_lab.screenshotbatch;

import android.content.Context;

/** 記住 App 內印章的主題色（只影響章，其他畫面配色不變）。 */
final class SealThemeStore {
    private static final String PREFS = "seal_theme_prefs";
    private static final String KEY = "seal_theme";

    private SealThemeStore() { }

    static SealSpec.Theme load(Context context) {
        String key = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, SealSpec.DEFAULT_THEME);
        return SealSpec.theme(key);
    }

    static void save(Context context, SealSpec.Theme theme) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.key).apply();
    }
}
