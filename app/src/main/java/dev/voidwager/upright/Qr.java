package dev.voidwager.upright;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.text.TextPaint;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.io.OutputStream;
import java.util.EnumMap;
import java.util.Map;

/** Makes printable QR codes for scan spots. */
final class Qr {
    private Qr() {}

    static Bitmap code(String text, int size) throws WriterException {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 1);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
        int[] px = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) px[y * size + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
    }

    /** A sheet with the code, the spot's name and a one-line instruction, ready to print. */
    static Bitmap sheet(String text, String name) throws WriterException {
        int w = 1200, h = 1480;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(Color.WHITE);
        cv.drawBitmap(code(text, 1000), 100, 130, null);
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, 700, false));
        p.setTextSize(42);
        p.setLetterSpacing(0.3f);
        cv.drawText("UPRIGHT", w / 2f, 90, p);
        p.setLetterSpacing(0f);
        p.setTextSize(76);
        cv.drawText(TextUtils.ellipsize(name, p, w - 120, TextUtils.TruncateAt.END).toString(), w / 2f, 1250, p);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, 400, false));
        p.setTextSize(40);
        p.setColor(0xFF555555);
        cv.drawText("Scan this to turn off the alarm.", w / 2f, 1330, p);
        return out;
    }

    /** Saves to Pictures/Upright (no storage permission needed on Android 10+). Returns null on failure. */
    static Uri save(Context c, Bitmap b, String name) {
        ContentResolver res = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name.replaceAll("[\\\\/:*?\"<>|]", "_") + ".png");
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Upright");
        Uri u = res.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (u == null) return null;
        try (OutputStream o = res.openOutputStream(u)) {
            if (o == null) return null;
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
            return u;
        } catch (Exception e) {
            return null;
        }
    }
}
