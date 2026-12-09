package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ReadmeTextTest {
    @Test public void firstLineUnchangedSecondLineBrand() {
        String[] lines = BatchExporter.readmeText("日本之旅", 5).split("\n", -1);
        assertEquals("圖知 Android 照片整理 Beta", lines[0]);
        assertEquals("整理：圖知", lines[1]);
        assertEquals("", lines[2]);
        assertEquals("相簿名稱：日本之旅", lines[3]);
        assertEquals("照片數量：5", lines[4]);
        String text = String.join("\n", lines);
        assertTrue(text.contains("- 日本之旅.pdf："));
        assertTrue(text.contains("- 日本之旅.json："));
        assertFalse(text.contains("batch_"));
        assertFalse(text.contains("BATCH_"));
    }

    @Test public void pdfSentenceMatchesFooterBand() {
        String text = BatchExporter.readmeText("日本之旅", 1);
        assertFalse("舊說法『依方向選擇頁面比例』已不實", text.contains("依方向選擇頁面比例"));
        assertTrue(text.contains("不裁切、不變形"));
        assertTrue(text.contains("36 點高的頁尾"));
        assertTrue(text.contains("頁數與 JSON 頁碼不變"));
    }
}
