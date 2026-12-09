package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 合併 ZIP v1 核心測試：先用 BatchExporter.create 做出真的圖知相簿 ZIP（假照片），再合併，解開逐項驗證。
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class AlbumMergerTest {
    private static int batchCounter = 1;

    // ── 假照片與來源包 ───────────────────────────────────────────────────
    private static File jpeg(File dir, String name, int seed, String exif) throws Exception {
        int w = 160, h = 120;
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

    private static File dir() throws Exception { return Files.createTempDirectory("tuzhi-merge-").toFile(); }

    private static BatchExporter.Result pack(Context ctx, List<File> files, String name) throws Exception {
        List<PhotoItem> list = new ArrayList<>();
        int order = 0;
        for (File f : files) {
            Uri u = Uri.fromFile(f);
            PhotoTimeResolver.Metadata m = PhotoTimeResolver.read(ctx, u);
            list.add(new PhotoItem(u, m.displayName, m.mimeType, m.captureTime.millis, m.captureTime.source,
                    m.sizeBytes, m.widthPx, m.heightPx, order++));
        }
        MetadataOptions o = new MetadataOptions();
        o.batchName = name;
        return BatchExporter.create(ctx, list, batchCounter++, o, null);
    }

    private static AlbumMerger.Result merge(Context ctx, String name, File... zips) throws Exception {
        List<AlbumMerger.Source> sources = new ArrayList<>();
        for (File z : zips) sources.add(AlbumMerger.fileSource(z));
        return AlbumMerger.merge(ctx, sources, name, batchCounter++, null, null);
    }

    private static JSONObject jsonOf(File zipFile) throws Exception {
        try (ZipFile zip = new ZipFile(zipFile)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                if (entry.getName().endsWith(".json")) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        return new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    }
                }
            }
        }
        throw new AssertionError("沒有 JSON");
    }

    /** 合併包裡照片依序的 sha256。 */
    private static List<String> shaList(File zipFile) throws Exception {
        JSONArray images = jsonOf(zipFile).getJSONArray("images");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < images.length(); i++) out.add(images.getJSONObject(i).getString("sha256"));
        return out;
    }

    private static String sha(File f) throws Exception { return BatchDocumentNameTest.sha(f); }

    /** 以 entries 重新打一個 ZIP（用來做壞包、竄改包）。 */
    private static File zipOf(String name, Map<String, byte[]> entries) throws Exception {
        File f = new File(dir(), name);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return f;
    }

    private static Map<String, byte[]> readAll(File zipFile) throws Exception {
        Map<String, byte[]> map = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(zipFile)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                try (InputStream in = zip.getInputStream(entry)) { map.put(entry.getName(), in.readAllBytes()); }
            }
        }
        return map;
    }

    private static void assertRejected(AlbumMerger.Source s, String expectContains) throws Exception {
        try {
            AlbumMerger.merge(RuntimeEnvironment.getApplication(), Arrays.asList(s), "X", batchCounter++, null, null);
            fail("應該被拒絕");
        } catch (AlbumMerger.MergeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectContains));
        }
    }

    // 兩個相簿：A（12/05、12/07）、B（12/06、12/08）、各加一張沒時間的
    private File packA, packB;
    private List<File> photosA, photosB;

    private void makeAB(Context ctx) throws Exception {
        File da = dir(), db = dir();
        photosA = Arrays.asList(jpeg(da, "A1.jpg", 11, "2026:12:05 08:30:00"), jpeg(da, "A2.jpg", 12, "2026:12:07 15:30:00"), jpeg(da, "A_none.jpeg", 13, null));
        photosB = Arrays.asList(jpeg(db, "B1.jpg", 21, "2026:12:06 09:15:00"), jpeg(db, "B2.JPG", 22, "2026:12:08 18:00:00"));
        packA = pack(ctx, photosA, "DayA").zipFile;
        packB = pack(ctx, photosB, "DayB").zipFile;
    }

    // ── 案例 1：兩包不同照片 → 依拍攝時間交錯排序、重新編號 ───────────────
    @Test public void interleavesByCaptureTimeAndRenumbers() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        AlbumMerger.Result r = merge(ctx, "日本之旅", packA, packB);
        assertEquals("日本之旅", r.albumName);
        assertEquals(5, r.photoCount);
        assertEquals(0, r.duplicatesSkipped);
        assertEquals(1, r.undatedCount);
        JSONArray images = jsonOf(r.zipFile).getJSONArray("images");
        List<String> originals = new ArrayList<>();
        for (int i = 0; i < images.length(); i++) originals.add(images.getJSONObject(i).getString("original_name"));
        assertEquals(Arrays.asList("A1.jpg", "B1.jpg", "A2.jpg", "B2.JPG", "A_none.jpeg"), originals);
        String[] expected = {"日本之旅_001.jpg", "日本之旅_002.jpg", "日本之旅_003.jpg", "日本之旅_004.JPG", "日本之旅_005.jpeg"};
        for (int i = 0; i < 5; i++) {
            JSONObject img = images.getJSONObject(i);
            assertEquals(expected[i], img.getString("file_name"));
            assertEquals("originals/" + expected[i], img.getString("relative_path"));
            assertEquals(i + 1, img.getInt("sequence"));
            assertEquals(i + 1, img.getInt("page_number"));
        }
        assertTrue(images.getJSONObject(4).isNull("capture_time"));
        System.out.println("【交錯排序】" + originals + "；" + r.summary().replace('\n', ' '));
    }

    // ── 案例 2：同一張（sha256 相同）只留一張 ────────────────────────────
    @Test public void dedupBySha256KeepsOne() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        File shared = photosA.get(0); // A1 也放進另一個包（位元組完全相同）
        File d = dir();
        File copy = new File(d, "same_as_A1.jpg");
        Files.copy(shared.toPath(), copy.toPath());
        File packC = pack(ctx, Arrays.asList(copy, jpeg(d, "C1.jpg", 31, "2026:12:09 10:00:00")), "DayC").zipFile;
        AlbumMerger.Result r = merge(ctx, "日本之旅", packA, packC);
        assertEquals(4, r.photoCount); // A 三張 + C1，A1 重複只算一次
        assertEquals(1, r.duplicatesSkipped);
        assertTrue(r.summary().contains("已略過 1 張完全相同的照片"));
        List<String> shas = shaList(r.zipFile);
        assertEquals(shas.size(), new java.util.HashSet<>(shas).size());
        // 只是檔案內容相同才算重複：檔名不同但內容不同的照片不會被去掉
        AlbumMerger.Result r2 = merge(ctx, "日本之旅", packA, packB);
        assertEquals(0, r2.duplicatesSkipped);
    }

    // ── 案例 3：合併後再合併同一包 → 張數、順序不變 ────────────────────────
    @Test public void mergingAgainIsIdempotent() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        AlbumMerger.Result m = merge(ctx, "日本之旅", packA, packB);
        List<String> base = shaList(m.zipFile);
        assertEquals(5, base.size());
        for (AlbumMerger.Result again : Arrays.asList(
                merge(ctx, "日本之旅", m.zipFile),               // 單包再合
                merge(ctx, "日本之旅", m.zipFile, packA),        // 合併包＋來源包之一
                merge(ctx, "日本之旅", m.zipFile, m.zipFile),    // 同一包選兩次
                merge(ctx, "日本之旅", m.zipFile, packA, packB))) {
            assertEquals(5, again.photoCount);
            assertEquals(base, shaList(again.zipFile));
            JSONArray a = jsonOf(again.zipFile).getJSONArray("images");
            for (int i = 0; i < a.length(); i++) assertEquals("日本之旅_" + String.format("%03d", i + 1), a.getJSONObject(i).getString("file_name").replaceAll("\\.[A-Za-z]+$", ""));
        }
    }

    // ── 案例 4：不是圖知的 ZIP／壞 JSON → 拒絕並說明 ──────────────────────
    @Test public void rejectsNonTuzhiPackages() throws Exception {
        Map<String, byte[]> plain = new LinkedHashMap<>();
        plain.put("旅行/photo.jpg", new byte[]{1, 2, 3});
        assertRejected(AlbumMerger.fileSource(zipOf("plain.zip", plain)), "不是新格式，這版先不合併");

        Map<String, byte[]> oldFormat = new LinkedHashMap<>();
        oldFormat.put("batch/batch.json", "{\"schema_version\":\"1.0\",\"images\":[]}".getBytes(StandardCharsets.UTF_8));
        assertRejected(AlbumMerger.fileSource(zipOf("old.zip", oldFormat)), "不是新格式，這版先不合併");

        Map<String, byte[]> broken = new LinkedHashMap<>();
        broken.put("x/x.json", "{ 壞掉的 json".getBytes(StandardCharsets.UTF_8));
        assertRejected(AlbumMerger.fileSource(zipOf("broken.zip", broken)), "不是圖知相簿");

        File notZip = new File(dir(), "text.zip");
        Files.write(notZip.toPath(), "這不是 zip".getBytes(StandardCharsets.UTF_8));
        assertRejected(AlbumMerger.fileSource(notZip), "不是圖知相簿");

        Map<String, byte[]> noImages = new LinkedHashMap<>();
        noImages.put("x/x.json", "{\"package_type\":\"tuzhi_album\"}".getBytes(StandardCharsets.UTF_8));
        assertRejected(AlbumMerger.fileSource(zipOf("noimages.zip", noImages)), "不是圖知相簿");
    }

    @Test public void oneBadPackageRefusesWholeMergeAndLeavesNoLeftovers() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        Map<String, byte[]> plain = new LinkedHashMap<>();
        plain.put("a.txt", new byte[]{1});
        File bad = zipOf("not_tuzhi.zip", plain);
        try {
            merge(ctx, "X", packA, bad);
            fail();
        } catch (AlbumMerger.MergeException e) {
            assertTrue(e.getMessage().contains("not_tuzhi.zip"));
        }
        File[] work = new File(ctx.getCacheDir(), "work").listFiles();
        assertTrue("暫存要清乾淨", work == null || work.length == 0);
        // 只有成功產出的包在 exports（packA、packB 兩個來源）；沒有半成品
        for (File batch : new File(ctx.getCacheDir(), "exports").listFiles()) {
            for (File f : batch.listFiles()) assertFalse(f.getName(), f.getName().endsWith(".part"));
        }
    }

    // ── 案例 5、7：STORED、位元組相同、檔名與 JSON ─────────────────────────
    @Test public void storedBytesAndNamesAndJson() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        AlbumMerger.Result r = merge(ctx, "日本之旅", packA, packB);
        assertEquals("日本之旅.zip", r.zipFile.getName());
        JSONObject json = jsonOf(r.zipFile);
        List<File> all = new ArrayList<>(photosA);
        all.addAll(photosB);
        Map<String, String> sourceSha = new LinkedHashMap<>();
        for (File f : all) sourceSha.put(f.getName(), sha(f));
        try (ZipFile zip = new ZipFile(r.zipFile)) {
            List<String> names = new ArrayList<>();
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) names.add(e.nextElement().getName());
            for (String n : names) assertTrue(n, n.startsWith("日本之旅/"));
            assertEquals("日本之旅/日本之旅.pdf", names.get(0));
            assertEquals("日本之旅/日本之旅.json", names.get(1));
            assertEquals("日本之旅/README.txt", names.get(2));
            assertEquals(3 + 5, names.size());
            assertEquals(ZipEntry.DEFLATED, zip.getEntry(names.get(0)).getMethod());
            assertEquals(ZipEntry.DEFLATED, zip.getEntry(names.get(1)).getMethod());
            JSONArray images = json.getJSONArray("images");
            for (int i = 0; i < images.length(); i++) {
                JSONObject img = images.getJSONObject(i);
                ZipEntry entry = zip.getEntry("日本之旅/originals/" + img.getString("file_name"));
                assertEquals("照片必須 STORED", ZipEntry.STORED, entry.getMethod());
                assertEquals(entry.getSize(), entry.getCompressedSize());
                String actual;
                try (InputStream in = zip.getInputStream(entry)) { actual = BatchDocumentNameTest.sha(in); }
                assertEquals("與來源照片位元組相同", sourceSha.get(img.getString("original_name")), actual);
                assertEquals(actual, img.getString("sha256"));
                assertNotEquals("origin 是原本打包的相簿，不是合併包", json.getString("set_id"), img.getString("origin_set_id"));
            }
            // PDF 是真的 PDF，頁數＝張數
            try (InputStream in = zip.getInputStream(zip.getEntry(names.get(0)))) {
                byte[] pdf = in.readAllBytes();
                assertEquals("%PDF-1.4", new String(pdf, 0, 8, StandardCharsets.US_ASCII));
                assertTrue(new String(pdf, StandardCharsets.ISO_8859_1).contains("/Count 5"));
            }
        }
        // JSON 根層
        assertEquals("日本之旅", json.getString("album_name"));
        assertFalse(json.getBoolean("album_name_is_default"));
        assertEquals("tuzhi_album", json.getString("package_type"));
        assertEquals(2, json.getInt("format_version"));
        assertEquals(5, json.getInt("photo_count"));
        assertEquals(5, json.getInt("image_count"));
        assertEquals(1, json.getInt("undated_count"));
        assertEquals(3, json.getInt("photo_number_digits"));
        UUID.fromString(json.getString("set_id"));
        JSONObject range = json.getJSONObject("date_range");
        assertTrue(range.getString("first").startsWith("2026-12-05T08:30:00"));
        assertTrue(range.getString("last").startsWith("2026-12-08T18:00:00"));
        JSONArray from = json.getJSONArray("merged_from");
        assertEquals(2, from.length());
        assertEquals(jsonOf(packA).getString("set_id"), from.getJSONObject(0).getString("set_id"));
        assertEquals(jsonOf(packB).getString("set_id"), from.getJSONObject(1).getString("set_id"));
        assertEquals("DayA", from.getJSONObject(0).getString("album_name"));
        assertEquals(3, from.getJSONObject(0).getInt("photo_count"));
        assertFalse("merged_from 不放檔案路徑", from.toString().contains(".zip") || from.toString().contains("/"));
        assertEquals(0, json.getJSONObject("merge_stats").getInt("duplicates_skipped"));
        assertEquals(2, json.getJSONObject("merge_stats").getInt("source_count"));
        for (String key : new String[]{"schema_version", "batch_id", "ordering", "pdf", "images", "created_at", "time_zone", "app_version", "album_folder", "photo_folder"}) {
            assertTrue("既有欄位 " + key, json.has(key));
        }
        // 欄位集合與正常打包的包一致（只多不少）
        JSONObject normal = jsonOf(packA);
        java.util.Iterator<String> keys = normal.keys();
        while (keys.hasNext()) { String k = keys.next(); assertTrue("合併包缺欄位 " + k, json.has(k)); }
    }

    // ── 案例 6：原本的包沒被改 ────────────────────────────────────────────
    @Test public void sourcePackagesAreNotTouched() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        String a = sha(packA), b = sha(packB);
        long ma = packA.lastModified(), mb = packB.lastModified();
        merge(ctx, "日本之旅", packA, packB);
        assertEquals(a, sha(packA));
        assertEquals(b, sha(packB));
        assertEquals(ma, packA.lastModified());
        assertEquals(mb, packB.lastModified());
    }

    @Test public void defaultNameUsesFirstCaptureDate() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        AlbumMerger.Result r = merge(ctx, "", packA, packB);
        assertEquals("圖知_20261205", r.albumName);
        assertEquals("圖知_20261205.zip", r.zipFile.getName());
        assertTrue(jsonOf(r.zipFile).getBoolean("album_name_is_default"));
        assertFalse(jsonOf(r.zipFile).has("batch_name"));
        // 名字被清理（禁用字元、前後空白）
        assertEquals("日本之旅", merge(ctx, "  日本/之:旅? ", packA).albumName);
    }

    // ── JSON 與實際檔案不符 ─────────────────────────────────────────────
    @Test public void jsonMismatchActualFileWinsAndWarns() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        Map<String, byte[]> entries = readAll(packA);
        String top = "DayA/";
        JSONObject json = new JSONObject(new String(entries.get(top + "DayA.json"), StandardCharsets.UTF_8));
        JSONArray images = json.getJSONArray("images");
        // ① 第 1 筆 sha 寫錯；② 第 2 筆檔案從包裡拿掉；③ 多一張清單沒列的檔案
        String wrongSha = "0".repeat(64);
        images.getJSONObject(0).put("sha256", wrongSha);
        String removed = images.getJSONObject(1).getString("file_name");
        entries.remove(top + "originals/" + removed);
        entries.put(top + "originals/extra.jpg", Files.readAllBytes(jpeg(dir(), "extra.jpg", 99, null).toPath()));
        entries.put(top + "DayA.json", json.toString().getBytes(StandardCharsets.UTF_8));
        File tampered = zipOf("DayA_tampered.zip", entries);
        String realSha0 = sha(photosA.get(0));
        AlbumMerger.Result r = merge(ctx, "測試", tampered);
        assertEquals(3, r.photoCount); // 原 3 張 -1（檔案不在）+1（多的）= 3
        JSONArray out = jsonOf(r.zipFile).getJSONArray("images");
        List<String> shas = shaList(r.zipFile);
        assertTrue("以實際檔案為準", shas.contains(realSha0));
        assertFalse(shas.contains(wrongSha));
        String all = String.join("\n", r.warnings);
        assertTrue(all, all.contains("sha256 不符"));
        assertTrue(all, all.contains("包裡沒有這個檔案"));
        assertTrue(all, all.contains("清單沒列的照片 extra.jpg"));
        assertEquals(out.length(), r.photoCount);
    }

    // ── 安全：Zip Slip ────────────────────────────────────────────────────
    @Test public void zipSlipPathsAreReducedToLastSegment() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        Map<String, byte[]> entries = readAll(packB);
        String top = "DayB/";
        String firstName = null;
        Map<String, byte[]> evil = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            String n = e.getKey();
            if (n.startsWith(top + "originals/")) {
                String last = n.substring(n.lastIndexOf('/') + 1);
                if (firstName == null) firstName = last;
                evil.put("../../../evil/originals/" + last, e.getValue());
            } else evil.put(n, e.getValue());
        }
        File slip = zipOf("slip.zip", evil);
        File marker = new File(slip.getParentFile().getParentFile().getParentFile(), "evil");
        AlbumMerger.Result r = merge(ctx, "安全", slip);
        assertEquals(2, r.photoCount);
        assertFalse("不能寫到 ZIP 路徑以外", marker.exists());
        // 結果包裡路徑乾淨
        try (ZipFile zip = new ZipFile(r.zipFile)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                String n = e.nextElement().getName();
                assertTrue(n, n.startsWith("安全/") && !n.contains(".."));
            }
        }
    }

    // ── 空間、取消、大小上限 ───────────────────────────────────────────────
    @Test public void notEnoughSpaceIsExplainedBeforeAnyWork() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        AlbumMerger.Source huge = new AlbumMerger.Source() {
            @Override public String displayName() { return "超大.zip"; }
            @Override public long sizeBytes() { return Long.MAX_VALUE / 8; }
            @Override public InputStream open() { throw new AssertionError("空間不足時不該開始讀"); }
        };
        try {
            AlbumMerger.merge(ctx, Arrays.asList(huge), "X", batchCounter++, null, null);
            fail();
        } catch (AlbumMerger.MergeException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("空間不足"));
        }
        assertEquals((long) (1000 * AlbumMerger.SPACE_FACTOR), AlbumMerger.estimateNeededBytes(Arrays.asList(new AlbumMerger.Source() {
            @Override public String displayName() { return "x"; }
            @Override public long sizeBytes() { return 1000; }
            @Override public InputStream open() { return null; }
        })));
    }

    @Test public void cancelCleansEverything() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        File[] before = new File(ctx.getCacheDir(), "exports").listFiles();
        for (int stopAt : new int[]{0, 1, 3}) {
            final int[] calls = {0};
            List<AlbumMerger.Source> sources = Arrays.asList(AlbumMerger.fileSource(packA), AlbumMerger.fileSource(packB));
            try {
                AlbumMerger.merge(ctx, sources, "取消", batchCounter++, null, () -> calls[0]++ >= stopAt_(stopAt));
                fail("應該被取消 (stopAt=" + stopAt + ")");
            } catch (AlbumMerger.CancelledException expected) {
                // ok
            }
            File[] work = new File(ctx.getCacheDir(), "work").listFiles();
            assertTrue("取消後暫存要清乾淨", work == null || work.length == 0);
            File[] after = new File(ctx.getCacheDir(), "exports").listFiles();
            assertEquals("取消後不留半成品", before.length, after.length);
        }
    }

    private static int stopAt_(int n) { return n; }

    @Test public void cancelDuringPdfStage() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        final boolean[] inPdf = {false};
        try {
            AlbumMerger.merge(ctx, Arrays.asList(AlbumMerger.fileSource(packA), AlbumMerger.fileSource(packB)), "取消", batchCounter++,
                    (cur, total, msg) -> { if (msg.startsWith("正在重做 PDF")) inPdf[0] = true; },
                    () -> inPdf[0]);
            fail();
        } catch (AlbumMerger.CancelledException expected) { }
        File[] work = new File(ctx.getCacheDir(), "work").listFiles();
        assertTrue(work == null || work.length == 0);
    }

    @Test public void progressIsReported() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        List<String> msgs = new ArrayList<>();
        AlbumMerger.merge(ctx, Arrays.asList(AlbumMerger.fileSource(packA), AlbumMerger.fileSource(packB)), "進度", batchCounter++,
                (c, t, m) -> msgs.add(m), null);
        assertTrue(msgs.toString(), msgs.get(0).startsWith("正在檢查相簿 1/2"));
        boolean read = false;
        for (String m : msgs) read |= m.startsWith("正在讀取第 1/2 個相簿");
        assertTrue(msgs.toString(), read);
        assertTrue(msgs.get(msgs.size() - 1).contains("寫入新的 ZIP"));
    }

    // ── 快速預檢：壞包在讀任何照片之前就擋下 ───────────────────────────────
    @Test public void badPackageIsRejectedBeforeAnyPhotoIsRead() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        makeAB(ctx);
        final int[] opens = {0};
        AlbumMerger.Source good = new AlbumMerger.Source() {
            @Override public String displayName() { return packA.getName(); }
            @Override public long sizeBytes() { return packA.length(); }
            @Override public InputStream open() throws java.io.IOException { opens[0]++; return new java.io.FileInputStream(packA); }
            @Override public File file() { return packA; }
        };
        Map<String, byte[]> plain = new LinkedHashMap<>();
        plain.put("a.txt", new byte[]{1});
        try {
            AlbumMerger.merge(ctx, Arrays.asList(good, AlbumMerger.fileSource(zipOf("not_tuzhi.zip", plain))), "X", batchCounter++, null, null);
            fail();
        } catch (AlbumMerger.MergeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not_tuzhi.zip"));
        }
        assertEquals("預檢要在讀第一個包之前就擋下", 0, opens[0]);
    }

    // ── 同一秒（或都沒時間）：依原檔名、再依 sha256，和選檔順序無關 ─────────
    @Test public void tiesAreOrderedByNameThenShaIndependentOfInputOrder() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d1 = dir(), d2 = dir(), d3 = dir(), d4 = dir();
        File x = jpeg(d1, "X.jpg", 41, "2026:12:10 10:00:00");
        File y = jpeg(d2, "Y.jpg", 42, "2026:12:10 10:00:00");
        File u1 = jpeg(d1, "U1.jpg", 43, null);
        File u2 = jpeg(d2, "U2.jpg", 44, null);
        // 同時間、同原檔名、內容不同：靠 sha256 決定
        File s1 = jpeg(d3, "SAME.jpg", 45, "2026:12:10 10:00:00");
        File s2 = jpeg(d4, "SAME.jpg", 46, "2026:12:10 10:00:00");
        File p1 = pack(ctx, Arrays.asList(x, u1, s1), "P1").zipFile;
        File p2 = pack(ctx, Arrays.asList(y, u2, s2), "P2").zipFile;
        List<String> expectedShaOfSame = Arrays.asList(sha(s1), sha(s2));
        java.util.Collections.sort(expectedShaOfSame);
        List<List<String>> results = new ArrayList<>();
        List<List<String>> shaResults = new ArrayList<>();
        for (File[] order : new File[][]{{p1, p2}, {p2, p1}}) {
            JSONArray images = jsonOf(merge(ctx, "順序", order).zipFile).getJSONArray("images");
            List<String> names = new ArrayList<>();
            List<String> shas = new ArrayList<>();
            for (int i = 0; i < images.length(); i++) {
                names.add(images.getJSONObject(i).getString("original_name"));
                shas.add(images.getJSONObject(i).getString("sha256"));
            }
            results.add(names);
            shaResults.add(shas);
        }
        // 時間相同 → 原檔名（SAME、SAME、X、Y）；沒時間的最後 → 原檔名（U1、U2）
        assertEquals(Arrays.asList("SAME.jpg", "SAME.jpg", "X.jpg", "Y.jpg", "U1.jpg", "U2.jpg"), results.get(0));
        assertEquals("選檔順序不同，結果要一樣", results.get(0), results.get(1));
        assertEquals("選檔順序不同，結果要一樣（含 sha256 排序）", shaResults.get(0), shaResults.get(1));
        assertEquals("兩張 SAME 依 sha256 由小到大", expectedShaOfSame, shaResults.get(0).subList(0, 2));
        // 結果再合併仍不變
        File m = merge(ctx, "順序", p1, p2).zipFile;
        assertEquals(shaResults.get(0), shaList(merge(ctx, "順序", m).zipFile));
        assertEquals(shaResults.get(0), shaList(merge(ctx, "順序", p2, m, p1).zipFile));
    }
}
