package crosstour.launcher;
import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.Drawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
/** The home screen and its pages. One activity, so the Home button always leads back to the map. */
public final class Home extends Activity implements MapView.Listener {
  private static final int HOME = 0, TESTS = 1, OTHER = 2, SAFE = 3, ASK_LOCATION = 1;
  private static Home current;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private int page = -1; private boolean resumed, busy, liveGps, startTest; private MapView map; private Gps gps;
  private TextView results, speed, speedFrom, carLine, mapNote, outTitle, outText; private ScrollView outScroll;
  private String shownTitle = "Tests", shownText = ""; private String progress = "", mapTrouble = "";
  /** Run once when we come back from an Android settings page. */
  private Runnable onReturn;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    // Android 8.1 can keep one copy opened as an app and one opened as the home screen. Keep only the newest.
    if (current != null && current != this) current.finish();
    current = this; gps = new Gps(this); turn();
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (Safety.isSafe(this)) { safePage(""); return; }
    boolean asHome = getIntent() != null && getIntent().hasCategory(Intent.CATEGORY_HOME);
    ((App) getApplication()).later(() -> HomeLog.started(getApplicationContext(), asHome ? "Crosstour Test opened as the home screen" : "Crosstour Test opened as an app"));
    homePage();
  }
  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (page != SAFE && page != HOME) homePage(); }
  @Override protected void onResume() {
    super.onResume(); resumed = true; Flip.hold(getApplicationContext()); PanelService.homeBack(); Safety.front(this, true); bars();
    if (page == SAFE) return;
    gps.start(); if (map != null) { mapTrouble = ""; map.setActive(true); }
    Runnable r = onReturn; onReturn = null; if (r != null) r.run();
    refresh(); ui.removeCallbacks(tick); ui.post(tick); ui.removeCallbacks(carTick); ui.post(carTick);
  }
  @Override protected void onPause() {
    super.onPause(); resumed = false; ui.removeCallbacks(tick); ui.removeCallbacks(carTick); saveGps(); gps.stop(); if (map != null) map.setActive(false);
    Safety.front(this, false); PanelService.homeGone();
  }
  @Override protected void onDestroy() { super.onDestroy(); ui.removeCallbacksAndMessages(null); if (current == this) current = null; }
  @Override public void onWindowFocusChanged(boolean has) { super.onWindowFocusChanged(has); if (has) bars(); }
  @Override public void onBackPressed() { if (page != SAFE && page != HOME) homePage(); else if (page == SAFE) safePage(""); }

  private void bars() {
    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
  }
  private final Runnable tick = new Runnable() { @Override public void run() { refresh(); ui.postDelayed(this, 1000); } };
  /** The car's numbers change more often than the rest of the page. */
  private final Runnable carTick = new Runnable() { @Override public void run() { carNumbers(); ui.postDelayed(this, CarData.on(Home.this) ? 250 : 1000); } };
  private void carNumbers() {
    if (page == HOME) {
      int k = CarData.kmh(), r = CarData.rpm(), w = CarData.warm(); float v = k >= 0 ? k : gps.speed();
      set(speed, v < 0 ? "--" : String.valueOf(Math.round(v))); set(speedFrom, k >= 0 ? "km/h, car" : "km/h, GPS");
      set(carLine, r < 0 ? "" : r + " RPM" + (w == -99 ? "" : "    " + w + " \u00B0C coolant")); carLine.setVisibility(r < 0 ? View.GONE : View.VISIBLE);
    } else if (page == OTHER && carText != null && carText.isAttachedToWindow()) set(carText, carText());
  }
  private void refresh() {
    RemoteService.resume(getApplicationContext());
    if (page == HOME) {
      carNumbers();
      String s = "Home screen: " + (HomeLog.weAreHome(this) ? "this app" : HomeLog.homePackage(this) == null ? "not chosen yet" : "another app") + "\n";
      String m = first(Store.read(this, Store.MAP), 3), bt = first(Store.read(this, Store.BLUETOOTH), 1);
      s += progress.isEmpty() ? (m.isEmpty() ? "Map: not tested yet" : m) : progress;
      s += "\n" + (bt.isEmpty() ? "Bluetooth: not checked yet" : bt) + "\n" + first(gps.text(), 1);
      if (CarData.on(this)) s = CarData.brief(this) + "\n" + s;
      String c = Safety.latest(this); if (!c.isEmpty()) s += "\nLast crash: " + c;
      set(results, s);
      set(mapNote, (RemoteService.on(this) ? "Remote testing is on until " + RemoteService.untilText(this) + ".  " : "") + (mapTrouble.isEmpty() ? "Invented streets, pretend drive" : mapTrouble));
    } else if (page == OTHER && remoteText != null && remoteText.isAttachedToWindow()) {
      if (RemoteService.on(this)) set(remoteText, RemoteService.text() + REMOTE_LIMITS); else { remoteText = null; remotePage(); }
    } else if (page == TESTS && liveGps) out("GPS check", gps.text() + "\n\nIt needs a clear view of the sky. This page updates by itself.");
  }
  private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }
  private static String first(String s, int lines) { String[] l = s.split("\n"); StringBuilder b = new StringBuilder(); for (int i = 0; i < Math.min(lines, l.length); i++) b.append(i == 0 ? "" : "\n").append(l[i]); return b.toString(); }
  private void saveGps() { if (liveGps) Store.write(this, Store.GPS, "At " + HomeLog.when(System.currentTimeMillis()) + "\n" + gps.text()); }
  private void show(View v, int which) {
    if (map != null) { map.setActive(false); map = null; }
    if (which != TESTS && liveGps) { saveGps(); liveGps = false; }
    page = which; v.setBackgroundColor(Ui.BLACK); setContentView(v); bars();
  }

  // ---- Home page

  private void homePage() {
    LinearLayout all = Ui.column(this), top = new LinearLayout(this), side = Ui.column(this), bottom = new LinearLayout(this); int g = Ui.px(this, 6), p = Ui.px(this, 20);
    FrameLayout left = new FrameLayout(this); MapView m = new MapView(this, this); left.addView(m, new FrameLayout.LayoutParams(-1, -1));
    mapNote = Ui.text(this, "", 22, Ui.DIM); mapNote.setBackgroundColor(0xB0000000); mapNote.setPadding(p, g, p, g); left.addView(mapNote, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1); lp.setMargins(g, g, g, 0); top.addView(left, lp);

    LinearLayout big = new LinearLayout(this), a = Ui.column(this), b = Ui.column(this);
    a.addView(Ui.clock(this, 84)); a.addView(Ui.date(this, 26));
    b.setGravity(Gravity.RIGHT); speed = Ui.text(this, "--", 84, Ui.WHITE); speed.setIncludeFontPadding(false); speed.setGravity(Gravity.RIGHT); b.addView(speed, new LinearLayout.LayoutParams(-1, -2)); speedFrom = Ui.text(this, "km/h, GPS", 26, Ui.DIM); speedFrom.setIncludeFontPadding(false); b.addView(speedFrom);
    big.addView(a, new LinearLayout.LayoutParams(0, -2, 1)); big.addView(b, new LinearLayout.LayoutParams(-2, -2)); side.addView(big);
    View line = new View(this); line.setBackgroundColor(Ui.RED); LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(-1, Ui.px(this, 3)); rule.setMargins(0, Ui.px(this, 14), 0, Ui.px(this, 12)); side.addView(line, rule);
    carLine = Ui.text(this, "", 34, Ui.WHITE); carLine.setSingleLine(); carLine.setPadding(0, 0, 0, Ui.px(this, 10)); carLine.setVisibility(View.GONE); side.addView(carLine);
    ScrollView sv = new ScrollView(this); results = Ui.text(this, "", 24, Ui.WHITE); results.setLineSpacing(Ui.px(this, 5), 1); sv.addView(results); side.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    side.addView(Ui.button(this, "Run map test", false, v -> mapTest()), Ui.wide(this, 84, 0));
    side.setPadding(p, p, p, g); side.setBackgroundColor(Ui.CARD); LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.px(this, 520), -1); sp.setMargins(0, g, g, 0); top.addView(side, sp);

    bottom.addView(Ui.button(this, "Google Maps", true, v -> withPanel(Launch.MAPS, "Google Maps")), Ui.share(this));
    bottom.addView(Ui.button(this, "ZLink", true, v -> withPanel(Launch.ZLINK, "ZLink")), Ui.share(this));
    bottom.addView(Ui.button(this, "Apps", false, v -> appsPage()), Ui.share(this));
    bottom.addView(Ui.button(this, "Tests", false, v -> testsPage()), Ui.share(this));
    bottom.addView(Ui.button(this, "Flip screen", false, v -> flipPage()), Ui.share(this));
    bottom.addView(Ui.button(this, "Stock launcher", false, v -> stock()), Ui.share(this));
    all.addView(top, new LinearLayout.LayoutParams(-1, 0, 1)); all.addView(bottom, new LinearLayout.LayoutParams(-1, Ui.px(this, 124)));
    show(all, HOME); map = m; mapTrouble = ""; if (startTest) { startTest = false; map.startTest(); progress = "Map test is starting"; }
    if (resumed) map.setActive(true); refresh();
  }
  private void mapTest() {
    if (page == HOME && map != null) { if (map.testing()) return; if (!mapTrouble.isEmpty()) { homePage(); } map.startTest(); progress = "Map test is starting"; refresh(); }
    else { startTest = true; homePage(); }
  }
  @Override public void mapFailed(String why) { progress = ""; mapTrouble = why; Store.write(this, Store.MAP, why + "\n\nAt " + HomeLog.when(System.currentTimeMillis())); if (page == HOME) refresh(); }
  @Override public void testProgress(int part, int left) { progress = "Map test, part " + part + " of 3\n" + left + " s left. Stay on this page."; if (page == HOME) refresh(); }
  @Override public void testDone(String summary, String details) { progress = ""; Store.write(this, Store.MAP, summary + "\n\n" + details + "\n\nAt " + HomeLog.when(System.currentTimeMillis())); testsPage(); out("Map test finished", details); }
  @Override public void testStopped() { progress = ""; Ui.toast(this, "The map test stopped because the map was closed. Run it again and stay on the page."); }

  // ---- Opening other apps

  private void withPanel(String pkg, String name) {
    Intent i = Launch.app(this, pkg);
    if (i == null) { message(name + " isn't on this unit", "Android has no app with the name " + pkg + " that can be opened."); return; }
    if (PanelService.allowed(this)) { open(i, name, true); return; }
    message("The side panel needs a permission", "Android must allow this app to display over other apps. Switch it on for Crosstour Test, then come back and tap " + name + " again.",
        choice("Open the permission page", () -> overlayPage()), choice("Open " + name + " without the panel", () -> open(i, name, false)));
  }
  private void open(Intent i, String name, boolean panel) {
    if (panel) PanelService.arm(this);
    String why = Launch.open(this, i);
    if (why != null) { PanelService.homeBack(); message(name + " didn't open", why + "."); }
  }
  private void overlayPage() {
    onReturn = () -> message(PanelService.allowed(this) ? "The side panel is allowed" : "The side panel isn't allowed yet", PanelService.allowed(this) ? "Google Maps and ZLink will now open with our panel on the right." : "The option was not switched on. The panel can't show without it, but everything else works.");
    String why = Launch.open(this, Launch.overlaySetting(this));
    if (why != null) { onReturn = null; message("The permission page is missing", why + ". The unit's maker seems to have removed it, so the side panel can't be used. Android's app page may still have the option \"Display over other apps\".", choice("Open this app's page", () -> openOr(Launch.appInfo(this)))); }
  }
  private void openOr(Intent[] tries) { String why = Launch.open(this, tries); if (why != null) message("That page didn't open", why + "."); }
  private void stock() {
    Intent i = Launch.app(this, Launch.STOCK); String why = i == null ? "it isn't on this unit" : Launch.open(this, i);
    if (why == null) return;
    List<Choice> l = new ArrayList<>(); PackageManager m = getPackageManager();
    for (ResolveInfo r : Launch.otherHomes(this)) if (l.size() < 3) l.add(choice("Open " + r.loadLabel(m), () -> openOr(new Intent[]{Launch.home(r)})));
    l.add(choice("Android settings", () -> openOr(Launch.settings())));
    message("The stock launcher didn't open", "Looked for " + Launch.STOCK + ": " + why + "." + (l.size() > 1 ? "\nOther home screens on this unit are listed below." : "\nNo other home screen was found."), l.toArray(new Choice[0]));
  }

  private void appsPage() {
    LinearLayout all = Ui.column(this); all.addView(header("Apps")); int p = Ui.px(this, 16);
    TextView wait = Ui.text(this, "Reading the list of apps...", 26, Ui.DIM); wait.setPadding(p * 2, p, p, p); all.addView(wait);
    GridView grid = new GridView(this); grid.setNumColumns(6); grid.setPadding(p, 0, p, 0); all.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1)); show(all, OTHER);
    Context c = getApplicationContext();
    new Thread(() -> {
      PackageManager m = c.getPackageManager(); List<Object[]> l = new ArrayList<>();
      for (ResolveInfo r : m.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
        if (r.activityInfo.packageName.equals(c.getPackageName())) continue;
        Drawable icon = null; try { icon = r.loadIcon(m); } catch (RuntimeException | OutOfMemoryError ignored) { }
        l.add(new Object[]{String.valueOf(r.loadLabel(m)), icon, new ComponentName(r.activityInfo.packageName, r.activityInfo.name)});
      }
      l.sort((a, b) -> ((String) a[0]).compareToIgnoreCase((String) b[0]));
      ui.post(() -> { wait.setText(l.isEmpty() ? "Android listed no apps." : ""); if (!l.isEmpty()) wait.setVisibility(View.GONE); grid.setAdapter(new Tiles(l)); });
    }).start();
    grid.setOnItemClickListener((g, v, i, id) -> { Object[] o = (Object[]) g.getItemAtPosition(i); open(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent((ComponentName) o[2]), (String) o[0], false); });
  }
  private final class Tiles extends BaseAdapter {
    private final List<Object[]> l; Tiles(List<Object[]> l) { this.l = l; }
    @Override public int getCount() { return l.size(); }
    @Override public Object getItem(int i) { return l.get(i); }
    @Override public long getItemId(int i) { return i; }
    @Override public View getView(int i, View old, ViewGroup g) {
      LinearLayout v = (LinearLayout) old;
      if (v == null) {
        v = Ui.column(Home.this); v.setGravity(Gravity.CENTER_HORIZONTAL); int p = Ui.px(Home.this, 12); v.setPadding(p, p, p, p);
        v.addView(new ImageView(Home.this), new LinearLayout.LayoutParams(Ui.px(Home.this, 72), Ui.px(Home.this, 72)));
        TextView t = Ui.text(Home.this, "", 22, Ui.WHITE); t.setGravity(Gravity.CENTER); t.setLines(2); t.setEllipsize(android.text.TextUtils.TruncateAt.END); v.addView(t, new LinearLayout.LayoutParams(-1, -2));
      }
      ((ImageView) v.getChildAt(0)).setImageDrawable((Drawable) l.get(i)[1]); ((TextView) v.getChildAt(1)).setText((String) l.get(i)[0]); return v;
    }
  }

  // ---- Tests page

  private void testsPage() {
    LinearLayout all = Ui.column(this), body = new LinearLayout(this), left = Ui.column(this), right = Ui.column(this); int p = Ui.px(this, 20), g = Ui.px(this, 6);
    all.addView(header("Tests, version " + Net.version(this)));
    String[] names = {"Run map test", "Home screen log", "Bluetooth check", "Car data", "GPS check", "Remote testing", "Choose home screen", "Side panel", "Send report", "Check for update", "Last map result", "Android settings"};
    Runnable[] jobs = {this::mapTest, this::logPage, this::bluetooth, this::carPage, this::gpsCheck, this::remotePage, this::chooseHome, this::panelPage, this::sendReport, this::update,
        () -> { String m = Store.read(this, Store.MAP); int k = m.indexOf("\n\n"); page("Last map result", m.isEmpty() ? "The map test hasn't been run yet." : k < 0 ? m : m.substring(k + 2)); }, () -> openOr(Launch.settings())};
    for (int i = 0; i < names.length; i += 2) {
      LinearLayout r = new LinearLayout(this); for (int k = i; k < i + 2; k++) { Runnable j = jobs[k]; r.addView(Ui.button(this, names[k], k == 8 || k == 9, v -> { if (busy) busyNote(); else j.run(); }), Ui.share(this)); }
      left.addView(r, new LinearLayout.LayoutParams(-1, 0, 1));
    }
    outTitle = Ui.text(this, "", 30, Ui.WHITE); outText = Ui.text(this, "", 24, Ui.WHITE); outText.setLineSpacing(Ui.px(this, 4), 1); outText.setPadding(0, g, 0, p); outScroll = new ScrollView(this); outScroll.addView(outText);
    right.setBackgroundColor(Ui.CARD); right.setPadding(p, p, p, 0); right.addView(outTitle); right.addView(outScroll, new LinearLayout.LayoutParams(-1, 0, 1));
    body.addView(left, new LinearLayout.LayoutParams(Ui.px(this, 740), -1)); LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, -1, 1); rp.setMargins(g, g, g * 2, g); body.addView(right, rp);
    all.addView(body, new LinearLayout.LayoutParams(-1, 0, 1)); show(all, TESTS);
    if (shownText.isEmpty()) shownText = "Tap a test on the left. The result shows here and goes into the report.\n\nNothing is sent anywhere until you tap Send report, Check for update or Remote testing, or switch on Car data.";
    out(shownTitle, shownText);
  }
  private void busyNote() { Ui.toast(this, "Still working on the last one. One moment."); }
  private void out(String title, String text) {
    boolean moved = !title.equals(shownTitle); shownTitle = title; shownText = text; if (page != TESTS) return;
    set(outTitle, title); set(outText, text); if (moved) outScroll.scrollTo(0, 0);
  }
  /** A result on the tests page that isn't live GPS. */
  private void page(String title, String text) { if (liveGps) { saveGps(); liveGps = false; } if (page != TESTS) testsPage(); out(title, text); }
  private interface Job { Runnable run(); }
  /** Runs off the main thread. What it returns runs on the main thread afterwards. */
  private void work(Job j) {
    busy = true;
    new Thread(() -> { Runnable after; try { after = j.run(); } catch (RuntimeException e) { after = () -> message("That didn't work", "Something unexpected went wrong (" + e.getClass().getSimpleName() + ")."); }
      Runnable r = after; ui.post(() -> { busy = false; if (page != SAFE || !isFinishing()) r.run(); }); }).start();
  }

  private void logPage() { page("Home screen log", "Home screen now: " + HomeLog.homeName(this) + "\n" + HomeLog.uptime() + "\n\n" + HomeLog.text(this)); }
  private void bluetooth() {
    page("Bluetooth check", "Looking at the maker's Bluetooth service. Nothing is sent to it..."); Context c = getApplicationContext();
    work(() -> { String r = BtCheck.run(c); Store.write(c, Store.BLUETOOTH, r); return () -> page("Bluetooth check", r); });
  }

  // ---- Car data

  private TextView carText;
  private void carPage() {
    Context c = getApplicationContext(); boolean on = CarData.on(c);
    message(on ? "Car data is on.  This unit's number:  " + CarData.number(c) : "Car data is off", " ", choice(on ? "Switch off" : "Switch on", () -> { CarData.set(c, !on); carPage(); }));
    carText = messageText; carNumbers();
  }
  private String carText() { String v = CarData.values(); return CarData.brief(this) + "\n" + (v.isEmpty() ? "" : "\n" + v + "\n") + "\n" + CarData.help(this); }

  private void gpsCheck() {
    if (!gps.allowed()) { requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, ASK_LOCATION); return; }
    if (!gps.present()) { page("GPS check", "This unit has no GPS source that apps can use."); Store.write(this, Store.GPS, gps.text()); return; }
    if (!gps.switchedOn()) { Store.write(this, Store.GPS, gps.text()); message("Location is switched off", "Switch it on in Android's location settings, then come back and tap GPS check again.", choice("Open location settings", () -> openOr(Launch.locationSetting()))); return; }
    if (page != TESTS) testsPage(); gps.start(); if (!liveGps) gps.reset(); liveGps = true; refresh();
  }
  @Override public void onRequestPermissionsResult(int code, String[] names, int[] answers) {
    if (code != ASK_LOCATION || page == SAFE) return;
    if (gps.allowed()) gpsCheck();
    else message("GPS check needs permission", "Android didn't allow this app to use location. If no question appeared, switch on Location on this app's page in Android's settings, under Permissions.", choice("Open this app's page", () -> openOr(Launch.appInfo(this))));
  }
  private void chooseHome() {
    boolean us = HomeLog.weAreHome(this);
    message(us ? "This app is the home screen" : "Choose the home screen", "Home screen now: " + HomeLog.homeName(this) + ".\n" + (us ? "To go back to the maker's, open the setting and pick it there." : "Pick Crosstour Test in Android's home setting. If that page is missing, use the second button: Android may then ask which home screen to use. Pick Crosstour Test and \"Always\"."),
        choice("Open the home setting", () -> { onReturn = this::chooseHome; String why = Launch.open(this, Launch.homeSetting()); if (why != null) { onReturn = null; message("The home setting is missing", why + ". Go back and use \"Act like the Home button\" instead."); } }),
        choice("Act like the Home button", () -> openOr(new Intent[]{HomeLog.home()})));
  }
  private void panelPage() {
    boolean yes = PanelService.allowed(this);
    message("Side panel", (yes ? "Allowed. It shows on the right when you open Google Maps or ZLink from our home screen." : "Not allowed yet. Android must allow this app to display over other apps.") + "\nIt goes away when you come back here, or when you tap Hide on it.", choice(yes ? "Open the permission page" : "Allow it", this::overlayPage));
  }

  // ---- Remote testing

  private static final String REMOTE_LIMITS = "\n\nIt can run this app's tests, connect to the OBD adapter and read live data from the car. It can't clear or change anything in the car, make calls, or see other apps.";
  private TextView remoteText;
  static Home shown() { Home h = current; return h != null && h.resumed ? h : null; }
  /** Called from Remote. Returns false for an unknown page. */
  boolean open(String what) {
    if (what.equals("home")) homePage(); else if (what.equals("car")) carPage(); else if (what.equals("tests")) testsPage(); else if (what.equals("flip")) flipPage(); else if (what.equals("apps")) appsPage(); else if (what.equals("maptest")) mapTest(); else if (what.equals("update")) fetch(); else return false; return true;
  }
  String gpsText() { gps.start(); return gps.text(); }
  private void remotePage() {
    if (!RemoteService.on(this)) {
      remoteText = null; message("Remote testing", "Lets the project's home PC run the tests in this app, so you don't have to. Use it parked, and stay with the car while the engine is on." + REMOTE_LIMITS + "\n\nThe messages go encrypted through ntfy.sh. It stops by itself after an hour.",
          choice("I'm parked, start", () -> { RemoteService.start(getApplicationContext()); remotePage(); }), choice("Make a new code", () -> { RemoteService.newCode(getApplicationContext()); Ui.toast(this, "The old code no longer works. Start shows the new one."); }));
      return;
    }
    message("Code:  " + RemoteService.code(this).replaceAll("(.{4})(?=.)", "$1  "), " ", choice("Stop", () -> { RemoteService.stop(getApplicationContext()); remotePage(); }));
    remoteText = messageText; refresh();
  }

  // ---- Flip screen

  /** Our own screen asks for the turned direction only in the "only this app" way. The other ways turn it from outside. */
  static void turn() { Home h = current; if (h != null) h.setRequestedOrientation(Flip.mode(h) == Flip.OWN ? Flip.direction(h) : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); }
  private void flipPage() {
    int m = Flip.mode(this);
    message("Flip screen", "Now: " + (m == 0 ? "normal" : "flipped, " + Flip.name(m)) + ".\n\nEverything: uses Android's own rotation setting.\nBackup way: also turns other apps. Use it if the first one doesn't work.\nOnly this app: needs no permission.\n\nThe screen goes back by itself after " + Flip.TRY_MS / 1000 + " seconds unless you tap Keep it.",
        choice("Flip everything", () -> flip(Flip.SYSTEM)), choice("Backup way", () -> flip(Flip.OVER)), choice("Only this app", () -> flip(Flip.OWN)), choice("Back to normal", () -> { Flip.undo(getApplicationContext()); flipPage(); }));
  }
  private void flip(int mode) {
    if (mode == Flip.SYSTEM && !android.provider.Settings.System.canWrite(this)) { flipAsk(mode, "change system settings", Launch.writeSetting(this)); return; }
    if (mode == Flip.OVER && !PanelService.allowed(this)) { flipAsk(mode, "display over other apps", Launch.overlaySetting(this)); return; }
    Context c = getApplicationContext(); boolean was = Flip.mode(c) != 0; if (was) Flip.undo(c);
    busy = true; message("Turning the screen", "One moment...");
    // Let an earlier flip go back first, so the normal direction is read correctly.
    ui.postDelayed(() -> {
      String why = Flip.start(c, mode, () -> { if (current != null && !current.isFinishing()) current.flipPage(); });
      if (why != null) { busy = false; flipFailed("Android refused it (" + why + ")."); return; }
      ui.postDelayed(() -> {
        busy = false; if (Flip.mode(c) == 0) return;
        if (!Flip.turned(c)) { Flip.log(c, Flip.name(mode) + ": asked, but the screen did not turn"); Flip.undo(c); flipFailed("Android took the request, but the screen didn't turn."); return; }
        Flip.log(c, Flip.name(mode) + ": the screen turned");
        message("Keep it like this?", "Flipped: " + Flip.name(mode) + ".\n\nTap Keep it if the picture is the right way up. If your taps land in the wrong place, just wait: it goes back by itself in " + Flip.TRY_MS / 1000 + " seconds.",
            choice("Keep it", () -> { Flip.keep(c); flipPage(); }), choice("Back to normal", () -> { Flip.undo(c); flipPage(); }));
      }, 1500);
    }, was ? 2000 : 0);
  }
  private void flipFailed(String why) { message("The screen didn't flip", why + " Nothing was changed. Try one of the other ways.", choice("Other ways", this::flipPage)); }
  private void flipAsk(int mode, String what, Intent[] setting) {
    boolean first = mode == Flip.SYSTEM; String other = first ? "Backup way" : "Only this app"; Runnable otherJob = () -> flip(first ? Flip.OVER : Flip.OWN);
    message("This needs a permission", "Android must allow this app to " + what + ". Switch it on for Crosstour Test, then come back. The flip then starts by itself.\n\nIf that page closes by itself or is missing, use \"" + other + "\".",
        choice("Open the permission page", () -> {
          onReturn = () -> { boolean yes = first ? android.provider.Settings.System.canWrite(this) : PanelService.allowed(this);
            Flip.log(this, Flip.name(mode) + ": permission page " + (yes ? "used, allowed" : "opened, but not allowed")); if (yes) flip(mode); else flipAsk(mode, what, setting); };
          String why = Launch.open(this, setting);
          if (why != null) { onReturn = null; Flip.log(this, Flip.name(mode) + ": no permission page, " + why); message("The permission page is missing", why + ".", choice(other, otherJob)); }
        }), choice(other, otherJob));
  }

  // ---- Report and update

  private void sendReport() { note("Send report", "Making the report..."); Context c = getApplicationContext(); saveGps();
    work(() -> { String t = Report.build(c); if (!Store.write(c, Store.REPORT, t)) return () -> message("The report could not be saved", "Is the storage full? Nothing was sent."); return deliver(t); }); }
  private Runnable deliver(String t) {
    try { Net.sendReport(t); return () -> { shownText = "The last report was sent to the home PC."; message("Report sent", "Saved on this unit and sent to the home PC.", choice("Show it on screen", () -> showReport(t))); }; }
    catch (Net.Problem e) { return () -> { shownText = "The last report is saved on this unit but not sent."; message("Saved. It isn't sent yet.", Net.name(Addresses.REPORT) + ": " + e.getMessage() + "\nThe report stays on this unit. It is only sent when you tap a button.",
        choice("Try again", () -> { note("Send report", "Sending..."); work(() -> deliver(t)); }), choice("Show it on screen", () -> showReport(t)), choice("Share", () -> share(t))); }; }
  }
  private void showReport(String t) {
    LinearLayout all = Ui.column(this); all.addView(header("Saved report")); ScrollView s = new ScrollView(this); TextView v = Ui.text(this, t, 22, Ui.WHITE); int p = Ui.px(this, 28); v.setPadding(p, 0, p, p); s.addView(v); all.addView(s, new LinearLayout.LayoutParams(-1, 0, 1)); leave(all);
  }
  private void share(String t) {
    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Crosstour test report").putExtra(Intent.EXTRA_TEXT, t);
    if (getPackageManager().queryIntentActivities(i, 0).isEmpty()) { message("Nothing to share with", "This unit has no app that can take the text. Show the report on screen and take a photo instead.", choice("Show it on screen", () -> showReport(t))); return; }
    openOr(new Intent[]{Intent.createChooser(i, "Share the report")});
  }
  private void update() {
    if (!getPackageManager().canRequestPackageInstalls()) {
      message("Updates need a permission", "Android must allow this app to install updates. Switch it on for Crosstour Test, then come back and tap Check for update again. You still confirm every install.",
          choice("Open the permission page", () -> { String why = Launch.open(this, Launch.installSetting(this)); if (why != null) message("The permission page is missing", why + ". Install the update from the web page in the browser instead."); }), choice("Check anyway", this::fetch));
      return;
    }
    fetch();
  }
  private void fetch() {
    page("Check for update", "Asking for the newest version. This can take up to a minute..."); Context c = getApplicationContext();
    work(() -> {
      try { Net.Update u = Net.fetchUpdate(c); String from = u.from + (u.failed.isEmpty() ? "" : "\nTried first: " + u.failed);
        if (u.version == 0) return () -> page("No update needed", "You have the newest version, " + Net.version(c) + ".\n\nAnswered by: " + from);
        return () -> { page("Version " + u.version + " is ready", "Downloaded and checked. Android now asks whether to install it.\n\nAnswered by: " + from); install(); };
      } catch (Net.Problem e) { return () -> page("Update didn't work", e.getMessage()); }
    });
  }
  private void install() {
    if (!resumed) return;
    Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(ApkProvider.URI, ApkProvider.TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    String why = Launch.open(this, i); if (why != null) message("Android's installer didn't open", why + ". Install the update from the web page in the browser instead.");
  }

  // ---- Shared pages

  private static final class Choice { String name; Runnable job; }
  private static Choice choice(String name, Runnable job) { Choice c = new Choice(); c.name = name; c.job = job; return c; }
  private View header(String title) {
    LinearLayout h = new LinearLayout(this); int p = Ui.px(this, 28); h.setPadding(p, Ui.px(this, 6), Ui.px(this, 6), Ui.px(this, 6)); h.setGravity(Gravity.CENTER_VERTICAL);
    h.addView(Ui.text(this, title, 34, Ui.WHITE), new LinearLayout.LayoutParams(0, -2, 1));
    h.addView(Ui.button(this, "Back", true, v -> back()), new LinearLayout.LayoutParams(Ui.px(this, 240), Ui.px(this, 80))); return h;
  }
  /** Back from a page: messages lead to the tests or the safe page, everything else to the map. */
  private void back() { if (Safety.isSafe(this)) safePage(""); else homePage(); }
  private TextView messageText;
  private void message(String title, String text, Choice... choices) {
    LinearLayout all = Ui.column(this); all.addView(header(title)); int p = Ui.px(this, 28);
    ScrollView s = new ScrollView(this); TextView t = Ui.text(this, text, 28, Ui.WHITE); t.setLineSpacing(Ui.px(this, 6), 1); t.setPadding(p, p, p * 4, p); messageText = t; s.addView(t); all.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
    LinearLayout r = new LinearLayout(this); for (int i = 0; i < choices.length; i++) { Runnable j = choices[i].job; r.addView(Ui.button(this, choices[i].name, i == 0, v -> { if (busy) busyNote(); else j.run(); }), Ui.share(this)); }
    r.setPadding(Ui.px(this, 6), 0, Ui.px(this, 6), Ui.px(this, 6)); all.addView(r, new LinearLayout.LayoutParams(-1, Ui.px(this, choices.length == 0 ? 0 : 130))); leave(all);
  }
  /** Shows a page that keeps the safe page as the way back while that is on. */
  private void leave(View v) { boolean safe = Safety.isSafe(this); show(v, safe ? SAFE : OTHER); }
  /** A short "working on it" line, on whichever page makes sense. */
  private void note(String title, String text) { if (Safety.isSafe(this)) safePage(text); else page(title, text); }

  private void safePage(String status) {
    LinearLayout all = Ui.column(this), r = new LinearLayout(this); int p = Ui.px(this, 40);
    TextView t = Ui.text(this, "Crosstour Test kept crashing", 44, Ui.WHITE); t.setPadding(p, p, p, 0); all.addView(t);
    TextView b = Ui.text(this, status.isEmpty() ? "It crashed three times within a minute, so this simple page is showing instead.\n\nThe details are saved for the report. Last one: " + Safety.latest(this) : status, 28, Ui.WHITE); b.setPadding(p, p, p, p); all.addView(b, new LinearLayout.LayoutParams(-1, 0, 1));
    r.addView(Ui.button(this, "Stock launcher", true, v -> stock()), Ui.share(this)); r.addView(Ui.button(this, "Android settings", false, v -> openOr(Launch.settings())), Ui.share(this));
    r.addView(Ui.button(this, "Send report", false, v -> { if (busy) busyNote(); else sendReport(); }), Ui.share(this));
    r.addView(Ui.button(this, "Try again", false, v -> { Safety.tryAgain(this); homePage(); gps.start(); ui.removeCallbacks(tick); ui.post(tick); ui.removeCallbacks(carTick); ui.post(carTick); }), Ui.share(this));
    all.addView(r, new LinearLayout.LayoutParams(-1, Ui.px(this, 170))); show(all, SAFE);
  }
}
