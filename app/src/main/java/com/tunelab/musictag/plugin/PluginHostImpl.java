package com.tunelab.musictag.plugin;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

import android.util.Base64;

/**
 * 暴露给插件脚本的宿主能力（JS 侧通过 {@code Platform.*} 调用）。
 *
 * 约定：参数与返回值一律是字符串，避免 JS 对象跨语言传递的坑。
 * 方法名会被 R8 保留，见 proguard-rules.pro 里的 keep 规则。
 */
public final class PluginHostImpl implements PluginHost {

    private final Context ctx;
    private final String pluginId;

    public PluginHostImpl(Context ctx, String pluginId) {
        this.ctx = ctx.getApplicationContext();
        this.pluginId = pluginId;
    }

    // ---- 基础信息 ----

    @Override
    public String version() {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "1.0";
        }
    }

    @Override
    public String userAgent() {
        return "TunelabMusicTag/" + version() + " ( https://github.com/SMGDHHYF/Tunelab-MusicTag )";
    }

    @Override
    public String log(String level, String msg) {
        try {
            if (msg == null) return "";
            if (msg.length() > 4000) msg = msg.substring(0, 4000) + "…";
            android.util.Log.i("TunelabPlugin/" + pluginId, "[" + level + "] " + msg);
            return "ok";
        } catch (Throwable t) {
            return "";
        }
    }

    // ---- 网络 ----

    @Override
    public String httpGet(String url, String headersJson) {
        return request("GET", url, null, headersJson);
    }

    @Override
    public String httpPost(String url, String body, String headersJson) {
        return request("POST", url, body, headersJson);
    }

    /** 取二进制并以 base64 返回，给封面用。 */
    @Override
    public String httpGetBase64(String url, String headersJson) {
        HttpURLConnection c = null;
        try {
            c = open(url, headersJson);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new RuntimeException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 8 * 1024 * 1024) throw new RuntimeException("响应过大");
                bo.write(buf, 0, n);
            }
            in.close();
            return Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable t) {
            throw new RuntimeException(String.valueOf(t.getMessage()));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private String request(String method, String url, String body, String headersJson) {
        HttpURLConnection c = null;
        try {
            c = open(url, headersJson);
            c.setRequestMethod(method);
            if (body != null) {
                c.setDoOutput(true);
                byte[] data = body.getBytes("UTF-8");
                c.setFixedLengthStreamingMode(data.length);
                OutputStream out = c.getOutputStream();
                out.write(data);
                out.close();
            }
            int code = c.getResponseCode();
            InputStream in = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
            if (in == null) throw new RuntimeException("HTTP " + code);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 6 * 1024 * 1024) throw new RuntimeException("响应过大");
                bo.write(buf, 0, n);
            }
            in.close();
            if (code < 200 || code >= 300) throw new RuntimeException("HTTP " + code);
            return new String(bo.toByteArray(), "UTF-8");
        } catch (RuntimeException e) {
            throw e;
        } catch (Throwable t) {
            throw new RuntimeException(String.valueOf(t.getMessage()));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private HttpURLConnection open(String url, String headersJson) throws Exception {
        if (url == null || !url.startsWith("https://")) {
            throw new RuntimeException("只允许 HTTPS 请求");
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", userAgent());
        c.setRequestProperty("Accept", "*/*");
        if (headersJson != null && !headersJson.isEmpty() && !"{}".equals(headersJson)) {
            JSONObject h = new JSONObject(headersJson);
            java.util.Iterator<String> it = h.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = h.optString(k, "");
                if ("host".equalsIgnoreCase(k) || "content-length".equalsIgnoreCase(k)) continue;
                c.setRequestProperty(k, v);
            }
        }
        return c;
    }

    // ---- 缓存 ----

    private SharedPreferences cache() {
        return ctx.getSharedPreferences("plugin_cache", Context.MODE_PRIVATE);
    }

    @Override
    public String cacheGet(String key) {
        try {
            return cache().getString(pluginId + "|" + key, "");
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    public String cacheSet(String key, String value) {
        try {
            if (key == null) return "";
            String v = value == null ? "" : value;
            if (v.length() > 120000) return "";
            cache().edit().putString(pluginId + "|" + key, v).apply();
            return "ok";
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    public String cacheRemove(String key) {
        try {
            cache().edit().remove(pluginId + "|" + key).apply();
            return "ok";
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    public String cacheClear() {
        try {
            SharedPreferences p = cache();
            SharedPreferences.Editor e = p.edit();
            for (String k : p.getAll().keySet()) {
                if (k.startsWith(pluginId + "|")) e.remove(k);
            }
            e.apply();
            return "ok";
        } catch (Throwable t) {
            return "";
        }
    }

    // ---- 编码 / 摘要 ----

    @Override
    public String base64Encode(String text) {
        try {
            return Base64.encodeToString((text == null ? "" : text).getBytes("UTF-8"), Base64.NO_WRAP);
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    public String base64Decode(String text) {
        try {
            return new String(Base64.decode(text == null ? "" : text, Base64.DEFAULT), "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    public String md5(String text) {
        try {
            MessageDigest d = MessageDigest.getInstance("MD5");
            byte[] r = d.digest((text == null ? "" : text).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : r) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    // ---- 酷狗 KRC（逐字歌词） ----

    private static final byte[] KRC_KEY = {
            0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
            0x51, 0x36, 0x31, 0x2d, (byte) 0xce, (byte) 0xd2, 0x6e, 0x69
    };

    @Override
    public String decodeKrc(String base64Text) {
        try {
            byte[] raw = android.util.Base64.decode(base64Text == null ? "" : base64Text, android.util.Base64.DEFAULT);
            if (raw.length <= 4) return "";
            int n = raw.length - 4;
            byte[] body = new byte[n];
            for (int i = 0; i < n; i++) body[i] = (byte) (raw[i + 4] ^ KRC_KEY[i % KRC_KEY.length]);

            java.util.zip.Inflater inf = new java.util.zip.Inflater();
            inf.setInput(body);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            try {
                while (!inf.finished()) {
                    int got = inf.inflate(buf);
                    if (got <= 0) break;
                    bo.write(buf, 0, got);
                }
            } finally {
                inf.end();
            }
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }
}
