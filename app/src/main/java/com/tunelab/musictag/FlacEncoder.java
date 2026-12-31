package com.tunelab.musictag;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * 纯 Java 的 FLAC 编码器（16 位、单/双声道）。
 *
 * 只做「无损存进去」这件事：按 4096 帧切块，每块自适应选 fixed 预测阶数（0~2），
 * 残差用 Rice 编码；比 verbatim（原样存 PCM）小一大截，也不需要任何第三方库。
 */
public class FlacEncoder {

    public static final int BLOCK = 4096;

    private final OutputStream out;
    private final int sampleRate;
    private final int channels;
    private final long totalSamples;

    private final short[] pend;         // 交错缓冲
    private int pendFrames = 0;
    private int frameNo = 0;
    private boolean headerDone = false;

    private final BitWriter frameBits = new BitWriter(64 * 1024);
    private final int[] chA = new int[BLOCK];
    private final int[] chB = new int[BLOCK];
    private final int[] res = new int[BLOCK];

    /** 额外元数据：字符串注释（TITLE=xxx 这种）和封面。可以为空。 */
    private String[] comments;
    private byte[] cover;

    public FlacEncoder(OutputStream out, int sampleRate, int channels, long totalSamples) {
        this.out = out;
        this.sampleRate = sampleRate;
        this.channels = channels >= 2 ? 2 : 1;
        this.totalSamples = totalSamples;
        this.pend = new short[BLOCK * this.channels];
    }

    public void setMeta(String[] comments, byte[] cover) {
        this.comments = comments;
        this.cover = cover;
    }

    public void write(short[] data, int frames) throws IOException {
        int off = 0;
        while (off < frames) {
            int need = BLOCK - pendFrames;
            int take = Math.min(need, frames - off);
            for (int i = 0; i < take * channels; i++) pend[pendFrames * channels + i] = data[off * channels + i];
            pendFrames += take;
            off += take;
            if (pendFrames == BLOCK) {
                emitFrame(BLOCK);
                pendFrames = 0;
            }
        }
    }

    public void finish() throws IOException {
        if (pendFrames > 0) {
            emitFrame(pendFrames);
            pendFrames = 0;
        }
        out.flush();
    }

    /* ------------------------------------------------------------------ 帧 */

    private void emitFrame(int n) throws IOException {
        if (!headerDone) {
            writeStreamHeader();
            headerDone = true;
        }
        frameBits.reset();

        // 帧头
        frameBits.write(0x3FFE, 14);   // sync
        frameBits.write(0, 1);         // reserved
        frameBits.write(0, 1);         // 固定块长
        frameBits.write(0x7, 4);       // 块长码 0111：显式 16 位
        frameBits.write(0xD, 4);       // 采样率码 1101：显式 16 位 Hz
        frameBits.write(channels == 2 ? 0x1 : 0x0, 4);
        frameBits.write(0x4, 3);       // 16 位
        frameBits.write(0, 1);         // reserved
        writeUtf8(frameNo++);
        frameBits.write(n - 1, 16);    // 块长
        frameBits.write(sampleRate, 16);

        // 头部的 CRC-8
        byte[] head = frameBits.bytesSoFar();
        frameBits.write(crc8(head), 8);

        // 各声道子帧
        for (int ch = 0; ch < channels; ch++) {
            int[] s = ch == 0 ? chA : chB;
            for (int i = 0; i < n; i++) s[i] = pend[i * channels + ch];
            writeSubframe(s, n);
        }
        frameBits.alignToByte();

        byte[] frame = frameBits.toByteArray();
        int crc = crc16(frame, frame.length);
        out.write(frame);
        out.write((crc >> 8) & 0xFF);
        out.write(crc & 0xFF);
    }

    private void writeSubframe(int[] s, int n) {
        boolean constant = true;
        for (int i = 1; i < n; i++) {
            if (s[i] != s[0]) {
                constant = false;
                break;
            }
        }
        if (constant) {
            frameBits.write(0, 1);
            frameBits.write(0, 6);       // 000000 常量
            frameBits.write(0, 1);
            frameBits.write(s[0], 16);
            return;
        }

        // 试几个 fixed 阶数，取残差绝对值和最小的
        int bestOrder = 0;
        long bestCost = Long.MAX_VALUE;
        int maxOrder = Math.min(2, n - 1);
        for (int o = 0; o <= maxOrder; o++) {
            long cost = 0;
            for (int i = o; i < n; i++) {
                int p;
                if (o == 0) p = 0;
                else if (o == 1) p = s[i - 1];
                else p = 2 * s[i - 1] - s[i - 2];
                int v = s[i] - p;
                cost += Math.abs(v);
                if (cost > bestCost) break;
            }
            if (cost < bestCost) {
                bestCost = cost;
                bestOrder = o;
            }
        }

        int o = bestOrder;
        for (int i = 0; i < o; i++) res[i] = 0;
        for (int i = o; i < n; i++) {
            int p;
            if (o == 0) p = 0;
            else if (o == 1) p = s[i - 1];
            else p = 2 * s[i - 1] - s[i - 2];
            res[i] = s[i] - p;
        }

        frameBits.write(0, 1);
        frameBits.write(0x08 | o, 6);   // 001xxx：fixed，xxx 是阶数
        frameBits.write(0, 1);
        for (int i = 0; i < o; i++) frameBits.write(s[i], 16);

        frameBits.write(0, 2);          // Rice，4 位参数
        frameBits.write(0, 4);          // 分区数 = 1

        int k = bestK(res, o, n);
        frameBits.write(k, 4);
        for (int i = o; i < n; i++) {
            int v = res[i];
            long u = ((long) v << 1) ^ (v >> 31);
            long q = u >>> k;
            for (long j = 0; j < q; j++) frameBits.write(0, 1);
            frameBits.write(1, 1);
            if (k > 0) frameBits.write((int) (u & ((1 << k) - 1)), k);
        }
    }

    private int bestK(int[] res, int from, int n) {
        int best = 0;
        long bestCost = Long.MAX_VALUE;
        for (int k = 0; k <= 14; k++) {
            long cost = 0;
            for (int i = from; i < n; i++) {
                int v = res[i];
                long u = ((long) v << 1) ^ (v >> 31);
                cost += (u >>> k) + 1 + k;
                if (cost > bestCost) break;
            }
            if (cost < bestCost) {
                bestCost = cost;
                best = k;
            }
        }
        return best;
    }

    /* -------------------------------------------------------------- 头部 */

    private void writeStreamHeader() throws IOException {
        out.write('f');
        out.write('L');
        out.write('a');
        out.write('C');

        boolean hasComments = comments != null && comments.length > 0;
        boolean hasCover = cover != null && cover.length > 0;

        BitWriter bw = new BitWriter(64);
        bw.write(BLOCK, 16);                 // min block size
        bw.write(BLOCK, 16);                 // max block size
        bw.write(0, 24);                     // min frame size
        bw.write(0, 24);                     // max frame size
        bw.write(sampleRate, 20);
        bw.write(channels - 1, 3);
        bw.write(15, 5);                     // 16 位
        bw.writeLong(totalSamples <= 0 ? 0 : totalSamples, 36);
        for (int i = 0; i < 16; i++) bw.write(0, 8);   // MD5 未知
        byte[] sInfo = bw.toByteArray();
        writeBlockHeader(0, sInfo.length, !hasComments && !hasCover);
        out.write(sInfo);

        if (hasComments) {
            byte[] vc = vorbisComments(comments);
            writeBlockHeader(4, vc.length, !hasCover);
            out.write(vc);
        }
        if (hasCover) {
            byte[] pic = pictureBlock(cover);
            writeBlockHeader(6, pic.length, true);
            out.write(pic);
        }
    }

    private void writeBlockHeader(int type, int len, boolean last) throws IOException {
        out.write((last ? 0x80 : 0x00) | (type & 0x7F));
        out.write((len >> 16) & 0xFF);
        out.write((len >> 8) & 0xFF);
        out.write(len & 0xFF);
    }

    private byte[] vorbisComments(String[] cs) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        String vendor = "shengjian";
        writeLe32(b, vendor.length());
        b.write(vendor.getBytes("UTF-8"));
        writeLe32(b, cs.length);
        for (String c : cs) {
            byte[] raw = c.getBytes("UTF-8");
            writeLe32(b, raw.length);
            b.write(raw);
        }
        return b.toByteArray();
    }

    private byte[] pictureBlock(byte[] img) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        writeBe32(b, 3);                       // 前封面
        boolean png = img.length > 4 && (img[0] & 0xFF) == 0x89 && img[1] == 'P';
        byte[] mime = (png ? "image/png" : "image/jpeg").getBytes("UTF-8");
        writeBe32(b, mime.length);
        b.write(mime);
        writeBe32(b, 0);                       // 描述
        writeBe32(b, 0);                       // 宽
        writeBe32(b, 0);                       // 高
        writeBe32(b, 0);                       // 位深
        writeBe32(b, 0);                       // 调色板
        writeBe32(b, img.length);
        b.write(img);
        return b.toByteArray();
    }

    private static void writeLe32(ByteArrayOutputStream b, int v) {
        b.write(v & 0xFF);
        b.write((v >> 8) & 0xFF);
        b.write((v >> 16) & 0xFF);
        b.write((v >> 24) & 0xFF);
    }

    private static void writeBe32(ByteArrayOutputStream b, int v) {
        b.write((v >> 24) & 0xFF);
        b.write((v >> 16) & 0xFF);
        b.write((v >> 8) & 0xFF);
        b.write(v & 0xFF);
    }

    /* -------------------------------------------------------------- 位写 */

    private static class BitWriter {
        private byte[] buf;
        private int len = 0;
        private int cur = 0;
        private int curBits = 0;

        BitWriter(int cap) {
            buf = new byte[cap];
        }

        void reset() {
            len = 0;
            cur = 0;
            curBits = 0;
        }

        void write(int value, int bits) {
            for (int i = bits - 1; i >= 0; i--) {
                cur = (cur << 1) | ((value >> i) & 1);
                curBits++;
                if (curBits == 8) {
                    push(cur & 0xFF);
                    cur = 0;
                    curBits = 0;
                }
            }
        }

        void writeLong(long value, int bits) {
            for (int i = bits - 1; i >= 0; i--) {
                cur = (cur << 1) | (int) ((value >> i) & 1);
                curBits++;
                if (curBits == 8) {
                    push(cur & 0xFF);
                    cur = 0;
                    curBits = 0;
                }
            }
        }

        void alignToByte() {
            while (curBits != 0) write(0, 1);
        }

        private void push(int b) {
            if (len == buf.length) {
                byte[] n = new byte[buf.length * 2];
                System.arraycopy(buf, 0, n, 0, len);
                buf = n;
            }
            buf[len++] = (byte) b;
        }

        byte[] toByteArray() {
            byte[] out = new byte[len];
            System.arraycopy(buf, 0, out, 0, len);
            return out;
        }

        /** 已经写完、对齐到字节的部分。 */
        byte[] bytesSoFar() {
            return toByteArray();
        }
    }

    /** FLAC 的「UTF-8 变体」：允许 36 位整数。 */
    private void writeUtf8(int v) {
        if (v < 0x80) {
            frameBits.write(v, 8);
        } else if (v < 0x800) {
            frameBits.write(0xC0 | (v >> 6), 8);
            frameBits.write(0x80 | (v & 0x3F), 8);
        } else if (v < 0x10000) {
            frameBits.write(0xE0 | (v >> 12), 8);
            frameBits.write(0x80 | ((v >> 6) & 0x3F), 8);
            frameBits.write(0x80 | (v & 0x3F), 8);
        } else if (v < 0x200000) {
            frameBits.write(0xF0 | (v >> 18), 8);
            frameBits.write(0x80 | ((v >> 12) & 0x3F), 8);
            frameBits.write(0x80 | ((v >> 6) & 0x3F), 8);
            frameBits.write(0x80 | (v & 0x3F), 8);
        } else if (v < 0x4000000) {
            frameBits.write(0xF8 | (v >> 24), 8);
            frameBits.write(0x80 | ((v >> 18) & 0x3F), 8);
            frameBits.write(0x80 | ((v >> 12) & 0x3F), 8);
            frameBits.write(0x80 | ((v >> 6) & 0x3F), 8);
            frameBits.write(0x80 | (v & 0x3F), 8);
        } else {
            frameBits.write(0xFC | (v >> 30), 8);
            frameBits.write(0x80 | ((v >> 24) & 0x3F), 8);
            frameBits.write(0x80 | ((v >> 18) & 0x3F), 8);
            frameBits.write(0x80 | ((v >> 12) & 0x3F), 8);
            frameBits.write(0x80 | ((v >> 6) & 0x3F), 8);
            frameBits.write(0x80 | (v & 0x3F), 8);
        }
    }

    /* -------------------------------------------------------------- CRC */

    private static int crc8(byte[] data) {
        int crc = 0;
        for (byte b : data) {
            crc ^= (b & 0xFF);
            for (int i = 0; i < 8; i++) {
                crc = (crc & 0x80) != 0 ? ((crc << 1) ^ 0x07) & 0xFF : (crc << 1) & 0xFF;
            }
        }
        return crc & 0xFF;
    }

    private static int crc16(byte[] data, int len) {
        int crc = 0;
        for (int i = 0; i < len; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int b = 0; b < 8; b++) {
                crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x8005) & 0xFFFF : (crc << 1) & 0xFFFF;
            }
        }
        return crc & 0xFFFF;
    }
}