package app.lockon.rustlab;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Private cache. A receiving app only gets a temporary read grant on the chosen PNG. */
public final class ExchangeProvider extends ContentProvider {
    static final String AUTHORITY = "app.lockon.rustlab.exchange";

    @Override public boolean onCreate() { return true; }

    private File file(Uri uri) {
        String name = uri.getLastPathSegment();
        if (!AUTHORITY.equals(uri.getAuthority()) || uri.getPathSegments().size() != 1
                || name == null || !name.matches("Lock-On-[0-9a-f-]{36}\\.png")) {
            throw new IllegalArgumentException("Invalid deck image");
        }
        return new File(getContext().getCacheDir(), name);
    }

    @Override public String getType(Uri uri) {
        file(uri);
        return "image/png";
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only image");
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                   String[] args, String order) {
        File image = file(uri);
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor result = new MatrixCursor(columns, 1);
        if (image.isFile()) {
            MatrixCursor.RowBuilder row = result.newRow();
            for (String key : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(key)) row.add(image.getName());
                else if (OpenableColumns.SIZE.equals(key)) row.add(image.length());
                else row.add(null);
            }
        }
        return result;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
