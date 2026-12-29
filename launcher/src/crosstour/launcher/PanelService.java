package crosstour.launcher;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
/** Keeps our panel on the right over Google Maps or ZLink. Touches left of it go to that app. */
public final class PanelService extends Service {
  private static final int WIDTH = 480; private static final String CHANNEL = "panel";
  /** armed: an app was opened with the panel. show: our home screen is out of the way, so draw it. */
  private static boolean armed, show; private static PanelService running;
  private View panel;

  /** Android 8 can answer "no" for a while after the permission is given, so on a "no" try with a tiny empty window. */
  static boolean allowed(Context c) {
    if (Settings.canDrawOverlays(c)) return true;
    if (Looper.myLooper() != Looper.getMainLooper()) return false;
    WindowManager w = (WindowManager) c.getSystemService(WINDOW_SERVICE); View v = new View(c);
    try { w.addView(v, params(1, 1)); w.removeViewImmediate(v); return true; } catch (RuntimeException e) { return false; }
  }
  private static WindowManager.LayoutParams params(int w, int h) {
    WindowManager.LayoutParams p = new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
    p.gravity = Gravity.TOP | Gravity.RIGHT; p.setTitle("Crosstour panel"); return p;
  }
  /** Call while our home screen is in front: Android 8 refuses to start a service from the background. */
  static void arm(Context c) { armed = true; show = false; c.startService(new Intent(c, PanelService.class)); }
  static void homeGone() { if (!armed) return; show = true; if (running != null) running.draw(); }
  static void homeBack() { armed = show = false; if (running != null) { running.erase(); running.stopSelf(); } }

  @Override public void onCreate() {
    super.onCreate(); running = this;
    NotificationManager n = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    n.createNotificationChannel(new NotificationChannel(CHANNEL, "Panel on top", NotificationManager.IMPORTANCE_LOW));
    PendingIntent back = PendingIntent.getActivity(this, 0, new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
    startForeground(1, new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle("Crosstour panel is showing").setContentText("Tap to go back to the Crosstour screen").setContentIntent(back).build());
  }
  @Override public int onStartCommand(Intent i, int f, int id) { if (!armed) stopSelf(); else if (show) draw(); return START_NOT_STICKY; }
  @Override public IBinder onBind(Intent i) { return null; }
  @Override public void onDestroy() { erase(); if (running == this) running = null; super.onDestroy(); }

  private void draw() {
    if (panel != null) return;
    LinearLayout l = Ui.column(this); l.setBackgroundColor(Ui.RED); l.setPadding(Ui.px(this, 4), 0, 0, 0);
    LinearLayout in = Ui.column(this); in.setGravity(Gravity.CENTER_HORIZONTAL); in.setBackgroundColor(Ui.CARD); int p = Ui.px(this, 28); in.setPadding(p, p, p, p);
    TextView t = Ui.text(this, "CROSSTOUR", 26, Ui.WHITE); t.setTypeface(Typeface.DEFAULT_BOLD); t.setLetterSpacing(.2f); in.addView(t);
    in.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
    in.addView(Ui.clock(this, 128)); in.addView(Ui.date(this, 30));
    in.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
    in.addView(Ui.button(this, "Home", true, v -> goHome()), Ui.wide(this, 112, 14));
    in.addView(Ui.button(this, "Hide", false, v -> homeBack()), Ui.wide(this, 88, 0));
    l.addView(in, new LinearLayout.LayoutParams(-1, -1));
    try { ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(l, params(Ui.px(this, WIDTH), -1)); panel = l; note("shown at " + HomeLog.when(System.currentTimeMillis())); }
    catch (RuntimeException e) { note("could not be shown (" + e.getClass().getSimpleName() + ")"); Ui.toast(this, "Android refused to show the Crosstour panel."); stopSelf(); }
  }
  private void note(String s) { ((App) getApplication()).later(() -> Store.write(this, Store.PANEL, s)); }
  private void erase() { if (panel == null) return; try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeViewImmediate(panel); } catch (RuntimeException ignored) { } panel = null; }
  private void goHome() {
    // The plain "home" request when we are the home screen, otherwise our own screen by name.
    Intent i = HomeLog.weAreHome(this) ? HomeLog.home() : new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try { startActivity(i); } catch (RuntimeException e) { Ui.toast(this, "Could not open the Crosstour screen."); }
  }
}
