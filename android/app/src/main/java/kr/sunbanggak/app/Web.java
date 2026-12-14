package kr.sunbanggak.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

/** 앱 안에 넣어 둔 웹앱(assets/web)을 https 주소처럼 열어 주는 도우미. */
final class Web {
    static final String HOME = "https://appassets.androidplatform.net/assets/web/index.html";

    private Web() {}

    @SuppressLint("SetJavaScriptEnabled")
    static WebView make(Context ctx) {
        WebView w = new WebView(ctx);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // 덱 고정 같은 설정 저장
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        w.setBackgroundColor(0xFF0F1115);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(ctx))
                .build();
        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                // 바깥 링크는 브라우저로
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, u);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    view.getContext().startActivity(i);
                } catch (Exception ignored) { }
                return true;
            }
        });
        // 팀 코드 복사: window.Clip.copy("02...TFTSet19") -> 휴대폰 클립보드
        final Context app = ctx.getApplicationContext();
        w.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public boolean copy(String text) {
                try {
                    ClipboardManager cm = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("TFT 팀 코드", text));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        }, "Clip");
        return w;
    }
}
