package tw.ai_lab.screenshotbatch;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * 依主題畫圖知章：底色、印體（字鏤空露出底色）、崩角碎片三層分開上色。
 * 幾何全部來自 SealSpec；不使用整張 tint／ColorFilter。
 */
final class SealDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private SealSpec.Theme theme;
    private final boolean withPlate;

    SealDrawable(SealSpec.Theme theme, float density, boolean withPlate) {
        this.theme = theme;
        this.density = density <= 0 ? 1f : density;
        this.withPlate = withPlate;
        paint.setStyle(Paint.Style.FILL);
    }

    void setTheme(SealSpec.Theme theme) {
        this.theme = theme;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        float sizeDp = Math.min(b.width(), b.height()) / density;
        draw(canvas, new RectF(b), theme, SealSpec.variantForDp(sizeDp), withPlate, paint);
    }

    /** 共用畫法：把 108 格的可見區（18–90）對到 dst。PDF 頁尾也用這個。 */
    static void draw(Canvas canvas, RectF dst, SealSpec.Theme theme, SealSpec.Variant variant,
                     boolean withPlate, Paint paint) {
        float side = Math.min(dst.width(), dst.height());
        float scale = side / SealSpec.VIS_SIZE;
        float left = dst.left + (dst.width() - side) / 2f;
        float top = dst.top + (dst.height() - side) / 2f;
        canvas.save();
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        canvas.translate(-SealSpec.VIS_MIN, -SealSpec.VIS_MIN);
        Paint.Style oldStyle = paint.getStyle();
        int oldColor = paint.getColor();
        paint.setStyle(Paint.Style.FILL);
        if (withPlate) {
            paint.setColor(theme.plate);
            float m = SealSpec.VIS_MIN, e = SealSpec.VIS_MIN + SealSpec.VIS_SIZE;
            canvas.drawRoundRect(m, m, e, e, SealSpec.VIS_RADIUS, SealSpec.VIS_RADIUS, paint);
        }
        paint.setColor(theme.glyph);
        canvas.drawPath(bodyPath(variant), paint);
        paint.setColor(theme.tab);
        canvas.drawPath(chipPath(), paint);
        paint.setStyle(oldStyle);
        paint.setColor(oldColor);
        canvas.restore();
    }

    static Path bodyPath(SealSpec.Variant variant) {
        float lo = SealSpec.BODY_MIN, hi = SealSpec.BODY_MAX, r = SealSpec.BODY_RADIUS;
        Path body = new Path();
        body.moveTo(lo, lo + r);
        body.arcTo(new RectF(lo, lo, lo + 2 * r, lo + 2 * r), 180f, 90f, false);
        for (float[] p : SealSpec.CUT) body.lineTo(p[0], p[1]);
        body.lineTo(hi, hi - r);
        body.arcTo(new RectF(hi - 2 * r, hi - 2 * r, hi, hi), 0f, 90f, false);
        body.lineTo(lo + r, hi);
        body.arcTo(new RectF(lo, hi - 2 * r, lo + 2 * r, hi), 90f, 90f, false);
        body.close();
        Path carve = new Path();
        for (float[] c : SealSpec.carveRects(variant)) {
            Path rect = new Path();
            rect.addRect(c[0], c[1], c[2], c[3], Path.Direction.CW);
            carve.op(rect, Path.Op.UNION);
        }
        body.op(carve, Path.Op.DIFFERENCE);
        return body;
    }

    static Path chipPath() {
        float[][] pts = SealSpec.chipPolygon();
        Path chip = new Path();
        chip.moveTo(pts[0][0], pts[0][1]);
        for (int i = 1; i < pts.length; i++) chip.lineTo(pts[i][0], pts[i][1]);
        chip.close();
        Path clip = new Path();
        clip.addRoundRect(new RectF(SealSpec.BODY_MIN, SealSpec.BODY_MIN, SealSpec.BODY_MAX, SealSpec.BODY_MAX),
                SealSpec.BODY_RADIUS, SealSpec.BODY_RADIUS, Path.Direction.CW);
        chip.op(clip, Path.Op.INTERSECT);
        return chip;
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter colorFilter) { /* 刻意不支援整張染色 */ }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
