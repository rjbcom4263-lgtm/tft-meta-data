package kr.sunbanggak.app;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/** 안드로이드의 "화면 공유 허용" 창만 띄우고 바로 닫히는 투명 화면. */
public class CaptureActivity extends Activity {
    private static final int REQ = 7;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        Intent ask = Build.VERSION.SDK_INT >= 34
                ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())   // 전체 화면 (등급 표시 위치를 맞추려고)
                : m.createScreenCaptureIntent();
        try {
            startActivityForResult(ask, REQ);
        } catch (Exception e) {
            finish();
        }
    }

    @Override
    protected void onActivityResult(int req, int code, Intent data) {
        super.onActivityResult(req, code, data);
        Intent i = new Intent(this, OverlayService.class);
        if (req == REQ && code == RESULT_OK && data != null) {
            i.setAction(OverlayService.CONSENT).putExtra("code", code).putExtra("data", data);
        } else {
            i.setAction(OverlayService.DENIED);
        }
        startService(i);
        finish();
        overridePendingTransition(0, 0);
    }
}
