package kr.sunbanggak.app;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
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
 * 게임 위에 떠 있는 육각형 버튼. 누르면 덱 목록·배치판 창이 펼쳐지고, 창의 × 를 누르면 다시 접혀요.
 * 게임 화면을 읽거나 게임에 손대지 않고, 공략 화면만 띄워요.
 */
public class OverlayService extends Service {
    static boolean running;
    private static final String CH = "overlay";
    private static final String STOP = "kr.sunbanggak.app.STOP";

    private WindowManager wm;
    private ImageView bubble;
    private WindowManager.LayoutParams bp;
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
                .setContentText("게임 위 육각형 버튼을 누르면 공략이 열려요")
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

    // ---------- 떠 있는 버튼 ----------
    @SuppressLint("ClickableViewAccessibility")
    private void addBubble() {
        bubble = new ImageView(this);
        bubble.setImageResource(R.drawable.ic_bubble);
        bubble.setAlpha(0.92f);
        bp = new WindowManager.LayoutParams(dp(50), dp(50), type(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.x = dp(6);
        bp.y = dp(90);
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy; boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY(); ox = bp.x; oy = bp.y; moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                        if (Math.abs(dx) > slop || Math.abs(dy) > slop) moved = true;
                        if (moved) {
                            bp.x = Math.max(0, ox + (int) dx);
                            bp.y = Math.max(0, oy + (int) dy);
                            wm.updateViewLayout(bubble, bp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) togglePanel();
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubble, bp);
    }

    // ---------- 펼친 창 ----------
    @SuppressLint("SetJavaScriptEnabled")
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
        // 창 바깥을 누르면 게임으로 그대로 전달돼요 (NOT_TOUCH_MODAL)
        pp = new WindowManager.LayoutParams(0, 0, type(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        pp.gravity = Gravity.TOP | Gravity.START;
        pp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        web.loadUrl(Web.HOME + "?overlay=1#/comps");
    }

    private void sizePanel() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        boolean land = m.widthPixels > m.heightPixels;
        int margin = dp(6);
        if (land) {
            pp.width = Math.min(Math.round(m.widthPixels * 0.46f), dp(460));
            pp.height = m.heightPixels - margin * 2;
        } else {
            pp.width = m.widthPixels - margin * 2;
            pp.height = Math.round(m.heightPixels * 0.72f);
        }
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
        if (open && panel != null) {
            sizePanel();
            wm.updateViewLayout(panel, pp);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        try { if (panel != null && panel.getParent() != null) wm.removeView(panel); } catch (Exception ignored) { }
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) { }
        if (web != null) web.destroy();
        super.onDestroy();
    }

    /** 웹 화면의 × 버튼이 부르는 곳 (window.Overlay.collapse()) */
    private class Bridge {
        @JavascriptInterface
        public void collapse() { ui.post(OverlayService.this::hidePanel); }
    }
}
