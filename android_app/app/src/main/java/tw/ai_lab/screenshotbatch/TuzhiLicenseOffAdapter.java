package tw.ai_lab.screenshotbatch;

import com.yuanchu.modules.LicenseCallback;
import com.yuanchu.modules.LicenseModule;
import com.yuanchu.modules.LicenseResult;
import com.yuanchu.modules.LicenseStatus;

/**
 * 圖知目前尚未導入授權驗證。這是「授權關閉」轉接器：isAllowed 一律為 true。
 * 不連網、不產碼、不寫入授權狀態。
 */
final class TuzhiLicenseOffAdapter implements LicenseModule {
    @Override
    public String normalizeCode(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length() && out.length() < 40; i++) {
            char c = raw.charAt(i);
            if ((Character.isLetterOrDigit(c) && c < 128) || c == '-') {
                out.append(Character.toUpperCase(c));
            }
        }
        return out.toString();
    }

    @Override
    public String deviceId() {
        return "";
    }

    @Override
    public void activate(String code, LicenseCallback callback) {
        callback.onResult(new LicenseResult(true, LicenseStatus.allowedOff(), false, null));
    }

    @Override
    public LicenseStatus status() {
        return LicenseStatus.allowedOff();
    }

    @Override
    public boolean isAllowed() {
        return true;
    }

    @Override
    public boolean isAllowed(String feature) {
        return true;
    }

    @Override
    public void refresh(boolean force, LicenseCallback callback) {
        callback.onResult(new LicenseResult(true, LicenseStatus.allowedOff(), false, null));
    }
}
