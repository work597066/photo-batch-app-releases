package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.junit.Test;

/** 相簿名稱規則：清理順序、20 字上限（code point）、預設名、照片編號位數。 */
public class AlbumNameTest {
    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");

    @Test public void chineseNameKept() {
        assertEquals("日本之旅", AlbumName.sanitize("日本之旅"));
    }

    @Test public void symbolsRemovedNotReplaced() {
        assertEquals("東京大阪2026", AlbumName.sanitize("東京/大阪:2026?"));
        assertEquals("abcdefghi", AlbumName.sanitize("a/b\\c:d*e?f\"g<h>i|"));
    }

    @Test public void controlCharactersAndEdgesRemoved() {
        assertEquals("日本之旅", AlbumName.sanitize("\t 日本\n之旅 \u0000"));
        assertEquals("日本之旅", AlbumName.sanitize("..  日本之旅 ."));
        assertEquals("日本之旅", AlbumName.sanitize("\u3000日本之旅\u3000"));
        assertEquals("a.b", AlbumName.sanitize(". a.b ."));
    }

    @Test public void onlyBlankOrOnlySymbolsBecomeEmpty() {
        assertEquals("", AlbumName.sanitize(null));
        assertEquals("", AlbumName.sanitize(""));
        assertEquals("", AlbumName.sanitize("   \t "));
        assertEquals("", AlbumName.sanitize("/\\:*?\"<>|"));
        assertEquals("", AlbumName.sanitize("..."));
    }

    @Test public void longNameKeepsFirst20() {
        String thirty = "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十";
        assertEquals(30, thirty.length());
        assertEquals("一二三四五六七八九十一二三四五六七八九十", AlbumName.sanitize(thirty));
    }

    @Test public void cleaningHappensBeforeTruncation() {
        // 符號先拿掉再數 20 個字：前面 5 個符號不佔額度。
        String raw = "/////" + "一二三四五六七八九十一二三四五六七八九十" + "多餘";
        assertEquals("一二三四五六七八九十一二三四五六七八九十", AlbumName.sanitize(raw));
    }

    @Test public void truncationDoesNotLeaveTrailingSpace() {
        String raw = "一二三四五六七八九十一二三四五六七八九 十十十";
        // 第 20 個 code point 是空白：截斷後再去一次前後空白。
        assertEquals("一二三四五六七八九十一二三四五六七八九", AlbumName.sanitize(raw));
    }

    @Test public void emojiNeverSplit() {
        String emoji = new String(Character.toChars(0x1F600)); // 2 個 char、1 個 code point
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 25; i++) b.append(emoji);
        String result = AlbumName.sanitize(b.toString());
        assertEquals(20, result.codePointCount(0, result.length()));
        assertEquals(40, result.length());
        for (int i = 0; i < result.length(); i++) {
            if (Character.isHighSurrogate(result.charAt(i))) assertTrue(Character.isLowSurrogate(result.charAt(i + 1)));
        }
        // 19 個中文＋1 個帶 FE0F 的 emoji 在邊界上：修飾字元跟著前一個字一起留。
        String heart = "\u2764\uFE0F";
        String joined = "一二三四五六七八九十一二三四五六七八九" + heart + "後面";
        assertEquals("一二三四五六七八九十一二三四五六七八九" + heart, AlbumName.sanitize(joined));
        // 家庭 emoji（ZWJ 組合）被截在中間時，不留結尾的 ZWJ。
        String cutInZwj = "一二三四五六七八九十一二三四五六七八九" + "\uD83D\uDC68" + "\u200D\uD83D\uDC69";
        String out = AlbumName.sanitize(cutInZwj);
        assertEquals("一二三四五六七八九十一二三四五六七八九\uD83D\uDC68", out);
        // 旗幟只剩一半就去掉。
        String flag = "\uD83C\uDDF9\uD83C\uDDFC"; // 🇹🇼
        assertEquals("一二三四五六七八九十一二三四五六七八九", AlbumName.sanitize("一二三四五六七八九十一二三四五六七八九" + flag));
    }

    @Test public void blankNameIsTuzhi() {
        assertEquals("圖知", AlbumName.resolve("   "));
        assertEquals("圖知", AlbumName.resolve(null));
        assertEquals("圖知", AlbumName.resolve("///"));
        assertEquals("日本之旅", AlbumName.resolve(" 日本之旅 "));
    }

    @Test public void monthOnlyFromRealCaptureTime() {
        String local = "2026-12-03T10:12:00";
        for (String real : new String[]{"exif_datetime_original", "filename_datetime", "filename_epoch", "media_store_date_taken"}) {
            assertEquals("202612", AlbumName.monthOf(local, real));
        }
        assertNull(AlbumName.monthOf(local, "document_last_modified_fallback"));
        assertNull(AlbumName.monthOf(local, "selection_order_fallback"));
        assertNull(AlbumName.monthOf(local, null));
        assertNull(AlbumName.monthOf(null, "exif_datetime_original"));
    }

    @Test public void digitsGrowAbove999() {
        assertEquals(3, AlbumName.digitsFor(1));
        assertEquals(3, AlbumName.digitsFor(999));
        assertEquals(4, AlbumName.digitsFor(1000));
        assertEquals(5, AlbumName.digitsFor(10000));
        assertEquals("日本之旅_001.jpg", AlbumName.photoFileName("日本之旅", null, 1, 3, "jpg"));
        assertEquals("日本之旅_0001.JPG", AlbumName.photoFileName("日本之旅", null, 1, 4, "JPG"));
        assertEquals("京都_202612_001.jpg", AlbumName.photoFileName("京都", "202612", 1, 3, "jpg"));
        assertEquals("日本之旅_1000.png", AlbumName.photoFileName("日本之旅", null, 1000, 4, "png"));
    }

    @Test public void extensionKeepsOriginalSpelling() {
        assertEquals("JPG", BatchExporter.fileExtension("IMG_0001.JPG", "image/jpeg"));
        assertEquals("jpeg", BatchExporter.fileExtension("a.jpeg", "image/jpeg"));
        assertEquals("png", BatchExporter.fileExtension("noext", "image/png"));
        assertEquals("jpg", BatchExporter.fileExtension(null, null));
    }
}
