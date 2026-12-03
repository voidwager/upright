package dev.voidwager.upright;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.camera.view.PreviewView;
import java.security.SecureRandom;
import java.util.List;
import java.util.UUID;

/** The places whose code stops an alarm: a barcode already in the room, or a QR printed for the purpose. */
public class SpotsActivity extends ComponentActivity {
    private static final int REQ_CAMERA = 2;
    private Scanner scanner;
    private boolean scanning, torch;
    private OnBackPressedCallback back;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        back = new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() {
                stopScan();
                build();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, back);
        build();
    }

    @Override
    protected void onDestroy() {
        stopScan();
        super.onDestroy();
    }

    private void build() {
        back.setEnabled(scanning);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = Ui.col(this);
        sv.addView(col);
        Ui.insets(sv, Ui.dp(this, 20));

        TextView title = Ui.text(this, "Scan spots", 26, Ui.INK);
        title.setTypeface(Ui.weight(700));
        col.addView(title);

        if (scanning) {
            col.addView(Ui.text(this, "Point the camera at the barcode or QR you want to use.", 15, Ui.DIM), Ui.lp(this, -1, -2, 6));
            PreviewView pv = new PreviewView(this);
            pv.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
            pv.setBackground(Ui.round(this, Ui.CARD, 22));
            pv.setClipToOutline(true);
            col.addView(pv, Ui.lp(this, -1, Ui.dp(this, 400), 14));
            LinearLayout row = Ui.row(this);
            Button light = Ui.button(this, "Light", false);
            light.setOnClickListener(v -> {
                torch = !torch;
                if (scanner != null) scanner.torch(torch);
                light.setText(torch ? "Light off" : "Light");
            });
            row.addView(light, Ui.share(this, true));
            Button cancel = Ui.button(this, "Cancel", false);
            cancel.setOnClickListener(v -> {
                stopScan();
                build();
            });
            row.addView(cancel, Ui.share(this, false));
            col.addView(row, Ui.lp(this, -1, -2, 12));
            setContentView(sv);
            scanner = new Scanner();
            scanner.start(this, pv, new Scanner.Listener() {
                @Override public void onCode(String code) { found(code); }

                @Override public void onError(String why) {
                    Toast.makeText(SpotsActivity.this, "The camera didn't start: " + why, Toast.LENGTH_LONG).show();
                    stopScan();
                    build();
                }
            });
            return;
        }

        col.addView(Ui.text(this, "To stop an alarm you scan one of these. Put them somewhere you have to get out "
                + "of bed to reach: the bathroom mirror, the kitchen, the front door.", 15, Ui.DIM), Ui.lp(this, -1, -2, 6));

        List<Spot> spots = Store.spots(this);
        for (Spot s : spots) col.addView(spotRow(s), Ui.lp(this, -1, -2, 12));

        Button existing = Ui.button(this, "Use a barcode that's already there", true);
        existing.setOnClickListener(v -> startScan());
        col.addView(existing, Ui.lp(this, -1, -2, 22));
        col.addView(Ui.text(this, "A toothpaste tube, a shampoo bottle, a cereal box. No printing needed.", 13, Ui.DIM),
                Ui.lp(this, -1, -2, 6));

        Button make = Ui.button(this, "Make a QR to print", false);
        make.setOnClickListener(v -> makeQr());
        col.addView(make, Ui.lp(this, -1, -2, 14));

        TextView tip = Ui.text(this, "Don't keep a copy by the bed. If a code is within reach of your pillow, it "
                + "isn't doing its job.", 13, Ui.DIM);
        col.addView(tip, Ui.lp(this, -1, -2, 22));
        setContentView(sv);
    }

    private LinearLayout spotRow(Spot s) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.row(this);
        LinearLayout info = Ui.col(this);
        TextView n = Ui.text(this, s.name, 17, Ui.INK);
        n.setTypeface(Ui.weight(600));
        info.addView(n);
        info.addView(Ui.text(this, s.printed ? "Printed QR" : "Barcode that was already there", 13, Ui.DIM));
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
        if (s.printed) {
            Button show = Ui.button(this, "Show", false);
            show.setTextSize(14);
            show.setOnClickListener(v -> showQr(s, false));
            row.addView(show);
        }
        Button del = Ui.button(this, "Delete", false);
        del.setTextSize(14);
        del.setTextColor(Ui.BAD);
        del.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("Delete \"" + s.name + "\"?")
                .setPositiveButton("Delete", (d, w) -> delete(s))
                .setNegativeButton("Cancel", null)
                .show());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = Ui.dp(this, 8);
        row.addView(del, p);
        card.addView(row);
        return card;
    }

    private void startScan() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        scanning = true;
        build();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_CAMERA) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startScan();
        else Toast.makeText(this, "Upright needs the camera to scan.", Toast.LENGTH_LONG).show();
    }

    private void stopScan() {
        if (scanner != null) {
            scanner.stop();
            scanner = null;
        }
        scanning = false;
        torch = false;
    }

    private void found(String code) {
        stopScan();
        build();
        for (Spot s : Store.spots(this)) {
            if (Scanner.norm(s.code).equals(Scanner.norm(code))) {
                Toast.makeText(this, "That code is already your spot \"" + s.name + "\".", Toast.LENGTH_LONG).show();
                return;
            }
        }
        askName("Where is this code?", "Like Bathroom mirror", name -> {
            Spot s = new Spot();
            s.id = UUID.randomUUID().toString();
            s.name = name;
            s.code = Scanner.norm(code);
            add(s);
            Toast.makeText(this, "Saved. Scan it to stop your alarms.", Toast.LENGTH_LONG).show();
        });
    }

    private void makeQr() {
        askName("Where will this QR go?", "Like Bathroom mirror", name -> {
            Spot s = new Spot();
            s.id = UUID.randomUUID().toString();
            s.name = name;
            s.code = "UPRIGHT-" + randomCode();
            s.printed = true;
            add(s);
            showQr(s, true);
        });
    }

    private void add(Spot s) {
        List<Spot> spots = Store.spots(this);
        spots.add(s);
        Store.saveSpots(this, spots);
        build();
    }

    private void delete(Spot s) {
        List<Spot> spots = Store.spots(this);
        spots.removeIf(x -> x.id.equals(s.id));
        Store.saveSpots(this, spots);
        for (Alarm a : Store.alarms(this)) {
            if (a.spotId.equals(s.id)) {
                a.spotId = "";
                Store.put(this, a);
            }
        }
        build();
    }

    private void showQr(Spot s, boolean save) {
        Bitmap sheet;
        try {
            sheet = Qr.sheet(s.code, s.name);
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't draw the QR: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(sheet);
        iv.setAdjustViewBounds(true);
        int p = Ui.dp(this, 16);
        iv.setPadding(p, p, p, 0);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(s.name).setView(iv).setPositiveButton("Done", null);
        if (save) {
            Uri u = Qr.save(this, sheet, "Upright - " + s.name);
            b.setMessage(u != null ? "Saved to Pictures/Upright. Print it and stick it up there."
                    : "Couldn't save it to Pictures. Screenshot this instead.");
        } else {
            b.setNeutralButton("Save to Pictures", (d, w) -> Toast.makeText(this,
                    Qr.save(this, sheet, "Upright - " + s.name) != null ? "Saved to Pictures/Upright." : "Couldn't save it.",
                    Toast.LENGTH_SHORT).show());
        }
        b.show();
    }

    private static String randomCode() {
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        return sb.toString();
    }

    private interface Named { void on(String name); }

    private void askName(String title, String hint, Named cb) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine();
        FrameLayout wrap = new FrameLayout(this);
        int p = Ui.dp(this, 20);
        wrap.setPadding(p, Ui.dp(this, 8), p, 0);
        wrap.addView(e);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("Save", (d, w) -> {
                    String n = e.getText().toString().trim();
                    cb.on(n.isEmpty() ? "My spot" : n);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
