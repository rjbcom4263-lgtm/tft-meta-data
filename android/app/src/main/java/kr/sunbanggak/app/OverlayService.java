package kr.sunbanggak.app;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 게임 위에 떠 있는 육각형 버튼.
 * - 누르면 공략 창이 펼쳐지고, 창의 × 로 접혀요.
 * - 끌어서 옮기고, 화면 아래 × 칸에 놓으면 꺼져요. 그 밖에 놓으면 가까운 가장자리에 붙어요.
 * - 창 오른쪽 아래 모서리를 끌면 창 크기가 바뀌어요. 위치·크기는 기억해요.
 * - 버튼을 길게 누르면(또는 창의 "증강") 그 순간 화면을 한 번만 읽어 증강 카드 위에 등급을 띄워요.
 * 게임에 손대지 않아요. 화면은 누를 때, 또는 증강 자동 인식(ScreenWatch, 접근성)이 켜져 있으면 TFT 중에만 몇 초에 한 번 봐요.
 */
public class OverlayService extends Service {
    static boolean running;
    static OverlayService instance;
    private boolean autoShown;             // 자동 인식으로 띄운 딱지인지
    private static final String CH = "overlay";
    private static final String STOP = "kr.sunbanggak.app.STOP";
    static final String CONSENT = "kr.sunbanggak.app.CONSENT";
    /** 증강 자동 인식이 버튼 없이 켤 때: 떠 있는 버튼은 숨기고 등급 딱지만 띄워요 */
    static final String QUIET = "kr.sunbanggak.app.QUIET";
    private boolean quiet;

    /** 떠 있는 버튼이 화면에 켜져 있는지 (버튼 없이 자동 인식만 도는 중이면 false) */
    static boolean shown() { return running && instance != null && !instance.quiet; }
    static boolean quietRunning() { return running && instance != null && instance.quiet; }
    static final String DENIED = "kr.sunbanggak.app.DENIED";

    private WindowManager wm;
    private SharedPreferences prefs;
    private ImageView bubble;
    private WindowManager.LayoutParams bp;
    private FrameLayout trash;
    private WindowManager.LayoutParams tp;
    private boolean overTrash;
    private FrameLayout panel;
    private WindowManager.LayoutParams pp;
    private WebView web;
    private boolean open;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ScreenReader reader;
    private boolean scanning;
    private final List<View> badges = new ArrayList<>();
    private final Runnable clearBadgesLater = this::clearBadges;
    private boolean badgeDown;             // 딱지를 누르는 중이면 "바깥 누름"으로 지우지 않아요
    private TextView busyView;             // "읽는 중…" 표시
    private TextView tipView;              // 처음 몇 번 보여 주는 길게 누르기 안내

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        Crash.install(this);
        running = true;
        instance = this;
        prefs = getSharedPreferences("overlay", MODE_PRIVATE);
        try { startAsForeground(false); } catch (Throwable t) { Crash.save(this, "알림 띄우기", t); }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        addBubble();
        ScreenWatch.refresh();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String act = intent == null ? null : intent.getAction();
        if (STOP.equals(act)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (QUIET.equals(act)) {
            // 자동 인식이 켰어요: 버튼을 이미 켜 둔 상태면 그대로, 아니면 버튼을 숨겨요
            if (!buttonWanted) setQuiet(true);
            ensurePanel();                 // 웹 화면을 미리 띄워 두면 등급이 빨리 떠요
        } else if (intent != null && act == null) {
            buttonWanted = true;
            prefs.edit().putBoolean("btn", true).apply();
            setQuiet(false);
        } else if (intent == null) {
            // 시스템이 다시 살렸을 때: 버튼을 켜 둔 적이 없으면 숨긴 채로
            buttonWanted = prefs.getBoolean("btn", false);
            setQuiet(!buttonWanted);
        }
        if (CONSENT.equals(act)) {
            onConsent(intent.getIntExtra("code", 0), intent.getParcelableExtra("data"));
        } else if (DENIED.equals(act)) {
            scanning = false;
            showBubble();
            toast("화면 읽기를 허락해야 증강 등급을 띄울 수 있어요");
        }
        return START_STICKY;
    }

    private boolean buttonWanted;     // 사용자가 버튼을 켰는지

    private void setQuiet(boolean q) {
        quiet = q;
        if (bubble != null) bubble.setVisibility(q || open ? View.GONE : View.VISIBLE);
        if (q) hideTip();
        try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(1, buildNotification()); } catch (Exception ignored) { }
        MainActivity.poke();
    }

    private boolean proj;
    private String autoStatus = "";

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "게임 위 버튼", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, OverlayService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent openApp = PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        String text = !autoStatus.isEmpty() ? autoStatus
                : proj ? "증강 고를 때 버튼을 길게 누르면 등급을 띄워요" : "버튼을 화면 아래 × 로 끌어 놓으면 꺼져요";
        return nb.setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(quiet ? "순방각 증강 자동 인식 중" : "순방각 버튼이 켜져 있어요")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openApp)
                .addAction(new Notification.Action.Builder(null, "끄기", stop).build())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    /** 증강 자동 인식 상태를 알림에 보여 줘요 (안 될 때 원인 찾기용) */
    void setAutoStatus(String s) {
        if (s == null) s = "";
        if (s.equals(autoStatus)) return;
        autoStatus = s;
        try {
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(1, buildNotification());
        } catch (Exception ignored) { }
    }

    private void startAsForeground(boolean projection) {
        proj = projection;
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    | (projection ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0));
        } else if (Build.VERSION.SDK_INT >= 29 && projection) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, n);
        }
    }

    private int type() {
        return Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private DisplayMetrics screen() {
        return getResources().getDisplayMetrics();
    }

    private boolean landscape() {
        DisplayMetrics m = screen();
        return m.widthPixels > m.heightPixels;
    }

    // ---------- 떠 있는 버튼 ----------
    @SuppressLint("ClickableViewAccessibility")
    private void addBubble() {
        bubble = new ImageView(this);
        // 켤 때마다 아이콘 10개 중 하나를 무작위로 골라요
        int[] pics = {R.drawable.bubble_0, R.drawable.bubble_1, R.drawable.bubble_2, R.drawable.bubble_3, R.drawable.bubble_4,
                R.drawable.bubble_5, R.drawable.bubble_6, R.drawable.bubble_7, R.drawable.bubble_8, R.drawable.bubble_9};
        bubble.setImageResource(pics[new java.util.Random().nextInt(pics.length)]);
        bubble.setAlpha(IDLE);
        int size = dp(52);
        bp = new WindowManager.LayoutParams(size, size, type(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.x = prefs.getInt("bx", dp(4));
        bp.y = prefs.getInt("by", Math.round(screen().heightPixels * 0.58f));   // 왼쪽 위 아이템 칸을 피해서
        clampBubble();
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy; boolean moved, longFired;
            final Runnable longPress = () -> {
                longFired = true;
                buzz();
                startScan();
            };

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        hideTip();
                        sx = e.getRawX(); sy = e.getRawY(); ox = bp.x; oy = bp.y; moved = false; longFired = false;
                        ui.removeCallbacks(fade);
                        bubble.animate().cancel();
                        bubble.setAlpha(1f);
                        ui.postDelayed(longPress, 550);   // 길게 누르면 증강 읽기
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                        if (longFired) return true;
                        if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                            moved = true;
                            ui.removeCallbacks(longPress);
                            showTrash();
                        }
                        if (moved) {
                            bp.x = ox + (int) dx;
                            bp.y = oy + (int) dy;
                            wm.updateViewLayout(bubble, bp);
                            updateTrash(e.getRawX(), e.getRawY());
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        ui.postDelayed(fade, 2500);
                        ui.removeCallbacks(longPress);
                        if (longFired) return true;
                        if (!moved) {
                            clearBadges();
                            togglePanel();
                            return true;
                        }
                        boolean drop = overTrash;
                        hideTrash();
                        if (drop) {
                            stopSelf();        // × 칸에 놓으면 꺼져요
                        } else {
                            keepHere();        // 놓은 자리에 그대로 둬요 (가장자리로 끌어당기지 않음)
                        }
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubble, bp);
        ui.postDelayed(this::showTip, 800);
    }

    /** 처음 세 번은 버튼 옆에 "길게 누르면 증강 등급" 안내를 잠깐 보여 줘요. */
    private void showTip() {
        int n = prefs.getInt("tips", 0);
        if (n >= 3 || quiet || bubble == null || bubble.getParent() == null) return;
        prefs.edit().putInt("tips", n + 1).apply();
        tipView = note("증강 고를 때 이 버튼을 길게 누르면\n카드 아래에 등급과 추천 덱이 떠요");
        placeNear(tipView);
        ui.postDelayed(this::hideTip, 7000);
    }

    private void hideTip() {
        if (tipView != null) {
            try { wm.removeView(tipView); } catch (Exception ignored) { }
            tipView = null;
        }
    }

    private TextView note(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextColor(0xFFFFFFFF);
        v.setTextSize(13);
        v.setPadding(dp(10), dp(7), dp(10), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xEE1A1D24);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), 0xFF4F8CFF);
        v.setBackground(bg);
        return v;
    }

    /** 버튼 바로 옆(화면 안쪽)에 작은 안내 창을 띄워요. 눌러도 게임으로 그대로 전달돼요. */
    private void placeNear(View v) {
        DisplayMetrics m = screen();
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        boolean left = bp.x + bp.width / 2 < m.widthPixels / 2;
        lp.x = left ? bp.x + bp.width + dp(6) : bp.x - v.getMeasuredWidth() - dp(6);
        lp.y = clamp(bp.y + bp.height / 2 - v.getMeasuredHeight() / 2, 0, m.heightPixels - v.getMeasuredHeight());
        wm.addView(v, lp);
    }

    private void showBusy() {
        hideBusy();
        busyView = note("증강 읽는 중…");
        placeNear(busyView);
    }

    private void hideBusy() {
        if (busyView != null) {
            try { wm.removeView(busyView); } catch (Exception ignored) { }
            busyView = null;
        }
    }

    private void clampBubble() {
        DisplayMetrics m = screen();
        bp.x = Math.max(0, Math.min(bp.x, m.widthPixels - bp.width));
        bp.y = Math.max(0, Math.min(bp.y, m.heightPixels - bp.height));
    }

    /** 가만히 있으면 반투명해져서 게임 화면이 비쳐 보여요. */
    private static final float IDLE = 0.55f;
    private final Runnable fade = () -> { if (bubble != null) bubble.animate().alpha(IDLE).setDuration(300).start(); };

    private void keepHere() {
        clampBubble();
        wm.updateViewLayout(bubble, bp);
        prefs.edit().putInt("bx", bp.x).putInt("by", bp.y).apply();
    }

    private void snapToEdge() {
        DisplayMetrics m = screen();
        bp.x = (bp.x + bp.width / 2 < m.widthPixels / 2) ? dp(4) : m.widthPixels - bp.width - dp(4);
        clampBubble();
        wm.updateViewLayout(bubble, bp);
        prefs.edit().putInt("bx", bp.x).putInt("by", bp.y).apply();
    }

    // ---------- 아래 × 칸 (끌어다 놓으면 끄기) ----------
    private void showTrash() {
        if (trash == null) {
            trash = new FrameLayout(this);
            trash.setBackgroundResource(R.drawable.trash_bg);
            ImageView x = new ImageView(this);
            x.setImageResource(R.drawable.ic_close);
            trash.addView(x, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
            tp = new WindowManager.LayoutParams(dp(64), dp(64), type(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT);
            tp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            tp.y = dp(28);
        }
        overTrash = false;
        trash.setBackgroundResource(R.drawable.trash_bg);
        trash.setScaleX(1f);
        trash.setScaleY(1f);
        if (trash.getParent() == null) wm.addView(trash, tp);
        trash.setAlpha(0f);
        trash.animate().alpha(1f).setDuration(150).start();
    }

    private void updateTrash(float rawX, float rawY) {
        if (trash == null || trash.getParent() == null) return;
        DisplayMetrics m = screen();
        float cx = m.widthPixels / 2f;
        float cy = m.heightPixels - tp.y - tp.height / 2f;
        double dist = Math.hypot(rawX - cx, rawY - cy);
        boolean near = dist < dp(70);
        if (near != overTrash) {
            overTrash = near;
            trash.setBackgroundResource(near ? R.drawable.trash_on : R.drawable.trash_bg);
            trash.animate().scaleX(near ? 1.25f : 1f).scaleY(near ? 1.25f : 1f).setDuration(120).start();
            if (near) buzz();
        }
    }

    private void hideTrash() {
        if (trash != null && trash.getParent() != null) wm.removeView(trash);
        overTrash = false;
    }

    @SuppressWarnings("deprecation")
    private void buzz() {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(20);
        } catch (Exception ignored) { }
    }

    // ---------- 증강 읽기 ----------
    private void toast(String t) {
        Toast.makeText(this, t, Toast.LENGTH_SHORT).show();
    }

    private void showBubble() {
        if (bubble != null && !open && !quiet) bubble.setVisibility(View.VISIBLE);
    }

    void startScan() {
        if (scanning && android.os.SystemClock.uptimeMillis() - scanAt < 20000) return;
        scanning = true;
        scanAt = android.os.SystemClock.uptimeMillis();
        clearBadges();
        if (open) hidePanel();
        bubble.setVisibility(View.GONE);          // 버튼과 창이 글자 읽기에 섞이지 않게 잠깐 숨겨요
        if (ScreenWatch.instance != null && ScreenWatch.available()) {
            // 접근성(증강 자동 인식)이 켜져 있으면 화면 공유 없이 한 장만 찍어요
            ui.postDelayed(() -> ScreenWatch.instance.shot(bmp -> {
                if (bmp == null) { scanning = false; showBubble(); toast("화면을 찍지 못했어요"); return; }
                if (reader == null) reader = new ScreenReader(this);
                reader.ocr(bmp, scanDone(false, null));
            }), 120);
            return;
        }
        if (ScreenWatch.available() && ScreenWatch.enabled(this) && ScreenWatch.instance == null)
            toast("증강 자동 인식이 연결되지 않았어요. 접근성에서 껐다가 다시 켜 주세요");
        if (reader == null || !reader.ready()) {
            Intent i = new Intent(this, CaptureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            try {
                startActivity(i);
            } catch (Exception e) {
                scanning = false;
                showBubble();
                toast("화면 읽기 허락 창을 열지 못했어요");
            }
            return;
        }
        ui.postDelayed(this::capture, 60);
    }

    private void onConsent(int code, Intent data) {
        if (data == null) { scanning = false; showBubble(); return; }
        try {
            startAsForeground(true);   // 안드로이드 14부터는 허락을 받은 뒤, 화면을 받기 전에 꼭 이렇게 해야 해요
            MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            MediaProjection mp = m.getMediaProjection(code, data);
            if (reader == null) reader = new ScreenReader(this);
            reader.start(mp, () -> {
                startAsForeground(false);
                if (scanning) { scanning = false; showBubble(); }
            });
        } catch (Exception e) {
            scanning = false;
            showBubble();
            toast("화면 읽기를 시작하지 못했어요");
            return;
        }
        ui.postDelayed(this::capture, 450);         // 허락 창이 사라질 때까지 잠깐 기다려요
    }

    private void capture() {
        reader.capture(scanDone(false, null));
    }

    /** 글자 읽기가 끝나면: 손으로 누른 경우는 "읽는 중" 표시·안내를, 자동이면 조용히 */
    private ScreenReader.Done scanDone(boolean auto, java.util.function.Consumer<Boolean> found) {
        return new ScreenReader.Done() {
            @Override
            public void captured() {
                if (auto) return;
                showBubble();
                showBusy();                // 다 찍은 뒤에 띄워야 글자 읽기에 섞이지 않아요
            }

            @Override
            public void ok(JSONObject payload) {
                if (!auto) { scanning = false; showBubble(); }
                ensurePanel();
                match(payload.toString(), 0, auto, found);
            }

            @Override
            public void fail(String why) {
                if (auto) { if (found != null) found.accept(false); return; }
                scanning = false;
                hideBusy();
                showBubble();
                toast(why);
            }
        };
    }

    /** 자동 인식: 지금 손으로 읽는 중이거나 창을 펼쳐 보고 있으면 쉬어요 */
    private long scanAt;
    boolean busyForAuto() {
        if (scanning && android.os.SystemClock.uptimeMillis() - scanAt > 20000) {   // 읽기가 끝나지 않고 멈춘 경우 풀어요
            scanning = false;
            hideBusy();
            showBubble();
        }
        return scanning || open;
    }

    /** 자동 인식이 증강 화면을 찾았을 때. 이미 떠 있는 등급 딱지 자리는 가리고 읽어요. */
    void autoRead(android.graphics.Bitmap bmp, java.util.function.Consumer<Boolean> found) {
        if (busyForAuto()) { bmp.recycle(); if (found != null) found.accept(false); return; }
        try {
            if (!badges.isEmpty() && bmp.isMutable()) {
                android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
                android.graphics.Paint pt = new android.graphics.Paint();
                pt.setColor(0xFF000000);
                int[] at = new int[2];
                for (View v : badges) {
                    v.getLocationOnScreen(at);
                    cv.drawRect(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight(), pt);
                }
            }
        } catch (Exception ignored) { }
        try {
            if (reader == null) reader = new ScreenReader(this);
            reader.ocr(bmp, scanDone(true, found));
        } catch (Throwable t) {
            Crash.save(this, "자동 글자 읽기", t);
            if (found != null) found.accept(false);
        }
    }

    /** 자동 인식: 증강 화면이 사라졌어요 */
    void autoGone() {
        if (autoShown) clearBadges();
    }

    /** 읽은 글자를 웹 화면(app.js augMatch)에 넘겨 증강 이름과 맞춰요. */
    private void match(String payload, int tries, boolean auto, java.util.function.Consumer<Boolean> found) {
        if (!auto && tries == 8 && !open) showPanel();       // 웹 화면이 아직 준비 안 됐으면 창을 열어 깨워요
        web.evaluateJavascript("(window.augMatch && augMatch(" + payload + ")) || null", v -> {
            if (v == null || "null".equals(v)) {
                if (tries < 30) ui.postDelayed(() -> match(payload, tries + 1, auto, found), 250);
                else if (auto) { if (found != null) found.accept(false); }
                else { hideBusy(); toast("공략 자료를 아직 받지 못했어요"); }
                return;
            }
            if (!auto) hideBusy();
            try {
                JSONArray arr = new JSONArray(v);
                if (found != null) found.accept(arr.length() > 0);
                if (arr.length() == 0) {
                    if (!auto) toast("증강 이름을 찾지 못했어요. 증강 3개가 보일 때 다시 길게 눌러 주세요");
                } else if (open) {
                    if (!auto) web.evaluateJavascript("location.hash='#/scan'", null);
                } else {
                    showBadges(arr, auto);
                }
            } catch (Exception e) {
                if (!auto) toast("증강 이름을 찾지 못했어요");
            }
        });
    }

    private static int tierColor(String t) {
        switch (t) {
            case "S": return 0xFFFF5D5D;
            case "A": return 0xFFFF9F43;
            case "B": return 0xFFF6D743;
            case "C": return 0xFF7BD389;
            case "D": return 0xFF6EA8FF;
            default: return 0xFF2A2F3A;
        }
    }

    @SuppressWarnings("deprecation")
    private DisplayMetrics realScreen() {
        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        return m;
    }

    /**
     * 증강 카드 아래 리롤 버튼 바로 오른쪽에 등급 딱지를 띄워요.
     * TFT 모바일 증강 화면에서 리롤 버튼은 카드와 같은 가로 위치, 화면 높이의 약 87% 지점에 있어요.
     * 누르면 자세히 보기, 20초 뒤 저절로 사라져요.
     */
    private void showBadges(JSONArray arr, boolean auto) throws Exception {
        clearBadges();
        autoShown = auto;
        DisplayMetrics m = realScreen();
        int H = m.heightPixels;
        int reroll = Math.round(H * 0.075f);                  // 리롤 버튼 반지름 + 조금
        for (int i = 0; i < arr.length(); i++) {
            JSONObject a = arr.getJSONObject(i);
            String t = a.optString("t", "-");
            int cx = a.optInt("cx");
            // 옆 카드의 리롤 버튼을 가리지 않는 너비까지만 써요
            int gap = i + 1 < arr.length() ? arr.getJSONObject(i + 1).optInt("cx") - cx
                    : i > 0 ? cx - arr.getJSONObject(i - 1).optInt("cx") : Math.round(H * 0.47f);
            int maxW = Math.max(dp(110), gap - reroll * 2 - dp(6));
            if (i == arr.length() - 1)                       // 오른쪽 아래 큰 버튼(카드) 자리는 비워 둬요
                maxW = Math.max(dp(110), Math.min(maxW, m.widthPixels - Math.round(H * 0.21f) - (cx + reroll)));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);      // 위: 등급, 아래: 추천 덱
            row.setPadding(dp(4), dp(3), dp(8), dp(4));
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(head);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE6121419);
            bg.setCornerRadius(dp(10));
            bg.setStroke(dp(2), a.optBoolean("pin") ? 0xFF4F8CFF : tierColor(t));
            row.setBackground(bg);

            TextView tier = new TextView(this);
            tier.setText(t);
            tier.setTextColor("-".equals(t) ? 0xFFC8CDD6 : 0xFF111111);
            tier.setTypeface(Typeface.DEFAULT_BOLD);
            tier.setTextSize(15);
            tier.setGravity(Gravity.CENTER);
            GradientDrawable tb = new GradientDrawable();
            tb.setColor(tierColor(t));
            tb.setCornerRadius(dp(7));
            tier.setBackground(tb);
            head.addView(tier, new LinearLayout.LayoutParams(dp(24), dp(24)));
            int textW = maxW - dp(12);

            TextView label = new TextView(this);
            boolean none = "-".equals(t);
            label.setText((none ? "등급 없음" : t + "등급") + (a.optBoolean("pin") ? " · 고정 덱 추천" : ""));
            label.setTextColor(0xFFFFFFFF);
            label.setTextSize(13);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setMaxWidth(textW - dp(30));
            label.setPadding(dp(6), 0, 0, 0);
            head.addView(label);

            // 등급 밑에 추천 덱
            JSONArray rec = a.optJSONArray("rec");
            if (rec != null && rec.length() > 0) {
                boolean any = rec.getJSONObject(0).optBoolean("any");
                if (any) row.addView(small("범용 · 지금 상위 덱", 0xFF9AA1B0, textW));
                for (int r = 0; r < rec.length(); r++) {
                    JSONObject d = rec.getJSONObject(r);
                    String dt = d.optString("t", "-");
                    TextView dv = small("▸ " + d.optString("n") + ("-".equals(dt) ? "" : " " + dt), 0xFFE8EAF0, textW);
                    row.addView(dv);
                }
            }

            row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int bw = row.getMeasuredWidth(), bh = row.getMeasuredHeight();
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                    PixelFormat.TRANSLUCENT);
            if (Build.VERSION.SDK_INT >= 28)
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            lp.gravity = Gravity.TOP | Gravity.START;
            int rerollY = Math.round(H * 0.867f);
            int right = cx + reroll;                          // 리롤 버튼 오른쪽 가장자리 조금 바깥
            lp.x = right + bw <= m.widthPixels ? right : cx - reroll - bw;   // 자리가 없으면 왼쪽에
            lp.y = clamp(rerollY - bh / 2, 0, H - bh);
            // 딱지 바깥(증강 카드 등)을 누르면 딱지가 바로 사라져요
            row.setOnTouchListener((v, e) -> {
                if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {
                    // 자동으로 띄운 딱지는 증강 화면이 사라질 때 지워요 (리롤을 눌러도 그대로, 바뀐 카드는 다시 읽어요)
                    if (!autoShown) ui.postDelayed(() -> { if (!badgeDown) clearBadges(); }, 120);
                } else if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    badgeDown = true;
                } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    ui.postDelayed(() -> badgeDown = false, 200);
                }
                return false;
            });
            row.setOnClickListener(v -> {
                clearBadges();
                showPanel();
                web.evaluateJavascript("location.hash='#/scan'", null);
            });
            wm.addView(row, lp);
            badges.add(row);
        }
        if (!auto) ui.postDelayed(clearBadgesLater, 30000);   // 자동이면 증강 화면이 사라질 때 지워요
    }

    private TextView small(String text, int color, int maxW) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextColor(color);
        v.setTextSize(11);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setMaxWidth(maxW);
        v.setPadding(dp(2), dp(1), 0, 0);
        return v;
    }

    private void clearBadges() {
        ui.removeCallbacks(clearBadgesLater);
        autoShown = false;
        for (View v : badges) {
            try { wm.removeView(v); } catch (Exception ignored) { }
        }
        badges.clear();
    }

    // ---------- 펼친 창 ----------
    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    private void ensurePanel() {
        if (panel != null) return;
        panel = new FrameLayout(this);
        panel.setBackgroundResource(R.drawable.panel_bg);
        panel.setClipToOutline(true);
        web = Web.make(this);
        web.addJavascriptInterface(new Bridge(), "Overlay");
        web.setOnKeyListener((v, code, ev) -> {
            if (code == KeyEvent.KEYCODE_BACK && ev.getAction() == KeyEvent.ACTION_UP) {
                if (web.canGoBack()) web.goBack(); else hidePanel();
                return true;
            }
            return false;
        });
        panel.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 오른쪽 아래 모서리: 끌어서 창 크기 바꾸기
        ImageView handle = new ImageView(this);
        handle.setImageResource(R.drawable.ic_resize);
        handle.setPadding(dp(6), dp(6), dp(2), dp(2));
        panel.addView(handle, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.BOTTOM | Gravity.END));
        handle.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ow, oh;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ow = pp.width; oh = pp.height;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        DisplayMetrics m = screen();
                        int dx = (int) (e.getRawX() - sx);
                        if ((pp.gravity & Gravity.END) == Gravity.END) dx = -dx;   // 오른쪽에 붙은 창은 왼쪽으로 늘어나요
                        pp.width = clamp(ow + dx, dp(240), m.widthPixels - dp(8));
                        pp.height = clamp(oh + (int) (e.getRawY() - sy), dp(200), m.heightPixels - dp(8));
                        wm.updateViewLayout(panel, pp);
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        String k = landscape() ? "land" : "port";
                        prefs.edit().putInt(k + "W", pp.width).putInt(k + "H", pp.height).apply();
                        return true;
                }
                return false;
            }
        });

        // 창 바깥을 누르면 게임으로 그대로 전달돼요 (NOT_TOUCH_MODAL)
        pp = new WindowManager.LayoutParams(0, 0, type(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        pp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        web.loadUrl(Web.HOME + "?overlay=1#/comps");
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(v, Math.max(lo, hi)));
    }

    private void sizePanel() {
        DisplayMetrics m = screen();
        boolean land = landscape();
        int margin = dp(6);
        String k = land ? "land" : "port";
        int dw = land ? Math.min(Math.round(m.widthPixels * 0.46f), dp(460)) : m.widthPixels - margin * 2;
        int dh = land ? m.heightPixels - margin * 2 : Math.round(m.heightPixels * 0.72f);
        pp.width = clamp(prefs.getInt(k + "W", dw), dp(240), m.widthPixels - margin * 2);
        pp.height = clamp(prefs.getInt(k + "H", dh), dp(200), m.heightPixels - margin * 2);
        // 버튼이 오른쪽에 있으면 창도 오른쪽에서 열려요
        boolean right = bp.x + bp.width / 2 > m.widthPixels / 2;
        pp.gravity = Gravity.TOP | (right ? Gravity.END : Gravity.START);
        pp.x = margin;
        pp.y = margin;
    }

    private void togglePanel() {
        if (open) hidePanel(); else showPanel();
    }

    private void showPanel() {
        ensurePanel();
        sizePanel();
        if (panel.getParent() == null) wm.addView(panel, pp); else wm.updateViewLayout(panel, pp);
        bubble.setVisibility(View.GONE);
        open = true;
        hideTip();
        web.evaluateJavascript("window.refreshIfOld && refreshIfOld()", null);   // 30분 지났으면 자료 새로 받기
    }

    private void hidePanel() {
        if (panel != null && panel.getParent() != null) wm.removeView(panel);  // 웹 화면은 그대로 두어 다시 열 때 빨라요
        bubble.setVisibility(quiet ? View.GONE : View.VISIBLE);
        open = false;
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        clampBubble();
        if (bubble != null && bubble.getParent() != null) wm.updateViewLayout(bubble, bp);
        if (open && panel != null) {
            sizePanel();
            wm.updateViewLayout(panel, pp);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        try { prefs.edit().putBoolean("btn", false).apply(); } catch (Exception ignored) { }
        MainActivity.poke();
        instance = null;
        ScreenWatch.refresh();
        hideTrash();
        clearBadges();
        hideBusy();
        hideTip();
        if (reader != null) reader.release();
        try { if (panel != null && panel.getParent() != null) wm.removeView(panel); } catch (Exception ignored) { }
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) { }
        if (web != null) web.destroy();
        super.onDestroy();
    }

    /** 웹 화면이 부르는 곳: window.Overlay.collapse() */
    private class Bridge {
        @JavascriptInterface
        public void collapse() { ui.post(OverlayService.this::hidePanel); }

        @JavascriptInterface
        public void scan() { ui.post(OverlayService.this::startScan); }
    }
}
