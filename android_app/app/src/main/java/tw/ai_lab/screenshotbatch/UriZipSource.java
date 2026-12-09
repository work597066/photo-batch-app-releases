package tw.ai_lab.screenshotbatch;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.IOException;
import java.io.InputStream;

/** 系統選檔器選到的 ZIP（content:// Uri）。只讀，不改原檔。 */
final class UriZipSource implements AlbumMerger.Source {
    final Uri uri;
    private final ContentResolver resolver;
    private final String name;
    private final long size;

    UriZipSource(ContentResolver resolver, Uri uri) {
        this.resolver = resolver;
        this.uri = uri;
        String n = null;
        long s = -1;
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0 && !c.isNull(ni)) n = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) s = c.getLong(si);
            }
        } catch (Exception ignored) { }
        if (n == null) n = uri.getLastPathSegment() == null ? "未命名.zip" : uri.getLastPathSegment();
        this.name = n;
        this.size = s;
    }

    @Override public String displayName() { return name; }
    @Override public long sizeBytes() { return size; }
    @Override public InputStream open() throws IOException {
        InputStream in = resolver.openInputStream(uri);
        if (in == null) throw new IOException("無法讀取：" + name);
        return in;
    }
}
