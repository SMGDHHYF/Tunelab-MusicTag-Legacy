package com.tunelab.musictag;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * MP4 / M4A / AAC 里的音频 → FLAC。
 *
 * 解码交给系统 MediaCodec（AAC 解码器），编码是自带的 FlacEncoder，
 * 所以不依赖 ffmpeg、不需要联网，也不会有音质损失（PCM 原样写进 FLAC）。
 */
public class Mp4ToFlac {

    public interface Progress {
        void onProgress(int percent, String note);
    }

    public static class Info {
        public int sampleRate;
        public int channels;
        public long durationMs;
        public String title = "";
        public String artist = "";
        public String album = "";
        public byte[] cover;
        /** 轨道真实编码 mime，如 audio/mp4a-latm、audio/alac。 */
        public String codec = "";
        /** 是否是本应用能解码的 AAC 编码。 */
        public boolean aac = false;
    }

    /** AAC 系列编码的 mime 才走系统 AAC 解码器。 */
    public static boolean isAacMime(String mime) {
        if (mime == null) return false;
        String m = mime.toLowerCase();
        return m.equals("audio/mp4a-latm") || m.equals("audio/aac")
                || m.equals("audio/aac-latm") || m.equals("audio/3gpp")
                || m.equals("audio/aacp");
    }

    /** 给用户看的编码名称。 */
    public static String friendlyCodec(String mime) {
        if (mime == null || mime.isEmpty()) return "未知";
        String m = mime.toLowerCase();
        if (m.equals("audio/alac")) return "ALAC 苹果无损";
        if (m.equals("audio/mpeg") || m.equals("audio/mp3")) return "MP3";
        if (m.equals("audio/flac") || m.equals("audio/x-flac")) return "FLAC";
        if (m.equals("audio/opus")) return "Opus";
        if (m.equals("audio/vorbis")) return "Vorbis";
        if (m.equals("audio/wav") || m.equals("audio/x-wav")) return "WAV";
        return mime;
    }

    /** 能不能走这条路：只认容器里带 AAC 的这几种扩展名。 */
    public static boolean looksConvertible(String name) {
        if (name == null) return false;
        String n = name.toLowerCase();
        return n.endsWith(".m4a") || n.endsWith(".mp4") || n.endsWith(".aac")
                || n.endsWith(".m4b") || n.endsWith(".m4r");
    }

    /** 先探一下源文件的基本信息，失败返回 null。 */
    public static Info probe(Context ctx, Uri uri) {
        Info info = new Info();
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(ctx, uri);
            info.title = safe(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
            info.artist = safe(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
            info.album = safe(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
            info.cover = mmr.getEmbeddedPicture();
            String ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (ms != null) {
                try {
                    info.durationMs = Long.parseLong(ms);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        } finally {
            try {
                mmr.release();
            } catch (Exception ignored) {
            }
        }

        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(ctx, uri, null);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    info.codec = mime;
                    info.aac = isAacMime(mime);
                    info.sampleRate = f.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                            ? f.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 0;
                    info.channels = f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                            ? f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 0;
                    break;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try {
                ex.release();
            } catch (Exception ignored) {
            }
        }
        return info.sampleRate > 0 ? info : null;
    }

    /** 生成输出文件：优先放在源文件旁边，放不了就放 Music 目录。 */
    public static File targetFor(Context ctx, Uri uri) {
        String name = Util.queryName(ctx, uri);
        String base = name;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        if (base.isEmpty()) base = "转换结果";

        File dir = null;
        String path = queryPath(ctx, uri);
        if (path != null) {
            File src = new File(path);
            dir = src.getParentFile();
        }
        if (dir == null || !dir.isDirectory() || !dir.canWrite()) {
            dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_MUSIC), "");
            dir.mkdirs();
        }
        File f = new File(dir, base + ".flac");
        int i = 1;
        while (f.exists() && i < 500) {
            f = new File(dir, base + " (" + i + ").flac");
            i++;
        }
        return f;
    }

    private static String queryPath(Context ctx, Uri uri) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DATA}, null, null, null);
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        if ("file".equals(uri.getScheme())) return uri.getPath();
        return null;
    }

    /**
     * 真正开始转。成功返回 null，失败返回给用户看的错误文案。
     * outputFile 是生成出来的文件。
     */
    public static String convert(Context ctx, Uri uri, File outputFile,
                                 Progress p, AtomicBoolean cancel) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        BufferedOutputStream bos = null;
        FlacEncoder enc = null;
        boolean ok = false;
        try {
            ex.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    fmt = f;
                    break;
                }
            }
            if (track < 0 || fmt == null) return "这个文件里没有音频轨道";

            ex.selectTrack(track);
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            int srcSr = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int srcCh = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            long durUs = fmt.containsKey(MediaFormat.KEY_DURATION)
                    ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;

            // 非 AAC 编码（常见是 ALAC 苹果无损）不进解码器，直接给人话提示。
            if (!isAacMime(mime)) {
                return "这个文件是 " + friendlyCodec(mime) + " 编码，"
                        + "本应用只支持 AAC 编码的 m4a/mp4/aac 转 FLAC";
            }

            // 用干净的格式配置解码器，不复用 Extractor 原始格式里的轨道专属键。
            MediaFormat decFmt = MediaFormat.createAudioFormat(mime, srcSr, srcCh);
            decFmt.setInteger(MediaFormat.KEY_PCM_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT);
            try {
                dec = MediaCodec.createDecoderByType(mime);
            } catch (Exception e) {
                return "系统找不到 " + friendlyCodec(mime) + " 的解码器（"
                        + e.getClass().getSimpleName() + "）";
            }
            dec.configure(decFmt, null, null, 0);
            dec.start();

            int sr = srcSr;
            int ch = srcCh;
            boolean pcmFloat = false;

            bos = new BufferedOutputStream(new FileOutputStream(outputFile), 256 * 1024);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            short[] outBuf = new short[4096 * 2];

            while (!outputDone) {
                if (cancel != null && cancel.get()) {
                    return "已取消";
                }
                if (!inputDone) {
                    int idx = dec.dequeueInputBuffer(10000);
                    if (idx >= 0) {
                        ByteBuffer in = dec.getInputBuffer(idx);
                        int n = in == null ? -1 : ex.readSampleData(in, 0);
                        if (n <= 0) {
                            dec.queueInputBuffer(idx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            dec.queueInputBuffer(idx, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }

                int oi = dec.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        try {
                            pcmFloat = of.getInteger(MediaFormat.KEY_PCM_ENCODING) == 4;
                        } catch (Exception ignored) {
                        }
                    }
                    continue;
                }
                if (oi < 0) continue;

                ByteBuffer ob = dec.getOutputBuffer(oi);
                if (ob != null) {
                    ob.position(info.offset);
                    ob.limit(info.offset + info.size);
                    ob.order(ByteOrder.nativeOrder());
                    int outCh = ch >= 2 ? 2 : 1;
                    int frames;
                    if (pcmFloat) {
                        java.nio.FloatBuffer fb = ob.asFloatBuffer();
                        int total = fb.remaining();
                        frames = total / Math.max(1, ch);
                        if (outBuf.length < frames * outCh) outBuf = new short[frames * outCh];
                        for (int i = 0; i < frames; i++) {
                            for (int c = 0; c < outCh; c++) {
                                float v = fb.get(i * ch + Math.min(c, ch - 1));
                                int s = (int) (v * 32767f);
                                outBuf[i * outCh + c] = (short) Math.max(-32768, Math.min(32767, s));
                            }
                        }
                    } else {
                        ShortBuffer sb = ob.asShortBuffer();
                        int total = sb.remaining();
                        frames = total / Math.max(1, ch);
                        if (outBuf.length < frames * outCh) outBuf = new short[frames * outCh];
                        for (int i = 0; i < frames; i++) {
                            for (int c = 0; c < outCh; c++) {
                                outBuf[i * outCh + c] = sb.get(i * ch + Math.min(c, ch - 1));
                            }
                        }
                    }
                    if (frames > 0) {
                        if (enc == null) {
                            long totalFrames = durUs > 0 ? durUs * sr / 1000000L : 0;
                            enc = new FlacEncoder(bos, sr, outCh, totalFrames);
                            Meta meta = meta(ctx, uri);
                            enc.setMeta(meta.comments, meta.cover);
                        }
                        enc.write(outBuf, frames);
                    }
                    if (durUs > 0 && p != null) {
                        int pct = (int) Math.min(99, info.presentationTimeUs * 100 / durUs);
                        p.onProgress(pct, "正在转换… " + pct + "%");
                    }
                }
                dec.releaseOutputBuffer(oi, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
            }

            if (enc == null) return "没解出音频数据";
            enc.finish();
            bos.flush();
            bos.close();
            bos = null;
            ok = true;
            if (p != null) p.onProgress(100, "完成");
            return null;
        } catch (Exception e) {
            try {
                Crash.save(ctx, e);
            } catch (Exception ignored) {
            }
            String msg = e.getMessage();
            return "转换失败：" + e.getClass().getSimpleName()
                    + (msg == null || msg.isEmpty() ? "" : "（" + msg + "）");
        } finally {
            if (dec != null) {
                try {
                    dec.stop();
                } catch (Exception ignored) {
                }
                try {
                    dec.release();
                } catch (Exception ignored) {
                }
            }
            try {
                ex.release();
            } catch (Exception ignored) {
            }
            if (bos != null) {
                try {
                    bos.close();
                } catch (Exception ignored) {
                }
            }
            if (!ok) {
                try {
                    outputFile.delete();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static class Meta {
        String[] comments;
        byte[] cover;
    }

    private static Meta meta(Context ctx, Uri uri) {
        Meta m = new Meta();
        try {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            mmr.setDataSource(ctx, uri);
            String title = safe(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE));
            String artist = safe(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
            String album = safe(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM));
            String year = safe(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR));
            m.cover = mmr.getEmbeddedPicture();
            mmr.release();
            java.util.ArrayList<String> list = new java.util.ArrayList<String>();
            if (!title.isEmpty()) list.add("TITLE=" + title);
            if (!artist.isEmpty()) list.add("ARTIST=" + artist);
            if (!album.isEmpty()) list.add("ALBUM=" + album);
            if (!year.isEmpty()) list.add("DATE=" + year);
            m.comments = list.toArray(new String[0]);
        } catch (Exception ignored) {
        }
        return m;
    }

    /** 把封面写进 FLAC 的话要用到，单独取一次。 */
    public static byte[] cover(Context ctx, Uri uri) {
        try {
            MediaMetadataRetriever mmr = new MediaMetadataRetriever();
            mmr.setDataSource(ctx, uri);
            byte[] b = mmr.getEmbeddedPicture();
            mmr.release();
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private Mp4ToFlac() {
    }
}