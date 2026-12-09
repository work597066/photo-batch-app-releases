package tw.ai_lab.screenshotbatch;

import android.content.Context;

/**
 * 主題色模組的進入點：正式版只用建置時選定的一組色票（BuildConfig.THEME_PALETTE），使用者不能選。
 * 測試版（THEME_SWITCH_ENABLED）若在設定頁手動切過，改用記住的那一組。
 */
final class AppTheme {
    private AppTheme() { }

    static ThemeSpec apply(Context context) {
        ThemeSpec theme = null;
        if (BuildConfig.THEME_SWITCH_ENABLED) {
            String override = ThemeTestSwitch.savedPalette(context);
            if (override != null) {
                try { theme = ThemeSpec.decode(override); } catch (RuntimeException ignored) { theme = null; }
            }
        }
        if (theme == null) theme = ThemeSpec.decode(BuildConfig.THEME_PALETTE);
        AppPalette.use(theme);
        return theme;
    }
}
