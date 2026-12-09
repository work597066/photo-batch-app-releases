package tw.ai_lab.screenshotbatch;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import com.yuanchu.modules.LicenseCallback;
import com.yuanchu.modules.LicenseConfig;
import com.yuanchu.modules.LicenseModule;
import com.yuanchu.modules.LicenseResult;
import com.yuanchu.modules.LicenseStatus;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 圖知授權「開啟」轉接器（Java）：與抓圖同一套伺服器協議
 * （action=verify、app=tuzhi、versionCode、3 天重驗、6 小時再試、14 天離線寬限、防調時間）。
 * 預設建置不會用到這個類別（modules.license=off）。尚未做授權畫面。
 */
final class TuzhiLicenseAdapter implements LicenseModule {
    private static final String PREFS = "tuzhi_license";
    private static final String KEY_CODE = "license_code";
    private static final String KEY_STATE = "license_state";
    private static final String KEY_LAST_OK = "license_last_ok_at";
    private static final String KEY_LAST_ATTEMPT = "license_last_attempt_at";
    private static final String KEY_MAX_SEEN = "license_max_seen_at";
    private static final String STATE_ACTIVE = "active";
    private static final String STATE_UNKNOWN = "unknown";
    private static final String STATE_INVALID = "invalid";
    private static final String STATE_DISABLED = "disabled";
    private static final String STATE_DEVICE_MISMATCH = "device_mismatch";

    private final Context app;
    private final LicenseConfig config;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);

    TuzhiLicenseAdapter(Context context, LicenseConfig config) {
        this.app = context.getApplicationContext();
        this.config = config;
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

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
    @SuppressLint("HardwareIds")
    public String deviceId() {
        String id = Settings.Secure.getString(app.getContentResolver(), Settings.Secure.ANDROID_ID);
        return id == null ? "" : id;
    }

    @Override
    public void activate(String code, LicenseCallback callback) {
        String normalized = normalizeCode(code);
        if (!normalized.equals(code())) {
            prefs.edit().putString(KEY_CODE, normalized).putString(KEY_STATE, STATE_UNKNOWN).commit();
        }
        if (normalized.isEmpty()) {
            callback.onResult(new LicenseResult(false, status(), false, null));
            return;
        }
        verify(callback);
    }

    @Override
    public LicenseStatus status() {
        touch();
        String code = code();
        String state = state();
        long lastOk = prefs.getLong(KEY_LAST_OK, 0L);
        long now = System.currentTimeMillis();
        boolean clock = clockSuspicious(now);
        boolean licensed = !code.isEmpty()
                && STATE_ACTIVE.equals(state)
                && lastOk > 0
                && !clock
                && now - lastOk <= config.getGraceMs();
        String reason = LicenseStatus.REASON_NONE;
        if (!licensed) {
            if (STATE_INVALID.equals(state) && !code.isEmpty()) reason = LicenseStatus.REASON_INVALID;
            else if (STATE_DISABLED.equals(state) && !code.isEmpty()) reason = LicenseStatus.REASON_DISABLED;
            else if (STATE_DEVICE_MISMATCH.equals(state) && !code.isEmpty()) reason = LicenseStatus.REASON_DEVICE_MISMATCH;
            else if (!code.isEmpty() && clock) reason = LicenseStatus.REASON_CLOCK;
            else if (!code.isEmpty() && STATE_ACTIVE.equals(state) && lastOk > 0) reason = LicenseStatus.REASON_GRACE_EXPIRED;
            else if (!code.isEmpty()) reason = LicenseStatus.REASON_NOT_VERIFIED;
            else reason = LicenseStatus.REASON_NO_CODE;
        }
        String statusState = state.isEmpty() ? LicenseStatus.STATE_UNKNOWN : state;
        return new LicenseStatus(code, statusState, licensed, reason, null, null, null, licensed);
    }

    @Override
    public boolean isAllowed() {
        return status().getAllowed();
    }

    @Override
    public boolean isAllowed(String feature) {
        return isAllowed();
    }

    @Override
    public void refresh(boolean force, LicenseCallback callback) {
        if (!force && !shouldVerify()) return;
        if (code().isEmpty()) return;
        verify(callback);
    }

    private void verify(LicenseCallback callback) {
        if (code().isEmpty()) return;
        if (!running.compareAndSet(false, true)) return;
        executor.execute(() -> {
            LicenseResult parsed;
            try {
                parsed = doVerify();
            } catch (IOException e) {
                touchAttempt();
                parsed = new LicenseResult(false, status(), true, e.getMessage());
            } catch (Exception e) {
                touchAttempt();
                parsed = new LicenseResult(false, status(), false, e.getMessage());
            }
            apply(parsed);
            running.set(false);
            if (callback != null) {
                callback.onResult(new LicenseResult(parsed.getOk(), status(), parsed.getOffline(), parsed.getMessage()));
            }
        });
    }

    private LicenseResult doVerify() throws Exception {
        String base = config.getServerUrl() == null ? "" : config.getServerUrl().trim();
        if (base.isEmpty() || !base.startsWith("https://")) {
            return new LicenseResult(false, status(), false, "授權伺服器尚未設定");
        }
        String body = httpGetText(buildVerifyUrl(base, code(), deviceId()));
        return parseVerify(body);
    }

    private String buildVerifyUrl(String base, String code, String device) throws Exception {
        String sep = base.contains("?") ? "&" : "?";
        return base + sep
                + "action=verify"
                + "&app=" + enc(config.getAppId())
                + "&code=" + enc(code)
                + "&device=" + enc(device)
                + "&version=" + enc(BuildConfig.VERSION_NAME)
                + "&versionCode=" + BuildConfig.VERSION_CODE;
    }

    private static String enc(String v) throws Exception {
        return URLEncoder.encode(v == null ? "" : v, "UTF-8");
    }

    private LicenseResult parseVerify(String text) {
        JSONObject json;
        try {
            json = new JSONObject(text);
        } catch (Exception e) {
            return new LicenseResult(false, status(), false, "伺服器回應格式不對");
        }
        if (json.optBoolean("ok", false) && json.optBoolean("licensed", false)) {
            return new LicenseResult(true, status(), false, null);
        }
        String err = json.optString("error", "");
        if ("invalid_code".equals(err)) {
            return denied(STATE_INVALID);
        }
        if ("disabled".equals(err)) {
            return denied(STATE_DISABLED);
        }
        if ("device_mismatch".equals(err)) {
            return denied(STATE_DEVICE_MISMATCH);
        }
        if ("rate_limited".equals(err)) {
            return new LicenseResult(false, status(), false, "嘗試次數太多，請一小時後再試");
        }
        String label = err == null || err.isEmpty() ? "未知錯誤" : err;
        return new LicenseResult(false, status(), false, "伺服器暫時無法處理（" + label + "）");
    }

    private LicenseResult denied(String state) {
        LicenseStatus st = new LicenseStatus(code(), state, false, reasonForState(state), null, null, null, false);
        return new LicenseResult(false, st, false, null);
    }

    private static String reasonForState(String state) {
        if (STATE_INVALID.equals(state)) return LicenseStatus.REASON_INVALID;
        if (STATE_DISABLED.equals(state)) return LicenseStatus.REASON_DISABLED;
        if (STATE_DEVICE_MISMATCH.equals(state)) return LicenseStatus.REASON_DEVICE_MISMATCH;
        return LicenseStatus.REASON_NOT_VERIFIED;
    }

    private void apply(LicenseResult result) {
        long now = System.currentTimeMillis();
        SharedPreferences.Editor edit = prefs.edit().putLong(KEY_LAST_ATTEMPT, now);
        if (result.getOk()) {
            edit.putString(KEY_STATE, STATE_ACTIVE).putLong(KEY_LAST_OK, now).putLong(KEY_MAX_SEEN, Math.max(maxSeen(), now));
        } else if (!result.getOffline() && result.getStatus() != null) {
            String st = result.getStatus().getState();
            if (STATE_INVALID.equals(st) || STATE_DISABLED.equals(st) || STATE_DEVICE_MISMATCH.equals(st)) {
                edit.putString(KEY_STATE, st);
            }
        }
        edit.commit();
    }

    private boolean shouldVerify() {
        String c = code();
        String st = state();
        if (c.isEmpty()) return false;
        if (STATE_INVALID.equals(st) || STATE_DISABLED.equals(st) || STATE_DEVICE_MISMATCH.equals(st)) return false;
        long now = System.currentTimeMillis();
        long lastAttempt = prefs.getLong(KEY_LAST_ATTEMPT, 0L);
        if (lastAttempt > 0 && now - lastAttempt >= 0 && now - lastAttempt < config.getRetryMinIntervalMs()) {
            return false;
        }
        if (!STATE_ACTIVE.equals(st) || prefs.getLong(KEY_LAST_OK, 0L) <= 0) return true;
        if (clockSuspicious(now)) return true;
        return now - prefs.getLong(KEY_LAST_OK, 0L) >= config.getRecheckIntervalMs();
    }

    private boolean clockSuspicious(long now) {
        long maxSeen = maxSeen();
        long lastOk = prefs.getLong(KEY_LAST_OK, 0L);
        long skew = config.getClockSkewMs();
        return now + skew < maxSeen || (lastOk > 0 && now + skew < lastOk);
    }

    private void touch() {
        long now = System.currentTimeMillis();
        long maxSeen = maxSeen();
        if (now > maxSeen + 60_000L) {
            prefs.edit().putLong(KEY_MAX_SEEN, Math.max(maxSeen, now)).apply();
        }
    }

    private void touchAttempt() {
        prefs.edit().putLong(KEY_LAST_ATTEMPT, System.currentTimeMillis()).apply();
    }

    private String code() {
        return normalizeCode(prefs.getString(KEY_CODE, ""));
    }

    private String state() {
        String s = prefs.getString(KEY_STATE, "");
        return s == null || s.isEmpty() ? STATE_UNKNOWN : s;
    }

    private long maxSeen() {
        return prefs.getLong(KEY_MAX_SEEN, 0L);
    }

    private String httpGetText(String start) throws IOException {
        URL current = new URL(start);
        if (!"https".equalsIgnoreCase(current.getProtocol())) {
            throw new IOException("只允許 HTTPS");
        }
        int redirects = 0;
        while (true) {
            HttpURLConnection conn = (HttpURLConnection) current.openConnection();
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(20_000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "tuzhi-android/" + BuildConfig.VERSION_NAME);
            try {
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String location = conn.getHeaderField("Location");
                    if (location == null) throw new IOException("轉址缺少 Location");
                    if (++redirects > 5) throw new IOException("轉址次數過多");
                    current = new URL(current, location);
                    if (!"https".equalsIgnoreCase(current.getProtocol())) {
                        throw new IOException("只允許 HTTPS");
                    }
                    continue;
                }
                if (code < 200 || code >= 300) throw new IOException("伺服器回應 HTTP " + code);
                StringBuilder body = new StringBuilder();
                try (InputStreamReader reader = new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)) {
                    char[] buf = new char[2048];
                    int n;
                    while ((n = reader.read(buf)) >= 0) body.append(buf, 0, n);
                }
                return body.toString();
            } finally {
                conn.disconnect();
            }
        }
    }
}
