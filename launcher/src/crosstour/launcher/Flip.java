package crosstour.launcher;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.provider.Settings;
import android.view.Display;
/**
 * Turns the picture upside down, for a unit that is mounted upside down. Every flip starts as a try that goes back by
 * itself, because on an unknown unit the touch layer may not turn with the picture. Only keep() makes it stay.
 */
final class Flip {
  /** SYSTEM: Android's own rotation setting. OVER: a tiny window on top that asks for the direction. OWN: our screen only. */
  static final int SYSTEM = 1, OVER = 2, OWN = 3; static final long TRY_MS = 20_000;
  private static final String AUTO = Settings.System.ACCELEROMETER_ROTATION, USER = Settings.System.USER_ROTATION;
  private static final Handler ui = new Handler(Looper.getMainLooper());
  private static Runnable timeUp;
  private Flip() { }

  // Saved as: try or kept | mode | normal rotation | auto-rotate before | rotation setting before
  private static String[] state(Context c) { String[] p = Store.read(c, Store.FLIP).split("\\|"); return p.length == 5 ? p : null; }
  private static int num(String[] p, int i) { try { return Integer.parseInt(p[i]); } catch (NumberFormatException e) { return 0; } }
  static int mode(Context c) { String[] p = state(c); return p == null ? 0 : num(p, 1); }
  static int rotation(Context c) { return ((DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY).getRotation(); }
  static boolean turned(Context c) { String[] p = state(c); return p != null && rotation(c) == (num(p, 2) + 2) % 4; }
  static String name(int mode) { return mode == SYSTEM ? "everything" : mode == OVER ? "everything, backup way" : "only this app"; }
  /** The direction to ask Android for: the opposite of how this unit normally shows its picture. */
  static int direction(Context c) { String[] p = state(c); return p != null && num(p, 2) >= 2 ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE; }

  /** Call when nothing is flipped. Returns null, or why it could not be asked. */
  static synchronized String start(Context c, int mode, Runnable wentBack) {
    ContentResolver r = c.getContentResolver();
    if (!Store.write(c, Store.FLIP, "try|" + mode + "|" + rotation(c) + "|" + Settings.System.getInt(r, AUTO, 0) + "|" + Settings.System.getInt(r, USER, 0))) return "the storage is full";
    String why = apply(c);
    if (why != null) { log(c, name(mode) + ": refused, " + why); undo(c); return why; }
    timeUp = () -> { log(c, name(mode) + ": went back by itself, nobody tapped Keep it"); undo(c); wentBack.run(); };
    ui.postDelayed(timeUp, TRY_MS); return null;
  }
  static synchronized void keep(Context c) {
    stopTimer(); String s = Store.read(c, Store.FLIP); if (!s.startsWith("try|")) return;
    Store.write(c, Store.FLIP, "kept" + s.substring(3)); log(c, name(mode(c)) + ": kept");
  }
  static synchronized void undo(Context c) {
    stopTimer(); String[] p = state(c); Store.delete(c, Store.FLIP); FlipService.stop(); Home.turn();
    if (p == null || num(p, 1) != SYSTEM) return;
    // Auto-rotate alone can leave the picture as it is, so turn it back first and give auto-rotate back afterwards.
    ContentResolver r = c.getContentResolver(); int normal = num(p, 2), auto = num(p, 3), user = num(p, 4);
    try { Settings.System.putInt(r, USER, normal); Settings.System.putInt(r, AUTO, 0); } catch (RuntimeException e) { log(c, "could not set it back, " + e.getClass().getSimpleName()); return; }
    ui.postDelayed(() -> { if (mode(c) != SYSTEM) try { Settings.System.putInt(r, USER, user); Settings.System.putInt(r, AUTO, auto); } catch (RuntimeException ignored) { } }, 1500);
  }
  /** At the start of our process: a try that was cut short goes back, a kept flip is set again. */
  static void begin(Context c) { if (Store.read(c, Store.FLIP).startsWith("try|")) { log(c, "a try was cut short, set back"); undo(c); } else hold(c); }
  /** Android or the maker's software may reset it, for example at a restart. */
  static synchronized void hold(Context c) { if (Store.read(c, Store.FLIP).startsWith("kept|")) apply(c); }

  private static String apply(Context c) {
    String[] p = state(c); if (p == null) return "nothing to do";
    try {
      if (num(p, 1) == SYSTEM) {
        ContentResolver r = c.getContentResolver(); int want = (num(p, 2) + 2) % 4;
        if (Settings.System.getInt(r, USER, -1) != want) Settings.System.putInt(r, USER, want);
        if (Settings.System.getInt(r, AUTO, -1) != 0) Settings.System.putInt(r, AUTO, 0);
      } else if (num(p, 1) == OVER) FlipService.start(c);
      else Home.turn();
      return null;
    } catch (RuntimeException e) { return e.getClass().getSimpleName(); }
  }
  private static void stopTimer() { if (timeUp != null) ui.removeCallbacks(timeUp); timeUp = null; }

  static synchronized void log(Context c, String s) { String t = HomeLog.when(System.currentTimeMillis()) + "  " + s + "\n" + Store.read(c, Store.FLIP_LOG); Store.write(c, Store.FLIP_LOG, t.length() > 3000 ? t.substring(0, 3000) : t); }
  static String text(Context c) {
    ContentResolver r = c.getContentResolver(); String s = Store.read(c, Store.FLIP), l = Store.read(c, Store.FLIP_LOG);
    return "Now: " + (s.isEmpty() ? "normal" : s) + ", rotation " + rotation(c) + ", auto-rotate " + Settings.System.getInt(r, AUTO, -1) + ", setting " + Settings.System.getInt(r, USER, -1)
        + "\nMay change system settings: " + (Settings.System.canWrite(c) ? "yes" : "no") + "\n" + (l.isEmpty() ? "not tried yet" : l.trim());
  }
}
