package dev.voidwager.upright;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.Locale;

/** Create or change one alarm. */
public class EditActivity extends Activity {
    private static final int PICK_SOUND = 1;
    private static final String[] METHOD_NOTES = {
            "Walk to your spot and scan it, then solve one hard puzzle.",
            "Walk to your spot and scan it.",
            "Solve 3 puzzles. No getting up needed.",
    };
    private static final String[] LEVEL_NOTES = {
            "Like 47 × 36, or a 4×4 memory grid.",
            "Like 487 × 36, quadratic sequences, a 6-square grid.",
            "Like 487 × 36 + 52 × 17, mixed sequences, a 5×5 grid.",
    };

    private Alarm a;
    private boolean isNew;
    private LinearLayout spotBox, soundBox;
    private TextView daysNote;
    private final TextView[] dayViews = new TextView[7];

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int id = getIntent().getIntExtra("id", 0);
        a = id == 0 ? null : Store.alarm(this, id);
        isNew = a == null;
        if (isNew) a = new Alarm();
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderSpots(); // may have just come back from adding one
    }

    private void build() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = Ui.col(this);
        sv.addView(col);
        Ui.insets(sv, Ui.dp(this, 20));

        TextView title = Ui.text(this, isNew ? "New alarm" : "Edit alarm", 26, Ui.INK);
        title.setTypeface(Ui.weight(700));
        col.addView(title);
        col.addView(timePicker(), Ui.lp(this, -1, -2, 14));

        col.addView(Ui.caption(this, "Repeat"));
        LinearLayout days = Ui.row(this);
        for (int i = 0; i < 7; i++) {
            TextView d = Ui.text(this, Ui.DAY_LETTER[i], 15, Ui.INK);
            d.setGravity(Gravity.CENTER);
            d.setTypeface(Ui.weight(600));
            int bit = 1 << i;
            d.setOnClickListener(v -> {
                a.days ^= bit;
                styleDays();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f);
            int g = Ui.dp(this, 3);
            p.setMargins(g, 0, g, 0);
            days.addView(d, p);
            dayViews[i] = d;
        }
        col.addView(days);
        daysNote = Ui.text(this, "", 14, Ui.DIM);
        col.addView(daysNote, Ui.lp(this, -1, -2, 8));
        styleDays();

        col.addView(Ui.caption(this, "Label"));
        EditText label = new EditText(this);
        label.setSingleLine();
        label.setText(a.label);
        label.setHint("Optional, like Class");
        label.setTextColor(Ui.INK);
        label.setHintTextColor(Ui.DIM);
        label.setBackground(Ui.round(this, Ui.CARD, 14));
        int p = Ui.dp(this, 14);
        label.setPadding(p, p, p, p);
        label.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { a.label = s.toString().trim(); }
        });
        col.addView(label);

        col.addView(Ui.caption(this, "Turn it off by"));
        TextView methodNote = Ui.text(this, METHOD_NOTES[a.method], 14, Ui.DIM);
        col.addView(Ui.segmented(this, new String[]{"Scan + puzzle", "Scan", "Puzzles"}, a.method, i -> {
            a.method = i;
            methodNote.setText(METHOD_NOTES[i]);
            renderSpots();
        }));
        col.addView(methodNote, Ui.lp(this, -1, -2, 8));

        spotBox = Ui.col(this);
        col.addView(spotBox);

        col.addView(Ui.caption(this, "Difficulty"));
        TextView levelNote = Ui.text(this, LEVEL_NOTES[a.level], 14, Ui.DIM);
        col.addView(Ui.segmented(this, Alarm.LEVEL_NAMES, a.level, i -> {
            a.level = i;
            levelNote.setText(LEVEL_NOTES[i]);
        }));
        col.addView(levelNote, Ui.lp(this, -1, -2, 8));

        col.addView(Ui.caption(this, "Snoozes"));
        col.addView(Ui.segmented(this, new String[]{"None", "1", "2"}, a.snoozes, i -> a.snoozes = i));
        col.addView(Ui.text(this, "5 minutes each. Every snooze makes the next ring one step harder.", 14, Ui.DIM),
                Ui.lp(this, -1, -2, 8));

        col.addView(Ui.caption(this, "Sound"));
        soundBox = Ui.col(this);
        col.addView(soundBox);
        renderSound();

        col.addView(Ui.caption(this, "After it's off"));
        LinearLayout ac = Ui.row(this);
        ac.addView(Ui.text(this, "Awake check", 16, Ui.INK), new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        Ui.tint(sw);
        sw.setChecked(a.awakeCheck);
        sw.setOnCheckedChangeListener((v, on) -> a.awakeCheck = on);
        ac.addView(sw);
        col.addView(ac);
        col.addView(Ui.text(this, "3 minutes after you stop it, it rings softly. Hold a button within a minute "
                + "or the full alarm comes back, harder, with no snooze.", 14, Ui.DIM), Ui.lp(this, -1, -2, 6));

        Button save = Ui.button(this, "Save", true);
        save.setOnClickListener(v -> save(true));
        col.addView(save, Ui.lp(this, -1, -2, 28));

        LinearLayout row = Ui.row(this);
        Button test = Ui.button(this, "Test in 10 s", false);
        test.setOnClickListener(v -> {
            save(false);
            Scheduler.test(this, a.id, System.currentTimeMillis() + 10_000);
            Toast.makeText(this, "Test ring in 10 seconds. Lock the phone to see it the way it'll really ring.",
                    Toast.LENGTH_LONG).show();
        });
        row.addView(test, Ui.share(this, true));
        if (!isNew) {
            Button del = Ui.button(this, "Delete", false);
            del.setTextColor(Ui.BAD);
            del.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setMessage("Delete this alarm?")
                    .setPositiveButton("Delete", (d, w) -> {
                        Scheduler.cancelAll(this, a.id);
                        Store.delete(this, a.id);
                        finish();
                    })
                    .setNegativeButton("Cancel", null)
                    .show());
            row.addView(del, Ui.share(this, false));
        }
        col.addView(row, Ui.lp(this, -1, -2, 10));
        setContentView(sv);
    }

    private View timePicker() {
        boolean h24 = DateFormat.is24HourFormat(this);
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER);
        row.setBackground(Ui.round(this, Ui.CARD, 18));
        int p = Ui.dp(this, 6);
        row.setPadding(p, p, p, p);

        NumberPicker hp = h24 ? picker(0, 23, a.hour, true) : picker(1, 12, a.hour % 12 == 0 ? 12 : a.hour % 12, false);
        NumberPicker mp = picker(0, 59, a.minute, true);
        row.addView(hp);
        TextView colon = Ui.text(this, ":", 34, Ui.INK);
        colon.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        row.addView(colon);
        row.addView(mp);
        NumberPicker ap = null;
        if (!h24) {
            ap = new NumberPicker(this);
            ap.setMinValue(0);
            ap.setMaxValue(1);
            ap.setDisplayedValues(new String[]{"AM", "PM"});
            ap.setValue(a.hour >= 12 ? 1 : 0);
            styleWheel(ap, 22);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dp(this, 14);
            row.addView(ap, lp);
        }
        NumberPicker apF = ap;
        NumberPicker.OnValueChangeListener l = (w, o, n) -> {
            int hh = hp.getValue();
            if (apF != null) hh = hh % 12 + (apF.getValue() == 1 ? 12 : 0);
            a.hour = hh;
            a.minute = mp.getValue();
        };
        hp.setOnValueChangedListener(l);
        mp.setOnValueChangedListener(l);
        if (ap != null) ap.setOnValueChangedListener(l);
        return row;
    }

    private NumberPicker picker(int min, int max, int val, boolean pad) {
        NumberPicker p = new NumberPicker(this);
        p.setMinValue(min);
        p.setMaxValue(max);
        if (pad) {
            // Displayed values rather than a Formatter: the Formatter skips the first draw.
            String[] v = new String[max - min + 1];
            for (int i = 0; i < v.length; i++) v[i] = String.format(Locale.ROOT, "%02d", min + i);
            p.setDisplayedValues(v);
        }
        p.setValue(val);
        p.setWrapSelectorWheel(true);
        styleWheel(p, 34);
        return p;
    }

    private void styleWheel(NumberPicker p, float sp) {
        p.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        p.setTextColor(Ui.INK);
        p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics()));
    }

    private void styleDays() {
        for (int i = 0; i < 7; i++) {
            boolean on = (a.days & (1 << i)) != 0;
            dayViews[i].setBackground(Ui.round(this, on ? Ui.ACCENT : Ui.CARD, 22));
            dayViews[i].setTextColor(on ? Ui.BG : Ui.DIM);
        }
        daysNote.setText(a.days == 0 ? "Rings once, then switches itself off." : Ui.days(a.days));
    }

    private void renderSpots() {
        if (spotBox == null) return;
        spotBox.removeAllViews();
        spotBox.setVisibility(a.needsSpot() ? View.VISIBLE : View.GONE);
        spotBox.addView(Ui.caption(this, "Scan spot"));
        List<Spot> spots = Store.spots(this);
        if (spots.isEmpty()) {
            spotBox.addView(Ui.text(this, "No spots yet. Any barcode or QR somewhere you have to walk to works, "
                    + "like a toothpaste tube in the bathroom.", 14, Ui.DIM));
            Button add = Ui.button(this, "Add a scan spot", false);
            add.setOnClickListener(v -> startActivity(new Intent(this, SpotsActivity.class)));
            spotBox.addView(add, Ui.lp(this, -1, -2, 10));
            return;
        }
        int off = spots.size() > 1 ? 1 : 0, sel = 0;
        String[] names = new String[spots.size() + off];
        if (off == 1) names[0] = "Any";
        boolean known = false;
        for (int i = 0; i < spots.size(); i++) {
            names[i + off] = spots.get(i).name;
            if (spots.get(i).id.equals(a.spotId)) {
                sel = i + off;
                known = true;
            }
        }
        if (!known) a.spotId = "";
        spotBox.addView(Ui.segmented(this, names, sel, i -> a.spotId = i < off ? "" : spots.get(i - off).id));
        Button manage = Ui.button(this, "Manage spots", false);
        manage.setTextSize(14);
        manage.setOnClickListener(v -> startActivity(new Intent(this, SpotsActivity.class)));
        spotBox.addView(manage, Ui.lp(this, -2, -2, 8));
    }

    private void renderSound() {
        soundBox.removeAllViews();
        int sel = Alarm.SOUND_KLAXON.equals(a.sound) ? 0 : Alarm.SOUND_PHONE.equals(a.sound) ? 1 : 2;
        soundBox.addView(Ui.segmented(this, new String[]{"Klaxon", "Phone alarm", "Pick…"}, sel, i -> {
            if (i == 0) a.sound = Alarm.SOUND_KLAXON;
            else if (i == 1) a.sound = Alarm.SOUND_PHONE;
            else {
                Intent pick = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false);
                try {
                    startActivityForResult(pick, PICK_SOUND);
                } catch (RuntimeException e) {
                    Toast.makeText(this, "No sound picker on this phone.", Toast.LENGTH_SHORT).show();
                }
                return;
            }
            renderSound();
        }));
        String note = sel == 0 ? "Built in, sharp and loud. Made for heavy sleepers."
                : sel == 1 ? "Your phone's default alarm sound." : "Custom: " + soundTitle(a.sound);
        soundBox.addView(Ui.text(this, note, 14, Ui.DIM), Ui.lp(this, -1, -2, 8));
    }

    private String soundTitle(String uri) {
        try {
            Ringtone r = RingtoneManager.getRingtone(this, Uri.parse(uri));
            return r == null ? "a sound" : r.getTitle(this);
        } catch (RuntimeException e) {
            return "a sound";
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_SOUND) return;
        if (res == RESULT_OK && data != null) {
            Uri u = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri.class);
            if (u != null) a.sound = u.toString();
        }
        renderSound();
    }

    private void save(boolean close) {
        a.enabled = true;
        Store.put(this, a);
        isNew = false;
        Scheduler.schedule(this, a);
        if (close) {
            Toast.makeText(this, "Rings " + Ui.until(Scheduler.next(a, System.currentTimeMillis())), Toast.LENGTH_SHORT).show();
            finish();
        }
    }
}
