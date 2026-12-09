package tw.ai_lab.screenshotbatch;

/**
 * 目前整頁使用的色票（主題色模組的出口）。開畫面前由 {@link AppTheme#apply} 依建置設定填入；
 * 預設值等於 1號定稿，只是保險。點章換色不經過這裡。
 */
final class AppPalette {
    static int PRIMARY = 0xFF116087;
    static int ON_PRIMARY = 0xFFFFFFFF;
    static int ACCENT = 0xFF116087;
    static int PAGE = 0xFFF4F1EB;
    static int CARD = 0xFFFFFCF8;
    static int PANEL = 0xFFFFFCF8;
    static int PANEL_ALT = 0xFFD6EEF6;
    static int TEXT = 0xFF1A1E24;
    static int TEXT_MUTED = 0xFF4A5560;
    static int DIVIDER = 0xFFE2E6EA;

    static void use(ThemeSpec theme) {
        PRIMARY = theme.primary();
        ON_PRIMARY = theme.onPrimary();
        ACCENT = theme.accent();
        PAGE = theme.page();
        CARD = theme.card();
        PANEL = theme.panel();
        PANEL_ALT = theme.panelAlt();
        TEXT = theme.text();
        TEXT_MUTED = theme.textMuted();
        DIVIDER = theme.divider();
    }

    private AppPalette() { }
}
