package crosstour.launcher;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
/** Read-only access to the one checked update file, for Android's installer. */
public final class ApkProvider extends ContentProvider {
  static final Uri URI = Uri.parse("content://crosstour.launcher.apk/launcher.apk");
  static final String TYPE = "application/vnd.android.package-archive";
  static File file(Context c) { return new File(c.getFilesDir(), "launcher.apk"); }
  @Override public boolean onCreate() { return true; }
  @Override public String getType(Uri u) { return TYPE; }
  @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
    if (!URI.equals(u) || !"r".equals(mode)) throw new FileNotFoundException("Not available");
    return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
  }
  @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
    String[] cols = p != null ? p : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
    MatrixCursor m = new MatrixCursor(cols); Object[] row = new Object[cols.length];
    for (int i = 0; i < cols.length; i++) row[i] = OpenableColumns.DISPLAY_NAME.equals(cols[i]) ? "launcher.apk" : OpenableColumns.SIZE.equals(cols[i]) ? (Object) file(getContext()).length() : null;
    m.addRow(row); return m;
  }
  @Override public Uri insert(Uri u, ContentValues v) { return null; }
  @Override public int delete(Uri u, String s, String[] a) { return 0; }
  @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
