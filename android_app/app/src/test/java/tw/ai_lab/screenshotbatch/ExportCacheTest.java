package tw.ai_lab.screenshotbatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** 快取清理：新的一包不會被刪、舊的會被清掉、最近一包永遠保留、半成品與中斷暫存會清。 */
public class ExportCacheTest {
    private static final long H = 60L * 60 * 1000;
    private File cache;
    private long now;

    @Before public void setUp() throws Exception {
        cache = Files.createTempDirectory("tuzhi-cache-").toFile();
        now = System.currentTimeMillis();
        ExportCache.ACTIVE.set(0);
    }

    @After public void tearDown() {
        ExportCache.ACTIVE.set(0);
        ExportCache.deleteTree(cache);
    }

    private File zip(String batch, String name, long ageMillis) throws Exception {
        File dir = new File(cache, "exports/" + batch);
        dir.mkdirs();
        File f = new File(dir, name);
        Files.write(f.toPath(), new byte[]{1, 2, 3});
        f.setLastModified(now - ageMillis);
        dir.setLastModified(now - ageMillis);
        return f;
    }

    private File temp(String path, long ageMillis) throws Exception {
        File f = new File(cache, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), new byte[]{9});
        f.setLastModified(now - ageMillis);
        for (File p = f.getParentFile(); p != null && !p.equals(cache); p = p.getParentFile()) p.setLastModified(now - ageMillis);
        return f;
    }

    @Test public void oldBatchesRemovedRecentKept() throws Exception {
        File old48 = zip("BATCH_001", "日本之旅.zip", 48 * H);
        File old25 = zip("BATCH_002", "日本之旅.zip", 25 * H);
        File recent23 = zip("BATCH_003", "東京.zip", 23 * H);
        File newest = zip("BATCH_004", "大阪.zip", 5 * 60 * 1000L);
        File legacy = new File(cache, "exports/batch_001.zip");
        Files.write(legacy.toPath(), new byte[]{1});
        legacy.setLastModified(now - 30 * H);
        ExportCache.Report r = ExportCache.clean(cache, now);
        assertFalse(old48.exists());
        assertFalse(old48.getParentFile().exists());
        assertFalse(old25.exists());
        assertFalse("舊版留下的 batch_001.zip 也會清", legacy.exists());
        assertTrue("24 小時內的保留", recent23.exists());
        assertTrue("新的一包不會被刪", newest.exists());
        assertEquals(3, r.removedBatches);
        assertEquals("BATCH_004", r.keptNewest);
    }

    @Test public void newestAlwaysKeptEvenIfOld() throws Exception {
        File a = zip("BATCH_001", "a.zip", 72 * H);
        File b = zip("BATCH_002", "b.zip", 50 * H);
        ExportCache.clean(cache, now);
        assertFalse(a.exists());
        assertTrue("只剩一包時，再舊也保留（使用者可能還要分享）", b.exists());
    }

    @Test public void failedTempRemovedButRunningKept() throws Exception {
        File partOld = temp("exports/BATCH_005/日本之旅.zip.part", 2 * H);
        File workOld = temp("work/BATCH_006/originals/日本之旅_001.jpg", 3 * H);
        File workFresh = temp("work/BATCH_007/originals/日本之旅_001.jpg", 10 * 60 * 1000L);
        File keep = zip("BATCH_004", "大阪.zip", 1 * H);
        ExportCache.clean(cache, now);
        assertFalse("中途失敗的 .part 會清", partOld.getParentFile().exists());
        assertFalse("中斷留下的暫存會清", workOld.getParentFile().getParentFile().exists());
        assertTrue("剛建立的暫存（可能正在打包）不動", workFresh.exists());
        assertTrue(keep.exists());
    }

    @Test public void nothingTemporaryTouchedWhilePackaging() throws Exception {
        File partOld = temp("exports/BATCH_005/日本之旅.zip.part", 2 * H);
        File workOld = temp("work/BATCH_006/x.jpg", 3 * H);
        ExportCache.ACTIVE.incrementAndGet();
        ExportCache.clean(cache, now);
        assertTrue(partOld.exists());
        assertTrue(workOld.exists());
    }

    @Test public void emptyOrMissingCacheIsFine() {
        ExportCache.Report r = ExportCache.clean(cache, now);
        assertEquals(0, r.removedBatches);
        assertEquals(0, r.removedTemp);
    }
}
