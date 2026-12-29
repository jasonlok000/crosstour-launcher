package crosstour.launcher;
import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import java.util.*;
/** Finding and opening other apps and Android's settings pages. Never changes them. */
final class Launch {
  static final String MAPS = "com.google.android.apps.maps", ZLINK = "com.zjinnova.zlink", STOCK = "com.wwc2.launcher", SETTINGS = "com.android.settings";
  private Launch() { }
  static String name(Context c, String pkg) {
    PackageManager m = c.getPackageManager();
    try { return m.getApplicationInfo(pkg, 0).loadLabel(m) + " (" + pkg + ")"; } catch (PackageManager.NameNotFoundException e) { return pkg; }
  }
  /** Tries each in turn. Returns null when one opened, otherwise why not. */
  static String open(Activity a, Intent... tries) {
    String why = "Android has no such page or app";
    for (Intent i : tries) if (i != null) try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return null; }
      catch (ActivityNotFoundException e) { why = "Android has no such page or app"; }
      catch (SecurityException e) { why = "Android doesn't let this app open it"; }
      catch (RuntimeException e) { why = e.getClass().getSimpleName(); }
    return why;
  }
  /** A home screen often has no normal app entry, so look for its home entry too. */
  static Intent app(Context c, String pkg) {
    Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
    if (i != null) return i;
    for (ResolveInfo r : c.getPackageManager().queryIntentActivities(HomeLog.home().setPackage(pkg), 0)) return home(r);
    return null;
  }
  static Intent home(ResolveInfo r) { return HomeLog.home().setComponent(new ComponentName(r.activityInfo.packageName, r.activityInfo.name)); }
  static List<ResolveInfo> otherHomes(Context c) {
    List<ResolveInfo> l = new ArrayList<>();
    for (ResolveInfo r : c.getPackageManager().queryIntentActivities(HomeLog.home(), 0))
      if (!r.activityInfo.packageName.equals(c.getPackageName()) && !r.activityInfo.packageName.equals(SETTINGS)) l.add(r);
    return l;
  }
  static Intent[] settings() { return new Intent[]{new Intent(Settings.ACTION_SETTINGS).setPackage(SETTINGS), new Intent(Intent.ACTION_MAIN).setClassName(SETTINGS, SETTINGS + ".Settings"), new Intent(Settings.ACTION_SETTINGS)}; }
  static Intent[] homeSetting() { return new Intent[]{new Intent(Settings.ACTION_HOME_SETTINGS), new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)}; }
  static Intent[] overlaySetting(Context c) { return new Intent[]{new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me(c)), new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)}; }
  static Intent[] writeSetting(Context c) { return new Intent[]{new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, me(c)), new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)}; }
  static Intent[] installSetting(Context c) { return new Intent[]{new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, me(c)), new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)}; }
  static Intent[] appInfo(Context c) { return new Intent[]{new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me(c))}; }
  static Intent[] locationSetting() { return new Intent[]{new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)}; }
  private static Uri me(Context c) { return Uri.parse("package:" + c.getPackageName()); }
}
