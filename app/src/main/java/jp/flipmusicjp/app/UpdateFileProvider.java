package jp.flipmusicjp.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.provider.OpenableColumns;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * ダウンロードした更新APKをインストーラーへ渡すための最小ContentProvider。
 * AndroidX FileProvider の代わり（ライブラリ不使用のため自前実装）。
 * cache/updates 配下のファイルだけを開ける。
 */
public final class UpdateFileProvider extends ContentProvider {
    static final String AUTHORITY = "jp.flipmusicjp.app.fileprovider";

    static Uri uriFor(File f) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(f.getName())
                .build();
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        try {
            File dir = new File(getContext().getCacheDir(), "updates");
            String name = uri.getLastPathSegment();
            if (name == null || name.contains("/") || name.contains("..")) {
                throw new FileNotFoundException("invalid name");
            }
            File f = new File(dir, name);
            String canonDir = dir.getCanonicalPath();
            String canonFile = f.getCanonicalPath();
            if (!canonFile.startsWith(canonDir + File.separator)
                    || !f.isFile()) {
                throw new FileNotFoundException("not found");
            }
            return ParcelFileDescriptor.open(f,
                    ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException(String.valueOf(e.getMessage()));
        }
    }

    @Override public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override public Cursor query(Uri uri, String[] p, String s,
                                  String[] a, String o) {
        try {
            File dir = new File(getContext().getCacheDir(), "updates");
            String name = uri.getLastPathSegment();
            File f = new File(dir, name != null ? name : "");
            MatrixCursor cursor = new MatrixCursor(
                    new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            cursor.addRow(new Object[]{f.getName(), f.isFile() ? f.length() : 0L});
            return cursor;
        } catch (Exception e) {
            return null;
        }
    }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s,
                                String[] a) { return 0; }
}
