package crosstour.launcher;
import android.content.*;
/** Records what the home screen was after a restart, also when Android didn't pick us. Starts nothing. */
public final class BootReceiver extends BroadcastReceiver {
  @Override public void onReceive(Context c, Intent i) {
    if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))
      HomeLog.add(c, "Unit finished starting. Home screen: " + HomeLog.homeName(c) + ".\n" + HomeLog.uptime());
  }
}
