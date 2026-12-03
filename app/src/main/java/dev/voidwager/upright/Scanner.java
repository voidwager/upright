package dev.voidwager.upright;

import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import androidx.activity.ComponentActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Camera preview plus an offline barcode reader (CameraX + ZXing). Reads QR codes and the
 * ordinary product barcodes already printed on things around the house.
 */
final class Scanner {
    interface Listener {
        void onCode(String text);
        void onError(String why);
    }

    private final MultiFormatReader reader = new MultiFormatReader();
    private final Handler main = new Handler(Looper.getMainLooper());
    private ProcessCameraProvider provider;
    private Camera camera;
    private ExecutorService exec;
    private volatile boolean live;
    private boolean turned;

    Scanner() {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX,
                BarcodeFormat.AZTEC, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A,
                BarcodeFormat.UPC_E, BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93,
                BarcodeFormat.ITF));
        reader.setHints(hints);
    }

    void start(ComponentActivity act, PreviewView view, Listener l) {
        live = true;
        exec = Executors.newSingleThreadExecutor();
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(act);
        f.addListener(() -> {
            if (!live) return;
            try {
                provider = f.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(view.getSurfaceProvider());
                ImageAnalysis an = new ImageAnalysis.Builder()
                        .setResolutionSelector(new ResolutionSelector.Builder()
                                .setResolutionStrategy(new ResolutionStrategy(new Size(1280, 720),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                                .build())
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                an.setAnalyzer(exec, img -> {
                    String text = null;
                    try {
                        text = decode(img);
                    } catch (RuntimeException ignored) {
                    } finally {
                        img.close();
                    }
                    if (text != null) {
                        String hit = text;
                        main.post(() -> {
                            if (live) l.onCode(hit);
                        });
                    }
                });
                CameraSelector sel = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                        ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;
                provider.unbindAll();
                camera = provider.bindToLifecycle(act, sel, preview, an);
            } catch (Exception e) {
                if (live) l.onError(String.valueOf(e.getMessage()));
            }
        }, act.getMainExecutor());
    }

    /** Luminance plane straight into ZXing. Every other frame is turned 90° so barcodes read sideways too. */
    private String decode(ImageProxy img) {
        ImageProxy.PlaneProxy plane = img.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        int w = img.getWidth(), h = img.getHeight(), stride = plane.getRowStride();
        byte[] y = new byte[w * h];
        for (int row = 0; row < h; row++) {
            buf.position(row * stride);
            buf.get(y, row * w, w);
        }
        turned = !turned;
        if (turned) {
            byte[] rot = new byte[w * h];
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) rot[xx * h + (h - 1 - yy)] = y[yy * w + xx];
            }
            y = rot;
            int t = w;
            w = h;
            h = t;
        }
        PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(y, w, h, 0, 0, w, h, false);
        try {
            return reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(src))).getText();
        } catch (ReaderException e) {
            return null;
        } finally {
            reader.reset();
        }
    }

    void torch(boolean on) {
        if (camera != null && camera.getCameraInfo().hasFlashUnit()) camera.getCameraControl().enableTorch(on);
    }

    void stop() {
        live = false;
        if (provider != null) provider.unbindAll();
        if (exec != null) exec.shutdown();
    }

    /** UPC-A and EAN-13 read the same product with and without a leading 0, so drop leading zeros. */
    static String norm(String s) {
        String t = s.trim();
        if (t.matches("\\d+")) t = t.replaceFirst("^0+(?=.)", "");
        return t;
    }

    static Spot match(List<Spot> spots, String code) {
        String n = norm(code);
        for (Spot s : spots) if (norm(s.code).equals(n)) return s;
        return null;
    }
}
