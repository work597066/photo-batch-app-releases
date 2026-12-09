package tw.ai_lab.screenshotbatch;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.media.ExifInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Random;

/** 測試用假照片：漸層、細字、細線、鮮豔色塊、雜訊紋理。只在測試程式碼。 */
final class TestImages {
    private TestImages() {}

    static Bitmap draw(int w, int h, int seed) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // 天空漸層
        p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF1B4F8A, 0xFF7FB8E6, 0xFFF6D7A7}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        // 大範圍放射漸層（檢查色階斷層）
        p.setShader(new RadialGradient(w * 0.72f, h * 0.3f, Math.min(w, h) * 0.35f, 0xCCFFF2B0, 0x00FFF2B0, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // 雜訊紋理（像樹葉、地面）
        Random r = new Random(seed);
        int tile = 256;
        Bitmap noise = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888);
        int[] px = new int[tile * tile];
        for (int i = 0; i < px.length; i++) {
            int g = 60 + r.nextInt(120);
            px[i] = Color.argb(255, g / 3, g, g / 2);
        }
        noise.setPixels(px, 0, tile, 0, 0, tile, tile);
        Paint np = new Paint();
        np.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        c.drawRect(0, h * 0.62f, w, h, np);
        noise.recycle();
        // 鮮豔色塊（紅藍綠黃洋紅）邊緣銳利
        int[] colors = {0xFFE60012, 0xFF0047FF, 0xFF00B140, 0xFFFFD400, 0xFFE4007F, 0xFF00C2E0};
        float bw = w * 0.07f;
        for (int i = 0; i < colors.length; i++) {
            p.setColor(colors[i]);
            c.drawRect(w * 0.05f + i * bw, h * 0.08f, w * 0.05f + (i + 1) * bw, h * 0.2f, p);
        }
        // 紅底白字、藍底黃字（4:2:0 最容易出事的組合）
        p.setColor(0xFFD7000F);
        c.drawRect(w * 0.05f, h * 0.24f, w * 0.48f, h * 0.34f, p);
        p.setColor(0xFF1032A0);
        c.drawRect(w * 0.05f, h * 0.36f, w * 0.48f, h * 0.46f, p);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(Color.WHITE);
        t.setTextSize(h * 0.045f);
        t.setFakeBoldText(true);
        c.drawText("TAXI 計程車 0800-123-456", w * 0.07f, h * 0.31f, t);
        t.setColor(0xFFFFE000);
        c.drawText("營業時間 06:00–23:00 ABCxyz", w * 0.07f, h * 0.43f, t);
        // 細字（招牌小字、菜單）：多種大小
        t.setFakeBoldText(false);
        t.setColor(0xFF111111);
        p.setColor(0xFFFAFAF5);
        c.drawRect(w * 0.52f, h * 0.24f, w * 0.95f, h * 0.58f, p);
        float y = h * 0.28f;
        float[] sizes = {h * 0.022f, h * 0.016f, h * 0.012f, h * 0.009f, h * 0.007f};
        for (float s : sizes) {
            t.setTextSize(s);
            c.drawText("拉麵 ¥980　餃子 ¥450　Beer ¥600　0123456789", w * 0.54f, y, t);
            y += s * 1.6f;
            c.drawText("The quick brown fox jumps over the lazy dog", w * 0.54f, y, t);
            y += s * 1.9f;
        }
        // 1px 細線格與斜線（檢查摩爾紋、鋸齒）
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setColor(0xFF222222);
        line.setStrokeWidth(Math.max(1f, w / 2000f));
        for (int i = 0; i < 40; i++) {
            float x = w * 0.05f + i * (w * 0.006f);
            c.drawLine(x, h * 0.48f, x, h * 0.58f, line);
        }
        for (int i = 0; i < 30; i++) c.drawLine(w * 0.3f + i * 10, h * 0.48f, w * 0.45f + i * 10, h * 0.58f, line);
        // 全圖感光元件雜訊（真照片都有；沒有雜訊的假圖會讓壓縮率好得不真實）
        int[] row = new int[w];
        for (int y2 = 0; y2 < h; y2++) {
            b.getPixels(row, 0, w, 0, y2, w, 1);
            for (int x = 0; x < w; x++) {
                int c0 = row[x];
                int d = r.nextInt(13) - 6;
                int rr = clamp(((c0 >> 16) & 0xFF) + d + r.nextInt(5) - 2);
                int gg = clamp(((c0 >> 8) & 0xFF) + d);
                int bb = clamp((c0 & 0xFF) + d + r.nextInt(5) - 2);
                row[x] = (c0 & 0xFF000000) | (rr << 16) | (gg << 8) | bb;
            }
            b.setPixels(row, 0, w, 0, y2, w, 1);
        }
        return b;
    }

    private static int clamp(int v) { return v < 0 ? 0 : Math.min(255, v); }

    static File jpeg(File dir, String name, int w, int h, int seed, int orientation, String exifTime) throws Exception {
        Bitmap b = draw(w, h, seed);
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.JPEG, 95, out);
        }
        b.recycle();
        if (orientation != ExifInterface.ORIENTATION_NORMAL || exifTime != null) {
            ExifInterface e = new ExifInterface(f.getAbsolutePath());
            if (orientation != ExifInterface.ORIENTATION_NORMAL) e.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(orientation));
            if (exifTime != null) e.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifTime);
            e.saveAttributes();
        }
        return f;
    }

    static File png(File dir, String name, int w, int h, int seed, boolean transparentCorner) throws Exception {
        Bitmap b = draw(w, h, seed);
        if (transparentCorner) {
            Paint clear = new Paint();
            clear.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
            new Canvas(b).drawRect(0, 0, w / 4f, h / 4f, clear);
        }
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        b.recycle();
        return f;
    }
}
