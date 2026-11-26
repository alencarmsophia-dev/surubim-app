package app.surubim.player;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import java.util.Locale;

/**
 * Entrega os vídeos baixados (Movies/Surubim) e o APK de atualização (cache/updates)
 * somente leitura e com permissão temporária concedida pelo próprio app.
 */
public class DlProvider extends ContentProvider {
    static final String AUTH = "app.surubim.player.dl";

    @Override public boolean onCreate() { return true; }

    private File fileFor(Uri uri) {
        try {
            if (getContext() == null) return null;
            List<String> segs = uri.getPathSegments();
            if (segs == null || segs.isEmpty()) return null;

            File dir;
            String name;
            if (segs.size() >= 2 && "upd".equals(segs.get(0))) {
                dir = new File(getContext().getCacheDir(), "updates");
                name = new File(segs.get(segs.size() - 1)).getName();
            } else {
                File base = getContext().getExternalFilesDir(Environment.DIRECTORY_MOVIES);
                if (base == null) return null;
                dir = new File(base, "Surubim");
                name = new File(segs.get(segs.size() - 1)).getName();
            }
            if (name.isEmpty()) return null;
            File f = new File(dir, name);
            if (!f.isFile()) return null;
            if (!f.getCanonicalPath().startsWith(dir.getCanonicalPath() + File.separator)) return null;
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode == null || !mode.startsWith("r")) throw new SecurityException("somente leitura");
        File f = fileFor(uri);
        if (f == null) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = fileFor(uri);
        if (f == null) return null;
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        MatrixCursor c = new MatrixCursor(cols, 1);
        c.addRow(row);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        String n = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment().toLowerCase(Locale.ROOT);
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".mkv")) return "video/x-matroska";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".ts")) return "video/mp2t";
        if (n.endsWith(".avi")) return "video/x-msvideo";
        if (n.endsWith(".mov")) return "video/quicktime";
        return "video/mp4";
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
