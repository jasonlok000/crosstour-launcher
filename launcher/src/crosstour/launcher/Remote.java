package crosstour.launcher;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.os.*;
import android.util.Base64;
import android.view.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
/**
 * What remote testing can do. Every command is listed here; there is no way to send code. Taps and pictures reach only this
 * app's own screen. What can go to Bluetooth and to the car is decided in Bt, also for these commands.
 */
final class Remote {
  private static final String HELP = "status | report | screen [percent] | tap X Y | back | home | page home/tests/car/flip/apps | apps | open PACKAGE | settings android.settings.NAME | info PACKAGE"
      + "\ncheck | gps | maptest | result map/obd/bluetooth/gps/panel/flip | obd | car | car on/off | update | wait SECONDS | flip system/over/own/keep/normal"
      + "\nbt list | bt open | bt close | bt devices | bt others | bt call NAME ARGS | scan SECONDS | find SECONDS | connect #N or ADDRESS | hello | send WORD [SECONDS] | live 01XX TIMES | stop";
  private final Context c; private final Handler ui = new Handler(Looper.getMainLooper()); private final StringBuffer log = new StringBuffer(); private Bt bt;
  Remote(Context c) { this.c = c; }
  void close() { if (bt != null) bt.close(); bt = null; }
  String takeLog() { String s = log.toString(); log.setLength(0); return s; }
  private Bt bt() { if (bt == null) bt = new Bt(c, s -> { if (log.length() < 60_000) log.append(s).append('\n'); }); return bt; }

  private <T> T onUi(Callable<T> job) throws Exception { FutureTask<T> f = new FutureTask<>(job); ui.post(f); try { return f.get(15, TimeUnit.SECONDS); } catch (ExecutionException e) { throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e; } }
  private static Home front() throws Bt.Stop { Home h = Home.shown(); if (h == null) throw new Bt.Stop("our app isn't in front"); return h; }
  private static int num(List<String> a, int i, int otherwise, int most) throws Bt.Stop { if (a.size() <= i) return otherwise; try { return Math.max(0, Math.min(most, Integer.parseInt(a.get(i)))); } catch (NumberFormatException e) { throw new Bt.Stop(a.get(i) + " is not a number"); } }
  private static String word(List<String> a, int i) throws Bt.Stop { if (a.size() <= i) throw new Bt.Stop("something is missing after " + a.get(0)); return a.get(i); }

  String run(String line, JSONObject extra) throws Exception {
    List<String> a = new ArrayList<>(Arrays.asList(line.split("\\s+"))); String s = one(a, extra); return takeLog() + s;
  }
  private String one(List<String> a, JSONObject extra) throws Exception {
    switch (a.get(0)) {
      case "help": return HELP;
      case "status": return "Version " + Net.version(c) + ". Home screen: " + HomeLog.homeName(c) + ". " + HomeLog.uptime() + "\nIn front: " + (Home.shown() == null ? "another app" : "our app") + "\n" + Flip.text(c) + "\nBluetooth: " + (bt != null && bt.isOpen() ? "open" : "closed");
      case "report": return Report.build(c);
      case "screen": picture(num(a, 1, 50, 100), extra); return "Picture taken.";
      case "tap": { int x = num(a, 1, 0, 5000), y = num(a, 2, 0, 5000); word(a, 2); onUi(() -> { Home h = front(); long t = SystemClock.uptimeMillis(); for (int k : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) { MotionEvent e = MotionEvent.obtain(t, t + (k == MotionEvent.ACTION_UP ? 60 : 0), k, x, y, 0); h.dispatchTouchEvent(e); e.recycle(); } return null; }); Thread.sleep(700); return "Tapped."; }
      case "back": onUi(() -> { front().onBackPressed(); return null; }); return "Done.";
      case "home": c.startActivity(new Intent(c, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(1500); return "In front: " + (Home.shown() == null ? "another app" : "our app");
      case "page": { String p = word(a, 1); return onUi(() -> front().open(p)) ? "Done." : "No such page."; }
      case "apps": { StringBuilder s = new StringBuilder(); PackageManager m = c.getPackageManager(); for (ResolveInfo r : m.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) s.append(r.loadLabel(m)).append("  ").append(r.activityInfo.packageName).append('\n'); return s.toString(); }
      case "open": { Intent i = Launch.app(c, word(a, 1)); if (i == null) return "Not on this unit, or it can't be opened."; c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(2500); return "Opened. In front: " + (Home.shown() == null ? "another app" : "still our app"); }
      case "settings": { String x = word(a, 1); if (!x.matches("android\\.settings\\.[A-Z_.]+")) return "Not a settings page."; Intent i = new Intent(x); if (x.contains("MANAGE_WRITE") || x.contains("OVERLAY") || x.contains("UNKNOWN_APP") || x.contains("DETAILS")) i.setData(android.net.Uri.parse("package:" + c.getPackageName())); try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException e) { return "Didn't open: " + e.getClass().getSimpleName(); } Thread.sleep(2500); return "Opened. In front: " + (Home.shown() == null ? "another app" : "our app, so the page closed or never came"); }
      case "info": return info(word(a, 1));
      case "check": { String r = BtCheck.run(c); Store.write(c, Store.BLUETOOTH, r); return r; }
      case "gps": return onUi(() -> front().gpsText());
      case "maptest": onUi(() -> { front().open("maptest"); return null; }); return "Started. Read it later with: result map";
      case "result": { String k = word(a, 1), r = k.equals("map") ? Store.read(c, Store.MAP) : k.equals("obd") ? Store.read(c, Store.OBD) : k.equals("bluetooth") ? Store.read(c, Store.BLUETOOTH) : k.equals("gps") ? Store.read(c, Store.GPS) : k.equals("panel") ? Store.read(c, Store.PANEL) : k.equals("flip") ? Flip.text(c) : "No such result."; return r.isEmpty() ? "Not run yet." : r; }
      case "obd": { close(); String r = Obd.run(c, x -> { }); Store.write(c, Store.OBD, "At " + HomeLog.when(System.currentTimeMillis()) + "\n" + r); return r; }
      case "car": {
        if (a.size() > 1) { String w = word(a, 1); if (!w.matches("on|off")) return "Say on or off."; CarData.set(c, w.equals("on")); Thread.sleep(1500); }
        String v = CarData.values(); return CarData.brief(c) + (v.isEmpty() ? "" : "\n" + v) + "\n" + CarData.help(c);
      }
      case "update": onUi(() -> { front().open("update"); return null; }); return "Asked for the newest version. A person must confirm the install.";
      case "wait": Thread.sleep(num(a, 1, 5, 60) * 1000L); return "Waited.";
      case "flip": return flip(word(a, 1));
      case "stop": ui.postDelayed(() -> RemoteService.stop(c), 4000); return "Remote testing stops now.";
      case "bt": return bluetooth(a);
      case "scan": bt().scan(num(a, 1, 20, 60)); return "Seen: " + bt().devices() + "\n" + bt().others();
      case "find": { Bt.Device d = bt().find(num(a, 1, 40, 60)); return d == null ? "Android-Vlink was not found. Seen: " + bt().devices() : "Found " + d; }
      case "connect": return bt().connect(bt().device(word(a, 1))) ? "Connected." : "No sign that it connected.";
      case "hello": return bt().hello() ? "Clean." : "No clean answer.";
      case "send": return "Answer: " + Bt.clean(bt().send(word(a, 1).toUpperCase(Locale.ROOT), num(a, 2, 5, 30)));
      case "live": { String w = word(a, 1).toUpperCase(Locale.ROOT); int n = num(a, 2, 10, 200), got = 0; long t = SystemClock.elapsedRealtime(); String r = ""; for (int i = 0; i < n; i++) { r = bt().send(w, 5); if (!r.isEmpty()) got++; if (i > 0) takeLog(); } t = SystemClock.elapsedRealtime() - t; return got + " answers to " + n + " requests in " + t + " ms. Last: " + Bt.clean(r); }
      default: return "No such command.\n" + HELP;
    }
  }
  private String bluetooth(List<String> a) throws Exception {
    switch (word(a, 1)) {
      case "list": return bt().list(true);
      case "open": bt().open(); return "Open.";
      case "close": close(); return "Closed.";
      case "devices": return String.valueOf(bt().devices());
      case "others": return bt().others();
      case "call": bt().command(word(a, 2), a.subList(3, a.size())); Thread.sleep(2500); return "Called.";
      default: return "No such command.";
    }
  }
  private String flip(String how) throws Exception {
    if (how.equals("keep")) { onUi(() -> { Flip.keep(c); return null; }); return Flip.text(c); }
    int mode = how.equals("system") ? Flip.SYSTEM : how.equals("over") ? Flip.OVER : how.equals("own") ? Flip.OWN : 0;
    if (Flip.mode(c) != 0) { onUi(() -> { Flip.undo(c); return null; }); Thread.sleep(2000); }
    if (mode == 0) return Flip.text(c);
    String why = onUi(() -> { String w = Flip.start(c, mode, () -> { }); if (w == null && mode == Flip.OWN) Home.turn(); return w; }); if (why != null) return "Refused: " + why;
    Thread.sleep(1500); return (Flip.turned(c) ? "Turned." : "Did not turn.") + " Goes back in 20 seconds without: flip keep";
  }
  /** Which parts of an app other apps may use. */
  private String info(String pkg) throws PackageManager.NameNotFoundException {
    PackageInfo p = c.getPackageManager().getPackageInfo(pkg, PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS); StringBuilder s = new StringBuilder(pkg + " " + p.versionName + " (" + p.versionCode + ")\n");
    ComponentInfo[][] all = {p.activities, p.services, p.receivers, p.providers}; String[] names = {"Screen", "Service", "Receiver", "Provider"};
    for (int k = 0; k < 4; k++) if (all[k] != null) for (ComponentInfo x : all[k]) if (x.exported) { String need = x instanceof ActivityInfo ? ((ActivityInfo) x).permission : x instanceof ServiceInfo ? ((ServiceInfo) x).permission : ((ProviderInfo) x).readPermission; s.append(names[k]).append(' ').append(x.name).append(need == null ? "" : "  needs " + need).append('\n'); }
    return s.toString();
  }
  private void picture(int percent, JSONObject extra) throws Exception {
    int part = Math.max(20, percent); LinkedBlockingQueue<Integer> done = new LinkedBlockingQueue<>();
    // The map is drawn on a layer of its own, behind a hole in the window, so it is a second picture.
    View[] map = {null}; int[] at = new int[2];
    Bitmap b = onUi(() -> { Home h = front(); View v = h.getWindow().getDecorView(); map[0] = map(v); if (map[0] != null) map[0].getLocationInWindow(at); Bitmap x = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888); PixelCopy.request(h.getWindow(), x, done::offer, ui); return x; });
    Integer r = done.poll(8, TimeUnit.SECONDS); if (r == null || r != PixelCopy.SUCCESS) throw new Bt.Stop("the picture failed (" + r + ")");
    if (map[0] != null) {
      Bitmap m = onUi(() -> { SurfaceView v = (SurfaceView) map[0]; if (!v.getHolder().getSurface().isValid()) return null; Bitmap x = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888); PixelCopy.request(v, x, done::offer, ui); return x; });
      r = m == null ? null : done.poll(8, TimeUnit.SECONDS);
      if (r != null && r == PixelCopy.SUCCESS) { Bitmap both = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888); Canvas k = new Canvas(both); k.drawBitmap(m, at[0], at[1], null); k.drawBitmap(b, 0, 0, null); b = both; }
    }
    Bitmap small = Bitmap.createScaledBitmap(b, b.getWidth() * part / 100, b.getHeight() * part / 100, true); java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); small.compress(Bitmap.CompressFormat.JPEG, 70, o);
    extra.put("img", Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP));
  }
  private static View map(View v) {
    if (v instanceof MapView && v.isShown()) return v; if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { View m = map(((ViewGroup) v).getChildAt(i)); if (m != null) return m; } return null;
  }
}
