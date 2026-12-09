package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.ExifInterface;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 用假照片實際跑完整的 BatchExporter.create（真的 Android 類別；PDF 由圖知自己的 AlbumPdfWriter 產生，是真檔），
 * 再把 ZIP 解開逐項驗證：資料夾名、照片命名與排序、STORED、sha256 逐位元相同、JSON 欄位。
 * 設環境變數 STEP1_OUT 時，會把每個案例的 ZIP 與解開內容留在那個資料夾（只放假資料）。
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class AlbumExportTest {
    private static final ZoneId ZONE = ZoneId.systemDefault();

    // ── 假照片 ────────────────────────────────────────────────────────────
    private File workDir() throws Exception {
        return Files.createTempDirectory("tuzhi-fake-photos-").toFile();
    }

    /** 亂數雜訊 JPEG（壓不小，才像真照片）。exif 為 "yyyy:MM:dd HH:mm:ss" 或 null。 */
    private static File jpeg(File dir, String name, int seed, String exif) throws Exception {
        int w = 320, h = 240;
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Random random = new Random(seed);
        int[] pixels = new int[w * h];
        for (int i = 0; i < pixels.length; i++) pixels[i] = 0xFF000000 | random.nextInt(0xFFFFFF);
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h);
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out));
        }
        bitmap.recycle();
        if (exif != null) {
            ExifInterface ei = new ExifInterface(file.getAbsolutePath());
            ei.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exif);
            ei.saveAttributes();
        }
        return file;
    }

    private static List<PhotoItem> items(Context ctx, List<File> files) throws Exception {
        List<PhotoItem> list = new ArrayList<>();
        int order = 0;
        for (File f : files) {
            Uri u = Uri.fromFile(f);
            PhotoTimeResolver.Metadata m = PhotoTimeResolver.read(ctx, u);
            list.add(new PhotoItem(u, m.displayName, m.mimeType, m.captureTime.millis, m.captureTime.source,
                    m.sizeBytes, m.widthPx, m.heightPx, order++));
        }
        return list;
    }

    private static MetadataOptions named(String name) {
        MetadataOptions o = new MetadataOptions();
        o.batchName = name;
        return o;
    }

    /** 三張有時間（EXIF、檔名）＋一張完全沒時間；選取順序刻意打亂。 */
    private List<File> mixedPhotos(File dir) throws Exception {
        List<File> files = new ArrayList<>();
        files.add(jpeg(dir, "IMG_B.jpg", 1, "2026:12:07 15:30:00"));           // 第 3
        files.add(jpeg(dir, "IMG_20261205_083000.JPG", 2, null));              // 檔名時間：最早，第 1
        files.add(jpeg(dir, "noise.jpeg", 3, null));                           // 沒時間：最後
        files.add(jpeg(dir, "IMG_A.jpg", 4, "2026:12:06 09:15:00"));           // 第 2
        return files;
    }

    // ── 驗證 ──────────────────────────────────────────────────────────────
    private static String sha(File f) throws Exception { return BatchDocumentNameTest.sha(f); }

    /** 解開 ZIP 並逐項驗證；回傳 JSON。 */
    private JSONObject verify(String label, BatchExporter.Result r, String album, List<File> sources) throws Exception {
        assertEquals(album, r.albumName);
        assertEquals(album + ".zip", r.zipFile.getName());
        Map<String, File> byName = new HashMap<>();
        for (File f : sources) byName.put(f.getName(), f);
        int digits = AlbumName.digitsFor(sources.size());
        JSONObject json;
        List<String> names = new ArrayList<>();
        try (ZipFile zip = new ZipFile(r.zipFile)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) names.add(e.nextElement().getName());
            for (String n : names) assertTrue(label + " 頂層資料夾要是相簿名稱：" + n, n.startsWith(album + "/"));
            assertEquals(album + "/" + album + ".pdf", names.get(0));
            assertEquals(album + "/" + album + ".json", names.get(1));
            assertEquals(album + "/README.txt", names.get(2));
            assertEquals(3 + sources.size(), names.size());
            assertEquals(ZipEntry.DEFLATED, zip.getEntry(names.get(0)).getMethod());
            assertEquals(ZipEntry.DEFLATED, zip.getEntry(names.get(1)).getMethod());
            try (InputStream in = zip.getInputStream(zip.getEntry(names.get(1)))) {
                json = new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
            JSONArray images = json.getJSONArray("images");
            assertEquals(sources.size(), images.length());
            String prevLocal = null;
            boolean seenUndated = false;
            Long firstMillis = null, lastMillis = null;
            for (int i = 0; i < images.length(); i++) {
                JSONObject img = images.getJSONObject(i);
                String expectedName = AlbumName.photoFileName(album, i + 1, digits, BatchExporter.fileExtension(img.getString("original_name"), null));
                assertEquals(expectedName, img.getString("file_name"));
                assertEquals(expectedName, img.getString("generated_filename"));
                assertEquals("originals/" + expectedName, img.getString("relative_path"));
                assertEquals(names.get(3 + i), album + "/originals/" + expectedName);
                ZipEntry entry = zip.getEntry(names.get(3 + i));
                assertEquals(label + " 照片必須 STORED", ZipEntry.STORED, entry.getMethod());
                assertEquals(entry.getSize(), entry.getCompressedSize());
                File src = byName.get(img.getString("original_name"));
                assertTrue(label + " 找不到原檔 " + img.getString("original_name"), src != null);
                String shaZip;
                try (InputStream in = zip.getInputStream(entry)) { shaZip = BatchDocumentNameTest.sha(in); }
                assertEquals("位元組要與原檔相同", sha(src), shaZip);
                assertEquals(shaZip, img.getString("sha256"));
                assertEquals(src.length(), img.getLong("size_bytes"));
                assertEquals(src.length(), entry.getSize());
                assertEquals(album + "/" + "originals/" + expectedName, names.get(3 + i));
                assertEquals(json.getString("set_id"), img.getString("origin_set_id"));
                assertEquals(expectedName, img.getString("origin_file_name"));
                // 排序：有時間的依時間由早到晚，沒時間的全在最後。
                if (img.isNull("capture_time")) {
                    seenUndated = true;
                    assertTrue(img.isNull("capture_time_local"));
                    assertEquals(0, img.getInt("time_source_layer"));
                } else {
                    assertFalse("有時間的不能排在沒時間的後面", seenUndated);
                    String local = img.getString("capture_time_local");
                    if (prevLocal != null) assertTrue(prevLocal + " <= " + local, prevLocal.compareTo(local) <= 0);
                    prevLocal = local;
                    assertTrue(img.getInt("time_source_layer") >= 1 && img.getInt("time_source_layer") <= 4);
                    long ms = java.time.OffsetDateTime.parse(img.getString("capture_time")).toInstant().toEpochMilli();
                    if (firstMillis == null || ms < firstMillis) firstMillis = ms;
                    if (lastMillis == null || ms > lastMillis) lastMillis = ms;
                }
                assertTrue(img.has("time_source"));
            }
            // 根層欄位
            assertEquals(album, json.getString("album_name"));
            assertEquals(2, json.getInt("format_version"));
            assertEquals(sources.size(), json.getInt("photo_count"));
            assertEquals(sources.size(), json.getInt("image_count"));
            assertEquals(album + ".pdf", json.getJSONObject("pdf").getString("file"));
            UUID.fromString(json.getString("set_id"));
            assertTrue(json.getJSONObject("app_version").has("version_name"));
            assertTrue(json.getJSONObject("app_version").getLong("version_code") >= 0);
            assertTrue(json.has("created_at"));
            assertEquals(0, json.getJSONArray("merged_from").length());
            JSONObject range = json.getJSONObject("date_range");
            if (firstMillis == null) {
                assertTrue(range.isNull("first"));
                assertTrue(range.isNull("last"));
            } else {
                assertEquals(BatchExporter.captureTimeString(firstMillis), range.getString("first"));
                assertEquals(BatchExporter.captureTimeString(lastMillis), range.getString("last"));
            }
            // 既有欄位仍在
            for (String key : new String[]{"schema_version", "batch_id", "ordering", "pdf", "images"}) assertTrue(key, json.has(key));
            // README 與 JSON 裡不能有內部批次編號當檔名
            try (InputStream in = zip.getInputStream(zip.getEntry(names.get(2)))) {
                String readme = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertFalse(readme.contains("batch_0"));
                assertTrue(readme.contains("相簿名稱：" + album));
            }
        }
        // 對外檔案名稱不含內部編號
        assertFalse(r.zipFile.getName().toLowerCase(Locale.ROOT).contains("batch"));
        keep(label, r, album);
        System.out.println("【" + label + "】ZIP 檔名=" + r.zipFile.getName() + "；快取位置=exports/" + r.zipFile.getParentFile().getName()
                + "/" + r.zipFile.getName() + "；條目=" + names);
        return json;
    }

    private void keep(String label, BatchExporter.Result r, String album) throws Exception {
        String out = System.getenv("STEP1_OUT");
        if (out == null) return;
        File dir = new File(out, label);
        dir.mkdirs();
        File copy = new File(dir, r.zipFile.getName());
        Files.copy(r.zipFile.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        try (ZipFile zip = new ZipFile(copy)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                File target = new File(new File(dir, "解開"), entry.getName());
                target.getParentFile().mkdirs();
                try (InputStream in = zip.getInputStream(entry)) { Files.copy(in, target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
            }
        }
    }

    private BatchExporter.Result run(Context ctx, List<File> files, String name) throws Exception {
        return BatchExporter.create(ctx, items(ctx, files), 1, named(name), null);
    }

    // ── 案例 ──────────────────────────────────────────────────────────────
    @Test public void chineseName() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<File> files = mixedPhotos(workDir());
        BatchExporter.Result r = run(ctx, files, "日本之旅");
        JSONObject json = verify("中文名", r, "日本之旅", files);
        List<String> order = new ArrayList<>();
        JSONArray images = json.getJSONArray("images");
        for (int i = 0; i < images.length(); i++) order.add(images.getJSONObject(i).getString("original_name"));
        assertEquals(java.util.Arrays.asList("IMG_20261205_083000.JPG", "IMG_A.jpg", "IMG_B.jpg", "noise.jpeg"), order);
        // 副檔名保留原檔寫法（.JPG 不被改成 .jpg）
        assertEquals("日本之旅_001.JPG", images.getJSONObject(0).getString("file_name"));
        assertEquals("日本之旅_004.jpeg", images.getJSONObject(3).getString("file_name"));
        // 四層來源：第 1 張檔名、第 2、3 張 EXIF、第 4 張都沒有
        assertEquals("filename_datetime", images.getJSONObject(0).getString("time_source"));
        assertEquals(2, images.getJSONObject(0).getInt("time_source_layer"));
        assertEquals("exif_datetime_original", images.getJSONObject(1).getString("time_source"));
        assertEquals(1, images.getJSONObject(1).getInt("time_source_layer"));
        assertEquals("selection_order_fallback", images.getJSONObject(3).getString("time_source"));
        assertEquals(1, json.getInt("undated_count"));
        assertFalse(json.getBoolean("album_name_is_default"));
        System.out.println("JSON 範例（中文名）：\n" + json.toString(2));
    }

    @Test public void longNameKeepsFirst20() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<File> files = mixedPhotos(workDir());
        String thirty = "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十";
        BatchExporter.Result r = run(ctx, files, thirty);
        verify("長名30字", r, "一二三四五六七八九十一二三四五六七八九十", files);
        assertEquals(20, r.albumName.codePointCount(0, r.albumName.length()));
    }

    @Test public void symbolsRemoved() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<File> files = mixedPhotos(workDir());
        BatchExporter.Result r = run(ctx, files, "東京/大阪:2026?");
        verify("含符號", r, "東京大阪2026", files);
    }

    @Test public void blankNameUsesFirstCaptureDate() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<File> files = mixedPhotos(workDir());
        BatchExporter.Result r = run(ctx, files, "   ");
        JSONObject json = verify("只有空白", r, "圖知_20261205", files); // 最早一張是檔名時間 2026-12-05
        assertTrue(json.getBoolean("album_name_is_default"));
        assertTrue(r.albumName.matches("圖知_\\d{8}"));
    }

    @Test public void blankNameUsesExifDateWhenThatIsFirst() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<File> files = new ArrayList<>();
        files.add(jpeg(dir, "b.jpg", 5, "2026:12:07 23:59:59"));
        files.add(jpeg(dir, "a.jpg", 6, "2026:12:07 08:00:00"));
        BatchExporter.Result r = run(ctx, files, "");
        verify("空字串_EXIF", r, "圖知_20261207", files);
    }

    @Test public void blankNameAndNoTimeAnywhereUsesPackagingDay() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<File> files = new ArrayList<>();
        files.add(jpeg(dir, "x.jpg", 7, null));
        files.add(jpeg(dir, "y.jpg", 8, null));
        String today = LocalDate.now(ZONE).format(DateTimeFormatter.BASIC_ISO_DATE);
        BatchExporter.Result r = run(ctx, files, "  ");
        JSONObject json = verify("空白_四層都沒時間", r, "圖知_" + today, files);
        assertTrue(json.getJSONObject("date_range").isNull("first"));
        assertTrue(json.getJSONObject("date_range").isNull("last"));
        assertEquals(2, json.getInt("undated_count"));
    }

    @Test public void sameNameTwiceNeverOverwrites() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<File> files = mixedPhotos(workDir());
        BatchExporter.Result first = BatchExporter.create(ctx, items(ctx, files), 1, named("日本之旅"), null);
        String firstSha = sha(first.zipFile);
        long firstSize = first.zipFile.length();
        // MainActivity 成功後把下次編號設成「這次＋1」；這裡照做，也另測「編號沒更新」的情況。
        int next = Integer.parseInt(first.batchId.substring(6)) + 1;
        BatchExporter.Result second = BatchExporter.create(ctx, items(ctx, files), next, named("日本之旅"), null);
        BatchExporter.Result third = BatchExporter.create(ctx, items(ctx, files), 1, named("日本之旅"), null); // 編號沒更新
        assertEquals("日本之旅.zip", first.zipFile.getName());
        assertEquals("日本之旅.zip", second.zipFile.getName());
        assertEquals("日本之旅.zip", third.zipFile.getName());
        assertNotEquals(first.zipFile.getParentFile(), second.zipFile.getParentFile());
        assertNotEquals(second.zipFile.getParentFile(), third.zipFile.getParentFile());
        assertNotEquals(first.zipFile.getParentFile(), third.zipFile.getParentFile());
        assertTrue(first.zipFile.isFile() && second.zipFile.isFile() && third.zipFile.isFile());
        assertEquals("第一包沒被蓋掉（位元組不變）", firstSha, sha(first.zipFile));
        assertEquals(firstSize, first.zipFile.length());
        // 每包各有自己的 set_id
        String s1 = zipJson(first).getString("set_id"), s2 = zipJson(second).getString("set_id"), s3 = zipJson(third).getString("set_id");
        assertTrue(!s1.equals(s2) && !s2.equals(s3) && !s1.equals(s3));
        verify("同名第1次", first, "日本之旅", files);
        verify("同名第2次", second, "日本之旅", files);
        verify("同名第3次", third, "日本之旅", files);
        // 分享用的網址：資料夾 + 檔名，檔名乾淨
        Uri uri = ExportFileProvider.uriFor(ctx, second.zipFile.getParentFile().getName(), second.zipFile.getName());
        assertEquals("exports", uri.getPathSegments().get(0));
        assertEquals(second.zipFile.getParentFile().getName(), uri.getPathSegments().get(1));
        assertEquals("日本之旅.zip", uri.getPathSegments().get(2));
        // 分享路徑：透過 ContentResolver 實際讀三包，顯示名稱都是乾淨的「日本之旅.zip」，內容各自正確。
        for (BatchExporter.Result r : new BatchExporter.Result[]{first, second, third}) {
            Uri u = ExportFileProvider.uriFor(ctx, r.zipFile.getParentFile().getName(), r.zipFile.getName());
            try (android.database.Cursor c = ctx.getContentResolver().query(u, null, null, null, null)) {
                assertTrue(c.moveToFirst());
                assertEquals("日本之旅.zip", c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)));
                assertEquals(r.zipFile.length(), c.getLong(c.getColumnIndexOrThrow(android.provider.OpenableColumns.SIZE)));
            }
            try (InputStream in = ctx.getContentResolver().openInputStream(u)) {
                assertEquals(sha(r.zipFile), BatchDocumentNameTest.sha(in));
            }
        }
        System.out.println("同名連續三次的實際位置：" + rel(ctx, first) + "｜" + rel(ctx, second) + "｜" + rel(ctx, third));
    }

    private static String rel(Context ctx, BatchExporter.Result r) {
        return "exports/" + r.zipFile.getParentFile().getName() + "/" + r.zipFile.getName();
    }

    private static JSONObject zipJson(BatchExporter.Result r) throws Exception {
        try (ZipFile zip = new ZipFile(r.zipFile);
             InputStream in = zip.getInputStream(zip.getEntry(r.albumName + "/" + r.albumName + ".json"))) {
            return new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test public void thousandPhotosGrowDigits() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        File one = jpeg(dir, "base.jpg", 9, null);
        List<File> files = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            File copy = new File(dir, String.format(Locale.US, "p%04d.jpg", i));
            Files.copy(one.toPath(), copy.toPath());
            files.add(copy);
        }
        List<PhotoItem> list = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
            list.add(new PhotoItem(Uri.fromFile(f), f.getName(), "image/jpeg", 1_700_000_000_000L + i * 1000L,
                    "exif_datetime_original", f.length(), 320, 240, i));
        }
        BatchExporter.Result r = BatchExporter.create(ctx, list, 1, named("大量"), null);
        try (ZipFile zip = new ZipFile(r.zipFile)) {
            assertTrue(zip.getEntry("大量/originals/大量_0001.jpg") != null);
            assertTrue(zip.getEntry("大量/originals/大量_1001.jpg") != null);
            assertTrue(zip.getEntry("大量/originals/大量_001.jpg") == null);
            assertEquals(ZipEntry.STORED, zip.getEntry("大量/originals/大量_1001.jpg").getMethod());
        }
        assertEquals(4, zipJson(r).getInt("photo_number_digits"));
        System.out.println("【1001 張】照片編號改為 4 位：大量_0001.jpg … 大量_1001.jpg");
    }

    @Test public void cleanupKeepsNewPackAndRemovesOld() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<File> files = mixedPhotos(workDir());
        BatchExporter.Result old = run(ctx, files, "舊的一包");
        long now = System.currentTimeMillis();
        old.zipFile.setLastModified(now - 30L * 3600 * 1000);
        // 打包新的一包時會先清理：此時舊包是「最近一包」，所以保留。
        BatchExporter.Result fresh = BatchExporter.create(ctx, items(ctx, files), 2, named("新的一包"), null);
        assertTrue(old.zipFile.exists());
        assertTrue(fresh.zipFile.exists());
        // 下次啟動時清理：舊包超過 24 小時且不是最近一包 → 清掉；新包保留。
        ExportCache.clean(ctx.getCacheDir(), System.currentTimeMillis());
        assertFalse("超過 24 小時的舊包被清掉", old.zipFile.exists());
        assertTrue("新的一包不會被刪", fresh.zipFile.exists());
        assertFalse(new File(fresh.zipFile.getPath() + ".part").exists());
        Uri u = ExportFileProvider.uriFor(ctx, fresh.zipFile.getParentFile().getName(), fresh.zipFile.getName());
        try (InputStream in = ctx.getContentResolver().openInputStream(u)) { assertTrue(in.read() >= 0); }
    }

    @Test public void failureLeavesNoPartialZip() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        File good = jpeg(dir, "good.jpg", 10, "2026:12:07 10:00:00");
        List<PhotoItem> list = items(ctx, java.util.Arrays.asList(good));
        File gone = new File(dir, "gone.jpg");
        list.add(new PhotoItem(Uri.fromFile(gone), "gone.jpg", "image/jpeg", 1_700_000_000_000L, "exif_datetime_original", 1, 10, 10, 1));
        try {
            BatchExporter.create(ctx, list, 1, named("失敗"), null);
            org.junit.Assert.fail("應該丟出例外");
        } catch (Exception expected) { /* 預期 */ }
        File exports = new File(ctx.getCacheDir(), "exports");
        String[] left = exports.list();
        assertTrue("失敗後不留半成品 ZIP：" + (left == null ? "" : String.join(",", left)), left == null || left.length == 0);
    }
}
