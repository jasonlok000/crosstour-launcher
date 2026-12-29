package crosstour.launcher;
import android.content.*;
import android.content.pm.*;
import android.os.SystemClock;
import android.provider.Settings;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;
/** Shows whether we stayed the home screen, and whether the unit slept or lost power. */
final class HomeLog {
  private static final int KEEP = 50;
  private static long slept;
  /** What the notes said when this process started, before we overwrite them. */
  private static String before = "";
  private HomeLog() { }

  static void init(Context c) { before = Store.read(c, Store.ALIVE); slept = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis(); Safety.checkSuddenEnd(c); beat(c); }

  /** Goes up by one at each real restart, so a restart can be told apart from our app starting again. */
  static long boot(Context c) { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0); }

  static synchronized void beat(Context c) {
    long on = SystemClock.elapsedRealtime(), s = on - SystemClock.uptimeMillis();
    if (s - slept > 30_000) add(c, "Unit woke from sleep. It slept about " + span(s - slept) + ".\n" + uptime());
    slept = s;
    Store.write(c, Store.ALIVE, System.currentTimeMillis() + "|" + on + "|" + boot(c));
  }

  static synchronized void started(Context c, String what) {
    String last = "Last known alive: not recorded yet";
    try {
      String[] p = before.split("\\|"); long wall = Long.parseLong(p[0]), ago = System.currentTimeMillis() - wall;
      boolean same = Long.parseLong(p[2]) == boot(c) && Long.parseLong(p[1]) <= SystemClock.elapsedRealtime();
      last = "Last known alive: " + when(wall) + (ago < 0 ? " (the clock has moved back since)" : ", " + span(ago) + " earlier") + (same ? ". The unit did not restart since." : ". The unit restarted since.");
    } catch (RuntimeException ignored) { }
    add(c, what + "\n" + uptime() + "\n" + last);
    beat(c); before = Store.read(c, Store.ALIVE);
  }

  static synchronized void add(Context c, String text) {
    JSONArray old = list(c), now = new JSONArray();
    now.put(when(System.currentTimeMillis()) + "  " + text);
    for (int i = 0; i < old.length() && i < KEEP - 1; i++) now.put(old.optString(i));
    Store.write(c, Store.HOME_LOG, now.toString());
  }
  private static JSONArray list(Context c) { try { return new JSONArray(Store.read(c, Store.HOME_LOG)); } catch (JSONException e) { return new JSONArray(); } }
  static String text(Context c) {
    JSONArray a = list(c); StringBuilder s = new StringBuilder();
    for (int i = 0; i < a.length(); i++) s.append(a.optString(i)).append("\n\n");
    return s.length() == 0 ? "Nothing recorded yet." : s.toString().trim();
  }

  static String uptime() {
    long on = SystemClock.elapsedRealtime(), up = SystemClock.uptimeMillis();
    return "Unit on for " + span(on) + ", awake for " + span(up) + (on - up > 30_000 ? ". It has slept." : ". It has not slept.");
  }
  static String when(long t) { return new SimpleDateFormat("d MMM yyyy HH:mm:ss", Locale.US).format(new Date(t)); }
  static String span(long ms) {
    long s = Math.max(0, ms / 1000);
    return s < 120 ? s + " s" : s < 7200 ? s / 60 + " min" : s < 172800 ? s / 3600 + " h " + s % 3600 / 60 + " min" : s / 86400 + " days";
  }

  /** Package of the current home screen, or null when Android would ask. */
  static String homePackage(Context c) {
    ResolveInfo r = c.getPackageManager().resolveActivity(home(), PackageManager.MATCH_DEFAULT_ONLY);
    return r == null || r.activityInfo == null || "android".equals(r.activityInfo.packageName) ? null : r.activityInfo.packageName;
  }
  static boolean weAreHome(Context c) { return c.getPackageName().equals(homePackage(c)); }
  static String homeName(Context c) {
    String p = homePackage(c);
    return p == null ? "not chosen, Android will ask" : p.equals(c.getPackageName()) ? "this app" : Launch.name(c, p);
  }
  static Intent home() { return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }
}
