package com.tunelab.musictag;

/** 把歌词写进音频文件标签：MP3 写 USLT，FLAC 写 LYRICS，M4A 写 iTunes ©lyr。 */
public final class TagWriter {

    /** 返回新文件字节；无法识别格式时返回 null。 */
    public static byte[] withLyrics(byte[] data, String lyrics) {
        if (data == null || data.length < 4) return null;
        String lyr = lyrics == null ? "" : lyrics;
        if (Mp4Tag.looksLikeMp4(data)) {
            return Mp4Tag.writeLyrics(data, lyr);
        }
        if (FlacTag.looksLikeFlac(data)) {
            FlacTag f = FlacTag.parse(data);
            if (f == null) return null;
            f.lyrics = lyr;
            return f.write(data);
        }
        if (Id3Tag.looksLikeMp3(data)) {
            Id3Tag t = Id3Tag.parse(data);
            t.lyrics = lyr;
            byte[] tagBytes;
            try {
                tagBytes = t.build();
            } catch (Exception e) {
                return null;
            }
            int off = Math.max(0, Math.min(t.audioOffset, data.length));
            byte[] out = new byte[tagBytes.length + data.length - off];
            System.arraycopy(tagBytes, 0, out, 0, tagBytes.length);
            System.arraycopy(data, off, out, tagBytes.length, data.length - off);
            return out;
        }
        return null;
    }

    private TagWriter() {
    }
}
