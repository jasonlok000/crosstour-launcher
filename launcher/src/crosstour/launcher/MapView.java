package crosstour.launcher;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.opengl.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
/**
 * Our own map, drawn by the graphics chip on its own thread. A frame starts at each screen refresh the thread is ready
 * for, so a refresh it misses shows up as a longer gap between frames. Nothing is allocated per frame.
 */
final class MapView extends SurfaceView implements SurfaceHolder.Callback {
  interface Listener { void mapFailed(String why); void testProgress(int part, int secondsLeft); void testDone(String summary, String details); void testStopped(); }
  private static final int[] ABOUT = {500, 2000, 8000}; private static final int WARM_UP = 2, MEASURE = 20;
  /** Units of the invented town that fit across the map, and route pieces drawn in front of the car. */
  private static final float ACROSS = 1400; private static final int AHEAD = 120;
  private static City.Route route; private static float driven;
  private final Listener listener; private final Handler ui = new Handler(Looper.getMainLooper());
  private boolean active, wantTest; private int wide, high; private Loop loop;

  MapView(Context c, Listener l) { super(c); listener = l; getHolder().setFormat(android.graphics.PixelFormat.RGBX_8888); getHolder().addCallback(this); }
  void setActive(boolean on) { active = on; update(); }
  boolean testing() { return wantTest; }
  void startTest() { wantTest = true; if (loop != null) loop.post(loop::beginTest); }
  @Override public void surfaceCreated(SurfaceHolder s) { }
  @Override public void surfaceChanged(SurfaceHolder s, int format, int w, int h) {
    if (loop != null && (w != wide || h != high)) { Loop l = loop; l.post(() -> l.size(w, h)); }
    wide = w; high = h; update();
  }
  @Override public void surfaceDestroyed(SurfaceHolder s) { wide = high = 0; update(); }
  private void update() {
    boolean want = active && wide > 0 && high > 0;
    if (want && loop == null) { loop = new Loop(getHolder().getSurface(), wide, high, wantTest, getDisplay() == null ? 60 : getDisplay().getRefreshRate()); loop.begin(); }
    else if (!want && loop != null) { Loop l = loop; loop = null; if (wantTest) { wantTest = false; listener.testStopped(); } l.end(); }
  }

  private final class Loop extends HandlerThread implements Choreographer.FrameCallback {
    private final Surface surface; private int w, h; private Handler handler; private Choreographer beat; private volatile boolean ended;
    private EGLDisplay d = EGL14.EGL_NO_DISPLAY; private EGLContext x = EGL14.EGL_NO_CONTEXT; private EGLSurface s = EGL14.EGL_NO_SURFACE;
    private int uTurn, uOrigin, uCentre, uView, uHalf, uColor; private final int[] vbo = new int[3]; // town, route, car
    private int level = -1, lines, seenCount; private long last; private float sin, cos, carX, carY, zoom;
    private static final int ALL = City.CHUNKS * City.CHUNKS; private final int[] seen = new int[ALL]; private final float[] shiftX = new float[ALL], shiftY = new float[ALL];
    private final double refresh; private boolean testing, measuring; private int part, frames, saidSeconds; private long partStart, work, lineSum, allocated;
    private final long[] gaps = new long[MEASURE * 250]; private final StringBuilder details = new StringBuilder(), summary = new StringBuilder();

    Loop(Surface surface, int w, int h, boolean test, double refresh) { super("map", android.os.Process.THREAD_PRIORITY_DISPLAY); this.surface = surface; this.w = w; this.h = h; testing = test; this.refresh = refresh; }
    void begin() { start(); handler = new Handler(getLooper()); handler.post(this::prepare); }
    void post(Runnable r) { handler.post(() -> { if (!ended) r.run(); }); }
    /** Waits until the thread has let go of the surface, as Android requires. */
    void end() {
      ended = true; CountDownLatch done = new CountDownLatch(1);
      handler.post(() -> { if (beat != null) beat.removeFrameCallback(this); release(); done.countDown(); quit(); });
      try { done.await(3, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
    }
    private void fail(String why) { if (ended) return; ended = true; release(); ui.post(() -> { if (loop == this) { wantTest = false; loop = null; listener.mapFailed(why); } }); quit(); }
    void size(int a, int b) { w = a; h = b; GLES20.glViewport(0, 0, w, h); }

    private void prepare() {
      if (ended) return;
      try { openGraphics(); if (route == null) route = new City.Route(); compile(); load(1); if (testing) beginTest(); beat = Choreographer.getInstance(); beat.postFrameCallback(this); }
      catch (RuntimeException e) { fail("The map could not start: " + e.getMessage()); }
    }
    private void openGraphics() {
      int[] v = new int[2], n = new int[1]; EGLConfig[] g = new EGLConfig[1];
      d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
      if (!EGL14.eglInitialize(d, v, 0, v, 1)) throw new IllegalStateException("graphics did not start, " + error());
      if (!EGL14.eglChooseConfig(d, new int[]{EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE}, 0, g, 0, 1, n, 0) || n[0] == 0) throw new IllegalStateException("no matching graphics mode, " + error());
      x = EGL14.eglCreateContext(d, g[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
      s = EGL14.eglCreateWindowSurface(d, g[0], surface, new int[]{EGL14.EGL_NONE}, 0);
      if (s == null || s == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(d, s, s, x)) throw new IllegalStateException("graphics surface failed, " + error());
      EGL14.eglSwapInterval(d, 1);
    }
    private String error() { return "code 0x" + Integer.toHexString(EGL14.eglGetError()); }
    private void release() {
      if (d == EGL14.EGL_NO_DISPLAY) return;
      EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
      if (s != null && s != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(d, s);
      if (x != null && x != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(d, x);
      EGL14.eglReleaseThread(); d = EGL14.EGL_NO_DISPLAY; s = EGL14.EGL_NO_SURFACE; x = EGL14.EGL_NO_CONTEXT;
    }
    /** turn() rotates a town direction so that the way the car faces points up the screen. */
    private static final String VERTEX =
        "attribute vec4 a; attribute vec4 b; uniform vec4 uTurn; uniform vec2 uOrigin; uniform vec2 uCentre; uniform vec2 uView; uniform float uHalf; varying vec3 v;\n"
        + "vec2 turn(vec2 p) { return vec2(p.y * uTurn.x - p.x * uTurn.y, -p.x * uTurn.x - p.y * uTurn.y); }\n"
        + "void main() { float r = uHalf + 1.0; vec2 along = turn(b.xy); vec2 across = vec2(-along.y, along.x);\n"
        + " vec2 p = uCentre + turn(a.xy - uOrigin) * uTurn.z + along * b.w * r + across * b.z * r;\n"
        + " v = vec3(a.z * uTurn.z + b.w * r, b.z * r, a.w * uTurn.z); gl_Position = vec4(p.x / uView.x * 2.0 - 1.0, 1.0 - p.y / uView.y * 2.0, 0.0, 1.0); }";
    private static final String FRAGMENT =
        "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"
        + "uniform float uHalf; uniform vec4 uColor; varying vec3 v;\n"
        + "void main() { float past = max(max(-v.x, v.x - v.z), 0.0); gl_FragColor = uColor * clamp(uHalf + 0.5 - length(vec2(past, v.y)), 0.0, 1.0); }";
    private int shader(int type, String code) {
      int k = GLES20.glCreateShader(type); GLES20.glShaderSource(k, code); GLES20.glCompileShader(k); int[] ok = new int[1]; GLES20.glGetShaderiv(k, GLES20.GL_COMPILE_STATUS, ok, 0);
      if (ok[0] == 0) throw new IllegalStateException("the graphics chip refused the drawing code: " + GLES20.glGetShaderInfoLog(k)); return k;
    }
    private void compile() {
      int p = GLES20.glCreateProgram(); GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, VERTEX)); GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
      GLES20.glBindAttribLocation(p, 0, "a"); GLES20.glBindAttribLocation(p, 1, "b"); GLES20.glLinkProgram(p); int[] ok = new int[1]; GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
      if (ok[0] == 0) throw new IllegalStateException("the graphics chip refused the drawing code: " + GLES20.glGetProgramInfoLog(p));
      GLES20.glUseProgram(p); GLES20.glEnableVertexAttribArray(0); GLES20.glEnableVertexAttribArray(1);
      uTurn = GLES20.glGetUniformLocation(p, "uTurn"); uOrigin = GLES20.glGetUniformLocation(p, "uOrigin"); uCentre = GLES20.glGetUniformLocation(p, "uCentre"); uView = GLES20.glGetUniformLocation(p, "uView"); uHalf = GLES20.glGetUniformLocation(p, "uHalf"); uColor = GLES20.glGetUniformLocation(p, "uColor");
      GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glClearColor(.035f, .035f, .042f, 1); GLES20.glViewport(0, 0, w, h);
      int most = AHEAD; for (int i = 0; i < 3; i++) most = Math.max(most, City.perChunk(i));
      ShortBuffer q = ByteBuffer.allocateDirect(most * 12).order(ByteOrder.nativeOrder()).asShortBuffer();
      for (int i = 0; i < most; i++) { int k = i * 4; q.put((short) k).put((short) (k + 1)).put((short) (k + 2)).put((short) (k + 2)).put((short) (k + 1)).put((short) (k + 3)); }
      ((Buffer) q).position(0);
      int[] ib = new int[1]; GLES20.glGenBuffers(1, ib, 0); GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ib[0]); GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, most * 12, q, GLES20.GL_STATIC_DRAW);
      GLES20.glGenBuffers(3, vbo, 0); upload(1, route.lines);
      float[] car = new float[3 * 4 * City.FLOATS]; int[] at = {0}; City.line(car, at, 0, 0, 0, 0); City.line(car, at, 0, -9, -8, 8); City.line(car, at, 0, -9, 8, 8); upload(2, City.buffer(car));
    }
    private void upload(int k, FloatBuffer f) {
      GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[k]); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, f.capacity() * 4, f, GLES20.GL_STATIC_DRAW);
      int e = GLES20.glGetError(); if (e != 0) throw new IllegalStateException("graphics memory error 0x" + Integer.toHexString(e));
    }
    private void load(int k) { if (level != k) { upload(0, City.mesh(k)); level = k; } }

    @Override public void doFrame(long now) {
      if (ended) return;
      try {
        long gap = last == 0 ? 0 : now - last; last = now;
        long began = System.nanoTime(); move(Math.min(gap / 1e9f, .1f)); draw(); long spent = System.nanoTime() - began;
        if (!EGL14.eglSwapBuffers(d, s)) { fail("The map stopped, graphics " + error() + ". Open an app and come back to restart it."); return; }
        if (testing) measure(now, gap, spent);
        beat.postFrameCallback(this);
      } catch (RuntimeException e) { fail("The map stopped: " + e.getMessage()); }
    }
    private void move(float dt) {
      City.Route r = route; float length = r.count * City.Route.STEP; int i = Math.min((int) (driven / City.Route.STEP), r.count - 1);
      driven += r.speed[i] * dt; if (driven >= length) driven -= length;
      float at = driven / City.Route.STEP; i = Math.min((int) at, r.count - 1); float t = at - i; int j = i + 1 == r.count ? 0 : i + 1;
      carX = r.x[i] + (r.x[j] - r.x[i]) * t; carY = r.y[i] + (r.y[j] - r.y[i]) * t;
      double a = r.turn[i] + (r.turn[i + 1] - r.turn[i]) * t; cos = (float) Math.cos(a); sin = (float) Math.sin(a);
    }
    private void draw() {
      GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); zoom = w / ACROSS; float cx = w * .5f, cy = h * .70f, margin = 205 * zoom, step = City.SIZE / (float) City.CHUNKS; lines = seenCount = 0;
      GLES20.glUniform2f(uView, w, h); GLES20.glUniform2f(uCentre, cx, cy); GLES20.glUniform4f(uTurn, cos, sin, zoom, 0);
      for (int k = 0; k < ALL; k++) {
        float mx = (k % City.CHUNKS + .5f) * step, my = (k / City.CHUNKS + .5f) * step, ox = 0, oy = 0; // use the copy of this chunk nearest the car
        if (mx - carX > City.SIZE / 2f) ox = -City.SIZE; else if (mx - carX < -City.SIZE / 2f) ox = City.SIZE;
        if (my - carY > City.SIZE / 2f) oy = -City.SIZE; else if (my - carY < -City.SIZE / 2f) oy = City.SIZE;
        float dx = mx + ox - carX, dy = my + oy - carY, px = cx + (dy * cos - dx * sin) * zoom, py = cy - (dx * cos + dy * sin) * zoom;
        if (px > -margin && px < w + margin && py > -margin && py < h + margin) { seen[seenCount] = k; shiftX[seenCount] = carX - ox; shiftY[seenCount++] = carY - oy; }
      }
      int main = City.main(level), small = City.small(level), houses = City.houses(level);
      GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[0]);
      if (houses > 0) { pen(.8f * zoom, .24f, .24f, .28f); chunks(main + small, houses); }
      pen(2.6f * zoom, .30f, .30f, .34f); chunks(main, small);
      pen(5.5f * zoom, .46f, .46f, .51f); chunks(0, main);
      GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[1]); GLES20.glUniform2f(uOrigin, carX, carY); int from = Math.min((int) (driven / City.Route.STEP), route.count - 1) / City.Route.PIECE;
      pen(9 * zoom, .13f, .01f, .02f); quads(from, AHEAD); pen(6 * zoom, .90f, .11f, .15f); quads(from, AHEAD); lines += AHEAD;
      GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[2]); GLES20.glUniform4f(uTurn, 0, -1, zoom * 1.25f, 0); GLES20.glUniform2f(uOrigin, 0, 0);
      pen(29 * zoom, 0, 0, 0); quads(0, 1); pen(26 * zoom, .96f, .96f, .97f); quads(0, 1); pen(4 * zoom, .78f, .08f, .12f); quads(1, 2);
    }
    private void pen(float half, float r, float g, float b) { GLES20.glUniform1f(uHalf, half); GLES20.glUniform4f(uColor, r, g, b, 1); }
    private void chunks(int first, int count) { int per = City.perChunk(level); for (int i = 0; i < seenCount; i++) { GLES20.glUniform2f(uOrigin, shiftX[i], shiftY[i]); quads(seen[i] * per + first, count); } lines += seenCount * count; }
    private void quads(int first, int count) { int at = first * 4 * City.BYTES; GLES20.glVertexAttribPointer(0, 4, GLES20.GL_FLOAT, false, City.BYTES, at); GLES20.glVertexAttribPointer(1, 4, GLES20.GL_FLOAT, false, City.BYTES, at + 16); GLES20.glDrawElements(GLES20.GL_TRIANGLES, count * 6, GLES20.GL_UNSIGNED_SHORT, 0); }

    void beginTest() { testing = true; details.setLength(0); summary.setLength(0); part = 0; startPart(); }
    /** Every part drives the same stretch, so the three can be compared. */
    private void startPart() { load(part); driven = 0; measuring = false; partStart = 0; saidSeconds = -1; }
    private void measure(long now, long gap, long spent) {
      if (partStart == 0) { partStart = now; return; }
      long limit = (measuring ? MEASURE : WARM_UP) * 1_000_000_000L, passed = now - partStart;
      if (measuring && frames < gaps.length) { gaps[frames++] = gap; work += spent; lineSum += lines; }
      if (passed >= limit) {
        if (!measuring) { measuring = true; partStart = now; frames = 0; work = lineSum = 0; if (debug()) allocated = bytes(); return; }
        finishPart();
        if (++part < 3) { startPart(); return; }
        testing = false; load(1); String a = summary.toString().trim(), b = details.toString().trim();
        ui.post(() -> { if (loop == this) { wantTest = false; listener.testDone(a, b); } }); return;
      }
      int left = (int) ((limit - passed) / 1_000_000_000L) + 1 + (measuring ? 0 : MEASURE);
      if (left != saidSeconds) { saidSeconds = left; int p = part + 1; ui.post(() -> { if (loop == this && wantTest) listener.testProgress(p, left); }); }
    }
    private void finishPart() {
      if (debug()) Log.i("crosstour-test", "part " + part + ": " + frames + " frames, whole app allocated " + (bytes() - allocated) + " bytes");
      if (frames < 2) throw new IllegalStateException("only " + frames + " frames were drawn in the test");
      long total = 0, slow = 0; int dropped = 0, worst = Math.max(1, frames / 100); double period = 1e9 / refresh;
      for (int i = 0; i < frames; i++) { total += gaps[i]; dropped += Math.max(0, (int) Math.round(gaps[i] / period) - 1); }
      Arrays.sort(gaps, 0, frames); for (int i = frames - worst; i < frames; i++) slow += gaps[i];
      double fps = frames * 1e9 / total, slowMs = slow / 1e6 / worst;
      summary.append(String.format(Locale.US, "Map %,d: %.0f fps, %d dropped\n", ABOUT[part], fps, dropped));
      details.append(String.format(Locale.US, "About %,d lines (%,d drawn): %.1f frames per second\n  Slowest 1%%: %.1f ms a frame (%.1f per second)\n  Dropped: %d of %d frames in %.0f seconds\n  Processor time to prepare a frame: %.1f ms\n\n",
          ABOUT[part], lineSum / frames, fps, slowMs, 1000 / slowMs, dropped, frames + dropped, total / 1e9, work / 1e6 / frames));
      if (part == 2) details.append(String.format(Locale.US, "Screen refresh: %.1f per second. Map size: %d x %d.", refresh, w, h));
    }
    private boolean debug() { return (getContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0; }
    private long bytes() { try { return Long.parseLong(Debug.getRuntimeStat("art.gc.bytes-allocated")); } catch (RuntimeException e) { return 0; } }
  }
}
