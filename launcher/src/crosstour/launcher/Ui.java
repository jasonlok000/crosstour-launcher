package crosstour.launcher;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
/** Shared look. Sizes are in dp, and text ignores the system's text size so nothing gets cut off. */
final class Ui {
  static final int BLACK = 0xFF000000, CARD = 0xFF101012, GREY = 0xFF24242A, RED = 0xFFC8141F, WHITE = 0xFFF4F4F6, DIM = 0xFFB4B4BC;
  private Ui() { }
  static int px(Context c, float dp) { return Math.round(dp * c.getResources().getDisplayMetrics().density); }
  static LinearLayout column(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
  static void size(TextView t, float dp) { t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(t.getContext(), dp)); }
  static TextView text(Context c, String s, float dp, int color) { TextView t = new TextView(c); t.setText(s); t.setTextColor(color); size(t, dp); return t; }
  static TextView clock(Context c, float dp) { return time(c, dp, "HH:mm", "h:mm", WHITE); }
  static TextView date(Context c, float dp) { return time(c, dp, "EEE d MMM", "EEE d MMM", DIM); }
  private static TextView time(Context c, float dp, String h24, String h12, int color) {
    TextClock t = new TextClock(c); t.setFormat24Hour(h24); t.setFormat12Hour(h12); t.setTextColor(color); size(t, dp); t.setIncludeFontPadding(false); t.setSingleLine(); return t;
  }
  static TextView button(Context c, String s, boolean red, View.OnClickListener k) {
    TextView b = text(c, s, 28, WHITE); b.setGravity(Gravity.CENTER); b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    GradientDrawable g = new GradientDrawable(); g.setColor(red ? RED : GREY); g.setCornerRadius(px(c, 14));
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), g, null)); b.setMinHeight(px(c, 76)); b.setPadding(px(c, 12), px(c, 6), px(c, 12), px(c, 6));
    b.setClickable(true); b.setFocusable(true); b.setOnClickListener(k); return b;
  }
  /** Android's own pop-up text is too small to read in a car. */
  static void toast(Context c, String s) {
    TextView t = text(c, s, 26, WHITE); GradientDrawable g = new GradientDrawable(); g.setColor(0xFF3A3A42); g.setStroke(px(c, 2), RED); g.setCornerRadius(px(c, 14)); t.setBackground(g); int p = px(c, 24); t.setPadding(p, p, p, p);
    Toast o = new Toast(c); o.setView(t); o.setDuration(Toast.LENGTH_LONG); o.setGravity(Gravity.CENTER, 0, 0); o.show();
  }
  static LinearLayout.LayoutParams wide(Context c, float high, float below) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, px(c, high)); p.bottomMargin = px(c, below); return p; }
  /** Equal share of a row, full height, with a small gap around it. */
  static LinearLayout.LayoutParams share(Context c) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1); int m = px(c, 6); p.setMargins(m, m, m, m); return p; }
}
