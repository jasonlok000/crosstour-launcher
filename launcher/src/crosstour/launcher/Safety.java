package crosstour.launcher;
import android.content.Context;
import android.os.SystemClock;
import org.json.*;
import java.io.*;
/**
 * Remembers crashes. Three within a minute turn on the safe page, which stays until "Try again".
 *
 * Android 8.1 forgets the chosen home screen when a home app's crash is reported to it. So we save the details and end
 * the process ourselves; Android then simply starts the home screen again and the choice is kept. If even the safe page
 * crashes, the crash goes to Android as normal, so there is still a way out.
 */
final class Safety {
  private static final long WINDOW = 60_000;
  private Safety() { }
  static void install(Context c) {
    Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
      boolean wasSafe = true;
      try {
        wasSafe = isSafe(c);
        Store.delete(c, Store.FRONT);
        StringWriter w = new StringWriter(); e.printStackTrace(new PrintWriter(w));
        add(c, "Crash in " + thread.getName(), w.toString());
      } catch (Throwable ignored) { }
      if (wasSafe && system != null) system.uncaughtException(thread, e);
      android.os.Process.killProcess(android.os.Process.myPid()); System.exit(10);
    });
  }
  /** Called once per process start: a graphics driver can end us without any Java error, which only this notices. */
  static void checkSuddenEnd(Context c) {
    String s = Store.read(c, Store.FRONT);
    if (s.isEmpty()) return;
    Store.delete(c, Store.FRONT);
    try {
      String[] p = s.split("\\|");
      if (Long.parseLong(p[0]) == HomeLog.boot(c) && Long.parseLong(p[1]) <= SystemClock.elapsedRealtime() && updated(c) < Long.parseLong(p[2]))
        add(c, "Closed suddenly while in front", "No Java error was recorded. This also happens when the app is stopped by hand.");
    } catch (RuntimeException ignored) { }
  }
  /** An update also ends the app, and that is not a crash. */
  private static long updated(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime; } catch (android.content.pm.PackageManager.NameNotFoundException e) { return 0; } }
  static void front(Context c, boolean on) {
    if (on) Store.write(c, Store.FRONT, HomeLog.boot(c) + "|" + SystemClock.elapsedRealtime() + "|" + System.currentTimeMillis()); else Store.delete(c, Store.FRONT);
  }
  static boolean isSafe(Context c) { return Store.has(c, Store.SAFE); }
  private static JSONArray list(Context c) { try { return new JSONArray(Store.read(c, Store.CRASHES)); } catch (JSONException e) { return new JSONArray(); } }
  private static synchronized void add(Context c, String what, String trace) {
    try {
      JSONArray old = list(c), now = new JSONArray();
      long boot = HomeLog.boot(c), t = SystemClock.elapsedRealtime();
      for (int i = Math.max(0, old.length() - 5); i < old.length(); i++) now.put(old.get(i));
      now.put(new JSONObject().put("wall", System.currentTimeMillis()).put("boot", boot).put("t", t).put("counts", true).put("what", what)
          .put("trace", trace.length() > 5000 ? trace.substring(0, 5000) + "\n(shortened)" : trace));
      Store.write(c, Store.CRASHES, now.toString());
      int recent = 0;
      for (int i = 0; i < now.length(); i++) { JSONObject o = now.getJSONObject(i);
        if (o.optBoolean("counts") && o.optLong("boot") == boot && t - o.optLong("t") >= 0 && t - o.optLong("t") <= WINDOW) recent++; }
      if (recent >= 3) Store.write(c, Store.SAFE, "1");
    } catch (JSONException ignored) { }
  }
  /** Leaves the details for the report but starts counting from zero. */
  static synchronized void tryAgain(Context c) {
    JSONArray a = list(c);
    try { for (int i = 0; i < a.length(); i++) a.getJSONObject(i).put("counts", false); } catch (JSONException ignored) { }
    Store.write(c, Store.CRASHES, a.toString()); Store.delete(c, Store.SAFE);
  }
  /** One line about the newest crash, or empty. */
  static String latest(Context c) {
    JSONArray a = list(c); JSONObject o = a.optJSONObject(a.length() - 1);
    return o == null ? "" : HomeLog.when(o.optLong("wall")) + ": " + o.optString("what");
  }
  static String report(Context c) {
    JSONArray a = list(c); if (a.length() == 0) return "none";
    StringBuilder s = new StringBuilder(isSafe(c) ? "SAFE PAGE IS ON\n" : "");
    for (int i = a.length() - 1; i >= 0; i--) { JSONObject o = a.optJSONObject(i); if (o != null) s.append(HomeLog.when(o.optLong("wall"))).append(": ").append(o.optString("what")).append('\n').append(o.optString("trace")).append('\n'); }
    return s.toString();
  }
}
