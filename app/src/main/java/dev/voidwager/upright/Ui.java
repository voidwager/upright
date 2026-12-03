package dev.voidwager.upright;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;

/** Colours, type and small view builders shared by every screen. Night navy with a sunrise accent. */
final class Ui {
    static final int BG = 0xFF0D1020, CARD = 0xFF171B2E, CARD2 = 0xFF232842, LINE = 0xFF2E3452,
            INK = 0xFFEEF0F8, DIM = 0xFF8C92AB, ACCENT = 0xFFFFB14A, BAD = 0xFFFF6B6B, GOOD = 0xFF5FD49A;
    static final String[] DAY_SHORT = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
    static final String[] DAY_LETTER = {"M", "T", "W", "T", "F", "S", "S"};

    private Ui() {}

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static Typeface weight(int w) { return Typeface.create(Typeface.SANS_SERIF, w, false); }

    static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    /** Section heading on a settings screen: more space above than below. */
    static TextView caption(Context c, String s) {
        TextView t = text(c, s, 15, 0xFFC9CDE0);
        t.setTypeface(weight(600));
        t.setPadding(0, dp(c, 26), 0, dp(c, 10));
        return t;
    }

    /** A low-key action that shouldn't compete with the main one. */
    static Button quiet(Context c, String label) {
        Button b = button(c, label, false);
        b.setBackground(null);
        b.setTextColor(DIM);
        b.setTypeface(weight(500));
        return b;
    }

    static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static GradientDrawable round(Context c, int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, r));
        return g;
    }

    static GradientDrawable outline(Context c, int color, float r) {
        GradientDrawable g = round(c, CARD2, r);
        g.setStroke(dp(c, 3), color);
        return g;
    }

    static Button button(Context c, String label, boolean primary) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(weight(600));
        b.setTextColor(primary ? BG : INK);
        b.setBackground(round(c, primary ? ACCENT : CARD2, 14));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(c, 52));
        b.setMinimumHeight(dp(c, 52));
        int p = dp(c, 14);
        b.setPadding(p, 0, p, 0);
        return b;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = col(c);
        l.setBackground(round(c, CARD, 18));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        return l;
    }

    static LinearLayout.LayoutParams lp(Context c, int w, int h, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(c, top);
        return p;
    }

    /** Fills the remaining height of a vertical LinearLayout. */
    static LinearLayout.LayoutParams fill(Context c, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, 0, 1f);
        p.topMargin = dp(c, top);
        return p;
    }

    /** Side-by-side share of a row, with a gap before every item but the first. */
    static LinearLayout.LayoutParams share(Context c, boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
        if (!first) p.leftMargin = dp(c, 10);
        return p;
    }

    /** targetSdk 36 draws edge to edge, so keep content clear of the status bar, nav bar and keyboard. */
    static void insets(View v, int pad) {
        v.setOnApplyWindowInsetsListener((view, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(pad + s.left, pad + s.top, pad + s.right, pad + s.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    static void tint(Switch s) {
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(st, new int[]{ACCENT, DIM}));
        s.setTrackTintList(new ColorStateList(st, new int[]{0x80FFB14A, LINE}));
    }

    interface Pick { void on(int i); }

    /** A row of mutually exclusive choices; the picked one fills with the accent. */
    static LinearLayout segmented(Context c, String[] items, int sel, Pick pick) {
        LinearLayout row = row(c);
        row.setBackground(round(c, CARD, 14));
        int pad = dp(c, 4);
        row.setPadding(pad, pad, pad, pad);
        TextView[] views = new TextView[items.length];
        for (int i = 0; i < items.length; i++) {
            TextView t = text(c, items[i], 15, INK);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            int v = dp(c, 11), h = dp(c, 6);
            t.setPadding(h, v, h, v);
            int idx = i;
            t.setOnClickListener(x -> {
                style(c, views, idx);
                pick.on(idx);
            });
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            views[i] = t;
        }
        style(c, views, sel);
        return row;
    }

    private static void style(Context c, TextView[] vs, int sel) {
        for (int i = 0; i < vs.length; i++) {
            boolean on = i == sel;
            vs[i].setBackground(on ? round(c, ACCENT, 11) : null);
            vs[i].setTextColor(on ? BG : INK);
            vs[i].setTypeface(weight(on ? 600 : 400));
        }
    }

    static String clock(Context c, int h, int m) {
        if (DateFormat.is24HourFormat(c)) return String.format(Locale.ROOT, "%02d:%02d", h, m);
        int hh = h % 12 == 0 ? 12 : h % 12;
        return String.format(Locale.ROOT, "%d:%02d %s", hh, m, h < 12 ? "AM" : "PM");
    }

    static String clockAt(Context c, long ms) {
        ZonedDateTime t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault());
        return clock(c, t.getHour(), t.getMinute());
    }

    static String now(Context c) {
        LocalTime t = LocalTime.now();
        return clock(c, t.getHour(), t.getMinute());
    }

    /** "Today", "Tomorrow" or a short weekday for the day an alarm lands on. */
    static String dayOf(long ms) {
        LocalDate d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate();
        LocalDate today = LocalDate.now();
        if (d.equals(today)) return "Today";
        if (d.equals(today.plusDays(1))) return "Tomorrow";
        return DAY_SHORT[d.getDayOfWeek().getValue() - 1];
    }

    static String days(int d) {
        if (d == 0) return "Once";
        if (d == 127) return "Every day";
        if (d == 31) return "Weekdays";
        if (d == 96) return "Weekends";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if ((d & (1 << i)) == 0) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(DAY_SHORT[i]);
        }
        return sb.toString();
    }

    static String until(long at) {
        long min = Math.max(0, (at - System.currentTimeMillis() + 59_999) / 60_000);
        if (min < 1) return "in under a minute";
        long hrs = min / 60, mm = min % 60;
        if (hrs == 0) return "in " + mm + " min";
        if (hrs >= 24) return "in " + hrs / 24 + " d " + hrs % 24 + " h";
        return mm == 0 ? "in " + hrs + " h" : "in " + hrs + " h " + mm + " min";
    }
}
