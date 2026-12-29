package crosstour.launcher;
import android.content.*;
import android.os.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
/**
 * A connection to the maker's Bluetooth service, and through it to the OBD adapter. Use off the main thread.
 *
 * Makers number this service's commands differently, so nothing is guessed: the interface comes from the maker's own
 * installed app, and its own code does the calling.
 *
 * Two rules live here, below every button and every remote command:
 * - ALLOWED and REFUSED decide which of the maker's commands can be called at all. No calls, contacts or deleting.
 * - check() decides what may be sent. The car is only ever asked for live data (01 and one number), and only after the
 *   adapter itself answered cleanly twice. Until then only adapter words are sent that contain letters which are not hex
 *   digits, even when their first letters get lost. An adapter never passes those on to the car.
 */
final class Bt {
  static final class Stop extends Exception { Stop(String m) { super(m); } }
  static final class Device { final int number; final String address; String name = ""; Device(int n, String a) { number = n; address = a; } @Override public String toString() { return "#" + number + " " + (name.isEmpty() ? "(no name)" : name); } }
  static final class Event { String name; Object[] args; Device device; }
  interface Say { void line(String s); }

  private static final String API = "com.goodocom.gocsdk.IGocsdk";
  private static final Pattern ALLOWED = Pattern.compile("get\\w*|inquiry\\w*|startDiscovery|stopDiscovery|setPairMode|cancelPairMode|setPinCode|startPair|connect\\w*|disconnect\\w*");
  private static final Pattern REFUSED = Pattern.compile("(?i).*(phone|call|dial|book|contact|sms|message|delete|reset|auto|hid|pan|opp|address).*");
  private static final Pattern FIRST = Pattern.compile("AT(I|Z|WS|RV|DP|DPN)"), LATER = Pattern.compile("AT(I|Z|WS|@1|RV|DP|DPN|E[01]|L[01]|H[01]|S[01]|AT[012]|ST[0-9A-F]{2}|TP[0-9A-C])"), CAR = Pattern.compile("01[0-9A-F]{2}");
  private static final Pattern ADDRESS = Pattern.compile("(?i)([0-9a-f]{2}[:-]?){5}[0-9a-f]{2}");

  private final Context c; private final Say out;
  private final LinkedBlockingQueue<Event> events = new LinkedBlockingQueue<>(); private final TreeMap<String, Integer> others = new TreeMap<>(); private final ArrayList<Device> devices = new ArrayList<>();
  private Class<?> serviceType, callbackType; private Object service, callback; private ServiceConnection link; private boolean registered; private TreeMap<Integer, Method> messages;
  private Device adapter; private String index = "1"; private String ending; private boolean byNumber, clean;
  Bt(Context c, Say out) { this.c = c; this.out = out; }

  void open() throws Stop, InterruptedException {
    if (registered) return;
    load(); LinkedBlockingQueue<IBinder> got = new LinkedBlockingQueue<>();
    link = new ServiceConnection() {
      @Override public void onServiceConnected(ComponentName a, IBinder b) { if (b != null) got.offer(b); }
      @Override public void onServiceDisconnected(ComponentName a) { clean = false; out.line("The maker's Bluetooth service stopped."); }
    };
    if (!c.bindService(new Intent().setComponent(new ComponentName(BtCheck.GOC, BtCheck.GOC + BtCheck.SERVICE)), link, Context.BIND_AUTO_CREATE)) throw new Stop("the maker's Bluetooth service didn't open");
    IBinder b = got.poll(8, TimeUnit.SECONDS); if (b == null) throw new Stop("the maker's Bluetooth service gave no answer");
    service = wrap(serviceType, b); call("registerCallback", callback); registered = true; out.line("Connected to the maker's Bluetooth service.");
  }
  void close() {
    if (adapter != null) quietly("disconnectSpp"); if (registered) quietly("unregisterCallback", callback);
    registered = clean = false; adapter = null;
    if (link != null) try { c.unbindService(link); } catch (IllegalArgumentException ignored) { } link = null;
  }
  boolean isOpen() { return registered; }

  // ---- The maker's interface

  private void load() throws Stop {
    try {
      // Not createPackageContext: that ties us to the maker's app, and Android then closes our home screen whenever that app is stopped.
      ClassLoader l = new dalvik.system.PathClassLoader(c.getPackageManager().getApplicationInfo(BtCheck.GOC, 0).sourceDir, Context.class.getClassLoader());
      serviceType = l.loadClass(API + "Service"); callbackType = l.loadClass(API + "Callback");
      l.loadClass(API + "Service$Stub"); l.loadClass(API + "Callback$Stub");
    } catch (android.content.pm.PackageManager.NameNotFoundException e) { throw new Stop("the maker's Bluetooth app isn't installed"); }
    catch (ClassNotFoundException | RuntimeException | LinkageError e) { out.line("Reading the interface failed: " + e.getClass().getSimpleName() + " " + clean(String.valueOf(e.getMessage()))); throw new Stop("the maker's command list can't be read, so nothing was sent"); }
    Ear ear = new Ear(); messages = ear.learn();
    callback = Proxy.newProxyInstance(callbackType.getClassLoader(), new Class<?>[]{callbackType}, (p, m, a) -> m.getName().equals("asBinder") ? ear : m.getName().equals("hashCode") ? (Object) 1 : m.getName().equals("equals") ? (Object) (p == a[0]) : m.getName().equals("toString") ? "ear" : null);
    for (String need : new String[]{"registerCallback", "startDiscovery", "connectSpp", "sppSendData"}) if (method(need) == null) throw new Stop("the maker's command list has no " + need + ", so nothing was sent");
  }
  /** Every command and message, with a mark on the ones that can be called from here. */
  String list(boolean all) throws Stop {
    if (serviceType == null) load(); TreeSet<String> s = new TreeSet<>(); StringBuilder b = new StringBuilder("Commands of the maker's service" + (all ? ", * = usable from here" : "") + ":\n");
    for (Method m : serviceType.getMethods()) if (all || m.getName().matches("(?i).*(spp|discover|pair).*")) s.add((all ? may(m.getName()) ? "* " : "- " : "  ") + show(m));
    for (String x : s) b.append(x).append('\n'); b.append("\nMessages it can send us:\n");
    for (Map.Entry<Integer, Method> x : messages.entrySet()) if (all || x.getValue().getName().matches("(?i).*(spp|discover|pair).*")) b.append("  ").append(x.getKey()).append(' ').append(show(x.getValue())).append('\n');
    return b.toString();
  }
  private static boolean may(String name) { return ALLOWED.matcher(name).matches() && !REFUSED.matcher(name).matches(); }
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
  /** One of the maker's commands by name. "#2" stands for the address of device 2. */
  void command(String name, List<String> args) throws Stop, InterruptedException {
    open(); if (!may(name)) throw new Stop(name + " can't be used from here");
    Method m = method(name); if (m == null) throw new Stop("the maker's command list has no " + name);
    Class<?>[] t = m.getParameterTypes(); if (t.length != args.size()) throw new Stop("it wants " + show(m)); Object[] a = new Object[t.length];
    try { for (int i = 0; i < t.length; i++) { String v = args.get(i); if (v.matches("#\\d+") || ADDRESS.matcher(v).matches()) v = device(v).address;
      a[i] = t[i] == String.class ? v : t[i] == char.class ? (Object) v.charAt(0) : t[i] == boolean.class ? (Object) Boolean.parseBoolean(v) : t[i] == byte.class ? (Object) Byte.parseByte(v) : (Object) Integer.parseInt(v); } }
    catch (RuntimeException e) { throw new Stop("it wants " + show(m)); }
    if (name.matches("(?i).*connect.*")) clean = false; call(name, a);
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
  /** Calls and contacts also pass by here. Keep the content only of messages about connecting, and just count the rest. */
  private void heard(Event e) {
    if (e.name.matches("(?i).*(discovery|pair).*") && (e.device = seen(e)) != null) { events.offer(e); return; }
    if (e.name.matches("(?i).*spp.*")) { if (e.name.matches("(?i).*disconnect.*")) clean = false; events.offer(e); out.line("  < " + e.name + " " + clean(Arrays.toString(e.args))); return; }
    if (e.name.matches("(?i).*(discovery|pair|pin|init|version|hfpstatus|a2dpstatus|connected).*") && !e.name.matches("(?i).*(number|call|contact|phone|book).*")) { out.line("  < " + e.name + " " + clean(Arrays.toString(e.args))); return; }
    synchronized (others) { Integer n = others.get(e.name); others.put(e.name, n == null ? 1 : n + 1); }
  }
  /** A device's name can come later than its address, so the same device may pass by more than once. */
  private Device seen(Event e) {
    String a = null, name = ""; for (Object x : e.args) if (x instanceof String) { if (a == null && ADDRESS.matcher((String) x).matches()) a = (String) x; else if (((String) x).trim().length() > name.length()) name = ((String) x).trim(); }
    if (a == null || a.matches("[0:-]*")) return null;
    synchronized (devices) {
      Device d = null; for (Device x : devices) if (x.address.equalsIgnoreCase(a)) d = x;
      boolean fresh = d == null; if (fresh) devices.add(d = new Device(devices.size() + 1, a));
      if (!name.isEmpty() && !name.equals(d.name)) { d.name = clean(name); fresh = true; }
      if (fresh) out.line("  Device " + d); return d;
    }
  }
  List<Device> devices() { synchronized (devices) { return new ArrayList<>(devices); } }
  /** "#2", or the address of a device that a search doesn't show. */
  Device device(String text) throws Stop {
    if (ADDRESS.matcher(text).matches()) {
      String a = text.replaceAll("[:-]", "").toUpperCase(Locale.ROOT);
      synchronized (devices) { for (Device x : devices) if (x.address.replaceAll("[:-]", "").equalsIgnoreCase(a)) return x; Device d = new Device(devices.size() + 1, a); d.name = "(address given by hand)"; devices.add(d); return d; }
    }
    for (Device d : devices()) if (("#" + d.number).equals(text)) return d; throw new Stop("there is no device " + text); }
  String others() { synchronized (others) { return others.isEmpty() ? "" : "Other messages, content not kept: " + others; } }
  static String clean(String s) {
    s = ADDRESS.matcher(s).replaceAll("(address)").replaceAll("\\+?\\d{7,}", "(number)").replace("\r", "\\r").replace("\n", "\\n"); StringBuilder b = new StringBuilder();
    for (char x : s.toCharArray()) b.append(x < 32 ? String.format("\\x%02x", (int) x) : String.valueOf(x)); return b.length() > 200 ? b.substring(0, 200) + "..." : b.toString();
  }

  // ---- Finding and connecting

  private static boolean isOurs(Device d) { String n = d.name.toLowerCase(Locale.ROOT); return n.contains("vlink") && !n.contains("ios"); }
  /** Looks in the unit's paired devices, then searches. Returns null when Android-Vlink did not show up. */
  Device find(int seconds) throws Stop, InterruptedException {
    open(); for (Device d : devices()) if (isOurs(d)) return d;
    if (method("getPairList") != null) { quietly("getPairList"); Device d = look(3); if (d != null) return d; }
    out.line("Looking for Android-Vlink. Up to " + seconds + " seconds..."); call("startDiscovery");
    try { Device d = look(seconds); if (d != null) Thread.sleep(200); return d; } finally { quietly("stopDiscovery"); SystemClock.sleep(1500); }
  }
  /** Searches the whole time and notes every device. */
  void scan(int seconds) throws Stop, InterruptedException { open(); call("startDiscovery"); try { Thread.sleep(seconds * 1000L); } finally { quietly("stopDiscovery"); } }
  private Device look(int seconds) throws InterruptedException {
    long end = SystemClock.elapsedRealtime() + seconds * 1000L, left;
    while ((left = end - SystemClock.elapsedRealtime()) > 0) { Event e = events.poll(left, TimeUnit.MILLISECONDS); if (e != null && e.device != null && isOurs(e.device)) return e.device; }
    return null;
  }
  /** Returns whether the unit said that it connected. */
  boolean connect(Device d) throws Stop, InterruptedException {
    open(); clean = false; adapter = d; events.clear(); out.line("Connecting to " + d + "..."); call("connectSpp", d.address);
    long end = SystemClock.elapsedRealtime() + 20_000, left;
    while ((left = end - SystemClock.elapsedRealtime()) > 0) {
      Event e = events.poll(left, TimeUnit.MILLISECONDS); if (e == null) break; String n = e.name.toLowerCase(Locale.ROOT); if (!n.contains("spp")) continue;
      if (n.contains("connect") && !n.contains("disconnect")) { for (Object a : e.args) if (a instanceof Integer) index = number((Integer) a); out.line("Connected."); Thread.sleep(700); return true; }
    }
    out.line("The unit didn't say that it connected."); return false;
  }
  /** Some makers pass the number itself, others its character. */
  private static String number(int i) { return i >= '0' && i <= '9' ? String.valueOf((char) i) : String.valueOf(i); }
  private Object first(Class<?> t, boolean number) {
    int n = 1; try { n = Integer.parseInt(index); } catch (NumberFormatException ignored) { }
    return t == int.class ? (Object) n : t == char.class ? (Object) index.charAt(0) : t == byte.class ? (Object) (byte) n : number ? index : adapter.address;
  }

  // ---- Talking to the adapter

  /** Finds the way this service wants its data. The adapter must answer cleanly twice, or this returns false. */
  boolean hello() throws Stop, InterruptedException {
    clean = false; Class<?>[] t = shape(); boolean[] ways = t.length == 2 && t[0] == String.class ? new boolean[]{true, false} : new boolean[]{true};
    for (String end : new String[]{"\r", "\r\n", ""}) for (boolean way : ways) {
      ending = end; byNumber = way; String a = send("ATI", 3);
      // Left-over characters from an earlier way can spoil the first answer, so allow one more.
      if (a.contains("?")) a = send("ATI", 3);
      if (good(a) && good(send("ATI", 3))) { clean = true; out.line("The adapter answers cleanly."); return true; }
    }
    return false;
  }
  /** Clean means nothing but our own words sent back and the name. Stray characters would show up here. */
  private static boolean good(String a) { return a.replaceAll("[\\s>]", "").matches("(?i)(ATI)?ELM327[^?]*"); }
  private Class<?>[] shape() throws Stop {
    if (adapter == null) throw new Stop("connect to the adapter first"); Class<?>[] t = method("sppSendData").getParameterTypes();
    if (t.length < 1 || t.length > 2 || t[t.length - 1] != String.class) throw new Stop("sppSendData needs something else than expected: " + show(method("sppSendData"))); return t;
  }
  private void check(String what) throws Stop {
    if (FIRST.matcher(what).matches() || clean && LATER.matcher(what).matches() || clean && CAR.matcher(what).matches()) return;
    throw new Stop(what + (CAR.matcher(what).matches() || LATER.matcher(what).matches() ? " has to wait until the adapter answers cleanly" : " isn't allowed"));
  }
  /** Returns what came back, up to the adapter's ready sign. */
  String send(String what, int seconds) throws Stop, InterruptedException {
    Class<?>[] t = shape(); check(what); if (ending == null) ending = "\r"; String data = what + ending; events.clear();
    out.line("  > " + clean(data) + (t.length == 1 ? "" : byNumber ? "  to number " + index : "  to its address"));
    if (t.length == 1) call("sppSendData", data); else call("sppSendData", first(t[0], byNumber), data);
    StringBuilder b = new StringBuilder(); long until = SystemClock.elapsedRealtime() + seconds * 1000L, left;
    while ((left = until - SystemClock.elapsedRealtime()) > 0 && b.indexOf(">") < 0) {
      Event e = events.poll(left, TimeUnit.MILLISECONDS); if (e == null) break; String n = e.name.toLowerCase(Locale.ROOT); if (!n.contains("spp")) continue;
      if (n.contains("disconnect")) throw new Stop("the adapter disconnected");
      if (n.contains("data")) for (Object a : e.args) if (a instanceof String && !ADDRESS.matcher((String) a).matches()) b.append((String) a);
    }
    return b.toString();
  }
}
