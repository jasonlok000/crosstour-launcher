package crosstour.launcher;
import java.io.*;
import java.net.Socket;
import java.util.regex.*;
/**
 * Receives the car's live data from the Crosstour Link app on the phone. Plain Java, so it can be tested on a PC.
 * It sends one line, a greeting with this unit's own token, and then only listens. A value that isn't fresh is never shown.
 */
final class CarLink {
  static final int PORT = 48714;
  /** Opens a connection to the phone, or returns null when there is no Wi-Fi to look on. */
  interface Road { Socket open() throws IOException; }
  interface Going { boolean on(); }
  private static final int LONGEST = 300, FRESH = 3000, COOLANT_FRESH = 60_000, RARE_FRESH = 90_000; private static final Pattern STATE = Pattern.compile("\\{\"v\":1,\"state\":\"(start|live|adapter|car|off|ask|refused)\"(,\"[a-zA-Z]{1,12}\":-?[0-9]{1,9}){0,12}\\}");
  int silentMs = 4000, againMs = 3000;
  private final Road road; private final String token; private volatile Socket socket;
  private String state = "off"; private int rpm = -1, kmh = -1, warm = -99, mv = -1, fuel = -1; private long rpmAt, kmhAt, warmAt, mvAt, fuelAt;
  CarLink(Road road, String token) { this.road = road; this.token = token; }
  private static long now() { return System.nanoTime() / 1_000_000; }

  /** Until told to stop. Connects again after every loss. */
  void run(Going g) {
    try {
      while (g.on()) {
        String end = "phone";
        try (Socket s = road.open()) {
          if (s == null) end = "wifi";
          else {
            socket = s; s.setTcpNoDelay(true); s.setSoTimeout(silentMs); s.getOutputStream().write(("CROSSTOUR 1 " + token + "\n").getBytes("US-ASCII"));
            InputStream in = new BufferedInputStream(s.getInputStream(), 512); long first = Long.MAX_VALUE; String line;
            while (g.on() && (line = line(in)) != null) {
              long t = number(line, "t", 0), late = 0;
              // Lines that were held up on the way arrive later than the quickest one did.
              if (t > 0) { long way = now() - t; first = Math.min(first, way); late = way - first; }
              if (!take(line, late)) break;
              if (state().equals("off") || state().equals("refused")) { end = state(); break; }
            }
          }
        } catch (IOException | RuntimeException ignored) { }
        socket = null; set(end); if (g.on()) Thread.sleep(end.equals("refused") ? againMs * 5L : againMs);
      }
    } catch (InterruptedException ignored) { }
    set("off");
  }
  void hangUp() { Socket s = socket; if (s != null) try { s.close(); } catch (IOException ignored) { } }
  /** One line, or null at the end. Someone who sends endless text is cut off. */
  private static String line(InputStream in) throws IOException {
    StringBuilder b = new StringBuilder(); int c; while ((c = in.read()) >= 0) { if (c == '\n') return b.toString(); if (b.length() >= LONGEST) return null; b.append((char) c); } return null;
  }
  /** False when it isn't a line of ours. */
  synchronized boolean take(String line, long late) {
    Matcher m = STATE.matcher(line); if (!m.matches()) return false; long t = now() - Math.max(0, late); state = m.group(1);
    if (!state.equals("live")) { nothing(); return true; }
    int r = (int) number(line, "rpm", -1), k = (int) number(line, "kmh", -1), w = (int) number(line, "warm", -99), b = (int) number(line, "mv", -1), f = (int) number(line, "fuel", -1);
    if (r >= 0 && r <= 20_000) { rpm = r; rpmAt = t - age(line, "rpmAge"); } else rpm = -1;
    if (k >= 0 && k <= 255) { kmh = k; kmhAt = t - age(line, "kmhAge"); } else kmh = -1;
    if (w >= -40 && w <= 215) { warm = w; warmAt = t - age(line, "warmAge"); } else warm = -99;
    if (b > 0 && b <= 30_000) { mv = b; mvAt = t - age(line, "mvAge"); } else mv = -1;
    if (f >= 0 && f <= 100) { fuel = f; fuelAt = t - age(line, "fuelAge"); } else fuel = -1;
    return true;
  }
  private static long age(String line, String name) { return Math.max(0, number(line, name, 1_000_000)); }
  private static long number(String line, String name, long otherwise) { Matcher m = Pattern.compile("\"" + name + "\":(-?[0-9]{1,9})").matcher(line); return m.find() ? Long.parseLong(m.group(1)) : otherwise; }
  private synchronized void set(String s) { state = s; nothing(); }
  private void nothing() { rpm = kmh = mv = fuel = -1; warm = -99; }

  synchronized String state() { return state; }
  /** Engine speed, or -1 when there is none or it is older than three seconds. */
  synchronized int rpm() { return state.equals("live") && rpm >= 0 && now() - rpmAt < FRESH ? rpm : -1; }
  synchronized int kmh() { return state.equals("live") && kmh >= 0 && now() - kmhAt < FRESH ? kmh : -1; }
  /** Coolant changes slowly and is asked rarely, but it goes away together with the engine speed. -99 when unknown. */
  synchronized int warm() { return rpm() >= 0 && now() - warmAt < COOLANT_FRESH ? warm : -99; }
  /** Battery in millivolts and fuel in percent, or -1. They are read every half a minute. */
  synchronized int battery() { return rpm() >= 0 && now() - mvAt < RARE_FRESH ? mv : -1; }
  synchronized int fuel() { return rpm() >= 0 && now() - fuelAt < RARE_FRESH ? fuel : -1; }
}
