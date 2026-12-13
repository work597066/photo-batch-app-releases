package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Executor;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * themetest14（01 指示，99 定的原則）：
 * 二、GPS 從「已複製進 ZIP 的照片檔」讀；「照片帶位置」關掉時整包不帶位置，只拿掉 GPS 欄位、不重新壓縮。
 *     合併重生的旁檔：geoData 從照片檔補；capture_time 沒偏移時用 capture_time_local 當台北時間。
 * 三、合併在背景做完、原畫面已被收掉：新畫面跳出「合併完成」，儲存／分享可用。
 * 四、「支援 Immich-Go」會記住。
 * 一、第一次打開（含從舊版升級）就問位置權限；打包不再問。
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class Themetest14Test {
    private static int batch = 700;

    @After public void tearDown() {
        ExportCache.PROTECTED.clear();
        MergeFlow.RUNNING.set(false);
        MergeOutcomeStore.liveListener = null;
    }

    // ── 小工具 ───────────────────────────────────────────────────────────
    private static File project(String path) {
        File here = new File(System.getProperty("user.dir"));
        File root = new File(here, "app/src/main/res/values/themes.xml").isFile() ? here : here.getParentFile();
        return new File(root, path);
    }

    private static File dir() throws Exception { return Files.createTempDirectory("t14").toFile(); }

    private static File jpeg(File dir, String name, int seed, String exifTime, Double lat, Double lon) throws Exception {
        int w = 320, h = 240;
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Random r = new Random(seed);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | r.nextInt(0xFFFFFF);
        bm.setPixels(px, 0, w, 0, 0, w, h);
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) { assertTrue(bm.compress(Bitmap.CompressFormat.JPEG, 85, out)); }
        bm.recycle();
        ExifInterface ei = new ExifInterface(f.getAbsolutePath());
        if (exifTime != null) ei.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifTime);
        ei.setAttribute(ExifInterface.TAG_MAKE, "Xiaomi");
        if (lat != null) {
            ei.setAttribute(ExifInterface.TAG_GPS_LATITUDE, dms(lat));
            ei.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, lat >= 0 ? "N" : "S");
            ei.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, dms(lon));
            ei.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, lon >= 0 ? "E" : "W");
            ei.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "12/1");
            ei.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, "0");
        }
        ei.saveAttributes();
        return f;
    }

    private static String dms(double d) {
        double abs = Math.abs(d);
        int deg = (int) abs;
        double minFull = (abs - deg) * 60;
        int min = (int) minFull;
        long sec = Math.round((minFull - min) * 60 * 10000);
        return deg + "/1," + min + "/1," + sec + "/10000";
    }

    private static PhotoItem item(Context ctx, File f, int order) throws Exception {
        Uri u = Uri.fromFile(f);
        PhotoTimeResolver.Metadata m = PhotoTimeResolver.read(ctx, u);
        return new PhotoItem(u, m.displayName, m.mimeType, m.captureTime.millis, m.captureTime.source, m.sizeBytes, m.widthPx, m.heightPx, order);
    }

    private static MetadataOptions options(boolean immichGo, boolean location) {
        MetadataOptions o = new MetadataOptions();
        o.immichGoEnabled = immichGo;
        o.includeLocation = location;
        o.selectedFields.add("gps_latitude");
        o.selectedFields.add("gps_longitude");
        o.selectedFields.add("geography");
        return o;
    }

    private static Map<String, byte[]> unzip(File zip) throws Exception {
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (ZipFile z = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> e = z.entries();
            while (e.hasMoreElements()) {
                ZipEntry entry = e.nextElement();
                try (InputStream in = z.getInputStream(entry)) { out.put(entry.getName(), in.readAllBytes()); }
            }
        }
        return out;
    }

    private static String only(Map<String, byte[]> files, String suffix) {
        String found = null;
        for (String name : files.keySet()) if (name.endsWith(suffix)) { assertNull("只該有一個 " + suffix, found); found = name; }
        assertNotNull("找不到 " + suffix, found);
        return found;
    }

    private static File toTemp(byte[] bytes, String name) throws Exception {
        File f = new File(dir(), name);
        Files.write(f.toPath(), bytes);
        return f;
    }

    /** JPEG 的壓縮影像資料：第一個 SOS（FFDA）到檔尾。只改 EXIF 時這一段必須一個 byte 都不變。 */
    private static byte[] scanData(byte[] jpeg) {
        for (int i = 2; i + 1 < jpeg.length; i++) {
            if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == 0xDA) {
                byte[] out = new byte[jpeg.length - i];
                System.arraycopy(jpeg, i, out, 0, out.length);
                return out;
            }
        }
        throw new AssertionError("不是 JPEG：找不到 SOS");
    }

    private static int[] pixels(byte[] jpeg) {
        Bitmap bm = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        assertNotNull(bm);
        int[] px = new int[bm.getWidth() * bm.getHeight()];
        bm.getPixels(px, 0, bm.getWidth(), 0, 0, bm.getWidth(), bm.getHeight());
        return px;
    }

    private static String sha256(byte[] bytes) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static JSONObject albumJson(Map<String, byte[]> files) throws Exception {
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            String n = e.getKey();
            if (n.endsWith(".json") && !n.contains("/originals/")) return new JSONObject(new String(e.getValue(), StandardCharsets.UTF_8));
        }
        throw new AssertionError("找不到相簿 JSON");
    }

    // ── 二、GPS ─────────────────────────────────────────────────────────
    /** 旁檔、相簿 JSON 的 GPS 都等於 ZIP 裡那張照片的 GPS。 */
    @Test public void sidecarAndAlbumJsonGpsComeFromThePhotoInsideTheZip() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = dir();
        List<PhotoItem> items = new ArrayList<>();
        items.add(item(ctx, jpeg(d, "taipei.jpg", 1, "2026:03:15 14:22:10", 25.0478, 121.5319), 0));
        BatchExporter.Result r = BatchExporter.create(ctx, items, batch++, options(true, true), null);
        Map<String, byte[]> files = unzip(r.zipFile);
        File photo = toTemp(files.get(only(files, "_001.jpg")), "p.jpg");
        float[] ll = new float[2];
        assertTrue("ZIP 裡的照片要有 GPS", new ExifInterface(photo.getAbsolutePath()).getLatLong(ll));
        JSONObject sidecar = new JSONObject(new String(files.get(only(files, "_001.jpg.json")), StandardCharsets.UTF_8));
        assertTrue(sidecar.has("geoData"));
        assertEquals(ll[0], sidecar.getJSONObject("geoData").getDouble("latitude"), 1e-5);
        assertEquals(ll[1], sidecar.getJSONObject("geoData").getDouble("longitude"), 1e-5);
        assertEquals(12.0, sidecar.getJSONObject("geoData").getDouble("altitude"), 1e-6);
        assertFalse("診斷欄位不能留下", sidecar.has("x_tuzhi_gps_debug"));
        JSONObject meta = albumJson(files).getJSONArray("images").getJSONObject(0).getJSONObject("metadata");
        assertEquals(ll[0], meta.getJSONObject("gps_latitude").getDouble("value"), 1e-5);
        assertEquals(ll[1], meta.getJSONObject("gps_longitude").getDouble("value"), 1e-5);
    }

    /** 99：開關關掉＝整包都不帶位置；只拿掉位置欄位，像素與壓縮資料完全不變，其他 EXIF 保留。 */
    @Test public void locationOffRemovesGpsOnlyWithoutRecompressing() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = dir();
        File source = jpeg(d, "taipei.jpg", 2, "2026:03:15 14:22:10", 25.0478, 121.5319);
        byte[] before = Files.readAllBytes(source.toPath());
        List<PhotoItem> items = new ArrayList<>();
        items.add(item(ctx, source, 0));
        BatchExporter.Result r = BatchExporter.create(ctx, items, batch++, options(true, false), null);
        assertEquals(0, r.locationNotRemovedCount);
        Map<String, byte[]> files = unzip(r.zipFile);
        byte[] after = files.get(only(files, "_001.jpg"));
        File photo = toTemp(after, "p.jpg");
        ExifInterface exif = new ExifInterface(photo.getAbsolutePath());
        assertFalse("照片不能再有 GPS", exif.getLatLong(new float[2]));
        for (String tag : BatchExporter.gpsTags()) assertNull("GPS 欄位要全部拿掉：" + tag, exif.getAttribute(tag));
        assertEquals("其他 EXIF 要保留", "Xiaomi", exif.getAttribute(ExifInterface.TAG_MAKE));
        assertEquals("拍攝時間要保留", "2026:03:15 14:22:10", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL));
        assertArrayEquals("壓縮影像資料一個 byte 都不能變（沒有重新壓縮）", scanData(before), scanData(after));
        assertArrayEquals("移除前後像素一致", pixels(before), pixels(after));
        JSONObject sidecar = new JSONObject(new String(files.get(only(files, "_001.jpg.json")), StandardCharsets.UTF_8));
        assertFalse("旁檔不帶位置", sidecar.has("geoData"));
        JSONObject image = albumJson(files).getJSONArray("images").getJSONObject(0);
        assertEquals("not_provided", image.getJSONObject("metadata").getJSONObject("gps_latitude").getString("status"));
        assertEquals("sha256 要照 ZIP 裡的檔案重算", sha256(after), image.getString("sha256"));
        assertEquals(sha256(after), sidecar.getString("x_tuzhi_sha256"));
        assertEquals("手機原檔不能被改", sha256(before), sha256(Files.readAllBytes(source.toPath())));
    }

    @Test public void locationOffLeavesPhotosWithoutGpsByteForByte() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File source = jpeg(dir(), "nogps.jpg", 3, "2026:03:15 14:22:10", null, null);
        byte[] before = Files.readAllBytes(source.toPath());
        List<PhotoItem> items = new ArrayList<>();
        items.add(item(ctx, source, 0));
        BatchExporter.Result r = BatchExporter.create(ctx, items, batch++, options(false, false), null);
        Map<String, byte[]> files = unzip(r.zipFile);
        assertArrayEquals("本來就沒有 GPS 的照片原封不動", before, files.get(only(files, "_001.jpg")));
    }

    // ── 二-5、合併重生的旁檔 ─────────────────────────────────────────────
    /** 重生旁檔的 photoTakenTime＝capture_time 的秒數；geoData 從合併包裡的照片檔補。 */
    @Test public void regeneratedSidecarUsesCaptureTimeSecondsAndPhotoGps() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<PhotoItem> a = new ArrayList<>();
        a.add(item(ctx, jpeg(dir(), "a.jpg", 4, "2026:03:15 14:22:10", 25.0478, 121.5319), 0));
        File zipA = BatchExporter.create(ctx, a, batch++, options(false, true), null).zipFile; // 沒旁檔
        List<PhotoItem> b = new ArrayList<>();
        b.add(item(ctx, jpeg(dir(), "b.jpg", 5, "2026:05:01 09:00:00", null, null), 0));
        File zipB = BatchExporter.create(ctx, b, batch++, options(true, true), null).zipFile; // 有旁檔
        String captureTime = albumJson(unzip(zipA)).getJSONArray("images").getJSONObject(0).getString("capture_time");

        List<AlbumMerger.Source> sources = new ArrayList<>();
        sources.add(AlbumMerger.fileSource(zipA));
        sources.add(AlbumMerger.fileSource(zipB));
        AlbumMerger.Result m = AlbumMerger.merge(ctx, sources, "合併", batch++, null, null);
        Map<String, byte[]> files = unzip(m.zipFile);
        JSONObject first = new JSONObject(new String(files.get(only(files, "_001.jpg.json")), StandardCharsets.UTF_8));
        assertEquals("photoTakenTime 要等於 capture_time 的秒數",
                String.valueOf(OffsetDateTime.parse(captureTime).toEpochSecond()),
                first.getJSONObject("photoTakenTime").getString("timestamp"));
        assertTrue("重生的旁檔要從照片檔補 geoData", first.has("geoData"));
        assertEquals(25.0478, first.getJSONObject("geoData").getDouble("latitude"), 1e-4);
        JSONObject second = new JSONObject(new String(files.get(only(files, "_002.jpg.json")), StandardCharsets.UTF_8));
        assertFalse("沒有 GPS 的照片不憑空生出位置", second.has("geoData"));
    }

    /** capture_time 沒有時區偏移：用 capture_time_local 當台北時間換算，不能變成「現在」。 */
    @Test public void regeneratedSidecarTreatsOffsetlessTimeAsTaipei() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        List<PhotoItem> a = new ArrayList<>();
        a.add(item(ctx, jpeg(dir(), "a.jpg", 6, "2026:03:15 14:22:10", null, null), 0));
        File zipA = stripOffsets(BatchExporter.create(ctx, a, batch++, options(false, true), null).zipFile);
        List<PhotoItem> b = new ArrayList<>();
        b.add(item(ctx, jpeg(dir(), "b.jpg", 7, "2026:05:01 09:00:00", null, null), 0));
        File zipB = BatchExporter.create(ctx, b, batch++, options(true, true), null).zipFile;
        List<AlbumMerger.Source> sources = new ArrayList<>();
        sources.add(AlbumMerger.fileSource(zipA));
        sources.add(AlbumMerger.fileSource(zipB));
        AlbumMerger.Result m = AlbumMerger.merge(ctx, sources, "合併", batch++, null, null);
        Map<String, byte[]> files = unzip(m.zipFile);
        JSONObject first = new JSONObject(new String(files.get(only(files, "_001.jpg.json")), StandardCharsets.UTF_8));
        long expected = LocalDateTime.parse("2026-03-15T14:22:10").atZone(ZoneId.of("Asia/Taipei")).toEpochSecond();
        assertEquals(String.valueOf(expected), first.getJSONObject("photoTakenTime").getString("timestamp"));
    }

    /** 把相簿 JSON 裡的 capture_time 換成沒有偏移的寫法（模擬別處產生、只有牆上時間的資料）。 */
    private static File stripOffsets(File zip) throws Exception {
        Map<String, byte[]> files = unzip(zip);
        File out = new File(dir(), zip.getName());
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                byte[] data = e.getValue();
                String n = e.getKey();
                if (n.endsWith(".json") && !n.contains("/originals/")) {
                    JSONObject root = new JSONObject(new String(data, StandardCharsets.UTF_8));
                    JSONArray images = root.getJSONArray("images");
                    for (int i = 0; i < images.length(); i++) {
                        JSONObject im = images.getJSONObject(i);
                        String t = im.optString("capture_time", null);
                        if (t != null && t.length() >= 19) im.put("capture_time", t.substring(0, 19));
                    }
                    data = root.toString(2).getBytes(StandardCharsets.UTF_8);
                }
                z.putNextEntry(new ZipEntry(n));
                z.write(data);
                z.closeEntry();
            }
        }
        return out;
    }

    // ── 三、合併完成時畫面已被收掉 ───────────────────────────────────────
    private static final class Host implements MergeFlow.Host {
        final Activity activity;
        Runnable deferred;
        boolean busy;
        int nextBatch = batch + 200;
        Host(Activity a) { activity = a; }
        @Override public Activity activity() { return activity; }
        @Override public boolean isBusy() { return busy; }
        @Override public void setBusy(boolean b, String s) { busy = b; }
        @Override public void onMergeFinished(BatchExporter.Result r) { }
        @Override public void saveZip() { }
        @Override public void shareZip() { }
        @Override public int nextBatchNumber() { return nextBatch; }
        @Override public void rememberBatchNumber(int n) { nextBatch = n; }
        @Override public Executor executor() { return r -> deferred = r; }
    }

    private static Intent picked(File... zips) {
        Intent data = new Intent();
        ClipData clip = null;
        for (File z : zips) {
            ClipData.Item it = new ClipData.Item(Uri.fromFile(z));
            if (clip == null) clip = new ClipData("zips", new String[]{"application/zip"}, it);
            else clip.addItem(it);
        }
        data.setClipData(clip);
        return data;
    }

    private static void collectText(View v, StringBuilder out) {
        if (v instanceof TextView) out.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collectText(((ViewGroup) v).getChildAt(i), out);
    }

    private static String textOf(AlertDialog d) {
        StringBuilder sb = new StringBuilder();
        collectText(d.getWindow().getDecorView(), sb);
        return sb.toString();
    }

    private static Button buttonWithText(View root, String text) {
        if (root instanceof Button && text.contentEquals(((Button) root).getText())) return (Button) root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            Button b = buttonWithText(((ViewGroup) root).getChildAt(i), text);
            if (b != null) return b;
        }
        return null;
    }

    private static void grantLocation() {
        Application app = RuntimeEnvironment.getApplication();
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.ACCESS_MEDIA_LOCATION);
    }

    /** Activity 已 destroyed 時合併才完成：新 Activity 跳出「合併完成」、儲存／分享可用；領取後清掉、ZIP 資料夾不被啟動清快取刪掉。 */
    @Test public void mergeFinishingAfterActivityDestroyedIsShownByNewActivity() throws Exception {
        grantLocation(); // 不讓第一次的位置說明混進這個測試
        Context ctx = RuntimeEnvironment.getApplication();
        List<PhotoItem> a = new ArrayList<>();
        a.add(item(ctx, jpeg(dir(), "a.jpg", 8, "2026:03:15 14:22:10", null, null), 0));
        List<PhotoItem> b = new ArrayList<>();
        b.add(item(ctx, jpeg(dir(), "b.jpg", 9, "2026:05:01 09:00:00", null, null), 0));
        File zipA = BatchExporter.create(ctx, a, batch++, options(false, true), null).zipFile;
        File zipB = BatchExporter.create(ctx, b, batch++, options(false, true), null).zipFile;

        ActivityController<Activity> old = Robolectric.buildActivity(Activity.class).setup();
        old.get().setTheme(R.style.Theme_Tuzhi_Dialog);
        Host host = new Host(old.get());
        MergeFlow flow = new MergeFlow(host);
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, picked(zipA, zipB));
        pressPositive(flow, "背景合併");
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue("合併開始後是「進行中」", MergeFlow.RUNNING.get());
        // 系統把畫面收掉（例如去回訊息、記憶體不足）
        flow.onDestroy();
        old.pause().stop().destroy();
        // 背景合併現在才做完
        assertNotNull(host.deferred);
        host.deferred.run();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(MergeFlow.RUNNING.get());
        MergeOutcomeStore.Outcome pending = MergeOutcomeStore.load(ctx);
        assertNotNull("畫面不在了，結果要先存起來", pending);
        assertEquals(MergeOutcomeStore.OK, pending.kind);
        File zip = pending.result.zipFile;
        assertTrue(zip.isFile());

        // 啟動清快取不能刪掉還沒領取的那一包（就算它不是最新、也超過 24 小時）
        assertTrue(zip.getParentFile().setLastModified(System.currentTimeMillis() - 3 * ExportCache.KEEP_MILLIS));
        assertTrue(zip.setLastModified(System.currentTimeMillis() - 3 * ExportCache.KEEP_MILLIS));
        ExportCache.clean(ctx.getCacheDir(), System.currentTimeMillis());
        assertTrue("還沒領取的 ZIP 要留著", zip.isFile());

        // 使用者回到圖知：新的主畫面
        ExportCache.PROTECTED.clear(); // 模擬程序重開：保護名單只能靠存檔重建
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).create();
        assertTrue("新畫面一建立就要從存檔重建保護名單（早於啟動清快取）", ExportCache.PROTECTED.contains(zip.getParentFile().getName()));
        controller.start().postCreate(null).resume().visible();
        MainActivity fresh = controller.get();
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(shown);
        String text = textOf(shown);
        assertTrue(text, text.contains("合併完成"));
        assertTrue(text, text.contains("已合併 2 包，共 2 張"));
        assertNotNull("結果視窗要有儲存", fresh.mergeFlow().resultSaveButton());
        assertNotNull("結果視窗要有分享", fresh.mergeFlow().resultShareButton());
        assertNotNull("主畫面的最新一包要恢復", fresh.latestResult());
        assertEquals(zip, fresh.latestResult().zipFile);
        View content = fresh.findViewById(android.R.id.content);
        assertTrue("主畫面的「儲存 ZIP」可以按", buttonWithText(content, "儲存 ZIP 到手機").isEnabled());
        assertTrue("主畫面的「分享 ZIP」可以按", buttonWithText(content, "分享 ZIP").isEnabled());
        assertNull("領取後清掉", MergeOutcomeStore.load(ctx));

        // 再開一次不會又跳出來
        ShadowAlertDialog.reset();
        Robolectric.buildActivity(MainActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        AlertDialog again = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue("已領取的結果不再出現", again == null || !textOf(again).contains("合併完成"));
    }

    /** 失敗與取消也一樣存起來，新畫面用原本的說明告訴使用者。 */
    @Test public void cancelledAndFailedOutcomesAreAlsoShownLater() throws Exception {
        grantLocation();
        Context ctx = RuntimeEnvironment.getApplication();
        MergeOutcomeStore.saveFailed(ctx, "「舊版相簿.zip」不是新格式，這版先不合併。");
        Robolectric.buildActivity(MainActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        String text = textOf(ShadowAlertDialog.getLatestAlertDialog());
        assertTrue(text, text.contains("無法合併") && text.contains("舊版相簿.zip"));
        assertNull(MergeOutcomeStore.load(ctx));

        MergeOutcomeStore.saveCancelled(ctx);
        Robolectric.buildActivity(MainActivity.class).setup();
        assertNull(MergeOutcomeStore.load(ctx));
    }

    /** 結果還在、但 ZIP 已經被刪：不跳出不能用的視窗，改用白話說明。 */
    @Test public void missingZipIsExplainedInsteadOfShowingABrokenDialog() throws Exception {
        grantLocation();
        Context ctx = RuntimeEnvironment.getApplication();
        AlbumMerger.Result gone = new AlbumMerger.Result("BATCH_999", "不見了", new File(ctx.getCacheDir(), "exports/BATCH_999/不見了.zip"),
                3, 0, 0, 2, new ArrayList<>());
        MergeOutcomeStore.saveOk(ctx, gone);
        ShadowAlertDialog.reset();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(d == null || !textOf(d).contains("合併完成"));
        assertNull(activity.latestResult());
        assertNull(MergeOutcomeStore.load(ctx));
    }

    // ── 四、Immich-Go 選項要記住 ─────────────────────────────────────────
    /** 99 定案：Immich-Go 預設打勾；在意的人自己取消，取消後會記住。 */
    @Test public void immichGoOnByDefaultAndUncheckSurvivesRestart() throws Exception {
        grantLocation();
        MainActivity first = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertTrue("預設打勾", first.metadataOptions().immichGoEnabled);
        MetadataOptions chosen = new MetadataOptions();
        chosen.immichGoEnabled = false;
        Intent result = new Intent().putExtra("result_options", chosen.toJson().toString());
        first.onActivityResult(104 /* REQUEST_METADATA_SETTINGS */, Activity.RESULT_OK, result);
        View content = first.findViewById(android.R.id.content);
        StringBuilder all = new StringBuilder();
        collectText(content, all);
        assertTrue(all.toString(), all.toString().contains(MainActivity.SETTINGS_APPLIED_STATUS));
        MainActivity reopened = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertFalse("重新開啟後要記得取消過 Immich-Go", reopened.metadataOptions().immichGoEnabled);
    }

    // ── 一、第一次打開就問位置權限（99：只按一次）────────────────────────
    private static String screenText(Activity a) {
        StringBuilder sb = new StringBuilder();
        collectText(a.findViewById(android.R.id.content), sb);
        return sb.toString();
    }

    private static String[] requested(Activity a) {
        org.robolectric.shadows.ShadowActivity.PermissionsRequest r = shadowOf(a).getLastRequestedPermission();
        return r == null ? null : r.requestedPermissions;
    }

    /** 第一次打開：直接跳系統詢問（不先跳圖知自己的視窗），主畫面寫白話說明；第二次不再問。 */
    @Test public void firstLaunchAsksOnceWithSingleSystemPrompt() throws Exception {
        ShadowAlertDialog.reset();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertArrayEquals("一打開就向系統要：讀取照片＋照片位置（同一次詢問）", new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION}, requested(activity));
        assertNull("不再先跳圖知自己的說明視窗（只按一次）", ShadowAlertDialog.getLatestAlertDialog());
        // themetest16（01）：正式版開機會檢查更新。等檢查做完（已是最新或連不上都算沒有新版），說明仍要在。
        long until = System.currentTimeMillis() + 30_000;
        while (activity.isCheckingUpdate() && System.currentTimeMillis() < until) {
            Thread.sleep(50);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertFalse("開機的檢查更新要在時限內結束", activity.isCheckingUpdate());
        assertTrue(screenText(activity), screenText(activity).contains(PhotoLocation.INTRO_STATUS));

        grantLocation();
        activity.onRequestPermissionsResult(105, new String[]{Manifest.permission.ACCESS_MEDIA_LOCATION},
                new int[]{android.content.pm.PackageManager.PERMISSION_GRANTED});
        assertTrue(PhotoLocation.active(RuntimeEnvironment.getApplication()));
        assertTrue(screenText(activity).contains(PhotoLocation.GRANTED_STATUS));

        MainActivity again = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertNull("第二次打開不再問", requested(again));
    }

    /** 從舊版升級（已經有舊的設定）：跟全新安裝一樣，第一次打開就問。 */
    @Test public void upgradeFromOldVersionAsksLikeAFreshInstall() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        ctx.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).edit()
                .putBoolean("media_location_asked", true).putInt("next_batch_number", 9).commit();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertArrayEquals(new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION}, requested(activity));
    }

    /** 99 定案（12/13）脫鉤：第一次沒給，之後到手機設定打開權限，下一包自動帶地點，圖知這邊不用再動。 */
    @Test public void grantingLaterWorksWithoutTouchingSettings() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        activity.onRequestPermissionsResult(105, PhotoLocation.requestedPermissions(),
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED, android.content.pm.PackageManager.PERMISSION_DENIED,
                        android.content.pm.PackageManager.PERMISSION_DENIED});
        assertTrue("客人按什麼都不改圖知的設定", PhotoLocation.enabled(ctx));
        assertFalse(PhotoLocation.active(ctx));
        grantLocation();
        assertTrue("之後給了權限就自動帶地點", PhotoLocation.active(ctx));
    }

    /** 讀取照片給了、照片位置沒給：仍算沒有位置，不能誤判成已允許。 */
    @Test public void photosGrantedButLocationNotCountsAsNoLocation() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        shadowOf((Application) RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES);
        activity.onRequestPermissionsResult(105, PhotoLocation.requestedPermissions(),
                new int[]{android.content.pm.PackageManager.PERMISSION_GRANTED, android.content.pm.PackageManager.PERMISSION_DENIED});
        assertFalse(PhotoLocation.active(RuntimeEnvironment.getApplication()));
    }

    /** Android 14「允許有限存取」：手機不給位置 → 主畫面用白話說是「只允許部分照片」，不跳去系統設定。 */
    @Test public void partialPhotoAccessShowsPlainHint() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        shadowOf(activity).getNextStartedActivity(); // 第一次打開的系統詢問本身
        shadowOf((Application) RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        activity.onRequestPermissionsResult(105, PhotoLocation.requestedPermissions(), new int[]{
                android.content.pm.PackageManager.PERMISSION_DENIED, android.content.pm.PackageManager.PERMISSION_GRANTED,
                android.content.pm.PackageManager.PERMISSION_DENIED});
        assertTrue(PhotoLocation.partialPhotos(activity));
        assertFalse(PhotoLocation.active(activity));
        String status = screenText(activity);
        assertTrue(status, status.contains("只允許部分照片") && status.contains("全部允許"));
        assertNull("部分照片不是拒絕，不跳去系統設定", shadowOf(activity).getNextStartedActivity());
    }

    @Test public void refusingAtFirstLaunchStillWorksAndKeepsSettingOn() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        activity.onRequestPermissionsResult(105, new String[]{Manifest.permission.ACCESS_MEDIA_LOCATION},
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
        Context ctx = RuntimeEnvironment.getApplication();
        assertTrue("脫鉤：設定維持打勾", PhotoLocation.enabled(ctx));
        assertFalse("手機沒給，這段時間不帶地點", PhotoLocation.active(ctx));
        assertTrue(screenText(activity).contains(PhotoLocation.DENIED_STATUS));
        MainActivity again = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertNull("拒絕後也不再追問", requested(again));
    }

    @Test public void alreadyGrantedSkipsTheQuestion() throws Exception {
        grantLocation();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertNull(requested(activity));
        assertTrue(PhotoLocation.active(RuntimeEnvironment.getApplication()));
    }

    /** 打包、合併流程裡不再問位置權限：主畫面只有第一次說明那一處會要求權限。 */
    @Test public void packagingNeverAsksForLocation() throws Exception {
        String main = new String(Files.readAllBytes(project("app/src/main/java/tw/ai_lab/screenshotbatch/MainActivity.java").toPath()),
                StandardCharsets.UTF_8);
        int count = main.split("requestPermissions\\(", -1).length - 1;
        assertEquals("MainActivity 只有第一次打開會要求權限", 1, count);
        assertFalse(main.contains("maybeRequestMediaLocation"));
        String merge = new String(Files.readAllBytes(project("app/src/main/java/tw/ai_lab/screenshotbatch/MergeFlow.java").toPath()),
                StandardCharsets.UTF_8);
        assertFalse("合併不問權限", merge.contains("requestPermissions"));
    }

    @Test public void settingsSwitchIsOnByDefaultAndDecoupled() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        Intent intent = new Intent(ctx, MetadataSettingsActivity.class).putExtra("options", new MetadataOptions().toJson().toString());
        MetadataSettingsActivity settings = Robolectric.buildActivity(MetadataSettingsActivity.class, intent).setup().get();
        assertEquals(PhotoLocation.SWITCH_LABEL, settings.locationCheck().getText().toString());
        assertTrue("預設打勾，就算手機還沒給權限", settings.locationCheck().isChecked());
        settings.locationCheck().performClick();
        assertFalse("取消打勾＝不給 GPS，立刻記住", PhotoLocation.enabled(ctx));
        settings.locationCheck().performClick();
        assertTrue(PhotoLocation.enabled(ctx));
        String[] asked = shadowOf(settings).getLastRequestedPermission().requestedPermissions;
        assertArrayEquals(new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION}, asked);
        settings.onRequestPermissionsResult(MetadataSettingsActivity.REQUEST_LOCATION, asked, new int[]{
                android.content.pm.PackageManager.PERMISSION_DENIED, android.content.pm.PackageManager.PERMISSION_DENIED,
                android.content.pm.PackageManager.PERMISSION_DENIED});
        assertTrue("手機沒給也不取消客人的勾", settings.locationCheck().isChecked());
        grantLocation();
        assertTrue(PhotoLocation.active(ctx));
    }

    /** 按最新視窗的主要按鈕；按的是「開始合併」時，接著在取名視窗填名字、按「建立」。 */
    private static void pressPositive(MergeFlow flow, String album) {
        android.widget.Button button = ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE);
        boolean startsMerge = "開始合併".contentEquals(button.getText());
        button.performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        if (!startsMerge) return;
        AlertDialog names = flow.nameDialog();
        ((android.widget.EditText) names.getWindow().getDecorView().findViewWithTag(NameDialog.TAG_ALBUM)).setText(album);
        names.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }
}
