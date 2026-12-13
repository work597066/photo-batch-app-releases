package tw.ai_lab.screenshotbatch;

import java.io.File;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 快取清理（純 Java，單元測試直接呼叫）。
 * - exports/：超過保留時間的舊批次刪掉，但「最近一包」永遠保留（不論多舊）。舊版留下的 batch_NNN.zip 也照同規則。
 * - exports/ 裡沒完成的 *.part 半成品、work/ 裡打包中途失敗留下的暫存：沒有正在打包、且超過 1 小時沒動才刪。
 * 分享出去的檔案靠 FileProvider 讀快取裡的 ZIP，所以給接收端 24 小時讀完；儲存是複製到使用者選的位置，不受影響。
 */
final class ExportCache {
    static final long KEEP_MILLIS = 24L * 60 * 60 * 1000;
    static final long STALE_WORK_MILLIS = 60L * 60 * 1000;
    static final String PART_SUFFIX = ".part";

    /** 正在打包的數量（同一個程序內）。有打包在跑時不碰 work/ 與 .part。 */
    static final AtomicInteger ACTIVE = new AtomicInteger();

    /**
     * themetest14：exports/ 底下絕對不能清的批次資料夾名稱（例如 BATCH_007）。
     * 合併在背景做完、使用者還沒回來領取結果時，那一包放在這裡，啟動清快取不會把它刪掉。
     */
    static final Set<String> PROTECTED = ConcurrentHashMap.newKeySet();

    static final class Report {
        int removedBatches;
        int removedTemp;
        String keptNewest;
    }

    private ExportCache() {}

    static Report clean(File cacheDir, long nowMillis) {
        Report report = new Report();
        boolean busy = ACTIVE.get() > 0;
        File exports = new File(cacheDir, "exports");
        File[] entries = exports.listFiles();
        if (entries != null) {
            // 先找「最近一包」：已完成 ZIP 的修改時間最新者。
            File newest = null;
            long newestTime = Long.MIN_VALUE;
            for (File entry : entries) {
                long t = finishedTime(entry);
                if (t != Long.MIN_VALUE && t > newestTime) { newestTime = t; newest = entry; }
            }
            if (newest != null) report.keptNewest = newest.getName();
            for (File entry : entries) {
                if (entry.equals(newest) || PROTECTED.contains(entry.getName())) continue;
                long finished = finishedTime(entry);
                if (finished == Long.MIN_VALUE) {
                    // 沒有完成的 ZIP：中途失敗或被系統中斷的半成品。
                    if (!busy && nowMillis - latestTime(entry) > STALE_WORK_MILLIS) {
                        deleteTree(entry);
                        report.removedTemp++;
                    }
                } else if (nowMillis - finished > KEEP_MILLIS) {
                    deleteTree(entry);
                    report.removedBatches++;
                } else if (!busy) {
                    // 留下的批次資料夾裡若有殘留 .part，也一併清掉。
                    File[] inner = entry.isDirectory() ? entry.listFiles() : null;
                    if (inner != null) for (File f : inner) {
                        if (f.getName().endsWith(PART_SUFFIX) && nowMillis - f.lastModified() > STALE_WORK_MILLIS) {
                            deleteTree(f);
                            report.removedTemp++;
                        }
                    }
                }
            }
        }
        if (!busy) {
            File[] work = new File(cacheDir, "work").listFiles();
            if (work != null) for (File dir : work) {
                if (nowMillis - latestTime(dir) > STALE_WORK_MILLIS) {
                    deleteTree(dir);
                    report.removedTemp++;
                }
            }
        }
        return report;
    }

    /** 已完成 ZIP 的時間；沒有完成的 ZIP 回傳 MIN_VALUE。 */
    private static long finishedTime(File entry) {
        if (entry.isFile()) return entry.getName().endsWith(".zip") ? entry.lastModified() : Long.MIN_VALUE;
        File[] files = entry.listFiles();
        long best = Long.MIN_VALUE;
        if (files != null) for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".zip")) best = Math.max(best, f.lastModified());
        }
        return best;
    }

    private static long latestTime(File root) {
        long t = root.lastModified();
        File[] children = root.listFiles();
        if (children != null) for (File child : children) t = Math.max(t, latestTime(child));
        return t;
    }

    static void deleteTree(File root) {
        if (root == null || !root.exists()) return;
        File[] children = root.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        root.delete();
    }
}
