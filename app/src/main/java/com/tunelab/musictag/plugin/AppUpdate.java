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

            int remoteCode = parseCode(r.tag);
            if (remoteCode <= 0) remoteCode = parseCode(r.name);
            r.newer = remoteCode > currentCode;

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

    /** 从 "1.3.1_270219" 或 "v1.3.1(48)" 里取出版本序号里的大数字段，粗略比较。 */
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
