package com.tunelab.musictag;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * MP4 / M4A 容器的歌词（iTunes ©lyr atom）极简读写。
 *
 * 只动 moov → udta → meta → ilst 里的 ©lyr 原子，其余盒（含 mdat 音频数据）
 * 逐字节保留；定位不到标准 ilst 结构时返回 null，由上层走原有兜底流程。
 */
final class Mp4Tag {

    private static final String LYR = "©lyr";

    private static final class Box {
        int off;
        int size;
        String type;
        int payload;
    }

    /** 开头是 ftyp 盒即视为 MP4 / M4A 容器。 */
    public static boolean looksLikeMp4(byte[] b) {
        return b != null && b.length >= 12
                && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p';
    }

    private static int u32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16)
                | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    private static void put32(byte[] b, int o, int v) {
        b[o] = (byte) (v >>> 24);
        b[o + 1] = (byte) (v >>> 16);
        b[o + 2] = (byte) (v >>> 8);
        b[o + 3] = (byte) v;
    }

    private static List<Box> children(byte[] b, int off, int end) {
        List<Box> out = new ArrayList<Box>();
        while (off + 8 <= end) {
            int size = u32(b, off);
            String type = new String(b, off + 4, 4, StandardCharsets.ISO_8859_1);
            int hdr = 8;
            if (size == 1) {
                size = (int) (((long) u32(b, off + 8) << 32) | (u32(b, off + 12) & 0xffffffffL));
                hdr = 16;
            } else if (size == 0) {
                size = end - off;
            }
            if (size < 8) break;
            Box x = new Box();
            x.off = off;
            x.size = size;
            x.type = type;
            x.payload = off + hdr;
            out.add(x);
            off += size;
        }
        return out;
    }

    private static Box find(List<Box> l, String t) {
        for (Box x : l) {
            if (x.type.equals(t)) return x;
        }
        return null;
    }

    /** 定位 moov → udta → meta → ilst，返回 ilst 盒；找不到返回 null。 */
    private static Box ilstBox(byte[] b) {
        Box moov = find(children(b, 0, b.length), "moov");
        if (moov == null) return null;
        Box udta = find(children(b, moov.payload, moov.off + moov.size), "udta");
        if (udta == null) return null;
        Box meta = find(children(b, udta.payload, udta.off + udta.size), "meta");
        if (meta == null) return null;
        // meta 是 FullBox：头部后有 4 字节 version/flags，再是子盒
        return find(children(b, meta.payload + 4, meta.off + meta.size), "ilst");
    }

    private static byte[] box(String type, byte[] body) {
        byte[] out = new byte[8 + body.length];
        put32(out, 0, 8 + body.length);
        System.arraycopy(type.getBytes(StandardCharsets.ISO_8859_1), 0, out, 4, 4);
        System.arraycopy(body, 0, out, 8, body.length);
        return out;
    }

    /** iTunes 文本原子里嵌套的 data 盒：type=1(UTF-8)、locale=0。 */
    private static byte[] dataBox(byte[] value) {
        byte[] body = new byte[8 + value.length];
        put32(body, 0, 1);
        put32(body, 4, 0);
        System.arraycopy(value, 0, body, 8, value.length);
        return box("data", body);
    }

    private static byte[] lyrAtom(String lyrics) {
        return box(LYR, dataBox(lyrics.getBytes(StandardCharsets.UTF_8)));
    }

    /** 从原子载荷里取内嵌 data 盒的文本；解析不到返回 null。 */
    private static String textOf(byte[] b, Box atom) {
        int payEnd = atom.off + atom.size;
        int dp = indexOf(b, atom.payload, payEnd, "data".getBytes(StandardCharsets.ISO_8859_1));
        if (dp < 0) return null;
        int ds = u32(b, dp - 4);
        int valStart = dp + 12; // 'data' 后 type(4) + locale(4)
        int valEnd = Math.min(dp + ds, payEnd);
        if (valEnd <= valStart) return null;
        return new String(b, valStart, valEnd - valStart, StandardCharsets.UTF_8);
    }

    private static int indexOf(byte[] b, int from, int end, byte[] needle) {
        outer:
        for (int i = from; i + needle.length <= end; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (b[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /** 读取 M4A 内嵌歌词；没有或解析不到返回空串。 */
    public static String readLyrics(byte[] b) {
        if (!looksLikeMp4(b)) return "";
        Box ilst = ilstBox(b);
        if (ilst == null) return "";
        Box lyr = find(children(b, ilst.payload, ilst.off + ilst.size), LYR);
        if (lyr == null) return "";
        String s = textOf(b, lyr);
        return s == null ? "" : s;
    }

    /**
     * 把歌词写进 M4A 的 ©lyr 原子。
     * 结构识别失败返回 null；成功返回新文件字节，其余音频字节保持原样。
     */
    public static byte[] writeLyrics(byte[] b, String lyrics) {
        if (!looksLikeMp4(b)) return null;
        Box moov = find(children(b, 0, b.length), "moov");
        if (moov == null) return null;
        Box udta = find(children(b, moov.payload, moov.off + moov.size), "udta");
        if (udta == null) return null;
        Box meta = find(children(b, udta.payload, udta.off + udta.size), "meta");
        if (meta == null) return null;
        Box ilst = find(children(b, meta.payload + 4, meta.off + meta.size), "ilst");
        if (ilst == null) return null;
        String lyr = lyrics == null ? "" : lyrics;
        byte[] lyrAtom = lyrAtom(lyr);

        // 重建 ilst：去掉旧 ©lyr，保留其余原子，末尾追加新的 ©lyr
        java.io.ByteArrayOutputStream ilstBody = new java.io.ByteArrayOutputStream();
        for (Box c : children(b, ilst.payload, ilst.off + ilst.size)) {
            if (!c.type.equals(LYR)) ilstBody.write(b, c.off, c.size);
        }
        ilstBody.write(lyrAtom, 0, lyrAtom.length);
        byte[] ilstNew = box("ilst", ilstBody.toByteArray());

        // 重建 meta：保留非 ilst 子盒，ilst 换成新的；头部后 4 字节 version/flags 为 0
        java.io.ByteArrayOutputStream metaBody = new java.io.ByteArrayOutputStream();
        metaBody.write(new byte[4], 0, 4);
        for (Box c : children(b, meta.payload + 4, meta.off + meta.size)) {
            if (c.type.equals("ilst")) metaBody.write(ilstNew, 0, ilstNew.length);
            else metaBody.write(b, c.off, c.size);
        }
        byte[] metaNew = box("meta", metaBody.toByteArray());

        // 重建 udta
        java.io.ByteArrayOutputStream udtaBody = new java.io.ByteArrayOutputStream();
        for (Box c : children(b, udta.payload, udta.off + udta.size)) {
            if (c.type.equals("meta")) udtaBody.write(metaNew, 0, metaNew.length);
            else udtaBody.write(b, c.off, c.size);
        }
        byte[] udtaNew = box("udta", udtaBody.toByteArray());

        // 重建 moov
        java.io.ByteArrayOutputStream moovBody = new java.io.ByteArrayOutputStream();
        for (Box c : children(b, moov.payload, moov.off + moov.size)) {
            if (c.type.equals("udta")) moovBody.write(udtaNew, 0, udtaNew.length);
            else moovBody.write(b, c.off, c.size);
        }
        byte[] moovNew = box("moov", moovBody.toByteArray());

        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(b, 0, moov.off);
        out.write(moovNew, 0, moovNew.length);
        out.write(b, moov.off + moov.size, b.length - (moov.off + moov.size));
        return out.toByteArray();
    }

    private Mp4Tag() {
    }
}
