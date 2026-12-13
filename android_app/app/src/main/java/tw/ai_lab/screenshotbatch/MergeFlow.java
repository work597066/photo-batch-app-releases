package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 「合併相簿」的畫面流程（themetest7）：系統選檔器多選 ZIP（選擇器不給多選時用「再加一個」）→
 * 列出已選的包讓人確認 → 進度視窗（可取消）→ 結果視窗（一句白話＋儲存／分享）。
 * 真正的合併在 {@link AlbumMerger}（有單元測試）；這裡只管畫面與執行緒。
 */
final class MergeFlow {
    static final int REQUEST_PICK_ZIPS = 105;

    /** 主畫面要提供的東西。 */
    interface Host {
        Activity activity();
        boolean isBusy();
        void setBusy(boolean busy, String status);
        /** 合併成功：主畫面把它當成「最新一包」，儲存／分享按鈕也可用。 */
        void onMergeFinished(BatchExporter.Result result);
        void saveZip();
        void shareZip();
        int nextBatchNumber();
        void rememberBatchNumber(int next);
        Executor executor();
    }

    private final Host host;
    private final ArrayList<UriZipSource> picked = new ArrayList<>();
    private AlertDialog listDialog;
    private AlertDialog nameDialog;
    private AlertDialog notZipDialog;
    private AlertDialog progressDialog;
    private AlertDialog resultDialog;
    // 結果視窗上的「儲存狀態」：正在儲存／已儲存／失敗，不再停在沒存的樣子。
    private Button resultSave;
    private Button resultShare;
    private TextView resultSaveStatus;
    private ProgressBar resultSaveBar;
    private boolean saving;
    private AtomicBoolean cancel;
    private boolean destroyed;
    /** themetest14：同一個程序裡是否有合併正在跑（原畫面被收掉後，新畫面也要知道）。 */
    static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    MergeFlow(Host host) { this.host = host; }

    /** 面板上的「合併相簿」按下去。 */
    void start() {
        if (host.isBusy() || RUNNING.get()) {
            Toast.makeText(host.activity(), "目前正在處理別的工作，請等它做完再合併。", Toast.LENGTH_LONG).show();
            return;
        }
        if (picked.isEmpty()) openPicker();
        else showPickedDialog();
    }

    private void openPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // 只讓選 ZIP：資料夾照常能點進去，PDF、照片等其他檔案在選檔器裡會變灰。
        // 主類型設 application/zip（有些手機的選檔器只看這個）；EXTRA_MIME_TYPES 再放行常見的 ZIP 標記，
        // octet-stream 是因為不少 App／手機會把 .zip 標成「未知類型」。選到之後還有一道檔名檢查（見 handleActivityResult）。
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            host.activity().startActivityForResult(intent, REQUEST_PICK_ZIPS);
        } catch (Exception e) {
            Toast.makeText(host.activity(), "無法開啟檔案選取器：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** MainActivity.onActivityResult 轉進來。是自己的請求就回傳 true。 */
    boolean handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_ZIPS) return false;
        if (resultCode == Activity.RESULT_OK && data != null) {
            ArrayList<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) uris.add(data.getData());
            Set<String> have = new HashSet<>();
            for (UriZipSource s : picked) have.add(s.uri.toString());
            ArrayList<String> notZip = new ArrayList<>();
            for (Uri uri : uris) {
                if (uri == null || !have.add(uri.toString())) continue;
                UriZipSource source = new UriZipSource(host.activity().getContentResolver(), uri);
                // 補一道檢查：有些選檔器不照 ZIP 篩選，選到不是 .zip 的就不收。
                if (MergeText.isZipName(source.displayName())) picked.add(source);
                else notZip.add(source.displayName());
            }
            if (!notZip.isEmpty()) {
                showNotZipDialog(notZip);
                return true;
            }
        }
        // 取消選檔（按返回）時，已經選好的還在，回到確認視窗。
        if (!picked.isEmpty()) showPickedDialog();
        return true;
    }

    /** 選到不是 ZIP 的檔案：白話說明，已選好的 ZIP 保留。 */
    private void showNotZipDialog(List<String> names) {
        dismiss(notZipDialog);
        StringBuilder message = new StringBuilder(MergeText.NOT_ZIP_MESSAGE).append("。\n\n這些檔案沒有加入：");
        for (int i = 0; i < names.size() && i < 8; i++) message.append("\n• ").append(names.get(i));
        if (names.size() > 8) message.append("\n…還有 ").append(names.size() - 8).append(" 個");
        AlertDialog.Builder b = ForceDarkGuard.dialog(host.activity()).setTitle("不是 ZIP 檔").setMessage(message.toString());
        if (picked.isEmpty()) {
            b.setPositiveButton("重新選擇", (d, w) -> openPicker());
            b.setNegativeButton("取消", null);
        } else {
            b.setPositiveButton("知道了", (d, w) -> showPickedDialog());
            b.setOnCancelListener(d -> showPickedDialog());
        }
        notZipDialog = b.show();
    }

    AlertDialog notZipDialog() { return notZipDialog; }

    List<UriZipSource> pickedSources() { return picked; }

    static final String REMOVE = "移除";
    static final String TAG_REMOVE = "picked_remove_";

    /**
     * 目前已選的清單：不到 2 個只能「再加一個」；2 個以上可以「開始合併」。
     * themetest16（01）：每一列有「移除」，只拿掉選錯的那一個 ZIP；全部拿掉就關視窗，下次按「合併相簿」重新選檔。
     */
    void showPickedDialog() {
        dismiss(listDialog);
        final Activity activity = host.activity();
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), dp(4));
        TextView head = new TextView(activity);
        head.setText(picked.size() >= 2 ? "已選 " + picked.size() + " 個相簿：" : "已選 1 個相簿，至少要 2 個才能合併。");
        head.setTextColor(AppPalette.TEXT);
        head.setTextSize(15);
        box.addView(head, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        ArrayList<String> names = new ArrayList<>();
        for (int i = 0; i < picked.size(); i++) {
            UriZipSource s = picked.get(i);
            names.add(s.displayName());
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView name = new TextView(activity);
            String size = MergeText.size(s.sizeBytes());
            name.setText("• " + s.displayName() + (size.isEmpty() ? "" : "（" + size + "）"));
            name.setTextColor(AppPalette.TEXT);
            name.setTextSize(14);
            row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Button remove = new Button(activity, null, android.R.attr.borderlessButtonStyle);
            remove.setText(REMOVE);
            remove.setTag(TAG_REMOVE + i);
            remove.setContentDescription(REMOVE + " " + s.displayName());
            remove.setTextColor(AppPalette.ACCENT);
            remove.setMinWidth(0);
            remove.setMinimumWidth(0);
            final UriZipSource target = s;
            remove.setOnClickListener(v -> removePicked(target));
            row.addView(remove, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rp.topMargin = dp(i == 0 ? 8 : 0);
            box.addView(row, rp);
        }
        if (MergeText.hasDuplicateNames(names)) {
            TextView warn = new TextView(activity);
            warn.setText("有相同名稱");
            warn.setTextColor(0xFFD32F2F);
            warn.setTextSize(14);
            warn.setPadding(0, dp(8), 0, 0);
            box.addView(warn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(box);
        AlertDialog.Builder b = ForceDarkGuard.dialog(activity).setTitle("合併相簿").setView(scroll);
        b.setNegativeButton("取消", null); // 已選的 ZIP 保留，下次按「合併相簿」回到這裡
        if (picked.size() >= 2) {
            b.setPositiveButton("開始合併", (d, w) -> showNameDialog());
            b.setNeutralButton("再加一個", (d, w) -> openPicker());
        } else {
            b.setPositiveButton("再加一個", (d, w) -> openPicker());
        }
        listDialog = b.show();
    }

    /** 拿掉選錯的一個 ZIP；還有剩就重畫清單，全部拿掉就關掉視窗。 */
    private void removePicked(UriZipSource target) {
        picked.remove(target);
        if (picked.isEmpty()) {
            dismiss(listDialog);
            listDialog = null;
        } else {
            showPickedDialog();
        }
    }

    /** 合併前的「確認清單並取名」視窗；返回清單時已選的 ZIP 都還在。 */
    private void showNameDialog() {
        ArrayList<String> rows = new ArrayList<>();
        for (UriZipSource s : picked) rows.add(s.displayName());
        // 合併前還沒讀照片：勾「＋年月」時範例直接寫「年月」兩個字（themetest16，01），不用當月日期湊。
        nameDialog = NameDialog.show(host.activity(), rows, MONTH_PLACEHOLDER, "jpg", 3, this::startMerge, this::showPickedDialog);
    }

    static final String MONTH_PLACEHOLDER = "年月";

    AlertDialog nameDialog() { return nameDialog; }

    private void startMerge(MetadataOptions names) {
        if (host.isBusy() || RUNNING.get()) {
            Toast.makeText(host.activity(), "目前正在處理別的工作，請等它做完再合併。", Toast.LENGTH_LONG).show();
            return;
        }
        final List<AlbumMerger.Source> sources = new ArrayList<>(picked);
        final Activity activity = host.activity();
        final AtomicBoolean stop = new AtomicBoolean(false);
        cancel = stop;
        host.setBusy(true, "正在合併相簿…");
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // 合併時保持螢幕

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(16), dp(24), dp(8));
        TextView message = new TextView(activity);
        message.setText("準備中…");
        message.setTextColor(AppPalette.TEXT);
        message.setTextSize(15);
        box.addView(message, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10));
        bp.topMargin = dp(14);
        box.addView(bar, bp);
        TextView note = new TextView(activity);
        note.setText("請不要離開圖知，也不要關螢幕。可以隨時取消，取消會把暫存清乾淨。");
        note.setTextColor(AppPalette.TEXT_MUTED);
        note.setTextSize(12);
        note.setPadding(0, dp(12), 0, 0);
        box.addView(note, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        progressDialog = ForceDarkGuard.dialog(activity).setTitle("合併中").setView(box).setCancelable(false)
                .setNegativeButton("取消合併", null).show();
        // 按「取消合併」不立刻關視窗：等合併真的停下來、暫存清完才關。
        Button cancelButton = progressDialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        cancelButton.setOnClickListener(v -> {
            stop.set(true);
            cancelButton.setEnabled(false);
            message.setText("正在取消，清理暫存…");
        });

        final int batchNumber = host.nextBatchNumber();
        final android.content.Context app = activity.getApplicationContext();
        RUNNING.set(true);
        host.executor().execute(() -> {
            // themetest14：結果（成功／取消／失敗）在背景執行緒就先存起來，再通知畫面。
            // 畫面在合併途中被系統收掉也沒關係：下次打開圖知會跳出原本的「合併完成」視窗。
            AlbumMerger.Result result = null;
            Exception failure = null;
            boolean cancelled = false;
            try {
                result = AlbumMerger.merge(app, sources, names, batchNumber,
                        (current, total, msg) -> activity.runOnUiThread(() -> {
                            if (stop.get() || destroyed) return;
                            message.setText(msg);
                            bar.setProgress(MergeText.percent(current, total, msg));
                        }), stop::get);
            } catch (AlbumMerger.CancelledException e) {
                cancelled = true;
            } catch (Exception e) {
                failure = e;
            }
            try {
                if (result != null) {
                    File folder = result.zipFile.getParentFile();
                    if (folder != null) ExportCache.PROTECTED.add(folder.getName());
                    MergeOutcomeStore.saveOk(app, result);
                } else if (cancelled) {
                    MergeOutcomeStore.saveCancelled(app);
                } else {
                    MergeOutcomeStore.saveFailed(app, MergeText.failureText(failure));
                }
            } finally {
                RUNNING.set(false);
            }
            final AlbumMerger.Result done = result;
            final Exception failed = failure;
            final boolean wasCancelled = cancelled;
            activity.runOnUiThread(() -> {
                if (done != null) finishOk(done);
                else if (wasCancelled) finishCancelled();
                else finishFailed(failed);
            });
        });
    }

    private void finishOk(AlbumMerger.Result result) {
        endRun();
        if (destroyed) { MergeOutcomeStore.notifyLive(); return; } // 原畫面不在了：交給新畫面領取
        claimed();
        presentOk(result);
    }

    private void presentOk(AlbumMerger.Result result) {
        host.rememberBatchNumber(Math.max(host.nextBatchNumber(), Integer.parseInt(result.batchId.substring(6)) + 1));
        BatchExporter.Result asLatest = new BatchExporter.Result(result.batchId, result.albumName, result.zipFile, result.photoCount);
        host.onMergeFinished(asLatest);
        host.setBusy(false, MergeText.resultSentence(result) + "。" + result.albumName + ".zip（" + MergeText.size(result.zipFile.length()) + "）");
        picked.clear();
        showResultDialog(result);
    }

    private void finishCancelled() {
        endRun();
        if (destroyed) { MergeOutcomeStore.notifyLive(); return; }
        claimed();
        presentCancelled();
    }

    private void presentCancelled() {
        host.setBusy(false, CANCELLED_STATUS);
        picked.clear();
        Toast.makeText(host.activity(), "已取消合併", Toast.LENGTH_SHORT).show();
    }

    private void finishFailed(Exception e) {
        endRun();
        if (destroyed) { MergeOutcomeStore.notifyLive(); return; }
        claimed();
        presentFailed(MergeText.failureText(e));
    }

    private void presentFailed(String text) {
        host.setBusy(false, "合併沒有完成。");
        picked.clear();
        ForceDarkGuard.dialog(host.activity()).setTitle("無法合併").setMessage(text)
                .setPositiveButton("知道了", null).show();
    }

    static final String CANCELLED_STATUS = "已取消合併；暫存已清理，原本的 ZIP 沒有被改動。";
    static final String MISSING_STATUS = "上次合併好的檔案已經不在手機暫存裡了，請重新合併一次。";

    /** 結果已經在這個畫面上給使用者看了：清掉存檔，那一包也不必再特別保護（它就是最新一包）。 */
    private void claimed() {
        MergeOutcomeStore.Outcome o = MergeOutcomeStore.load(host.activity());
        if (o != null && o.result != null && o.result.zipFile.getParentFile() != null) {
            ExportCache.PROTECTED.remove(o.result.zipFile.getParentFile().getName());
        }
        MergeOutcomeStore.clear(host.activity());
    }

    /**
     * themetest14：主畫面 onCreate／onResume 呼叫。有還沒領取的合併結果，就跳出跟當場做完一樣的視窗
     * （成功＝「合併完成（儲存／分享）」，並恢復主畫面的儲存／分享按鈕），領取後清掉。有顯示東西回傳 true。
     */
    boolean showPendingOutcome() {
        if (destroyed || RUNNING.get()) return false;
        MergeOutcomeStore.Outcome o = MergeOutcomeStore.load(host.activity());
        if (o == null) return false;
        claimed();
        if (MergeOutcomeStore.OK.equals(o.kind)) {
            if (o.result.zipFile.isFile()) presentOk(o.result);
            else host.setBusy(false, MISSING_STATUS);
        } else if (MergeOutcomeStore.CANCELLED.equals(o.kind)) {
            presentCancelled();
        } else {
            presentFailed(o.failureText);
        }
        return true;
    }

    private void endRun() {
        dismiss(progressDialog);
        progressDialog = null;
        cancel = null;
        if (!destroyed) host.activity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** 結果：一句白話，下面「儲存」「分享」。這兩顆按了不關視窗（選位置按返回還能再按）。 */
    private void showResultDialog(AlbumMerger.Result result) {
        final Activity activity = host.activity();
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(16), dp(24), dp(8));
        TextView sentence = new TextView(activity);
        sentence.setText(MergeText.resultSentence(result));
        sentence.setTextColor(AppPalette.TEXT);
        sentence.setTextSize(18);
        box.addView(sentence, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView name = new TextView(activity);
        name.setText(result.albumName + ".zip（" + MergeText.size(result.zipFile.length()) + "）");
        name.setTextColor(AppPalette.TEXT_MUTED);
        name.setTextSize(13);
        name.setPadding(0, dp(6), 0, 0);
        box.addView(name, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        for (String line : MergeText.extraLines(result)) {
            TextView extra = new TextView(activity);
            extra.setText(line);
            extra.setTextColor(AppPalette.TEXT_MUTED);
            extra.setTextSize(13);
            extra.setPadding(0, dp(6), 0, 0);
            box.addView(extra, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button save = new Button(activity);
        save.setText("儲存");
        save.setContentDescription("儲存合併後的 ZIP 到手機");
        save.setTextColor(AppPalette.ON_PRIMARY);
        save.setBackgroundTintList(android.content.res.ColorStateList.valueOf(AppPalette.PRIMARY));
        save.setOnClickListener(v -> { if (!saving) host.saveZip(); });
        Button share = new Button(activity);
        share.setText("分享");
        share.setContentDescription("分享合併後的 ZIP");
        share.setTextColor(AppPalette.ON_PRIMARY);
        share.setBackgroundTintList(android.content.res.ColorStateList.valueOf(AppPalette.PRIMARY));
        share.setOnClickListener(v -> host.shareZip());
        resultSave = save;
        resultShare = share;
        row.addView(save, new LinearLayout.LayoutParams(0, dp(52), 1f));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        sp.leftMargin = dp(10);
        row.addView(share, sp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(16);
        box.addView(row, rp);
        resultSaveBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        resultSaveBar.setMax(100);
        resultSaveBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10));
        barParams.topMargin = dp(14);
        box.addView(resultSaveBar, barParams);
        resultSaveStatus = new TextView(activity);
        resultSaveStatus.setTextSize(15);
        resultSaveStatus.setVisibility(View.GONE);
        resultSaveStatus.setPadding(0, dp(10), 0, 0);
        box.addView(resultSaveStatus, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        saving = false;
        resultDialog = ForceDarkGuard.dialog(activity).setTitle("合併完成").setView(box).setNegativeButton("關閉", null).show();
    }

    Button resultSaveButton() { return resultSave; }
    Button resultShareButton() { return resultShare; }
    TextView resultSaveStatusView() { return resultSaveStatus; }
    ProgressBar resultSaveBarView() { return resultSaveBar; }

    private boolean resultShowing() { return resultDialog != null && resultDialog.isShowing() && resultSaveStatus != null; }

    /** 使用者選好儲存位置、開始複製：結果視窗立刻改成「正在儲存…」，兩顆按鈕暫時不能按。 */
    void onSaveStarted() {
        if (!resultShowing()) return;
        saving = true;
        resultSave.setEnabled(false);
        resultShare.setEnabled(false);
        resultSaveBar.setVisibility(View.VISIBLE);
        resultSaveBar.setProgress(0);
        resultSaveStatus.setTextColor(AppPalette.TEXT);
        resultSaveStatus.setText("正在儲存到手機…");
        resultSaveStatus.setVisibility(View.VISIBLE);
    }

    /** 複製進度（0–100）。 */
    void onSaveProgress(int percent) {
        if (!resultShowing() || !saving) return;
        resultSaveBar.setProgress(Math.max(0, Math.min(100, percent)));
        resultSaveStatus.setText("正在儲存到手機… " + Math.max(0, Math.min(100, percent)) + "%");
    }

    /** 複製結束：成功就明確寫「已儲存到手機」；失敗用白話說原因，可再按一次。 */
    void onSaveFinished(String savedName, String error) {
        if (!resultShowing()) return;
        saving = false;
        resultSave.setEnabled(true);
        resultShare.setEnabled(true);
        resultSaveBar.setVisibility(View.GONE);
        resultSaveStatus.setVisibility(View.VISIBLE);
        if (error == null) {
            resultSave.setText("已儲存 ✓");
            resultSave.setContentDescription("已儲存到手機；再按一次可另存一份");
            resultSaveStatus.setTextColor(AppPalette.ACCENT);
            resultSaveStatus.setText("✓ 已儲存到手機：" + (savedName == null || savedName.isEmpty() ? "合併後的 ZIP" : savedName));
        } else {
            resultSaveStatus.setTextColor(0xFFB3261E);
            resultSaveStatus.setText("儲存失敗：" + error + "\n請再按一次「儲存」，或換一個位置。");
        }
    }
    AlertDialog listDialog() { return listDialog; }
    AlertDialog progressDialog() { return progressDialog; }
    AlertDialog resultDialog() { return resultDialog; }

    private static Button findButton(AlertDialog dialog, String text) {
        if (dialog == null) return null;
        return findButton(dialog.getWindow().getDecorView(), text);
    }

    private static Button findButton(View v, String text) {
        if (v instanceof Button && text.contentEquals(((Button) v).getText())) return (Button) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                Button found = findButton(g.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }

    void onDestroy() {
        dismiss(nameDialog);
        // themetest14：畫面被收掉不再中止合併（99 決定）：合併在背景做完，結果存起來等下次打開圖知領取。
        destroyed = true;
        dismiss(listDialog);
        dismiss(notZipDialog);
        dismiss(progressDialog);
        dismiss(resultDialog);
    }

    private static void dismiss(AlertDialog d) {
        try { if (d != null && d.isShowing()) d.dismiss(); } catch (Exception ignored) { }
    }

    private int dp(float v) { return Math.round(v * host.activity().getResources().getDisplayMetrics().density); }
}
