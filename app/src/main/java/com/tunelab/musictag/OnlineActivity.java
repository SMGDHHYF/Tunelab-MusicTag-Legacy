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

import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
    private String source = Sources.WY;
    private final Map<String, TextView> chips = new HashMap<String, TextView>();
    private final ExecutorService probe = Executors.newSingleThreadExecutor();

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

        chips.put(Sources.WY, (TextView) findViewById(R.id.src_wy));
        chips.put(Sources.QQ, (TextView) findViewById(R.id.src_qq));
        chips.put(Sources.KG, (TextView) findViewById(R.id.src_kg));
        chips.put(Sources.KW, (TextView) findViewById(R.id.src_kw));
        for (final String key : chips.keySet()) {
            TextView chip = chips.get(key);
            if (chip == null) continue;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (key.equals(source)) return;
                    source = key;
                    paintSources();
                    if (!etQuery.getText().toString().trim().isEmpty()) doSearch();
                }
            });
        }
        paintSources();

        String q = getIntent().getStringExtra("query");
        String ar = getIntent().getStringExtra("artist");
        if (ar != null) artistHint = ar.trim();
        String f = getIntent().getStringExtra("field");
        if (f != null) field = f.trim();
        if (q != null && !q.trim().isEmpty()) {
            etQuery.setText(q);
            etQuery.setSelection(etQuery.getText().length());
            doSearch();
        }
    }

    private void paintSources() {
        for (Map.Entry<String, TextView> e : chips.entrySet()) {
            TextView chip = e.getValue();
            if (chip == null) continue;
            boolean on = e.getKey().equals(source);
            chip.setTextColor(getResources().getColor(on ? R.color.primary : R.color.text_secondary));
            chip.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        TextView label = (TextView) findViewById(R.id.source_label);
        if (label != null) label.setText(Sources.label(source));
    }

    private void doSearch() {
        final String kw = etQuery.getText().toString().trim();
        if (kw.isEmpty()) {
            Toast.makeText(this, "先输入歌名或歌手", Toast.LENGTH_SHORT).show();
            return;
        }
        box.removeAllViews();
        status.setText("正在 " + Sources.label(source) + " 搜索…");
        final int my = ++session;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<NetMusic.Song> list = Sources.search(kw, source);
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
                            status.setText("没搜到（" + e.getClass().getSimpleName() + "），检查一下网络或换个关键词");
                        }
                    });
                }
            }
        });
    }

    private void render(List<NetMusic.Song> list) {
        box.removeAllViews();
        if (list.isEmpty()) {
            status.setText("没有找到，换个写法试试，比如「歌名 歌手」");
            return;
        }
        if (!artistHint.isEmpty()) {
            final String hint = artistHint.toLowerCase();
            Collections.sort(list, new Comparator<NetMusic.Song>() {
                @Override
                public int compare(NetMusic.Song a, NetMusic.Song b) {
                    boolean ma = a.artist.toLowerCase().contains(hint);
                    boolean mb = b.artist.toLowerCase().contains(hint);
                    if (ma == mb) return 0;
                    return ma ? -1 : 1;
                }
            });
        }
        status.setText("共 " + list.size() + " 条结果，点一条应用");
        LayoutInflater inf = LayoutInflater.from(this);
        final List<TextView> badges = new java.util.ArrayList<TextView>();
        for (final NetMusic.Song s : list) {
            View row = inf.inflate(R.layout.item_song, box, false);
            TextView title = row.findViewById(R.id.song_title);
            TextView meta = row.findViewById(R.id.song_meta);
            TextView time = row.findViewById(R.id.song_time);
            ImageView cover = row.findViewById(R.id.song_cover);

            title.setText(s.name);
            String m = s.artist;
            if (!s.album.isEmpty()) m = m + " · " + s.album;
            if (!s.year.isEmpty()) m = m + " · " + s.year;
            meta.setText(m);
            String dur = NetMusic.fmtDuration(s.durationMs);
            time.setText(s.no > 0 ? ("#" + s.no + "  " + dur) : dur);

            TextView badge = row.findViewById(R.id.song_badge);
            badges.add(badge);

            if (s.picUrl.isEmpty()) {
                cover.setVisibility(View.GONE);
            } else {
                loadThumb(s.picUrl, cover);
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    apply(s);
                }
            });
            box.addView(row);
        }
        probeWord(list, badges);
    }

    /** 逐条探测有没有逐字歌词，有就在行尾挂个「逐字」。只探前 8 条，串行免得被风控。 */
    private void probeWord(final List<NetMusic.Song> list, final List<TextView> badges) {
        final int n = Math.min(8, list.size());
        final int my = session;
        for (int i = 0; i < n; i++) {
            final int index = i;
            probe.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        NetMusic.Lyric l = Sources.lyric(list.get(index));
                        if (!l.hasWord()) return;
                        final TextView b = badges.get(index);
                        if (b == null) return;
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                if (my != session) return;
                                b.setVisibility(View.VISIBLE);
                            }
                        });
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }

    private void loadThumb(final String url, final ImageView view) {
        Bitmap b = thumbs.get(url);
        if (b != null) {
            view.setImageBitmap(b);
            return;
        }
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final byte[] raw = Sources.bytes(url);
                    final Bitmap bmp = decode(raw, 200);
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

    private void apply(final NetMusic.Song s) {
        if (applying) return;
        applying = true;
        status.setText("正在获取歌词和封面…");
        pool.execute(new Runnable() {
            @Override
            public void run() {
                String lyric = "";
                boolean scrolling = false;
                int wordLines = 0;
                try {
                    NetMusic.Lyric l = Sources.lyric(s);
                    if (l.hasWord()) {
                        lyric = l.wordA2;
                        scrolling = true;
                        wordLines = LrcUtil.countWordLines(l.wordA2);
                    }
                    if (lyric.trim().isEmpty()) lyric = l.lrc;
                } catch (Exception ignored) {
                }
                byte[] cover = null;
                String pic = Sources.coverFor(s);
                if (!pic.isEmpty()) {
                    try {
                        cover = compressCover(Sources.bytes(pic));
                    } catch (Exception ignored) {
                    }
                }
                final String lyr = lyric;
                final boolean scroll = scrolling;
                final int wl = wordLines;
                final byte[] cov = cover;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        applying = false;
                        Intent data = new Intent();
                        data.putExtra("field", field);
                        data.putExtra("title", s.name);
                        data.putExtra("artist", s.artist);
                        data.putExtra("album", s.album);
                        data.putExtra("year", s.year);
                        data.putExtra("track", s.no > 0 ? String.valueOf(s.no) : "");
                        data.putExtra("lyric", lyr);
                        data.putExtra("scrolling", scroll);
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
        probe.shutdownNow();
        pool.shutdownNow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
    }

}