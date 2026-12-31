package com.tunelab.musictag;

import java.util.ArrayList;
import java.util.List;

/**
 * Ogg 容器（Opus / Vorbis）里的 Vorbis Comment 只读解析。
 * <p>
 * 只读取标题、歌手、专辑、年份、流派、备注、歌词等声明字段，不回写标签；
 * Opus 注释页前缀是 {@code OpusTags}，Vorbis 注释页前缀是 {@code \x03vorbis}。
 */
public class OggTag {

    public String title = "";
    public String artist = "";
    public String albumArtist = "";
    public String album = "";
    public String track = "";
    public String disc = "";
    public String year = "";
    public String genre = "";
    public String comment = "";
    public String lyrics = "";

    public static boolean looksLikeOgg(byte[] b) {
        return b != null && b.length > 4 && b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S';
    }

    public static OggTag parse(byte[] b) {
        if (!looksLikeOgg(b)) return null;
        OggTag t = new OggTag();
        try {
            List<byte[]> packets = readPackets(b);
            for (byte[] pkt : packets) {
                if (pkt == null || pkt.length < 8) continue;
                if (parseComments(pkt, t)) return t;
            }
        } catch (Exception ignored) {
        }
        return t;
    }

    /** 按 Ogg 页的段表重组出一个个完整数据包（注释包可能跨页）。 */
    private static List<byte[]> readPackets(byte[] b) {
        List<byte[]> packets = new ArrayList<byte[]>();
        int len = b.length;
        int pos = 0;
        java.io.ByteArrayOutputStream current = new java.io.ByteArrayOutputStream();
        boolean inPacket = false;
        while (pos + 27 <= len) {
            if (b[pos] != 'O' || b[pos + 1] != 'g' || b[pos + 2] != 'g' || b[pos + 3] != 'S') break;
            int nseg = b[pos + 26] & 0xff;
            int segTableStart = pos + 27;
            int segTableEnd = segTableStart + nseg;
            if (segTableEnd > len) break;
            int dataStart = segTableEnd;
            int dataEnd = dataStart;
            for (int i = 0; i < nseg; i++) {
                int seg = b[segTableStart + i] & 0xff;
                dataEnd += seg;
                if (dataEnd > len) break;
                current.write(b, dataEnd - seg, seg);
                inPacket = true;
                if (seg < 255) {
                    if (inPacket) {
                        packets.add(current.toByteArray());
                        current = new java.io.ByteArrayOutputStream();
                        inPacket = false;
                    }
                }
            }
            pos = dataEnd;
        }
        if (inPacket) packets.add(current.toByteArray());
        return packets;
    }

    /** 解析一个注释包，成功返回 true。 */
    private static boolean parseComments(byte[] pkt, OggTag t) {
        int p = 0;
        int prefix;
        if (pkt[0] == 'O' && pkt[1] == 'p' && pkt[2] == 'u' && pkt[3] == 's'
                && pkt[4] == 'T' && pkt[5] == 'a' && pkt[6] == 'g' && pkt[7] == 's') {
            prefix = 8; // OpusTags
        } else if (pkt[0] == 0x03 && pkt.length >= 7 && pkt[1] == 'v' && pkt[2] == 'o'
                && pkt[3] == 'r' && pkt[4] == 'b' && pkt[5] == 'i' && pkt[6] == 's') {
            prefix = 7; // \x03vorbis
        } else {
            return false;
        }
        p = prefix;
        try {
            if (p + 4 > pkt.length) return false;
            int vendorLen = le32(pkt, p);
            p += 4;
            if (vendorLen < 0 || p + vendorLen > pkt.length) return false;
            p += vendorLen;
            if (p + 4 > pkt.length) return false;
            int count = le32(pkt, p);
            p += 4;
            for (int i = 0; i < count && p + 4 <= pkt.length; i++) {
                int l = le32(pkt, p);
                p += 4;
                if (l < 0 || p + l > pkt.length) break;
                String kv = new String(pkt, p, l, java.nio.charset.Charset.forName("UTF-8"));
                p += l;
                int eq = kv.indexOf('=');
                if (eq <= 0) continue;
                String k = kv.substring(0, eq).toUpperCase();
                String v = kv.substring(eq + 1);
                if (k.equals("TITLE")) t.title = v;
                else if (k.equals("ARTIST")) t.artist = t.artist.isEmpty() ? v : t.artist + " / " + v;
                else if (k.equals("ALBUMARTIST") || k.equals("ALBUM ARTIST")) t.albumArtist = v;
                else if (k.equals("ALBUM")) t.album = v;
                else if (k.equals("TRACKNUMBER")) t.track = v;
                else if (k.equals("DISCNUMBER")) t.disc = v;
                else if (k.equals("DATE") || k.equals("YEAR")) t.year = v;
                else if (k.equals("GENRE")) t.genre = v;
                else if (k.equals("COMMENT") || k.equals("DESCRIPTION")) t.comment = v;
                else if (k.equals("LYRICS") || k.equals("UNSYNCEDLYRICS")) t.lyrics = v;
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }
}
