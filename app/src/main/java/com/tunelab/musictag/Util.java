package com.tunelab.musictag;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.Window;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

public class Util {

    public static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static String queryName(Context c, Uri uri) {
        String name = null;
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(uri, null, null, null, null);
            if (cur != null && cur.moveToFirst()) {
                int idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = cur.getString(idx);
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        if (name == null || name.isEmpty()) {
            String p = uri.getLastPathSegment();
            name = p == null ? "未命名" : p;
        }
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        return name;
    }

    public static long querySize(Context c, Uri uri) {
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(uri, null, null, null, null);
            if (cur != null && cur.moveToFirst()) {
                int idx = cur.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cur.isNull(idx)) return cur.getLong(idx);
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return -1;
    }

    public static String humanSize(long bytes) {
        if (bytes < 0) return "";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / 1024.0 / 1024.0);
    }

    /** 尽量正确地把字节解码成文本：UTF-8 优先，失败回退 GBK（老歌词文件常见）。 */
    public static String decodeText(byte[] b) {
        if (b == null || b.length == 0) return "";
        int off = 0;
        if (b.length >= 3 && (b[0] & 0xff) == 0xEF && (b[1] & 0xff) == 0xBB && (b[2] & 0xff) == 0xBF) off = 3;
        try {
            java.nio.charset.CharsetDecoder dec = java.nio.charset.Charset.forName("UTF-8").newDecoder();
            dec.onMalformedInput(java.nio.charset.CodingErrorAction.REPORT);
            dec.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT);
            return dec.decode(java.nio.ByteBuffer.wrap(b, off, b.length - off)).toString();
        } catch (Exception ignored) {
        }
        try {
            return new String(b, off, b.length - off, "GBK");
        } catch (Exception e) {
            return new String(b, off, b.length - off);
        }
    }


    // ---------------------------------------------------------------- 外观

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("app", Context.MODE_PRIVATE);
    }

    public static int themeMode(Context c) {
        return prefs(c).getInt("theme_mode", THEME_SYSTEM);
    }

    public static boolean isDark(Context c) {
        int mode = themeMode(c);
        if (mode == THEME_DARK) return true;
        if (mode == THEME_LIGHT) return false;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static final java.util.WeakHashMap<Activity, Integer> APPLIED =
            new java.util.WeakHashMap<Activity, Integer>();

    /** 主题在别的页面被改过时，回到这个页面自动重建，避免停在旧配色上。 */
    public static void syncTheme(Activity a) {
        Integer used = APPLIED.get(a);
        if (used != null && used != themeMode(a)) {
            APPLIED.put(a, themeMode(a));
            try {
                a.recreate();
            } catch (Exception ignored) {
            }
        }
    }

    /** 按偏好强制浅/深色：直接改这个 Activity 的资源配置，setContentView 之前调用。 */
    public static void applyTheme(Activity a) {
        int mode = themeMode(a);
        APPLIED.put(a, mode);
        if (mode == THEME_SYSTEM) return;
        try {
            Configuration conf = new Configuration(a.getResources().getConfiguration());
            int night = mode == THEME_DARK ? Configuration.UI_MODE_NIGHT_YES
                    : Configuration.UI_MODE_NIGHT_NO;
            conf.uiMode = (conf.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
            a.getResources().updateConfiguration(conf, a.getResources().getDisplayMetrics());
        } catch (Exception ignored) {
        }
    }

    /** 状态栏/导航栏图标明暗、沉浸式补边、以及 Android 14+ 的转场动画。 */
    public static void systemBars(final Activity a) {
        applyInsetPadding(a);
        try {
            Window w = a.getWindow();
            w.setStatusBarColor(a.getResources().getColor(R.color.surface));
            w.setNavigationBarColor(a.getResources().getColor(R.color.surface));
            boolean dark = isDark(a);
            if (Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(dark ? 0 : mask, mask);
                }
            } else {
                int flags = 0;
                if (!dark && Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (!dark && Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                w.getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Exception ignored) {
        }
        // 这里刻意不再覆盖 activity 转场动画。
        // 只要应用自己声明了 overrideActivityTransition，Android 就会认为
        // 转场由应用负责，系统的「预测式返回」预览便不再绘制，
        // 于是手指回划时看不到上一页。交还系统后，默认转场本身就是可预测的。
    }

    /**
     * Android 15（API 35）起，targetSdk 35+ 的应用被强制边到边显示，
     * 内容会顶到状态栏底下，所以自己补回状态栏 / 导航栏的高度。
     */
    private static void applyInsetPadding(Activity a) {
        try {
            if (Build.VERSION.SDK_INT < 35) return;
            View content = a.findViewById(android.R.id.content);
            if (content == null) return;
            final int defTop = dimen(a, "status_bar_height");
            final int defBottom = dimen(a, "navigation_bar_height");
            content.setPadding(0, defTop, 0, defBottom);
            content.setBackgroundColor(a.getResources().getColor(R.color.surface));
            content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                    int top = insets.getSystemWindowInsetTop();
                    int bottom = insets.getSystemWindowInsetBottom();
                    if (Build.VERSION.SDK_INT >= 30) {
                        top = insets.getInsets(android.view.WindowInsets.Type.statusBars()).top;
                        bottom = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                    }
                    v.setPadding(0, Math.max(top, defTop), 0, Math.max(bottom, defBottom));
                    return insets;
                }
            });
            content.requestApplyInsets();
        } catch (Exception ignored) {
        }
    }

    private static int dimen(Context c, String name) {
        int id = c.getResources().getIdentifier(name, "dimen", "android");
        if (id <= 0) return 0;
        return c.getResources().getDimensionPixelSize(id);
    }

    /** 页内元素入场：轻微上浮 + 淡入。 */
    /** 页签切换只做淡入：整页位移动画会把大列表一起重绘，是卡顿的主要来源。 */
    public static void enterAnim(View v) {
        if (v == null) return;
        v.setAlpha(0.72f);
        v.animate().alpha(1f).setDuration(140)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    public static String baseName(String name) {
        if (name == null) return "歌词";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    public static String friendlyTime(long t) {
        long d = System.currentTimeMillis() - t;
        if (d < 60_000L) return "刚刚";
        if (d < 3600_000L) return (d / 60_000L) + " 分钟前";
        if (d < 86400_000L) return (d / 3600_000L) + " 小时前";
        if (d < 7 * 86400_000L) return (d / 86400_000L) + " 天前";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd", java.util.Locale.CHINA);
        return f.format(new java.util.Date(t));
    }
}