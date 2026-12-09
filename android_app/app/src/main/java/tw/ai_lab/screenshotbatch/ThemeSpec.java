package tw.ai_lab.screenshotbatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 主題色模組：一整頁共用的一組色票（純 Java，不碰 Android，方便單元測試與桌機示意圖共用）。
 *
 * <p>色票在打包時由 modules.theme 選定，建置設定把該色票寫成一行字串（key=值;key=值）。
 * 缺任何欄位就丟例外，不自動補色。對比規則見 module-theme/contrast_rules.txt。
 * 與「點章換色」（SealSpec／SealThemeStore）完全無關：互不 import、互不影響。
 */
final class ThemeSpec {
    /** 必填欄位（須與 module-theme/contrast_rules.txt 的 fields= 一致，單元測試會比對）。 */
    static final String[] FIELDS = {
            "primary",    // 主按鈕填色、系統列
            "onPrimary",  // 主按鈕上的字
            "accent",     // 強調字：區塊標題、次按鈕字、「目前」標籤、勾選框
            "page",       // 頁面底、清單奇數列
            "card",       // 卡片（預覽、整理與輸出）、清單偶數列
            "panel",      // 清單區底
            "panelAlt",   // 目前列、清單捲動底、次按鈕底
            "text",       // 正文
            "textMuted",  // 次要文字
            "divider"     // 卡片細框線（裝飾，不列入對比）
    };

    final String key;
    final String name;
    private final Map<String, Integer> colors;

    private ThemeSpec(String key, String name, Map<String, Integer> colors) {
        this.key = key;
        this.name = name;
        this.colors = colors;
    }

    int color(String field) {
        Integer value = colors.get(field);
        if (value == null) throw new IllegalArgumentException("主題缺欄位：" + field);
        return value;
    }

    int primary() { return color("primary"); }
    int onPrimary() { return color("onPrimary"); }
    int accent() { return color("accent"); }
    int page() { return color("page"); }
    int card() { return color("card"); }
    int panel() { return color("panel"); }
    int panelAlt() { return color("panelAlt"); }
    int text() { return color("text"); }
    int textMuted() { return color("textMuted"); }
    int divider() { return color("divider"); }

    /** 讀一組 key=值 對照；缺 key／name／任何色票欄位都丟例外。 */
    static ThemeSpec fromMap(Map<String, String> raw) {
        String key = trimmed(raw.get("key"));
        String name = trimmed(raw.get("name"));
        if (key.isEmpty()) throw new IllegalArgumentException("主題缺欄位：key");
        if (name.isEmpty()) throw new IllegalArgumentException("主題 " + key + " 缺欄位：name");
        LinkedHashMap<String, Integer> colors = new LinkedHashMap<>();
        for (String field : FIELDS) {
            String value = trimmed(raw.get(field));
            if (value.isEmpty()) throw new IllegalArgumentException("主題 " + key + " 缺欄位：" + field);
            colors.put(field, parseColor(value));
        }
        return new ThemeSpec(key, name, Collections.unmodifiableMap(colors));
    }

    /** 建置設定裡的一行：key=d1;name=…;primary=#116087;… */
    static ThemeSpec decode(String line) {
        LinkedHashMap<String, String> raw = new LinkedHashMap<>();
        if (line != null) {
            for (String part : line.split(";")) {
                int eq = part.indexOf('=');
                if (eq > 0) raw.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
            }
        }
        return fromMap(raw);
    }

    /** 多組色票以 | 分隔（只有測試版會帶三組）。 */
    static List<ThemeSpec> decodeAll(String lines) {
        ArrayList<ThemeSpec> out = new ArrayList<>();
        if (lines == null || lines.trim().isEmpty()) return out;
        for (String line : lines.split("\\|")) {
            if (!line.trim().isEmpty()) out.add(decode(line));
        }
        return out;
    }

    /** 讀 .properties 檔的文字內容（只取 key=值，略過 # 註解）。 */
    static Map<String, String> parseProperties(String content) {
        LinkedHashMap<String, String> out = new LinkedHashMap<>();
        for (String rawLine : content.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        return out;
    }

    static int parseColor(String hex) {
        String value = hex.trim();
        if (!value.matches("#[0-9A-Fa-f]{6}")) throw new IllegalArgumentException("色碼格式要 #RRGGBB：" + hex);
        return 0xFF000000 | Integer.parseInt(value.substring(1), 16);
    }

    static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF);
    }

    /** WCAG 2.x 相對亮度。 */
    static double luminance(int color) {
        double r = channel((color >> 16) & 0xFF);
        double g = channel((color >> 8) & 0xFF);
        double b = channel(color & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    static double contrast(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** 一條對比規則：前景／背景／最低值。 */
    static final class Rule {
        final String foreground;
        final String background;
        final double minimum;
        final String label;

        Rule(String foreground, String background, double minimum, String label) {
            this.foreground = foreground;
            this.background = background;
            this.minimum = minimum;
            this.label = label;
        }
    }

    /** 規則檔內容：fields= 與多行 check=。 */
    static final class Rules {
        final List<String> fields;
        final List<Rule> checks;

        Rules(List<String> fields, List<Rule> checks) {
            this.fields = fields;
            this.checks = checks;
        }

        static Rules parse(String content) {
            ArrayList<String> fields = new ArrayList<>();
            ArrayList<Rule> checks = new ArrayList<>();
            for (String rawLine : content.split("\\r?\\n")) {
                String line = rawLine.trim();
                if (line.startsWith("fields=")) {
                    for (String f : line.substring(7).split(",")) if (!f.trim().isEmpty()) fields.add(f.trim());
                } else if (line.startsWith("check=")) {
                    String[] parts = line.substring(6).trim().split("\\s+", 4);
                    if (parts.length < 3) throw new IllegalArgumentException("規則格式錯：" + line);
                    checks.add(new Rule(parts[0], parts[1], Double.parseDouble(parts[2]),
                            parts.length > 3 ? parts[3] : ""));
                }
            }
            return new Rules(fields, checks);
        }
    }

    /** 一條規則的實際結果。 */
    static final class Result {
        final Rule rule;
        final double ratio;

        Result(Rule rule, double ratio) {
            this.rule = rule;
            this.ratio = ratio;
        }

        boolean passed() { return ratio + 1e-9 >= rule.minimum; }
    }

    List<Result> evaluate(Rules rules) {
        ArrayList<Result> out = new ArrayList<>();
        for (Rule rule : rules.checks) {
            out.add(new Result(rule, contrast(color(rule.foreground), color(rule.background))));
        }
        return out;
    }

    /** 不合格項目的說明；空清單＝全部通過。 */
    List<String> problems(Rules rules) {
        ArrayList<String> out = new ArrayList<>();
        for (Result r : evaluate(rules)) {
            if (!r.passed()) {
                out.add(String.format(Locale.ROOT, "%s：%s %s 對 %s %s = %.2f:1，低於 %.1f:1（%s）",
                        key, r.rule.foreground, hex(color(r.rule.foreground)),
                        r.rule.background, hex(color(r.rule.background)), r.ratio, r.rule.minimum, r.rule.label));
            }
        }
        return out;
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }
}
