package com.tunelab.musictag;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tunelab.musictag.plugin.PluginManifest;
import com.tunelab.musictag.plugin.PluginRunner;
import com.tunelab.musictag.plugin.PluginStore;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 在线匹配：**只走插件**。
 *
 * 歌源 = 已安装且启用的插件（能力带 searchSongs）。没装插件这里就是空的，
 * 不再用本体去连任何平台接口——插件关掉就该搜不到。
 */
public class OnlineActivity extends Activity {

    private EditText etQuery;
    private LinearLayout box;
    private TextView status;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Map<String, Bitmap> thumbs = new HashMap<String, Bitmap>();
    private int session = 0;
    private String artistHint = "";
    private String field = "";
    private boolean applying = false;

    /** 当前选中的歌源插件，没插件时为 null */
    private PluginManifest current = null;
    /** 四个 chip 视图，按顺序摆插件（插件多了只显示前四个） */
    private final TextView[] chipViews = new TextView[4];
    /** 每个 chip 对应的插件 */
    private final PluginManifest[] chipPlugins = new PluginManifest[4];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Util.applyTheme(this);
        setContentView(R.layout.activity_online);
        Util.systemBars(this);

        etQuery = findViewById(R.id.et_query);
        box = findViewById(R.id.result_box);
        status = findViewById(R.id.status);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.btn_search).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSearch();
            }
        });
        etQuery.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    doSearch();
                    return true;
                }
                return false;
            }
        });

        chipViews[0] = (TextView) findViewById(R.id.src_wy);
        chipViews[1] = (TextView) findViewById(R.id.src_qq);
        chipViews[2] = (TextView) findViewById(R.id.src_kg);
        chipViews[3] = (TextView) findViewById(R.id.src_kw);

        for (int i = 0; i < chipViews.length; i++) {
            final int index = i;
            if (chipViews[i] == null) continue;
            chipViews[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    PluginManifest m = chipPlugins[index];
                    if (m == null || m == current) return;
                    current = m;
                    paintSources();
                    if (!etQuery.getText().toString().trim().isEmpty()) doSearch();
                }
            });
        }

        String q = getIntent().getStringExtra("query");
        String ar = getIntent().getStringExtra("artist");
        if (ar != null) artistHint = ar.trim();
        String f = getIntent().getStringExtra("field");
        if (f != null) field = f.trim();

        reloadPlugins();
        if (current == null) {
            status.setText("还没有能用的歌源。插件就是歌源：到「设置 → 插件」里在线订阅或导入 ZIP，装好并把开关打开，这里就会多出对应歌源。");
            View btn = findViewById(R.id.btn_search);
            if (btn != null) btn.setEnabled(false);
        }

        if (q != null && !q.trim().isEmpty()) {
            etQuery.setText(q);
            etQuery.setSelection(etQuery.getText().length());
            if (current != null) doSearch();
        }
    }

    /** 每次进页面重读插件：插件页里装/关了，这里立刻跟着变 */
    private void reloadPlugins() {
        List<PluginManifest> all = new ArrayList<PluginManifest>();
        try {
            List<PluginManifest> list = PluginStore.list(this);
            if (list != null) {
                for (PluginManifest m : list) {
                    if (m == null) continue;
                    if (!m.has("searchSongs")) continue;
                    if (!PluginStore.enabled(this, m.id)) continue;
                    all.add(m);
                }
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(all, new Comparator<PluginManifest>() {
            @Override
            public int compare(PluginManifest a, PluginManifest b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });

        current = all.isEmpty() ? null : all.get(0);
        for (int i = 0; i < chipViews.length; i++) {
            TextView chip = chipViews[i];
            PluginManifest m = i < all.size() ? all.get(i) : null;
            chipPlugins[i] = m;
            if (chip == null) continue;
            if (m == null) {
                chip.setVisibility(View.GONE);
            } else {
                chip.setVisibility(View.VISIBLE);
                chip.setText(m.name);
            }
        }
        paintSources();
    }

    private void paintSources() {
        for (int i = 0; i < chipViews.length; i++) {
            TextView chip = chipViews[i];
            if (chip == null) continue;
            boolean on = chipPlugins[i] != null && chipPlugins[i] == current;
            chip.setTextColor(getResources().getColor(on ? R.color.primary : R.color.text_secondary));
            chip.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        TextView label = (TextView) findViewById(R.id.source_label);
        if (label != null) label.setText(current == null ? "插件" : current.name);
    }

    private JSONObject baseRequest(PluginManifest m) {
        JSONObject o = new JSONObject();
        try {
            String kw = etQuery.getText().toString().trim();
            o.put("keyword", kw);
            o.put("title", kw);
            o.put("artist", artistHint);
            o.put("album", "");
            o.put("page", 1);
            o.put("pageSize", 20);
            o.put("separator", "/");
            o.put("config", new JSONObject(PluginStore.config(this, m.id)));
        } catch (Exception ignored) {
        }
        return o;
    }

    private void doSearch() {
        final String kw = etQuery.getText().toString().trim();
        if (kw.isEmpty()) {
            Toast.makeText(this, "先输入歌名或歌手", Toast.LENGTH_SHORT).show();
            return;
        }
        final PluginManifest m = current;
        if (m == null) {
            Toast.makeText(this, "还没有可用的歌源插件", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!PluginStore.enabled(this, m.id)) {
            reloadPlugins();
            status.setText("「" + m.name + "」已经在插件页关掉了");
            return;
        }
        box.removeAllViews();
        status.setText("正在通过 " + m.name + " 搜索…");
        final int my = ++session;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<PluginRunner.Song> list =
                            PluginRunner.parseSongs(PluginRunner.call(OnlineActivity.this, m, "searchSongs", baseRequest(m)));
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (my != session) return;
                            render(list);
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (my != session) return;
                            String msg = e.getMessage();
                            status.setText("没搜到" + (msg == null ? "" : "：" + msg));
                        }
                    });
                }
            }
        });
    }

    private void render(List<PluginRunner.Song> list) {
        box.removeAllViews();
        if (list == null || list.isEmpty()) {
            status.setText("没有找到，换个写法试试，比如「歌名 歌手」");
            return;
        }
        if (!artistHint.isEmpty()) {
            final String hint = artistHint.toLowerCase();
            Collections.sort(list, new Comparator<PluginRunner.Song>() {
                @Override
                public int compare(PluginRunner.Song a, PluginRunner.Song b) {
                    boolean ma = a.artist != null && a.artist.toLowerCase().contains(hint);
                    boolean mb = b.artist != null && b.artist.toLowerCase().contains(hint);
                    if (ma == mb) return 0;
                    return ma ? -1 : 1;
                }
            });
        }
        status.setText("共 " + list.size() + " 条结果，点一条应用");
        LayoutInflater inf = LayoutInflater.from(this);
        for (final PluginRunner.Song s : list) {
            View row = inf.inflate(R.layout.item_song, box, false);
            TextView title = row.findViewById(R.id.song_title);
            TextView meta = row.findViewById(R.id.song_meta);
            TextView time = row.findViewById(R.id.song_time);
            ImageView cover = row.findViewById(R.id.song_cover);
            TextView badge = row.findViewById(R.id.song_badge);
            if (badge != null) badge.setVisibility(View.GONE);

            title.setText(s.title);
            String md = s.artist == null ? "" : s.artist;
            if (s.album != null && !s.album.isEmpty()) md = md + " · " + s.album;
            if (s.year != null && !s.year.isEmpty()) md = md + " · " + s.year;
            meta.setText(md);
            time.setText(fmtDuration(s.durationMs));

            if (s.coverUrl == null || s.coverUrl.isEmpty()) {
                cover.setVisibility(View.GONE);
            } else {
                loadThumb(s.coverUrl, cover);
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    apply(s);
                }
            });
            box.addView(row);
        }
    }

    private String fmtDuration(long ms) {
        if (ms <= 0) return "";
        long sec = ms / 1000;
        return String.format("%d:%02d", sec / 60, sec % 60);
    }

    private void loadThumb(final String url, final ImageView view) {
        Bitmap b = thumbs.get(url);
        if (b != null) {
            view.setImageBitmap(b);
            return;
        }
        final PluginManifest m = current;
        if (m == null) return;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final Bitmap bmp = decode(PluginRunner.download(OnlineActivity.this, url, m.id), 200);
                    if (bmp != null) thumbs.put(url, bmp);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (bmp != null) view.setImageBitmap(bmp);
                        }
                    });
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void apply(final PluginRunner.Song s) {
        final PluginManifest m = current;
        if (m == null || applying) return;
        if (!PluginStore.enabled(this, m.id)) {
            reloadPlugins();
            status.setText("「" + m.name + "」已经在插件页关掉了");
            return;
        }
        applying = true;
        status.setText("正在获取歌词和封面…");
        pool.execute(new Runnable() {
            @Override
            public void run() {
                String lyric = "";
                try {
                    if (m.has("getLyrics")) {
                        JSONObject req = baseRequest(m);
                        req.put("id", s.id);
                        req.put("title", s.title);
                        req.put("artist", s.artist == null ? "" : s.artist);
                        req.put("album", s.album == null ? "" : s.album);
                        req.put("duration", s.durationMs);
                        lyric = PluginRunner.parseLyrics(PluginRunner.call(OnlineActivity.this, m, "getLyrics", req)).lrc;
                        if (lyric == null) lyric = "";
                    }
                } catch (Exception ignored) {
                }
                byte[] cover = null;
                String pic = s.coverUrl == null ? "" : s.coverUrl;
                try {
                    if (pic.isEmpty() && m.has("searchCovers")) {
                        JSONObject req = baseRequest(m);
                        req.put("id", s.id);
                        req.put("title", s.title);
                        req.put("artist", s.artist == null ? "" : s.artist);
                        List<String> pics = PluginRunner.parseCovers(PluginRunner.call(OnlineActivity.this, m, "searchCovers", req));
                        if (pics != null && !pics.isEmpty()) pic = pics.get(0);
                    }
                    if (!pic.isEmpty()) {
                        cover = compressCover(PluginRunner.download(OnlineActivity.this, pic, m.id));
                    }
                } catch (Exception ignored) {
                }
                final String lyr = lyric;
                final byte[] cov = cover;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        applying = false;
                        Intent data = new Intent();
                        data.putExtra("field", field);
                        data.putExtra("title", s.title);
                        data.putExtra("artist", s.artist == null ? "" : s.artist);
                        data.putExtra("album", s.album == null ? "" : s.album);
                        data.putExtra("year", s.year == null ? "" : s.year);
                        data.putExtra("track", s.track == null ? "" : s.track);
                        data.putExtra("lyric", lyr);
                        int wl = LrcUtil.countWordLines(lyr);
                        data.putExtra("scrolling", wl > 0);
                        data.putExtra("wordLines", wl);
                        data.putExtra("cover", cov);
                        setResult(RESULT_OK, data);
                        finish();
                    }
                });
            }
        });
    }

    private byte[] compressCover(byte[] raw) {
        Bitmap bmp = decode(raw, 800);
        if (bmp == null) return null;
        int quality = 88;
        byte[] out = null;
        for (int i = 0; i < 3; i++) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, bo);
            out = bo.toByteArray();
            if (out.length <= 250 * 1024) break;
            quality -= 15;
        }
        return out;
    }

    private Bitmap decode(byte[] raw, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
            int sample = 1;
            while (o.outWidth / sample > max * 2 || o.outHeight / sample > max * 2) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(raw, 0, raw.length, o2);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
        // 从插件页回来，歌源可能变了
        PluginManifest keep = current;
        reloadPlugins();
        if (keep != null && current != null && !keep.id.equals(current.id)) {
            for (int i = 0; i < chipPlugins.length; i++) {
                if (chipPlugins[i] != null && chipPlugins[i].id.equals(keep.id)) {
                    current = chipPlugins[i];
                    break;
                }
            }
        }
        paintSources();
    }
}
