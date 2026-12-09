package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;

/**
 * 關掉系統「強制深色」。老闆已決定圖知不做深色模式，不論系統是淺色或深色，
 * 都維持 App 自己的顏色。這是一般性修正，不綁主題色或橫幅模組；正式版之後也應帶上。
 *
 * <p>主題 XML 已設 android:forceDarkAllowed=false。MIUI／HyperOS 有時會忽略主題設定，
 * 所以每個畫面還要在程式裡對 decorView 再關一次（API 29 以上）。對話框用淺色主題，同樣關掉。
 */
final class ForceDarkGuard {
    private ForceDarkGuard() { }

    static void apply(Activity activity) {
        if (activity != null) apply(activity.getWindow());
    }

    static void apply(Window window) {
        if (window == null || Build.VERSION.SDK_INT < 29) return;
        View decor = window.getDecorView();
        if (decor != null) decor.setForceDarkAllowed(false);
    }

    /** 給 Application 註冊，所有 Activity（含之後新增的）都會關掉強制深色。 */
    static Application.ActivityLifecycleCallbacks callbacks() {
        return new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) { apply(activity); }
            @Override public void onActivityStarted(Activity activity) { apply(activity); }
            @Override public void onActivityResumed(Activity activity) { apply(activity); }
            @Override public void onActivityPaused(Activity activity) { }
            @Override public void onActivityStopped(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
            @Override public void onActivityDestroyed(Activity activity) { }
        };
    }

    /** 淺色對話框，並關掉強制深色。用法與 {@link AlertDialog.Builder} 相同，可直接 .show()。 */
    static AlertDialog.Builder dialog(Context context) {
        return new LightBuilder(context);
    }

    private static final class LightBuilder extends AlertDialog.Builder {
        LightBuilder(Context context) {
            super(context, R.style.Theme_Tuzhi_Dialog);
        }

        @Override public AlertDialog create() {
            AlertDialog dialog = super.create();
            apply(dialog.getWindow());
            return dialog;
        }

        @Override public AlertDialog show() {
            AlertDialog dialog = create();
            dialog.show();
            apply(dialog.getWindow());
            return dialog;
        }
    }
}
