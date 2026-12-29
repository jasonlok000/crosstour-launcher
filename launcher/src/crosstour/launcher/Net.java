package crosstour.launcher;
import android.content.Context;
import android.content.pm.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.*;
/** The only code that uses the network, and only for the places in Addresses. Call from a background thread. */
final class Net {
  private static final int MAX_APK = 60_000_000;
  private Net() { }
  /** Its message is ready to show on screen. */
  static final class Problem extends Exception { Problem(String m) { super(m); } }
  /** version is 0 when we already have the newest. */
  static final class Update { int version; String from, failed; }
  private static final class Note { int version; String sha; }

  static void sendReport(String text) throws Problem {
    HttpURLConnection h = null;
    try {
      byte[] b = text.getBytes("UTF-8");
      h = connect(new URL(Addresses.REPORT)); h.setRequestMethod("POST"); h.setDoOutput(true);
      h.setRequestProperty("Content-Type", "text/plain; charset=utf-8"); h.setFixedLengthStreamingMode(b.length);
      try (OutputStream o = h.getOutputStream()) { o.write(b); }
      check(h.getResponseCode());
    } catch (IOException e) { throw plain(e); } finally { if (h != null) h.disconnect(); }
  }

  /** Asks each address in turn. The first one with a readable update note is used, and only that one. */
  static Update fetchUpdate(Context c) throws Problem {
    StringBuilder failed = new StringBuilder();
    for (String base : Addresses.UPDATE) {
      Note n;
      try { n = note(base); } catch (Problem e) { failed.append(name(base)).append(": ").append(e.getMessage()).append('\n'); continue; }
      Update u = new Update(); u.from = name(base); u.failed = failed.toString().trim();
      if (n.version > version(c)) { download(c, base, n); u.version = n.version; }
      return u;
    }
    throw new Problem("None of the update addresses worked. Nothing was downloaded.\n\n" + failed.toString().trim());
  }
  static String name(String base) { return (base.startsWith("https:") ? "Internet address " : "Home PC ") + base.replaceFirst("^https?://", "").replaceFirst("/.*", ""); }

  /** Looking up a name can hang far longer than the connection time limit, so the whole step gets its own limit. */
  private static Note note(String base) throws Problem {
    FutureTask<Note> f = new FutureTask<>(() -> {
      ByteArrayOutputStream b = new ByteArrayOutputStream(); get(base + "launcher.json", b, 10_000);
      try {
        JSONObject o = new JSONObject(b.toString("UTF-8")); Note n = new Note(); n.version = o.getInt("versionCode"); n.sha = o.getString("sha256").trim().toLowerCase(Locale.ROOT);
        if (!n.sha.matches("[0-9a-f]{64}")) throw new Problem("Its update note has no usable check code.");
        return n;
      } catch (JSONException e) { throw new Problem("Its update note can't be read."); }
    });
    Thread t = new Thread(f, "update note"); t.setDaemon(true); t.start();
    try { return f.get(15, TimeUnit.SECONDS); }
    catch (TimeoutException e) { f.cancel(true); throw new Problem("No answer in 15 seconds."); }
    catch (InterruptedException e) { throw new Problem("Interrupted."); }
    catch (ExecutionException e) { Throwable x = e.getCause(); throw x instanceof Problem ? (Problem) x : x instanceof IOException ? plain((IOException) x) : new Problem("Failed (" + x.getClass().getSimpleName() + ")."); }
  }

  private static void download(Context c, String base, Note n) throws Problem {
    File part = new File(c.getFilesDir(), "launcher.part"), done = ApkProvider.file(c); String got, from = name(base) + "\n\n";
    done.delete(); boolean good = false;
    try {
      MessageDigest d = MessageDigest.getInstance("SHA-256");
      try (OutputStream f = new java.security.DigestOutputStream(new FileOutputStream(part), d)) { get(base + "launcher.apk", f, MAX_APK); }
      StringBuilder s = new StringBuilder(); for (byte x : d.digest()) s.append(String.format(Locale.ROOT, "%02x", x)); got = s.toString();
      if (!got.equals(n.sha)) throw new Problem("Refused: the downloaded file doesn't match its check code. It was deleted and nothing was installed.");
      PackageInfo p = c.getPackageManager().getPackageArchiveInfo(part.getPath(), 0);
      if (p == null) throw new Problem("Refused: the downloaded file is not an Android app. It was deleted and nothing was installed.");
      if (!c.getPackageName().equals(p.packageName)) throw new Problem("Refused: the downloaded file is a different app. It was deleted and nothing was installed.");
      if (p.versionCode <= version(c) || p.versionCode != n.version) throw new Problem("Refused: the file is version " + p.versionCode + ", not the newer version " + n.version + " that was announced. It was deleted and nothing was installed.");
      if (!part.renameTo(done)) throw new Problem("The update could not be saved. Is the storage full?");
      good = true;
    } catch (Problem e) { throw new Problem(from + e.getMessage()); }
    catch (IOException e) { throw new Problem(from + plain(e).getMessage() + " Nothing was installed."); }
    catch (java.security.NoSuchAlgorithmException e) { throw new Problem("This unit can't check the file, so nothing was installed."); }
    finally { if (!good) part.delete(); }
  }
  static int version(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; } catch (PackageManager.NameNotFoundException e) { return 0; } }

  private static HttpURLConnection connect(URL u) throws IOException {
    HttpURLConnection h = (HttpURLConnection) u.openConnection();
    h.setInstanceFollowRedirects(false); h.setUseCaches(false); h.setConnectTimeout(6000); h.setReadTimeout(15000); return h;
  }
  /** An HTTPS address may send us on to other HTTPS addresses. The home PC may not send us anywhere. */
  private static void get(String address, OutputStream out, int max) throws IOException, Problem {
    URL u = new URL(address);
    for (int hop = 0; hop < 6; hop++) {
      HttpURLConnection h = connect(u);
      try {
        int k = h.getResponseCode();
        if (k == 301 || k == 302 || k == 303 || k == 307 || k == 308) {
          String to = h.getHeaderField("Location"); URL next = to == null ? null : new URL(u, to);
          if (next == null || !"https".equals(u.getProtocol()) || !"https".equals(next.getProtocol())) throw new Problem("Refused: it tried to send us to an address that isn't secure or isn't allowed.");
          u = next; continue;
        }
        check(k); byte[] b = new byte[32768]; int n, total = 0; int say = h.getContentLength();
        try (InputStream in = h.getInputStream()) { while ((n = in.read(b)) > 0) { total += n; if (total > max) throw new Problem("Refused: the file is far too big."); out.write(b, 0, n); } }
        if (say >= 0 && h.getContentEncoding() == null && total != say) throw new Problem("The download stopped half way. Try again.");
        return;
      } finally { h.disconnect(); }
    }
    throw new Problem("Refused: it sent us on too many times.");
  }
  private static void check(int k) throws Problem { if (k != 200) throw new Problem(k == 404 ? "Nothing there yet." : "It answered, but with error " + k + "."); }
  /** Leaves out Java's own message, which can contain this unit's network address. */
  private static Problem plain(IOException e) {
    android.util.Log.w("crosstour-test", "network", e);
    if (e instanceof SocketTimeoutException) return new Problem("Took too long to answer.");
    if (e instanceof UnknownHostException) return new Problem("Not found. Is the unit on the internet?");
    if (e instanceof SocketException) return new Problem("Can't be reached.");
    if (e instanceof javax.net.ssl.SSLHandshakeException || e instanceof javax.net.ssl.SSLPeerUnverifiedException) return new Problem("This unit doesn't trust the secure connection. A wrong date or time on it can cause that.");
    if (e instanceof javax.net.ssl.SSLException) return new Problem("The secure connection broke off. Try again.");
    return new Problem("Failed (" + e.getClass().getSimpleName() + "). Is there free storage?");
  }
}
