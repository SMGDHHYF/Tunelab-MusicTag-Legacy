package com.tunelab.musictag;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * 在线曲库查询（网易云音乐公开接口，仅取文本信息、封面和歌词，不做播放/下载）。
 * <p>
 * 歌词有两种：普通 LRC，以及逐字歌词（yrc，能转成 A2 增强 LRC 给 Salt Player 之类的播放器滚动显示）。
 */
public class NetMusic {

    private static final String UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
    private static final int TIMEOUT = 12000;

    public static class Song {
        public long id;
        public String name = "";
        public String artist = "";
        public String album = "";
        public String picUrl = "";
        public String year = "";
        public int no = 0;
        public long durationMs;
        /** 来源：wy / qq / kg / kw */
        public String source = "wy";
        /** 各家的定位串：酷狗是 hash，酷我是 rid，QQ 是 songmid */
        public String ref = "";
        /** 酷狗专辑 id，用来取封面 */
        public String albumKey = "";
    }

    /** 一首歌的歌词：普通 LRC + 逐字 yrc（可能为空）。 */
    public static class Lyric {
        /** 逐行歌词（标准 LRC） */
        public String lrc = "";
        /** 原始逐字歌词（目前只有网易云的 yrc 会填这里） */
        public String yrc = "";
        /** 已经转好的逐字增强 LRC（A2），网易云和酷狗都会填 */
        public String wordA2 = "";

        public boolean hasYrc() {
            return yrc != null && !yrc.trim().isEmpty();
        }

        public boolean hasWord() {
            return wordA2 != null && !wordA2.trim().isEmpty();
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", "https://music.163.com/");
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            c.setRequestProperty("Cookie", "os=ios; appver=8.10.0; osver=17.0");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** 按歌名/歌手搜索，最多 20 条。新旧两个接口轮流试，任一可用即可。 */
    public static List<Song> search(String keyword) throws Exception {
        if (keyword == null || keyword.trim().isEmpty()) return new ArrayList<Song>();
        String kw = keyword.trim();
        List<Song> out = new ArrayList<Song>();
        Exception last = null;
        String[] urls = {
                "https://music.163.com/api/cloudsearch/pc?s=" + enc(kw) + "&type=1&offset=0&limit=20",
                "https://music.163.com/api/search/get/web?csrf_token=&s=" + enc(kw)
                        + "&type=1&offset=0&total=true&limit=20"
        };
        for (String url : urls) {
            try {
                JSONObject root = new JSONObject(get(url));
                JSONArray songs = null;
                JSONObject result = root.optJSONObject("result");
                if (result != null) songs = result.optJSONArray("songs");
                if (songs == null) songs = root.optJSONArray("songs");
                if (songs == null || songs.length() == 0) continue;
                for (int i = 0; i < songs.length(); i++) {
                    JSONObject o = songs.optJSONObject(i);
                    if (o == null) continue;
                    Song s = new Song();
                    s.id = o.optLong("id");
                    s.name = o.optString("name", "");
                    long dt = o.optLong("dt", 0);
                    if (dt <= 0) dt = o.optLong("duration", 0);
                    s.durationMs = dt;
                    s.no = o.optInt("no", 0);
                    long pt = o.optLong("publishTime", 0);
                    if (pt > 0) {
                        s.year = new java.text.SimpleDateFormat("yyyy", java.util.Locale.CHINA)
                                .format(new java.util.Date(pt));
                    }
                    JSONArray ar = o.optJSONArray("ar");
                    if (ar == null) ar = o.optJSONArray("artists");
                    StringBuilder artists = new StringBuilder();
                    if (ar != null) {
                        for (int k = 0; k < ar.length(); k++) {
                            JSONObject a = ar.optJSONObject(k);
                            if (a == null) continue;
                            if (artists.length() > 0) artists.append("/");
                            artists.append(a.optString("name", ""));
                        }
                    }
                    s.artist = artists.toString();
                    JSONObject al = o.optJSONObject("al");
                    if (al == null) al = o.optJSONObject("album");
                    if (al != null) {
                        s.album = al.optString("name", "");
                        s.picUrl = https(al.optString("picUrl", ""));
                    }
                    if (s.name.isEmpty() || s.id <= 0) continue;
                    out.add(s);
                }
                if (!out.isEmpty()) return out;
            } catch (Exception e) {
                last = e;
            }
        }
        if (out.isEmpty() && last != null) throw last;
        return out;
    }

    /** 取普通 LRC 歌词，没有则返回空串。 */
    public static String lyric(long id) throws Exception {
        return fetchLyric(id).lrc;
    }

    /** 同时取普通歌词和逐字歌词。 */
    public static Lyric fetchLyric(long id) throws Exception {
        String url = "https://music.163.com/api/song/lyric?id=" + id
                + "&lv=-1&kv=-1&tv=-1&yv=-1&ytv=-1&yrv=-1";
        JSONObject root = new JSONObject(get(url));
        Lyric out = new Lyric();
        JSONObject lrc = root.optJSONObject("lrc");
        if (lrc != null) {
            String s = lrc.optString("lyric", "");
            if (s != null && !s.contains("暂无歌词") && !s.contains("纯音乐")) out.lrc = s.trim();
        }
        JSONObject yrc = root.optJSONObject("yrc");
        if (yrc != null) {
            String s = yrc.optString("lyric", "");
            if (s != null && !s.trim().isEmpty()) {
                out.yrc = s;
                out.wordA2 = LrcUtil.yrcToLrc(s);
            }
        }
        return out;
    }

    public static byte[] download(String url) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(https(url)).openConnection();
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", "https://music.163.com/");
            int code = c.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String https(String u) {
        if (u == null) return "";
        if (u.startsWith("http://")) return "https://" + u.substring(7);
        return u;
    }

    public static String fmtDuration(long ms) {
        if (ms <= 0) return "";
        long s = ms / 1000;
        return String.format("%d:%02d", s / 60, s % 60);
    }
}