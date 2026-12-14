package kr.sunbanggak.app;

import android.Manifest;
import android.app.Activity;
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
    static final String RELEASE_API = "https://api.github.com/repos/rjbcom4263-lgtm/tft-meta-data/releases/tags/app-main";
    static final String APK_URL = "https://github.com/rjbcom4263-lgtm/tft-meta-data/releases/download/app-main/sunbanggak.apk";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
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
        refresh();
    }

    private void refresh() {
        if (update.getVisibility() == View.VISIBLE) {
            toggle.setText(OverlayService.running ? "버튼 끄기" : Settings.canDrawOverlays(this) ? "게임 위 버튼 켜기" : "허용하러 가기");
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            hint.setText("게임 위에 버튼을 띄우려면 '다른 앱 위에 표시'를 허용해 주세요.");
            toggle.setText("허용하러 가기");
        } else if (OverlayService.running) {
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
        if (OverlayService.running) {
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
