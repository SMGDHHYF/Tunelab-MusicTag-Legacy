package com.tunelab.musictag.plugin;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import app.cash.quickjs.QuickJs;

/**
 * 插件执行器：把插件脚本丢进 QuickJS 跑，返回 JSON。
 *
 * 每次调用新建一个 QuickJS 上下文（互不影响，也不怕插件把全局搞脏），
 * 网络在插件里是同步调用，所以整体放在后台线程 + 硬超时。
 */
public final class PluginRunner {

    /** 允许调用的函数名白名单。 */
    public static final String[] FUNCTIONS = {"searchSongs", "getLyrics", "searchCovers"};

    private static final int TIMEOUT_SEC = 30;

    private PluginRunner() { }

    /** 宿主注入给插件的 Platform 命名空间。 */
    private static final String PRELUDE =
            "var __h = __host;\n" +
            "var Platform = {\n" +
            "  log: {\n" +
            "    debug: function(){ var a=[]; for (var i=0;i<arguments.length;i++) a.push(String(arguments[i])); __h.log('debug', a.join(' ')); },\n" +
            "    info:  function(){ var a=[]; for (var i=0;i<arguments.length;i++) a.push(String(arguments[i])); __h.log('info',  a.join(' ')); },\n" +
            "    warn:  function(){ var a=[]; for (var i=0;i<arguments.length;i++) a.push(String(arguments[i])); __h.log('warn',  a.join(' ')); },\n" +
            "    error: function(){ var a=[]; for (var i=0;i<arguments.length;i++) a.push(String(arguments[i])); __h.log('error', a.join(' ')); }\n" +
            "  },\n" +
            "  http: {\n" +
            "    getText: function(url, opts){ return __h.httpGet(url, JSON.stringify(opts && opts.headers ? opts.headers : {})); },\n" +
            "    getJson: function(url, opts){ var t = Platform.http.getText(url, opts); return t ? JSON.parse(t) : null; },\n" +
            "    postText: function(url, body, opts){ return __h.httpPost(url, typeof body === 'string' ? body : JSON.stringify(body), JSON.stringify(opts && opts.headers ? opts.headers : {})); },\n" +
            "    postJson: function(url, body, opts){ var h = (opts && opts.headers) || {}; h['Content-Type'] = 'application/json'; return Platform.http.postText(url, JSON.stringify(body), { headers: h }); },\n" +
            "    getBytesBase64: function(url, opts){ return __h.httpGetBase64(url, JSON.stringify(opts && opts.headers ? opts.headers : {})); },\n" +
            "    getBase64: function(url, opts){ return __h.httpGetBase64(url, JSON.stringify(opts && opts.headers ? opts.headers : {})); }\n" +
            "  },\n" +
            "  cache: {\n" +
            "    get: function(k){ var v = __h.cacheGet(String(k)); return v === '' ? null : v; },\n" +
            "    set: function(k, v){ __h.cacheSet(String(k), v === null || v === undefined ? '' : String(v)); },\n" +
            "    remove: function(k){ __h.cacheRemove(String(k)); },\n" +
            "    clear: function(){ __h.cacheClear(); }\n" +
            "  },\n" +
            "  base64: {\n" +
            "    encodeText: function(t){ return __h.base64Encode(String(t)); },\n" +
            "    decodeText: function(t){ return __h.base64Decode(String(t)); }\n" +
            "  },\n" +
            "  crypto: { md5: function(t){ return __h.md5(String(t)); } },\n" +
            "  krc: { decode: function(b){ return __h.decodeKrc(String(b)); } },\n" +
            "  app: {\n" +
            "    info: function(){ return { name: 'Tunelab MusicTag', versionName: __h.version() }; },\n" +
            "    userAgent: function(){ return __h.userAgent(); }\n" +
            "  },\n" +
            "  runtime: { info: function(){ return { apiVersion: 1, engine: 'quickjs' }; } }\n" +
            "};\n" +
            "var host = Platform;\n";

    /**
     * 执行插件的某个能力。
     *
     * @param fn  白名单内的函数名
     * @param req 入参（会序列化成 JS 对象字面量）
     * @return 插件返回值的 JSON 文本；无返回时为 "null"
     */
    public static String call(Context ctx, final PluginManifest m, final String fn, final JSONObject req)
            throws Exception {
        if (!isAllowed(fn)) throw new IllegalArgumentException("不支持的能力：" + fn);
        final String script = PluginStore.script(m);
        final PluginHost hostObj = new PluginHostImpl(ctx, m.id);
        final String args = req == null ? "{}" : req.toString();

        ExecutorService ex = Executors.newSingleThreadExecutor();
        try {
            Future<String> f = ex.submit(new Callable<String>() {
                @Override
                public String call() throws Exception {
                    QuickJs qjs = QuickJs.create();
                    try {
                        qjs.set("__host", PluginHost.class, hostObj);
                        qjs.evaluate(PRELUDE, "prelude.js");
                        qjs.evaluate(script, m.entry);
                        String expr = "JSON.stringify((function(){ var __r = " + fn + "(" + args + ");"
                                + " return __r === undefined ? null : __r; })())";
                        Object out = qjs.evaluate(expr, "invoke.js");
                        if (out == null) return "null";
                        return String.valueOf(out);
                    } finally {
                        try { qjs.close(); } catch (Throwable ignored) { }
                    }
                }
            });
            return f.get(TIMEOUT_SEC, TimeUnit.SECONDS);
        } finally {
            ex.shutdownNow();
        }
    }

    public static boolean isAllowed(String fn) {
        for (String f : FUNCTIONS) if (f.equals(fn)) return true;
        return false;
    }

    // ---------- 结果解析 ----------

    /** 一条歌曲候选。 */
    public static final class Song {
        public String title = "";
        public String artist = "";
        public String album = "";
        public String year = "";
        public String track = "";
        public String coverUrl = "";
        public String id = "";
        public long durationMs = 0;
        public JSONObject fields = new JSONObject();

        public static Song from(JSONObject o) {
            Song s = new Song();
            s.id = JPath.str(o, "$.id");
            s.title = JPath.str(o, "$.title");
            s.artist = JPath.str(o, "$.artist");
            s.album = JPath.str(o, "$.album");
            s.year = JPath.str(o, "$.date");
            if (s.year.length() > 4) s.year = s.year.substring(0, 4);
            s.track = JPath.str(o, "$.track_number");
            if (s.track.isEmpty()) s.track = JPath.str(o, "$.track");
            s.coverUrl = JPath.str(o, "$.picUrl");
            if (s.coverUrl.isEmpty()) s.coverUrl = JPath.str(o, "$.cover_url");
            try {
                s.durationMs = (long) o.optDouble("duration", 0);
            } catch (Throwable ignored) { }
            JSONObject f = o.optJSONObject("fields");
            s.fields = f == null ? new JSONObject() : f;
            // fields 里给了更全的字段就以 fields 为准
            if (s.title.isEmpty()) s.title = JPath.str(f, "$.title");
            if (s.artist.isEmpty()) s.artist = JPath.str(f, "$.artist");
            if (s.album.isEmpty()) s.album = JPath.str(f, "$.album");
            if (s.year.isEmpty()) {
                String d = JPath.str(f, "$.date");
                if (d.length() >= 4) s.year = d.substring(0, 4);
            }
            if (s.track.isEmpty()) s.track = JPath.str(f, "$.track_number");
            if (s.coverUrl.isEmpty()) s.coverUrl = JPath.str(f, "$.cover_url");
            return s;
        }

        public String line() {
            StringBuilder sb = new StringBuilder(title);
            if (!artist.isEmpty()) sb.append(" · ").append(artist);
            if (!album.isEmpty()) sb.append(" · ").append(album);
            if (!year.isEmpty()) sb.append(" · ").append(year);
            return sb.toString();
        }
    }

    /** 解析 searchSongs 的返回。 */
    public static java.util.List<Song> parseSongs(String json) {
        java.util.List<Song> out = new java.util.ArrayList<>();
        if (json == null) return out;
        try {
            JSONArray a;
            if (json.trim().startsWith("[")) a = new JSONArray(json);
            else {
                JSONObject o = new JSONObject(json);
                a = o.optJSONArray("songs");
                if (a == null) return out;
            }
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Song s = Song.from(o);
                if (s.title.isEmpty()) continue;
                out.add(s);
            }
        } catch (Throwable ignored) { }
        return out;
    }

    /** 歌词结果：lrc 文本 + 可选译文。 */
    public static final class Lyrics {
        public String lrc = "";
        public String translation = "";
    }

    public static Lyrics parseLyrics(String json) {
        Lyrics l = new Lyrics();
        if (json == null || "null".equals(json.trim())) return l;
        String t = json.trim();
        if (t.startsWith("\"")) {
            // 插件直接返回一句歌词文本
            try { l.lrc = new JSONArray("[" + t + "]").optString(0, ""); } catch (Throwable ignored) { }
            return l;
        }
        try {
            JSONObject o = new JSONObject(t);
            l.lrc = JPath.str(o, "$.lrc");
            if (l.lrc.isEmpty()) l.lrc = JPath.str(o, "$.lyrics");
            if (l.lrc.isEmpty()) l.lrc = JPath.str(o, "$.lyric");
            l.translation = JPath.str(o, "$.translation");
            if (l.translation.isEmpty()) l.translation = JPath.str(o, "$.tlyric");
        } catch (Throwable ignored) { }
        return l;
    }

    /** 封面候选 URL 列表。 */
    public static java.util.List<String> parseCovers(String json) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (json == null || "null".equals(json.trim())) return out;
        String t = json.trim();
        try {
            if (t.startsWith("[")) {
                JSONArray a = new JSONArray(t);
                for (int i = 0; i < a.length(); i++) {
                    Object o = a.opt(i);
                    if (o instanceof String) out.add((String) o);
                    else if (o instanceof JSONObject) {
                        String u = JPath.str(o, "$.url");
                        if (u.isEmpty()) u = JPath.str(o, "$.picUrl");
                        if (!u.isEmpty()) out.add(u);
                    }
                }
            } else if (t.startsWith("\"")) {
                String u = new JSONArray("[" + t + "]").optString(0, "");
                if (!u.isEmpty()) out.add(u);
            } else {
                JSONObject o = new JSONObject(t);
                String u = JPath.str(o, "$.url");
                if (u.isEmpty()) u = JPath.str(o, "$.picUrl");
                if (!u.isEmpty()) out.add(u);
                JSONArray a = o.optJSONArray("covers");
                if (a != null) for (int i = 0; i < a.length(); i++) {
                    Object it = a.opt(i);
                    if (it instanceof String) out.add((String) it);
                    else if (it instanceof JSONObject) {
                        String s = JPath.str(it, "$.url");
                        if (!s.isEmpty()) out.add(s);
                    }
                }
            }
        } catch (Throwable ignored) { }
        return out;
    }

    /** 下载封面字节（宿主代劳，插件只给 URL）。 */
    public static byte[] download(Context ctx, String url, String pluginId) throws Exception {
        String b64 = new PluginHostImpl(ctx, pluginId == null ? "host" : pluginId)
                .httpGetBase64(url, "{}");
        return android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
    }

    /** 便利方法：插件目录列表，按启用状态过滤。 */
    public static Map<String, PluginManifest> enabledPlugins(Context ctx) {
        Map<String, PluginManifest> out = new LinkedHashMap<>();
        for (PluginManifest m : PluginStore.list(ctx)) {
            if (PluginStore.enabled(ctx, m.id)) out.put(m.id, m);
        }
        return out;
    }
}
