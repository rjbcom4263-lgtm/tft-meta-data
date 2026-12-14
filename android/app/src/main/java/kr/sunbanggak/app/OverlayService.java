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

/**
 * 게임 위에 떠 있는 육각형 버튼.
 * - 누르면 공략 창이 펼쳐지고, 창의 × 로 접혀요.
 * - 끌어서 옮기고, 화면 아래 × 칸에 놓으면 꺼져요. 그 밖에 놓으면 가까운 가장자리에 붙어요.
 * - 창 오른쪽 아래 모서리를 끌면 창 크기가 바뀌어요. 위치·크기는 기억해요.
 * 게임 화면을 읽거나 게임에 손대지 않고, 공략 화면만 띄워요.
 */
public class OverlayService extends Service {
    static boolean running;
    private static final String CH = "overlay";
    private static final String STOP = "kr.sunbanggak.app.STOP";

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

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        prefs = getSharedPreferences("overlay", MODE_PRIVATE);
        startAsForeground();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        addBubble();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void startAsForeground() {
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
        Notification n = nb.setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("순방각 버튼이 켜져 있어요")
                .setContentText("버튼을 화면 아래 × 로 끌어 놓으면 꺼져요")
                .setContentIntent(openApp)
                .addAction(new Notification.Action.Builder(null, "끄기", stop).build())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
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
        bubble.setImageResource(R.drawable.ic_bubble);
        bubble.setAlpha(0.92f);
        int size = dp(50);
        bp = new WindowManager.LayoutParams(size, size, type(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.x = prefs.getInt("bx", dp(6));
        bp.y = prefs.getInt("by", dp(90));
        clampBubble();
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy; boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = bp.x; oy = bp.y; moved = false;
                        bubble.setAlpha(1f);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                        if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                            moved = true;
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
                        bubble.setAlpha(0.92f);
                        if (!moved) {
                            togglePanel();
                            return true;
                        }
                        boolean drop = overTrash;
                        hideTrash();
                        if (drop) {
                            stopSelf();        // × 칸에 놓으면 꺼져요
                        } else {
                            snapToEdge();
                        }
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubble, bp);
    }

    private void clampBubble() {
        DisplayMetrics m = screen();
        bp.x = Math.max(0, Math.min(bp.x, m.widthPixels - bp.width));
        bp.y = Math.max(0, Math.min(bp.y, m.heightPixels - bp.height));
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
    }

    private void hidePanel() {
        if (panel != null && panel.getParent() != null) wm.removeView(panel);  // 웹 화면은 그대로 두어 다시 열 때 빨라요
        bubble.setVisibility(View.VISIBLE);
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
        hideTrash();
        try { if (panel != null && panel.getParent() != null) wm.removeView(panel); } catch (Exception ignored) { }
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) { }
        if (web != null) web.destroy();
        super.onDestroy();
    }

    /** 웹 화면이 부르는 곳: window.Overlay.collapse() */
    private class Bridge {
        @JavascriptInterface
        public void collapse() { ui.post(OverlayService.this::hidePanel); }
    }
}
