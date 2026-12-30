package crosstour.launcher;
import android.content.Context;
import android.net.*;
import java.net.*;
import java.util.Locale;
/** Car data from the phone: on or off, where the phone is, and what the screen says about it. */
final class CarData {
  private static CarLink link; private static Thread thread;
  private CarData() { }
  static boolean on(Context c) { return !Store.read(c, Store.CAR).isEmpty(); }
  /** Made once on this unit. The phone remembers it after a person allows it there. */
  private static synchronized String token(Context c) {
    String t = Store.read(c, Store.CAR_TOKEN);
    if (!t.matches("[0-9a-f]{32}")) { byte[] b = new byte[16]; new java.security.SecureRandom().nextBytes(b); StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format(Locale.ROOT, "%02x", x)); Store.write(c, Store.CAR_TOKEN, t = s.toString()); }
    return t;
  }
  /** The same sum as Share.number in the phone app. */
  static String number(Context c) {
    try { byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(token(c).getBytes("US-ASCII")); return String.format(Locale.ROOT, "%04d", ((h[0] & 255) << 16 | (h[1] & 255) << 8 | h[2] & 255) % 10_000); }
    catch (java.security.GeneralSecurityException | java.io.UnsupportedEncodingException e) { return "?"; }
  }
  static void set(Context c, boolean on) { if (on) Store.write(c, Store.CAR, "on"); else Store.delete(c, Store.CAR); resume(c); }
  /** Starts or stops to match the choice. Also called when the app starts. */
  static synchronized void resume(Context c) {
    if (on(c) && thread == null) {
      CarLink l = new CarLink(() -> phone(c), token(c)); Thread[] me = {null}; link = l; me[0] = thread = new Thread(() -> l.run(() -> thread == me[0]), "car-data"); thread.setDaemon(true); thread.start();
    } else if (!on(c) && thread != null) { Thread t = thread; CarLink l = link; thread = null; link = null; t.interrupt(); new Thread(l::hangUp).start(); }
  }
  /** The phone gives this unit its Wi-Fi, so it is the gateway of that network. The connection can't leave through any other one. */
  private static Socket phone(Context c) throws java.io.IOException {
    if (Addresses.CAR_TEST != null) { Socket s = new Socket(); s.connect(new InetSocketAddress(Addresses.CAR_TEST, CarLink.PORT), 3000); return s; }
    ConnectivityManager m = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
    for (Network n : m.getAllNetworks()) {
      NetworkCapabilities k = m.getNetworkCapabilities(n); LinkProperties p = m.getLinkProperties(n); if (k == null || p == null || !k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || k.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
      for (RouteInfo r : p.getRoutes()) if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address && r.getGateway().isSiteLocalAddress()) {
        Socket s = n.getSocketFactory().createSocket(); try { s.connect(new InetSocketAddress(r.getGateway(), CarLink.PORT), 3000); return s; } catch (java.io.IOException e) { s.close(); throw e; }
      }
    }
    return null;
  }
  private static synchronized CarLink link() { return link; }
  static int rpm() { CarLink l = link(); return l == null ? -1 : l.rpm(); }
  static int kmh() { CarLink l = link(); return l == null ? -1 : l.kmh(); }
  static int warm() { CarLink l = link(); return l == null ? -99 : l.warm(); }
  /** Everything there is, for the Car data page and the remote command. */
  static String values() {
    CarLink l = link(); if (l == null) return ""; int r = l.rpm(), k = l.kmh(), w = l.warm(), b = l.battery(), f = l.fuel(); return r < 0 ? "" : r + " RPM" + (k < 0 ? "" : ", " + k + " km/h") + (w == -99 ? "" : ", coolant " + w + " \u00B0C") + (b < 0 ? "" : String.format(Locale.ROOT, ", battery %.1f V", b / 1000f)) + (f < 0 ? "" : ", fuel " + f + " %");
  }
  /** Short, for the home screen. */
  static String brief(Context c) {
    CarLink l = link(); if (!on(c) || l == null) return "Car data: off";
    switch (l.state()) {
      case "wifi": return "Car data: no Wi-Fi"; case "ask": return "Car data: allow it on the phone, number " + number(c); case "refused": return "Car data: refused on the phone"; case "start": return "Car data: phone is connecting to the adapter";
      case "adapter": return "Car data: phone can't reach the adapter"; case "car": return "Car data: the car gives nothing"; case "live": return rpm() < 0 ? "Car data: waiting for a reading" : "Car data: working"; default: return "Car data: no phone app found";
    }
  }
  /** What to do about it, for the Car data page. */
  static String help(Context c) {
    CarLink l = link(); if (!on(c) || l == null) return "Shows engine speed, speed and coolant temperature on the home screen, and battery voltage and fuel level here. The phone reads them from the car and passes them on.\n\nNeeded: this unit on the phone's hotspot, and Crosstour Link started on that phone.\n\nThis unit only listens. It can't ask the car for anything.";
    switch (l.state()) {
      case "wifi": return "This unit isn't on Wi-Fi. Connect it to the phone's hotspot.";
      case "ask": return "Open Crosstour Link on the phone. If it shows the number " + number(c) + ", tap Allow. You only do this once.";
      case "refused": return "The phone refused this unit. To change that, tap Forget units in Crosstour Link, wait for its question, and allow the number " + number(c) + ".";
      case "start": return "The phone is connecting to the OBD adapter."; case "adapter": return "The phone can't reach the OBD adapter and keeps trying. Is it plugged in firmly?";
      case "car": return "The adapter works, but the car gives nothing. Is the engine on?"; case "live": return "The phone passes on what it reads from the car. Engine speed and speed disappear when they are older than three seconds.";
      default: return "The phone doesn't answer. Is this unit on the phone's hotspot, and is Crosstour Link started there? This keeps trying by itself.";
    }
  }
}
