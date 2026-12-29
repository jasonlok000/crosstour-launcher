package crosstour.launcher;
import android.content.*;
/** Records what the home screen was after a restart, also when Android didn't pick us. Sets a kept flip again, and starts nothing else. */
public final class BootReceiver extends BroadcastReceiver {
  @Override public void onReceive(Context c, Intent i) {
    Flip.hold(c.getApplicationContext());
    if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))
      HomeLog.add(c, "Unit finished starting. Home screen: " + HomeLog.homeName(c) + ".\n" + HomeLog.uptime());
  }
}
