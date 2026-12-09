package tw.ai_lab.screenshotbatch;

import android.app.Application;

/** 圖知 Application：放各畫面都要用的一般性設定（例如關掉系統強制深色）。 */
public final class TuzhiApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(ForceDarkGuard.callbacks());
    }
}
