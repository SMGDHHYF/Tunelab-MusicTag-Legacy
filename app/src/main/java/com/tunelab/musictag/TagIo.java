package com.tunelab.musictag;

import android.content.Context;
import android.net.Uri;

import java.io.InputStream;
import java.io.OutputStream;

/** 文件级的歌词写入：读原文件 → 改标签 → 写回。 */
public final class TagIo {

    /** 返回 null 表示成功，否则是给用户看的错误描述。 */
    public static String embed(Context c, Uri uri, String lyrics) {
        try {
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) return "读不到这个文件";
            byte[] data = Util.readAll(in);
            in.close();
            byte[] out = TagWriter.withLyrics(data, lyrics);
            if (out == null) return "只认 MP3 / FLAC / M4A，这个文件不行";
            OutputStream os = null;
            try {
                os = c.getContentResolver().openOutputStream(uri, "rwt");
            } catch (Exception e) {
                os = null;
            }
            if (os == null) throw new java.io.IOException("没有写入权限");
            os.write(out);
            os.flush();
            os.close();
            return null;
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }

    private TagIo() {
    }
}
