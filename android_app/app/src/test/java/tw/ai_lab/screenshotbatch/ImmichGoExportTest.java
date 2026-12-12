package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.ExifInterface;
import android.net.Uri;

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
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * themetest12：「支援 Immich-Go」匯出選項（originals/ 裡每張照片的 .json 旁檔＋相簿層
 * originals/metadata.json），以及合併功能對這些旁檔要能略過不出錯、張數上限要跟著調整。
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class ImmichGoExportTest {

    private File workDir() throws Exception {
        return Files.createTempDirectory("tuzhi-immich-go-").toFile();
    }

    private static File jpeg(File dir, String name, int seed, String exifTime, Double lat, Double lon) throws Exception {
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
        if (exifTime != null || lat != null) {
            ExifInterface ei = new ExifInterface(file.getAbsolutePath());
            if (exifTime != null) ei.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifTime);
            if (lat != null) {
                ei.setAttribute(ExifInterface.TAG_GPS_LATITUDE, dms(lat));
                ei.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, lat >= 0 ? "N" : "S");
                ei.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, dms(lon));
                ei.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, lon >= 0 ? "E" : "W");
            }
            ei.saveAttributes();
        }
        return file;
    }

    /** 十進位度數轉 EXIF 的度/分/秒有理數字串（android.media.ExifInterface 沒有 setLatLong 可用）。 */
    private static String dms(double decimalDegrees) {
        double abs = Math.abs(decimalDegrees);
        int deg = (int) abs;
        double minFull = (abs - deg) * 60;
        int min = (int) minFull;
        long secNumerator = Math.round((minFull - min) * 60 * 10000);
        return deg + "/1," + min + "/1," + secNumerator + "/10000";
    }

    private static PhotoItem item(File f, long captureMillis, int order) {
        return new PhotoItem(Uri.fromFile(f), f.getName(), "image/jpeg", captureMillis, "exif_datetime_original",
                f.length(), 320, 240, order);
    }

    private static List<ZipEntry> originalsEntries(File zipFile, String albumName) throws Exception {
        List<ZipEntry> result = new ArrayList<>();
        try (ZipFile zip = new ZipFile(zipFile)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.getName().startsWith(albumName + "/originals/")) result.add(e);
            }
        }
        return result;
    }

    private static JSONObject readEntryJson(File zipFile, String entryName) throws Exception {
        try (ZipFile zip = new ZipFile(zipFile);
             InputStream in = zip.getInputStream(zip.getEntry(entryName))) {
            assertNotNull("找不到條目：" + entryName, in);
            byte[] bytes = in.readAllBytes();
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    /** 不勾選時完全不受影響：originals/ 裡只有照片，沒有任何 .json。 */
    @Test public void disabledProducesNoSidecars() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<PhotoItem> photos = new ArrayList<>();
        photos.add(item(jpeg(dir, "a.jpg", 1, "2026:12:01 10:00:00", null, null), 1_764_000_000_000L, 0));
        photos.add(item(jpeg(dir, "b.jpg", 2, "2026:12:02 10:00:00", null, null), 1_764_100_000_000L, 1));
        MetadataOptions options = new MetadataOptions();
        options.batchName = "不勾選測試";
        options.immichGoEnabled = false;
        BatchExporter.Result r = BatchExporter.create(ctx, photos, 1, options, null);
        List<ZipEntry> originals = originalsEntries(r.zipFile, r.albumName);
        assertEquals(2, originals.size());
        for (ZipEntry e : originals) assertFalse(e.getName(), e.getName().endsWith(".json"));
    }

    /** 勾選時：每張照片多一個「照片完整檔名.json」，加上 originals/metadata.json，相簿 JSON 不受影響。 */
    @Test public void enabledWritesPerPhotoSidecarsAndAlbumMetadata() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<PhotoItem> photos = new ArrayList<>();
        photos.add(item(jpeg(dir, "a.jpg", 1, "2026:12:01 10:00:00", 35.681236, 139.767125), 1_764_000_000_000L, 0));
        photos.add(item(jpeg(dir, "b.jpg", 2, "2026:12:02 10:00:00", null, null), 1_764_100_000_000L, 1));
        MetadataOptions options = new MetadataOptions();
        options.batchName = "勾選測試";
        options.immichGoEnabled = true;
        BatchExporter.Result r = BatchExporter.create(ctx, photos, 1, options, null);

        List<ZipEntry> originals = originalsEntries(r.zipFile, r.albumName);
        // 2 張照片 + 2 個旁檔 + 1 個相簿 metadata.json = 5
        assertEquals(5, originals.size());

        String photo1Name = r.albumName + "_001.jpg";
        String photo2Name = r.albumName + "_002.jpg";
        JSONObject sidecar1 = readEntryJson(r.zipFile, r.albumName + "/originals/" + photo1Name + ".json");
        assertEquals(photo1Name, sidecar1.getString("title"));
        assertEquals(String.valueOf(1_764_000_000_000L / 1000L), sidecar1.getJSONObject("photoTakenTime").getString("timestamp"));
        assertTrue(sidecar1.getJSONObject("photoTakenTime").get("timestamp") instanceof String);
        assertTrue("有 GPS 的照片要有 geoData", sidecar1.has("geoData"));
        assertEquals(35.681236, sidecar1.getJSONObject("geoData").getDouble("latitude"), 0.0001);
        assertEquals(139.767125, sidecar1.getJSONObject("geoData").getDouble("longitude"), 0.0001);
        assertTrue(sidecar1.has("x_tuzhi_sha256"));

        JSONObject sidecar2 = readEntryJson(r.zipFile, r.albumName + "/originals/" + photo2Name + ".json");
        assertEquals(photo2Name, sidecar2.getString("title"));
        assertFalse("沒有 GPS 的照片不該有 geoData", sidecar2.has("geoData"));

        JSONObject albumMeta = readEntryJson(r.zipFile, r.albumName + "/originals/metadata.json");
        assertEquals(r.albumName, albumMeta.getString("title"));
    }

    /** 沒有拍攝時間（四層都沒命中）也要有 timestamp，不能整個缺欄位。 */
    @Test public void undatedPhotoStillGetsTimestampFallback() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<PhotoItem> photos = new ArrayList<>();
        photos.add(item(jpeg(dir, "nodate.jpg", 3, null, null, null), 0, 0));
        // 直接造一個沒有 captureTimeMillis 的 PhotoItem（模擬完全沒有時間來源）。
        PhotoItem noTime = new PhotoItem(Uri.fromFile(new File(dir, "nodate.jpg")), "nodate.jpg", "image/jpeg",
                null, null, photos.get(0).sizeBytes, 320, 240, 0);
        MetadataOptions options = new MetadataOptions();
        options.immichGoEnabled = true;
        BatchExporter.Result r = BatchExporter.create(ctx, List.of(noTime), 1, options, null);
        String name = r.albumName + "_001.jpg";
        JSONObject sidecar = readEntryJson(r.zipFile, r.albumName + "/originals/" + name + ".json");
        assertTrue(sidecar.getJSONObject("photoTakenTime").get("timestamp") instanceof String);
        assertTrue(Long.parseLong(sidecar.getJSONObject("photoTakenTime").getString("timestamp")) > 0);
    }

    /** 合併：來源包含 Immich-Go 旁檔也要正常合併，不出錯、不把旁檔當成照片。 */
    @Test public void mergeSkipsJsonSidecarsInOriginalsWithoutErrors() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<PhotoItem> photosA = new ArrayList<>();
        photosA.add(item(jpeg(dir, "a1.jpg", 11, "2026:12:01 09:00:00", null, null), 1_764_000_000_000L, 0));
        photosA.add(item(jpeg(dir, "a2.jpg", 12, "2026:12:01 09:05:00", null, null), 1_764_000_300_000L, 1));
        MetadataOptions optA = new MetadataOptions();
        optA.batchName = "合併來源A";
        optA.immichGoEnabled = true;
        BatchExporter.Result resultA = BatchExporter.create(ctx, photosA, 1, optA, null);

        File dir2 = workDir();
        List<PhotoItem> photosB = new ArrayList<>();
        photosB.add(item(jpeg(dir2, "b1.jpg", 13, "2026:12:02 09:00:00", null, null), 1_764_100_000_000L, 0));
        MetadataOptions optB = new MetadataOptions();
        optB.batchName = "合併來源B";
        optB.immichGoEnabled = true;
        BatchExporter.Result resultB = BatchExporter.create(ctx, photosB, 100, optB, null);

        List<AlbumMerger.Source> sources = new ArrayList<>();
        sources.add(AlbumMerger.fileSource(resultA.zipFile));
        sources.add(AlbumMerger.fileSource(resultB.zipFile));
        AlbumMerger.Result merged = AlbumMerger.merge(ctx, sources, "合併結果", 1, null, null);
        assertEquals(3, merged.photoCount);
        assertEquals(0, merged.duplicatesSkipped);
    }

    /** themetest13：來源有旁檔時，合併結果要把旁檔帶過來，title 換成新檔名，其他內容（含 geoData）照舊。 */
    @Test public void mergedZipCarriesSidecarForward() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<PhotoItem> photosA = new ArrayList<>();
        photosA.add(item(jpeg(dir, "c1.jpg", 21, "2026:12:03 09:00:00", 25.03, 121.56), 1_764_200_000_000L, 0));
        MetadataOptions optA = new MetadataOptions();
        optA.immichGoEnabled = true;
        BatchExporter.Result resultA = BatchExporter.create(ctx, photosA, 1, optA, null);

        List<AlbumMerger.Source> sources = new ArrayList<>();
        sources.add(AlbumMerger.fileSource(resultA.zipFile));
        AlbumMerger.Result merged = AlbumMerger.merge(ctx, sources, "", 1, null, null);
        List<ZipEntry> originals = originalsEntries(merged.zipFile, merged.albumName);
        // 1 張照片 + 1 個旁檔 + 1 個相簿 metadata.json
        assertEquals(3, originals.size());
        String photoEntry = null, metaEntry = null;
        for (ZipEntry e : originals) {
            if (e.getName().endsWith(".jpg")) photoEntry = e.getName();
            else if (e.getName().endsWith("/metadata.json")) metaEntry = e.getName();
        }
        assertNotNull("要有相簿層 metadata.json", metaEntry);
        JSONObject albumMeta = readEntryJson(merged.zipFile, metaEntry);
        assertEquals(merged.albumName, albumMeta.getString("title"));
        JSONObject sidecar = readEntryJson(merged.zipFile, photoEntry + ".json");
        assertEquals(new File(photoEntry).getName(), sidecar.getString("title"));
        assertTrue(sidecar.has("geoData"));
        assertEquals(25.03, sidecar.getJSONObject("geoData").getDouble("latitude"), 0.001);
    }

    /** themetest13：來源沒有勾選 Immich-Go 完全不受影響，合併結果仍然沒有旁檔（維持原本行為）。 */
    @Test public void mergeWithoutAnySidecarSourcesStaysWithoutSidecars() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<PhotoItem> photosA = new ArrayList<>();
        photosA.add(item(jpeg(dir, "d1.jpg", 31, "2026:12:04 09:00:00", null, null), 1_764_300_000_000L, 0));
        BatchExporter.Result resultA = BatchExporter.create(ctx, photosA, 1, new MetadataOptions(), null);

        List<AlbumMerger.Source> sources = new ArrayList<>();
        sources.add(AlbumMerger.fileSource(resultA.zipFile));
        AlbumMerger.Result merged = AlbumMerger.merge(ctx, sources, "", 1, null, null);
        List<ZipEntry> originals = originalsEntries(merged.zipFile, merged.albumName);
        assertEquals(1, originals.size());
        assertFalse(originals.get(0).getName().endsWith(".json"));
    }

    /**
     * themetest13：兩個來源合併，一個勾了 Immich-Go、一個沒勾——結果整本都要有旁檔，
     * 沒勾的那張用相簿 JSON 的 capture_time（帶時區偏移）重新產生一份。
     */
    @Test public void mergeRegeneratesSidecarForSourceWithoutOne() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dirA = workDir();
        List<PhotoItem> photosA = new ArrayList<>();
        photosA.add(item(jpeg(dirA, "e1.jpg", 41, "2026:12:05 09:00:00", null, null), 1_764_400_000_000L, 0));
        MetadataOptions optA = new MetadataOptions();
        optA.immichGoEnabled = true;
        BatchExporter.Result resultA = BatchExporter.create(ctx, photosA, 1, optA, null);

        File dirB = workDir();
        List<PhotoItem> photosB = new ArrayList<>();
        photosB.add(item(jpeg(dirB, "f1.jpg", 42, "2026:12:06 09:00:00", null, null), 1_764_500_000_000L, 0));
        BatchExporter.Result resultB = BatchExporter.create(ctx, photosB, 100, new MetadataOptions(), null);

        List<AlbumMerger.Source> sources = new ArrayList<>();
        sources.add(AlbumMerger.fileSource(resultA.zipFile));
        sources.add(AlbumMerger.fileSource(resultB.zipFile));
        AlbumMerger.Result merged = AlbumMerger.merge(ctx, sources, "", 1, null, null);
        assertEquals(2, merged.photoCount);
        List<ZipEntry> originals = originalsEntries(merged.zipFile, merged.albumName);
        long sidecarCount = originals.stream().filter(e -> e.getName().endsWith(".jpg.json")).count();
        assertEquals("兩張照片都要有旁檔（一張沿用、一張重新產生）", 2, sidecarCount);
        for (ZipEntry e : originals) {
            if (!e.getName().endsWith(".jpg.json")) continue;
            JSONObject sidecar = readEntryJson(merged.zipFile, e.getName());
            assertTrue(sidecar.has("photoTakenTime"));
            assertNotNull(sidecar.getJSONObject("photoTakenTime").getString("timestamp"));
        }
    }

    /** themetest13：有旁檔時合併上限改用跟單次匯出一樣低的那個，邏輯本身要正確（真的跑 30001 張太慢，直接驗證選的數字）。 */
    @Test public void mergeCapIsLowerWhenAnySidecarPresent() {
        assertEquals(BatchExporter.MAX_PHOTOS_IMMICH_GO, AlbumMerger.maxPhotosFor(true));
        assertEquals(AlbumMerger.MAX_PHOTOS, AlbumMerger.maxPhotosFor(false));
        assertTrue(AlbumMerger.maxPhotosFor(true) < AlbumMerger.maxPhotosFor(false));
    }

    /**
     * themetest13（技術長第 C 點）：圖知用 ACTION_OPEN_DOCUMENT 選照片，拿到的是系統相片
     * 文件提供者（com.android.providers.media.documents）的 document URI，不是
     * MediaStore.setRequireOriginal 能直接接受的 MediaStore URI。確認 originalUri 能把它
     * 換成對應的 MediaStore URI（這樣 setRequireOriginal 才真的有效，GPS 才不會被系統裁切）。
     * 注意：這裡只驗證 URI 換算本身對不對；在真機上真的讀到未裁切 GPS 這件事，
     * 需要實機（Redmi）測試，純 Robolectric 單元測試驗證不到這一層。
     */
    @Test public void originalUriConvertsMediaDocumentsUriToMediaStoreUri() {
        Context ctx = RuntimeEnvironment.getApplication();
        Uri documentUri = Uri.parse("content://com.android.providers.media.documents/document/image%3A12345");
        Uri result = BatchExporter.originalUri(ctx, documentUri);
        assertEquals("media", result.getAuthority());
        assertTrue(result.toString(), result.toString().startsWith(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString() + "/12345"));
    }

    /**
     * 不是系統相片文件提供者的 document URI（例如其他雲端硬碟）：不會硬換成 MediaStore URI，
     * 路徑（authority／path）維持原樣，不丟例外、不擋匯出
     * （MediaStore.setRequireOriginal 本身不檢查來源、只會在後面加查詢參數，不影響路徑）。
     */
    @Test public void originalUriFallsBackForUnknownDocumentProvider() {
        Context ctx = RuntimeEnvironment.getApplication();
        Uri documentUri = Uri.parse("content://com.example.cloud.documents/document/abc");
        Uri result = BatchExporter.originalUri(ctx, documentUri);
        assertEquals(documentUri.getAuthority(), result.getAuthority());
        assertEquals(documentUri.getPath(), result.getPath());
    }

    /** 勾選時單批照片數量上限要跟著調整（條目數兩倍），超過要有白話提示，不能直接崩潰或吃掉錯誤。 */
    @Test public void immichGoCapRejectsTooManyPhotosWithPlainLanguageMessage() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        File only = jpeg(dir, "only.jpg", 1, "2026:12:01 10:00:00", null, null);
        List<PhotoItem> photos = new ArrayList<>();
        for (int i = 0; i < BatchExporter.MAX_PHOTOS_IMMICH_GO + 1; i++) {
            photos.add(item(only, 1_764_000_000_000L + i, i));
        }
        MetadataOptions options = new MetadataOptions();
        options.immichGoEnabled = true;
        try {
            BatchExporter.create(ctx, photos, 1, options, null);
            fail("應該要擋下來，不能真的跑完");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(String.valueOf(BatchExporter.MAX_PHOTOS_IMMICH_GO)));
            assertTrue(e.getMessage(), e.getMessage().contains("張"));
        }
    }

    /** 不勾選時完全沒有這個上限（維持原本行為），同樣張數不該被擋下來。 */
    @Test public void capDoesNotApplyWhenDisabled() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        File only = jpeg(dir, "only.jpg", 1, "2026:12:01 10:00:00", null, null);
        List<PhotoItem> photos = new ArrayList<>();
        for (int i = 0; i < 5; i++) photos.add(item(only, 1_764_000_000_000L + i, i));
        MetadataOptions options = new MetadataOptions();
        options.immichGoEnabled = false;
        BatchExporter.Result r = BatchExporter.create(ctx, photos, 1, options, null);
        assertEquals(5, r.imageCount);
    }
}
