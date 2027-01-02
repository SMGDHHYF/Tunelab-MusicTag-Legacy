package com.tunelab.musictag;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Size;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 全盘搜索：走系统媒体库，把整台机子里的音乐列出来（短于 60 秒的跳过）。 */
public class DeviceAudio {

    public static class Item {
        public String uri = "";
        public String name = "";
        public String title = "";
        public String artist = "";
        public String album = "";
        public long duration;
        public Bitmap thumb;
    }

    public interface Listener {
        void onItem(Item it);

        void onDone(int total);

        void onError(Exception e);
    }

    /** 太短的多半是铃声、提示音；默认跳过，可在设置里关掉这个过滤。 */
    public static final long MIN_DURATION = 60 * 1000L;

    /** 当前生效的最短时长：设置里关掉「不扫描 60 秒以下音频」时返回 0。 */
    public static long minDuration(android.content.Context ctx) {
        try {
            boolean skip = ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
                    .getBoolean("skip_short", true);
            return skip ? MIN_DURATION : 0L;
        } catch (Throwable t) {
            return MIN_DURATION;
        }
    }
    public static final int MAX_ITEMS = 3000;

    /**
     * 快照式缓存：扫描线程只在本地拼好新列表，最后整体换上去。
     * 以前是直接 clear()/add() 这个共享 ArrayList，UI 线程同时 get(index) 会读到 null，
     * 表现为从设置回主页时 NullPointerException。这里改成 volatile 引用 + 不可变快照。
     */
    private static volatile List<Item> cache = new ArrayList<Item>();
    private static int generation = 0;

    public static int generation() {
        return generation;
    }
    private static boolean loaded = false;
    private static int scannedCount = 0;

    public static boolean hasCache() {
        return loaded && !cache.isEmpty();
    }

    public static List<Item> cache() {
        return cache;
    }

    public static int scannedCount() {
        return scannedCount;
    }

    public static void invalidate() {
        loaded = false;
        cache = new ArrayList<Item>();
        generation++;
        scannedCount = 0;
    }

    public static void scan(final Context ctx, final Listener l) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Item> out = new ArrayList<Item>();
                Map<String, Bitmap> albumThumbs = new HashMap<String, Bitmap>();
                Cursor c = null;
                try {
                    String[] proj = {
                            MediaStore.Audio.Media._ID,
                            MediaStore.Audio.Media.TITLE,
                            MediaStore.Audio.Media.ARTIST,
                            MediaStore.Audio.Media.ALBUM,
                            MediaStore.Audio.Media.ALBUM_ID,
                            MediaStore.Audio.Media.DURATION,
                            MediaStore.Audio.Media.DISPLAY_NAME,
                            MediaStore.Audio.Media.SIZE
                    };
                    String where = "(" + MediaStore.Audio.Media.IS_MUSIC + " IS NULL OR "
                            + MediaStore.Audio.Media.IS_MUSIC + "!=0) AND "
                            + MediaStore.Audio.Media.DURATION + ">=" + minDuration(ctx);
                    c = ctx.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            proj, where, null, null);
                    if (c != null) {
                        int idCol = c.getColumnIndex(MediaStore.Audio.Media._ID);
                        int titleCol = c.getColumnIndex(MediaStore.Audio.Media.TITLE);
                        int arCol = c.getColumnIndex(MediaStore.Audio.Media.ARTIST);
                        int alCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM);
                        int alIdCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID);
                        int durCol = c.getColumnIndex(MediaStore.Audio.Media.DURATION);
                        int nameCol = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME);
                        while (c.moveToNext() && out.size() < MAX_ITEMS) {
                            Item it = new Item();
                            long id = c.getLong(idCol);
                            it.uri = ContentUris.withAppendedId(
                                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString();
                            it.title = safe(c.getString(titleCol));
                            it.artist = safe(c.getString(arCol));
                            it.album = safe(c.getString(alCol));
                            it.duration = c.getLong(durCol);
                            it.name = safe(c.getString(nameCol));
                            if (it.name.isEmpty()) it.name = it.title;
                            if ("<unknown>".equalsIgnoreCase(it.artist)) it.artist = "";
                            long albumId = c.getLong(alIdCol);
                            String key = String.valueOf(albumId);
                            if (albumThumbs.containsKey(key)) {
                                it.thumb = albumThumbs.get(key);
                            } else {
                                Bitmap b = loadThumb(ctx, it.uri);
                                albumThumbs.put(key, b);
                                it.thumb = b;
                            }
                            out.add(it);
                        }
                    }
                } catch (Exception e) {
                    l.onError(e);
                    return;
                } finally {
                    if (c != null) c.close();
                }

                final Collator collator = Collator.getInstance(Locale.CHINA);
                Collections.sort(out, new Comparator<Item>() {
                    @Override
                    public int compare(Item a, Item b) {
                        String x = a.title.isEmpty() ? a.name : a.title;
                        String y = b.title.isEmpty() ? b.name : b.title;
                        return collator.compare(x, y);
                    }
                });

                // 先整体发布快照，再逐条回调，UI 任何时刻读到的都是完整列表
                final List<Item> snapshot = Collections.unmodifiableList(new ArrayList<Item>(out));
                loaded = true;
                scannedCount = snapshot.size();
                generation++;
                cache = snapshot;
                for (Item it : snapshot) l.onItem(it);
                l.onDone(snapshot.size());
            }
        }).start();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static Bitmap loadThumb(Context ctx, String uri) {
        if (Build.VERSION.SDK_INT < 29) return null;
        try {
            return ctx.getContentResolver().loadThumbnail(Uri.parse(uri), new Size(128, 128), null);
        } catch (Exception e) {
            return null;
        }
    }
}