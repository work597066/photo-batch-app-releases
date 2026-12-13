package tw.ai_lab.screenshotbatch;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * themetest14「照片帶位置」（99 定的設計原則）：
 * 1. 第一次打開圖知就問一次照片位置權限（ACCESS_MEDIA_LOCATION），不管有沒有勾 Immich-Go；
 *    只跳系統詢問、按一次就好，白話說明寫在主畫面（99，12/13）。
 * 2. 之後打包、合併都不再問。
 * 3. 第一次拒絕照常能用，只是不帶位置；設定頁有「照片帶位置」開關可以再打開。
 * 4. 開關關掉＝整包都不帶位置（照片的 GPS 欄位也拿掉，不重新壓縮）。
 */
final class PhotoLocation {
    static final String PREFS = "tuzhi_photo_location";
    static final String KEY_ENABLED = "enabled";
    /**
     * themetest14b 換新的鍵：themetest14 單獨要位置權限被手機自動拒絕（不是使用者選的），
     * 換鍵讓已經裝了 themetest14 的人覆蓋安裝後再問一次（這次連同讀取照片一起要）。
     */
    static final String KEY_INTRO_SHOWN = "intro_shown_v2";
    /** 99（12/13）：第一次打開只按一次——直接跳系統詢問，不先跳圖知自己的說明視窗；白話說明放在主畫面。 */
    static final String INTRO_STATUS = "讓照片帶著拍攝地點進 Immich：手機詢問時請選「允許」。不允許也能照常使用，只是不帶地點。";
    static final String GRANTED_STATUS = "已允許：照片會帶著拍攝地點進 Immich，之後打包不會再問。";
    /** Android 14 起選「允許有限存取」（只允許部分照片）時，手機不給照片位置（12/13 真機實測）。 */
    static final String PARTIAL_STATUS = "你選了「只允許部分照片」，手機沒有給照片位置：照片照常整理，只是不帶拍攝地點。"
            + "要帶地點：到手機「設定」→「應用程式」→ 圖知 →「權限」→「相片和影片」選「全部允許」。";
    static final String DENIED_STATUS = "手機沒有給照片位置：照片照常整理，只是不帶拍攝地點。"
            + "要帶地點：到手機「設定」→「應用程式」→ 圖知 →「權限」，打開「相片和影片」。";
    static final String SWITCH_LABEL = "照片帶位置（讓照片帶著拍攝地點進 Immich）";
    static final String SWITCH_DESCRIPTION = "打開時，匯出的照片和資訊檔都保留拍攝地點。關掉時，整包都不帶地點：只拿掉照片裡的位置欄位，照片不會重新壓縮，畫質跟原圖一樣。";

    private PhotoLocation() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Android 9 以下沒有這個權限（照片位置本來就讀得到），視同已允許。 */
    static boolean permissionGranted(Context context) {
        return Build.VERSION.SDK_INT < 29
                || context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * 第一次打開（或設定頁打開開關）一次要的權限。照片位置（ACCESS_MEDIA_LOCATION）只能跟著讀取照片的權限一起給，
     * 單獨要會被手機直接拒絕、不跳畫面（12/13 真機實測）。兩項放在同一次詢問，手機只跳一個「存取相片」畫面，按一次允許。
     */
    static String[] requestedPermissions() {
        String readPhotos = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (Build.VERSION.SDK_INT >= 34) {
            return new String[]{readPhotos, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION};
        }
        return new String[]{readPhotos, Manifest.permission.ACCESS_MEDIA_LOCATION};
    }

    /** 客人只允許部分照片（Android 14 起）：全部照片沒給、選取的照片有給。 */
    static boolean partialPhotos(Context context) {
        return Build.VERSION.SDK_INT >= 34
                && context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED;
    }

    /** 沒拿到位置時給客人看的那句白話：只允許部分照片，跟完全不允許，說法不同。 */
    static String notGrantedStatus(Context context) {
        return partialPhotos(context) ? PARTIAL_STATUS : DENIED_STATUS;
    }

    /** 使用者的選擇（預設開）。 */
    static boolean enabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** 這次打包要不要帶位置：使用者沒關掉，而且權限真的在（使用者可能事後到系統設定收回）。 */
    static boolean active(Context context) {
        return enabled(context) && permissionGranted(context);
    }

    /** 第一次打開圖知要不要跳出說明：還沒問過、也還沒有權限。 */
    static boolean shouldShowIntro(Context context) {
        if (prefs(context).getBoolean(KEY_INTRO_SHOWN, false)) return false;
        if (permissionGranted(context)) {
            markIntroShown(context);
            return false;
        }
        return true;
    }

    /**
     * 系統已經不再跳出詢問（之前選過「不允許」）：白話說明，帶使用者到圖知的系統設定頁。
     * 只在使用者要開位置、系統卻沒跳詢問時出現（第一次打開、或設定頁打開開關），打包、合併流程不會出現。
     */
    static void showSettingsHelp(android.app.Activity activity) {
        ForceDarkGuard.dialog(activity)
                .setTitle(SETTINGS_HELP_TITLE)
                .setMessage("之前選過「不允許」，手機不會再問一次。要讓照片帶著拍攝地點，請在接下來的畫面點「權限」，"
                        + "把「相片和影片」相關的位置項目打開，再回到圖知。不打開也能照常使用，只是不帶地點。")
                .setNegativeButton("先不要", null)
                .setPositiveButton("前往設定", (d, w) -> {
                    try {
                        activity.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + activity.getPackageName())));
                    } catch (Exception ignored) { }
                })
                .show();
    }

    static final String SETTINGS_HELP_TITLE = "要到手機設定打開";

    /** 要求權限後系統「瞬間」回拒絕、也不需要說明＝根本沒跳出詢問。 */
    static boolean deniedWithoutDialog(android.app.Activity activity, long requestedAtElapsed) {
        if (android.os.SystemClock.elapsedRealtime() - requestedAtElapsed >= 500) return false;
        for (String p : requestedPermissions()) if (activity.shouldShowRequestPermissionRationale(p)) return false;
        return true;
    }

    static void markIntroShown(Context context) {
        prefs(context).edit().putBoolean(KEY_INTRO_SHOWN, true).apply();
    }
}
