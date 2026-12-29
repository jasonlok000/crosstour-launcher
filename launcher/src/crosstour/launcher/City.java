package crosstour.launcher;
import java.nio.*;
/** An invented town that repeats every SIZE units, and a closed route through it. No real place. */
final class City {
  static final int SIZE = 2048, CHUNKS = 8;
  /** Floats per corner: x, y, distance along the line, line length, direction x and y, side, end. */
  static final int FLOATS = 8, BYTES = FLOATS * 4;
  private static final int BLOCKS = 24; private static final float B = SIZE / (float) BLOCKS;
  /** Pieces each street is split into, and buildings per block, for the three detail levels. */
  private static final int[] PIECES = {1, 2, 4}, HOUSES = {0, 1, 6};
  /** Main roads run every third block, so each 3 by 3 block chunk holds three pieces across and three down. */
  private static final int MAIN = 6;
  /** Lines per chunk at each level: main roads, small streets, buildings. They are stored in that order. */
  static int main(int level) { return MAIN * PIECES[level]; }
  static int small(int level) { return (18 - MAIN) * PIECES[level]; }
  static int houses(int level) { return 9 * HOUSES[level] * 4; }
  static int perChunk(int level) { return main(level) + small(level) + houses(level); }
  private static final FloatBuffer[] cache = new FloatBuffer[3];
  private City() { }

  private static float noise(int a, int b, int k) { int h = a * 374761393 + b * 668265263 + k * 1274126177; h = (h ^ (h >>> 13)) * 1103515245; h ^= h >>> 16; return (h & 0xFFFF) / 32767.5f - 1; }
  private static float nodeX(int i, int j) { int a = Math.floorMod(i, BLOCKS), b = Math.floorMod(j, BLOCKS); return i * B + noise(a, b, 1) * (a % 3 == 0 || b % 3 == 0 ? 4 : 11); }
  private static float nodeY(int i, int j) { int a = Math.floorMod(i, BLOCKS), b = Math.floorMod(j, BLOCKS); return j * B + noise(a, b, 2) * (a % 3 == 0 || b % 3 == 0 ? 4 : 11); }

  /** All chunks of one level. Built once, then kept. */
  static synchronized FloatBuffer mesh(int level) {
    if (cache[level] != null) return cache[level];
    float[] f = new float[CHUNKS * CHUNKS * perChunk(level) * 4 * FLOATS]; int[] at = {0};
    for (int cy = 0; cy < CHUNKS; cy++) for (int cx = 0; cx < CHUNKS; cx++) {
      for (int pass = 0; pass < 2; pass++) for (int j = cy * 3; j < cy * 3 + 3; j++) for (int i = cx * 3; i < cx * 3 + 3; i++) {
        if ((j % 3 == 0) == (pass == 0)) street(f, at, i, j, i + 1, j, PIECES[level], pass == 0 ? 0 : noise(i, j, 3) * 7);
        if ((i % 3 == 0) == (pass == 0)) street(f, at, i, j, i, j + 1, PIECES[level], pass == 0 ? 0 : noise(i, j, 4) * 7);
      }
      for (int j = cy * 3; j < cy * 3 + 3; j++) for (int i = cx * 3; i < cx * 3 + 3; i++) block(f, at, i, j, HOUSES[level]);
    }
    if (at[0] != f.length) throw new IllegalStateException("map size " + at[0] + " of " + f.length);
    return cache[level] = buffer(f);
  }
  static FloatBuffer buffer(float[] f) { FloatBuffer b = ByteBuffer.allocateDirect(f.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); b.put(f); ((Buffer) b).position(0); return b; }

  private static void street(float[] f, int[] at, int i, int j, int k, int l, int pieces, float bow) {
    float ax = nodeX(i, j), ay = nodeY(i, j), bx = nodeX(k, l), by = nodeY(k, l), px = ax, py = ay, nx = -(by - ay) / B, ny = (bx - ax) / B;
    for (int s = 1; s <= pieces; s++) {
      float t = s / (float) pieces, o = s == pieces ? 0 : (float) Math.sin(t * Math.PI) * bow, x = ax + (bx - ax) * t + nx * o, y = ay + (by - ay) * t + ny * o;
      line(f, at, px, py, x, y); px = x; py = y;
    }
  }
  /** House outlines inside a block: one large one, or six of the eight places on a 4 by 2 grid. */
  private static void block(float[] f, int[] at, int i, int j, int count) {
    int across = count == 1 ? 1 : 4, down = count == 1 ? 1 : 2, skip = count > 1 ? (int) ((noise(i, j, 5) + 1) * 1.99f) : -9;
    for (int n = 0; n < across * down && count > 0; n++) {
      if (n == skip || n == skip + 4) continue;
      float wide = .70f / across, high = .70f / down, u = .15f + wide * (n % across) + wide * .1f, v = .15f + high * (n / across) + high * (.1f + .06f * (noise(i * 8 + n, j, 6) + 1));
      float u2 = u + wide * .8f, v2 = v + high * (.55f + .12f * (noise(i * 8 + n, j, 7) + 1));
      float ax = in(i, j, u, v, true), ay = in(i, j, u, v, false), bx = in(i, j, u2, v, true), by = in(i, j, u2, v, false), cx = in(i, j, u2, v2, true), cy = in(i, j, u2, v2, false), dx = in(i, j, u, v2, true), dy = in(i, j, u, v2, false);
      line(f, at, ax, ay, bx, by); line(f, at, bx, by, cx, cy); line(f, at, cx, cy, dx, dy); line(f, at, dx, dy, ax, ay);
    }
  }
  private static float in(int i, int j, float u, float v, boolean x) {
    float a = x ? nodeX(i, j) : nodeY(i, j), b = x ? nodeX(i + 1, j) : nodeY(i + 1, j), c = x ? nodeX(i, j + 1) : nodeY(i, j + 1), d = x ? nodeX(i + 1, j + 1) : nodeY(i + 1, j + 1);
    return (a * (1 - u) + b * u) * (1 - v) + (c * (1 - u) + d * u) * v;
  }
  /** One line as four corners. The graphics chip widens it and rounds its ends. */
  static void line(float[] f, int[] at, float ax, float ay, float bx, float by) {
    float dx = bx - ax, dy = by - ay, len = (float) Math.sqrt(dx * dx + dy * dy); if (len > 0) { dx /= len; dy /= len; } else dx = 1;
    for (int k = 0; k < 4; k++) {
      boolean end = k >= 2; int p = at[0]; at[0] += FLOATS;
      f[p] = end ? bx : ax; f[p + 1] = end ? by : ay; f[p + 2] = end ? len : 0; f[p + 3] = len; f[p + 4] = dx; f[p + 5] = dy; f[p + 6] = (k & 1) == 0 ? -1 : 1; f[p + 7] = end ? 1 : -1;
    }
  }

  /** The drive: place, direction and speed every STEP units along a closed loop on the main roads. */
  static final class Route {
    static final float STEP = 4; /** Drawn in longer pieces than it is driven. */ static final int PIECE = 4;
    /** Corners of the loop, as main road numbers (0 to 7) across and down. */
    private static final int[] LOOP = {1, 0, 1, 2, 2, 2, 2, 1, 5, 1, 5, 3, 7, 3, 7, 6, 4, 6, 4, 5, 2, 5, 2, 7, 0, 7, 0, 0};
    final int count; final float[] x, y, turn, speed; final FloatBuffer lines;
    Route() {
      float[] rx = new float[8000], ry = new float[8000]; int n = 0, corners = LOOP.length / 2; float left = 0;
      for (int c = 0; c < corners; c++) {
        int next = (c + 1) % corners, i = LOOP[c * 2] * 3, j = LOOP[c * 2 + 1] * 3, k = LOOP[next * 2] * 3, l = LOOP[next * 2 + 1] * 3, si = Integer.signum(k - i), sj = Integer.signum(l - j);
        for (; i != k || j != l; i += si, j += sj) {
          float ax = nodeX(i, j), ay = nodeY(i, j), dx = nodeX(i + si, j + sj) - ax, dy = nodeY(i + si, j + sj) - ay, len = (float) Math.sqrt(dx * dx + dy * dy);
          for (; left < len; left += STEP) { rx[n] = ax + dx * left / len; ry[n++] = ay + dy * left / len; }
          left -= len;
        }
      }
      count = n; x = smooth(rx, n, 5); y = smooth(ry, n, 5);
      float[] h = new float[n], v = new float[n]; float before = 0;
      for (int i = 0; i < n; i++) {
        int a = Math.floorMod(i - 6, n), b = (i + 6) % n; float t = (float) Math.atan2(y[b] - y[a], x[b] - x[a]);
        if (i > 0) { while (t - before > Math.PI) t -= 2 * Math.PI; while (t - before < -Math.PI) t += 2 * Math.PI; }
        h[i] = before = t;
      }
      // The loop ends a whole turn or so from where it began. Take that out, smooth, and put it back.
      float whole = Math.round((h[n - 1] - h[0]) / (2 * Math.PI)) * (float) (2 * Math.PI);
      for (int i = 0; i < n; i++) h[i] -= whole * i / n;
      h = smooth(h, n, 14); turn = new float[n + 1];
      for (int i = 0; i < n; i++) turn[i] = h[i] + whole * i / n;
      turn[n] = turn[0] + whole;
      for (int i = 0; i < n; i++) { float bend = 0; for (int k = 0; k < 24; k++) bend = Math.max(bend, Math.abs(h[(i + k + 1) % n] - h[(i + k) % n])); v[i] = Math.max(55, 130 - bend * 1500); }
      speed = smooth(v, n, 12);
      int pieces = n * 2 / PIECE; float[] f = new float[pieces * 4 * FLOATS]; int[] at = {0}; // two laps, so the line ahead never runs out
      for (int i = 0; i < pieces; i++) { int a = i * PIECE % n, b = (a + PIECE) % n; line(f, at, x[a], y[a], x[b], y[b]); }
      lines = buffer(f);
    }
    private static float[] smooth(float[] a, int n, int r) {
      float[] in = a;
      for (int pass = 0; pass < 2; pass++) { float[] o = new float[n]; for (int i = 0; i < n; i++) { float s = 0; for (int k = -r; k <= r; k++) s += in[Math.floorMod(i + k, n)]; o[i] = s / (2 * r + 1); } in = o; }
      return in;
    }
  }
}
