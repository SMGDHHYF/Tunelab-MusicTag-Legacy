package com.tunelab.musictag;

import java.util.Arrays;

/** FLAC 的 Vorbis Comment / 封面读写。写的时候只重排 VORBIS_COMMENT 与 PICTURE 块，音频帧原样保留。 */
public class FlacTag {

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
    public byte[] cover = null;
    public String coverMime = "image/jpeg";
    public int coverW = 0;
    public int coverH = 0;

    public static boolean looksLikeFlac(byte[] b) {
        return b != null && b.length > 4 && b[0] == 'f' && b[1] == 'L' && b[2] == 'a' && b[3] == 'C';
    }

    public static FlacTag parse(byte[] b) {
        if (!looksLikeFlac(b)) return null;
        FlacTag t = new FlacTag();
        try {
            int pos = 4;
            while (pos + 4 <= b.length) {
                int header = b[pos] & 0xff;
                boolean last = (header & 0x80) != 0;
                int type = header & 0x7f;
                int len = ((b[pos + 1] & 0xff) << 16) | ((b[pos + 2] & 0xff) << 8) | (b[pos + 3] & 0xff);
                int start = pos + 4;
                if (len < 0 || start + len > b.length) break;
                if (type == 4) {
                    readComments(t, b, start, len);
                } else if (type == 6 && t.cover == null) {
                    readPicture(t, b, start, len);
                }
                pos = start + len;
                if (last) break;
            }
        } catch (Exception ignored) {
        }
        return t;
    }

    private static void readComments(FlacTag t, byte[] b, int start, int len) {
        int p = start;
        int end = start + len;
        if (p + 4 > end) return;
        int vendorLen = le32(b, p);
        p += 4;
        if (vendorLen < 0 || p + vendorLen > end) return;
        p += vendorLen;
        if (p + 4 > end) return;
        int count = le32(b, p);
        p += 4;
        for (int i = 0; i < count && p + 4 <= end; i++) {
            int l = le32(b, p);
            p += 4;
            if (l < 0 || p + l > end) break;
            String kv = new String(b, p, l, java.nio.charset.Charset.forName("UTF-8"));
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
    }

    private static void readPicture(FlacTag t, byte[] b, int start, int len) {
        int p = start;
        int end = start + len;
        if (p + 8 > end) return;
        p += 4; // 图片类型
        int mimeLen = be32(b, p);
        p += 4;
        if (mimeLen < 0 || p + mimeLen > end) return;
        String mime = new String(b, p, mimeLen, java.nio.charset.Charset.forName("ISO-8859-1"));
        p += mimeLen;
        if (p + 4 > end) return;
        int descLen = be32(b, p);
        p += 4;
        if (descLen < 0 || p + descLen > end) return;
        p += descLen;
        p += 16; // 宽 高 色深 索引色
        if (p + 4 > end) return;
        int dataLen = be32(b, p);
        p += 4;
        if (dataLen <= 0 || p + dataLen > end) return;
        t.cover = Arrays.copyOfRange(b, p, p + dataLen);
        if (mime != null && !mime.isEmpty()) t.coverMime = mime;
    }

    // ---------------------------------------------------------------- 写入

    /** 重写标签块，返回完整的新文件字节；音频帧一字节不动。 */
    public byte[] write(byte[] orig) {
        if (!looksLikeFlac(orig)) return orig;
        java.io.ByteArrayOutputStream head = new java.io.ByteArrayOutputStream();
        byte[] magic = new byte[]{'f', 'L', 'a', 'C'};
        head.write(magic, 0, 4);

        java.util.List<byte[]> others = new java.util.ArrayList<byte[]>();
        int pos = 4;
        int audioStart = orig.length;
        while (pos + 4 <= orig.length) {
            int header = orig[pos] & 0xff;
            boolean last = (header & 0x80) != 0;
            int type = header & 0x7f;
            int len = ((orig[pos + 1] & 0xff) << 16) | ((orig[pos + 2] & 0xff) << 8) | (orig[pos + 3] & 0xff);
            int start = pos + 4;
            if (start + len > orig.length) {
                audioStart = pos;
                break;
            }
            if (type != 4 && type != 6 && type != 1) {
                // 0 STREAMINFO / 2 APPLICATION / 3 SEEKTABLE / 5 CUESHEET 等一律原样保留
                byte[] blk = new byte[len + 4];
                blk[0] = (byte) type;
                blk[1] = orig[pos + 1];
                blk[2] = orig[pos + 2];
                blk[3] = orig[pos + 3];
                System.arraycopy(orig, start, blk, 4, len);
                others.add(blk);
            }
            pos = start + len;
            if (last) {
                audioStart = pos;
                break;
            }
        }

        java.util.List<byte[]> outBlocks = new java.util.ArrayList<byte[]>();
        if (!others.isEmpty() && (others.get(0)[0] & 0x7f) == 0) {
            outBlocks.add(others.remove(0));  // STREAMINFO 必须在最前
        }
        outBlocks.add(buildComments());
        if (cover != null && cover.length > 0) {
            outBlocks.add(buildPicture());
        }
        outBlocks.addAll(others);
        if (!outBlocks.isEmpty()) {
            int pad = 8192;  // 留一点 padding，之后小改动不必整体搬移
            byte[] p = new byte[pad + 4];
            p[0] = 1;
            p[1] = (byte) ((pad >> 16) & 0xff);
            p[2] = (byte) ((pad >> 8) & 0xff);
            p[3] = (byte) (pad & 0xff);
            outBlocks.add(p);
        }

        for (int i = 0; i < outBlocks.size(); i++) {
            byte[] blk = outBlocks.get(i);
            blk[0] = (byte) ((blk[0] & 0x7f) | (i == outBlocks.size() - 1 ? 0x80 : 0));
            head.write(blk, 0, blk.length);
        }
        head.write(orig, audioStart, orig.length - audioStart);
        return head.toByteArray();
    }

    public static int audioOffset(byte[] orig) {
        if (!looksLikeFlac(orig)) return 0;
        int pos = 4;
        while (pos + 4 <= orig.length) {
            int header = orig[pos] & 0xff;
            int len = ((orig[pos + 1] & 0xff) << 16) | ((orig[pos + 2] & 0xff) << 8) | (orig[pos + 3] & 0xff);
            pos += 4 + len;
            if ((header & 0x80) != 0) return Math.min(pos, orig.length);
        }
        return pos;
    }

    private byte[] buildComments() {
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        java.util.List<String> items = new java.util.ArrayList<String>();
        add(items, "TITLE", title);
        add(items, "ALBUM", album);
        add(items, "ALBUMARTIST", albumArtist);
        add(items, "TRACKNUMBER", track);
        add(items, "DISCNUMBER", disc);
        add(items, "DATE", year);
        add(items, "GENRE", genre);
        add(items, "COMMENT", comment);
        add(items, "LYRICS", lyrics);
        if (!artist.isEmpty()) {
            for (String one : artist.split(" / ")) add(items, "ARTIST", one.trim());
        }
        byte[] vendor = "音笺".getBytes(java.nio.charset.Charset.forName("UTF-8"));
        writeLe32(body, vendor.length);
        body.write(vendor, 0, vendor.length);
        writeLe32(body, items.size());
        for (String it : items) {
            byte[] b = it.getBytes(java.nio.charset.Charset.forName("UTF-8"));
            writeLe32(body, b.length);
            body.write(b, 0, b.length);
        }
        return wrap(4, body.toByteArray());
    }

    private static void add(java.util.List<String> list, String k, String v) {
        if (v == null) return;
        String t = v.trim();
        if (t.isEmpty()) return;
        t = t.replace("\r", "");
        list.add(k + "=" + t);
    }

    private byte[] buildPicture() {
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        writeBe32(body, 3);  // 封面（正面）
        byte[] mime = (coverMime == null || coverMime.isEmpty() ? "image/jpeg" : coverMime)
                .getBytes(java.nio.charset.Charset.forName("ISO-8859-1"));
        writeBe32(body, mime.length);
        body.write(mime, 0, mime.length);
        writeBe32(body, 0);  // 描述为空
        writeBe32(body, Math.max(0, coverW));
        writeBe32(body, Math.max(0, coverH));
        writeBe32(body, 24);
        writeBe32(body, 0);
        writeBe32(body, cover.length);
        body.write(cover, 0, cover.length);
        return wrap(6, body.toByteArray());
    }

    private static byte[] wrap(int type, byte[] data) {
        byte[] out = new byte[data.length + 4];
        out[0] = (byte) type;
        out[1] = (byte) ((data.length >> 16) & 0xff);
        out[2] = (byte) ((data.length >> 8) & 0xff);
        out[3] = (byte) (data.length & 0xff);
        System.arraycopy(data, 0, out, 4, data.length);
        return out;
    }

    private static void writeLe32(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xff);
        o.write((v >> 8) & 0xff);
        o.write((v >> 16) & 0xff);
        o.write((v >> 24) & 0xff);
    }

    private static void writeBe32(java.io.ByteArrayOutputStream o, int v) {
        o.write((v >> 24) & 0xff);
        o.write((v >> 16) & 0xff);
        o.write((v >> 8) & 0xff);
        o.write(v & 0xff);
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private static int be32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }
}