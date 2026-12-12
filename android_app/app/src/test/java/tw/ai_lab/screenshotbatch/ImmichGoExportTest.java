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
    @Test public void mergeSkipsJsonSidecarsInOriginals() throws Exception {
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

    /** 合併結果裡本來就沒有旁檔（合併不負責重做 Immich-Go 旁檔），確認不會誤把旁檔塞進結果。 */
    @Test public void mergedZipHasNoLeftoverSidecars() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File dir = workDir();
        List<PhotoItem> photosA = new ArrayList<>();
        photosA.add(item(jpeg(dir, "c1.jpg", 21, "2026:12:03 09:00:00", null, null), 1_764_200_000_000L, 0));
        MetadataOptions optA = new MetadataOptions();
        optA.immichGoEnabled = true;
        BatchExporter.Result resultA = BatchExporter.create(ctx, photosA, 1, optA, null);

        List<AlbumMerger.Source> sources = new ArrayList<>();
        sources.add(AlbumMerger.fileSource(resultA.zipFile));
        AlbumMerger.Result merged = AlbumMerger.merge(ctx, sources, "", 1, null, null);
        List<ZipEntry> originals = originalsEntries(merged.zipFile, merged.albumName);
        assertEquals(1, originals.size());
        assertFalse(originals.get(0).getName().endsWith(".json"));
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
