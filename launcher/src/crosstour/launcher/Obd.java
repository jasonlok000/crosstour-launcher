package crosstour.launcher;
import android.content.*;
import android.os.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
/**
 * Reads the engine speed through the maker's Bluetooth service. Run off the main thread.
 *
 * Makers number this service's commands differently, so nothing is guessed: the interface comes from the maker's own
 * installed app, and its own code does the calling.
 *
 * The car is asked one thing only, 010C (engine speed). Before that, the adapter itself must answer ATI cleanly twice.
 * ATI can never reach the car, not even with stray characters around it, because T and I are not hex digits. So a wrong
 * guess about how the service wants its data can't turn into a message to the car.
 */
final class Obd {
  private static final String ADAPTER = "ATI", SPEED = "010C", API = "com.goodocom.gocsdk.IGocsdk";
  private static final int LIMIT_S = 150;
  interface Progress { void show(String s); }
  private static final class Stop extends Exception { Stop(String m) { super(m); } }
  private static final class Event { String name; Object[] args; }

  private final Context c; private final Progress out; private final StringBuffer log = new StringBuffer();
  private final LinkedBlockingQueue<Event> events = new LinkedBlockingQueue<>(); private final TreeMap<String, Integer> others = new TreeMap<>();
  private Class<?> serviceType, callbackType; private Object service, callback; private String address, index = "1";
  private Obd(Context c, Progress out) { this.c = c; this.out = out; }

  /** The first line is a short summary. */
  static String run(Context c, Progress out) {
    Obd o = new Obd(c, out); FutureTask<String> f = new FutureTask<>(o::all);
    Thread t = new Thread(f, "obd"); t.setDaemon(true); t.start(); String first;
    try { first = f.get(LIMIT_S, TimeUnit.SECONDS); }
    catch (TimeoutException e) { f.cancel(true); first = "OBD: stopped after " + LIMIT_S + " seconds without a result"; }
    catch (ExecutionException e) { first = "OBD: failed (" + e.getCause().getClass().getSimpleName() + ")"; }
    catch (InterruptedException e) { first = "OBD: interrupted"; }
    synchronized (o.others) { return first + "\n\n" + o.log + (o.others.isEmpty() ? "" : "\nOther messages, content not kept: " + o.others); }
  }
  private void say(String s) { log.append(s).append('\n'); out.show(log.toString()); }

  private String all() throws InterruptedException {
    LinkedBlockingQueue<IBinder> got = new LinkedBlockingQueue<>(); boolean registered = false, asked = false;
    ServiceConnection k = new ServiceConnection() {
      @Override public void onServiceConnected(ComponentName a, IBinder b) { if (b != null) got.offer(b); }
      @Override public void onServiceDisconnected(ComponentName a) { }
    };
    try {
      load();
      if (!c.bindService(new Intent().setComponent(new ComponentName(BtCheck.GOC, BtCheck.GOC + BtCheck.SERVICE)), k, Context.BIND_AUTO_CREATE)) throw new Stop("the maker's Bluetooth service didn't open");
      IBinder b = got.poll(8, TimeUnit.SECONDS); if (b == null) throw new Stop("the maker's Bluetooth service gave no answer");
      service = wrap(serviceType, b); call("registerCallback", callback); registered = true; say("Connected to the maker's Bluetooth service.");
      find();
      asked = true; connect();
      return speed();
    } catch (Stop e) { say("\nStopped: " + e.getMessage() + "."); return "OBD: " + e.getMessage(); }
    finally {
      if (asked) quietly("disconnectSpp"); if (registered) quietly("unregisterCallback", callback);
      try { c.unbindService(k); } catch (IllegalArgumentException ignored) { }
    }
  }

  // ---- The maker's interface

  private void load() throws Stop {
    try {
      // Not createPackageContext: that ties us to the maker's app, and Android then closes our home screen whenever that app is stopped.
      ClassLoader l = new dalvik.system.PathClassLoader(c.getPackageManager().getApplicationInfo(BtCheck.GOC, 0).sourceDir, Context.class.getClassLoader());
      serviceType = l.loadClass(API + "Service"); callbackType = l.loadClass(API + "Callback");
      l.loadClass(API + "Service$Stub"); l.loadClass(API + "Callback$Stub");
    } catch (android.content.pm.PackageManager.NameNotFoundException e) { throw new Stop("the maker's Bluetooth app isn't installed"); }
    catch (ClassNotFoundException | RuntimeException | LinkageError e) { say("Reading the interface failed: " + e.getClass().getSimpleName() + " " + clean(String.valueOf(e.getMessage()))); throw new Stop("the maker's command list can't be read, so nothing was sent"); }
    StringBuilder s = new StringBuilder(); for (Method m : serviceType.getMethods()) if (m.getName().matches("(?i).*(spp|discover|pair|callback).*")) s.append("  ").append(show(m)).append('\n');
    say("Command list read from the maker's app:\n" + s);
    Ear ear = new Ear(); s = new StringBuilder();
    for (Map.Entry<Integer, Method> x : ear.learn().entrySet()) if (x.getValue().getName().matches("(?i).*(spp|discover|pair).*")) s.append("  ").append(x.getKey()).append(' ').append(show(x.getValue())).append('\n');
    say("Messages it can send us:\n" + s);
    callback = Proxy.newProxyInstance(callbackType.getClassLoader(), new Class<?>[]{callbackType}, (p, m, a) -> m.getName().equals("asBinder") ? ear : m.getName().equals("hashCode") ? (Object) 1 : m.getName().equals("equals") ? (Object) (p == a[0]) : m.getName().equals("toString") ? "ear" : null);
    for (String need : new String[]{"registerCallback", "startDiscovery", "connectSpp", "sppSendData"}) if (method(need) == null) throw new Stop("the maker's command list has no " + need + ", so nothing was sent");
  }
  private static String show(Method m) { StringBuilder s = new StringBuilder(m.getName()).append('('); for (Class<?> t : m.getParameterTypes()) s.append(s.charAt(s.length() - 1) == '(' ? "" : ", ").append(t.getSimpleName()); return s.append(')').toString(); }
  /** The maker's own code around a binder. */
  private static Object wrap(Class<?> type, IBinder b) throws Stop {
    try { Method m = type.getClassLoader().loadClass(type.getName() + "$Stub").getMethod("asInterface", IBinder.class); m.setAccessible(true); return m.invoke(null, b); }
    catch (ReflectiveOperationException | RuntimeException e) { throw new Stop("the maker's interface can't be used"); }
  }
  private Method method(String name) { for (Method m : serviceType.getMethods()) if (m.getName().equals(name)) return m; return null; }
  private void call(String name, Object... args) throws Stop {
    Method m = method(name); if (m == null) throw new Stop("the maker's command list has no " + name);
    try { m.setAccessible(true); m.invoke(service, args); }
    catch (InvocationTargetException e) { throw new Stop(name + " was refused (" + e.getCause().getClass().getSimpleName() + ")"); }
    catch (IllegalAccessException | RuntimeException e) { throw new Stop(name + " needs something else than expected: " + show(m)); }
  }
  /** For tidying up: fills in the connection number if the maker wants one, and never fails. */
  private void quietly(String name, Object... args) {
    Method m = method(name); if (m == null) return; Class<?>[] t = m.getParameterTypes();
    if (args.length == 0 && t.length == 1) args = new Object[]{first(t[0], true)};
    try { call(name, args); } catch (Stop ignored) { }
  }

  /** Receives the maker's messages. Which number means what is learned from the maker's own code, inside our app. */
  private final class Ear extends Binder {
    private final TreeMap<Integer, Method> names = new TreeMap<>(); private Method learning;
    Ear() { attachInterface(null, callbackType.getName()); }
    TreeMap<Integer, Method> learn() throws Stop {
      Object own = wrap(callbackType, this);
      for (Method m : callbackType.getDeclaredMethods()) {
        Class<?>[] t = m.getParameterTypes(); Object[] a = new Object[t.length];
        for (int i = 0; i < t.length; i++) a[i] = t[i] == int.class ? (Object) 0 : t[i] == boolean.class ? (Object) false : t[i] == char.class ? (Object) '0' : t[i] == byte.class ? (Object) (byte) 0 : t[i] == long.class ? (Object) 0L : t[i] == float.class ? (Object) 0f : t[i] == double.class ? (Object) 0d : t[i] == String.class ? "" : null;
        learning = m; try { m.setAccessible(true); m.invoke(own, a); } catch (ReflectiveOperationException | RuntimeException ignored) { }
      }
      learning = null; if (names.isEmpty()) throw new Stop("the maker's messages can't be read, so nothing was sent"); return names;
    }
    @Override protected boolean onTransact(int code, Parcel d, Parcel reply, int flags) throws RemoteException {
      if (code < FIRST_CALL_TRANSACTION || code > LAST_CALL_TRANSACTION) return super.onTransact(code, d, reply, flags);
      if (learning != null) { names.put(code, learning); return true; }
      Method m = names.get(code); if (m == null) return super.onTransact(code, d, reply, flags);
      try {
        d.enforceInterface(callbackType.getName()); Class<?>[] t = m.getParameterTypes(); Event e = new Event(); e.name = m.getName(); e.args = new Object[t.length];
        for (int i = 0; i < t.length; i++) e.args[i] = t[i] == String.class ? d.readString() : t[i] == boolean.class ? (Object) (d.readInt() != 0) : t[i] == long.class ? (Object) d.readLong() : t[i] == byte.class ? (Object) d.readByte() : t[i] == int.class || t[i] == char.class ? (Object) d.readInt() : "?";
        heard(e);
      } catch (RuntimeException ignored) { }
      if (reply != null && (flags & FLAG_ONEWAY) == 0) reply.writeNoException(); return true;
    }
  }
  /** Calls, contacts and other devices also pass by here. Keep only what this test needs, and only count the rest. */
  private void heard(Event e) {
    if (e.name.matches("(?i).*spp.*") || address == null && addressIn(e) != null) { events.offer(e); if (e.name.matches("(?i).*spp.*")) say("  < " + e.name + " " + clean(Arrays.toString(e.args))); return; }
    synchronized (others) { Integer n = others.get(e.name); others.put(e.name, n == null ? 1 : n + 1); }
  }
  private static final Pattern ADDRESS = Pattern.compile("(?i)([0-9a-f]{2}[:-]?){5}[0-9a-f]{2}");
  private static String clean(String s) {
    s = ADDRESS.matcher(s).replaceAll("(address)").replace("\r", "\\r").replace("\n", "\\n"); StringBuilder b = new StringBuilder();
    for (char x : s.toCharArray()) b.append(x < 32 ? String.format("\\x%02x", (int) x) : String.valueOf(x)); return b.length() > 160 ? b.substring(0, 160) + "..." : b.toString();
  }

  // ---- The adapter

  private static String addressIn(Event e) { for (Object a : e.args) if (a instanceof String && ADDRESS.matcher((String) a).matches()) return (String) a; return null; }
  private static boolean isOurs(Event e) { for (Object a : e.args) if (a instanceof String) { String n = ((String) a).toLowerCase(Locale.ROOT); if (n.contains("vlink") && !n.contains("ios")) return true; } return false; }
  private void find() throws Stop, InterruptedException {
    Set<String> seen = new HashSet<>();
    if (method("getPairList") != null) { quietly("getPairList"); if (look(3, seen)) { say("Found the adapter in the unit's list of paired devices."); return; } }
    say("Looking for Android-Vlink. Up to 40 seconds...");
    call("startDiscovery"); boolean yes;
    try { yes = look(40, seen); } finally { quietly("stopDiscovery"); }
    if (!yes) throw new Stop("the adapter Android-Vlink was not found (" + seen.size() + " other devices seen)");
    say("Found Android-Vlink."); Thread.sleep(1500);
  }
  private boolean look(int seconds, Set<String> seen) throws InterruptedException {
    long end = SystemClock.elapsedRealtime() + seconds * 1000L, left;
    while ((left = end - SystemClock.elapsedRealtime()) > 0) {
      Event e = events.poll(left, TimeUnit.MILLISECONDS); String a = e == null ? null : addressIn(e); if (a == null) continue;
      if (isOurs(e)) { address = a; return true; } seen.add(a);
    }
    return false;
  }
  private void connect() throws Stop, InterruptedException {
    events.clear(); say("Connecting to it..."); call("connectSpp", address);
    long end = SystemClock.elapsedRealtime() + 20_000, left;
    while ((left = end - SystemClock.elapsedRealtime()) > 0) {
      Event e = events.poll(left, TimeUnit.MILLISECONDS); if (e == null) break; String n = e.name.toLowerCase(Locale.ROOT);
      if (n.contains("connect") && !n.contains("disconnect")) { for (Object a : e.args) if (a instanceof Integer) index = number((Integer) a); say("The adapter is connected."); Thread.sleep(700); return; }
    }
    say("The unit didn't say that it connected. Asking the adapter anyway.");
  }
  /** Some makers pass the number itself, others its character. */
  private static String number(int i) { return i >= '0' && i <= '9' ? String.valueOf((char) i) : String.valueOf(i); }
  private Object first(Class<?> t, boolean byNumber) {
    int n = 1; try { n = Integer.parseInt(index); } catch (NumberFormatException ignored) { }
    return t == int.class ? (Object) n : t == char.class ? (Object) index.charAt(0) : t == byte.class ? (Object) (byte) n : byNumber ? index : address;
  }

  // ---- Asking

  private String speed() throws Stop, InterruptedException {
    Class<?>[] t = method("sppSendData").getParameterTypes(); if (t.length < 1 || t.length > 2 || t[t.length - 1] != String.class) throw new Stop("sppSendData needs something else than expected: " + show(method("sppSendData")));
    boolean[] ways = t.length == 2 && t[0] == String.class ? new boolean[]{true, false} : new boolean[]{true};
    for (String end : new String[]{"\r", "\r\n", ""}) for (boolean byNumber : ways) {
      String how = (t.length == 1 ? "data only" : byNumber ? "by number" : "by address") + ", ending " + (end.isEmpty() ? "none" : clean(end));
      String a = ask(ADAPTER, end, byNumber, 3);
      // Left-over characters from an earlier way can spoil the first answer, so allow one more.
      if (a.contains("?")) a = ask(ADAPTER, end, byNumber, 3);
      if (!good(a) || !good(ask(ADAPTER, end, byNumber, 3))) continue;
      say("The adapter answers (" + how + ").\n\nAsking the car for engine speed...");
      return car(end, byNumber);
    }
    throw new Stop("the adapter gave no clean answer, so the car was not asked anything");
  }
  /** Clean means nothing but our own words sent back and the name. Stray characters would show up here. */
  private static boolean good(String a) { return a.replaceAll("[\\s>]", "").matches("(?i)(ATI)?ELM327[^?]*"); }
  private String car(String end, boolean byNumber) throws Stop, InterruptedException {
    int found = -1; String last = "";
    for (int i = 0; i < 6; i++) {
      // The first request also makes the adapter work out how this car talks, which is slow.
      last = ask(SPEED, end, byNumber, i == 0 ? 15 : 4); Matcher m = Pattern.compile("410C([0-9A-F]{4})").matcher(last.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", ""));
      if (m.find()) { found = Integer.parseInt(m.group(1), 16) / 4; say("Engine speed: " + found + " RPM"); } else if (found < 0 && i == 1) break;
      Thread.sleep(700);
    }
    if (found >= 0) return "OBD: it works, engine speed " + found + " RPM";
    throw new Stop("the adapter works, but the car gave no engine speed" + (last.trim().isEmpty() ? "" : " (" + clean(last.trim()) + ")") + ". Is the engine on?");
  }
  /** Only ever called with ADAPTER or SPEED. Returns what came back up to the adapter's ready sign. */
  private String ask(String what, String end, boolean byNumber, int seconds) throws Stop, InterruptedException {
    if (!what.equals(ADAPTER) && !what.equals(SPEED)) throw new Stop("that request isn't allowed");
    events.clear(); Class<?>[] t = method("sppSendData").getParameterTypes(); say("  > " + clean(what + end) + (t.length == 1 ? "" : byNumber ? "  to number " + index : "  to its address"));
    if (t.length == 1) call("sppSendData", what + end); else call("sppSendData", first(t[0], byNumber), what + end);
    StringBuilder b = new StringBuilder(); long until = SystemClock.elapsedRealtime() + seconds * 1000L, left;
    while ((left = until - SystemClock.elapsedRealtime()) > 0 && b.indexOf(">") < 0) {
      Event e = events.poll(left, TimeUnit.MILLISECONDS); if (e == null) break; String n = e.name.toLowerCase(Locale.ROOT);
      if (n.contains("disconnect")) throw new Stop("the adapter disconnected");
      if (n.contains("data")) for (Object a : e.args) if (a instanceof String && !ADDRESS.matcher((String) a).matches()) b.append((String) a);
    }
    return b.toString();
  }
}
