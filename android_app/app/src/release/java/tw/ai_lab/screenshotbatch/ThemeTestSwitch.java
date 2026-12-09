package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.content.Context;
import android.widget.Button;

/** 正式版空殼：沒有主題切換入口，也不讀任何記住的選擇。主題只由建置時的 modules.theme 決定。 */
final class ThemeTestSwitch {
    private ThemeTestSwitch() { }

    static String savedPalette(Context context) { return null; }

    static boolean attach(Activity activity, Button button, Runnable onChanged) { return false; }
}
