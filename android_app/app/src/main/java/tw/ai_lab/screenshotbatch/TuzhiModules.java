package tw.ai_lab.screenshotbatch;

import android.content.Context;

import com.yuanchu.modules.LicenseConfig;
import com.yuanchu.modules.LicenseModule;
import com.yuanchu.modules.ModuleFlags;

/**
 * 圖知的模組開關（Java）。
 * 是否啟用授權只看建置設定 BuildConfig.LICENSE_ENABLED，來自專案根目錄
 * modules.properties 的 modules.license（命令列 -Pmodules.license= 可蓋過）。
 * 預設 off：走免授權轉接器，行為與現在相同（功能全開）。
 * on 時才使用 TuzhiLicenseAdapter（同一套 verify 協議）。尚未做授權畫面。
 */
final class TuzhiModules {
    static final ModuleFlags FLAGS =
            BuildConfig.LICENSE_ENABLED ? ModuleFlags.LICENSE_ON : ModuleFlags.LICENSE_OFF;

    private TuzhiModules() { }

    static LicenseConfig licenseConfig() {
        String url = BuildConfig.LICENSE_ENDPOINT == null ? "" : BuildConfig.LICENSE_ENDPOINT.trim();
        return new LicenseConfig(LicenseConfig.APP_ID_TUZHI, url, LicenseConfig.PREFIX_TUZHI);
    }

    static LicenseModule license(Context context) {
        if (!FLAGS.getLicenseEnabled()) {
            return new TuzhiLicenseOffAdapter();
        }
        return new TuzhiLicenseAdapter(context, licenseConfig());
    }
}
