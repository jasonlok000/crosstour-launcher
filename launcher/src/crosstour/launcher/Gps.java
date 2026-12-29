package crosstour.launcher;
import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import java.util.*;
/** Satellites, accuracy, speed and update rate. Never reads the position itself. */
final class Gps {
  private final Context c; private final LocationManager m; private final Handler ui = new Handler(Looper.getMainLooper());
  private boolean on; private long since, firstFix, lastFix; private final ArrayDeque<Long> fixes = new ArrayDeque<>();
  private int inView, used, mostInView, mostUsed; private float accuracy = -1, best = -1, speed = -1, rate = -1; private String trouble = "";
  Gps(Context c) { this.c = c; m = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE); }
  boolean allowed() { return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED; }
  boolean present() { return m != null && m.getAllProviders().contains(LocationManager.GPS_PROVIDER); }
  boolean switchedOn() { try { return present() && m.isProviderEnabled(LocationManager.GPS_PROVIDER); } catch (RuntimeException e) { return false; } }
  // Android 8.1 calls every one of these methods and has no built-in empty versions, so all must be here.
  private final LocationListener fix = new LocationListener() {
    @Override public void onLocationChanged(Location l) {
      long t = SystemClock.elapsedRealtime(); lastFix = t; if (firstFix == 0) firstFix = t;
      accuracy = l.hasAccuracy() ? l.getAccuracy() : -1; if (accuracy >= 0 && (best < 0 || accuracy < best)) best = accuracy;
      speed = l.hasSpeed() ? l.getSpeed() * 3.6f : -1;
      fixes.add(t); while (fixes.size() > 1 && t - fixes.peek() > 10_000) fixes.poll();
      if (fixes.size() > 1 && t > fixes.peek()) rate = (fixes.size() - 1) * 1000f / (t - fixes.peek());
    }
    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }
  };
  private final GnssStatus.Callback sats = new GnssStatus.Callback() {
    @Override public void onSatelliteStatusChanged(GnssStatus s) {
      int u = 0; for (int i = 0; i < s.getSatelliteCount(); i++) if (s.usedInFix(i)) u++;
      inView = s.getSatelliteCount(); used = u; mostInView = Math.max(mostInView, inView); mostUsed = Math.max(mostUsed, u);
    }
  };
  void start() {
    if (on || !allowed() || !present()) return;
    trouble = "";
    try { m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0, fix, Looper.getMainLooper()); on = true; m.registerGnssStatusCallback(sats, ui); if (since == 0) since = SystemClock.elapsedRealtime(); }
    catch (RuntimeException e) { trouble = "Android refused to start it (" + e.getClass().getSimpleName() + ")"; }
  }
  void stop() { if (!on) return; on = false; try { m.removeUpdates(fix); m.unregisterGnssStatusCallback(sats); } catch (RuntimeException ignored) { } inView = used = 0; speed = -1; fixes.clear(); }
  void reset() { since = SystemClock.elapsedRealtime(); firstFix = lastFix = 0; fixes.clear(); inView = used = mostInView = mostUsed = 0; accuracy = best = speed = rate = -1; }
  boolean fresh() { return lastFix > 0 && SystemClock.elapsedRealtime() - lastFix < 5000; }
  /** km/h, or -1 when unknown. */
  float speed() { return on && fresh() ? speed : -1; }
  /** First line is a short summary for the home screen. */
  String text() {
    if (!allowed()) return "GPS: not allowed to use location yet";
    if (!present()) return "GPS: this unit has no GPS source";
    if (!switchedOn()) return "GPS: location is switched off in Android";
    if (!trouble.isEmpty()) return "GPS: " + trouble;
    long now = SystemClock.elapsedRealtime();
    return (firstFix == 0 ? "GPS: no position yet" : fresh() ? "GPS: working" : "GPS: position lost")
        + (firstFix != 0 && best >= 0 ? String.format(Locale.US, ", best accuracy %.0f m", best) : "")
        + "\n\nSatellites now: " + used + " used of " + inView + " seen\nMost so far: " + mostUsed + " used of " + mostInView + " seen"
        + "\nAccuracy now: " + (fresh() && accuracy >= 0 ? String.format(Locale.US, "%.0f m", accuracy) : "unknown")
        + "\nSpeed now: " + (speed() >= 0 ? String.format(Locale.US, "%.0f km/h", speed()) : "unknown")
        + "\nUpdates: " + (rate >= 0 ? String.format(Locale.US, "%.1f per second", rate) : "none measured yet")
        + "\nTime to first position: " + (firstFix == 0 ? "still waiting, " + HomeLog.span(now - since) + " so far" : HomeLog.span(firstFix - since));
  }
}
