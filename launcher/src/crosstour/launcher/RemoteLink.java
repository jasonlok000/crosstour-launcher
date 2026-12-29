package crosstour.launcher;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import javax.crypto.*;
import javax.crypto.spec.*;
/**
 * Messages between this unit and the home PC through a public relay. Everything is encrypted with a key made from the code
 * on the screen, so the relay sees only its size and time. Someone without the code can't read, send or change anything.
 */
final class RemoteLink {
  /** No letters or digits that look alike in a photo. */
  private static final String LETTERS = "ACDEFGHJKMNPQRTUVWXY34679"; private static final int SMALL = 2900, BIG = 1_900_000;
  private final SecretKeySpec key; private final String in, out; private String last = "30s"; private volatile HttpURLConnection open;

  static String newCode() {
    SecureRandom r = new SecureRandom(); StringBuilder s = new StringBuilder(); int sum = 0;
    for (int i = 0; i < 15; i++) { int k = r.nextInt(LETTERS.length()); s.append(LETTERS.charAt(k)); sum += k * (i + 1); }
    return s.append(LETTERS.charAt(sum % LETTERS.length())).toString();
  }
  RemoteLink(String code) throws GeneralSecurityException, UnsupportedEncodingException {
    byte[] k = SecretKeyFactory.getInstance("PBKDF2withHmacSHA256").generateSecret(new PBEKeySpec(code.toCharArray(), "crosstour-remote-1".getBytes("UTF-8"), 100_000, 512)).getEncoded();
    key = new SecretKeySpec(k, 0, 32, "AES"); in = "ct" + hex(k, 32); out = "ct" + hex(k, 48);
  }
  private static String hex(byte[] b, int from) { StringBuilder s = new StringBuilder(); for (int i = from; i < from + 16; i++) s.append(String.format(Locale.ROOT, "%02x", b[i])); return s.toString(); }
  private byte[] crypt(int mode, byte[] nonce, String way, byte[] data, int from, int length) throws GeneralSecurityException, UnsupportedEncodingException {
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(mode, key, new GCMParameterSpec(128, nonce)); c.updateAAD(way.getBytes("UTF-8")); return c.doFinal(data, from, length);
  }

  void send(JSONObject o) throws IOException, GeneralSecurityException {
    ByteArrayOutputStream z = new ByteArrayOutputStream(); try (GZIPOutputStream g = new GZIPOutputStream(z)) { g.write(o.toString().getBytes("UTF-8")); }
    byte[] nonce = new byte[12]; new SecureRandom().nextBytes(nonce); byte[] plain = z.toByteArray(), c = crypt(Cipher.ENCRYPT_MODE, nonce, "to-pc", plain, 0, plain.length), all = Arrays.copyOf(nonce, 12 + c.length); System.arraycopy(c, 0, all, 12, c.length);
    if (all.length > BIG) throw new IOException("too big");
    boolean small = all.length <= SMALL; byte[] body = small ? Base64.encode(all, Base64.NO_WRAP) : all; int answer = 0;
    for (int go = 0; go < 4; go++) {
      if (go > 0) try { Thread.sleep(go * 3000L); } catch (InterruptedException e) { throw new InterruptedIOException(); }
      try {
        HttpURLConnection h = connect(out); try {
          h.setRequestMethod("PUT"); h.setDoOutput(true); h.setRequestProperty("Firebase", "no"); if (!small) h.setRequestProperty("Filename", "r.bin");
          h.setFixedLengthStreamingMode(body.length); try (OutputStream s = h.getOutputStream()) { s.write(body); }
          answer = h.getResponseCode(); if (answer == 200) return; if (answer != 429 && answer < 500) break;
        } finally { h.disconnect(); }
      } catch (IOException e) { if (go == 3) throw e; }
    }
    throw new IOException("the relay answered " + answer);
  }
  interface Take { void message(JSONObject o); void connected(); }
  /** Listens until the connection ends. The relay sends a sign of life every 45 seconds. */
  void listen(Take t) throws IOException {
    HttpURLConnection h = connect(in + "/json?since=" + last); open = h; h.setReadTimeout(80_000);
    try {
      if (h.getResponseCode() != 200) throw new IOException("the relay answered " + h.getResponseCode());
      t.connected(); BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8")); String line;
      while ((line = r.readLine()) != null) {
        JSONObject plain = null;
        try {
          JSONObject o = new JSONObject(line); if (!"message".equals(o.optString("event"))) continue; last = o.getString("id");
          byte[] b = Base64.decode(o.optString("message"), Base64.DEFAULT); if (b.length < 28) continue;
          plain = new JSONObject(new String(crypt(Cipher.DECRYPT_MODE, Arrays.copyOf(b, 12), "to-unit", b, 12, b.length - 12), "UTF-8"));
        } catch (JSONException | IllegalArgumentException | GeneralSecurityException e) { continue; } // Not from our PC.
        t.message(plain);
      }
    } finally { open = null; h.disconnect(); }
  }
  void hangUp() { HttpURLConnection h = open; if (h != null) h.disconnect(); }
  private static HttpURLConnection connect(String path) throws IOException {
    HttpURLConnection h = (HttpURLConnection) new URL(Addresses.RELAY + path).openConnection();
    h.setInstanceFollowRedirects(false); h.setUseCaches(false); h.setConnectTimeout(10_000); h.setReadTimeout(20_000); return h;
  }
}
