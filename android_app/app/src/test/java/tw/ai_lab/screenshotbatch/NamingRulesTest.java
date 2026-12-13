package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.ExifInterface;
import android.net.Uri;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** themetest15：相簿名與照片名分開、＋年月、取名視窗。 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class NamingRulesTest {
    private static int batch = 700;
    private static int colour = 10;

    private static File jpeg(File dir, String name, String exif) throws Exception {
        File f = new File(dir, name);
        Bitmap b = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000 | (colour += 37) * 911);
        try (FileOutputStream out = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 90, out); }
        Files.write(f.toPath(), new byte[]{(byte) colour, (byte) (colour >> 8)}, java.nio.file.StandardOpenOption.APPEND);
        if (exif != null) {
            ExifInterface ei = new ExifInterface(f.getAbsolutePath());
            ei.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exif);
            ei.saveAttributes();
        }
        return f;
    }

    private static PhotoItem item(File f, Long millis, String source, int order) {
        return new PhotoItem(Uri.fromFile(f), f.getName(), "image/jpeg", millis, source, f.length(), 32, 24, order);
    }

    private static PhotoItem read(Context ctx, File f, int order) throws Exception {
        PhotoTimeResolver.Metadata m = PhotoTimeResolver.read(ctx, Uri.fromFile(f));
        return item(f, m.captureTime.millis, m.captureTime.source, order);
    }

    private static MetadataOptions names(String album, String photo, boolean same, boolean month) {
        MetadataOptions o = new MetadataOptions();
        o.batchName = album;
        o.photoName = photo;
        o.sameName = same;
        o.withMonth = month;
        o.immichGoEnabled = true;
        return o;
    }

    private static List<String> entries(File zipFile) throws Exception {
        List<String> names = new ArrayList<>();
        try (ZipFile zip = new ZipFile(zipFile)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) names.add(e.nextElement().getName());
        }
        return names;
    }

    private static JSONObject json(File zipFile, String entry) throws Exception {
        try (ZipFile zip = new ZipFile(zipFile); InputStream in = zip.getInputStream(zip.getEntry(entry))) {
            return new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static AlbumMerger.Result merge(Context ctx, MetadataOptions names, File... zips) throws Exception {
        List<AlbumMerger.Source> sources = new ArrayList<>();
        for (File z : zips) sources.add(AlbumMerger.fileSource(z));
        return AlbumMerger.merge(ctx, sources, names, batch++, null, null);
    }

    @Test public void photoNameAndMonthOnlyChangePhotoFiles() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("nr1").toFile();
        long modified = java.time.ZonedDateTime.parse("2026-11-20T10:00:00+08:00[Asia/Taipei]").toInstant().toEpochMilli();
        List<PhotoItem> items = Arrays.asList(
                read(ctx, jpeg(d, "a.jpg", "2026:12:03 10:12:00"), 0),
                item(jpeg(d, "b.jpg", null), modified, "document_last_modified_fallback", 1));
        BatchExporter.Result r = BatchExporter.create(ctx, items, batch++, names("日本之旅", "京都", false, true), null);
        assertEquals("日本之旅.zip", r.zipFile.getName());
        List<String> e = entries(r.zipFile);
        assertTrue(e.toString(), e.contains("日本之旅/日本之旅.pdf"));
        assertTrue(e.toString(), e.contains("日本之旅/originals/京都_202612_002.jpg"));
        assertTrue("只有檔案修改時間的不加年月：" + e, e.contains("日本之旅/originals/京都_001.jpg"));
        assertEquals("京都_202612_002.jpg",
                json(r.zipFile, "日本之旅/originals/京都_202612_002.jpg.json").getString("title"));
        assertEquals("日本之旅", json(r.zipFile, "日本之旅/originals/metadata.json").getString("title"));
        JSONObject root = json(r.zipFile, "日本之旅/日本之旅.json");
        assertEquals("京都", root.getString("photo_name_prefix"));
        assertTrue(root.getBoolean("photo_name_with_month"));
        assertFalse(root.getJSONArray("images").getJSONObject(0).getBoolean("name_has_month"));
        assertTrue(root.getJSONArray("images").getJSONObject(1).getBoolean("name_has_month"));
    }

    @Test public void mergeAddsMonthToAllWhenAnySourceHasIt() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("nr2").toFile();
        File with = BatchExporter.create(ctx, Collections.singletonList(read(ctx, jpeg(d, "a.jpg", "2026:11:03 10:00:00"), 0)),
                batch++, names("甲", "", true, true), null).zipFile;
        File without = BatchExporter.create(ctx, Collections.singletonList(read(ctx, jpeg(d, "b.jpg", "2026:12:04 10:00:00"), 0)),
                batch++, names("乙", "", true, false), null).zipFile;
        AlbumMerger.Result r = merge(ctx, names("", "", true, false), with, without);
        List<String> e = entries(r.zipFile);
        assertEquals("圖知.zip", r.zipFile.getName());
        assertTrue(e.toString(), e.contains("圖知/originals/圖知_202611_001.jpg"));
        assertTrue(e.toString(), e.contains("圖知/originals/圖知_202612_002.jpg"));
        assertTrue(json(r.zipFile, "圖知/圖知.json").getBoolean("photo_name_with_month"));

        AlbumMerger.Result plain = merge(ctx, names("旅行", "京都", false, false), without);
        assertTrue(entries(plain.zipFile).contains("旅行/originals/京都_001.jpg"));
        assertFalse(json(plain.zipFile, "旅行/旅行.json").getBoolean("photo_name_with_month"));
    }

    @Test public void dialogDefaultsLockPhotoNameAndShowExample() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        final MetadataOptions[] got = new MetadataOptions[1];
        AlertDialog dialog = NameDialog.show(activity, Arrays.asList("IMG_1.jpg"), "202612", "jpg", 3, o -> got[0] = o, null);
        android.view.View root = dialog.getWindow().getDecorView();
        EditText album = root.findViewWithTag(NameDialog.TAG_ALBUM);
        EditText photo = root.findViewWithTag(NameDialog.TAG_PHOTO);
        CheckBox month = root.findViewWithTag(NameDialog.TAG_MONTH);
        CheckBox same = root.findViewWithTag(NameDialog.TAG_SAME);
        TextView example = root.findViewWithTag(NameDialog.TAG_EXAMPLE);
        assertFalse(month.isChecked());
        assertTrue(same.isChecked());
        assertFalse(photo.isEnabled());
        assertEquals("照片檔名　圖知_001.jpg", example.getText().toString());
        album.setText("日本之旅");
        assertEquals("日本之旅", photo.getText().toString());
        month.setChecked(true);
        assertEquals("照片檔名　日本之旅_202612_001.jpg", example.getText().toString());
        same.setChecked(false);
        assertTrue(photo.isEnabled());
        assertEquals("", photo.getText().toString());
        assertEquals("圖知", photo.getHint().toString());
        assertEquals("照片檔名　圖知_202612_001.jpg", example.getText().toString());
        photo.setText("京都");
        assertEquals("照片檔名　京都_202612_001.jpg", example.getText().toString());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("日本之旅", got[0].batchName);
        assertEquals("京都", got[0].photoName);
        assertFalse(got[0].sameName);
        assertTrue(got[0].withMonth);
    }

    @Test public void namesAreNotStored() throws Exception {
        String saved = names("日本之旅", "京都", false, true).toJson().toString();
        assertFalse(saved, saved.contains("日本之旅"));
        assertFalse(saved, saved.contains("京都"));
        assertEquals("", MetadataOptions.fromJson("{\"batch_name\":\"舊的\"}").batchName);
    }
}
