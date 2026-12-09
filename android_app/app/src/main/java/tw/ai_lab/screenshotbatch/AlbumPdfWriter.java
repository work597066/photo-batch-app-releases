package tw.ai_lab.screenshotbatch;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * 極簡 PDF 1.4 寫入器（純 Java，不用 PdfDocument）：一頁一頁直接串流寫進檔案，
 * 記憶體裡只留每個物件的位置（每個 8 bytes），頁面寫完就不再持有任何圖片資料。
 * 每頁兩張圖：上方照片（JPEG／DCTDecode）、下方頁尾帶（無損 Flate，文字邊緣不會有 JPEG 色塊）。
 */
final class AlbumPdfWriter implements Closeable {
    /** 一張要放進 PDF 的圖：filter 為 "DCTDecode"（JPEG 位元組）或 "FlateDecode"（RGB 8bit 壓縮後）。 */
    static final class Image {
        final int widthPx;
        final int heightPx;
        final String filter;
        final byte[] data;
        Image(int widthPx, int heightPx, String filter, byte[] data) {
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.filter = filter;
            this.data = data;
        }
    }

    private static final int CATALOG = 1;
    private static final int PAGES = 2;
    private static final int INFO = 3;

    private final Counting out;
    private final ArrayList<Long> offsets = new ArrayList<>();
    private final ArrayList<Integer> pageObjects = new ArrayList<>();
    private int nextObject = 4;
    private boolean closed;

    AlbumPdfWriter(File file) throws IOException {
        out = new Counting(new BufferedOutputStream(new FileOutputStream(file), 64 * 1024));
        // 第二行放 4 個 >127 的位元組，告訴工具這是二進位檔（PDF 規範建議）。
        ascii("%PDF-1.4\n");
        out.write(new byte[]{'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});
    }

    int pageCount() { return pageObjects.size(); }

    /**
     * 加一頁：頁面 widthPt × (photoHeightPt + bandHeightPt)；照片畫滿上方，頁尾帶在最下方。
     * 與舊版 PdfDocument 的版面完全相同（舊版是 Canvas 座標：照片 0..photoHeight，頁尾在其下）。
     */
    void addPage(int widthPt, int photoHeightPt, int bandHeightPt, Image photo, Image band) throws IOException {
        int heightPt = photoHeightPt + bandHeightPt;
        int photoObj = writeImage(photo);
        int bandObj = writeImage(band);
        String content = String.format(Locale.US,
                "q %d 0 0 %d 0 %d cm /Im0 Do Q\nq %d 0 0 %d 0 0 cm /Im1 Do Q\n",
                widthPt, photoHeightPt, bandHeightPt, widthPt, bandHeightPt);
        byte[] contentBytes = content.getBytes(StandardCharsets.US_ASCII);
        int contentObj = begin();
        ascii("<< /Length " + contentBytes.length + " >>\nstream\n");
        out.write(contentBytes);
        ascii("\nendstream\nendobj\n");
        int pageObj = begin();
        ascii(String.format(Locale.US,
                "<< /Type /Page /Parent %d 0 R /MediaBox [0 0 %d %d] /Resources << /ProcSet [/PDF /ImageC] "
                        + "/XObject << /Im0 %d 0 R /Im1 %d 0 R >> >> /Contents %d 0 R >>\nendobj\n",
                PAGES, widthPt, heightPt, photoObj, bandObj, contentObj));
        pageObjects.add(pageObj);
        out.flush();
    }

    private int writeImage(Image image) throws IOException {
        int obj = begin();
        ascii(String.format(Locale.US,
                "<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceRGB /BitsPerComponent 8 "
                        + "/Filter /%s /Length %d >>\nstream\n",
                image.widthPx, image.heightPx, image.filter, image.data.length));
        out.write(image.data);
        ascii("\nendstream\nendobj\n");
        return obj;
    }

    private int begin() throws IOException {
        int obj = nextObject++;
        setOffset(obj, out.count);
        ascii(obj + " 0 obj\n");
        return obj;
    }

    private void setOffset(int obj, long offset) {
        while (offsets.size() <= obj) offsets.add(-1L);
        offsets.set(obj, offset);
    }

    @Override public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            StringBuilder kids = new StringBuilder();
            for (int obj : pageObjects) kids.append(obj).append(" 0 R ");
            setOffset(PAGES, out.count);
            ascii(PAGES + " 0 obj\n<< /Type /Pages /Count " + pageObjects.size() + " /Kids [" + kids + "] >>\nendobj\n");
            setOffset(CATALOG, out.count);
            ascii(CATALOG + " 0 obj\n<< /Type /Catalog /Pages " + PAGES + " 0 R >>\nendobj\n");
            setOffset(INFO, out.count);
            ascii(INFO + " 0 obj\n<< /Producer (Tuzhi) /Creator (Tuzhi) >>\nendobj\n");
            long xref = out.count;
            int size = nextObject;
            StringBuilder table = new StringBuilder();
            table.append("xref\n0 ").append(size).append("\n0000000000 65535 f \n");
            for (int i = 1; i < size; i++) {
                long offset = i < offsets.size() ? offsets.get(i) : -1L;
                if (offset < 0) throw new IOException("PDF 物件 " + i + " 沒有寫入");
                table.append(String.format(Locale.US, "%010d 00000 n \n", offset));
            }
            table.append("trailer\n<< /Size ").append(size).append(" /Root ").append(CATALOG)
                    .append(" 0 R /Info ").append(INFO).append(" 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
            ascii(table.toString());
        } finally {
            out.close();
        }
    }

    private void ascii(String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.US_ASCII));
    }

    private static final class Counting extends FilterOutputStream {
        long count;
        Counting(OutputStream out) { super(out); }
        @Override public void write(int b) throws IOException { out.write(b); count++; }
        @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); count += len; }
    }
}
