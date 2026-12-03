package dev.voidwager.upright;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/** The alarm list, plus a checklist of anything on the phone that would stop an alarm from getting through. */
public class MainActivity extends Activity {
    private static final int REQ_NOTIFY = 1, REQ_CAMERA = 2;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (BuildConfig.DEBUG) debugHook(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (BuildConfig.DEBUG) debugHook(i);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        render();
    }

    private void render() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = Ui.col(this);
        sv.addView(col);
        Ui.insets(sv, Ui.dp(this, 20));
        List<Alarm> alarms = Store.alarms(this);

        LinearLayout head = Ui.row(this);
        TextView title = Ui.text(this, "Upright", 30, Ui.INK);
        title.setTypeface(Ui.weight(700));
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        Button spots = Ui.button(this, "Scan spots", false);
        spots.setTextSize(14);
        spots.setOnClickListener(v -> startActivity(new Intent(this, SpotsActivity.class)));
        head.addView(spots);
        col.addView(head);
        col.addView(Ui.text(this, nextLine(alarms), 15, Ui.DIM), Ui.lp(this, -1, -2, 2));

        ringBanner(col);
        setup(col, alarms);

        for (Alarm a : alarms) col.addView(alarmCard(a), Ui.lp(this, -1, -2, 12));
        if (alarms.isEmpty()) {
            TextView empty = Ui.text(this, "No alarms yet.\n\nAdd one, then set up a scan spot: any barcode or QR "
                    + "somewhere you have to get out of bed to reach.", 16, Ui.DIM);
            empty.setPadding(0, Ui.dp(this, 40), 0, Ui.dp(this, 8));
            col.addView(empty);
        }

        Button add = Ui.button(this, "New alarm", true);
        add.setOnClickListener(v -> startActivity(new Intent(this, EditActivity.class)));
        col.addView(add, Ui.lp(this, -1, -2, 20));
        setContentView(sv);
    }

    private String nextLine(List<Alarm> alarms) {
        long now = System.currentTimeMillis(), best = Long.MAX_VALUE;
        for (Alarm a : alarms) if (a.enabled) best = Math.min(best, Scheduler.next(a, now));
        if (best == Long.MAX_VALUE) return "No alarms on.";
        return "Next: " + Ui.dayOf(best) + " " + Ui.clockAt(this, best) + " · " + Ui.until(best);
    }

    private void ringBanner(LinearLayout col) {
        Store.Ring r = Store.ring(this);
        String msg;
        switch (r.mode) {
            case Store.RINGING:
            case Store.CHECK:
                msg = "An alarm is ringing.";
                break;
            case Store.SNOOZED:
                msg = "Snoozed. Rings again at " + Ui.clockAt(this, r.at) + ".";
                break;
            case Store.AWAIT:
                msg = "Awake check at " + Ui.clockAt(this, r.at) + ".";
                break;
            default:
                return;
        }
        LinearLayout card = Ui.card(this);
        card.setBackground(Ui.outline(this, Ui.ACCENT, 18));
        card.addView(Ui.text(this, msg, 16, Ui.INK));
        if (Store.RINGING.equals(r.mode) || Store.CHECK.equals(r.mode)) {
            Button open = Ui.button(this, "Open it", true);
            open.setOnClickListener(v -> startActivity(new Intent(this, RingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            card.addView(open, Ui.lp(this, -1, -2, 10));
        }
        col.addView(card, Ui.lp(this, -1, -2, 16));
    }

    /** One row per thing that would stop an alarm from getting through. Hidden when all is well. */
    private void setup(LinearLayout col, List<Alarm> alarms) {
        LinearLayout card = Ui.card(this);
        TextView head = Ui.text(this, "Before you rely on it", 17, Ui.INK);
        head.setTypeface(Ui.weight(600));
        card.addView(head);
        int issues = 0;
        boolean needSpot = false;
        for (Alarm a : alarms) if (a.enabled && a.needsSpot()) needSpot = true;

        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            issue(card, "Notifications are off", "The alarm screen comes up through a notification.", "Allow",
                    () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY));
            issues++;
        }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (android.os.Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            issue(card, "Full-screen alarms are off", "Without this the alarm only shows as a small banner.", "Turn on",
                    () -> open(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + getPackageName()))));
            issues++;
        }
        if (!getSystemService(AlarmManager.class).canScheduleExactAlarms()) {
            issue(card, "Exact alarms are off", "Alarms could ring minutes late.", "Turn on",
                    () -> open(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName()))));
            issues++;
        }
        if (needSpot && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            issue(card, "Camera is off", "Needed to scan your spot. Without it you get extra puzzles instead.", "Allow",
                    () -> requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA));
            issues++;
        }
        if (needSpot && Store.spots(this).isEmpty()) {
            issue(card, "No scan spot yet", "Your alarms stop with a scan. Any barcode in the bathroom will do.", "Add",
                    () -> startActivity(new Intent(this, SpotsActivity.class)));
            issues++;
        }
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) {
            issue(card, "Battery saver can get in the way", "Let Upright run unrestricted so nothing delays it.", "Allow",
                    () -> open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
            issues++;
        }
        if (issues > 0) col.addView(card, Ui.lp(this, -1, -2, 16));
    }

    private void issue(LinearLayout card, String what, String why, String action, Runnable fix) {
        LinearLayout row = Ui.row(this);
        LinearLayout text = Ui.col(this);
        TextView w = Ui.text(this, what, 15, Ui.INK);
        w.setTypeface(Ui.weight(600));
        text.addView(w);
        text.addView(Ui.text(this, why, 13, Ui.DIM));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        Button b = Ui.button(this, action, true);
        b.setTextSize(14);
        b.setOnClickListener(v -> fix.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = Ui.dp(this, 12);
        row.addView(b, p);
        card.addView(row, Ui.lp(this, -1, -2, 14));
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }

    private LinearLayout alarmCard(Alarm a) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.row(this);
        LinearLayout info = Ui.col(this);
        TextView t = Ui.text(this, Ui.clock(this, a.hour, a.minute), 40, a.enabled ? Ui.INK : Ui.DIM);
        t.setTypeface(Ui.weight(300));
        info.addView(t);
        String days = Ui.days(a.days) + (a.label.isEmpty() ? "" : "  ·  " + a.label);
        info.addView(Ui.text(this, days, 14, Ui.DIM));
        TextView m = Ui.text(this, Alarm.METHOD_NAMES[a.method] + " · " + Alarm.LEVEL_NAMES[a.level], 13,
                a.enabled ? Ui.ACCENT : Ui.DIM);
        m.setPadding(0, Ui.dp(this, 4), 0, 0);
        info.addView(m);
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

        Switch s = new Switch(this);
        Ui.tint(s);
        s.setChecked(a.enabled);
        s.setOnCheckedChangeListener((v, on) -> {
            a.enabled = on;
            Store.put(this, a);
            Scheduler.schedule(this, a);
            if (on) Toast.makeText(this, "Rings " + Ui.until(Scheduler.next(a, System.currentTimeMillis())), Toast.LENGTH_SHORT).show();
            render();
        });
        row.addView(s);
        card.addView(row);
        card.setOnClickListener(v -> startActivity(new Intent(this, EditActivity.class).putExtra("id", a.id)));
        return card;
    }

    /**
     * Debug builds only, for testing on the emulator over adb:
     * am start -n dev.voidwager.upright/.MainActivity --ei debug_ring_in 8 --ei debug_method 2 --ei debug_kind 0
     * optional: --es debug_spot CODE (adds a scan spot with that code), --ei debug_level 1
     */
    private void debugHook(Intent i) {
        int secs = i.getIntExtra("debug_ring_in", -1);
        if (secs < 0) return;
        i.removeExtra("debug_ring_in");
        Alarm a = null;
        for (Alarm x : Store.alarms(this)) if ("Debug".equals(x.label)) a = x;
        if (a == null) {
            a = new Alarm();
            a.label = "Debug";
            a.enabled = false;
        }
        a.method = i.getIntExtra("debug_method", Alarm.METHOD_PUZZLE);
        a.level = i.getIntExtra("debug_level", 1);
        Store.put(this, a);
        Store.prefs(this).edit().putInt("debug.kind", i.getIntExtra("debug_kind", -1)).commit();
        String code = i.getStringExtra("debug_spot");
        if (code != null) {
            List<Spot> spots = Store.spots(this);
            if (Scanner.match(spots, code) == null) {
                Spot s = new Spot();
                s.id = "debug";
                s.name = "Debug spot";
                s.code = code;
                spots.add(s);
                Store.saveSpots(this, spots);
            }
        }
        // A real ring (not a test) so the awake check runs too.
        Scheduler.snooze(this, a.id, 0, 0, false, System.currentTimeMillis() + secs * 1000L);
        Toast.makeText(this, "Debug ring in " + secs + " s", Toast.LENGTH_SHORT).show();
        android.util.Log.d("Upright", "debug ring scheduled for alarm " + a.id + " in " + secs + " s");
    }
}
