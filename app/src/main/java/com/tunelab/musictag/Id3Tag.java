package com.tunelab.musictag;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 极简 ID3v2 读写：解析 v2.2/2.3/2.4，回写为 v2.3（兼容性最好）。
 */
public class Id3Tag {

    private static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final Charset UTF16LE = Charset.forName("UTF-16LE");
    private static final Charset UTF16BE = Charset.forName("UTF-16BE");

    public boolean present = false;
    public int version = 3;
    public int audioOffset = 0;

    public String title = "";
    public String artist = "";
    public String album = "";
    public String albumArtist = "";
    public String disc = "";
    public String track = "";
    public String year = "";
    public String genre = "";
    public String comment = "";
    public String lyrics = "";
    public byte[] cover = null;
    public String coverMime = "image/jpeg";

    public final List<RawFrame> extra = new ArrayList<RawFrame>();

    public static class RawFrame {
        public String id;
        public byte[] data;
        public int flags;

        RawFrame(String id, byte[] data, int flags) {
            this.id = id;
            this.data = data;
            this.flags = flags;
        }
    }

    // ---------------------------------------------------------------- 读取

    public static Id3Tag parse(byte[] b) {
        Id3Tag t = new Id3Tag();
        if (b == null || b.length < 10) return t;
        if (b[0] != 'I' || b[1] != 'D' || b[2] != '3') return t;

        try {
            t.present = true;
            t.version = b[3] & 0xff;
            int flags = b[5] & 0xff;
            int size = syncsafe(b, 6);
            int tagEnd = Math.min(10 + size, b.length);
            t.audioOffset = 10 + size;

            int pos = 10;
            if ((flags & 0x40) != 0) {
                if (t.version == 4) {
                    int ext = syncsafe(b, pos);
                    pos += Math.max(ext, 6);
                } else {
                    int ext = be32(b, pos);
                    pos += 4 + ext;
                }
            }
            if (t.version == 2) {
                // v2.2 帧 ID 为 3 字节，解析方式不同；此处只识别标签头，避免脏数据
                return t;
            }

            while (pos + 10 <= tagEnd) {
                String id = new String(b, pos, 4, LATIN1);
                if (id.charAt(0) == 0) break;
                int fsz = (t.version == 4) ? syncsafe(b, pos + 4) : be32(b, pos + 4);
                int fflags = ((b[pos + 8] & 0xff) << 8) | (b[pos + 9] & 0xff);
                if (fsz <= 0 || pos + 10 + fsz > tagEnd) break;
                byte[] data = Arrays.copyOfRange(b, pos + 10, pos + 10 + fsz);
                handleFrame(t, id, data, fflags);
                pos += 10 + fsz;
            }
        } catch (Exception e) {
            // 结构损坏时保留已解析内容
        }
        return t;
    }

    private static void handleFrame(Id3Tag t, String id, byte[] data, int flags) {
        if (data.length == 0) return;
        try {
            if ("TIT2".equals(id)) t.title = decodeText(data);
            else if ("TPE1".equals(id)) t.artist = decodeText(data);
            else if ("TALB".equals(id)) t.album = decodeText(data);
            else if ("TPE2".equals(id)) t.albumArtist = decodeText(data);
            else if ("TRCK".equals(id)) t.track = decodeText(data);
            else if ("TPOS".equals(id)) t.disc = decodeText(data);
            else if ("TYER".equals(id) || "TDRC".equals(id) || "TDOR".equals(id)) {
                if (t.year.isEmpty()) t.year = decodeText(data);
            } else if ("TCON".equals(id)) t.genre = normalizeGenre(decodeText(data));
            else if ("COMM".equals(id)) t.comment = decodeComment(data);
            else if ("USLT".equals(id)) t.lyrics = decodeComment(data);
            else if ("APIC".equals(id)) {
                if (t.cover == null) decodeApic(t, data);
                else t.extra.add(new RawFrame(id, data, flags & 0x7f7f));
            } else {
                t.extra.add(new RawFrame(id, data, flags & 0x7f7f));
            }
        } catch (Exception ignored) {
            t.extra.add(new RawFrame(id, data, flags & 0x7f7f));
        }
    }

    private static void decodeApic(Id3Tag t, byte[] d) {
        int enc = d[0] & 0xff;
        int i = 1;
        int start = i;
        while (i < d.length && d[i] != 0) i++;
        String mime = new String(d, start, i - start, LATIN1);
        i++;                       // 结束 mime
        if (i >= d.length) return;
        i++;                       // 图片类型
        if (enc == 1 || enc == 2) {
            while (i + 1 < d.length && !(d[i] == 0 && d[i + 1] == 0)) i += 2;
            i += 2;
        } else {
            while (i < d.length && d[i] != 0) i++;
            i++;
        }
        if (i >= d.length) return;
        t.coverMime = (mime == null || mime.isEmpty() || mime.startsWith("image/")) ? mime : "image/jpeg";
        if (t.coverMime == null || t.coverMime.isEmpty()) t.coverMime = "image/jpeg";
        t.cover = Arrays.copyOfRange(d, i, d.length);
    }

    private static String decodeComment(byte[] d) {
        int enc = d[0] & 0xff;
        int i = 1;
        i += 3; // 语言
        if (i > d.length) return "";
        if (enc == 1 || enc == 2) {
            while (i + 1 < d.length && !(d[i] == 0 && d[i + 1] == 0)) i += 2;
            i += 2;
        } else {
            while (i < d.length && d[i] != 0) i++;
            i++;
        }
        if (i >= d.length) return "";
        return decodeBody(Arrays.copyOfRange(d, i, d.length), enc);
    }

    private static String decodeText(byte[] d) {
        if (d.length == 0) return "";
        return decodeBody(Arrays.copyOfRange(d, 1, d.length), d[0] & 0xff);
    }

    /** body 已经是纯内容（不含编码字节）。 */
    private static String decodeBody(byte[] body, int enc) {
        String s;
        try {
            if (enc == 1) {
                if (body.length >= 2 && (body[0] & 0xff) == 0xFE && (body[1] & 0xff) == 0xFF) {
                    s = new String(body, 2, body.length - 2, UTF16BE);
                } else if (body.length >= 2 && (body[0] & 0xff) == 0xFF && (body[1] & 0xff) == 0xFE) {
                    s = new String(body, 2, body.length - 2, UTF16LE);
                } else {
                    s = new String(body, UTF16BE);
                }
            } else if (enc == 2) {
                s = new String(body, UTF16BE);
            } else if (enc == 3) {
                s = new String(body, UTF8);
            } else {
                s = new String(body, LATIN1);
            }
        } catch (Exception e) {
            s = new String(body, LATIN1);
        }
        return stripNulls(s).trim();
    }

    private static String stripNulls(String s) {
        int e = s.length();
        while (e > 0) {
            char c = s.charAt(e - 1);
            if (c == 0 || c == '\uFFFD' || c == ' ') e--;
            else break;
        }
        return s.substring(0, e);
    }

    // ---------------------------------------------------------------- 写回

    /** 生成 v2.3 标签字节（含 1KB 空白区）。 */
    public byte[] build() throws IOException {
        ByteArrayOutputStream f = new ByteArrayOutputStream();

        putText(f, "TIT2", title);
        putText(f, "TPE1", artist);
        putText(f, "TALB", album);
        putText(f, "TPE2", albumArtist);
        putText(f, "TRCK", track);
        putText(f, "TPOS", disc);
        putText(f, "TYER", year);
        putText(f, "TCON", genre);
        if (!comment.isEmpty()) {
            ByteArrayOutputStream d = new ByteArrayOutputStream();
            d.write(1);
            d.write("chi".getBytes(LATIN1));
            writeUtf16(d, "");     // 空描述（含 BOM 与结束符）
            writeUtf16(d, comment);
            writeFrame(f, "COMM", d.toByteArray(), 0);
        }
        if (!lyrics.isEmpty()) {
            ByteArrayOutputStream d = new ByteArrayOutputStream();
            d.write(1);
            d.write("chi".getBytes(LATIN1));
            writeUtf16(d, "");
            writeUtf16(d, lyrics);
            writeFrame(f, "USLT", d.toByteArray(), 0);
        }
        if (cover != null && cover.length > 0) {
            ByteArrayOutputStream d = new ByteArrayOutputStream();
            d.write(0);
            d.write(coverMime.getBytes(LATIN1));
            d.write(0);
            d.write(3); // 封面（front cover）
            d.write(0);
            d.write(cover);
            writeFrame(f, "APIC", d.toByteArray(), 0);
        }
        for (RawFrame r : extra) {
            if (r.id == null || r.id.length() != 4) continue;
            writeFrame(f, r.id, r.data, r.flags);
        }

        int pad = 1024;
        int tagSize = f.size() + pad;
        ByteArrayOutputStream out = new ByteArrayOutputStream(tagSize + 10);
        out.write('I');
        out.write('D');
        out.write('3');
        out.write(3); // v2.3
        out.write(0);
        out.write(0); // flags
        out.write((tagSize >>> 21) & 0x7f);
        out.write((tagSize >>> 14) & 0x7f);
        out.write((tagSize >>> 7) & 0x7f);
        out.write(tagSize & 0x7f);
        out.write(f.toByteArray());
        out.write(new byte[pad]);
        return out.toByteArray();
    }

    private static void putText(ByteArrayOutputStream out, String id, String value) throws IOException {
        if (value == null || value.trim().isEmpty()) return;
        ByteArrayOutputStream d = new ByteArrayOutputStream();
        d.write(1);
        d.write(0xFF);
        d.write(0xFE);
        d.write(textBody(value.trim()));
        writeFrame(out, id, d.toByteArray(), 0);
    }

    private static byte[] textBody(String s) {
        return s.getBytes(UTF16LE);
    }

    /** 写入 BOM + UTF-16LE 内容 + 双字节结束符。 */
    private static void writeUtf16(ByteArrayOutputStream out, String s) throws IOException {
        out.write(0xFF);
        out.write(0xFE);
        out.write(s.getBytes(UTF16LE));
        out.write(0);
        out.write(0);
    }

    private static void writeFrame(ByteArrayOutputStream out, String id, byte[] data, int flags) throws IOException {
        int n = data.length;
        out.write(id.getBytes(LATIN1));
        out.write((n >>> 24) & 0xff);
        out.write((n >>> 16) & 0xff);
        out.write((n >>> 8) & 0xff);
        out.write(n & 0xff);
        out.write((flags >>> 8) & 0xff);
        out.write(flags & 0xff);
        out.write(data);
    }

    // ---------------------------------------------------------------- 工具

    private static int be32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16)
                | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    private static int syncsafe(byte[] b, int o) {
        return ((b[o] & 0x7f) << 21) | ((b[o + 1] & 0x7f) << 14)
                | ((b[o + 2] & 0x7f) << 7) | (b[o + 3] & 0x7f);
    }

    public static boolean looksLikeMp3(byte[] b) {
        if (b == null || b.length < 4) return false;
        if (b[0] == 'I' && b[1] == 'D' && b[2] == '3') return true;
        return (b[0] & 0xff) == 0xFF && (b[1] & 0xE0) == 0xE0;
    }

    public static boolean looksLikeFlac(byte[] b) {
        return b != null && b.length > 4 && b[0] == 'f' && b[1] == 'L' && b[2] == 'a' && b[3] == 'C';
    }

    public static boolean looksLikeWav(byte[] b) {
        return b != null && b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[4] == 'W' && b[5] == 'A' && b[6] == 'V' && b[7] == 'E';
    }

    public static boolean looksLikeAudio(byte[] b) {
        if (looksLikeMp3(b) || looksLikeFlac(b)) return true;
        if (b == null || b.length < 12) return false;
        if (looksLikeWav(b)) return true; // wav
        if (b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') return true; // m4a
        return b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S';
    }

    private static final String[] GENRES = {
            "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
            "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock",
            "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack",
            "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance",
            "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
            "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop",
            "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic",
            "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta",
            "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret",
            "New Wave", "Psychadelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal",
            "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock"
    };

    private static String normalizeGenre(String v) {
        if (v == null) return "";
        String s = v.trim();
        if (s.startsWith("(")) {
            int close = s.indexOf(')');
            if (close > 1) {
                String num = s.substring(1, close);
                try {
                    int idx = Integer.parseInt(num);
                    if (idx >= 0 && idx < GENRES.length) {
                        String rest = s.substring(close + 1).trim();
                        return rest.isEmpty() ? GENRES[idx] : GENRES[idx];
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return s;
    }
}