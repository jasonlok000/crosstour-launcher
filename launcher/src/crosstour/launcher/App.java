package crosstour.launcher;
import android.app.Application;
import android.os.*;
/** Installs the crash handler first, then notes once a minute that we are alive. */
public final class App extends Application {
  private Handler io;
  @Override public void onCreate() {
    super.onCreate();
    Safety.install(this);
    HandlerThread t = new HandlerThread("notes", android.os.Process.THREAD_PRIORITY_BACKGROUND); t.start();
    io = new Handler(t.getLooper());
    HomeLog.init(this); Flip.begin(this); RemoteService.resume(this); CarData.resume(this);
    io.postDelayed(this::tick, 60_000);
  }
  private void tick() { HomeLog.beat(this); Flip.hold(this); io.postDelayed(this::tick, 60_000); }
  /** For small disk work that must not hold up the screen. */
  void later(Runnable r) { io.post(r); }
}
