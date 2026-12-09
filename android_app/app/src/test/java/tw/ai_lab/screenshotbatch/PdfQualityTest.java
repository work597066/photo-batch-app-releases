package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 新 PDF（圖知自己寫：縮圖 JPEG＋無損頁尾）與「舊行為模擬」（原解析度、Flate 無損，等同 PdfDocument 的做法）對照。
 * 舊 PDF 是模擬值：Robolectric 沒有真的 PdfDocument。設 STEP2_OUT 時把兩個 PDF 留下來給 pdfinfo／qpdf／poppler 檢查。
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class PdfQualityTest {

    static final class Sample {
        final String name; final File file; Sample(String n, File f) { name = n; file = f; }
    }

    static List<Sample> samples(File originals) throws Exception {
        List<Sample> list = new ArrayList<>();
        list.add(new Sample("橫 4000x3000", TestImages.jpeg(originals, "p_001.jpg", 4000, 3000, 1, ExifInterface.ORIENTATION_NORMAL, "2026:12:07 10:00:00")));
        list.add(new Sample("直 3000x4000", TestImages.jpeg(originals, "p_002.jpg", 3000, 4000, 2, ExifInterface.ORIENTATION_NORMAL, "2026:12:07 11:00:00")));
        list.add(new Sample("EXIF轉90度(像素4000x3000)", TestImages.jpeg(originals, "p_003.jpg", 4000, 3000, 3, ExifInterface.ORIENTATION_ROTATE_90, "2026:12:07 12:00:00")));
        list.add(new Sample("小圖 800x600", TestImages.jpeg(originals, "p_004.jpg", 800, 600, 4, ExifInterface.ORIENTATION_NORMAL, "2026:12:07 13:00:00")));
        list.add(new Sample("透明PNG 1200x900", TestImages.png(originals, "p_005.png", 1200, 900, 5, true)));
        return list;
    }

    static List<PhotoItem> items(List<Sample> samples) {
        List<PhotoItem> items = new ArrayList<>();
        for (int i = 0; i < samples.size(); i++) {
            File f = samples.get(i).file;
            PhotoItem item = new PhotoItem(Uri.fromFile(f), f.getName(), "image/jpeg", 1_700_000_000_000L + i, "exif_datetime_original", f.length(), 0, 0, i);
            item.outputFilename = f.getName();
            items.add(item);
        }
        return items;
    }

    /** 舊行為模擬：原解析度解碼＋轉正，RGB 無損 Flate 放進 PDF；版面與頁尾與新版同一套。 */
    static long[] writeOldSimulation(List<Sample> samples, File pdfFile) throws Exception {
        long[] sizes = new long[samples.size()];
        long before = 0;
        try (AlbumPdfWriter pdf = new AlbumPdfWriter(pdfFile)) {
            for (int i = 0; i < samples.size(); i++) {
                File f = samples.get(i).file;
                Bitmap full = BitmapFactory.decodeFile(f.getAbsolutePath());
                int o = BatchExporter.exifOrientation(f);
                Bitmap shown = full;
                if (o == ExifInterface.ORIENTATION_ROTATE_90) {
                    Matrix m = new Matrix(); m.setRotate(90);
                    shown = Bitmap.createBitmap(full, 0, 0, full.getWidth(), full.getHeight(), m, true);
                    full.recycle();
                }
                Bitmap flat = shown;
                if (shown.hasAlpha()) {
                    flat = Bitmap.createBitmap(shown.getWidth(), shown.getHeight(), Bitmap.Config.ARGB_8888);
                    flat.eraseColor(0xFFFFFFFF);
                    new android.graphics.Canvas(flat).drawBitmap(shown, 0, 0, null);
                    shown.recycle();
                }
                float scale = 792f / Math.max(flat.getWidth(), flat.getHeight());
                int pw = Math.max(1, Math.round(flat.getWidth() * scale));
                int ph = Math.max(1, Math.round(flat.getHeight() * scale));
                AlbumPdfWriter.Image img = new AlbumPdfWriter.Image(flat.getWidth(), flat.getHeight(), "FlateDecode", BatchExporter.flateRgb(flat));
                flat.recycle();
                pdf.addPage(pw, ph, SealSpec.PDF_BAND_HEIGHT, img, BatchExporter.renderFooterBand(pw, i + 1, samples.size()));
                long now = pdfFile.length();
                sizes[i] = now - before;
                before = now;
            }
        }
        return sizes;
    }

    static List<int[]> mediaBoxes(File pdf) throws Exception {
        String text = new String(Files.readAllBytes(pdf.toPath()), StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("/MediaBox \\[0 0 (\\d+) (\\d+)\\]").matcher(text);
        List<int[]> boxes = new ArrayList<>();
        while (m.find()) boxes.add(new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))});
        return boxes;
    }

    static List<int[]> imageSizes(File pdf, String filter) throws Exception {
        String text = new String(Files.readAllBytes(pdf.toPath()), StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("/Width (\\d+) /Height (\\d+) /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /" + filter).matcher(text);
        List<int[]> sizes = new ArrayList<>();
        while (m.find()) sizes.add(new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))});
        return sizes;
    }

    @Test public void sizingRules() {
        assertArrayEquals(new int[]{2160, 1620}, BatchExporter.pdfPhotoTargetSize(4000, 3000));
        assertArrayEquals(new int[]{2160, 2880}, BatchExporter.pdfPhotoTargetSize(3000, 4000));
        assertArrayEquals(new int[]{800, 600}, BatchExporter.pdfPhotoTargetSize(800, 600));
        assertArrayEquals(new int[]{1080, 2400}, BatchExporter.pdfPhotoTargetSize(1080, 2400));
        assertArrayEquals(new int[]{1080, 4320}, BatchExporter.pdfPhotoTargetSize(3000, 12000));
        assertArrayEquals(new int[]{2160, 1620}, BatchExporter.pdfPhotoTargetSize(16320, 12240));
        assertEquals(1, BatchExporter.sampleSizeFor(4000, 3000, 2160, 1620));
        assertEquals(4, BatchExporter.sampleSizeFor(16320, 12240, 2160, 1620));
        assertEquals(2, BatchExporter.sampleSizeFor(8160, 6120, 2160, 1620));
        assertEquals(1, BatchExporter.sampleSizeFor(800, 600, 800, 600));
    }

    @Test public void newPdfVersusOldSimulation() throws Exception {
        File root = Files.createTempDirectory("tuzhi-pdf-").toFile();
        File originals = new File(root, "originals");
        assertTrue(originals.mkdirs());
        List<Sample> samples = samples(originals);
        List<PhotoItem> items = items(samples);

        File newPdf = new File(root, "new.pdf");
        long[] newSizes = new long[samples.size()];
        final long[] before = {0};
        long t0 = System.nanoTime();
        BatchExporter.createPdf(items, originals, newPdf, (page, total) -> {
            long now = newPdf.length();
            newSizes[page - 1] = now - before[0];
            before[0] = now;
        });
        long newMs = (System.nanoTime() - t0) / 1_000_000;
        long t1 = System.nanoTime();
        File oldPdf = new File(root, "old_sim.pdf");
        long[] oldSizes = writeOldSimulation(samples, oldPdf);
        long oldMs = (System.nanoTime() - t1) / 1_000_000;

        List<int[]> boxNew = mediaBoxes(newPdf), boxOld = mediaBoxes(oldPdf);
        int[][] expected = {{792, 630}, {594, 828}, {594, 828}, {792, 630}, {792, 630}};
        assertEquals(expected.length, boxNew.size());
        for (int i = 0; i < expected.length; i++) {
            assertArrayEquals("第 " + (i + 1) + " 頁", expected[i], boxNew.get(i));
            assertArrayEquals(expected[i], boxOld.get(i));
        }
        List<int[]> px = imageSizes(newPdf, "DCTDecode");
        int[][] expectedPx = {{2160, 1620}, {2160, 2880}, {2160, 2880}, {800, 600}, {1200, 900}};
        for (int i = 0; i < expectedPx.length; i++) assertArrayEquals("照片像素 " + (i + 1), expectedPx[i], px.get(i));
        List<int[]> bands = imageSizes(newPdf, "FlateDecode");
        assertArrayEquals(new int[]{792 * 4, 36 * 4}, bands.get(0));
        assertArrayEquals(new int[]{594 * 4, 36 * 4}, bands.get(1));

        long newTotal = newPdf.length(), oldTotal = oldPdf.length();
        StringBuilder table = new StringBuilder("PDF 大小對照（舊＝模擬：原解析度 Flate 無損）\n");
        for (int i = 0; i < samples.size(); i++) {
            table.append(String.format(Locale.US, "  第%d頁 %-24s 舊(模擬) %8.2f MB   新 %7.0f KB   照片 %dx%d\n", i + 1, samples.get(i).name,
                    oldSizes[i] / 1048576.0, newSizes[i] / 1024.0, px.get(i)[0], px.get(i)[1]));
        }
        table.append(String.format(Locale.US, "  總計 舊(模擬) %.2f MB　新 %.2f MB（%.1f%%）；產生時間 舊模擬 %d ms／新 %d ms\n",
                oldTotal / 1048576.0, newTotal / 1048576.0, newTotal * 100.0 / oldTotal, oldMs, newMs));
        System.out.println(table);
        assertTrue("新 PDF 應該小很多", newTotal * 4 < oldTotal);

        String out = System.getenv("STEP2_OUT");
        if (out != null) {
            File dir = new File(out);
            dir.mkdirs();
            Files.copy(newPdf.toPath(), new File(dir, "new.pdf").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(oldPdf.toPath(), new File(dir, "old_sim.pdf").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.write(new File(dir, "size_table.txt").toPath(), table.toString().getBytes(StandardCharsets.UTF_8));
            for (Sample s : samples) Files.copy(s.file.toPath(), new File(dir, "src_" + s.file.getName()).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        ExportCache.deleteTree(root);
    }

    /** 品質實驗（設 QUALITY_EXP 才跑）：同一張縮好的圖存無損 PNG 與 JPEG q80/85/90/95，交給 Python 算 PSNR。 */
    @Test public void qualityExperiment() throws Exception {
        String out = System.getenv("QUALITY_EXP");
        if (out == null) return;
        File dir = new File(out);
        dir.mkdirs();
        int[][] sizes = {{4000, 3000}, {3000, 4000}};
        for (int[] sz : sizes) {
            Bitmap full = TestImages.draw(sz[0], sz[1], 7);
            int[] t = BatchExporter.pdfPhotoTargetSize(sz[0], sz[1]);
            Bitmap scaled = Bitmap.createScaledBitmap(full, t[0], t[1], true);
            full.recycle();
            String base = sz[0] + "x" + sz[1];
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(new File(dir, base + "_ref.png"))) { scaled.compress(Bitmap.CompressFormat.PNG, 100, o); }
            for (int q : new int[]{80, 85, 90, 95}) {
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(new File(dir, base + "_q" + q + ".jpg"))) { scaled.compress(Bitmap.CompressFormat.JPEG, q, o); }
            }
            scaled.recycle();
        }
    }

    /** BULK_N 張：峰值記憶體與時間。只在設 BULK_N 時跑（桌面數據，不是手機）。 */
    @Test public void bulkMemoryStaysFlat() throws Exception {
        String n = System.getenv("BULK_N");
        if (n == null) return;
        int count = Integer.parseInt(n);
        File root = Files.createTempDirectory("tuzhi-bulk-").toFile();
        File originals = new File(root, "originals");
        assertTrue(originals.mkdirs());
        List<File> distinct = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            boolean portrait = i % 3 == 1;
            distinct.add(TestImages.jpeg(root, "src" + i + ".jpg", portrait ? 3000 : 4000, portrait ? 4000 : 3000, 100 + i,
                    ExifInterface.ORIENTATION_NORMAL, null));
        }
        List<PhotoItem> items = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            File link = new File(originals, String.format(Locale.US, "b_%04d.jpg", i + 1));
            Files.createSymbolicLink(link.toPath(), distinct.get(i % distinct.size()).toPath());
            PhotoItem item = new PhotoItem(Uri.fromFile(link), link.getName(), "image/jpeg", 1L + i, "exif_datetime_original", 0, 0, 0, i);
            item.outputFilename = link.getName();
            items.add(item);
        }
        System.gc();
        System.out.println("BULK 開始 " + status("VmRSS") + " " + status("VmHWM") + " heap=" + heapMb() + "MB");
        File pdf = new File(root, "bulk.pdf");
        long t0 = System.nanoTime();
        final long[] maxHeap = {0};
        BatchExporter.createPdf(items, originals, pdf, (page, total) -> {
            maxHeap[0] = Math.max(maxHeap[0], heapMb());
            if (page % 25 == 0 || page == 1 || page == total) {
                try {
                    System.out.println(String.format(Locale.US, "BULK 第 %d/%d 頁 %d ms %s %s heap=%dMB PDF=%.1fMB", page, total,
                            (System.nanoTime() - t0) / 1_000_000, status("VmRSS"), status("VmHWM"), heapMb(), pdf.length() / 1048576.0));
                } catch (Exception ignored) { }
            }
        });
        long ms = (System.nanoTime() - t0) / 1_000_000;
        System.out.println(String.format(Locale.US, "BULK 完成 %d 張 總 %d ms（每張 %.0f ms）PDF %.1f MB；Java 堆最高 %d MB；%s",
                count, ms, ms / (double) count, pdf.length() / 1048576.0, maxHeap[0], status("VmHWM")));
        ExportCache.deleteTree(root);
    }

    static String status(String key) throws Exception {
        for (String l : Files.readAllLines(new File("/proc/self/status").toPath())) if (l.startsWith(key)) return l.replaceAll("\\s+", " ");
        return key + "?";
    }

    static long heapMb() { Runtime r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) >> 20; }
}
