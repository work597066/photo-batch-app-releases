package tw.ai_lab.screenshotbatch;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * 合併 ZIP v1（核心，沒有畫面）：把多個「新格式圖知相簿」合成一本。
 *
 * 規則（99 定）：檔名只用使用者給的名字、不加日期序號；sha256 完全相同才算重複（留一張）；
 * 依 JSON 的牆上時間（capture_time_local，不換算時區）重排並重新編號；沒時間的排最後；同一秒（或都沒時間）依原檔名、再依 sha256，所以結果和選檔順序無關；
 * 原照片 STORED、位元組不變。來源包完全不動（只讀）。
 *
 * 流程：串流讀每個來源 ZIP（ZipInputStream，一次走完）→ 照片邊寫暫存邊算 sha256 → 與 JSON 比對 →
 * 排序、去重、重新命名 → 重做 PDF 與 JSON → 寫新 ZIP（先 .part、完成才改名）。
 * 任何失敗或取消都清掉暫存與半成品。
 */
final class AlbumMerger {
    /** 來源 ZIP。可以是檔案，也可以是之後 App 的 Uri（open 每次回傳新的串流）。 */
    interface Source {
        String displayName();
        /** 大小（bytes），不知道回傳 -1。只用來估空間。 */
        long sizeBytes();
        InputStream open() throws IOException;
        /** 本機檔案（有的話合併前可用 ZIP 目錄快速預檢；沒有就回傳 null，邊讀邊檢查）。 */
        default File file() { return null; }
    }

    static Source fileSource(File file) {
        return new Source() {
            @Override public String displayName() { return file.getName(); }
            @Override public long sizeBytes() { return file.length(); }
            @Override public InputStream open() throws IOException { return new java.io.FileInputStream(file); }
            @Override public File file() { return file; }
        };
    }

    interface CancelSignal { boolean isCancelled(); }

    /** 合併失敗（訊息是要給使用者看的中文說明）。 */
    static class MergeException extends Exception {
        MergeException(String message) { super(message); }
    }

    /** 使用者取消。 */
    static final class CancelledException extends MergeException {
        CancelledException() { super("已取消合併。"); }
    }

    private static final class CancelledRuntime extends RuntimeException {
        CancelledRuntime() { super("cancelled", null, false, false); }
    }

    static final class Result {
        final String batchId;
        final String albumName;
        final File zipFile;
        final int photoCount;
        final int duplicatesSkipped;
        final int undatedCount;
        final int sourceCount;
        /** 要給使用者看的提示（JSON 與檔案不符、略過的列…）。 */
        final List<String> warnings;
        Result(String batchId, String albumName, File zipFile, int photoCount, int duplicatesSkipped,
               int undatedCount, int sourceCount, List<String> warnings) {
            this.batchId = batchId;
            this.albumName = albumName;
            this.zipFile = zipFile;
            this.photoCount = photoCount;
            this.duplicatesSkipped = duplicatesSkipped;
            this.undatedCount = undatedCount;
            this.sourceCount = sourceCount;
            this.warnings = warnings;
        }
        /** 結果頁文字（畫面還沒定，先給純文字）。 */
        String summary() {
            StringBuilder sb = new StringBuilder();
            sb.append("已合併 ").append(sourceCount).append(" 個相簿，共 ").append(photoCount).append(" 張照片。\n");
            sb.append("已略過 ").append(duplicatesSkipped).append(" 張完全相同的照片。");
            if (undatedCount > 0) sb.append("\n有 ").append(undatedCount).append(" 張沒有拍攝時間，排在最後。");
            for (String w : warnings) sb.append("\n").append(w);
            return sb.toString();
        }
    }

    /** 輸入大小的幾倍當作需要的空間（暫存解開＋新 ZIP＋PDF；交接文件寫 2.5～3 倍）。 */
    static final double SPACE_FACTOR = 3.0;
    /**
     * 結果上限：Android 的 ZipOutputStream 不支援 Zip64（單檔／總量 4GB、條目 65535）。
     * 超過先擋下，請使用者分兩次合併（v1 退一步方案；自動拆分是之後的版本）。
     */
    static final long MAX_RESULT_BYTES = 4L * 1024 * 1024 * 1024 - 64L * 1024 * 1024;
    static final int MAX_PHOTOS = 60000;

    /** themetest13：有 Immich-Go 旁檔時條目數變多，上限改用跟單次匯出一樣低的那個。 */
    static int maxPhotosFor(boolean anySidecars) {
        return anySidecars ? BatchExporter.MAX_PHOTOS_IMMICH_GO : MAX_PHOTOS;
    }
    /** 進度訊息開頭（畫面用它判斷階段算進度條）。 */
    static final String MSG_CHECK = "正在檢查相簿";
    static final String MSG_READ = "正在讀取第 ";
    static final String MSG_PDF = "正在重做 PDF";
    static final String MSG_WRITE = "正在寫入新的 ZIP";
    private static final int MAX_JSON_BYTES = 64 * 1024 * 1024;
    private static final Pattern LOCAL_TIME = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}");
    private static final DateTimeFormatter ISO_STAMP = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private AlbumMerger() {}

    /** 動手前的空間估算：已知大小的來源總和 × 3。 */
    static long estimateNeededBytes(List<Source> sources) {
        long total = 0;
        for (Source s : sources) if (s.sizeBytes() > 0) total += s.sizeBytes();
        return (long) (total * SPACE_FACTOR);
    }

    static void checkSpace(File dir, List<Source> sources) throws MergeException {
        long need = estimateNeededBytes(sources);
        long have = dir.getUsableSpace();
        if (need > 0 && have < need) {
            throw new MergeException("空間不足：合併大約需要 " + mb(need) + "，目前只剩 " + mb(have) + "。請先清出空間再試。");
        }
    }

    private static String mb(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f GB", bytes / 1024.0 / 1024 / 1024);
        return Math.max(1, bytes / 1024 / 1024) + " MB";
    }

    // ── 讀來源 ──────────────────────────────────────────────────────────────
    private static final class Incoming {
        String displayName;
        JSONObject json;
        String setId;
        final Map<String, File> files = new LinkedHashMap<>();
        final Map<String, String> shas = new LinkedHashMap<>();
        // themetest13：來源相簿裡每張照片的 Immich-Go 旁檔（<照片檔名>.json），鍵是照片在
        // 這個來源 originals/ 裡的檔名；沒有勾選 Immich-Go 匯出的來源這裡會是空的。
        final Map<String, JSONObject> sidecars = new LinkedHashMap<>();
    }

    private static final class Cand {
        int src;
        int idx;
        File file;
        String sha;
        JSONObject rec;
        String timeLocal;
        String newName;
    }

    static Result merge(Context context, List<Source> sources, String batchNameRaw, int startingBatchNumber,
                        BatchExporter.ProgressListener listener, CancelSignal cancel) throws Exception {
        MetadataOptions names = new MetadataOptions();
        names.batchName = batchNameRaw;
        return merge(context, sources, names, startingBatchNumber, listener, cancel);
    }

    /** names 只取取名的四個欄位：batchName、photoName、sameName、withMonth。 */
    static Result merge(Context context, List<Source> sources, MetadataOptions names, int startingBatchNumber,
                        BatchExporter.ProgressListener listener, CancelSignal cancel) throws Exception {
        final String batchNameRaw = names.batchName;
        if (sources == null || sources.isEmpty()) throw new MergeException("請先選擇要合併的相簿 ZIP。");
        final CancelSignal stop = cancel == null ? () -> false : cancel;
        final long packagedAtMillis = System.currentTimeMillis();

        ExportCache.clean(context.getCacheDir(), packagedAtMillis);
        File cacheDir = context.getCacheDir();
        File exportDir = new File(cacheDir, "exports");
        if (!exportDir.exists() && !exportDir.mkdirs()) throw new MergeException("無法建立暫存輸出資料夾。");
        checkSpace(cacheDir, sources);
        for (int i = 0; i < sources.size(); i++) {
            if (listener != null) listener.onProgress(i, sources.size(), MSG_CHECK + " " + (i + 1) + "/" + sources.size() + "：" + sources.get(i).displayName());
            if (stop.isCancelled()) throw new CancelledException();
            precheck(sources.get(i));
        }
        if (stop.isCancelled()) throw new CancelledException();

        int number = Math.max(1, startingBatchNumber);
        String batchId;
        File workDir;
        File exportBatchDir;
        do {
            batchId = String.format(Locale.US, "BATCH_%03d", number);
            workDir = new File(cacheDir, "work/" + batchId);
            exportBatchDir = new File(exportDir, batchId);
            number++;
        } while (workDir.exists() || exportBatchDir.exists());
        File incomingDir = new File(workDir, "incoming");
        File originalsDir = new File(workDir, "originals");
        if (!incomingDir.mkdirs() || !originalsDir.mkdirs()) throw new MergeException("無法建立暫存資料夾。");
        if (!exportBatchDir.mkdirs()) throw new MergeException("無法建立 ZIP 輸出資料夾。");

        ExportCache.ACTIVE.incrementAndGet();
        try {
            ArrayList<String> warnings = new ArrayList<>();
            ArrayList<Incoming> incomings = new ArrayList<>();
            for (int i = 0; i < sources.size(); i++) {
                if (stop.isCancelled()) throw new CancelledException();
                Source source = sources.get(i);
                if (listener != null) listener.onProgress(i, sources.size(), MSG_READ + (i + 1) + "/" + sources.size() + " 個相簿：" + source.displayName());
                File dir = new File(incomingDir, String.valueOf(i));
                if (!dir.mkdirs()) throw new MergeException("無法建立暫存資料夾。");
                incomings.add(readSource(source, dir, stop));
            }
            // themetest13：只要有任何一個來源帶著 Immich-Go 旁檔，合併結果就要幫全部照片
            // 準備好旁檔（沒有旁檔的來源用相簿 JSON 的拍攝時間重新產生一份）；條目數跟著變多，
            // 上限改用跟單次匯出一樣的 BatchExporter.MAX_PHOTOS_IMMICH_GO。
            boolean anySidecars = false;
            for (Incoming inc : incomings) if (!inc.sidecars.isEmpty()) { anySidecars = true; break; }

            // 逐張對照 JSON 與實際檔案。
            ArrayList<Cand> cands = new ArrayList<>();
            for (int s = 0; s < incomings.size(); s++) collect(incomings.get(s), s, cands, warnings);
            if (cands.isEmpty()) throw new MergeException("這些相簿裡找不到任何可合併的照片。");

            // 排序（有時間的依牆上時間；沒時間的排最後）→ 去重（留第一張）。
            // 同一秒（或都沒時間）再依原檔名、再依 sha256：結果和選檔順序無關。src／idx 只在三者全同時（同一張）才用到。
            cands.sort(Comparator.<Cand, String>comparing(c -> c.timeLocal, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(c -> sortName(c))
                    .thenComparing(c -> c.sha)
                    .thenComparingInt(c -> c.src).thenComparingInt(c -> c.idx));
            ArrayList<Cand> kept = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            int duplicates = 0;
            for (Cand c : cands) {
                if (seen.add(c.sha)) kept.add(c);
                else duplicates++;
            }
            int maxPhotos = maxPhotosFor(anySidecars);
            if (kept.size() > maxPhotos) {
                throw new MergeException("照片共 " + kept.size() + " 張，超過這一版能合併的 " + maxPhotos + " 張"
                        + (anySidecars ? "（因為來源相簿有 Immich-Go 旁檔，每張都會多一個資訊檔，上限比較低）" : "") + "。請分兩次合併。");
            }
            long totalBytes = 0;
            for (Cand c : kept) totalBytes += c.file.length();
            if (totalBytes > MAX_RESULT_BYTES) {
                throw new MergeException("合併後約 " + mb(totalBytes) + "，超過這一版能做的上限（約 4 GB）。請分兩次合併。");
            }

            // 相簿名稱、重新命名（搬檔，不複製）。
            final boolean nameIsDefault = AlbumName.sanitize(batchNameRaw).isEmpty();
            final String albumName = AlbumName.resolve(batchNameRaw);
            final String photoName = names.sameName ? albumName : AlbumName.resolve(names.photoName);
            // 這次勾了「＋年月」，或任何一個來源包本來就有年月：合併後全部照片都加。舊包沒這欄位＝沒有，不從檔名猜。
            boolean withMonth = names.withMonth;
            for (Incoming inc : incomings) withMonth |= inc.json.optBoolean("photo_name_with_month", false);
            int digits = AlbumName.digitsFor(kept.size());
            ArrayList<PhotoItem> pdfItems = new ArrayList<>();
            ArrayList<JSONObject> records = new ArrayList<>();
            int undated = 0;
            String firstCapture = null;
            String lastCapture = null;
            for (int i = 0; i < kept.size(); i++) {
                if (stop.isCancelled()) throw new CancelledException();
                Cand c = kept.get(i);
                int seq = i + 1;
                String ext = BatchExporter.fileExtension(str(c.rec, "file_name") != null ? str(c.rec, "file_name") : c.file.getName(), str(c.rec, "mime_type"));
                String sourceFileName = c.file.getName();
                String source = str(c.rec, "time_source") != null ? str(c.rec, "time_source") : str(c.rec, "capture_time_source");
                String month = withMonth ? AlbumName.monthOf(c.timeLocal, source) : null;
                c.rec.put("name_has_month", month != null);
                c.newName = AlbumName.photoFileName(photoName, month, seq, digits, ext);
                File moved = new File(originalsDir, c.newName);
                if (!c.file.renameTo(moved)) throw new IOException("無法整理暫存照片：" + c.newName);
                if (anySidecars) writeMergedSidecar(moved, c, incomings.get(c.src).sidecars.get(sourceFileName));
                JSONObject rec = c.rec;
                String oldName = str(rec, "file_name") != null ? str(rec, "file_name") : c.file.getName();
                Incoming in = incomings.get(c.src);
                if (str(rec, "origin_set_id") == null) rec.put("origin_set_id", in.setId == null ? JSONObject.NULL : in.setId);
                if (str(rec, "origin_file_name") == null) rec.put("origin_file_name", oldName);
                String imageId = String.format(Locale.US, "IMG-%04d", seq);
                rec.put("sequence", seq);
                rec.put("image_id", imageId);
                rec.put("generated_filename", c.newName);
                rec.put("file_name", c.newName);
                rec.put("relative_path", "originals/" + c.newName);
                rec.put("output_file", BatchExporter.pdfFileName(albumName));
                rec.put("page_number", seq);
                rec.put("batch_id", batchId);
                rec.put("sha256", c.sha);
                rec.put("size_bytes", new File(originalsDir, c.newName).length());
                JSONObject meta = rec.optJSONObject("metadata");
                JSONObject custom = meta == null ? null : meta.optJSONObject("custom_identifier");
                if (custom != null && "provided".equals(str(custom, "status"))) custom.put("value", imageId);
                records.add(rec);
                if (c.timeLocal == null) {
                    undated++;
                } else {
                    if (firstCapture == null) firstCapture = str(rec, "capture_time");
                    lastCapture = str(rec, "capture_time") != null ? str(rec, "capture_time") : lastCapture;
                }
                PhotoItem item = new PhotoItem(null, str(rec, "original_name") != null ? str(rec, "original_name") : oldName,
                        str(rec, "mime_type"), null, null, new File(originalsDir, c.newName).length(),
                        rec.optInt("width_px", 0), rec.optInt("height_px", 0), i);
                item.outputFilename = c.newName;
                pdfItems.add(item);
            }
            if (anySidecars) BatchExporter.writeImmichGoAlbumMetadata(new File(originalsDir, "metadata.json"), albumName);
            // 來源暫存（含被略過的重複照片）用完就先刪，降低空間尖峰。
            ExportCache.deleteTree(incomingDir);

            if (listener != null) listener.onProgress(0, kept.size(), MSG_PDF);
            File pdfFile = new File(workDir, BatchExporter.pdfFileName(albumName));
            try {
                BatchExporter.createPdf(pdfItems, originalsDir, pdfFile, (page, total) -> {
                    if (stop.isCancelled()) throw new CancelledRuntime();
                    if (listener != null) listener.onProgress(page, total, MSG_PDF + " " + page + "/" + total);
                });
            } catch (CancelledRuntime e) {
                throw new CancelledException();
            }
            if (stop.isCancelled()) throw new CancelledException();
            if (listener != null) listener.onProgress(kept.size(), kept.size(), MSG_WRITE);

            String setId = UUID.randomUUID().toString();
            writeJson(context, new File(workDir, BatchExporter.jsonFileName(albumName)), batchId, albumName, nameIsDefault,
                    batchNameRaw, setId, digits, packagedAtMillis, firstCapture, lastCapture, undated, duplicates,
                    incomings, records, pdfFile.length(), photoName, withMonth);
            String readme = BatchExporter.readmeText(albumName, photoName, withMonth, kept.size())
                    + "\n合併：這本相簿由 " + incomings.size() + " 個圖知相簿合併而成；已略過 " + duplicates + " 張完全相同的照片。\n";
            try (OutputStream out = new FileOutputStream(new File(workDir, "README.txt"))) {
                out.write(readme.getBytes(StandardCharsets.UTF_8));
            }
            File zipFile = new File(exportBatchDir, BatchExporter.zipFileName(albumName));
            BatchExporter.writeZip(workDir, zipFile, albumName);
            ExportCache.deleteTree(workDir);
            return new Result(batchId, albumName, zipFile, kept.size(), duplicates, undated, incomings.size(), warnings);
        } catch (Exception e) {
            ExportCache.deleteTree(workDir);
            ExportCache.deleteTree(exportBatchDir);
            throw translate(e);
        } finally {
            ExportCache.ACTIVE.decrementAndGet();
        }
    }

    /** 磁碟寫滿等 I/O 錯誤翻成使用者看得懂的話。 */
    private static Exception translate(Exception e) {
        if (e instanceof MergeException) return e;
        String message = String.valueOf(e.getMessage());
        if (e instanceof IOException && (message.contains("ENOSPC") || message.toLowerCase(Locale.ROOT).contains("no space"))) {
            return new MergeException("空間不足，合併中斷了。請先清出空間再試。");
        }
        return e;
    }

    private static String sortName(Cand c) {
        String n = str(c.rec, "original_name");
        if (n == null) n = str(c.rec, "file_name");
        return n == null ? c.file.getName() : n;
    }

    private static final class ZipEntryInfo {
        final String name;
        final String parent;
        ZipEntryInfo(String name, String parent) { this.name = name; this.parent = parent; }
    }

    /** ZIP 內路徑只取最後一段（防 Zip Slip）；回傳 null 表示這個條目不採用。 */
    private static ZipEntryInfo entryInfo(String raw) {
        if (raw == null) return null;
        String[] parts = raw.replace('\\', '/').split("/");
        ArrayList<String> segs = new ArrayList<>();
        for (String p : parts) if (!p.isEmpty()) segs.add(p);
        if (segs.isEmpty()) return null;
        for (String p : segs) if (p.equalsIgnoreCase("__MACOSX")) return null;
        String name = segs.get(segs.size() - 1);
        if (name.equals(".") || name.equals("..") || name.startsWith("._")) return null;
        for (int i = 0; i < name.length(); i++) if (name.charAt(i) < 0x20) return null;
        String parent = segs.size() >= 2 ? segs.get(segs.size() - 2) : "";
        return new ZipEntryInfo(name, parent);
    }

    private static Incoming readSource(Source source, File dir, CancelSignal stop) throws Exception {
        Incoming incoming = new Incoming();
        incoming.displayName = source.displayName();
        JsonScan scan = new JsonScan();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        try (ZipInputStream zin = new ZipInputStream(new BufferedInputStream(source.open(), 64 * 1024))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (stop.isCancelled()) throw new CancelledException();
                scan.sawAnyEntry = true;
                if (entry.isDirectory()) continue;
                ZipEntryInfo info = entryInfo(entry.getName());
                if (info == null) continue;
                boolean inOriginals = info.parent.equalsIgnoreCase("originals");
                if (!inOriginals && info.name.toLowerCase(Locale.ROOT).endsWith(".json")) {
                    scan.offer(readLimited(zin, buffer));
                } else if (inOriginals) {
                    // themetest12/13：originals/ 裡的 .json 不是照片。metadata.json 是來源相簿自己的
                    // Immich-Go 相簿標題，合併會重新產生一份，不需要讀它；「<照片檔名>.json」是那張
                    // 照片的 Immich-Go 旁檔，讀進來存著，合併時換個檔名繼續用（themetest13）。
                    if (info.name.toLowerCase(Locale.ROOT).endsWith(".json")) {
                        if (!info.name.equalsIgnoreCase("metadata.json")) {
                            byte[] bytes = readLimited(zin, buffer);
                            if (bytes != null) {
                                try {
                                    String photoName = info.name.substring(0, info.name.length() - 5);
                                    incoming.sidecars.put(photoName,
                                            new JSONObject(new String(bytes, StandardCharsets.UTF_8)));
                                } catch (Exception ignored) { } // 旁檔壞了就當沒有，不擋合併
                            }
                        }
                        continue;
                    }
                    File target = new File(dir, info.name);
                    if (target.exists()) continue; // 同名第二張：以第一張為準
                    digest.reset();
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target), 64 * 1024)) {
                        int n;
                        while ((n = zin.read(buffer)) >= 0) {
                            if (stop.isCancelled()) throw new CancelledException();
                            digest.update(buffer, 0, n);
                            out.write(buffer, 0, n);
                        }
                    }
                    incoming.files.put(info.name, target);
                    incoming.shas.put(info.name, hex(digest.digest()));
                }
            }
        } catch (ZipException e) {
            throw new MergeException("「" + source.displayName() + "」不是圖知相簿（不是有效的 ZIP 檔）。");
        }
        JSONObject accepted = scan.finish(source.displayName());
        incoming.json = accepted;
        incoming.setId = str(accepted, "set_id");
        return incoming;
    }

    /** 判斷一個 ZIP 是不是新格式圖知相簿：收集裡面的 JSON，最後給出結論或拒絕原因。 */
    private static final class JsonScan {
        JSONObject accepted;
        boolean sawOther;
        boolean sawBroken;
        boolean sawAnyEntry;

        void offer(byte[] bytes) {
            if (bytes == null) { sawBroken = true; return; }
            try {
                JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
                if ("tuzhi_album".equals(str(json, "package_type"))) {
                    if (accepted == null) {
                        if (json.optJSONArray("images") == null) sawBroken = true;
                        else accepted = json;
                    }
                } else sawOther = true;
            } catch (Exception e) {
                sawBroken = true;
            }
        }

        JSONObject finish(String displayName) throws MergeException {
            if (accepted != null) return accepted;
            if (sawBroken) throw new MergeException("「" + displayName + "」不是圖知相簿（裡面的 JSON 讀不出來）。");
            if (!sawAnyEntry) throw new MergeException("「" + displayName + "」不是圖知相簿（不是有效的 ZIP 檔，或是空的）。");
            throw new MergeException("「" + displayName + "」這個包不是新格式，這版先不合併。它可能是舊版圖知做的，或根本不是圖知的 ZIP，裡面沒有合併需要的拍攝時間與照片指紋。請用新版圖知重新整理這批照片，再來合併。");
        }
    }

    /**
     * 快速預檢（只有本機檔案才做）：用 ZIP 目錄直接找 JSON 檢查，不讀照片；壞包在動手前就擋下，
     * 不用等前面的相簿都解開才發現。串流來源（沒有 file()）跳過，改成邊讀邊檢查。
     */
    static void precheck(Source source) throws MergeException {
        File file = source.file();
        if (file == null) { precheckStream(source); return; }
        JsonScan scan = new JsonScan();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
            byte[] buffer = new byte[64 * 1024];
            for (java.util.Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                scan.sawAnyEntry = true;
                if (entry.isDirectory()) continue;
                ZipEntryInfo info = entryInfo(entry.getName());
                if (info == null || info.parent.equalsIgnoreCase("originals")) continue;
                if (!info.name.toLowerCase(Locale.ROOT).endsWith(".json")) continue;
                try (InputStream in = zip.getInputStream(entry)) { scan.offer(readLimited(in, buffer)); }
            }
        } catch (ZipException e) {
            throw new MergeException("「" + source.displayName() + "」不是圖知相簿（不是有效的 ZIP 檔）。");
        } catch (IOException e) {
            return; // 讀不了就交給正式讀取去判斷
        }
        scan.finish(source.displayName());
    }

    /**
     * 沒有本機檔案時（系統選檔器給的 Uri）：串流往下找 JSON，找到合格的就停，不讀後面的照片。
     * 圖知自己打的包 JSON 排在照片前面，所以通常只會讀到 PDF 就停。
     */
    private static void precheckStream(Source source) throws MergeException {
        JsonScan scan = new JsonScan();
        byte[] buffer = new byte[64 * 1024];
        try (ZipInputStream zin = new ZipInputStream(new BufferedInputStream(source.open(), 64 * 1024))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                scan.sawAnyEntry = true;
                if (entry.isDirectory()) continue;
                ZipEntryInfo info = entryInfo(entry.getName());
                if (info == null || info.parent.equalsIgnoreCase("originals")) continue;
                if (!info.name.toLowerCase(Locale.ROOT).endsWith(".json")) continue;
                scan.offer(readLimited(zin, buffer));
                if (scan.accepted != null) return;
            }
        } catch (ZipException e) {
            throw new MergeException("「" + source.displayName() + "」不是圖知相簿（不是有效的 ZIP 檔）。");
        } catch (IOException e) {
            return; // 讀不了就交給正式讀取去判斷
        }
        scan.finish(source.displayName());
    }

    private static byte[] readLimited(InputStream in, byte[] buffer) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        int n;
        while ((n = in.read(buffer)) >= 0) {
            if (bytes.size() + n > MAX_JSON_BYTES) return null;
            bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
    }

    private static void collect(Incoming in, int srcIndex, List<Cand> out, List<String> warnings) throws Exception {
        JSONArray images = in.json.getJSONArray("images");
        Set<String> used = new HashSet<>();
        for (int j = 0; j < images.length(); j++) {
            JSONObject raw = images.optJSONObject(j);
            if (raw == null) continue;
            String fileName = str(raw, "file_name") != null ? str(raw, "file_name") : str(raw, "generated_filename");
            if (fileName == null) {
                warnings.add("「" + in.displayName + "」第 " + (j + 1) + " 筆沒有檔名，已略過。");
                continue;
            }
            ZipEntryInfo safe = entryInfo(fileName);
            String key = safe == null ? null : safe.name;
            File file = key == null ? null : in.files.get(key);
            if (file == null) {
                warnings.add("「" + in.displayName + "」的清單列了 " + fileName + "，但包裡沒有這個檔案，已略過。");
                continue;
            }
            Cand c = new Cand();
            c.src = srcIndex;
            c.idx = j;
            c.file = file;
            c.sha = in.shas.get(key);
            c.rec = new JSONObject(raw.toString());
            String declared = str(raw, "sha256");
            if (declared != null && !declared.equalsIgnoreCase(c.sha)) {
                warnings.add("「" + in.displayName + "」的 " + fileName + " 與清單裡的 sha256 不符，已以實際檔案為準。");
            }
            applyTime(c, in, fileName, warnings);
            used.add(key);
            out.add(c);
        }
        int extra = 0;
        for (Map.Entry<String, File> e : in.files.entrySet()) {
            if (used.contains(e.getKey())) continue;
            Cand c = new Cand();
            c.src = srcIndex;
            c.idx = 1_000_000 + extra++;
            c.file = e.getValue();
            c.sha = in.shas.get(e.getKey());
            JSONObject rec = new JSONObject();
            rec.put("file_name", e.getKey());
            rec.put("original_name", e.getKey());
            rec.put("capture_time", JSONObject.NULL);
            rec.put("capture_time_local", JSONObject.NULL);
            rec.put("capture_time_source", "selection_order_fallback");
            rec.put("time_source", "selection_order_fallback");
            rec.put("time_source_layer", 0);
            rec.put("width_px", 0);
            rec.put("height_px", 0);
            c.rec = rec;
            warnings.add("「" + in.displayName + "」裡有清單沒列的照片 " + e.getKey() + "，已當成沒有拍攝時間加入。");
            out.add(c);
        }
    }

    /** 牆上時間：優先 capture_time_local；沒有就取 capture_time 的前 19 字（不換算時區）。格式不對當作沒有時間。 */
    private static void applyTime(Cand c, Incoming in, String fileName, List<String> warnings) throws Exception {
        String local = str(c.rec, "capture_time_local");
        if (local == null) {
            String iso = str(c.rec, "capture_time");
            if (iso != null && iso.length() >= 19) local = iso.substring(0, 19);
        }
        if (local != null && !LOCAL_TIME.matcher(local).matches()) {
            warnings.add("「" + in.displayName + "」的 " + fileName + " 拍攝時間格式不對，已當成沒有拍攝時間。");
            local = null;
        }
        c.timeLocal = local;
        if (local == null) {
            c.rec.put("capture_time", JSONObject.NULL);
            c.rec.put("capture_time_local", JSONObject.NULL);
            c.rec.put("time_source_layer", 0);
        } else {
            c.rec.put("capture_time_local", local);
        }
    }

    /**
     * themetest13：合併結果裡每張照片的 Immich-Go 旁檔。來源本來就有旁檔（existingSidecar
     * 不是 null）就沿用內容，只把 title 換成合併後的新檔名（geoData、x_tuzhi_* 等照舊，
     * 包括使用者原本故意跟 EXIF 不同的拍攝時間，合併不應該蓋掉這個意圖）。
     * 來源沒有旁檔，就用相簿 JSON 裡這張照片的 capture_time（帶時區偏移，不是 capture_time_local）
     * 重新產生一份最小的旁檔；沒有拍攝時間就用合併當下的時間當保底，不讓任何一張漏掉旁檔。
     */
    private static void writeMergedSidecar(File photoFile, Cand c, JSONObject existingSidecar) throws Exception {
        JSONObject sidecar;
        if (existingSidecar != null) {
            sidecar = existingSidecar;
            sidecar.put("title", c.newName);
        } else {
            sidecar = new JSONObject();
            sidecar.put("title", c.newName);
            sidecar.put("photoTakenTime", new JSONObject().put("timestamp", String.valueOf(sidecarEpochSeconds(c))));
            sidecar.put("x_tuzhi_sha256", c.sha);
            String timeSource = str(c.rec, "time_source");
            sidecar.put("x_tuzhi_time_source", timeSource == null ? JSONObject.NULL : timeSource);
        }
        // themetest14：旁檔沒有 geoData（重新產生的，或舊版圖知匯出時漏掉的），就從合併包裡這張照片檔本身補上，
        // 旁檔跟照片一定一致。來源旁檔本來就有 geoData 的照舊沿用，不覆蓋。
        if (!sidecar.has("geoData")) {
            BatchExporter.GpsInfo gps = BatchExporter.readGps(photoFile);
            if (gps != null) sidecar.put("geoData", BatchExporter.geoData(gps));
        }
        File sidecarFile = new File(photoFile.getParentFile(), photoFile.getName() + ".json");
        try (OutputStream out = new FileOutputStream(sidecarFile)) {
            out.write((sidecar.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** 照片沒寫時區的拍攝時間，一律當台北時間（圖知的使用者都在台灣）。 */
    static final ZoneId FALLBACK_ZONE = ZoneId.of("Asia/Taipei");

    /**
     * themetest14：重新產生旁檔的 photoTakenTime（Unix 秒）。
     * 1. capture_time 帶時區偏移 → 直接換算。
     * 2. 沒有偏移（或格式不對）→ 用 capture_time_local（牆上時間）當台北時間換算，不靜默改成「現在」。
     * 3. 完全沒有拍攝時間 → 才用合併當下的時間保底（x_tuzhi_time_source 會照實寫來源）。
     */
    private static long sidecarEpochSeconds(Cand c) {
        String captureTime = str(c.rec, "capture_time");
        if (captureTime != null) {
            try { return OffsetDateTime.parse(captureTime).toInstant().getEpochSecond(); } catch (Exception ignored) { }
        }
        String local = c.timeLocal != null ? c.timeLocal : str(c.rec, "capture_time_local");
        if (local != null) {
            try { return java.time.LocalDateTime.parse(local).atZone(FALLBACK_ZONE).toEpochSecond(); } catch (Exception ignored) { }
        }
        return System.currentTimeMillis() / 1000L;
    }

    private static void writeJson(Context context, File file, String batchId, String albumName, boolean nameIsDefault,
                                  String batchNameRaw, String setId, int digits, long packagedAtMillis,
                                  String firstCapture, String lastCapture, int undated, int duplicates,
                                  List<Incoming> incomings, List<JSONObject> records, long pdfBytes,
                                  String photoName, boolean withMonth) throws Exception {
        JSONObject root = new JSONObject();
        root.put("schema_version", "1.2.0");
        root.put("batch_id", batchId);
        if (batchNameRaw != null && !batchNameRaw.trim().isEmpty()) root.put("batch_name", batchNameRaw.trim());
        root.put("created_at", OffsetDateTime.ofInstant(Instant.ofEpochMilli(packagedAtMillis), ZoneId.systemDefault()).format(ISO_STAMP));
        root.put("image_count", records.size());
        root.put("ordering", new JSONObject().put("basis", "capture_time_local_from_source_json")
                .put("direction", "oldest_capture_first")
                .put("missing_time_policy", "unknown timestamps follow known timestamps; ties by original file name then sha256")
                .put("naming_policy", "generated_filename is <photo_name_prefix>[_yyyyMM]_<sequence>.<original extension> (yyyyMM only when name_has_month); sequence follows capture time order in this JSON index"));
        root.put("pdf", new JSONObject().put("file", BatchExporter.pdfFileName(albumName)).put("page_count", records.size()).put("size_bytes", pdfBytes));
        root.put("format_version", BatchExporter.FORMAT_VERSION);
        root.put("package_type", BatchExporter.PACKAGE_TYPE);
        root.put("album_name", albumName);
        root.put("album_name_is_default", nameIsDefault);
        root.put("album_folder", albumName);
        root.put("photo_name_prefix", photoName);
        root.put("photo_name_with_month", withMonth);
        root.put("photo_folder", "originals");
        root.put("photo_count", records.size());
        root.put("undated_count", undated);
        root.put("date_range", new JSONObject()
                .put("first", firstCapture == null ? JSONObject.NULL : firstCapture)
                .put("last", lastCapture == null ? JSONObject.NULL : lastCapture));
        root.put("set_id", setId);
        // 來源包資訊（只放 set_id、名稱、張數、日期範圍；不放檔案路徑）。同一個 set_id 只列一次。
        JSONArray from = new JSONArray();
        Set<String> listed = new HashSet<>();
        for (Incoming in : incomings) {
            if (in.setId != null && !listed.add(in.setId)) continue;
            JSONObject o = new JSONObject();
            o.put("set_id", in.setId == null ? JSONObject.NULL : in.setId);
            o.put("album_name", str(in.json, "album_name") == null ? JSONObject.NULL : str(in.json, "album_name"));
            o.put("photo_count", in.json.optInt("photo_count", in.json.optJSONArray("images").length()));
            if (in.json.optJSONObject("date_range") != null) o.put("date_range", new JSONObject(in.json.getJSONObject("date_range").toString()));
            if (str(in.json, "created_at") != null) o.put("created_at", str(in.json, "created_at"));
            from.put(o);
        }
        root.put("merged_from", from);
        root.put("merge_stats", new JSONObject().put("duplicates_skipped", duplicates).put("source_count", incomings.size()));
        root.put("photo_number_digits", digits);
        root.put("time_zone", ZoneId.systemDefault().getId());
        root.put("app_version", BatchExporter.appVersion(context));
        JSONArray images = new JSONArray();
        for (JSONObject record : records) images.put(record);
        root.put("images", images);
        try (OutputStream out = new FileOutputStream(file)) {
            out.write((root.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** 沒有這個欄位、是 JSON null、或不是字串都回傳 null（org.json 的 optString 會把 null 變成 "null"）。 */
    private static String str(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return null;
        Object v = o.opt(key);
        return v instanceof String ? (String) v : null;
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }
}
