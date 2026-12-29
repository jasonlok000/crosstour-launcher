package crosstour.launcher;
import android.app.*;
import android.content.*;
import android.os.*;
import org.json.*;
import java.util.*;
/** Remote testing. Only a person at the unit can start it. It ends after an hour, and nothing sent from outside can make it longer. */
public final class RemoteService extends Service {
  static final long TIME = 60 * 60_000L; private static final String CHANNEL = "remote";
  private static volatile RemoteService running; private static volatile String state = "Not running yet. It starts by itself in a moment."; private static long asked;
  private static final ArrayDeque<String> done = new ArrayDeque<>();
  private volatile boolean over; private long end; private RemoteLink link; private Thread thread;

  static String code(Context c) { String s = Store.read(c, Store.REMOTE_CODE); if (s.isEmpty()) Store.write(c, Store.REMOTE_CODE, s = RemoteLink.newCode()); return s; }
  static void newCode(Context c) { if (!on(c)) Store.delete(c, Store.REMOTE_CODE); }
  private static long until(Context c) { try { long u = Long.parseLong(Store.read(c, Store.REMOTE)); return u - System.currentTimeMillis() > TIME ? 0 : u; } catch (NumberFormatException e) { return 0; } }
  static boolean on(Context c) { return until(c) > System.currentTimeMillis(); }
  /** While it is on this does nothing, so a tap sent from outside can't add time. */
  static void start(Context c) { if (on(c)) return; synchronized (done) { done.clear(); } state = "Starting..."; Store.write(c, Store.REMOTE, String.valueOf(System.currentTimeMillis() + TIME)); asked = 0; resume(c); }
  /** Also called every second by the home screen: right after a restart the unit's clock can be wrong, so it may not count as on yet. */
  static void resume(Context c) {
    long t = SystemClock.elapsedRealtime(); if (!on(c) || running != null || asked != 0 && t - asked < 5000) return;
    asked = t; c.startForegroundService(new Intent(c, RemoteService.class));
  }
  static void stop(Context c) { Store.delete(c, Store.REMOTE); RemoteService s = running; if (s != null) s.finish(); }
  static String untilText(Context c) { return new java.text.SimpleDateFormat("HH:mm", Locale.US).format(new Date(until(c))); }
  static String text() { StringBuilder s = new StringBuilder(state); synchronized (done) { if (!done.isEmpty()) s.append("\n\nDone so far, newest first:"); for (String x : done) s.append("\n  ").append(x); } return s.toString(); }

  @Override public void onCreate() {
    super.onCreate(); running = this;
    ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(new NotificationChannel(CHANNEL, "Remote testing", NotificationManager.IMPORTANCE_LOW));
    PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
    startForeground(3, new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle("Remote testing is on").setContentText("Tap to open Crosstour Test. Stop it under Tests, Remote testing.").setContentIntent(open).build());
    end = SystemClock.elapsedRealtime() + Math.max(0, until(this) - System.currentTimeMillis());
    if (!on(this)) { stopSelf(); return; }
    thread = new Thread(this::work, "remote"); thread.setDaemon(true); thread.start();
    new Handler(Looper.getMainLooper()).postDelayed(() -> { if (running == this) stop(this); }, end - SystemClock.elapsedRealtime());
  }
  @Override public int onStartCommand(Intent i, int f, int id) { return START_NOT_STICKY; }
  @Override public IBinder onBind(Intent i) { return null; }
  @Override public void onDestroy() { finish(); if (running == this) running = null; super.onDestroy(); }
  private void finish() { over = true; state = "Off."; RemoteLink l = link; Thread t = thread; new Thread(() -> { if (l != null) l.hangUp(); if (t != null) t.interrupt(); }).start(); stopSelf(); }
  private boolean live() { return !over && SystemClock.elapsedRealtime() < end; }

  private void work() {
    Context c = getApplicationContext(); Remote r = new Remote(c); String session = Long.toHexString(new java.security.SecureRandom().nextLong()); int[] n = {0};
    try {
      link = new RemoteLink(code(c)); JSONObject hello = new JSONObject().put("hello", session).put("version", Net.version(c)).put("minutes", (end - SystemClock.elapsedRealtime()) / 60_000); boolean said = false;
      while (live()) {
        try {
          if (!said) { link.send(hello); said = true; }
          link.listen(new RemoteLink.Take() {
           @Override public void connected() { if (live()) state = "On until " + untilText(c) + ". Connected to the relay."; }
           @Override public void message(JSONObject o) {
            // Only for this session and only once each, so an old message can't be played again.
            if (!live() || !session.equals(o.optString("s")) || o.optInt("n") <= n[0]) return; n[0] = o.optInt("n");
            JSONObject a = answer(r, o); try { a.put("s", session).put("n", n[0]); link.send(a); } catch (Exception e) { state = "On, but a result could not be sent."; try { link.send(new JSONObject().put("s", session).put("n", n[0]).put("ok", false).put("text", "The result could not be sent: " + e.getClass().getSimpleName() + " " + e.getMessage())); } catch (Exception ignored) { } }
           }
          });
        } catch (java.io.IOException e) { if (live()) { state = "On until " + untilText(c) + ", but the relay can't be reached. Is the unit on the internet? Trying again..."; Thread.sleep(5000); } }
      }
    } catch (InterruptedException ignored) { }
    catch (Exception e) { state = "Stopped: " + e.getClass().getSimpleName(); }
    finally { r.close(); }
  }
  private JSONObject answer(Remote r, JSONObject o) throws RuntimeException {
    JSONObject a = new JSONObject(); String[] lines = o.optString("c").split("\n"); StringBuilder all = new StringBuilder(); boolean ok = true;
    for (String line : lines) {
      // A line that starts with - may fail without ending the batch.
      boolean mayFail = line.startsWith("-"); String x = mayFail ? line.substring(1) : line;
      if (!live()) break; if (x.trim().isEmpty()) continue; synchronized (done) { done.addFirst(HomeLog.when(System.currentTimeMillis()).replaceFirst("^\\S+ \\S+ \\S+ ", "") + "  " + (x.length() > 70 ? Bt.clean(x.substring(0, 70)) + "..." : Bt.clean(x))); while (done.size() > 12) done.removeLast(); }
      if (lines.length > 1) all.append("== ").append(x).append('\n');
      try { all.append(r.run(x.trim(), a)).append('\n'); } catch (Bt.Stop e) { all.append(r.takeLog()).append("Stopped: ").append(e.getMessage()).append('\n'); if (mayFail) continue; ok = false; break; }
      catch (InterruptedException e) { all.append("Interrupted.\n"); ok = false; break; } catch (Exception e) { all.append(r.takeLog()).append("Failed: ").append(e.getClass().getSimpleName()).append(' ').append(e.getMessage()).append('\n'); if (mayFail) continue; ok = false; break; }
    }
    try { a.put("ok", ok).put("text", all.toString()); } catch (JSONException ignored) { } return a;
  }
}
