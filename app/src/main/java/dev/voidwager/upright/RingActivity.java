package dev.voidwager.upright;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.camera.view.PreviewView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * The ringing screen. Ways out: scan your spot, solve the puzzles, or spend a snooze.
 * Back and the volume keys do nothing here; leaving the app doesn't stop the sound.
 */
public class RingActivity extends ComponentActivity {
    private static final String TAG = "Upright";
    private static final long IDLE_MS = 20_000;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final StringBuilder typed = new StringBuilder();
    private LinearLayout stage;
    private TextView clock, sub, answer, countdown, holdBtn;
    private Scanner scanner;
    private Store.Ring ring;
    private Alarm alarm;
    private Puzzles.P cur;
    private int tier, left, extra, lastKind = -1, found;
    private boolean ducked, over, torch, gridLive, visible;
    private View[] cells;
    private boolean[] marked;
    private long holdStart;

    /** Gone quiet for 20 s while working on a puzzle: back to full volume. */
    private final Runnable idle = () -> {
        ducked = false;
        AlarmService.cmd(this, AlarmService.UNDUCK);
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            String now = Ui.now(RingActivity.this);
            if (!now.contentEquals(clock.getText())) clock.setText(now);
            if (!over) load();
            if (!over && countdown != null && ring != null && Store.CHECK.equals(ring.mode)) {
                long secs = Math.max(0, (ring.at + AlarmService.AWAKE_WINDOW_MS - System.currentTimeMillis()) / 1000);
                countdown.setText(secs + " s left");
            }
            h.postDelayed(this, 1000);
        }
    };

    private final Runnable holdTick = new Runnable() {
        @Override public void run() {
            long ms = SystemClock.uptimeMillis() - holdStart;
            if (ms >= 2000) {
                awakeOk();
                return;
            }
            holdBtn.setText(String.format(Locale.ROOT, "%.1f", (2000 - ms) / 1000f));
            h.postDelayed(this, 50);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams wa = w.getAttributes();
        wa.screenBrightness = 1f;
        w.setAttributes(wa);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { /* the only way out is through */ }
        });

        LinearLayout root = Ui.col(this);
        Ui.insets(root, Ui.dp(this, 20));
        clock = Ui.text(this, Ui.now(this), 58, Ui.INK);
        clock.setTypeface(Ui.weight(300));
        clock.setGravity(Gravity.CENTER);
        sub = Ui.text(this, "", 17, Ui.DIM);
        sub.setGravity(Gravity.CENTER);
        stage = Ui.col(this);
        root.addView(clock, new LinearLayout.LayoutParams(-1, -2));
        root.addView(sub, new LinearLayout.LayoutParams(-1, -2));
        root.addView(stage, Ui.fill(this, 8));
        setContentView(root);
        load();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (!over) load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        if (!over && ring != null) AlarmService.cmd(this, AlarmService.SHOWN);
        h.removeCallbacks(tick);
        h.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        // Left the alarm without beating it: the loud notification comes back.
        if (!over && !isFinishing()) AlarmService.cmd(this, AlarmService.HIDDEN);
    }

    @Override
    protected void onDestroy() {
        stopScanner();
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Syncs the screen with the saved ring state; does nothing if it's the ring already on screen. */
    private void load() {
        Store.Ring r = Store.ring(this);
        boolean live = Store.RINGING.equals(r.mode) || Store.CHECK.equals(r.mode);
        if (!live) {
            over = true;
            finishAndRemoveTask();
            return;
        }
        if (ring != null && ring.mode.equals(r.mode) && ring.id == r.id && ring.at == r.at) return;
        ring = r;
        alarm = Store.alarm(this, r.id);
        if (alarm == null) {
            over = true;
            AlarmService.cmd(this, AlarmService.DISMISS);
            finishAndRemoveTask();
            return;
        }
        stopScanner();
        h.removeCallbacks(idle);
        h.removeCallbacks(holdTick);
        extra = 0;
        ducked = false;
        countdown = null;
        sub.setText(alarm.label.isEmpty() ? (r.test ? "Test alarm" : "Time to get up") : alarm.label);
        tier = Math.min(3, alarm.level + r.snooze + r.bonus);
        if (visible) AlarmService.cmd(this, AlarmService.SHOWN); // a new ring arrived while on screen
        if (Store.CHECK.equals(r.mode)) showCheck();
        else if (alarm.needsSpot() && !r.qrDone) showScan();
        else if (alarm.method == Alarm.METHOD_QR) done();
        else startPuzzles(r.snooze + r.bonus > 0 ? "Harder this time." : null);
    }

    // ---- step 1: walk to the spot and scan it ----

    private void showScan() {
        List<Spot> spots = targets();
        if (spots.isEmpty()) {
            extra = 2;
            startPuzzles("No scan spot is set up, so you get 2 extra puzzles instead.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            extra = 2;
            startPuzzles("Upright can't use the camera, so you get 2 extra puzzles instead.");
            return;
        }
        stage.removeAllViews();
        TextView where = Ui.text(this, "Go to " + names(spots), 26, Ui.INK);
        where.setTypeface(Ui.weight(600));
        stage.addView(where, Ui.lp(this, -1, -2, 16));
        stage.addView(Ui.text(this, alarm.method == Alarm.METHOD_QR ? "Scan it to stop the alarm."
                : "Step 1 of 2. Scan it, then one puzzle.", 15, Ui.DIM), Ui.lp(this, -1, -2, 4));

        PreviewView pv = new PreviewView(this);
        pv.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        pv.setBackground(Ui.round(this, Ui.CARD, 22));
        pv.setClipToOutline(true);
        stage.addView(pv, Ui.fill(this, 16));

        TextView note = Ui.text(this, "Point the camera at the code.", 15, Ui.DIM);
        stage.addView(note, Ui.lp(this, -1, -2, 10));

        LinearLayout row = Ui.row(this);
        Button light = Ui.button(this, "Light", false);
        light.setOnClickListener(v -> {
            torch = !torch;
            if (scanner != null) scanner.torch(torch);
            light.setText(torch ? "Light off" : "Light");
        });
        row.addView(light, Ui.share(this, true));
        addSnooze(row);
        stage.addView(row, Ui.lp(this, -1, -2, 12));

        scanner = new Scanner();
        scanner.start(this, pv, new Scanner.Listener() {
            @Override public void onCode(String code) {
                if (Scanner.match(spots, code) != null) scanned();
                else note.setText("That's not your spot. Go to " + names(spots) + ".");
            }

            @Override public void onError(String why) {
                Log.w(TAG, "camera failed: " + why);
                stopScanner();
                extra = 2;
                startPuzzles("The camera didn't start, so you get 2 extra puzzles instead.");
            }
        });
    }

    private void scanned() {
        stopScanner();
        ring.qrDone = true;
        Store.saveRing(this, ring);
        Log.d(TAG, "spot scanned");
        if (alarm.method == Alarm.METHOD_QR) done();
        else startPuzzles("Found it. One more thing.");
    }

    private List<Spot> targets() {
        List<Spot> all = Store.spots(this);
        if (!alarm.spotId.isEmpty()) {
            for (Spot s : all) {
                if (s.id.equals(alarm.spotId)) {
                    List<Spot> one = new ArrayList<>();
                    one.add(s);
                    return one;
                }
            }
        }
        return all;
    }

    private static String names(List<Spot> spots) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < spots.size(); i++) {
            if (i > 0) sb.append(i == spots.size() - 1 ? " or " : ", ");
            sb.append(spots.get(i).name);
        }
        return sb.toString();
    }

    // ---- step 2: puzzles ----

    private void startPuzzles(String note) {
        left = (alarm.method == Alarm.METHOD_PUZZLE ? 3 : 1) + ring.snooze + ring.bonus + extra;
        nextPuzzle(note, false);
    }

    private void nextPuzzle(String flash, boolean bad) {
        int force = BuildConfig.DEBUG ? Store.prefs(this).getInt("debug.kind", -1) : -1;
        cur = Puzzles.make(rnd, tier, lastKind, force);
        lastKind = cur.kind;
        typed.setLength(0);
        gridLive = false;
        if (BuildConfig.DEBUG) Log.d(TAG, "puzzle kind=" + cur.kind + " answer " + cur.answer);

        stage.removeAllViews();
        String step = alarm.method == Alarm.METHOD_QR_PUZZLE && ring.qrDone ? "Step 2 of 2. " : "";
        TextView progress = Ui.text(this, step + left + (left == 1 ? " puzzle" : " puzzles") + " to go", 15, Ui.DIM);
        progress.setTypeface(Ui.weight(500));
        stage.addView(progress, Ui.lp(this, -1, -2, 16));
        if (flash != null) stage.addView(Ui.text(this, flash, 15, bad ? Ui.BAD : Ui.DIM), Ui.lp(this, -1, -2, 4));
        if (cur.kind == Puzzles.GRID) showGrid();
        else showNumber();
        LinearLayout row = Ui.row(this);
        addSnooze(row);
        if (row.getChildCount() > 0) stage.addView(row, Ui.lp(this, -1, -2, 18));
    }

    private void showNumber() {
        LinearLayout top = Ui.col(this);
        top.setGravity(Gravity.CENTER);
        TextView hint = Ui.text(this, cur.hint, 15, Ui.DIM);
        hint.setGravity(Gravity.CENTER);
        TextView q = Ui.text(this, cur.prompt, cur.kind == Puzzles.SEQ ? 28 : 34, Ui.INK);
        q.setTypeface(Ui.weight(500));
        q.setFontFeatureSettings("tnum");
        q.setGravity(Gravity.CENTER);
        answer = Ui.text(this, "—", 40, Ui.ACCENT);
        answer.setTypeface(Ui.weight(600));
        answer.setGravity(Gravity.CENTER);
        top.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        top.addView(q, Ui.lp(this, -1, -2, 8));
        top.addView(answer, Ui.lp(this, -1, -2, 14));
        stage.addView(top, Ui.fill(this, 0));
        stage.addView(keypad());
    }

    private LinearLayout keypad() {
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓"};
        LinearLayout pad = Ui.col(this);
        int g = Ui.dp(this, 4);
        for (int r = 0; r < 4; r++) {
            LinearLayout row = Ui.row(this);
            for (int c = 0; c < 3; c++) {
                String k = keys[r * 3 + c];
                View b;
                if (k.equals("⌫") || k.equals("✓")) {
                    boolean ok = k.equals("✓");
                    ImageButton ib = new ImageButton(this);
                    ib.setImageResource(ok ? R.drawable.ic_check : R.drawable.ic_backspace);
                    ib.setImageTintList(ColorStateList.valueOf(ok ? Ui.BG : Ui.INK));
                    ib.setBackground(Ui.round(this, ok ? Ui.ACCENT : Ui.CARD2, 14));
                    ib.setContentDescription(ok ? "Check answer" : "Delete digit");
                    b = ib;
                } else {
                    Button bt = Ui.button(this, k, false);
                    bt.setTextSize(24);
                    b = bt;
                }
                b.setFocusable(false);
                b.setOnClickListener(v -> key(k));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(this, 58), 1f);
                p.setMargins(g, g, g, g);
                row.addView(b, p);
            }
            pad.addView(row);
        }
        return pad;
    }

    private void key(String k) {
        if (over || cur == null || cur.kind == Puzzles.GRID) return;
        touch();
        if (k.equals("✓")) {
            check();
            return;
        }
        if (k.equals("⌫")) {
            if (typed.length() > 0) typed.setLength(typed.length() - 1);
        } else if (typed.length() < 9) {
            typed.append(k);
        }
        answer.setText(typed.length() == 0 ? "—" : typed);
    }

    private void check() {
        if (typed.length() == 0) return;
        if (Long.parseLong(typed.toString()) == cur.answer) solved();
        else wrong("Wrong, it was " + cur.answer + ". One more added.");
    }

    private void showGrid() {
        int n = cur.n;
        LinearLayout wrap = Ui.col(this);
        wrap.setGravity(Gravity.CENTER);
        TextView title = Ui.text(this, cur.hint, 17, Ui.INK);
        title.setGravity(Gravity.CENTER);
        wrap.addView(title, new LinearLayout.LayoutParams(-1, -2));

        int size = Ui.dp(this, n == 4 ? 64 : 52), gap = Ui.dp(this, 4);
        cells = new View[n * n];
        marked = new boolean[n * n];
        found = 0;
        LinearLayout grid = Ui.col(this);
        for (int r = 0; r < n; r++) {
            LinearLayout row = Ui.row(this);
            for (int c = 0; c < n; c++) {
                int i = r * n + c;
                View v = new View(this);
                v.setBackground(Ui.round(this, Ui.CARD2, 12));
                v.setOnClickListener(x -> tapCell(i));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, size);
                p.setMargins(gap, gap, gap, gap);
                row.addView(v, p);
                cells[i] = v;
            }
            grid.addView(row);
        }
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-2, -2);
        gp.topMargin = Ui.dp(this, 16);
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        wrap.addView(grid, gp);
        stage.addView(wrap, Ui.fill(this, 0));

        // Nothing lights up until you ask, so it can't flash past while you're still asleep.
        Button go = Ui.button(this, "Show me", true);
        Puzzles.P shown = cur;
        go.setOnClickListener(v -> {
            touch();
            go.setEnabled(false);
            go.setText("Remember them");
            for (int i = 0; i < cells.length; i++) if (shown.lit[i]) cells[i].setBackground(Ui.round(this, Ui.ACCENT, 12));
            h.postDelayed(() -> {
                if (cur != shown || over) return;
                for (View c : cells) c.setBackground(Ui.round(this, Ui.CARD2, 12));
                go.setText("Tap the squares that were lit");
                gridLive = true;
            }, shown.showMs);
        });
        stage.addView(go, Ui.lp(this, -1, -2, 12));
    }

    private void tapCell(int i) {
        if (!gridLive || marked[i]) return;
        touch();
        marked[i] = true;
        if (cur.lit[i]) {
            cells[i].setBackground(Ui.round(this, Ui.GOOD, 12));
            if (++found == cur.litCount) {
                gridLive = false;
                h.postDelayed(this::solved, 350);
            }
        } else {
            gridLive = false;
            cells[i].setBackground(Ui.round(this, Ui.BAD, 12));
            for (int j = 0; j < cells.length; j++) {
                if (cur.lit[j] && !marked[j]) cells[j].setBackground(Ui.outline(this, Ui.ACCENT, 12));
            }
            h.postDelayed(() -> wrong("Wrong square. One more added."), 900);
        }
    }

    private void solved() {
        if (over) return;
        left--;
        if (left <= 0) done();
        else nextPuzzle("Right.", false);
    }

    private void wrong(String msg) {
        if (over) return;
        left = Math.min(left + 1, 9);
        nextPuzzle(msg, true);
    }

    /** Working on a puzzle turns the sound down to 30%; stopping for 20 s turns it back up. */
    private void touch() {
        if (!ducked) {
            ducked = true;
            AlarmService.cmd(this, AlarmService.DUCK);
        }
        h.removeCallbacks(idle);
        h.postDelayed(idle, IDLE_MS);
    }

    // ---- endings ----

    private void addSnooze(LinearLayout row) {
        int spare = alarm.snoozes - ring.snooze;
        if (spare <= 0) return;
        // Quiet and set apart, so a sleepy thumb going for the keypad doesn't land on it.
        Button s = Ui.quiet(this, "Snooze 5 min (" + spare + " left)");
        s.setOnClickListener(v -> snooze());
        row.addView(s, Ui.share(this, row.getChildCount() == 0));
    }

    private void snooze() {
        over = true;
        stopScanner();
        AlarmService.cmd(this, AlarmService.SNOOZE);
        ending("Snoozed for 5 minutes.", "The next ring is one step harder.", 1800);
    }

    private void done() {
        over = true;
        stopScanner();
        h.removeCallbacks(idle);
        AlarmService.cmd(this, AlarmService.DISMISS);
        boolean check = alarm.awakeCheck && !ring.test;
        ending("You're up.", check ? "Awake check in a few minutes. Keep the phone where you can hear it." : "Have a good day.", 3000);
    }

    private void ending(String big, String small, long ms) {
        stage.removeAllViews();
        LinearLayout wrap = Ui.col(this);
        wrap.setGravity(Gravity.CENTER);
        TextView t = Ui.text(this, big, 36, Ui.INK);
        t.setTypeface(Ui.weight(600));
        t.setGravity(Gravity.CENTER);
        TextView s = Ui.text(this, small, 16, Ui.DIM);
        s.setGravity(Gravity.CENTER);
        wrap.addView(t, new LinearLayout.LayoutParams(-1, -2));
        wrap.addView(s, Ui.lp(this, -1, -2, 10));
        stage.addView(wrap, Ui.fill(this, 0));
        h.postDelayed(this::finishAndRemoveTask, ms);
    }

    // ---- awake check ----

    private void showCheck() {
        stage.removeAllViews();
        LinearLayout wrap = Ui.col(this);
        wrap.setGravity(Gravity.CENTER);
        TextView t = Ui.text(this, "Still up?", 40, Ui.INK);
        t.setTypeface(Ui.weight(600));
        t.setGravity(Gravity.CENTER);
        TextView body = Ui.text(this, "Hold the button for 2 seconds. Miss this and the alarm comes back, harder, with no snooze.", 16, Ui.DIM);
        body.setGravity(Gravity.CENTER);
        countdown = Ui.text(this, "", 16, Ui.ACCENT);
        countdown.setGravity(Gravity.CENTER);
        holdBtn = Ui.text(this, "Hold", 24, Ui.BG);
        holdBtn.setTypeface(Ui.weight(700));
        holdBtn.setGravity(Gravity.CENTER);
        holdBtn.setBackground(Ui.round(this, Ui.ACCENT, 999));
        holdBtn.setOnTouchListener((v, e) -> {
            if (over) return true;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    holdStart = SystemClock.uptimeMillis();
                    h.post(holdTick);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    h.removeCallbacks(holdTick);
                    holdBtn.setText("Hold");
                    if (e.getActionMasked() == MotionEvent.ACTION_UP) v.performClick();
                    return true;
                default:
                    return true;
            }
        });
        wrap.addView(t, new LinearLayout.LayoutParams(-1, -2));
        wrap.addView(body, Ui.lp(this, -1, -2, 10));
        wrap.addView(countdown, Ui.lp(this, -1, -2, 8));
        int d = Ui.dp(this, 180);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(d, d);
        bp.topMargin = Ui.dp(this, 28);
        bp.gravity = Gravity.CENTER_HORIZONTAL;
        wrap.addView(holdBtn, bp);
        stage.addView(wrap, Ui.fill(this, 0));
    }

    private void awakeOk() {
        over = true;
        h.removeCallbacks(holdTick);
        AlarmService.cmd(this, AlarmService.AWAKE_OK);
        ending("Good.", "Have a good day.", 1500);
    }

    // ---- keys ----

    /**
     * Volume keys do nothing here. Number keys from a hardware or Bluetooth keyboard type answers;
     * they're taken before the views see them, or Enter would click whichever keypad button has focus.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE) return true;
        String k = null;
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) k = String.valueOf(code - KeyEvent.KEYCODE_0);
        else if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) k = String.valueOf(code - KeyEvent.KEYCODE_NUMPAD_0);
        else if (code == KeyEvent.KEYCODE_DEL) k = "⌫";
        else if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) k = "✓";
        if (k == null) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) key(k);
        return true;
    }

    private void stopScanner() {
        if (scanner != null) {
            scanner.stop();
            scanner = null;
        }
        torch = false;
    }
}
