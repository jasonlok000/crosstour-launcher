package crosstour.launcher;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.Display;
import java.util.Locale;
/** Everything the test found, as text. No serials, addresses, network names or coordinates. */
final class Report {
  /** Small enough for Android's share sheet. */
  private static final int MAX = 100_000;
  private Report() { }
  static String build(Context c) {
    StringBuilder s = new StringBuilder("CROSSTOUR TEST REPORT\n");
    s.append("Made: ").append(HomeLog.when(System.currentTimeMillis())).append("\nApp version: ").append(Net.version(c));
    s.append("\nAndroid: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append("), model ").append(Build.MODEL);
    try {
      Display d = ((DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY); DisplayMetrics k = new DisplayMetrics(); d.getRealMetrics(k);
      s.append(String.format(Locale.US, "\nScreen: %dx%d, %d dpi, %.1f Hz", k.widthPixels, k.heightPixels, k.densityDpi, d.getRefreshRate()));
    } catch (RuntimeException e) { s.append("\nScreen: could not be read"); }
    s.append("\n").append(HomeLog.uptime());
    part(s, "HOME SCREEN", "Now: " + HomeLog.homeName(c) + "\n\n" + HomeLog.text(c));
    part(s, "MAP TEST", or(Store.read(c, Store.MAP)));
    part(s, "PANEL ON TOP", "Permission: " + (PanelService.allowed(c) ? "yes" : "no") + "\nLast use: " + or(Store.read(c, Store.PANEL)));
    part(s, "FLIP SCREEN", Flip.text(c));
    part(s, "BLUETOOTH", or(Store.read(c, Store.BLUETOOTH)));
    part(s, "OBD", or(Store.read(c, Store.OBD)));
    part(s, "CAR DATA", CarData.brief(c));
    part(s, "GPS", or(Store.read(c, Store.GPS)));
    part(s, "CRASHES", Safety.report(c));
    return s.length() > MAX ? s.substring(0, MAX) + "\n(shortened)" : s.toString();
  }
  private static String or(String t) { return t.isEmpty() ? "not run yet" : t; }
  private static void part(StringBuilder s, String title, String text) { s.append("\n\n== ").append(title).append(" ==\n").append(text); }
}
