package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executor;

/** themetest7 畫面：右邊把手與面板、選檔、進度與取消、結果頁（儲存／分享）、失敗說明。 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = "zh-rTW-w393dp-h873dp-440dpi")
public class MergeUiTest {
    private static int batch = 500;

    // ── 小工具 ───────────────────────────────────────────────────────────
    private static <T extends View> T find(View root, Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                T f = find(g.getChildAt(i), type);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static void collectText(View v, StringBuilder out) {
        if (v instanceof TextView) out.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectText(g.getChildAt(i), out);
        }
    }

    private static String textOf(AlertDialog d) {
        StringBuilder sb = new StringBuilder();
        collectText(d.getWindow().getDecorView(), sb);
        return sb.toString();
    }

    private static boolean tap(View v) {
        long t = SystemClock.uptimeMillis();
        boolean a = v.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10, 10, 0));
        boolean b = v.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 10, 10, 0));
        return a && b;
    }

    private static File jpeg(File dir, String name, int seed, String exif) throws Exception {
        Bitmap bm = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888);
        Random r = new Random(seed);
        int[] px = new int[160 * 120];
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | r.nextInt(0xFFFFFF);
        bm.setPixels(px, 0, 160, 0, 0, 160, 120);
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) { bm.compress(Bitmap.CompressFormat.JPEG, 85, out); }
        bm.recycle();
        if (exif != null) {
            ExifInterface ei = new ExifInterface(f.getAbsolutePath());
            ei.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exif);
            ei.saveAttributes();
        }
        return f;
    }

    private static File pack(Context ctx, String album, File... photos) throws Exception {
        List<PhotoItem> items = new ArrayList<>();
        int order = 0;
        for (File f : photos) {
            Uri u = Uri.fromFile(f);
            PhotoTimeResolver.Metadata m = PhotoTimeResolver.read(ctx, u);
            items.add(new PhotoItem(u, m.displayName, m.mimeType, m.captureTime.millis, m.captureTime.source, m.sizeBytes, m.widthPx, m.heightPx, order++));
        }
        MetadataOptions o = new MetadataOptions();
        o.batchName = album;
        return BatchExporter.create(ctx, items, batch++, o, null).zipFile;
    }

    /** 測試用的主畫面：同一個執行緒立刻執行，狀態記在欄位裡。 */
    private static final class FakeHost implements MergeFlow.Host {
        final Activity activity;
        String albumName = "日本之旅";
        boolean busy;
        boolean defer;
        Runnable deferred;
        BatchExporter.Result finished;
        final List<String> statuses = new ArrayList<>();
        int saves, shares, nextBatch = batch + 100;
        FakeHost(Activity a) { activity = a; }
        @Override public Activity activity() { return activity; }
        @Override public boolean isBusy() { return busy; }
        @Override public void setBusy(boolean b, String s) { busy = b; statuses.add(s); }
        @Override public void onMergeFinished(BatchExporter.Result r) { finished = r; }
        @Override public void saveZip() { saves++; }
        @Override public void shareZip() { shares++; }
        @Override public int nextBatchNumber() { return nextBatch; }
        @Override public void rememberBatchNumber(int n) { nextBatch = n; }
        @Override public Executor executor() { return r -> { if (defer) deferred = r; else r.run(); }; }
    }

    private static Intent resultOf(File... zips) {
        Intent data = new Intent();
        ClipData clip = null;
        for (File z : zips) {
            ClipData.Item item = new ClipData.Item(Uri.fromFile(z));
            if (clip == null) clip = new ClipData("zips", new String[]{"application/zip"}, item);
            else clip.addItem(item);
        }
        data.setClipData(clip);
        return data;
    }

    // ── 1. 側邊把手 ───────────────────────────────────────────────────────
    @Test public void handleStaysOutsideTheScrollingPageAndOpensAndCloses() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        SideDrawer drawer = find(activity.findViewById(android.R.id.content), SideDrawer.class);
        assertNotNull("主畫面要有側邊把手", drawer);
        View handle = drawer.handleView();
        assertEquals(View.VISIBLE, handle.getVisibility());
        assertEquals(SideDrawer.HANDLE_DESCRIPTION, handle.getContentDescription());
        // 不管主畫面怎麼捲：把手不在 ScrollView 裡面
        for (View p = handle; p.getParent() instanceof View; p = (View) p.getParent()) assertFalse("把手不能在捲動區裡", p.getParent() instanceof ScrollView);
        ScrollView scroll = find(activity.findViewById(android.R.id.content), ScrollView.class);
        assertNotNull(scroll);
        assertTrue("把手和主畫面是兄弟，不是子孫", drawer.getParent() == scroll.getParent());
        // 收起時不擋主畫面：蓋住畫面的透明層與面板都不可見
        assertEquals(View.GONE, drawer.scrimView().getVisibility());
        assertEquals(View.INVISIBLE, drawer.panelView().getVisibility());

        // 點一下把手 → 開；點面板外 → 收；再開，按「收起」→ 收；再開，按返回鍵 → 收
        assertFalse(drawer.isOpen());
        assertTrue(tap(handle));
        assertTrue(drawer.isOpen());
        assertEquals(View.VISIBLE, drawer.panelView().getVisibility());
        assertEquals(View.VISIBLE, drawer.scrimView().getVisibility());
        assertEquals(SideDrawer.MERGE_LABEL, drawer.mergeButton().getText().toString());
        drawer.scrimView().performClick();
        assertFalse("點面板外要收起", drawer.isOpen());
        handle.performClick(); // 無障礙「點兩下」
        assertTrue(drawer.isOpen());
        Button closeButton = null;
        for (Button b : buttons(drawer.panelView())) if (b.getText().toString().startsWith("收起")) closeButton = b;
        assertNotNull(closeButton);
        closeButton.performClick();
        assertFalse("按「收起」要收起", drawer.isOpen());
        handle.performClick();
        assertTrue(drawer.isOpen());
        activity.onBackPressed();
        assertFalse("返回鍵先收面板", drawer.isOpen());
        assertFalse("返回鍵收面板時不能離開 App", activity.isFinishing());
    }

    private static List<Button> buttons(View root) {
        List<Button> out = new ArrayList<>();
        if (root instanceof Button) out.add((Button) root);
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) out.addAll(buttons(((ViewGroup) root).getChildAt(i)));
        return out;
    }

    @Test public void pullingTheHandleLeftAlsoOpens() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        SideDrawer drawer = find(activity.findViewById(android.R.id.content), SideDrawer.class);
        View handle = drawer.handleView();
        long t = SystemClock.uptimeMillis();
        handle.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 100, 10, 0));
        handle.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 70, 10, 0));
        assertFalse("拉得不夠遠不開", drawer.isOpen());
        handle.dispatchTouchEvent(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_MOVE, 20, 10, 0));
        assertTrue("往左拉一段就開", drawer.isOpen());
        handle.dispatchTouchEvent(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, 20, 10, 0));
        assertTrue("拉開後放手，不會又被當成點一下關掉", drawer.isOpen());
    }

    @Test public void mergeButtonOpensSystemPickerForSeveralZips() throws Exception {
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        SideDrawer drawer = find(activity.findViewById(android.R.id.content), SideDrawer.class);
        drawer.open();
        drawer.mergeButton().performClick();
        assertFalse("按下去面板要收起", drawer.isOpen());
        ShadowActivity.IntentForResult started = shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(started);
        assertEquals(MergeFlow.REQUEST_PICK_ZIPS, started.requestCode);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.intent.getAction());
        assertTrue("要能多選", started.intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));
        assertEquals("只讓選 ZIP", "application/zip", started.intent.getType());
        assertTrue("資料夾要能點進去（OPEN_DOCUMENT 本來就能瀏覽資料夾）", started.intent.hasCategory(Intent.CATEGORY_OPENABLE));
        assertTrue(Arrays.asList(started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)).contains("application/zip"));
    }

    // ── 2. 選檔 → 確認 → 合併 → 結果 ─────────────────────────────────────
    @Test public void pickConfirmMergeAndResultPage() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mu").toFile();
        File a = pack(ctx, "DayA", jpeg(d, "a1.jpg", 1, "2026:12:05 08:00:00"), jpeg(d, "a2.jpg", 2, "2026:12:07 08:00:00"));
        File b = pack(ctx, "DayB", jpeg(d, "b1.jpg", 3, "2026:12:06 08:00:00"), jpeg(d, "a1_copy.jpg", 1, "2026:12:05 08:00:00"));
        Files.copy(d.toPath().resolve("a1.jpg"), d.toPath().resolve("a1_copy.jpg"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        b = pack(ctx, "DayB", new File(d, "b1.jpg"), new File(d, "a1_copy.jpg"));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        FakeHost host = new FakeHost(activity);
        MergeFlow flow = new MergeFlow(host);

        // 選擇器只給 1 個：只能「再加一個」，不能開始合併
        assertTrue(flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a)));
        AlertDialog list = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(textOf(list), textOf(list).contains("至少要 2 個"));
        assertEquals("再加一個", list.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertEquals("只有 1 個時沒有「開始合併」", View.GONE, list.getButton(AlertDialog.BUTTON_NEUTRAL).getVisibility());
        // 再加一個 → 又選到 B：變成 2 個，可以開始合併
        assertTrue(flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(b)));
        list = ShadowAlertDialog.getLatestAlertDialog();
        String listText = textOf(list);
        assertTrue(listText, listText.contains("已選 2 個相簿"));
        assertTrue(listText.contains(a.getName()) && listText.contains(b.getName()));
        assertEquals("開始合併", list.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertEquals("再加一個", list.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        // 同一個又選一次不會重複加入
        assertTrue(flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a)));
        assertEquals(2, flow.pickedSources().size());

        // 開始合併
        pressPositive(flow, host.albumName);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertNotNull("要有合併成功的結果", host.finished);
        assertEquals("日本之旅", host.finished.albumName);
        assertTrue(host.finished.zipFile.isFile());
        assertEquals(3, host.finished.imageCount); // a1、a2、b1；a1 的複本被去掉
        assertFalse("做完不再忙碌", host.busy);
        assertTrue(host.nextBatch > batch); // 批次號有往後記
        AlertDialog result = ShadowAlertDialog.getLatestAlertDialog();
        String text = textOf(result);
        assertTrue(text, text.contains("已合併 2 包，共 3 張，去掉 1 張重複"));
        assertTrue(text, text.contains("日本之旅.zip"));
        assertNotNull(flow.resultSaveButton());
        assertNotNull(flow.resultShareButton());
        flow.resultSaveButton().performClick();
        flow.resultShareButton().performClick();
        assertEquals(1, host.saves);
        assertEquals(1, host.shares);
        assertTrue("按儲存不關結果頁", result.isShowing());
    }

    @Test public void noDuplicatesSentenceAndNoAlbumNameUsesDefault() throws Exception {
        assertEquals("已合併 3 包，共 66 張，去掉 4 張重複", MergeText.resultSentence(3, 66, 4));
        assertEquals("已合併 2 包，共 5 張，沒有重複", MergeText.resultSentence(2, 5, 0));
    }

    // themetest13（原 themetest11）：確認視窗不再提「原本的 ZIP 不會被改動」，
    // 同名時（忽略手機自動加的「 (1)」）才顯示紅字「有相同名稱」。
    @Test public void pickedDialogNoLongerMentionsOriginalZipUntouched() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mu2").toFile();
        File a = pack(ctx, "日本之旅", jpeg(d, "a1.jpg", 1, "2026:12:05 08:00:00"));
        File b = pack(ctx, "聚餐", jpeg(d, "b1.jpg", 2, "2026:12:06 08:00:00"));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        MergeFlow flow = new MergeFlow(new FakeHost(activity));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(b));
        String text = textOf(ShadowAlertDialog.getLatestAlertDialog());
        assertFalse(text, text.contains("原本的 ZIP 不會被改動"));
        assertFalse("名稱不同不該有紅字", text.contains("有相同名稱"));
    }

    @Test public void pickedDialogShowsRedWarningWhenNamesMatchIgnoringPhoneSuffix() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mu3").toFile();
        File a = pack(ctx, "日本之旅", jpeg(d, "a1.jpg", 1, "2026:12:05 08:00:00"));
        File dup = new File(a.getParentFile(), "日本之旅 (1).zip");
        Files.copy(a.toPath(), dup.toPath());
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        MergeFlow flow = new MergeFlow(new FakeHost(activity));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(dup));
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        String text = textOf(dialog);
        assertTrue(text, text.contains("有相同名稱"));
    }

    @Test public void normalizeZipNameIgnoresPhoneDuplicateSuffix() {
        assertEquals("相簿.zip", MergeText.normalizeZipName("相簿 (1).zip"));
        assertEquals("相簿.zip", MergeText.normalizeZipName("相簿(2).zip"));
        assertEquals("相簿.zip", MergeText.normalizeZipName("相簿.zip"));
        assertFalse(MergeText.hasDuplicateNames(Arrays.asList("日本之旅.zip", "聚餐.zip")));
        assertTrue(MergeText.hasDuplicateNames(Arrays.asList("日本之旅.zip", "日本之旅 (1).zip")));
    }

    // themetest15：取名視窗按「返回清單」、清單按「取消」，已選的 ZIP 都保留。
    @Test public void pickedZipsSurviveBackAndCancel() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mk").toFile();
        File a = pack(ctx, "甲", jpeg(d, "a1.jpg", 81, "2026:12:05 08:00:00"));
        File b = pack(ctx, "乙", jpeg(d, "b1.jpg", 82, "2026:12:06 08:00:00"));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        FakeHost host = new FakeHost(activity);
        MergeFlow flow = new MergeFlow(host);
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a, b));
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        flow.nameDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(2, flow.pickedSources().size());
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(2, flow.pickedSources().size());
        flow.start();
        assertTrue(textOf(ShadowAlertDialog.getLatestAlertDialog()).contains("已選 2 個相簿"));
        assertNull(host.finished);
    }

    // themetest16（01）：合併清單每一列有「移除」，只拿掉那一個；全部拿掉就關視窗。
    @Test public void removeTakesOutOnlyTheWrongZip() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mr").toFile();
        File a = pack(ctx, "甲", jpeg(d, "a1.jpg", 91, "2026:12:05 08:00:00"));
        File b = pack(ctx, "乙", jpeg(d, "b1.jpg", 92, "2026:12:06 08:00:00"));
        File c = pack(ctx, "丙", jpeg(d, "c1.jpg", 93, "2026:12:07 08:00:00"));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        MergeFlow flow = new MergeFlow(new FakeHost(activity));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a, b, c));
        AlertDialog list = flow.listDialog();
        assertTrue(textOf(list), textOf(list).contains("已選 3 個相簿"));
        // 拿掉中間那個（乙）
        Button remove = list.getWindow().getDecorView().findViewWithTag(MergeFlow.TAG_REMOVE + 1);
        assertEquals("移除", remove.getText().toString());
        remove.performClick();
        assertEquals(2, flow.pickedSources().size());
        assertEquals(a.getName(), flow.pickedSources().get(0).displayName());
        assertEquals(c.getName(), flow.pickedSources().get(1).displayName());
        list = flow.listDialog();
        String text = textOf(list);
        assertTrue(text, text.contains("已選 2 個相簿") && !text.contains(b.getName()));
        assertEquals("開始合併", list.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        // 再拿掉一個：剩 1 個，只能「再加一個」
        ((Button) list.getWindow().getDecorView().findViewWithTag(MergeFlow.TAG_REMOVE + 0)).performClick();
        list = flow.listDialog();
        assertTrue(textOf(list).contains("至少要 2 個"));
        assertEquals("再加一個", list.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        // 最後一個也拿掉：視窗關掉，下次按「合併相簿」重新選檔
        ((Button) list.getWindow().getDecorView().findViewWithTag(MergeFlow.TAG_REMOVE + 0)).performClick();
        assertTrue(flow.pickedSources().isEmpty());
        assertFalse(list.isShowing());
        flow.start();
        assertNotNull("沒有已選的就開選檔器", shadowOf(activity).getNextStartedActivityForResult());
    }

    // themetest16（01）：合併的取名視窗勾「＋年月」，範例顯示「圖知_年月_001.jpg」，不用當月日期。
    @Test public void mergeNameExampleShowsMonthPlaceholder() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mm").toFile();
        File a = pack(ctx, "甲", jpeg(d, "a1.jpg", 94, "2026:12:05 08:00:00"));
        File b = pack(ctx, "乙", jpeg(d, "b1.jpg", 95, "2026:12:06 08:00:00"));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        MergeFlow flow = new MergeFlow(new FakeHost(activity));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a, b));
        flow.listDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(android.os.Looper.getMainLooper()).idle();
        View root = flow.nameDialog().getWindow().getDecorView();
        TextView example = root.findViewWithTag(NameDialog.TAG_EXAMPLE);
        assertEquals("照片檔名　圖知_001.jpg", example.getText().toString());
        ((android.widget.CheckBox) root.findViewWithTag(NameDialog.TAG_MONTH)).setChecked(true);
        assertEquals("照片檔名　圖知_年月_001.jpg", example.getText().toString());
    }

    // ── 3. 進度與取消 ─────────────────────────────────────────────────────
    @Test public void cancelStopsMergeAndLeavesNothingBehind() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mc").toFile();
        File a = pack(ctx, "DayA", jpeg(d, "a1.jpg", 11, "2026:12:05 08:00:00"));
        File b = pack(ctx, "DayB", jpeg(d, "b1.jpg", 12, "2026:12:06 08:00:00"));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        FakeHost host = new FakeHost(activity);
        host.defer = true; // 先不跑，讓使用者有機會按取消
        MergeFlow flow = new MergeFlow(host);
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a, b));
        pressPositive(flow, host.albumName);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue("開始後是忙碌狀態", host.busy);
        AlertDialog progress = flow.progressDialog();
        assertNotNull(progress);
        assertTrue(progress.isShowing());
        assertTrue(textOf(progress), textOf(progress).contains("可以隨時取消"));
        assertTrue("合併時保持螢幕", (activity.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
        Button cancel = progress.getButton(AlertDialog.BUTTON_NEGATIVE);
        assertEquals("取消合併", cancel.getText().toString());
        cancel.performClick();
        assertTrue("按取消不會馬上關視窗，要等暫存清完", progress.isShowing());
        assertNotNull(host.deferred);
        host.deferred.run();
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse("取消後進度視窗關掉", progress.isShowing());
        assertNull("取消不會產生結果", host.finished);
        assertFalse(host.busy);
        assertTrue(host.statuses.get(host.statuses.size() - 1).contains("已取消"));
        assertEquals(0, (activity.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        File[] work = new File(ctx.getCacheDir(), "work").listFiles();
        assertTrue("暫存清乾淨", work == null || work.length == 0);
    }

    // ── 4. 失敗與舊格式：用白話說明 ───────────────────────────────────────
    @Test public void oldFormatPackageIsExplainedInPlainWords() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mo").toFile();
        File good = pack(ctx, "DayA", jpeg(d, "a1.jpg", 21, "2026:12:05 08:00:00"));
        File old = new File(d, "舊版相簿.zip");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new FileOutputStream(old))) {
            z.putNextEntry(new java.util.zip.ZipEntry("batch_001/batch_001.json"));
            z.write("{\"schema_version\":\"1.0\",\"images\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            z.closeEntry();
        }
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        FakeHost host = new FakeHost(activity);
        MergeFlow flow = new MergeFlow(host);
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(good, old));
        pressPositive(flow, host.albumName);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        AlertDialog err = ShadowAlertDialog.getLatestAlertDialog();
        String text = textOf(err);
        assertTrue(text, text.contains("無法合併"));
        assertTrue(text, text.contains("舊版相簿.zip"));
        assertTrue(text, text.contains("不是新格式，這版先不合併"));
        assertTrue("要說明為什麼", text.contains("舊版圖知") && text.contains("拍攝時間") && text.contains("重新整理"));
        assertNull(host.finished);
        assertFalse(host.busy);
        File[] work = new File(ctx.getCacheDir(), "work").listFiles();
        assertTrue(work == null || work.length == 0);
    }

    // ── 文字小工具 ────────────────────────────────────────────────────────
    @Test public void textHelpers() {
        AlbumMerger.MergeException tooBig = new AlbumMerger.MergeException("合併後約 5.0 GB，超過這一版能做的上限（約 4 GB）。請分兩次合併。");
        assertEquals(tooBig.getMessage(), MergeText.failureText(tooBig));
        assertTrue(MergeText.failureText(new IllegalStateException("壞了")).contains("原本的相簿 ZIP 沒有被改動"));
        // 進度：各階段不倒退
        int last = -1;
        String[][] steps = {{AlbumMerger.MSG_CHECK + " 1/2：a", "0", "2"}, {AlbumMerger.MSG_CHECK + " 2/2：b", "1", "2"},
                {AlbumMerger.MSG_READ + "1/2 個相簿：a", "0", "2"}, {AlbumMerger.MSG_READ + "2/2 個相簿：b", "1", "2"},
                {AlbumMerger.MSG_PDF, "0", "10"}, {AlbumMerger.MSG_PDF + " 5/10", "5", "10"}, {AlbumMerger.MSG_PDF + " 10/10", "10", "10"},
                {AlbumMerger.MSG_WRITE, "10", "10"}};
        for (String[] s : steps) {
            int p = MergeText.percent(Integer.parseInt(s[1]), Integer.parseInt(s[2]), s[0]);
            assertTrue(s[0] + " → " + p, p >= last && p >= 0 && p <= 100);
            last = p;
        }
        assertEquals(97, MergeText.percent(10, 10, AlbumMerger.MSG_WRITE));
        // 補充說明最多 5 則
        ArrayList<String> warnings = new ArrayList<>();
        for (int i = 0; i < 8; i++) warnings.add("提示" + i);
        AlbumMerger.Result r = new AlbumMerger.Result("BATCH_001", "x", new File("x.zip"), 5, 1, 2, 2, warnings);
        List<String> lines = MergeText.extraLines(r);
        assertEquals("有 2 張沒有拍攝時間，已排在最後。", lines.get(0));
        assertEquals(1 + 5 + 1, lines.size());
        assertTrue(lines.get(6).contains("還有 3 則"));
        assertEquals("", MergeText.size(-1));
        assertEquals("3 MB", MergeText.size(3L * 1024 * 1024));
    }

    // ── Uri 來源也要做快速預檢（不讀照片）─────────────────────────────────
    @Test public void streamPrecheckRejectsBadPackageWithoutReadingPhotos() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("ms").toFile();
        File goodZip = pack(ctx, "DayA", jpeg(d, "a1.jpg", 31, "2026:12:05 08:00:00"), jpeg(d, "a2.jpg", 32, "2026:12:06 08:00:00"));
        final long[] read = {0};
        AlbumMerger.Source good = new AlbumMerger.Source() {
            @Override public String displayName() { return "good.zip"; }
            @Override public long sizeBytes() { return goodZip.length(); }
            @Override public InputStream open() throws IOException {
                return new FilterInputStream(new java.io.FileInputStream(goodZip)) {
                    @Override public int read(byte[] b, int off, int len) throws IOException { int n = super.read(b, off, len); if (n > 0) read[0] += n; return n; }
                    @Override public int read() throws IOException { int n = super.read(); if (n >= 0) read[0]++; return n; }
                };
            }
        };
        File bad = new File(d, "bad.zip");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new FileOutputStream(bad))) {
            z.putNextEntry(new java.util.zip.ZipEntry("x.txt"));
            z.write(1);
            z.closeEntry();
        }
        try {
            AlbumMerger.merge(ctx, Arrays.asList(good, AlbumMerger.fileSource(bad)), "X", batch++, null, null);
            org.junit.Assert.fail();
        } catch (AlbumMerger.MergeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("bad.zip"));
        }
        assertTrue("預檢只讀到 JSON 就停，不讀照片（讀了 " + read[0] + " / " + goodZip.length() + "）", read[0] > 0 && read[0] < goodZip.length());
        File[] work = new File(ctx.getCacheDir(), "work").listFiles();
        assertTrue(work == null || work.length == 0);
    }

    // ── UriZipSource ──────────────────────────────────────────────────────
    @Test public void uriSourceReadsNameSizeAndBytes() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mu2").toFile();
        File z = pack(ctx, "DayA", jpeg(d, "a1.jpg", 41, null));
        UriZipSource s = new UriZipSource(ctx.getContentResolver(), Uri.fromFile(z));
        assertEquals(z.getName(), s.displayName());
        try (InputStream in = s.open()) { assertEquals(z.length(), in.readAllBytes().length); }
    }

    // ── themetest8：面板放大（寬約 55%、高約 40%、上緣約 31%），字與按鈕跟著放大 ──
    @Test public void panelIsLargeAndAnchoredBelowTheVersionLine() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        SideDrawer drawer = new SideDrawer(ctx, null);
        int w = 1080, h = 2400;
        drawer.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        drawer.layout(0, 0, w, h);
        View panel = drawer.panelView();
        assertEquals("寬約螢幕的 55%", Math.round(w * 0.55f), panel.getWidth());
        assertTrue("高至少約螢幕的 40%", panel.getHeight() >= Math.round(h * 0.40f));
        // themetest17：多了「使用說明」，面板要長高到按鈕完整露出，不能被切掉
        android.widget.Button guide = drawer.guideButton();
        assertTrue("「使用說明」要完整在面板裡", guide.getBottom() <= panel.getHeight() - panel.getPaddingBottom());
        assertTrue("面板不超出畫面底", panel.getBottom() <= h);
        assertEquals("上緣約在 31% 處（版本號那一行）", Math.round(h * 0.31f), panel.getTop());
        assertTrue("不超出畫面右邊", panel.getRight() <= w);
        assertTrue("不超出畫面下緣", panel.getBottom() <= h);
        // 收起時整個面板在畫面外
        assertTrue(panel.getTranslationX() >= panel.getWidth());
        drawer.open();
        // 字與按鈕放大：標題 24sp、按鈕 24sp 且至少 80dp 高、說明 17sp
        float density = ctx.getResources().getDisplayMetrics().density;
        float scaled = ctx.getResources().getDisplayMetrics().scaledDensity;
        Button merge = drawer.mergeButton();
        assertEquals(24f, merge.getTextSize() / scaled, 0.6f);
        assertTrue("按鈕至少 80dp 高：" + merge.getLayoutParams().height / density, merge.getLayoutParams().height >= Math.round(80 * density));
        List<TextView> texts = new ArrayList<>();
        collectTextViews(panel, texts);
        for (TextView t : texts) assertTrue(t.getText() + " 字不能小於 17sp", t.getTextSize() / scaled >= 16.9f);
        // 換一種螢幕大小（小一點的手機）：比例不變
        SideDrawer small = new SideDrawer(ctx, null);
        small.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
        small.layout(0, 0, 720, 1600);
        assertEquals(Math.round(720 * 0.55f), small.panelView().getWidth());
        assertTrue("小螢幕：高至少 40%", small.panelView().getHeight() >= Math.round(1600 * 0.40f));
        assertTrue("小螢幕：不超出畫面下緣", small.panelView().getBottom() <= 1600);
    }

    private static void collectTextViews(View v, List<TextView> out) {
        if (v instanceof TextView) out.add((TextView) v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collectTextViews(((ViewGroup) v).getChildAt(i), out);
    }

    // ── themetest9：只能選 ZIP ────────────────────────────────────────────
    @Test public void zipNameCheck() {
        assertTrue(MergeText.isZipName("日本之旅.zip"));
        assertTrue(MergeText.isZipName("DAY1.ZIP"));
        assertTrue(MergeText.isZipName("a.b.Zip"));
        assertFalse(MergeText.isZipName("報告.pdf"));
        assertFalse(MergeText.isZipName("IMG_001.jpg"));
        assertFalse(MergeText.isZipName("zip"));
        assertFalse(MergeText.isZipName("a.zip.pdf"));
        assertFalse(MergeText.isZipName(null));
        assertEquals("請選擇圖知 ZIP 檔", MergeText.NOT_ZIP_MESSAGE);
    }

    @Test public void nonZipFilesAreRefusedWithPlainMessage() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        File d = Files.createTempDirectory("mz").toFile();
        File zip = pack(ctx, "DayA", jpeg(d, "a1.jpg", 51, "2026:12:05 08:00:00"));
        File photo = jpeg(d, "IMG_9999.jpg", 52, null);
        File pdf = new File(d, "報告.pdf");
        Files.write(pdf.toPath(), "%PDF-1.4".getBytes());
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        FakeHost host = new FakeHost(activity);
        MergeFlow flow = new MergeFlow(host);

        // 只選到 PDF 和照片：一個都不收，白話提示，並可以重新選擇
        assertTrue(flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(pdf, photo)));
        assertEquals(0, flow.pickedSources().size());
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        String text = textOf(dialog);
        assertTrue(text, text.contains("請選擇圖知 ZIP 檔"));
        assertTrue(text, text.contains("報告.pdf") && text.contains("IMG_9999.jpg"));
        assertEquals("重新選擇", dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());

        // ZIP 和照片混著選：ZIP 留下、照片不收，提示後回到已選清單
        assertTrue(flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(zip, photo)));
        assertEquals(1, flow.pickedSources().size());
        assertEquals(zip.getName(), flow.pickedSources().get(0).displayName());
        dialog = ShadowAlertDialog.getLatestAlertDialog();
        text = textOf(dialog);
        assertTrue(text, text.contains("請選擇圖知 ZIP 檔"));
        assertFalse("提示裡不列出已收下的 ZIP", text.contains(zip.getName()));
        assertEquals("知道了", dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue("按知道了回到已選清單", textOf(ShadowAlertDialog.getLatestAlertDialog()).contains("至少要 2 個"));

        // 只有 .zip（含大寫）才收
        File upper = new File(d, "COPY.ZIP");
        Files.copy(zip.toPath(), upper.toPath());
        assertTrue(flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(upper)));
        assertEquals(2, flow.pickedSources().size());
    }

    // ── themetest10：存好之後，結果視窗要顯示「已儲存」，不能停在沒存的樣子 ──
    private AlertDialog mergedResult(Context ctx, FakeHost host, MergeFlow flow) throws Exception {
        File d = Files.createTempDirectory("msv").toFile();
        File a = pack(ctx, "DayA", jpeg(d, "a1.jpg", 61, "2026:12:05 08:00:00"));
        File b = pack(ctx, "DayB", jpeg(d, "b1.jpg", 62, "2026:12:06 08:00:00"));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a, b));
        pressPositive(flow, host.albumName);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertNotNull(host.finished);
        return flow.resultDialog();
    }

    @Test public void resultWindowShowsSavingThenSavedThenFailure() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_Tuzhi_Dialog);
        FakeHost host = new FakeHost(activity);
        MergeFlow flow = new MergeFlow(host);
        mergedResult(ctx, host, flow);
        // 一開始：沒有儲存狀態
        assertEquals(View.GONE, flow.resultSaveStatusView().getVisibility());
        assertEquals("儲存", flow.resultSaveButton().getText().toString());
        // 開始複製：正在儲存、按鈕暫停、有進度
        flow.onSaveStarted();
        assertEquals(View.VISIBLE, flow.resultSaveStatusView().getVisibility());
        assertTrue(flow.resultSaveStatusView().getText().toString().contains("正在儲存"));
        assertFalse(flow.resultSaveButton().isEnabled());
        assertFalse(flow.resultShareButton().isEnabled());
        assertEquals(View.VISIBLE, flow.resultSaveBarView().getVisibility());
        flow.resultSaveButton().performClick();
        assertEquals("存的時候再按儲存不會又開一次選位置", 0, host.saves);
        flow.onSaveProgress(40);
        assertEquals(40, flow.resultSaveBarView().getProgress());
        assertTrue(flow.resultSaveStatusView().getText().toString().contains("40%"));
        // 完成：明確寫已儲存到手機＋檔名，按鈕恢復
        flow.onSaveFinished("日本之旅.zip", null);
        assertEquals("✓ 已儲存到手機：日本之旅.zip", flow.resultSaveStatusView().getText().toString());
        assertEquals("已儲存 ✓", flow.resultSaveButton().getText().toString());
        assertEquals(View.GONE, flow.resultSaveBarView().getVisibility());
        assertTrue(flow.resultSaveButton().isEnabled() && flow.resultShareButton().isEnabled());
        flow.resultSaveButton().performClick();
        assertEquals("存好後還可以另存一份", 1, host.saves);
        // 失敗：白話說原因，可以再試
        flow.onSaveStarted();
        flow.onSaveFinished("x.zip", "空間不足");
        String failed = flow.resultSaveStatusView().getText().toString();
        assertTrue(failed, failed.startsWith("儲存失敗：空間不足") && failed.contains("請再按一次"));
        assertTrue(flow.resultSaveButton().isEnabled());
    }

    @Test public void savingThroughMainActivityUpdatesTheResultWindow() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class).setup().get();
        MergeFlow flow = activity.mergeFlow();
        File d = Files.createTempDirectory("mse").toFile();
        File a = pack(ctx, "DayA", jpeg(d, "a1.jpg", 71, "2026:12:05 08:00:00"));
        File b = pack(ctx, "DayB", jpeg(d, "b1.jpg", 72, "2026:12:06 08:00:00"));
        flow.handleActivityResult(MergeFlow.REQUEST_PICK_ZIPS, Activity.RESULT_OK, resultOf(a, b));
        pressPositive(flow, "主畫面合併");
        waitUntil(() -> flow.resultDialog() != null && flow.resultDialog().isShowing(), 90);
        // 按「儲存」→ 系統「建立文件」；選好位置回來
        flow.resultSaveButton().performClick();
        ShadowActivity.IntentForResult save = shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(save);
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, save.intent.getAction());
        File dest = new File(d, "存好的合併包.zip");
        shadowOf(activity).receiveResult(save.intent, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(dest)));
        waitUntil(() -> flow.resultSaveStatusView().getText().toString().contains("已儲存到手機"), 60);
        assertEquals("✓ 已儲存到手機：存好的合併包.zip", flow.resultSaveStatusView().getText().toString());
        assertEquals("已儲存 ✓", flow.resultSaveButton().getText().toString());
        // 真的存了，而且和快取裡的合併包逐位元組相同
        File cached = null;
        File[] batches = new File(ctx.getCacheDir(), "exports").listFiles();
        for (File batch : batches) for (File f : batch.listFiles()) if (f.getName().equals("主畫面合併.zip")) cached = f;
        assertNotNull(cached);
        assertEquals(BatchDocumentNameTest.sha(cached), BatchDocumentNameTest.sha(dest));

        // 存到不能寫的位置：白話失敗訊息，按鈕恢復
        File bad = new File(d, "不存在的資料夾/x.zip");
        flow.resultSaveButton().performClick();
        ShadowActivity.IntentForResult again = shadowOf(activity).getNextStartedActivityForResult();
        shadowOf(activity).receiveResult(again.intent, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(bad)));
        waitUntil(() -> flow.resultSaveStatusView().getText().toString().startsWith("儲存失敗"), 60);
        assertTrue(flow.resultSaveButton().isEnabled());
    }

    private static void waitUntil(java.util.function.BooleanSupplier ok, int seconds) throws Exception {
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end) {
            shadowOf(android.os.Looper.getMainLooper()).idle();
            if (ok.getAsBoolean()) return;
            Thread.sleep(30);
        }
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue("等太久了", ok.getAsBoolean());
    }

    /** 按最新視窗的主要按鈕；按的是「開始合併」時，接著在取名視窗填名字、按「建立」。 */
    private static void pressPositive(MergeFlow flow, String album) {
        android.widget.Button button = ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE);
        boolean startsMerge = "開始合併".contentEquals(button.getText());
        button.performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        if (!startsMerge) return;
        AlertDialog names = flow.nameDialog();
        ((android.widget.EditText) names.getWindow().getDecorView().findViewWithTag(NameDialog.TAG_ALBUM)).setText(album);
        names.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }
}
