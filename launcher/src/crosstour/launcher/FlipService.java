package crosstour.launcher;
import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.os.IBinder;
import android.view.*;
/** The backup way to flip: one invisible dot on top of every app that asks Android for the turned direction. */
public final class FlipService extends Service {
  private static final String CHANNEL = "flip"; private static volatile boolean wanted; private static volatile FlipService running;
  private View dot;
  static void start(Context c) { wanted = true; if (running == null) c.startForegroundService(new Intent(c, FlipService.class)); }
  static void stop() { wanted = false; FlipService s = running; if (s != null) { s.erase(); s.stopSelf(); } }

  @Override public void onCreate() {
    super.onCreate(); running = this;
    ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(new NotificationChannel(CHANNEL, "Flipped screen", NotificationManager.IMPORTANCE_LOW));
    PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
    startForeground(2, new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle("The screen is flipped").setContentText("Tap to open Crosstour Test").setContentIntent(open).build());
  }
  @Override public int onStartCommand(Intent i, int f, int id) { if (wanted) draw(); else stopSelf(); return START_STICKY; }
  @Override public IBinder onBind(Intent i) { return null; }
  @Override public void onDestroy() { erase(); if (running == this) running = null; super.onDestroy(); }

  private void draw() {
    if (dot != null) return;
    WindowManager.LayoutParams p = new WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
    p.gravity = Gravity.TOP | Gravity.LEFT; p.screenOrientation = Flip.direction(this); p.setTitle("Crosstour flip"); View v = new View(this);
    try { ((WindowManager) getSystemService(WINDOW_SERVICE)).addView(v, p); dot = v; }
    catch (RuntimeException e) { Flip.log(this, "backup way refused, " + e.getClass().getSimpleName()); stopSelf(); }
  }
  private void erase() { if (dot == null) return; try { ((WindowManager) getSystemService(WINDOW_SERVICE)).removeViewImmediate(dot); } catch (RuntimeException ignored) { } dot = null; }
}
