package kr.sunbanggak.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 앱이 멈추면 원인을 휴대폰 안에만 적어 둬요. 앱 첫 화면에서 보고 복사할 수 있어요. */
final class Crash {
    private static boolean installed;

    static synchronized void install(Context c) {
        if (installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            save(app, "멈춤", e);
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    /** 멈추지는 않았지만 잡아낸 오류도 적어 둬요 */
    static void save(Context c, String where, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            String s = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(new Date()) + " [" + where + "] " + sw;
            if (s.length() > 3000) s = s.substring(0, 3000);
            prefs(c).edit().putString("crash", s).commit();
        } catch (Throwable ignored) { }
    }

    static String last(Context c) { return prefs(c).getString("crash", ""); }

    static void clear(Context c) { prefs(c).edit().remove("crash").apply(); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("crash", Context.MODE_PRIVATE); }
}
