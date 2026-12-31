package com.tunelab.musictag;

import android.app.Activity;
import android.content.ContentUris;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 首页的文件浏览器：从存储根目录开始，一层层点进去。
 *
 * 有「所有文件访问」权限时直接读真实文件系统，根目录就是内部存储，
 * 文件夹、音频、.lrc 全都能看到；没这个权限时退一步用系统媒体库，
 * 把整台设备上的音频按所在文件夹摞成一棵树。
 */
public class StorageBrowser {

    public interface Listener {
        void onOpenAudio(String uri, String name);

        void onOpenLyric(String uri, String name);

        /** 面包屑，如「存储 › Music › 车机」；atRoot 为真时隐藏「上一级」。 */
        void onPath(String path, boolean atRoot);

        /** 空态 / 提示，show=false 时隐藏。 */
        void onHint(String text, boolean show);
    }

    private static class Row {
        boolean dir;
        boolean lyric;
        String id = "";       // 目录的绝对路径，或媒体树里的相对路径
        String name = "";
        String uri = "";
        String artist = "";
        String album = "";
        android.graphics.Bitmap thumb;
        long size = -1;
        int dirCount = -1;
        int fileCount = -1;
    }

    private static class MNode {
        final String name;
        final String path;
        final List<MNode> dirs = new ArrayList<MNode>();
        final List<Row> songs = new ArrayList<Row>();

        MNode(String name, String path) {
            this.name = name;
            this.path = path;
        }
    }

    private final Activity act;
    private final LinearLayout list;
    private final Listener l;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final List<File> fileStack = new ArrayList<File>();
    private MNode mediaRoot;
    private String mediaPath = "";
    private int token = 0;
    private String lastKey = "";

    public StorageBrowser(Activity a, LinearLayout list, Listener l) {
        this.act = a;
        this.list = list;
        this.l = l;
    }

    /* ------------------------------------------------------------ 权限 / 状态 */

    /** 能不能直接翻真实文件系统。 */
    public boolean canAllFiles() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                return Environment.isExternalStorageManager();
            } catch (Exception e) {
                return false;
            }
        }
        return true;
    }

    public boolean atRoot() {
        if (canAllFiles()) return fileStack.size() <= 1;
        return mediaPath.isEmpty();
    }

    public void resetKey() {
        lastKey = "";
    }

    public void invalidate() {
        mediaRoot = null;
        fileStack.clear();
        lastKey = "";
    }

    public void refresh() {
        lastKey = "";
        open(true);
    }

    /* ------------------------------------------------------------ 导航 */

    public void up() {
        if (canAllFiles()) {
            if (fileStack.size() > 1) {
                fileStack.remove(fileStack.size() - 1);
                open(true);
            }
        } else {
            int cut = mediaPath.lastIndexOf('/');
            mediaPath = cut > 0 ? mediaPath.substring(0, cut) : "";
            open(true);
        }
    }

    /* ------------------------------------------------------------ 渲染 */

    public void open() {
        open(false);
    }

    public void open(boolean force) {
        if (canAllFiles()) openFiles(force);
        else openMedia(force);
    }

    private String crumb(List<String> names) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) sb.append("  ›  ");
            sb.append(names.get(i));
        }
        return sb.toString();
    }

    /* ---------------- 真实文件系统 ---------------- */

    private void openFiles(boolean force) {
        if (fileStack.isEmpty()) {
            File root = null;
            try {
                root = Environment.getExternalStorageDirectory();
            } catch (Exception ignored) {
            }
            if (root == null) root = new File("/storage/emulated/0");
            fileStack.add(root);
            restoreSavedDir(root);
        }
        final File dir = fileStack.get(fileStack.size() - 1);
        Util.prefs(act).edit().putString("last_file_dir", dir.getAbsolutePath()).apply();
        String key = "file:" + dir.getAbsolutePath();
        if (!force && key.equals(lastKey) && list.getChildCount() > 0) return;
        lastKey = key;

        List<String> names = new ArrayList<String>();
        names.add("存储");
        for (int i = 1; i < fileStack.size(); i++) names.add(fileStack.get(i).getName());
        l.onPath(crumb(names), fileStack.size() <= 1);

        final int tk = ++token;
        final boolean hadContent = list.getChildCount() > 0;
        if (!hadContent) {
            list.removeAllViews();
            l.onHint("正在读这个文件夹…", true);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Row> rows = new ArrayList<Row>();
                try {
                    readDir(dir, rows);
                } catch (Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (tk != token) return;
                            if (hadContent) return;
                            list.removeAllViews();
                            l.onHint("读不到这个文件夹，换个目录试试。", true);
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tk != token) return;
                        fill(rows, "这个文件夹是空的。");
                    }
                });
            }
        }).start();
    }

    /** 杀后台重进后，把文件浏览恢复到上次离开时所在的文件夹。 */
    private void restoreSavedDir(File root) {
        String saved = Util.prefs(act).getString("last_file_dir", "");
        if (saved.isEmpty()) return;
        File f = new File(saved);
        String rp = root.getAbsolutePath();
        String fp = f.getAbsolutePath();
        if (!fp.startsWith(rp) || !f.isDirectory()) return;
        File cur = root;
        String rel = fp.substring(rp.length());
        for (String seg : rel.split("/")) {
            if (seg.isEmpty()) continue;
            File next = new File(cur, seg);
            if (next.isDirectory()) {
                cur = next;
                fileStack.add(cur);
            } else {
                return;
            }
        }
    }

    private void readDir(File dir, List<Row> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            String name = f.getName();
            if (name.startsWith(".")) continue;
            Row r = new Row();
            r.name = name;
            if (f.isDirectory()) {
                r.dir = true;
                r.id = f.getAbsolutePath();
                File[] sub = f.listFiles();
                int dirs = 0, files = 0;
                if (sub != null) {
                    for (File s : sub) {
                        if (s.getName().startsWith(".")) continue;
                        if (s.isDirectory()) dirs++;
                        else files++;
                    }
                }
                r.dirCount = dirs;
                r.fileCount = files;
                out.add(r);
            } else {
                String lower = name.toLowerCase();
                r.lyric = lower.endsWith(".lrc") || lower.endsWith(".txt");
                if (!r.lyric && !MusicLibrary.isAudio(name)) continue;
                r.size = f.length();
                r.uri = Uri.fromFile(f).toString();
                if (!r.lyric) {
                    // 顺手读一下标签，把歌手、专辑显示出来
                    MusicLibrary.Entry e = MusicLibrary.readFile(f);
                    if (e != null) {
                        r.artist = e.artist == null ? "" : e.artist;
                        r.album = e.album == null ? "" : e.album;
                        r.thumb = e.thumb;
                    }
                }
                out.add(r);
            }
        }
        Collections.sort(out, new Comparator<Row>() {
            @Override
            public int compare(Row a, Row b) {
                if (a.dir != b.dir) return a.dir ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    /* ---------------- 媒体库：整机音频按文件夹摞成树 ---------------- */

    private void openMedia(boolean force) {
        if (mediaPath.isEmpty()) {
            mediaPath = Util.prefs(act).getString("last_media_path", "");
        }
        Util.prefs(act).edit().putString("last_media_path", mediaPath).apply();
        String key = "med:" + mediaPath;
        if (!force && key.equals(lastKey) && list.getChildCount() > 0) return;
        lastKey = key;

        List<String> names = new ArrayList<String>();
        names.add("存储");
        if (!mediaPath.isEmpty()) {
            for (String seg : mediaPath.split("/")) if (!seg.isEmpty()) names.add(seg);
        }
        l.onPath(crumb(names), mediaPath.isEmpty());

        final int tk = ++token;
        if (mediaRoot != null) {
            renderMedia(tk, true);
            return;
        }
        list.removeAllViews();
        l.onHint("正在读手机上的音乐文件…", true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final MNode root = new MNode("存储", "");
                final String[] err = new String[1];
                try {
                    buildMediaTree(root);
                } catch (SecurityException e) {
                    err[0] = "读不到媒体库，缺「音乐和音频」权限。";
                } catch (Exception e) {
                    err[0] = "读媒体库失败：" + e.getClass().getSimpleName();
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tk != token) return;
                        if (err[0] != null) {
                            list.removeAllViews();
                            l.onHint(err[0], true);
                            return;
                        }
                        mediaRoot = root;
                        renderMedia(tk, true);
                    }
                });
            }
        }).start();
    }

    private void renderMedia(int tk, boolean force) {
        if (tk != token && !force) return;
        MNode node = mediaRoot;
        if (node == null) return;
        if (!mediaPath.isEmpty()) {
            for (String seg : mediaPath.split("/")) {
                if (seg.isEmpty()) continue;
                MNode next = null;
                for (MNode d : node.dirs) if (d.name.equals(seg)) { next = d; break; }
                if (next == null) { mediaPath = ""; node = mediaRoot; break; }
                node = next;
            }
        }
        List<Row> rows = new ArrayList<Row>();
        for (MNode d : node.dirs) {
            Row r = new Row();
            r.dir = true;
            r.id = d.path;
            r.name = d.name;
            r.dirCount = d.dirs.size();
            r.fileCount = d.songs.size();
            rows.add(r);
        }
        rows.addAll(node.songs);
        fill(rows, "这个文件夹里没有音频文件。");
    }

    private void buildMediaTree(MNode root) {
        String[] proj;
        if (Build.VERSION.SDK_INT >= 29) {
            proj = new String[]{
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID,
                    MediaStore.Audio.Media.DATA,
                    MediaStore.Audio.Media.RELATIVE_PATH,
                    MediaStore.Audio.Media.SIZE};
        } else {
            proj = new String[]{
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID,
                    MediaStore.Audio.Media.DATA,
                    MediaStore.Audio.Media.SIZE};
        }
        Cursor c = null;
        try {
            c = act.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    proj, null, null, null);
            if (c == null) return;
            int idCol = c.getColumnIndex(MediaStore.Audio.Media._ID);
            int nameCol = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME);
            int arCol = c.getColumnIndex(MediaStore.Audio.Media.ARTIST);
            int alCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM);
            int albumIdCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID);
            int dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA);
            int relCol = Build.VERSION.SDK_INT >= 29
                    ? c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) : -1;
            int sizeCol = c.getColumnIndex(MediaStore.Audio.Media.SIZE);
            java.util.HashMap<String, android.graphics.Bitmap> thumbs =
                    new java.util.HashMap<String, android.graphics.Bitmap>();
            while (c.moveToNext()) {
                String name = nameCol >= 0 ? c.getString(nameCol) : null;
                if (name == null || name.startsWith(".")) continue;
                String dir = dirOf(dataCol >= 0 ? c.getString(dataCol) : null);
                if (dir.isEmpty() && relCol >= 0) {
                    String rel = c.getString(relCol);
                    if (rel != null) {
                        while (rel.startsWith("/")) rel = rel.substring(1);
                        while (rel.endsWith("/")) rel = rel.substring(0, rel.length() - 1);
                        dir = rel;
                    }
                }
                MNode node = root;
                if (!dir.isEmpty()) {
                    for (String seg : dir.split("/")) {
                        if (seg.isEmpty()) continue;
                        MNode next = null;
                        for (MNode d : node.dirs) if (d.name.equals(seg)) { next = d; break; }
                        if (next == null) {
                            next = new MNode(seg, node.path.isEmpty() ? seg : node.path + "/" + seg);
                            node.dirs.add(next);
                        }
                        node = next;
                    }
                }
                Row r = new Row();
                r.name = name;
                r.artist = safe(arCol >= 0 ? c.getString(arCol) : "");
                if ("<unknown>".equalsIgnoreCase(r.artist)) r.artist = "";
                r.album = safe(alCol >= 0 ? c.getString(alCol) : "");
                if (idCol >= 0) {
                    long id = c.getLong(idCol);
                    r.uri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString();
                }
                if (sizeCol >= 0 && !c.isNull(sizeCol)) r.size = c.getLong(sizeCol);
                long albumId = albumIdCol >= 0 ? c.getLong(albumIdCol) : -1;
                String tKey = String.valueOf(albumId);
                if (thumbs.containsKey(tKey)) {
                    r.thumb = thumbs.get(tKey);
                } else {
                    android.graphics.Bitmap bmp = albumThumb(r.uri, albumId);
                    thumbs.put(tKey, bmp);
                    r.thumb = bmp;
                }
                node.songs.add(r);
            }
        } finally {
            if (c != null) c.close();
        }
        sortTree(root);
    }

    /** 媒体库里的专辑图：新系统用 loadThumbnail，老系统走 albumart 表。 */
    private android.graphics.Bitmap albumThumb(String uri, long albumId) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return act.getContentResolver().loadThumbnail(Uri.parse(uri),
                        new android.util.Size(180, 180), null);
            } catch (Exception ignored) {
            }
        }
        try {
            Uri art = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"), albumId);
            java.io.InputStream in = act.getContentResolver().openInputStream(art);
            if (in == null) return null;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 2;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in, null, o);
            in.close();
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private void sortTree(MNode node) {
        Collections.sort(node.dirs, new Comparator<MNode>() {
            @Override
            public int compare(MNode a, MNode b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        Collections.sort(node.songs, new Comparator<Row>() {
            @Override
            public int compare(Row a, Row b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        for (MNode d : node.dirs) sortTree(d);
    }

    private static String dirOf(String data) {
        if (data == null) return "";
        String p = data;
        if (p.startsWith("/storage/emulated/0/")) p = p.substring(19);
        else if (p.startsWith("/sdcard/")) p = p.substring(8);
        else if (p.startsWith("/storage/")) {
            int i = p.indexOf('/', 9);
            if (i > 0) p = p.substring(i + 1);
        } else if (p.startsWith("/")) {
            p = p.substring(1);
        }
        int cut = p.lastIndexOf('/');
        return cut > 0 ? p.substring(0, cut) : "";
    }

    /* ---------------- 列表 ---------------- */

    private void fill(List<Row> rows, String emptyText) {
        list.removeAllViews();
        if (rows.isEmpty()) {
            l.onHint(emptyText, true);
            return;
        }
        l.onHint("", false);
        for (Row r : rows) {
            if (r.dir) list.addView(folderRow(r));
            else list.addView(fileRow(r));
        }
    }

    private View folderRow(final Row r) {
        View row = act.getLayoutInflater().inflate(R.layout.item_folder, list, false);
        ((TextView) row.findViewById(R.id.folder_name)).setText(r.name);
        TextView meta = (TextView) row.findViewById(R.id.folder_meta);
        if (r.dirCount >= 0) {
            meta.setText(r.dirCount + " 个文件夹 · " + r.fileCount + " 个文件");
        } else {
            meta.setText("");
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                enter(r);
            }
        });
        return row;
    }

    private void enter(Row r) {
        if (canAllFiles()) {
            fileStack.add(new File(r.id));
        } else {
            mediaPath = r.id;
        }
        lastKey = "";
        open(true);
    }

    private View fileRow(final Row r) {
        View row = act.getLayoutInflater().inflate(R.layout.item_song_row, list, false);
        ImageView cover = (ImageView) row.findViewById(R.id.row_cover);
        TextView coverEmpty = (TextView) row.findViewById(R.id.row_cover_empty);
        TextView title = (TextView) row.findViewById(R.id.row_title);
        TextView artist = (TextView) row.findViewById(R.id.row_artist);
        TextView album = (TextView) row.findViewById(R.id.row_album);

        title.setText(r.name);
        if (r.lyric) {
            String size = r.size > 0 ? Util.humanSize(r.size) : "";
            artist.setText(size.isEmpty() ? "歌词文件" : "歌词文件 · " + size);
            artist.setVisibility(View.VISIBLE);
            album.setVisibility(View.GONE);
        } else {
            if (r.artist.isEmpty()) {
                artist.setVisibility(View.GONE);
            } else {
                artist.setText(r.artist);
                artist.setVisibility(View.VISIBLE);
            }
            if (r.album.isEmpty()) {
                album.setVisibility(View.GONE);
            } else {
                album.setText(r.album);
                album.setVisibility(View.VISIBLE);
            }
        }
        if (r.thumb != null) {
            cover.setImageBitmap(r.thumb);
            cover.setVisibility(View.VISIBLE);
            coverEmpty.setVisibility(View.GONE);
        } else {
            cover.setVisibility(View.GONE);
            coverEmpty.setVisibility(View.VISIBLE);
            coverEmpty.setText(r.lyric ? "文" : "♪");
        }

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (r.lyric) l.onOpenLyric(r.uri, r.name);
                else l.onOpenAudio(r.uri, r.name);
            }
        });
        return row;
    }
}