package tw.ai_lab.screenshotbatch;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.ExifInterface;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class BatchExporter {
    interface ProgressListener { void onProgress(int current, int total, String message); }

    static final class Result {
        final String batchId;
        final String albumName;
        final File zipFile;
        final int imageCount;
        /** themetest14：「照片帶位置」關掉時，有幾張照片的格式沒辦法只拿掉位置（例如 HEIC），位置仍留在照片裡。 */
        final int locationNotRemovedCount;
        Result(String batchId, String albumName, File zipFile, int imageCount) {
            this(batchId, albumName, zipFile, imageCount, 0);
        }
        Result(String batchId, String albumName, File zipFile, int imageCount, int locationNotRemovedCount) {
            this.batchId = batchId;
            this.albumName = albumName;
            this.zipFile = zipFile;
            this.imageCount = imageCount;
            this.locationNotRemovedCount = locationNotRemovedCount;
        }
    }

    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
            .withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter ISO_STAMP = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    private static final int PDF_LONG_EDGE = 792;
    /**
     * PDF 照片像素：頁面寬度方向最多 2160 px（手機 1080 px 寬看整頁、再放大兩倍＝2160 px，剛好 1:1）；
     * 最長邊最多 4320 px（超長圖不要無限大）。原圖比這小就不放大。
     */
    static final int PDF_PHOTO_WIDTH_PX = 2160;
    static final int PDF_PHOTO_LONG_EDGE_CAP_PX = 4320;
    /** JPEG 品質 90：照片細節與漸層看不出壓縮；再往上檔案變大很多、肉眼看不出差別。 */
    static final int PDF_JPEG_QUALITY = 90;
    /** 頁尾帶以 4 倍（每 pt 4 px）點陣化、無損壓縮：放大兩倍時字與章仍銳利。 */
    static final int PDF_BAND_SCALE = 4;

    /** 測試用：每寫完一頁回報一次（正式版為 null）。 */
    interface PdfPageListener { void onPage(int pageNumber, int total); }

    private BatchExporter() {}

    /** 內部批次編號（BATCH_002）的數字部分。只用於暫存資料夾與下次編號，不會出現在對外檔名。 */
    static String batchNumberToken(String batchId) {
        if (batchId == null || !batchId.startsWith("BATCH_") || batchId.length() <= 6) {
            throw new IllegalArgumentException("批次編號格式應為 BATCH_000：" + batchId);
        }
        return batchId.substring(6);
    }

    /** 對外檔名只用相簿名稱：日本之旅.pdf／日本之旅.json／日本之旅.zip，不加日期或序號。 */
    static String pdfFileName(String albumName) { return albumName + ".pdf"; }
    static String jsonFileName(String albumName) { return albumName + ".json"; }
    static String zipFileName(String albumName) { return albumName + ".zip"; }

    /** 合併 ZIP 時辨識「圖知相簿」用的固定標記。 */
    static final String PACKAGE_TYPE = "tuzhi_album";
    static final int FORMAT_VERSION = 2;

    /**
     * themetest12：勾選「支援 Immich-Go」時，每張照片會多一個 .json 旁檔，條目數變兩倍，
     * 另外還有一個 originals/metadata.json；Android 的 ZipOutputStream 不支援 Zip64（條目上限 65535）。
     * 30000 張：30000×2（照片＋旁檔）＋metadata.json＋PDF／JSON／README，留足安全餘裕。
     */
    static final int MAX_PHOTOS_IMMICH_GO = 30000;

    /** 匯出順序（001、002…）：依拍攝時間，沒時間的排最後，同時間依選取順序。 */
    static ArrayList<PhotoItem> exportOrder(List<PhotoItem> input) {
        ArrayList<PhotoItem> photos = new ArrayList<>(input);
        photos.sort((a, b) -> {
            if (a.captureTimeMillis == null && b.captureTimeMillis != null) return 1;
            if (a.captureTimeMillis != null && b.captureTimeMillis == null) return -1;
            if (a.captureTimeMillis != null) {
                int byTime = Long.compare(a.captureTimeMillis, b.captureTimeMillis);
                if (byTime != 0) return byTime;
            }
            return Integer.compare(a.selectionOrder, b.selectionOrder);
        });
        return photos;
    }

    /** 這張照片檔名要加的年月；沒有真正拍攝時間回傳 null。 */
    static String monthOf(PhotoItem item) {
        if (item.captureTimeMillis == null) return null;
        return AlbumName.monthOf(captureTimeLocal(item.captureTimeMillis), item.captureTimeSource);
    }

    static Result create(Context context, List<PhotoItem> input, int startingBatchNumber,
                         MetadataOptions options, ProgressListener listener) throws Exception {
        if (input == null || input.isEmpty()) throw new IllegalArgumentException("請先選取照片。");
        if (options == null) options = new MetadataOptions();
        final MetadataOptions batchOptions = options;
        if (batchOptions.immichGoEnabled && input.size() > MAX_PHOTOS_IMMICH_GO) {
            throw new IllegalArgumentException("勾選「支援 Immich-Go」時，一次最多能處理 " + MAX_PHOTOS_IMMICH_GO
                    + " 張照片（因為每張照片都會多一個資訊檔，ZIP 檔案數量上限比較早到）。請分批匯出，或取消勾選再試一次。");
        }
        ArrayList<PhotoItem> photos = exportOrder(input);

        // 相簿名稱：使用者取的名字；沒取就是「圖知」。照片名稱：勾「相同名稱」跟著相簿，否則另外取。
        Long firstCapture = null;
        Long lastCapture = null;
        for (PhotoItem item : photos) {
            if (item.captureTimeMillis == null) continue;
            if (firstCapture == null || item.captureTimeMillis < firstCapture) firstCapture = item.captureTimeMillis;
            if (lastCapture == null || item.captureTimeMillis > lastCapture) lastCapture = item.captureTimeMillis;
        }
        final long packagedAtMillis = System.currentTimeMillis();
        final boolean nameIsDefault = AlbumName.sanitize(options.batchName).isEmpty();
        final String albumName = AlbumName.resolve(options.batchName);
        final String photoName = options.sameName ? albumName : AlbumName.resolve(options.photoName);
        final int digits = AlbumName.digitsFor(photos.size());
        final String setId = UUID.randomUUID().toString();

        // 開始新的一包前先清快取：舊批次超過 24 小時才刪、最近一包永遠保留（見 ExportCache）。
        ExportCache.clean(context.getCacheDir(), packagedAtMillis);
        File exportDir = new File(context.getCacheDir(), "exports");
        if (!exportDir.exists() && !exportDir.mkdirs()) throw new IllegalStateException("無法建立暫存輸出資料夾。");
        int number = Math.max(1, startingBatchNumber);
        String batchId;
        File workDir;
        File exportBatchDir;
        File zipFile;
        // 每次打包各用一個內部編號資料夾放 ZIP（exports/BATCH_002/日本之旅.zip）：
        // ZIP 檔名維持乾淨的相簿名稱，同名時舊檔也絕不會被蓋掉。
        do {
            batchId = String.format(Locale.US, "BATCH_%03d", number);
            workDir = new File(context.getCacheDir(), "work/" + batchId);
            exportBatchDir = new File(exportDir, batchId);
            zipFile = new File(exportBatchDir, zipFileName(albumName));
            number++;
        } while (workDir.exists() || exportBatchDir.exists());
        File originalsDir = new File(workDir, "originals");
        if (!originalsDir.mkdirs()) throw new IllegalStateException("無法建立原始照片輸出資料夾。");
        if (!exportBatchDir.mkdirs()) throw new IllegalStateException("無法建立 ZIP 輸出資料夾。");

        ArrayList<JSONObject> imageRecords = new ArrayList<>();
        int locationNotRemoved = 0;
        ExportCache.ACTIVE.incrementAndGet();
        try {
            for (int i = 0; i < photos.size(); i++) {
                PhotoItem item = photos.get(i);
                int sequence = i + 1;
                item.sequence = sequence;
                JSONObject namingRecord = namingRecord(item, sequence, photoName, batchOptions.withMonth, digits);
                item.outputFilename = namingRecord.getString("generated_filename");
                File target = new File(originalsDir, item.outputFilename);
                String sha256 = copyAndHash(context, item.uri, target, batchOptions.includeLocation);
                if (!batchOptions.includeLocation && readGps(target) != null) {
                    // 只拿掉 EXIF 裡的 GPS 欄位，影像資料原封不動；檔案內容變了，sha256 要照新內容重算。
                    if (removeLocation(target)) sha256 = sha256Of(target);
                    else locationNotRemoved++;
                }
                item.outputFilename = target.getName();
                item.sizeBytes = target.length();
                item.sha256 = sha256;
                item.outputPath = namingRecord.getString("relative_path");
                // themetest14：GPS 一律從「已經放進 ZIP 的那張照片檔」讀，旁檔、相簿 JSON 跟照片本身一定一致。
                GpsInfo gps = batchOptions.includeLocation ? readGps(target) : null;
                imageRecords.add(imageRecord(context, item, batchId, albumName, setId, namingRecord, batchOptions, gps));
                if (batchOptions.immichGoEnabled) writeImmichGoSidecar(item, target, gps);
                if (listener != null) listener.onProgress(sequence, photos.size(), "正在保留原始照片 " + sequence + "/" + photos.size());
            }
            if (batchOptions.immichGoEnabled) {
                writeImmichGoAlbumMetadata(new File(originalsDir, "metadata.json"), albumName);
            }

            File pdfFile = new File(workDir, pdfFileName(albumName));
            createPdf(photos, originalsDir, pdfFile, null);
            if (listener != null) listener.onProgress(photos.size(), photos.size(), "正在建立 JSON、說明與 ZIP");
            AlbumInfo info = new AlbumInfo(albumName, photoName, batchOptions.withMonth, nameIsDefault, setId, digits, packagedAtMillis, firstCapture, lastCapture);
            writeJson(context, new File(workDir, jsonFileName(albumName)), batchId, info, imageRecords, pdfFile.length(), batchOptions);
            writeReadme(new File(workDir, "README.txt"), readmeText(albumName, photoName, batchOptions.withMonth, photos.size()));
            writeZip(workDir, zipFile, albumName);
            deleteTree(workDir);
            return new Result(batchId, albumName, zipFile, photos.size(), locationNotRemoved);
        } catch (Exception e) {
            deleteTree(workDir);
            // A partial ZIP is never offered for sharing.
            deleteTree(exportBatchDir);
            throw e;
        } finally {
            ExportCache.ACTIVE.decrementAndGet();
        }
    }

    private static JSONObject namingRecord(PhotoItem item, int sequence, String photoName, boolean withMonth, int digits) throws Exception {
        JSONObject record = new JSONObject();
        record.put("sequence", sequence);
        if (item.captureTimeMillis == null) record.put("capture_time", JSONObject.NULL);
        else record.put("capture_time", captureTimeString(item.captureTimeMillis));
        record.put("capture_time_source", item.captureTimeSource);
        String month = withMonth ? monthOf(item) : null;
        record.put("name_has_month", month != null);
        String filename = AlbumName.photoFileName(photoName, month, sequence, digits, fileExtension(item.originalFilename, item.mimeType));
        record.put("generated_filename", filename);
        record.put("relative_path", "originals/" + filename);
        return record;
    }

    /** capture_time 的字串格式（本地時間＋偏移，不轉時區）。date_range 沿用同一格式。 */
    static String captureTimeString(long millis) {
        return ISO_STAMP.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    /** 不含偏移的本地時間（秒），合併時可直接字串排序。 */
    static String captureTimeLocal(long millis) {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    /** 四層時間來源：1 EXIF、2 檔名、3 MediaStore 拍攝時間、4 最後修改時間、0 都沒有。 */
    static int timeSourceLayer(String source) {
        if (source == null) return 0;
        switch (source) {
            case "exif_datetime_original": return 1;
            case "filename_datetime": case "filename_epoch": return 2;
            case "media_store_date_taken": return 3;
            case "document_last_modified_fallback": return 4;
            default: return 0;
        }
    }

    /** 照片檔的副檔名：保留原檔的寫法（大小寫不動）；原檔沒有才用 MIME 推。 */
    static String fileExtension(String filename, String mime) {
        if (filename != null) {
            int dot = filename.lastIndexOf('.');
            if (dot >= 0 && dot < filename.length() - 1) {
                String ext = filename.substring(dot + 1).replaceAll("[^A-Za-z0-9]", "");
                if (!ext.isEmpty() && ext.length() <= 8) return ext;
            }
        }
        return extensionFor(null, mime);
    }

    private static String extensionFor(String filename, String mime) {
        if (filename != null) {
            int dot = filename.lastIndexOf('.');
            if (dot >= 0 && dot < filename.length() - 1) {
                String ext = filename.substring(dot + 1).toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
                if (!ext.isEmpty() && ext.length() <= 8) return ext;
            }
        }
        if (mime != null && mime.equalsIgnoreCase("image/png")) return "png";
        if (mime != null && mime.equalsIgnoreCase("image/webp")) return "webp";
        return "jpg";
    }

    private static String copyAndHash(Context context, Uri uri, File destination, boolean includeLocation) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        ContentResolver resolver = context.getContentResolver();
        InputStream input;
        if (includeLocation) {
            Uri source = originalUri(context, uri);
            try {
                input = new BufferedInputStream(resolver.openInputStream(source));
            } catch (Exception e) {
                // themetest13：原始 uri 讀不到(例如權限只到一般讀取)就退回原本的 uri，不擋匯出。
                input = new BufferedInputStream(resolver.openInputStream(uri));
            }
        } else {
            // themetest14：不帶位置時不要求「未裁切原檔」；之後若照片裡還有 GPS，再由 removeLocation 拿掉。
            input = new BufferedInputStream(resolver.openInputStream(uri));
        }
        try (InputStream in = input;
             OutputStream output = new BufferedOutputStream(new FileOutputStream(destination))) {
            if (in == null) throw new IllegalStateException("無法讀取照片來源：" + uri);
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) >= 0) {
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
            }
        }
        return hex(digest.digest());
    }

    /**
     * themetest13：圖知用 ACTION_OPEN_DOCUMENT 選照片，拿到的通常是系統相片文件提供者
     * （com.android.providers.media.documents）的 document URI，不是官方文件建議搭配
     * ACCESS_MEDIA_LOCATION／setRequireOriginal 使用的那種 MediaStore URI（
     * content://media/external/images/media/<id>）。MediaStore.setRequireOriginal 本身
     * 只是在 URI 後面加一個查詢參數，不會丟例外，也不檢查來源──實際有沒有效要看接手的那個
     * ContentProvider 認不認這個參數，document URI 那條路徑不一定會認。穩妥的做法是先把
     * document URI 換成明確、官方文件認可的 MediaStore URI 再加參數，換不成功
     * （例如來源是雲端硬碟等其他文件提供者）就照原來的 uri 讀，不擋任何功能。
     */
    static Uri originalUri(Context context, Uri uri) {
        if (Build.VERSION.SDK_INT < 29) return uri;
        Uri target = uri;
        if ("com.android.providers.media.documents".equals(uri.getAuthority())) {
            try {
                String docId = DocumentsContract.getDocumentId(uri);
                String[] split = docId.split(":", 2);
                if (split.length == 2) {
                    long id = Long.parseLong(split[1]);
                    Uri base = "video".equals(split[0]) ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            : "image".equals(split[0]) ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI : null;
                    if (base != null) target = ContentUris.withAppendedId(base, id);
                }
            } catch (Exception ignored) { }
        }
        try {
            return MediaStore.setRequireOriginal(target);
        } catch (Exception ignored) {
            return uri;
        }
    }

    private static JSONObject imageRecord(Context context, PhotoItem item, String batchId, String albumName, String setId,
                                          JSONObject record, MetadataOptions options, GpsInfo gps) throws Exception {
        record.put("image_id", String.format(Locale.US, "IMG-%04d", item.sequence));
        record.put("generated_filename", item.outputFilename);
        record.put("relative_path", item.outputPath);
        record.put("sha256", item.sha256);
        record.put("output_file", pdfFileName(albumName));
        record.put("page_number", item.sequence);
        record.put("conversion_method", "Original image bytes copied unchanged; PDF page rendered from source image");
        record.put("batch_id", batchId);
        // 第 2 版新增（合併用）：每張照片的檔名、原檔名、大小、時間與來源。
        record.put("file_name", item.outputFilename);
        record.put("original_name", item.originalFilename == null ? JSONObject.NULL : item.originalFilename);
        record.put("size_bytes", item.sizeBytes);
        record.put("time_source", item.captureTimeSource == null ? JSONObject.NULL : item.captureTimeSource);
        record.put("time_source_layer", timeSourceLayer(item.captureTimeSource));
        record.put("capture_time_local", item.captureTimeMillis == null ? JSONObject.NULL : captureTimeLocal(item.captureTimeMillis));
        record.put("mime_type", item.mimeType == null ? JSONObject.NULL : item.mimeType);
        record.put("width_px", item.widthPx);
        record.put("height_px", item.heightPx);
        record.put("origin_set_id", setId);
        record.put("origin_file_name", item.outputFilename);
        record.put("metadata", selectedMetadata(context, item, options, gps));
        return record;
    }

    private static JSONObject selectedMetadata(Context context, PhotoItem item, MetadataOptions options, GpsInfo gps) throws Exception {
        JSONObject metadata = new JSONObject();
        // These baseline fields are always present, even when the user has not opened settings.
        metadata.put("custom_identifier", provided(String.format(Locale.US, "IMG-%04d", item.sequence)));
        metadata.put("file_size_bytes", provided(item.sizeBytes));
        if (item.captureTimeMillis == null) {
            metadata.put("capture_date", notProvided("照片未提供可確認的拍攝日期"));
            metadata.put("capture_time", notProvided("照片未提供可確認的拍攝時間"));
        } else {
            java.time.ZonedDateTime captured = Instant.ofEpochMilli(item.captureTimeMillis).atZone(ZoneId.systemDefault());
            metadata.put("capture_date", provided(captured.toLocalDate().toString()));
            metadata.put("capture_time", provided(captured.toLocalTime().withNano(0).toString()));
        }

        Set<String> selected = options.selectedFields;
        if (selected.contains("original_filename")) metadata.put("original_filename", provided(item.originalFilename));
        if (selected.contains("file_format")) metadata.put("file_format", provided(new JSONObject()
                .put("mime_type", item.mimeType).put("extension", extensionFor(item.originalFilename, item.mimeType))));
        if (selected.contains("image_dimensions")) metadata.put("image_dimensions", provided(new JSONObject()
                .put("width_px", item.widthPx).put("height_px", item.heightPx)));

        ExifInterface exif = null;
        try (InputStream input = context.getContentResolver().openInputStream(item.uri)) {
            if (input != null) exif = new ExifInterface(input);
        } catch (Exception ignored) { }
        if (selected.contains("device_brand")) metadata.put("device_brand", exifValue(exif, ExifInterface.TAG_MAKE));
        if (selected.contains("device_model")) metadata.put("device_model", exifValue(exif, ExifInterface.TAG_MODEL));
        if (selected.contains("camera_info")) {
            JSONObject camera = new JSONObject();
            putExisting(camera, "lens_make", attribute(exif, "LensMake"));
            putExisting(camera, "lens_model", attribute(exif, "LensModel"));
            putExisting(camera, "focal_length", attribute(exif, ExifInterface.TAG_FOCAL_LENGTH));
            metadata.put("camera_info", camera.length() == 0 ? notProvided("照片未提供相機資訊") : provided(camera));
        }
        if (selected.contains("other_exif")) metadata.put("other_exif", otherExif(exif));

        boolean hasGps = gps != null;
        if (selected.contains("gps_latitude")) metadata.put("gps_latitude", hasGps ? provided(gps.lat) : notProvided("照片未提供 GPS 緯度"));
        if (selected.contains("gps_longitude")) metadata.put("gps_longitude", hasGps ? provided(gps.lon) : notProvided("照片未提供 GPS 經度"));
        if (selected.contains("place_name")) metadata.put("place_name", notProvided("未執行地點名稱或地址分析"));
        if (selected.contains("geography")) {
            if (hasGps) {
                JSONObject geography = new JSONObject();
                geography.put("latitude", gps.lat);
                geography.put("longitude", gps.lon);
                if (gps.hasAltitude) geography.put("altitude", gps.altitude);
                metadata.put("geography", provided(geography));
            } else metadata.put("geography", notProvided("照片未提供地理位置 EXIF"));
        }

        ArrayList<String> labels = new ArrayList<>();
        addLabelIfSelected(labels, selected, "label_japan", "日本之旅");
        addLabelIfSelected(labels, selected, "label_hawaii", "夏威夷之旅");
        addLabelIfSelected(labels, selected, "label_korea", "韓國之旅");
        addLabelIfSelected(labels, selected, "label_work", "工作紀錄");
        if (selected.contains("label_custom")) labels.addAll(options.labels);
        if (!labels.isEmpty()) {
            JSONArray labelArray = new JSONArray();
            for (String label : labels) labelArray.put(label);
            metadata.put("custom_labels", provided(labelArray));
        }
        return metadata;
    }

    private static void addLabelIfSelected(List<String> labels, Set<String> selected, String key, String value) {
        if (selected.contains(key)) labels.add(value);
    }

    private static JSONObject provided(Object value) throws Exception {
        return new JSONObject().put("value", value == null ? JSONObject.NULL : value).put("status", "provided");
    }

    private static JSONObject notProvided(String reason) throws Exception {
        return new JSONObject().put("value", JSONObject.NULL).put("status", "not_provided").put("reason", reason);
    }

    private static JSONObject exifValue(ExifInterface exif, String tag) throws Exception {
        String value = attribute(exif, tag);
        return value == null ? notProvided("照片未提供此 EXIF 資料") : provided(value);
    }

    private static String attribute(ExifInterface exif, String tag) {
        if (exif == null) return null;
        String value = exif.getAttribute(tag);
        return value == null || value.trim().isEmpty() ? null : value;
    }

    private static JSONObject otherExif(ExifInterface exif) throws Exception {
        JSONObject values = new JSONObject();
        String[][] tags = {
                {"datetime", ExifInterface.TAG_DATETIME}, {"datetime_original", ExifInterface.TAG_DATETIME_ORIGINAL},
                {"datetime_digitized", ExifInterface.TAG_DATETIME_DIGITIZED}, {"exposure_time", ExifInterface.TAG_EXPOSURE_TIME},
                {"f_number", ExifInterface.TAG_F_NUMBER}, {"iso_speed", ExifInterface.TAG_ISO_SPEED_RATINGS},
                {"focal_length", ExifInterface.TAG_FOCAL_LENGTH}, {"flash", ExifInterface.TAG_FLASH},
                {"white_balance", ExifInterface.TAG_WHITE_BALANCE}, {"orientation", ExifInterface.TAG_ORIENTATION},
                {"software", ExifInterface.TAG_SOFTWARE}, {"image_description", ExifInterface.TAG_IMAGE_DESCRIPTION},
                {"copyright", ExifInterface.TAG_COPYRIGHT}, {"exposure_bias", ExifInterface.TAG_EXPOSURE_BIAS_VALUE},
                {"metering_mode", ExifInterface.TAG_METERING_MODE}
        };
        for (String[] pair : tags) putExisting(values, pair[0], attribute(exif, pair[1]));
        return values.length() == 0 ? notProvided("照片沒有可用的其他 EXIF 資料") : provided(values);
    }

    private static void putExisting(JSONObject object, String key, String value) throws Exception {
        if (value != null) object.put(key, value);
    }

    /** themetest12：GPS 讀出來的結果（沒有 GPS 就回傳 null，當作沒有，不擋任何功能）。 */
    static final class GpsInfo {
        final double lat, lon, altitude;
        final boolean hasAltitude;
        GpsInfo(double lat, double lon, boolean hasAltitude, double altitude) {
            this.lat = lat; this.lon = lon; this.hasAltitude = hasAltitude; this.altitude = altitude;
        }
    }

    /**
     * themetest14：直接讀「已經複製進 ZIP 暫存資料夾的那張照片檔」的 GPS，不再碰 uri。
     * 舊做法讀 uri 時，換成 MediaStore 位址後可能因為權限丟例外被吞掉，結果照片有 GPS、旁檔卻沒有；
     * 讀同一個檔案就不會有這種不一致。讀不到或沒有 GPS 都回傳 null，不丟錯誤。
     */
    static GpsInfo readGps(File photoFile) {
        try {
            ExifInterface exif = new ExifInterface(photoFile.getAbsolutePath());
            float[] latLong = new float[2];
            if (!exif.getLatLong(latLong)) return null;
            boolean hasAltitude = exif.hasAttribute(ExifInterface.TAG_GPS_ALTITUDE);
            return new GpsInfo(latLong[0], latLong[1], hasAltitude, exif.getAltitude(0.0));
        } catch (Exception ignored) {
            return null;
        }
    }

    /** EXIF 裡所有 GPS 開頭的欄位（緯度、經度、高度、時間、方向…）。 */
    static List<String> gpsTags() {
        ArrayList<String> tags = new ArrayList<>();
        for (java.lang.reflect.Field f : ExifInterface.class.getFields()) {
            if (!f.getName().startsWith("TAG_GPS_") || f.getType() != String.class) continue;
            try { tags.add((String) f.get(null)); } catch (Exception ignored) { }
        }
        return tags;
    }

    /**
     * themetest14：「照片帶位置」關掉時，把照片 EXIF 裡的 GPS 欄位全部拿掉。ExifInterface.saveAttributes
     * 只重寫 EXIF 區段，影像壓縮資料原封不動複製，不會重新壓縮，畫質跟原圖一樣（有單元測試比對像素）。
     * 這個格式不支援改寫（例如 HEIC）就回傳 false，照片保持原樣，由呼叫端告訴使用者。
     */
    static boolean removeLocation(File photoFile) {
        try {
            ExifInterface exif = new ExifInterface(photoFile.getAbsolutePath());
            boolean any = false;
            for (String tag : gpsTags()) {
                if (exif.getAttribute(tag) != null) { exif.setAttribute(tag, null); any = true; }
            }
            if (!any) return true;
            exif.saveAttributes();
            return readGps(photoFile) == null;
        } catch (Exception ignored) {
            return false;
        }
    }

    static String sha256Of(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) >= 0) digest.update(buffer, 0, count);
        }
        return hex(digest.digest());
    }

    /** geoData 欄位（Google Takeout／Immich-Go 格式）。 */
    static JSONObject geoData(GpsInfo gps) throws Exception {
        JSONObject geo = new JSONObject();
        geo.put("latitude", gps.lat);
        geo.put("longitude", gps.lon);
        geo.put("altitude", gps.hasAltitude ? gps.altitude : 0.0);
        return geo;
    }

    /**
     * themetest12：Google Takeout／Immich-Go 格式的照片旁檔，跟照片放在同一層 originals/ 裡，
     * 檔名是「照片完整檔名.json」。只寫不讀，不影響圖知自己的相簿 JSON。自訂欄位一律 x_tuzhi_ 開頭。
     */
    private static void writeImmichGoSidecar(PhotoItem item, File photoFile, GpsInfo gps) throws Exception {
        JSONObject sidecar = new JSONObject();
        sidecar.put("title", photoFile.getName());
        long timestampMillis = item.captureTimeMillis != null ? item.captureTimeMillis : System.currentTimeMillis();
        sidecar.put("photoTakenTime", new JSONObject().put("timestamp", String.valueOf(timestampMillis / 1000L)));
        if (gps != null) sidecar.put("geoData", geoData(gps));
        sidecar.put("x_tuzhi_sha256", item.sha256);
        sidecar.put("x_tuzhi_time_source", item.captureTimeSource == null ? JSONObject.NULL : item.captureTimeSource);
        File sidecarFile = new File(photoFile.getParentFile(), photoFile.getName() + ".json");
        try (OutputStream out = new FileOutputStream(sidecarFile)) {
            out.write((sidecar.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** themetest12：originals/metadata.json，Immich-Go 用來知道相簿標題；title＝相簿名稱。 */
    /** themetest13：合併(AlbumMerger)也要能寫這個檔案，放寬成套件內可見。 */
    static void writeImmichGoAlbumMetadata(File file, String albumName) throws Exception {
        JSONObject root = new JSONObject();
        root.put("title", albumName);
        try (OutputStream out = new FileOutputStream(file)) {
            out.write((root.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** 打包時決定的相簿資訊（JSON 根層用）。 */
    static final class AlbumInfo {
        final String albumName;
        final String photoName;
        final boolean withMonth;
        final boolean nameIsDefault;
        final String setId;
        final int digits;
        final long packagedAtMillis;
        final Long firstCaptureMillis;
        final Long lastCaptureMillis;
        AlbumInfo(String albumName, String photoName, boolean withMonth, boolean nameIsDefault, String setId, int digits, long packagedAtMillis,
                  Long firstCaptureMillis, Long lastCaptureMillis) {
            this.albumName = albumName;
            this.photoName = photoName;
            this.withMonth = withMonth;
            this.nameIsDefault = nameIsDefault;
            this.setId = setId;
            this.digits = digits;
            this.packagedAtMillis = packagedAtMillis;
            this.firstCaptureMillis = firstCaptureMillis;
            this.lastCaptureMillis = lastCaptureMillis;
        }
    }

    static JSONObject appVersion(Context context) throws Exception {
        String name = "";
        long code = 0;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            name = info.versionName == null ? "" : info.versionName;
            code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Exception ignored) { }
        return new JSONObject().put("version_name", name).put("version_code", code);
    }

    private static void writeJson(Context context, File file, String batchId, AlbumInfo album, List<JSONObject> records,
                                  long pdfBytes, MetadataOptions options) throws Exception {
        JSONObject root = new JSONObject();
        root.put("schema_version", "1.2.0");
        root.put("batch_id", batchId);
        if (options.batchName != null && !options.batchName.trim().isEmpty()) root.put("batch_name", options.batchName.trim());
        root.put("created_at", OffsetDateTime.ofInstant(Instant.ofEpochMilli(album.packagedAtMillis), ZoneId.systemDefault()).format(ISO_STAMP));
        root.put("image_count", records.size());
        root.put("ordering", new JSONObject().put("basis", "valid_exif_then_validated_filename_then_mediastore_then_document_modified_millis")
                .put("direction", "oldest_capture_first")
                .put("missing_time_policy", "unknown timestamps follow known timestamps in original selection order")
                .put("naming_policy", "generated_filename is <photo_name_prefix>[_yyyyMM]_<sequence>.<original extension> (yyyyMM only when name_has_month); sequence follows capture time order in this JSON index"));
        root.put("pdf", new JSONObject().put("file", pdfFileName(album.albumName)).put("page_count", records.size()).put("size_bytes", pdfBytes));
        // ── 第 2 版新增欄位（只新增，上面既有欄位不變）──
        root.put("format_version", FORMAT_VERSION);
        root.put("package_type", PACKAGE_TYPE);
        root.put("album_name", album.albumName);
        root.put("album_name_is_default", album.nameIsDefault);
        root.put("album_folder", album.albumName);
        root.put("photo_name_prefix", album.photoName);
        root.put("photo_name_with_month", album.withMonth);
        root.put("photo_folder", "originals");
        root.put("photo_count", records.size());
        int undated = 0;
        for (JSONObject record : records) if (record.isNull("capture_time")) undated++;
        root.put("undated_count", undated);
        root.put("date_range", new JSONObject()
                .put("first", album.firstCaptureMillis == null ? JSONObject.NULL : captureTimeString(album.firstCaptureMillis))
                .put("last", album.lastCaptureMillis == null ? JSONObject.NULL : captureTimeString(album.lastCaptureMillis)));
        root.put("set_id", album.setId);
        root.put("merged_from", new JSONArray());
        root.put("photo_number_digits", album.digits);
        root.put("time_zone", ZoneId.systemDefault().getId());
        root.put("app_version", appVersion(context));
        JSONArray images = new JSONArray();
        for (JSONObject record : records) images.put(record);
        root.put("images", images);
        try (OutputStream out = new FileOutputStream(file)) {
            out.write((root.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void writeReadme(File file, String text) throws Exception {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** 照片名稱跟相簿相同、沒選年月的 README。 */
    static String readmeText(String albumName, int count) {
        return readmeText(albumName, albumName, false, count);
    }

    /** README.txt 內文（第 1 行不變，第 2 行加品牌字）。單元測試直接檢查這段。 */
    static String readmeText(String albumName, String photoName, boolean withMonth, int count) {
        String example = photoName + (withMonth ? "_年月_001.jpg" : "_001.jpg");
        return String.format(Locale.US, """
                圖知 Android 照片整理 Beta
                整理：圖知

                相簿名稱：%s
                照片數量：%d

                ZIP 內容：
                - originals/：依拍攝時間排序的原始照片副本（%s…）；照片位元組不經重壓，ZIP 內也不再壓縮。
                - %s：每張照片各一頁，照片維持方向及長寬比例；每頁下方另有一條品牌頁尾。
                - %s：索引、來源檔名、拍攝時間來源、順序、SHA-256 與 PDF 頁碼。
                - README.txt：本說明。

                排序：有效 EXIF DateTimeOriginal 優先，其次是驗證過的檔名時間、MediaStore 拍攝時間及檔案修改時間（毫秒）；超出 2000–2100 或格式錯誤的時間會被忽略。仍無可信時間時 capture_time 為 null，並排在最後。
                命名：照片檔名是「照片名稱_序號.副檔名」，選了「＋年月」時是「照片名稱_年月_序號.副檔名」（沒有拍攝時間的照片不加年月），序號依拍攝時間排列（未知時間排在最後）；原始檔名另欄（original_name）保存以供追溯。
                原始照片：以位元組複製，不修改來源照片。
                PDF：一張照片對應一頁，頁數與 JSON 頁碼不變；照片依原方向與長寬比例完整放入，不裁切、不變形。每頁下方另加 %d 點高的頁尾（章、名稱、頁碼），所以頁面高度＝照片高度＋頁尾，頁面長寬比會與照片略有不同。
                """, albumName, count, example, pdfFileName(albumName), jsonFileName(albumName), SealSpec.PDF_BAND_HEIGHT);
    }

    /**
     * 自己寫 PDF（不用 PdfDocument）：一頁一頁串流寫檔，任何時刻記憶體裡只有「目前這一頁」。
     * 頁面大小、頁數、頁序、頁尾內容與舊版完全相同：長邊 792 pt、頁面高度＝照片高度＋36 pt 頁尾。
     * 照片：縮到 PDF_PHOTO_WIDTH_PX 以內（不放大）後存 JPEG；頁尾：用同一支 drawFooterBand 畫成 4 倍點陣、無損壓縮。
     */
    static void createPdf(List<PhotoItem> photos, File originalsDir, File pdfFile, PdfPageListener listener) throws Exception {
        try (AlbumPdfWriter pdf = new AlbumPdfWriter(pdfFile)) {
            for (int i = 0; i < photos.size(); i++) {
                PhotoItem item = photos.get(i);
                File imageFile = new File(originalsDir, item.outputFilename);
                PdfPhoto photo = renderPdfPhoto(imageFile, item.originalFilename);
                // 頁面尺寸用「原圖轉正後」的長寬計算，與舊版逐點相同。
                float scale = PDF_LONG_EDGE / (float) Math.max(photo.displayWidth, photo.displayHeight);
                int pageWidth = Math.max(1, Math.round(photo.displayWidth * scale));
                int photoHeight = Math.max(1, Math.round(photo.displayHeight * scale));
                AlbumPdfWriter.Image band = renderFooterBand(pageWidth, i + 1, photos.size());
                pdf.addPage(pageWidth, photoHeight, SealSpec.PDF_BAND_HEIGHT, photo.image, band);
                if (listener != null) listener.onPage(i + 1, photos.size());
            }
        }
    }

    static final class PdfPhoto {
        final int displayWidth;
        final int displayHeight;
        final AlbumPdfWriter.Image image;
        PdfPhoto(int displayWidth, int displayHeight, AlbumPdfWriter.Image image) {
            this.displayWidth = displayWidth;
            this.displayHeight = displayHeight;
            this.image = image;
        }
    }

    /** 轉正後的目標像素：寬最多 2160、長邊最多 4320、不放大。回傳 {寬, 高}。 */
    static int[] pdfPhotoTargetSize(int displayWidth, int displayHeight) {
        double s = Math.min(1.0, Math.min(PDF_PHOTO_WIDTH_PX / (double) displayWidth,
                PDF_PHOTO_LONG_EDGE_CAP_PX / (double) Math.max(displayWidth, displayHeight)));
        return new int[]{Math.max(1, (int) Math.round(displayWidth * s)), Math.max(1, (int) Math.round(displayHeight * s))};
    }

    /** 2 的次方取樣：在「解出來仍不小於目標」的前提下取最大值，所以解碼後最多只比目標大不到 2 倍。 */
    static int sampleSizeFor(int srcWidth, int srcHeight, int targetWidth, int targetHeight) {
        int sample = 1;
        while (srcWidth / (sample * 2) >= targetWidth && srcHeight / (sample * 2) >= targetHeight) sample *= 2;
        return sample;
    }

    static int exifOrientation(File file) {
        try (InputStream input = new FileInputStream(file)) {
            return new ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static boolean swapsAxes(int orientation) {
        return orientation == ExifInterface.ORIENTATION_TRANSPOSE || orientation == ExifInterface.ORIENTATION_ROTATE_90
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE || orientation == ExifInterface.ORIENTATION_ROTATE_270;
    }

    private static PdfPhoto renderPdfPhoto(File imageFile, String label) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(imageFile.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IllegalStateException("無法解碼照片：" + label);
        int orientation = exifOrientation(imageFile);
        boolean swap = swapsAxes(orientation);
        int displayW = swap ? bounds.outHeight : bounds.outWidth;
        int displayH = swap ? bounds.outWidth : bounds.outHeight;
        int[] target = pdfPhotoTargetSize(displayW, displayH);
        int srcTargetW = swap ? target[1] : target[0];
        int srcTargetH = swap ? target[0] : target[1];

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, srcTargetW, srcTargetH);
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded = BitmapFactory.decodeFile(imageFile.getAbsolutePath(), options);
        if (decoded == null) throw new IllegalStateException("無法解碼照片：" + label);
        Bitmap finalBitmap;
        try {
            // 縮放與轉正一次做完（只多一張目標大小的圖），用雙線性濾波；取樣後縮放比例一定在 1～2 倍之間，不會鋸齒。
            Matrix matrix = new Matrix();
            matrix.setScale(srcTargetW / (float) decoded.getWidth(), srcTargetH / (float) decoded.getHeight());
            switch (orientation) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f);
                case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f);
                case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f);
                case ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postScale(-1f, 1f); matrix.postRotate(270f); }
                case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f);
                case ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postScale(-1f, 1f); matrix.postRotate(90f); }
                case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f);
                default -> { }
            }
            boolean identity = matrix.isIdentity();
            finalBitmap = identity ? decoded : Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
            if (finalBitmap != decoded) decoded.recycle();
        } catch (RuntimeException | OutOfMemoryError e) {
            decoded.recycle();
            throw e;
        }
        try {
            if (finalBitmap.hasAlpha()) {
                // 透明 PNG：先鋪白底（JPEG 沒有透明度；舊版 PDF 頁面底色就是白）。
                Bitmap opaque = Bitmap.createBitmap(finalBitmap.getWidth(), finalBitmap.getHeight(), Bitmap.Config.ARGB_8888);
                opaque.eraseColor(0xFFFFFFFF);
                new Canvas(opaque).drawBitmap(finalBitmap, 0, 0, null);
                finalBitmap.recycle();
                finalBitmap = opaque;
            }
            ByteArrayOutputStream jpeg = new ByteArrayOutputStream(Math.max(64 * 1024, finalBitmap.getWidth() * finalBitmap.getHeight() / 2));
            if (!finalBitmap.compress(Bitmap.CompressFormat.JPEG, PDF_JPEG_QUALITY, jpeg)) {
                throw new IllegalStateException("無法壓縮照片：" + label);
            }
            return new PdfPhoto(displayW, displayH,
                    new AlbumPdfWriter.Image(finalBitmap.getWidth(), finalBitmap.getHeight(), "DCTDecode", jpeg.toByteArray()));
        } finally {
            finalBitmap.recycle();
        }
    }

    /** 頁尾帶：用原本的 drawFooterBand（同一份版面程式）畫在 4 倍大的點陣上，轉成 RGB 後無損壓縮。 */
    static AlbumPdfWriter.Image renderFooterBand(int pageWidth, int pageNumber, int total) throws Exception {
        int w = pageWidth * PDF_BAND_SCALE;
        int h = SealSpec.PDF_BAND_HEIGHT * PDF_BAND_SCALE;
        Bitmap band = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            band.eraseColor(0xFFFFFFFF);
            Canvas canvas = new Canvas(band);
            canvas.scale(PDF_BAND_SCALE, PDF_BAND_SCALE);
            drawFooterBand(canvas, pageWidth, 0, pageNumber, total);
            return new AlbumPdfWriter.Image(w, h, "FlateDecode", flateRgb(band));
        } finally {
            band.recycle();
        }
    }

    /** 逐列讀像素、轉 RGB、Flate 壓縮（一次只放一列在記憶體）。 */
    static byte[] flateRgb(Bitmap bitmap) throws Exception {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int[] row = new int[w];
        byte[] rgb = new byte[w * 3];
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try (DeflaterOutputStream out = new DeflaterOutputStream(bytes, deflater, 64 * 1024)) {
            for (int y = 0; y < h; y++) {
                bitmap.getPixels(row, 0, w, 0, y, w, 1);
                for (int x = 0, j = 0; x < w; x++) {
                    int c = row[x];
                    rgb[j++] = (byte) (c >> 16);
                    rgb[j++] = (byte) (c >> 8);
                    rgb[j++] = (byte) c;
                }
                out.write(rgb);
            }
        } finally {
            deflater.end();
        }
        return bytes.toByteArray();
    }

    /**
     * 頁尾帶（設計稿 09）：底 #F4F1EB、高 36；左 22 小章（極小版、預設藍）＋「圖知」，右「第 N 頁／共 M 頁」。
     * 頁面太窄放不下時依序省略：名稱 → 頁碼改「N/M」→ 只留章。
     */
    static void drawFooterBand(Canvas canvas, int pageWidth, int top, int pageNumber, int total) {
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(SealSpec.PDF_BAND_COLOR);
        canvas.drawRect(0, top, pageWidth, top + SealSpec.PDF_BAND_HEIGHT, fill);

        float pad = SealSpec.PDF_PADDING;
        float seal = SealSpec.PDF_SEAL_SIZE;
        float centerY = top + SealSpec.PDF_BAND_HEIGHT / 2f;
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(SealSpec.PDF_BAND_TEXT);
        label.setTextSize(SealSpec.PDF_LABEL_SIZE);
        label.setFakeBoldText(true);
        Paint pageText = new Paint(Paint.ANTI_ALIAS_FLAG);
        pageText.setColor(SealSpec.PDF_BAND_TEXT);
        pageText.setTextSize(SealSpec.PDF_PAGE_TEXT_SIZE);

        String pageString = SealSpec.pdfPageText(pageNumber, total);
        String compactString = SealSpec.pdfCompactPageText(pageNumber, total);
        SealSpec.FooterPlan plan = SealSpec.planFooter(pageWidth, label.measureText(SealSpec.PDF_LABEL),
                pageText.measureText(pageString), pageText.measureText(compactString));
        if (plan.compactPage) pageString = compactString;
        float pageW = pageText.measureText(pageString);
        boolean showSeal = plan.showSeal, showLabel = plan.showLabel, showPage = plan.showPage;

        if (showSeal) {
            SealDrawable.draw(canvas, new RectF(pad, centerY - seal / 2f, pad + seal, centerY + seal / 2f),
                    SealSpec.theme(SealSpec.DEFAULT_THEME), SealSpec.Variant.MICRO, true, new Paint(Paint.ANTI_ALIAS_FLAG));
        }
        if (showLabel) {
            Paint.FontMetrics fm = label.getFontMetrics();
            canvas.drawText(SealSpec.PDF_LABEL, pad + seal + SealSpec.PDF_GAP, centerY - (fm.ascent + fm.descent) / 2f, label);
        }
        if (showPage) {
            Paint.FontMetrics fm = pageText.getFontMetrics();
            canvas.drawText(pageString, pageWidth - pad - pageW, centerY - (fm.ascent + fm.descent) / 2f, pageText);
        }
    }

    /**
     * 把工作資料夾打成 ZIP。頂層資料夾、PDF、JSON 都用相簿名稱。
     * 原始照片用 STORED（不壓縮，串流計算 CRC，不整張讀進記憶體）；PDF／JSON／README 用 DEFLATED。單元測試會實際呼叫。
     */
    static void writeZip(File workDir, File zipFile, String albumName) throws Exception {
        String top = albumName + "/";
        if (zipFile.exists()) throw new IllegalStateException("ZIP 已存在，不覆蓋：" + zipFile.getName());
        // 先寫成 .part，完成後才改名：沒寫完的 ZIP 永遠不會被當成成品分享，也會被快取清理認出來。
        File partFile = new File(zipFile.getParentFile(), zipFile.getName() + ExportCache.PART_SUFFIX);
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(partFile)))) {
            addFile(zip, new File(workDir, pdfFileName(albumName)), top + pdfFileName(albumName));
            addFile(zip, new File(workDir, jsonFileName(albumName)), top + jsonFileName(albumName));
            addFile(zip, new File(workDir, "README.txt"), top + "README.txt");
            File originals = new File(workDir, "originals");
            File[] files = originals.listFiles();
            if (files == null) throw new IllegalStateException("原始照片目錄為空。");
            java.util.Arrays.sort(files, (x, y) -> x.getName().compareTo(y.getName()));
            for (File file : files) addStored(zip, file, top + "originals/" + file.getName());
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            partFile.delete();
            throw e;
        }
        if (!partFile.renameTo(zipFile)) {
            //noinspection ResultOfMethodCallIgnored
            partFile.delete();
            throw new IllegalStateException("無法完成 ZIP：" + zipFile.getName());
        }
    }

    private static void addFile(ZipOutputStream zip, File file, String entryName) throws Exception {
        zip.putNextEntry(new ZipEntry(entryName));
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) zip.write(buffer, 0, count);
        }
        zip.closeEntry();
    }

    /** STORED 條目必須先填好 size、compressedSize、CRC：先串流算一遍 CRC，再串流寫入。 */
    private static void addStored(ZipOutputStream zip, File file, String entryName) throws Exception {
        CRC32 crc = new CRC32();
        long total = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream input = new FileInputStream(file)) {
            int count;
            while ((count = input.read(buffer)) >= 0) {
                crc.update(buffer, 0, count);
                total += count;
            }
        }
        ZipEntry entry = new ZipEntry(entryName);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(total);
        entry.setCompressedSize(total);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        long written = 0;
        try (InputStream input = new FileInputStream(file)) {
            int count;
            while ((count = input.read(buffer)) >= 0) {
                zip.write(buffer, 0, count);
                written += count;
            }
        }
        if (written != total) throw new IllegalStateException("照片在打包途中被改動：" + file.getName());
        zip.closeEntry();
    }

    private static void deleteTree(File root) {
        if (root == null || !root.exists()) return;
        File[] children = root.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        root.delete();
    }

    private static String hex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) builder.append(String.format(Locale.US, "%02x", value & 0xff));
        return builder.toString();
    }
}
