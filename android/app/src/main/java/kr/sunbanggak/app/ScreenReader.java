package kr.sunbanggak.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * 버튼을 누른 순간의 화면을 한 장만 찍어서 글자를 읽어요.
 * 평소에는 화면을 받지 않고(surface 없음), 읽을 때만 잠깐 연결했다가 바로 끊어요.
 * 찍은 화면과 글자는 휴대폰 밖으로 보내지 않아요.
 */
final class ScreenReader {
    interface Done {
        void ok(JSONObject payload);
        void fail(String why);

        /** 화면을 다 찍었을 때 (이제부터 글자를 읽어요) */
        default void captured() { }
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("screen-read");
    private final Handler bg;
    private final TextRecognizer rec = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());

    private MediaProjection mp;
    private VirtualDisplay vd;
    private ImageReader reader;
    private int w, h;
    private Image latest;          // bg 스레드에서만 만져요
    private boolean busy;

    ScreenReader(Context ctx) {
        this.ctx = ctx;
        thread.start();
        bg = new Handler(thread.getLooper());
    }

    boolean ready() { return mp != null && vd != null; }

    void start(MediaProjection projection, Runnable onStop) {
        stop();
        mp = projection;
        mp.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                main.post(() -> {
                    stop();
                    onStop.run();
                });
            }
        }, main);
        DisplayMetrics m = real();
        w = m.widthPixels;
        h = m.heightPixels;
        makeReader();
        vd = mp.createVirtualDisplay("sunbanggak-read", w, h, m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, null);
    }

    @SuppressWarnings("deprecation")
    private DisplayMetrics real() {
        DisplayMetrics m = new DisplayMetrics();
        ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        return m;
    }

    private void makeReader() {
        final ImageReader old = reader;
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(r -> {
            Image img;
            try { img = r.acquireLatestImage(); } catch (Exception e) { return; }
            if (img == null) return;
            if (latest != null) latest.close();
            latest = img;
        }, bg);
        if (old != null) bg.post(() -> {
            if (latest != null) { latest.close(); latest = null; }
            old.close();
        });
    }

    /** 화면 한 장을 찍어 글자를 읽어요. 메인 스레드에서 불러요. */
    void capture(Done done) {
        if (!ready()) { done.fail("화면 읽기 허락이 필요해요"); return; }
        if (busy) return;
        busy = true;
        DisplayMetrics m = real();
        if (m.widthPixels != w || m.heightPixels != h) {      // 가로·세로가 바뀌었으면 크기를 맞춰요
            w = m.widthPixels;
            h = m.heightPixels;
            vd.setSurface(null);
            makeReader();
            vd.resize(w, h, m.densityDpi);
        }
        bg.post(() -> { if (latest != null) { latest.close(); latest = null; } });
        vd.setSurface(reader.getSurface());
        grab(done, 0);
    }

    private void grab(Done done, int tries) {
        bg.postDelayed(() -> {
            Image img = latest;
            latest = null;
            if (img == null) {
                if (tries < 12) { grab(done, tries + 1); return; }
                finish(done, null, "화면을 받지 못했어요");
                return;
            }
            Bitmap bmp;
            try {
                bmp = toBitmap(img);
            } catch (Exception e) {
                finish(done, null, "화면을 받지 못했어요");
                return;
            } finally {
                img.close();
            }
            main.post(() -> {
                if (vd != null) vd.setSurface(null);       // 다 찍었으니 바로 끊어요
                done.captured();
                read(bmp, done);
            });
        }, tries == 0 ? 350 : 150);
    }

    private Bitmap toBitmap(Image img) {
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer buf = p.getBuffer();
        int ps = p.getPixelStride(), rs = p.getRowStride();
        int iw = img.getWidth(), ih = img.getHeight();
        Bitmap b = Bitmap.createBitmap(rs / ps, ih, Bitmap.Config.ARGB_8888);
        b.copyPixelsFromBuffer(buf);
        if (rs / ps != iw) {
            Bitmap c = Bitmap.createBitmap(b, 0, 0, iw, ih);
            b.recycle();
            b = c;
        }
        return b;
    }

    private void read(Bitmap bmp, Done done) {
        final int bw = bmp.getWidth(), bh = bmp.getHeight();
        rec.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener(text -> {
                    bmp.recycle();
                    try {
                        finish(done, payload(text, bw, bh), null);
                    } catch (Exception e) {
                        finish(done, null, "글자를 읽지 못했어요");
                    }
                })
                .addOnFailureListener(e -> {
                    bmp.recycle();
                    finish(done, null, "글자를 읽지 못했어요");
                });
    }

    private JSONObject payload(Text text, int bw, int bh) throws Exception {
        List<Text.Line> lines = new ArrayList<>();
        for (Text.TextBlock b : text.getTextBlocks()) lines.addAll(b.getLines());
        lines.sort((a, b) -> {
            Rect ra = a.getBoundingBox(), rb = b.getBoundingBox();
            if (ra == null || rb == null) return 0;
            return ra.top != rb.top ? Integer.compare(ra.top, rb.top) : Integer.compare(ra.left, rb.left);
        });
        JSONArray arr = new JSONArray();
        for (Text.Line l : lines) {
            Rect r = l.getBoundingBox();
            if (r == null) continue;
            arr.put(new JSONObject().put("t", l.getText()).put("x", r.left).put("y", r.top)
                    .put("w", r.width()).put("h", r.height()));
        }
        return new JSONObject().put("w", bw).put("h", bh).put("lines", arr);
    }

    private void finish(Done done, JSONObject p, String err) {
        main.post(() -> {
            busy = false;
            if (vd != null) vd.setSurface(null);
            if (p != null) done.ok(p); else done.fail(err);
        });
    }

    void stop() {
        if (vd != null) { vd.release(); vd = null; }
        if (mp != null) {
            MediaProjection m = mp;
            mp = null;
            try { m.stop(); } catch (Exception ignored) { }
        }
        busy = false;
    }

    void release() {
        stop();
        final ImageReader r = reader;
        reader = null;
        bg.post(() -> {
            if (latest != null) { latest.close(); latest = null; }
            if (r != null) r.close();
            thread.quitSafely();
        });
        rec.close();
    }
}
