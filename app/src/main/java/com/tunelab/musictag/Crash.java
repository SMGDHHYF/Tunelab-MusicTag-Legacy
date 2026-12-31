package com.tunelab.musictag;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 崩溃兜底：把最后一次未捕获异常的堆栈写进应用私有目录，
 * 设置页里可以查看、复制，方便定位老机型上的闪退。
 */
final class Crash {

    private static final String FILE = "last_crash.txt";

    static void install(final Context app) {
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    save(app, e);
                } catch (Throwable ignored) {
                }
                if (def != null) def.uncaughtException(t, e);
            }
        });
    }

    static void save(Context c, Throwable e) throws Exception {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("时间 " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date()));
        pw.println("系统 Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        pw.println("机型 " + Build.MANUFACTURER + " " + Build.MODEL +
                " / " + Build.DEVICE + " / " + Build.BRAND);
        pw.println("版本 " + versionName(c));
        pw.println();
        e.printStackTrace(pw);
        pw.flush();
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(new File(c.getFilesDir(), FILE));
            out.write(sw.toString().getBytes("UTF-8"));
        } finally {
            if (out != null) try { out.close(); } catch (Exception ignored) { }
        }
    }

    static String read(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return "";
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            return sb.toString();
        } catch (Exception e) {
            return "";
        } finally {
            if (r != null) try { r.close(); } catch (Exception ignored) { }
        }
    }

    static void clear(Context c) {
        try {
            new File(c.getFilesDir(), FILE).delete();
        } catch (Exception ignored) {
        }
    }

    private static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private Crash() {
    }
}