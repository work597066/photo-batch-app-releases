package tw.ai_lab.screenshotbatch;

/** 測試小工具：讀 modules.properties 單列、去掉 Java 註解。 */
final class ModulesFile {
    private ModulesFile() { }

    static String value(String content, String key) {
        for (String raw : content.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.startsWith("#") || !line.contains("=")) continue;
            if (line.contains("#")) line = line.substring(0, line.indexOf('#')).trim();
            int eq = line.indexOf('=');
            if (line.substring(0, eq).trim().equals(key)) return line.substring(eq + 1).trim();
        }
        return null;
    }

    static String code(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }
}
