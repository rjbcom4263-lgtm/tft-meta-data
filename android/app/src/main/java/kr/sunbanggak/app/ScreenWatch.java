package kr.sunbanggak.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 증강 자동 인식 (안드로이드 11 이상, 접근성에서 한 번 켜 두면 돼요).
 *
 * - TFT가 화면 맨 앞에 있을 때만 몇 초에 한 번 화면을 한 장 찍어요. 다른 앱일 때는 아무것도 안 해요.
 * - 찍은 화면은 글자를 읽지 않고, 리롤 버튼(금색 동그라미 3개)과 카드 몸통(어두운 색) 자리의 점 몇백 개만 봐서
 *   "증강 고르는 화면인가"만 판단해요. 아주 가벼워요.
 * - 증강 화면일 때만 글자를 읽어(OCR) 등급을 띄우고, 리롤로 카드가 바뀌면 다시 읽어요. 화면이 사라지면 등급도 지워요.
 * - 화면은 휴대폰 밖으로 보내지 않아요. 게임에 손대지 않아요(누르기·입력 없음).
 */
@android.annotation.TargetApi(30)
public class ScreenWatch extends AccessibilityService {
    static ScreenWatch instance;
    static final String PREF_SEC = "autoSec";     // 확인 간격(초). 0이면 자동 인식 끔
    static final int DEFAULT_SEC = 1;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private String fg = "";
    private boolean loop;
    private boolean shooting;
    private long shotAt;              // 마지막으로 찍기 시작한 때 (답이 안 오면 풀어 주려고)

    // 증강 화면 상태
    private boolean onAug;
    private float[] cards;            // 카드(리롤 버튼) 가로 위치
    private float goldY;              // 리롤 버튼 세로 위치 (화면 높이 비율)
    private float[] lastCards;        // 지난번 증강 화면의 카드 자리 (리롤을 다 써서 금색이 없을 때 쓰려고)
    private float lastGoldY;
    private int lastW, lastH;
    private int miss;
    private int[] sig, pending;       // 카드 그림 자리의 밝기 (리롤로 바뀌었는지 보기)
    private int reads;                // 같은 화면에서 글자 읽기를 몇 번 했는지

    static boolean available() { return Build.VERSION.SDK_INT >= 30; }

    /** 설정의 접근성 목록에서 켜져 있는지 */
    static boolean enabled(Context c) {
        if (instance != null) return true;
        try {
            android.view.accessibility.AccessibilityManager am =
                    (android.view.accessibility.AccessibilityManager) c.getSystemService(ACCESSIBILITY_SERVICE);
            if (am != null)
                for (android.accessibilityservice.AccessibilityServiceInfo i :
                        am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK))
                    if (i.getId() != null && i.getId().startsWith(c.getPackageName() + "/")) return true;
        } catch (Throwable ignored) { }
        try {
            String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return s != null && s.contains(c.getPackageName() + "/");
        } catch (Throwable t) { return false; }
    }

    static int seconds(Context c) {
        SharedPreferences p = c.getSharedPreferences("overlay", MODE_PRIVATE);
        if (p.getInt("autoSecV", 0) < 2) {               // 예전 기본값(3초)에서 1초로 바꿨어요
            p.edit().putInt("autoSecV", 2).putInt(PREF_SEC, p.getInt(PREF_SEC, DEFAULT_SEC) == 0 ? 0 : DEFAULT_SEC).apply();
        }
        return p.getInt(PREF_SEC, DEFAULT_SEC);
    }

    @Override
    protected void onServiceConnected() {
        Crash.install(this);
        instance = this;
        update();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        try { onEvent(e); } catch (Throwable t) { Crash.save(this, "접근성 이벤트", t); }
    }

    private void onEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String pkg = e.getPackageName().toString();
        // 내 창(버튼·딱지), 알림창, 키보드, 게임 위에 뜨는 작은 창(게임 부스터 등)은 "앞에 있는 앱"으로 치지 않아요
        if (pkg.equals(getPackageName()) || pkg.equals("com.android.systemui") || isKeyboard(pkg)) return;
        CharSequence cls = e.getClassName();
        if (!isTft(pkg) && (cls == null || !cls.toString().contains("Activity"))) return;
        fg = pkg;
    }

    private java.util.Set<String> keyboards;

    /** 키보드 앱인지 (설정값을 직접 읽으면 안드로이드 14부터 막혀서, 키보드 목록 API로 확인해요) */
    private boolean isKeyboard(String pkg) {
        if (keyboards == null) {
            java.util.Set<String> ks = new java.util.HashSet<>();
            try {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null)
                    for (android.view.inputmethod.InputMethodInfo i : imm.getInputMethodList()) ks.add(i.getPackageName());
            } catch (Throwable ignored) { }
            keyboards = ks;
        }
        return keyboards.contains(pkg) || pkg.contains("inputmethod") || pkg.contains("keyboard");
    }

    static boolean isTft(String pkg) {
        return pkg != null && pkg.contains("teamfighttactics");
    }

    /** 지금 맨 앞 앱: 화면의 앱 창 목록에서 직접 확인하고, 못 하면 마지막으로 바뀐 앱 */
    private String frontApp() {
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                if (!w.isActive() && !w.isFocused()) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                CharSequence p = r.getPackageName();
                if (p != null && !p.toString().equals(getPackageName())) return p.toString();
            }
        } catch (Exception ignored) { }
        return fg;
    }

    /** 버튼이 켜져 있고 자동 인식을 쓰는 동안 계속 돌아요. TFT가 앞에 없으면 화면은 찍지 않아요. */
    void update() {
        boolean want = available() && seconds(this) > 0;   // 떠 있는 버튼이 없어도 돌아요
        if (want && !loop) {
            loop = true;
            main.postDelayed(tick, 1000);
        } else if (!want && loop) {
            loop = false;
            main.removeCallbacks(tick);
            leave();
        }
        if (!want && OverlayService.instance != null)
            OverlayService.instance.setAutoStatus(seconds(this) > 0 ? "" : "증강 자동 인식: 쉬는 중 · 길게 누르면 읽어요");
    }

    static void refresh() {
        if (instance != null) instance.main.post(instance::update);
    }

    private int found, fails;
    private long notTftSince, startedAt;

    /** 버튼이 꺼져 있으면 등급 딱지만 띄울 수 있게 순방각을 조용히 켜요 */
    private void startQuiet() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - startedAt < 10000) return;            // 막 켰으면 기다려요
        startedAt = now;
        android.content.Intent i = new android.content.Intent(this, OverlayService.class).setAction(OverlayService.QUIET);
        try {
            startForegroundService(i);
        } catch (Throwable t) {
            try { startService(i); } catch (Throwable t2) { Crash.save(this, "자동 인식 시작", t2); }
        }
    }

    private void status(String s) {
        OverlayService o = OverlayService.instance;
        if (o != null) o.setAutoStatus(s);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!loop) return;
            try { step(); } catch (Throwable t) {
                Crash.save(ScreenWatch.this, "자동 확인", t);
                main.postDelayed(this, 5000);
            }
        }

        private void step() {
            int sec = Math.max(1, seconds(ScreenWatch.this));
            String front = frontApp();
            long now = android.os.SystemClock.uptimeMillis();
            if (!isTft(front)) {
                if (onAug) leave();
                if (notTftSince == 0) notTftSince = now;
                // 버튼 없이 켰던 순방각은 TFT를 1분 넘게 안 하면 꺼요 (배터리)
                if (now - notTftSince > 60000 && OverlayService.quietRunning() && !OverlayService.instance.busyForAuto())
                    OverlayService.instance.stopSelf();
                status("증강 자동 인식: TFT를 기다리는 중" + (front == null || front.isEmpty() ? "" : " (지금 앞: " + front + ")"));
                main.postDelayed(this, Math.max(3, sec) * 1000L);
                return;
            }
            notTftSince = 0;
            OverlayService o = OverlayService.instance;
            if (o == null) {
                startQuiet();
                main.postDelayed(this, 1500);
                return;
            }
            if (o.busyForAuto()) {
                status("증강 자동 인식: 잠깐 쉬는 중 (순방각 창이 열려 있거나 읽는 중이에요)");
                main.postDelayed(this, sec * 1000L);
                return;
            }
            if (shooting && android.os.SystemClock.uptimeMillis() - shotAt > 5000) shooting = false;
            if (o != null && !shooting) shot(bmp -> {
                if (bmp == null) {
                    fails++;
                    status("증강 자동 인식: 화면을 찍지 못했어요 (" + fails + "번)");
                    return;
                }
                fails = 0;
                later(() -> analyze(bmp));
            });
            if (fails == 0) status("증강 자동 인식: TFT 확인 중 · " + sec + "초마다" + (onAug ? " · 증강 화면!" : "")
                    + (found > 0 ? " · 찾은 증강 화면 " + found + "번" : ""));
            main.postDelayed(this, onAug ? 500 : sec * 1000L);
        }
    };

    /** 화면 한 장 (소프트웨어 비트맵). 실패하면 null. 메인 스레드에서 불러요. */
    void shot(Consumer<Bitmap> done) {
        if (shooting && android.os.SystemClock.uptimeMillis() - shotAt > 5000) shooting = false;   // 답이 안 온 채 멈춘 경우
        if (!available() || shooting) { done.accept(null); return; }
        shooting = true;
        shotAt = android.os.SystemClock.uptimeMillis();
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, bg, new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult r) {
                    Bitmap sw = null;
                    try {
                    try (HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw != null) {
                            sw = hw.copy(Bitmap.Config.ARGB_8888, true);   // 등급 딱지 자리를 가릴 수 있게 고칠 수 있는 그림으로
                            hw.recycle();
                        }
                    } catch (Exception ignored) { }
                    } catch (Throwable t) { Crash.save(ScreenWatch.this, "화면 찍기", t); }
                    final Bitmap out = sw;
                    main.post(() -> { shooting = false; done.accept(out); });
                }

                @Override
                public void onFailure(int code) {
                    main.post(() -> { shooting = false; done.accept(null); });
                }
            });
        } catch (Exception e) {
            shooting = false;
            done.accept(null);
        }
    }

    // ---------- 증강 화면 알아보기 (bg 스레드) ----------
    /** 뒤에서 할 일: 서비스가 끝났거나 오류가 나도 앱이 멈추지 않게 */
    private void later(Runnable r) {
        try {
            bg.execute(() -> {
                try { r.run(); } catch (Throwable t) { Crash.save(this, "화면 분석", t); }
            });
        } catch (Throwable ignored) { }
    }

    private void analyze(Bitmap b) {
        if (b == null) return;
        boolean keep = false;
        try {
            if (!onAug) {
                float[] found = detect(b);
                if (found != null) {
                    this.found++;
                    onAug = true;
                    cards = found;
                    miss = 0;
                    reads = 0;
                    sig = null;
                    pending = signature(b, cards);
                    // 바로 한 번 읽어요 (카드가 아직 넘어가는 중이었으면 다음 확인에서 바뀐 걸 보고 다시 읽어요)
                    reads = 1;
                    sig = pending;
                    pending = null;
                    keep = true;
                    main.post(() -> {
                        OverlayService o = OverlayService.instance;
                        if (o == null) { b.recycle(); return; }
                        o.autoRead(b, ok -> { if (!ok) later(() -> sig = null); });
                    });
                }
                return;
            }
            if (!still(b)) {
                if (++miss >= 2) main.post(this::leave);
                return;
            }
            miss = 0;
            int[] now = signature(b, cards);
            if (pending != null && diff(now, pending) < 18) {
                // 두 번 연속 같으면(카드 넘기는 중이 아니면) 읽어요. 이미 읽은 화면과 같으면 그대로 둬요.
                if (sig == null || diff(now, sig) >= 18) {
                    if (reads < 10) {
                        reads++;
                        sig = now;
                        pending = null;
                        keep = true;
                        main.post(() -> {
                            OverlayService o = OverlayService.instance;
                            if (o == null) { b.recycle(); return; }
                            o.autoRead(b, ok -> { if (!ok) later(() -> sig = null); });
                        });
                    }
                }
            } else {
                pending = now;
            }
        } finally {
            if (!keep) b.recycle();
        }
    }

    private void leave() {
        boolean was = onAug;
        onAug = false;
        cards = null;
        sig = pending = null;
        if (was && OverlayService.instance != null) OverlayService.instance.autoGone();
    }

    private static boolean gold(int c) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
        return r > 150 && g > 100 && bl < 110 && r - bl > 80 && r >= g;
    }

    private static boolean dark(int c) {
        return ((c >> 16) & 255) + ((c >> 8) & 255) + (c & 255) < 180;
    }

    /** 화면 아래쪽 한 줄씩 보면서 금색 동그라미 3개가 같은 간격으로 있고 그 위 카드가 어두우면 증강 화면 */
    private float[] detect(Bitmap b) {
        int W = b.getWidth(), H = b.getHeight();
        if (W < H) return null;                      // TFT는 가로 화면
        int[] row = new int[W];
        int step = Math.max(1, W / 600);
        for (int k = 0; k <= 14; k++) {
            float yf = 0.80f + 0.01f * k;
            b.getPixels(row, 0, W, 0, (int) (H * yf), W, 1);
            float[] s = new float[12], e = new float[12];
            int n = 0, start = -1;
            for (int x = 0; x < W; x += step) {
                boolean g = gold(row[x]);
                if (g && start < 0) start = x;
                if ((!g || x + step >= W) && start >= 0) {
                    if (n > 0 && start - e[n - 1] < H * 0.03f) e[n - 1] = x;
                    else if (n < 12) { s[n] = start; e[n] = x; n++; }
                    start = -1;
                }
            }
            // 금색 덩어리 중 같은 간격으로 놓인 3개를 찾아요 (떠 있는 순방각 버튼 등 다른 금색이 섞여도 괜찮게)
            float[] cand = new float[12];
            int m = 0;
            for (int i = 0; i < n; i++) {
                float w = e[i] - s[i];
                if (w < H * 0.03f || w > H * 0.14f) continue;
                cand[m++] = (s[i] + e[i]) / 2;
            }
            for (int i = 0; i < m; i++)
                for (int j = i + 1; j < m; j++)
                    for (int l = j + 1; l < m; l++) {
                        float d1 = cand[j] - cand[i], d2 = cand[l] - cand[j];
                        if (d1 < H * 0.3f || Math.abs(d1 - d2) > H * 0.06f) continue;
                        float[] c = {cand[i], cand[j], cand[l]};
                        if (darkShare(b, c) < 0.7f) continue;
                        goldY = yf;
                        lastCards = c; lastGoldY = yf; lastW = W; lastH = H;
                        return c;
                    }
        }
        // 금색 버튼이 하나도 없어도(리롤을 다 씀) 지난번 자리에 버튼과 어두운 카드가 그대로면 증강 화면이에요
        if (lastCards != null && lastW == W && lastH == H
                && buttonsAt(b, lastCards, lastGoldY) && darkShare(b, lastCards) >= 0.75f) {
            goldY = lastGoldY;
            return lastCards.clone();
        }
        return null;
    }

    private static float darkShare(Bitmap b, float[] c) {
        int H = b.getHeight(), W = b.getWidth(), n = 0, t = 0;
        for (float cx : c)
            for (float dx = -0.1f; dx <= 0.101f; dx += 0.05f)
                for (float yy = 0.45f; yy <= 0.551f; yy += 0.05f) {
                    int x = Math.round(cx + dx * H), y = Math.round(H * yy);
                    if (x < 0 || x >= W) continue;
                    t++;
                    if (dark(b.getPixel(x, y))) n++;
                }
        return t == 0 ? 0 : (float) n / t;
    }

    /** 이미 찾은 자리에 리롤 버튼 3개와 어두운 카드가 그대로 있는지 (등급 딱지가 옆에 떠도 괜찮게 그 자리만 봐요) */
    private boolean still(Bitmap b) {
        return cards != null && buttonsAt(b, cards, goldY) && darkShare(b, cards) >= 0.6f;
    }

    /** 리롤을 다 쓴 버튼: 어두운 회청색 (예: 29,35,40) */
    private static boolean usedButton(int c) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, bl = c & 255;
        int mx = Math.max(r, Math.max(g, bl)), mn = Math.min(r, Math.min(g, bl));
        return mx < 75 && mn > 10 && bl >= r && mx - mn < 25;
    }

    /** 세 카드 아래 모두 리롤 버튼(금색이든, 다 써서 회색이든)이 있는지. gy는 버튼 윗부분이라 조금 아래까지 봐요. */
    private static boolean buttonsAt(Bitmap b, float[] cards, float gy) {
        int W = b.getWidth(), H = b.getHeight();
        if (W < H) return false;
        int r = Math.round(H * 0.02f);
        for (float cx : cards) {
            boolean seen = false;
            for (int k = -1; k <= 7 && !seen; k++) {
                int y = Math.round(H * (gy + 0.01f * k));
                if (y < 0 || y >= H) continue;
                int g = 0, u = 0, all = 0;
                for (int j = -2; j <= 2; j++) {
                    int x = Math.round(cx + r * j / 2f);
                    if (x < 0 || x >= W) continue;
                    all++;
                    int c = b.getPixel(x, y);
                    if (gold(c)) g++;
                    else if (usedButton(c)) u++;
                }
                seen = g > 0 || (all > 0 && u == all);   // 금색이 보이거나, 다 쓴 버튼 색으로 꽉 차 있으면
            }
            if (!seen) return false;
        }
        return true;
    }

    /** 카드 그림 자리(카드마다 6x6점)의 밝기 */
    private static int[] signature(Bitmap b, float[] c) {
        int H = b.getHeight(), W = b.getWidth();
        int[] out = new int[c.length * 36];
        int k = 0;
        for (float cx : c)
            for (int j = 0; j < 6; j++)
                for (int i = 0; i < 6; i++) {
                    int x = Math.round(cx + (-0.09f + 0.12f * i / 5f) * H), y = Math.round(H * (0.28f + 0.14f * j / 5f));
                    int p = x >= 0 && x < W ? b.getPixel(x, y) : 0;
                    out[k++] = (((p >> 16) & 255) * 3 + ((p >> 8) & 255) * 6 + (p & 255)) / 10;
                }
        return out;
    }

    /** 카드별 평균 밝기 차이 중 가장 큰 값 (카드 하나만 리롤해도 알아요) */
    private static int diff(int[] a, int[] b) {
        if (a == null || b == null || a.length != b.length) return 999;
        int worst = 0;
        for (int c = 0; c + 36 <= a.length; c += 36) {
            long s = 0;
            for (int i = c; i < c + 36; i++) s += Math.abs(a[i] - b[i]);
            worst = Math.max(worst, (int) (s / 36));
        }
        return worst;
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        instance = null;
        loop = false;
        main.removeCallbacks(tick);
        leave();
        try { bg.shutdown(); } catch (Throwable ignored) { }
        super.onDestroy();
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("overlay", MODE_PRIVATE); }
}
