package com.tunelab.musictag;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 扫描用户选定的文件夹，读出声明的曲目信息（只读，用于「歌曲」页）。 */
public class MusicLibrary {

    public static class Entry {
        public String uri = "";
        public String name = "";
        public String title = "";
        public String artist = "";
        public String album = "";
        public Bitmap thumb;
    }

    public interface Listener {
        void onEntry(Entry e);

        void onDone(int total);

        void onError(Exception e);
    }

    private static final String[] EXT = {".mp3", ".flac", ".m4a", ".wav", ".ogg", ".opus", ".ape",
            ".wma", ".aac", ".dsf", ".dff", ".wv", ".mpc", ".tta", ".aif", ".aiff"};
    private static final int MAX_FILES = 800;
    private static final int HEAD_BYTES = 1200 * 1024;

    private static String cachedTree = null;
    private static int generation = 0;

    public static int generation() {
        return generation;
    }
    private static final List<Entry> cache = new ArrayList<Entry>();

    public static boolean hasCache(String tree) {
        return tree != null && tree.equals(cachedTree) && !cache.isEmpty();
    }

    public static List<Entry> cacheOf(String tree) {
        return cache;
    }

    public static void invalidate() {
        cachedTree = null;
        cache.clear();
        generation++;
    }

    public static void scan(final Context ctx, final Uri tree, final Listener l) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<String[]> files = new ArrayList<String[]>();
                try {
                    String rootId = DocumentsContract.getTreeDocumentId(tree);
                    walk(ctx, tree, rootId, files, 0);
                } catch (final Exception e) {
                    l.onError(e);
                    return;
                }
                Collections.sort(files, new Comparator<String[]>() {
                    @Override
                    public int compare(String[] a, String[] b) {
                        return a[1].compareToIgnoreCase(b[1]);
                    }
                });
                List<Entry> scanned = new ArrayList<Entry>();
                for (int i = 0; i < files.size(); i++) {
                    if (Thread.currentThread().isInterrupted()) return;
                    Entry e = build(ctx, tree, files.get(i)[0], files.get(i)[1]);
                    if (e != null) {
                        scanned.add(e);
                        l.onEntry(e);
                    }
                }
                cache.clear();
                cache.addAll(scanned);
                cachedTree = tree.toString();
                generation++;
                l.onDone(scanned.size());
            }
        }).start();
    }

    private static void walk(Context ctx, Uri tree, String parentId, List<String[]> out, int depth) {
        if (depth > 6 || out.size() >= MAX_FILES) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId);
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(children, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null);
            while (c != null && c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (id == null || name == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(ctx, tree, id, out, depth + 1);
                } else if (isAudio(name)) {
                    out.add(new String[]{id, name});
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    public static boolean isAudio(String name) {
        String n = name.toLowerCase();
        for (String e : EXT) if (n.endsWith(e)) return true;
        return false;
    }

    private static Entry build(Context ctx, Uri tree, String docId, String name) {
        try {
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, docId);
            Entry e = new Entry();
            e.uri = doc.toString();
            e.name = name;
            byte[] head = readHead(ctx, doc, HEAD_BYTES);
            if (head != null && Id3Tag.looksLikeMp3(head)) {
                Id3Tag t = Id3Tag.parse(head);
                e.title = t.title;
                e.artist = t.artist;
                e.album = t.album;
                if (t.cover != null && t.cover.length > 0) e.thumb = thumb(t.cover);
            } else if (FlacTag.looksLikeFlac(head)) {
                FlacTag t = FlacTag.parse(head);
                if (t != null) {
                    e.title = t.title;
                    e.artist = t.artist;
                    e.album = t.album;
                    if (t.cover != null && t.cover.length > 0) e.thumb = thumb(t.cover);
                }
            } else if (OggTag.looksLikeOgg(head)) {
                OggTag o = OggTag.parse(head);
                if (o != null) {
                    e.title = o.title;
                    e.artist = o.artist;
                    e.album = o.album;
                }
            }
            if (e.title == null || e.title.trim().isEmpty()) fillFromName(e);
            return e;
        } catch (Exception ex) {
            return null;
        }
    }

    /** 给文件浏览器用：直接从 File 读标签，只为了显示歌手、专辑。 */
    public static Entry readFile(java.io.File f) {
        try {
            Entry e = new Entry();
            e.name = f.getName();
            e.uri = android.net.Uri.fromFile(f).toString();
            byte[] head = readHeadFile(f, HEAD_BYTES);
            if (head != null) {
                if (Id3Tag.looksLikeMp3(head)) {
                    Id3Tag t = Id3Tag.parse(head);
                    e.title = t.title;
                    e.artist = t.artist;
                    e.album = t.album;
                    if (t.cover != null && t.cover.length > 0) e.thumb = thumb(t.cover);
                } else if (FlacTag.looksLikeFlac(head)) {
                    FlacTag t = FlacTag.parse(head);
                    if (t != null) {
                        e.title = t.title;
                        e.artist = t.artist;
                        e.album = t.album;
                        if (t.cover != null && t.cover.length > 0) e.thumb = thumb(t.cover);
                    }
                } else if (OggTag.looksLikeOgg(head)) {
                    OggTag o = OggTag.parse(head);
                    if (o != null) {
                        e.title = o.title;
                        e.artist = o.artist;
                        e.album = o.album;
                    }
                }
            }
            if (e.title == null || e.title.trim().isEmpty()) fillFromName(e);
            return e;
        } catch (Exception ex) {
            return null;
        }
    }

    private static byte[] readHeadFile(java.io.File f, int max) {
        java.io.InputStream in = null;
        try {
            in = new java.io.FileInputStream(f);
            byte[] buf = new byte[max];
            int total = 0;
            while (total < max) {
                int n = in.read(buf, total, max - total);
                if (n <= 0) break;
                total += n;
            }
            if (total <= 0) return null;
            byte[] out = new byte[total];
            System.arraycopy(buf, 0, out, 0, total);
            return out;
        } catch (Exception e) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void fillFromName(Entry e) {
        String base = e.name;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        int dash = base.lastIndexOf(" - ");
        if (dash > 0) {
            e.title = base.substring(0, dash).trim();
            if (e.artist == null || e.artist.isEmpty()) e.artist = base.substring(dash + 3).trim();
        } else {
            e.title = base.trim();
        }
    }

    private static byte[] readHead(Context ctx, Uri doc, int max) {
        InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(doc);
            if (in == null) return null;
            byte[] buf = new byte[max];
            int total = 0;
            while (total < max) {
                int n = in.read(buf, total, max - total);
                if (n <= 0) break;
                total += n;
            }
            if (total <= 0) return null;
            byte[] out = new byte[total];
            System.arraycopy(buf, 0, out, 0, total);
            return out;
        } catch (Exception e) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static Bitmap thumb(byte[] raw) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
            int sample = 1;
            while (o.outWidth / sample > 240 || o.outHeight / sample > 240) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(raw, 0, raw.length, o2);
        } catch (Exception e) {
            return null;
        }
    }
}