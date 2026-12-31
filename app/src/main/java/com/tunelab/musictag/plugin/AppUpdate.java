package com.tunelab.musictag.plugin;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 检查更新：读 GitHub Releases 的最新一条。
 *
 * 只提供信息（版本号、说明、下载页），不自动下载安装——房间里的选择权留给用户。
 */
public final class AppUpdate {

    /** 主线的仓库。兼容版把它改成 Legacy。 */
    public static final String REPO = "SMGDHHYF/Tunelab-MusicTag-Legacy";

    public static final class Result {
        public boolean ok;
        public boolean newer;
        public String tag = "";
        public String name = "";
        public String notes = "";
        public String pageUrl = "";
        public String apkUrl = "";
        public String error = "";

        public String summary() {
            if (!ok) return error.isEmpty() ? "检查失败" : error;
            if (!newer) return "已是最新版本";
            return "发现新版本 " + (name.isEmpty() ? tag : name);
        }
    }

    private AppUpdate() { }

    public static Result check(Context ctx) {
        Result r = new Result();
        String current = versionName(ctx);
        int currentCode = versionCode(ctx);
        HttpURLConnection c = null;
        try {
            URL u = new URL("https://api.github.com/repos/" + REPO + "/releases/latest");
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", "TunelabMusicTag/" + current);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            int code = c.getResponseCode();
            if (code == 404) {
                r.error = "上游还没有发布任何版本";
                return r;
            }
            if (code < 200 || code >= 300) {
                r.error = "HTTP " + code;
                return r;
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();

            JSONObject o = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            r.tag = o.optString("tag_name", "");
            r.name = o.optString("name", "");
            r.notes = o.optString("body", "");
            r.pageUrl = o.optString("html_url", "");

            r.newer = isNewer(r.tag, r.name, current, currentCode);

            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String nm = a.optString("name", "");
                    if (nm.endsWith(".apk")) {
                        r.apkUrl = a.optString("browser_download_url", "");
                        break;
                    }
                }
            }
            if (r.notes.length() > 1200) r.notes = r.notes.substring(0, 1200) + "…";
            r.ok = true;
            return r;
        } catch (Throwable t) {
            r.error = String.valueOf(t.getMessage());
            return r;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * 判断远端版本是否比本地新。
     *
     * 版本串形如 "1.3.1_270219"：下划线后面那串是构建号（会一直变大），不能拿来比；
     * 只比下划线前面的点分数字（1.3.1）。远端格式认不出来时退回用 versionCode 兜底。
     */
    static boolean isNewer(String tag, String name, String localName, int localCode) {
        int[] remote = parseVer(tag);
        if (remote == null) remote = parseVer(name);
        int[] local = parseVer(localName);
        if (remote != null && local != null) return cmp(remote, local) > 0;
        int remoteCode = parseCode(tag);
        if (remoteCode <= 0) remoteCode = parseCode(name);
        return remoteCode > localCode;
    }

    /** "v1.3.1_270219" → [1,3,1]；解析不出数字返回 null。 */
    static int[] parseVer(String s) {
        if (s == null) return null;
        s = s.trim();
        int cut = s.indexOf('_');
        if (cut > 0) s = s.substring(0, cut);
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        String[] ps = s.split("[^0-9]+");
        java.util.List<Integer> v = new java.util.ArrayList<>();
        for (String p : ps) {
            if (p.isEmpty()) continue;
            try {
                v.add(Integer.parseInt(p));
            } catch (Throwable ignored) { return null; }
            if (v.size() >= 4) break;
        }
        if (v.isEmpty()) return null;
        int[] out = new int[v.size()];
        for (int i = 0; i < out.length; i++) out[i] = v.get(i);
        return out;
    }

    /** 逐段比较，缺位补 0。 */
    static int cmp(int[] a, int[] b) {
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    /** 兜底：取整串里最大的数字段（用于 "build 48" 这类非语义化 tag）。 */
    static int parseCode(String s) {
        if (s == null) return 0;
        int best = 0;
        StringBuilder num = new StringBuilder();
        for (int i = 0; i <= s.length(); i++) {
            char ch = i < s.length() ? s.charAt(i) : ' ';
            if (ch >= '0' && ch <= '9') {
                num.append(ch);
            } else {
                if (num.length() > 0) {
                    try {
                        best = Math.max(best, Integer.parseInt(num.toString()));
                    } catch (Throwable ignored) { }
                    num.setLength(0);
                }
            }
        }
        return best;
    }

    public static String versionName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    public static int versionCode(Context ctx) {
        try {
            return (int) ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).getLongVersionCode();
        } catch (Throwable t) {
            return 0;
        }
    }
}
