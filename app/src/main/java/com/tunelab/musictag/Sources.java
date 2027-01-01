package com.tunelab.musictag;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/**
 * 多歌源：网易云、QQ 音乐、酷狗、酷我。
 * <p>
 * 只取文本信息（标题、歌手、专辑、年份、音轨、封面、歌词），不做播放/下载。
 * 逐字歌词：网易云给 yrc，酷狗给加密的 KRC（自己解密），其余两家只有逐行 LRC。
 */
public class Sources {

    public static final String WY = "wy";
    public static final String QQ = "qq";
    public static final String KG = "kg";
    public static final String KW = "kw";

    private static final int TIMEOUT = 12000;

    private static final String UA_PC = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    private static final String UA_IOS = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148";

    /** 酷狗 KRC 的固定密钥。 */
    private static final byte[] KRC_KEY = {
            0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
            0x51, 0x36, 0x31, 0x2d, (byte) 0xce, (byte) 0xd2, 0x6e, 0x69
    };

    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern KRC_LINE = Pattern.compile("^\\[(\\d+),(\\d+)\\](.*)$");
    private static final Pattern KRC_CELL = Pattern.compile("<(\\d+),(\\d+),(-?\\d+)>");

    public static String label(String source) {
        if (QQ.equals(source)) return "QQ音乐";
        if (KG.equals(source)) return "酷狗";
        if (KW.equals(source)) return "酷我";
        return "网易云";
    }

    /* ---------------- 入口 ---------------- */

    public static List<NetMusic.Song> search(String keyword, String source) throws Exception {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return new ArrayList<NetMusic.Song>();
        if (KG.equals(source)) return kugouSearch(kw);
        if (KW.equals(source)) return kuwoSearch(kw);
        if (QQ.equals(source)) return qqSearch(kw);
        List<NetMusic.Song> list = NetMusic.search(kw);
        for (NetMusic.Song s : list) s.source = WY;
        return list;
    }

    public static NetMusic.Lyric lyric(NetMusic.Song s) throws Exception {
        if (s == null) return new NetMusic.Lyric();
        if (KG.equals(s.source)) return kugouLyric(s);
        if (KW.equals(s.source)) return kuwoLyric(s);
        if (QQ.equals(s.source)) return qqLyric(s);
        return NetMusic.fetchLyric(s.id);
    }

    /* ---------------- 酷狗 ---------------- */

    public static List<NetMusic.Song> kugouSearch(String kw) throws Exception {
        // 注意：mobilecdn.kugou.com 只有 HTTP，Android 9 起会被拦；这里改用 HTTPS 的 songsearch。
        String url = "https://songsearch.kugou.com/song_search_v2?keyword=" + enc(kw)
                + "&page=1&pagesize=15&platform=WebFilter&userid=-1&clientver=2000"
                + "&iscorrection=1&privilege_filter=0";
        JSONObject root = new JSONObject(fetch(url, "https://www.kugou.com/", UA_PC));
        JSONObject data = root.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("lists");
        List<NetMusic.Song> out = new ArrayList<NetMusic.Song>();
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            NetMusic.Song s = new NetMusic.Song();
            s.source = KG;
            s.name = clean(o.optString("SongName", ""));
            s.artist = clean(o.optString("SingerName", ""));
            s.album = clean(o.optString("AlbumName", ""));
            String hash = o.optString("FileHash", "");
            s.ref = hash.toLowerCase();
            s.albumKey = o.optString("AlbumID", "");
            s.durationMs = o.optLong("Duration", 0) * 1000L;
            if (s.name.isEmpty() || s.ref.isEmpty()) continue;
            out.add(s);
        }
        return out;
    }

    private static String kugouCover(String albumId) {
        if (albumId == null || albumId.isEmpty() || "0".equals(albumId)) return "";
        try {
            JSONObject root = new JSONObject(fetch(
                    "http://mobilecdn.kugou.com/api/v3/album/info?albumid=" + albumId, null, UA_PC));
            JSONObject data = root.optJSONObject("data");
            String img = data == null ? "" : data.optString("imgurl", "");
            if (img.isEmpty()) return "";
            // 接口给的是 http://imge.kugou.com，该域名支持 https，换成 https 才不会被明文限制拦掉
            return img.replace("{size}", "400").replace("http://", "https://");
        } catch (Exception e) {
            return "";
        }
    }

    /** 酷狗：先拿歌词候选，再下 KRC（逐字）或 LRC。 */
    public static NetMusic.Lyric kugouLyric(NetMusic.Song s) throws Exception {
        NetMusic.Lyric out = new NetMusic.Lyric();
        String findUrl = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=&duration="
                + (s.durationMs / 1000) + "&hash=" + enc(s.ref) + "&album_id=" + enc(s.albumKey);
        JSONObject root = new JSONObject(fetch(findUrl, null, UA_PC));
        JSONArray cands = root.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) return out;
        JSONObject c = cands.optJSONObject(0);
        if (c == null) return out;
        String id = c.optString("id", "");
        String key = c.optString("accesskey", "");
        if (id.isEmpty() || key.isEmpty()) return out;

        String base = "https://lyrics.kugou.com/download?ver=1&client=pc&id=" + id
                + "&accesskey=" + key + "&charset=utf8&fmt=";
        try {
            JSONObject krc = new JSONObject(fetch(base + "krc", null, UA_PC));
            String content = krc.optString("content", "");
            if (!content.isEmpty()) {
                String plain = krcDecrypt(content);
                String a2 = krcToA2(plain);
                if (!a2.isEmpty()) {
                    out.wordA2 = a2;
                    out.lrc = LrcUtil.stripWordTags(a2);
                }
            }
        } catch (Exception ignored) {
        }
        if (out.lrc.trim().isEmpty()) {
            try {
                JSONObject lrc = new JSONObject(fetch(base + "lrc", null, UA_PC));
                String content = lrc.optString("content", "");
                if (!content.isEmpty()) {
                    out.lrc = new String(Base64.decode(content, Base64.DEFAULT), "UTF-8").trim();
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** KRC：去掉 4 字节头 → XOR 固定密钥 → zlib 解压。 */
    private static String krcDecrypt(String base64) throws Exception {
        byte[] raw = Base64.decode(base64, Base64.DEFAULT);
        if (raw.length <= 4) return "";
        int n = raw.length - 4;
        byte[] body = new byte[n];
        for (int i = 0; i < n; i++) {
            body[i] = (byte) (raw[i + 4] ^ KRC_KEY[i % KRC_KEY.length]);
        }
        Inflater inf = new Inflater();
        inf.setInput(body);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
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
    }

    /** KRC 文本 → A2 增强 LRC（每字一个时间标签），格式与 yrc 转出来的完全一致。 */
    public static String krcToA2(String krc) {
        if (krc == null || krc.trim().isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        String[] rows = krc.replace("\r\n", "\n").split("\n");
        for (String raw : rows) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            Matcher h = KRC_LINE.matcher(line);
            if (!h.find()) continue;                 // [ti:] [ar:] [offset:] 之类直接跳过
            long start;
            try {
                start = Long.parseLong(h.group(1));
            } catch (Exception e) {
                continue;
            }
            String rest = h.group(3);
            Matcher cell = KRC_CELL.matcher(rest);
            List<Long> times = new ArrayList<Long>();
            List<Integer> starts = new ArrayList<Integer>();
            List<Integer> ends = new ArrayList<Integer>();
            int last = 0;
            while (cell.find()) {
                try {
                    times.add(start + Long.parseLong(cell.group(1)));
                } catch (Exception e) {
                    times.add(start);
                }
                starts.add(cell.start());
                ends.add(cell.end());
                last = cell.end();
            }
            String tail = rest.substring(last);
            if (times.isEmpty()) {
                String t = tail.trim();
                if (t.isEmpty()) continue;
                out.append('[').append(LrcUtil.formatTime(start)).append(']').append(t).append('\n');
                continue;
            }
            StringBuilder sb = new StringBuilder();
            sb.append('[').append(LrcUtil.formatTime(start)).append(']');
            for (int i = 0; i < times.size(); i++) {
                int segStart = ends.get(i);
                int segEnd = (i + 1 < starts.size()) ? starts.get(i + 1) : rest.length();
                String seg = segStart <= segEnd ? rest.substring(segStart, segEnd) : "";
                if (seg.trim().isEmpty()) continue;
                sb.append('<').append(LrcUtil.formatTime(times.get(i))).append('>').append(seg);
            }
            String built = sb.toString();
            if (built.length() > 12) out.append(built).append('\n');
        }
        return out.toString().trim();
    }

    /* ---------------- 酷我 ---------------- */

    public static List<NetMusic.Song> kuwoSearch(String kw) throws Exception {
        String url = "https://search.kuwo.cn/r.s?all=" + enc(kw)
                + "&ft=music&itemset=web_2013&client=kt&pn=0&rn=15&rformat=json&encoding=utf8";
        String raw = fetch(url, "https://www.kuwo.cn/", UA_PC).trim();
        // 这套老接口返回的是「单引号 JSON」，把引号换掉再交给 JSONObject
        String json = raw.replace("&nbsp;", " ").replace('\'', '"');
        JSONObject root = new JSONObject(json);
        JSONArray list = root.optJSONArray("abslist");
        List<NetMusic.Song> out = new ArrayList<NetMusic.Song>();
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            NetMusic.Song s = new NetMusic.Song();
            s.source = KW;
            s.name = clean(o.optString("NAME", o.optString("SONGNAME", "")));
            s.artist = clean(o.optString("ARTIST", ""));
            s.album = clean(o.optString("ALBUM", ""));
            String rid = o.optString("MUSICRID", "");
            s.ref = rid.replace("MUSIC_", "");
            s.durationMs = o.optLong("DURATION", 0) * 1000L;
            String pic = o.optString("web_albumpic_short", "");
            if (!pic.isEmpty()) s.picUrl = "https://img2.kuwo.cn/star/albumcover/" + pic;
            if (s.name.isEmpty() || s.ref.isEmpty()) continue;
            out.add(s);
        }
        return out;
    }

    public static NetMusic.Lyric kuwoLyric(NetMusic.Song s) throws Exception {
        NetMusic.Lyric out = new NetMusic.Lyric();
        String url = "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=" + s.ref
                + "&httpsStatus=1";
        JSONObject root = new JSONObject(fetch(url, "https://m.kuwo.cn/", UA_IOS));
        JSONObject data = root.optJSONObject("data");
        JSONArray list = data == null ? null : data.optJSONArray("lrclist");
        if (list == null) return out;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            double sec = o.optDouble("time", -1);
            String text = o.optString("lineLyric", "");
            if (sec < 0 || text == null || text.trim().isEmpty()) continue;
            sb.append('[').append(LrcUtil.formatTime((long) (sec * 1000)))
                    .append(']').append(text.trim()).append('\n');
        }
        out.lrc = sb.toString().trim();
        return out;
    }

    /* ---------------- QQ 音乐 ---------------- */

    public static List<NetMusic.Song> qqSearch(String kw) throws Exception {
        String url = "https://shc.y.qq.com/soso/fcgi-bin/search_for_qq_cp?w=" + enc(kw)
                + "&format=json&n=15&p=1&aggr=1&cr=1&lossless=0";
        JSONObject root = new JSONObject(fetch(url, "https://y.qq.com/", UA_PC));
        JSONObject data = root.optJSONObject("data");
        JSONObject song = data == null ? null : data.optJSONObject("song");
        JSONArray list = song == null ? null : song.optJSONArray("list");
        List<NetMusic.Song> out = new ArrayList<NetMusic.Song>();
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            NetMusic.Song s = new NetMusic.Song();
            s.source = QQ;
            s.name = clean(o.optString("songname", ""));
            s.album = clean(o.optString("albumname", ""));
            s.ref = o.optString("songmid", "");
            s.id = o.optLong("songid", 0);
            s.durationMs = o.optLong("interval", 0) * 1000L;
            JSONArray singers = o.optJSONArray("singer");
            StringBuilder ar = new StringBuilder();
            if (singers != null) {
                for (int k = 0; k < singers.length(); k++) {
                    JSONObject a = singers.optJSONObject(k);
                    if (a == null) continue;
                    if (ar.length() > 0) ar.append("/");
                    ar.append(clean(a.optString("name", "")));
                }
            }
            s.artist = ar.toString();
            String albumMid = o.optString("albummid", "");
            if (!albumMid.isEmpty()) {
                s.picUrl = "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
            }
            if (s.name.isEmpty() || s.ref.isEmpty()) continue;
            out.add(s);
        }
        return out;
    }

    public static NetMusic.Lyric qqLyric(NetMusic.Song s) throws Exception {
        NetMusic.Lyric out = new NetMusic.Lyric();
        String url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" + enc(s.ref)
                + "&format=json&nobase64=0&g_tk=5381&loginUin=0&hostUin=0&platform=yqq&needNewCode=0";
        String body = fetch(url, "https://y.qq.com/", UA_PC);
        int start = body.indexOf('{');
        if (start < 0) return out;
        JSONObject root = new JSONObject(body.substring(start));
        String b64 = root.optString("lyric", "");
        if (b64.isEmpty()) return out;
        String text = new String(Base64.decode(b64, Base64.DEFAULT), "UTF-8");
        text = text.replace("&apos;", "'").replace("&quot;", "\"").replace("&amp;", "&")
                .replace("&#58;", ":").replace("&#10;", "\n").replace("&#13;", "")
                .replace("&#32;", " ").replace("&#40;", "(").replace("&#41;", ")")
                .replace("&lt;", "<").replace("&gt;", ">");
        out.lrc = text.trim();
        return out;
    }

    /** 列表里没带封面的（酷狗），等到应用这条记录时再取，免得一次搜索打十几个请求。 */
    public static String coverFor(NetMusic.Song s) {
        if (s == null) return "";
        if (!s.picUrl.isEmpty()) return s.picUrl;
        if (KG.equals(s.source)) {
            String c = kugouCover(s.albumKey);
            if (!c.isEmpty()) s.picUrl = c;
            return c;
        }
        return "";
    }

    /* ---------------- 公共 ---------------- */

    private static String clean(String s) {
        if (s == null) return "";
        String out = TAG.matcher(s).replaceAll("").trim();
        // 酷我/酷狗偶尔返回字面量转义，例如「A\u0026B」，还原成正常的连接符
        out = out.replace("\\" + "u0026", "/").replace("\\" + "u002F", "/");
        return out.trim();
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    /** 给外部（封面下载）用的字节拉取。 */
    public static byte[] bytes(String url) throws Exception {
        return fetchBytes(url, null, UA_PC);
    }

    private static String fetch(String url, String referer, String ua) throws Exception {
        return new String(fetchBytes(url, referer, ua), "UTF-8");
    }

    private static byte[] fetchBytes(String url, String referer, String ua) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestProperty("User-Agent", ua == null ? UA_PC : ua);
            if (referer != null) c.setRequestProperty("Referer", referer);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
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

    private Sources() {
    }
}