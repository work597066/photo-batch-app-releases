package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.ImageView;

import java.io.InputStream;

/**
 * 橫幅模組的畫面元件。BuildConfig.BANNER_ENABLED 關閉或缺圖時回 null（主畫面就不加任何東西）。
 * 只是一張靜態圖：不可點、不開網址、不搶外層捲動或鎖外層的觸控。
 */
final class BannerSlot {
    private BannerSlot() { }

    static View create(Activity activity) {
        if (!BuildConfig.BANNER_ENABLED) return null;
        Bitmap bitmap = load(activity);
        if (!BannerSpec.shouldShow(true, bitmap != null)) return null;
        ImageView view = new ImageView(activity);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImageBitmap(bitmap);
        view.setClickable(false);
        view.setFocusable(false);
        view.setContentDescription("橫幅");
        return view;
    }

    private static Bitmap load(Activity activity) {
        try {
            int targetW = activity.getResources().getDisplayMetrics().widthPixels;
            int targetH = Math.round(BannerSpec.HEIGHT_DP * activity.getResources().getDisplayMetrics().density);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = activity.getAssets().open(BannerSpec.ASSET_PATH)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = BannerSpec.sampleSize(bounds.outWidth, bounds.outHeight, targetW, targetH);
            try (InputStream in = activity.getAssets().open(BannerSpec.ASSET_PATH)) {
                return BitmapFactory.decodeStream(in, null, opts);
            }
        } catch (Exception missing) {
            return null; // 缺圖＝關閉
        }
    }
}
