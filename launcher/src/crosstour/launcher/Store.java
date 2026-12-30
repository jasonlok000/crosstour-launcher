package crosstour.launcher;
import android.content.Context;
import java.io.*;
/** Small text files in the app's private folder. A power cut leaves either the old or the new file, never half of one. */
final class Store {
  static final String ALIVE = "alive", HOME_LOG = "homelog", CRASHES = "crashes", SAFE = "safe", FRONT = "front",
      MAP = "map", BLUETOOTH = "bluetooth", GPS = "gps", PANEL = "panel", REPORT = "report", FLIP = "flip", FLIP_LOG = "fliplog", OBD = "obd", REMOTE = "remote", REMOTE_CODE = "remotecode", CAR = "cardata", CAR_TOKEN = "cartoken";
  /** The home page looks these up every second, so keep them in memory too. */
  private static final java.util.HashMap<String, String> kept = new java.util.HashMap<>();
  private Store() { }
  static synchronized String read(Context c, String name) { String t = kept.get(name); if (t == null) kept.put(name, t = load(c, name)); return t; }
  private static String load(Context c, String name) {
    File f = new File(c.getFilesDir(), name);
    if (!f.exists()) return "";
    try (FileInputStream in = new FileInputStream(f)) {
      ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] d = new byte[8192]; int n;
      while ((n = in.read(d)) > 0) b.write(d, 0, n);
      return b.toString("UTF-8");
    } catch (IOException e) { return ""; }
  }
  static synchronized boolean write(Context c, String name, String text) {
    File f = new File(c.getFilesDir(), name), t = new File(c.getFilesDir(), name + ".new");
    try (FileOutputStream o = new FileOutputStream(t)) { o.write(text.getBytes("UTF-8")); o.getFD().sync(); }
    catch (IOException e) { return false; }
    if (!t.renameTo(f)) return false;
    kept.put(name, text); return true;
  }
  static boolean has(Context c, String name) { return new File(c.getFilesDir(), name).exists(); }
  static synchronized void delete(Context c, String name) { kept.put(name, ""); new File(c.getFilesDir(), name).delete(); }
}
