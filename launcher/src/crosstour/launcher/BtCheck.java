package crosstour.launcher;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import java.util.concurrent.*;
/** Looks at the maker's Bluetooth service. Binds, reads the interface's name, unbinds. Sends no command. Run off the main thread. */
final class BtCheck {
  static final String GOC = "com.goodocom.gocsdk", XHS = "com.goodocom.xhsdk", SERVICE = "com.goodocom.xhsdk.service.GocsdkService", EXPECTED = "com.goodocom.gocsdk.IGocsdkService";
  private BtCheck() { }
  /** First line is a short summary for the home screen. */
  static String run(Context c) {
    StringBuilder s = new StringBuilder(); PackageManager m = c.getPackageManager(); String bindTo = null; boolean gocHere = false, any = false;
    for (String pkg : new String[]{GOC, XHS}) {
      PackageInfo p;
      try { p = m.getPackageInfo(pkg, PackageManager.GET_SERVICES | PackageManager.MATCH_DISABLED_COMPONENTS); }
      catch (PackageManager.NameNotFoundException e) { s.append(pkg).append(": not installed\n\n"); continue; }
      catch (RuntimeException e) { s.append(pkg).append(": can't be read (").append(e.getClass().getSimpleName()).append(")\n\n"); any = true; continue; }
      any = true; if (pkg.equals(GOC)) gocHere = true;
      s.append(pkg).append(", version ").append(p.versionName).append(p.applicationInfo.enabled ? "" : " (turned off)").append('\n');
      if (p.services == null || p.services.length == 0) s.append("  lists no services\n");
      else for (ServiceInfo v : p.services) {
        if (v.name.equals(SERVICE) && bindTo == null) bindTo = pkg;
        s.append("  ").append(v.name).append("\n    ").append(v.exported ? "open to other apps" : "closed to other apps").append(v.enabled ? "" : ", turned off")
            .append(v.permission == null ? ", no permission needed" : ", needs permission " + v.permission + " (" + level(m, v.permission) + ")").append('\n');
      }
      s.append('\n');
    }
    if (!any) return "Bluetooth: maker's service not found\n\n" + s;
    if (bindTo == null) { s.append(SERVICE).append(" is not in the lists above. Tried it anyway.\n"); bindTo = gocHere ? GOC : XHS; }
    String r = bind(c, new ComponentName(bindTo, SERVICE)); return r + "\n\n" + s;
  }
  private static String level(PackageManager m, String name) {
    try {
      switch (m.getPermissionInfo(name, 0).protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) {
        case PermissionInfo.PROTECTION_NORMAL: return "any app may ask for it"; case PermissionInfo.PROTECTION_DANGEROUS: return "the user must allow it"; default: return "only for the maker's own apps"; }
    } catch (PackageManager.NameNotFoundException e) { return "unknown to Android"; }
  }
  private static String bind(Context c, ComponentName n) {
    LinkedBlockingQueue<Object> got = new LinkedBlockingQueue<>(); Object none = new Object();
    ServiceConnection k = new ServiceConnection() {
      @Override public void onServiceConnected(ComponentName a, IBinder b) { got.offer(b == null ? none : b); }
      @Override public void onServiceDisconnected(ComponentName a) { }
    };
    try {
      if (!c.bindService(new Intent().setComponent(n), k, Context.BIND_AUTO_CREATE)) return "Bluetooth: service not found, or closed to us";
      Object b = got.poll(6, TimeUnit.SECONDS);
      if (b == null) return "Bluetooth: service gave no answer in 6 seconds";
      if (b == none) return "Bluetooth: connected, but the service offers nothing";
      // Asked on its own thread: a stuck service must not hang this check.
      LinkedBlockingQueue<String> name = new LinkedBlockingQueue<>();
      Thread t = new Thread(() -> { try { String d = ((IBinder) b).getInterfaceDescriptor(); name.offer(d == null ? "" : d); } catch (RemoteException | RuntimeException e) { name.offer(""); } }); t.setDaemon(true); t.start();
      String d = name.poll(6, TimeUnit.SECONDS);
      if (d == null || d.isEmpty()) return "Bluetooth: connected, but the service gave no name";
      return "Bluetooth: we can connect to the maker's service\nInterface " + d + (EXPECTED.equals(d) ? " (as expected)" : " (not the expected one)");
    } catch (SecurityException e) { return "Bluetooth: Android refused, the service is closed to our app"; }
    catch (InterruptedException e) { return "Bluetooth: check interrupted"; }
    finally { try { c.unbindService(k); } catch (IllegalArgumentException ignored) { } }
  }
}
