package kr.sunbanggak.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 앱을 열면 나오는 화면: 웹앱 전체 화면 + 아래 '게임 위 버튼' 켜기/끄기. */
public class MainActivity extends Activity {
    private WebView web;
    private Button toggle;
    private TextView hint;
    private Button update;
    private LinearLayout autoBar;
    private TextView autoText;
    private Button autoBtn;
    static final String RELEASE_API = "https://api.github.com/repos/rjbcom4263-lgtm/tft-meta-data/releases/tags/app-main";
    static final String APK_URL = "https://github.com/rjbcom4263-lgtm/tft-meta-data/releases/download/app-main/sunbanggak.apk";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Crash.install(this);
        getWindow().setStatusBarColor(0xFF0F1115);
        getWindow().setNavigationBarColor(0xFF12141A);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0F1115);

        web = Web.make(this);
        root.addView(web, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(10);
        bar.setPadding(p, p / 2, p, p / 2);
        bar.setBackgroundColor(0xFF181B22);

        hint = new TextView(this);
        hint.setTextColor(0xFF9AA1B0);
        hint.setTextSize(12);
        bar.addView(hint, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        update = new Button(this);           // 새 버전이 있을 때만 보여요
        update.setAllCaps(false);
        update.setText("업데이트");
        update.setTextColor(Color.WHITE);
        update.setBackgroundColor(0xFF2FAE66);
        update.setPadding(dp(12), 0, dp(12), 0);
        update.setVisibility(View.GONE);
        update.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL))));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        ulp.rightMargin = dp(6);
        bar.addView(update, ulp);

        toggle = new Button(this);
        toggle.setAllCaps(false);
        toggle.setTextColor(Color.WHITE);
        toggle.setBackgroundColor(0xFF5B9CFF);
        toggle.setPadding(dp(14), 0, dp(14), 0);
        toggle.setOnClickListener(this::onToggle);
        bar.addView(toggle, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40)));
        // 증강 자동 인식 (안드로이드 11 이상)
        autoBar = new LinearLayout(this);
        autoBar.setOrientation(LinearLayout.HORIZONTAL);
        autoBar.setGravity(Gravity.CENTER_VERTICAL);
        autoBar.setPadding(p, p / 2, p, 0);
        autoBar.setBackgroundColor(0xFF181B22);
        autoText = new TextView(this);
        autoText.setTextColor(0xFF9AA1B0);
        autoText.setTextSize(12);
        autoBar.addView(autoText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        autoBtn = new Button(this);
        autoBtn.setAllCaps(false);
        autoBtn.setTextColor(Color.WHITE);
        autoBtn.setBackgroundColor(0xFF2A2F3A);
        autoBtn.setPadding(dp(12), 0, dp(12), 0);
        autoBtn.setOnClickListener(this::onAuto);
        autoBar.addView(autoBtn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)));
        autoBar.setVisibility(ScreenWatch.available() ? View.VISIBLE : View.GONE);
        root.addView(autoBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        web.loadUrl(Web.HOME + "#/comps");

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        checkUpdate();
    }

    /** 내려받기 링크의 최신 앱 번호(#N)가 지금 앱보다 크면 "업데이트" 버튼을 보여 줘요. */
    private void checkUpdate() {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(RELEASE_API).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "sunbanggak-app");
                if (c.getResponseCode() != 200) return;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                }
                String name = new JSONObject(out.toString("UTF-8")).optString("name");
                Matcher m = Pattern.compile("#(\\d+)").matcher(name);
                if (!m.find()) return;
                long latest = Long.parseLong(m.group(1));
                long mine = Build.VERSION.SDK_INT >= 28
                        ? getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode()
                        : getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
                if (latest > mine) runOnUiThread(() -> {
                    update.setVisibility(View.VISIBLE);
                    hint.setText("새 버전이 나왔어요. '업데이트'를 눌러 받아 설치하세요.");
                    hint.setTextColor(0xFF7BD389);
                });
            } catch (Exception ignored) { }
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        live = this;
        refresh();
    }

    @Override
    protected void onPause() {
        if (live == this) live = null;
        super.onPause();
    }

    private static MainActivity live;

    /** 버튼·자동 인식 상태가 바뀌면 앱 화면 글자를 고쳐요 */
    static void poke() {
        MainActivity a = live;
        if (a != null) a.runOnUiThread(a::refresh);
    }

    private static final int[] STEPS = {1, 2, 3, 5, 0};

    private void refreshAuto() {
        if (!ScreenWatch.available()) return;
        String crash = Crash.last(this);
        if (!crash.isEmpty()) {
            autoText.setText("순방각이 멈춘 기록이 있어요 (" + crash.substring(0, Math.min(14, crash.length())) + ") · 복사해서 보내 주시면 고칠게요");
            autoText.setTextColor(0xFFFF9F43);
            autoBtn.setText("오류 복사");
            autoBtn.setOnClickListener(x -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("순방각 오류", crash));
                android.widget.Toast.makeText(this, "오류 내용을 복사했어요. 채팅에 붙여 넣어 주세요", android.widget.Toast.LENGTH_LONG).show();
                Crash.clear(this);
                autoBtn.setOnClickListener(this::onAuto);
                refreshAuto();
            });
            return;
        }
        autoBtn.setOnClickListener(this::onAuto);
        if (!ScreenWatch.enabled(this)) {
            autoText.setText("증강 자동 인식: 꺼짐 · 켜 두면 화면 공유 없이 증강 등급이 저절로 떠요");
            autoText.setTextColor(0xFF9AA1B0);
            autoBtn.setText("켜는 방법");
            return;
        }
        if (ScreenWatch.instance == null) {
            autoText.setText("증강 자동 인식: 설정은 켜져 있는데 연결이 안 됐어요 · 접근성에서 껐다가 다시 켜 주세요");
            autoText.setTextColor(0xFFFF9F43);
            autoBtn.setText("접근성 열기");
            autoBtn.setOnClickListener(x -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            return;
        }
        autoBtn.setOnClickListener(this::onAuto);
        int sec = ScreenWatch.seconds(this);
        autoText.setText(sec > 0 ? "증강 자동 인식: 켜짐 · TFT 중에 " + sec + "초마다 확인해요 (상태는 알림창에)"
                : "증강 자동 인식: 쉬는 중 · 버튼을 길게 누를 때만 읽어요 (화면 공유 없이)");
        autoText.setTextColor(sec > 0 ? 0xFF7BD389 : 0xFF9AA1B0);
        autoBtn.setText(sec > 0 ? "간격 " + sec + "초" : "쉬는 중");
    }

    private void onAuto(View v) {
        if (!ScreenWatch.enabled(this)) {
            String steps = "1. 아래 '접근성 설정 열기'를 눌러요\n"
                    + "2. '설치된 앱'(또는 '다운로드한 앱')에서 '순방각 증강 자동 인식'을 눌러요\n"
                    + "3. 켜고 '허용'을 눌러요\n\n"
                    + "켜려고 할 때 '제한된 설정'이라며 막히면(안드로이드 13 이상, 플레이스토어 밖에서 받은 앱):\n"
                    + "'앱 정보 열기' › 오른쪽 위 ⋮ › '제한된 설정 허용'을 누른 뒤 다시 해 주세요.\n\n"
                    + "안드로이드가 '화면의 모든 내용을 볼 수 있다'고 경고하는데, 이 기능의 원래 경고예요. "
                    + "순방각은 TFT를 할 때만 몇 초에 한 번 화면을 보고, 찍은 화면은 휴대폰 밖으로 보내지 않아요.";
            AlertDialog.Builder d = new AlertDialog.Builder(this)
                    .setTitle("증강 자동 인식 켜기")
                    .setMessage(steps)
                    .setPositiveButton("접근성 설정 열기", (x, y) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                    .setNegativeButton("닫기", null);
            if (Build.VERSION.SDK_INT >= 33)
                d.setNeutralButton("앱 정보 열기", (x, y) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));
            d.show();
            return;
        }
        int sec = ScreenWatch.seconds(this), next = STEPS[0];
        for (int i = 0; i < STEPS.length; i++) if (STEPS[i] == sec) next = STEPS[(i + 1) % STEPS.length];
        ScreenWatch.prefs(this).edit().putInt(ScreenWatch.PREF_SEC, next).apply();
        ScreenWatch.refresh();
        refreshAuto();
    }

    private void refresh() {
        refreshAuto();
        if (update.getVisibility() == View.VISIBLE) {
            toggle.setText(OverlayService.shown() ? "버튼 끄기" : Settings.canDrawOverlays(this) ? "게임 위 버튼 켜기" : "허용하러 가기");
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            hint.setText("게임 위에 버튼을 띄우려면 '다른 앱 위에 표시'를 허용해 주세요.");
            toggle.setText("허용하러 가기");
        } else if (OverlayService.shown()) {
            hint.setText("게임 위 버튼이 켜져 있어요. TFT를 켜고 버튼을 누르세요.");
            toggle.setText("버튼 끄기");
        } else {
            hint.setText("TFT 하면서 덱·배치·증강 등급을 바로 볼 수 있어요.");
            toggle.setText("게임 위 버튼 켜기");
        }
    }

    private void onToggle(View v) {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent i = new Intent(this, OverlayService.class);
        if (OverlayService.shown()) {
            stopService(i);
        } else {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            moveTaskToBack(true);   // 바로 게임으로 돌아가기 쉽게
        }
        web.postDelayed(this::refresh, 300);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
