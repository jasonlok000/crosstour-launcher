package crosstour.launcher;
import android.content.Context;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
/** The unit's own Bluetooth, only used by the remote command obd: find the adapter, connect, and read the engine speed. Run off the main thread. */
final class Obd {
  private static final int LIMIT_S = 150;
  private Obd() { }
  /** The first line is a short summary. */
  static String run(Context c, Bt.Say show) {
    StringBuffer log = new StringBuffer(); Bt bt = new Bt(c, s -> { log.append(s).append('\n'); show.line(log.toString()); });
    FutureTask<String> f = new FutureTask<>(() -> { try { return all(bt, log); } catch (Bt.Stop e) { return "OBD: " + e.getMessage(); } finally { bt.close(); } });
    Thread t = new Thread(f, "obd"); t.setDaemon(true); t.start(); String first;
    try { first = f.get(LIMIT_S, TimeUnit.SECONDS); }
    catch (TimeoutException e) { f.cancel(true); first = "OBD: stopped after " + LIMIT_S + " seconds without a result"; }
    catch (ExecutionException e) { first = "OBD: failed (" + e.getCause().getClass().getSimpleName() + ")"; }
    catch (InterruptedException e) { f.cancel(true); first = "OBD: stopped"; }
    return first + "\n\n" + log + "\n" + bt.others();
  }
  private static String all(Bt bt, StringBuffer log) throws Bt.Stop, InterruptedException {
    log.append(bt.list(false)).append('\n'); bt.open(); Bt.Device d = bt.find(40);
    if (d == null) throw new Bt.Stop("the adapter Android-Vlink was not found. Seen: " + (bt.devices().isEmpty() ? "nothing" : bt.devices()));
    boolean said = bt.connect(d); if (!said) log.append("Asking the adapter anyway.\n");
    if (!bt.hello()) throw new Bt.Stop("the adapter gave no clean answer, so the car was not asked anything");
    int found = -1; String last = "";
    for (int i = 0; i < 6; i++) {
      // The first request also makes the adapter work out how this car talks, which is slow.
      last = bt.send("010C", i == 0 ? 15 : 4); Matcher m = Pattern.compile("410C([0-9A-F]{4})").matcher(last.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", ""));
      if (m.find()) found = Integer.parseInt(m.group(1), 16) / 4; else if (found < 0 && i == 1) break;
      Thread.sleep(700);
    }
    if (found >= 0) return "OBD: it works, engine speed " + found + " RPM";
    throw new Bt.Stop("the adapter works, but the car gave no engine speed" + (last.trim().isEmpty() ? "" : " (" + Bt.clean(last.trim()) + ")") + ". Is the engine on?");
  }
}
