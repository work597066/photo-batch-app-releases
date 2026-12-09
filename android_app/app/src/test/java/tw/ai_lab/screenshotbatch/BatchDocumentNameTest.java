package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.Test;

/** ZIP、資料夾、PDF、JSON 只用相簿名稱；ZIP 內照片是 STORED 且與原檔逐位元相同。 */
public class BatchDocumentNameTest {

    @Test public void documentNamesAreJustTheAlbumName() {
        assertEquals("日本之旅.pdf", BatchExporter.pdfFileName("日本之旅"));
        assertEquals("日本之旅.json", BatchExporter.jsonFileName("日本之旅"));
        assertEquals("日本之旅.zip", BatchExporter.zipFileName("日本之旅"));
        assertEquals("圖知_20261207.zip", BatchExporter.zipFileName("圖知_20261207"));
    }

    @Test public void batchNumberTokenStillParsesInternalId() {
        assertEquals("002", BatchExporter.batchNumberToken("BATCH_002"));
        try {
            BatchExporter.batchNumberToken("batch_002");
            org.junit.Assert.fail();
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("BATCH_"));
        }
    }

    @Test public void readmeUsesAlbumNameOnly() {
        String text = BatchExporter.readmeText("日本之旅", 3);
        assertTrue(text.contains("相簿名稱：日本之旅"));
        assertTrue(text.contains("- 日本之旅.pdf："));
        assertTrue(text.contains("- 日本之旅.json："));
        assertFalse(text.contains("batch_"));
        assertFalse(text.contains("BATCH_"));
        // 名字裡有 % 也不能讓說明檔格式化出錯。
        assertTrue(BatchExporter.readmeText("100%旅行%d", 1).contains("100%旅行%d"));
    }

    @Test public void zipLayoutMethodsAndBytes() throws Exception {
        File root = Files.createTempDirectory("tuzhi-album-zip-").toFile();
        try {
            String album = "日本之旅";
            File work = new File(root, "work");
            File originals = new File(work, "originals");
            assertTrue(originals.mkdirs());
            write(new File(work, BatchExporter.pdfFileName(album)), "PDF-" + album + "-".repeat(2000));
            write(new File(work, BatchExporter.jsonFileName(album)), "{\"album_name\":\"" + album + "\"}");
            write(new File(work, "README.txt"), BatchExporter.readmeText(album, 3));
            // 三個「照片」：小檔、空檔、20 MB 亂數大檔（亂數＝壓不動；驗證串流與 CRC）。
            byte[] small = "IMG-SMALL".getBytes(StandardCharsets.UTF_8);
            Files.write(new File(originals, "日本之旅_001.jpg").toPath(), small);
            Files.write(new File(originals, "日本之旅_002.JPG").toPath(), new byte[0]);
            File big = new File(originals, "日本之旅_003.png");
            Random random = new Random(42);
            byte[] chunk = new byte[1 << 20];
            try (FileOutputStream out = new FileOutputStream(big)) {
                for (int i = 0; i < 20; i++) { random.nextBytes(chunk); out.write(chunk); }
            }

            File zipFile = new File(root, BatchExporter.zipFileName(album));
            BatchExporter.writeZip(work, zipFile, album);

            List<String> names = new ArrayList<>();
            try (ZipFile zip = new ZipFile(zipFile)) {
                zip.stream().forEach(e -> names.add(e.getName()));
                assertEquals(Arrays.asList(
                        "日本之旅/日本之旅.pdf", "日本之旅/日本之旅.json", "日本之旅/README.txt",
                        "日本之旅/originals/日本之旅_001.jpg", "日本之旅/originals/日本之旅_002.JPG",
                        "日本之旅/originals/日本之旅_003.png"), names);
                System.out.println("ZIP 條目：" + names);
                for (String n : names) {
                    ZipEntry e = zip.getEntry(n);
                    boolean photo = n.contains("/originals/");
                    assertEquals(n, photo ? ZipEntry.STORED : ZipEntry.DEFLATED, e.getMethod());
                    if (photo) assertEquals(n, e.getSize(), e.getCompressedSize());
                }
                assertTrue("PDF 應被壓縮", zip.getEntry("日本之旅/日本之旅.pdf").getCompressedSize()
                        < zip.getEntry("日本之旅/日本之旅.pdf").getSize());
                assertEquals(sha(new File(originals, "日本之旅_001.jpg")), sha(zip, "日本之旅/originals/日本之旅_001.jpg"));
                assertEquals(sha(new File(originals, "日本之旅_002.JPG")), sha(zip, "日本之旅/originals/日本之旅_002.JPG"));
                assertEquals(sha(big), sha(zip, "日本之旅/originals/日本之旅_003.png"));
                assertEquals(20L << 20, zip.getEntry("日本之旅/originals/日本之旅_003.png").getSize());
            }
        } finally {
            deleteTree(root);
        }
    }

    static String sha(File file) throws Exception {
        try (InputStream in = Files.newInputStream(file.toPath())) { return sha(in); }
    }

    static String sha(ZipFile zip, String entry) throws Exception {
        try (InputStream in = zip.getInputStream(zip.getEntry(entry))) { return sha(in); }
    }

    static String sha(InputStream in) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) >= 0) d.update(buf, 0, n);
        StringBuilder b = new StringBuilder();
        for (byte x : d.digest()) b.append(String.format("%02x", x & 0xff));
        return b.toString();
    }

    private static void write(File file, String text) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void deleteTree(File root) {
        File[] children = root.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        root.delete();
    }
}
