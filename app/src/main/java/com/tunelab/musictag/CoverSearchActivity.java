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
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 搜封面（封面墙）：和老版本的浮动弹窗说再见，进来就是整页的大图列表。
 *
 * 歌源同样只走插件（能力带 searchCovers），插件关掉这里就搜不到；
 * 点一张就把图下下来塞回编辑器，编辑器负责写进标签等保存。
 */
public class CoverSearchActivity extends Activity {

    private EditText etQuery;
    private GridView grid;
    private TextView status;
    private TextView more;
    private LinearLayout chipRow;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);

    private final List<PluginManifest> sources = new ArrayList<PluginManifest>();
    private int sourceIndex = -1; // -1 = 全部
    private final List<TextView> chipViews = new ArrayList<TextView>();

    private final List<CoverItem> items = new ArrayList<CoverItem>();
    private final java.util.Set<String> seen = new java.util.HashSet<String>();
    private final java.util.Map<String, Bitmap> pics = new java.util.HashMap<String, Bitmap>();
    private final java.util.Map<String, Integer> loadingPic = new java.util.HashMap<String, Integer>();

    private int page = 1;
    private boolean busy = false;
    private boolean exhausted = false;
    private String artistHint = "";
    private String lastError = "";
    private CellAdapter adapter;
    private int session = 0;

    static class CoverItem {
        String url;
        String source;
        PluginManifest plugin;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Util.applyTheme(this);
        setContentView(R.layout.activity_cover_search);
        Util.systemBars(this);

        etQuery = (EditText) findViewById(R.id.et_cover_query);
        grid = (GridView) findViewById(R.id.cover_grid);
        status = (TextView) findViewById(R.id.cover_status);
        more = (TextView) findViewById(R.id.cover_more);
        chipRow = (LinearLayout) findViewById(R.id.cover_chips);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.btn_cover_search).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSearch(true);
            }
        });
        etQuery.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    startSearch(true);
                    return true;
                }
                return false;
            }
        });

        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (exhausted) return;
                page++;
                startSearch(false);
            }
        });

        adapter = new CellAdapter();
        grid.setAdapter(adapter);

        String q = getIntent().getStringExtra("query");
        String ar = getIntent().getStringExtra("artist");
        if (ar != null) artistHint = ar.trim();
        if (q != null && !q.trim().isEmpty()) {
            etQuery.setText(q);
            etQuery.setSelection(etQuery.getText().length());
        }

        reloadPlugins();
        if (sources.isEmpty()) {
            status.setText("还没有能搜封面的插件。到「设置 → 插件」里装好并把开关打开，这里就会多出对应歌源。");
            more.setVisibility(View.GONE);
        } else if (q != null && !q.trim().isEmpty()) {
            startSearch(true);
        } else {
            status.setText("输入歌名或歌手，然后搜索");
            more.setVisibility(View.GONE);
        }
    }

    /** 每次进页面重读插件，插件页里关掉的立刻不出现 */
    private void reloadPlugins() {
        sources.clear();
        try {
            List<PluginManifest> list = PluginStore.list(this);
            if (list != null) {
                for (PluginManifest m : list) {
                    if (m == null || !m.has("searchCovers")) continue;
                    if (!PluginStore.enabled(this, m.id)) continue;
                    sources.add(m);
                }
            }
        } catch (Throwable ignored) {
        }
        if (sourceIndex >= sources.size()) sourceIndex = -1;
        buildChips();
    }

    private void buildChips() {
        chipRow.removeAllViews();
        chipViews.clear();
        addChip("全部", -1);
        for (int i = 0; i < sources.size(); i++) {
            addChip(sources.get(i).name, i);
        }
        paintChips();
    }

    private void addChip(String name, final int index) {
        TextView chip = new TextView(this);
        chip.setText(name);
        chip.setTextSize(12f);
        chip.setGravity(android.view.Gravity.CENTER);
        chip.setBackgroundResource(R.drawable.bg_chip);
        chip.setClickable(true);
        chip.setFocusable(true);
        int padL = (int) (14 * getResources().getDisplayMetrics().density);
        chip.setPadding(padL, 0, padL, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (32 * getResources().getDisplayMetrics().density));
        lp.rightMargin = (int) (8 * getResources().getDisplayMetrics().density);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sourceIndex == index) return;
                sourceIndex = index;
                paintChips();
                if (!etQuery.getText().toString().trim().isEmpty()) startSearch(true);
            }
        });
        chipViews.add(chip);
        chipRow.addView(chip);
    }

    private void paintChips() {
        for (int i = 0; i < chipViews.size(); i++) {
            boolean on = (i - 1) == sourceIndex;
            TextView chip = chipViews.get(i);
            chip.setTextColor(getResources().getColor(on ? R.color.primary : R.color.text_secondary));
            chip.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    private List<PluginManifest> targets() {
        List<PluginManifest> out = new ArrayList<PluginManifest>();
        if (sourceIndex == -1) out.addAll(sources);
        else if (sourceIndex < sources.size()) out.add(sources.get(sourceIndex));
        return out;
    }

    private JSONObject baseRequest(PluginManifest m, int pageNo) {
        JSONObject o = new JSONObject();
        try {
            String kw = etQuery.getText().toString().trim();
            o.put("keyword", kw);
            o.put("title", kw);
            o.put("artist", artistHint);
            o.put("album", "");
            o.put("page", pageNo);
            o.put("pageSize", 20);
            o.put("separator", "/");
            o.put("config", new JSONObject(PluginStore.config(this, m.id)));
        } catch (Exception ignored) {
        }
        return o;
    }

    private void startSearch(boolean reset) {
        final String kw = etQuery.getText().toString().trim();
        if (kw.isEmpty()) {
            Toast.makeText(this, "先输入歌名或歌手", Toast.LENGTH_SHORT).show();
            return;
        }
        if (busy) return;
        final List<PluginManifest> list = targets();
        if (list.isEmpty()) {
            status.setText("还没有能搜封面的插件");
            return;
        }
        if (reset) {
            page = 1;
            exhausted = false;
            items.clear();
            seen.clear();
            lastError = "";
            adapter.notifyDataSetChanged();
        }
        final int pageNo = page;
        busy = true;
        final int my = ++session;
        status.setText(reset ? "正在搜索…" : "正在加载第 " + pageNo + " 页…");
        pool.execute(new Runnable() {
            @Override
            public void run() {
                final List<CoverItem> fresh = new ArrayList<CoverItem>();
                String err = "";
                for (PluginManifest m : list) {
                    try {
                        String raw = PluginRunner.call(CoverSearchActivity.this, m, "searchCovers", baseRequest(m, pageNo));
                        List<String> urls = PluginRunner.parseCovers(raw);
                        if (urls == null) continue;
                        for (String u : urls) {
                            if (u == null || u.isEmpty()) continue;
                            if (seen.contains(u)) continue;
                            seen.add(u);
                            CoverItem it = new CoverItem();
                            it.url = u;
                            it.source = m.name;
                            it.plugin = m;
                            fresh.add(it);
                        }
                    } catch (Throwable t) {
                        String msg = errText(t);
                        if (!msg.isEmpty()) err = msg;
                    }
                }
                final String finalErr = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (my != session) return;
                        busy = false;
                        items.addAll(fresh);
                        adapter.notifyDataSetChanged();
                        if (finalErr.length() > 0) lastError = finalErr;
                        if (fresh.isEmpty()) {
                            exhausted = true;
                            if (items.isEmpty()) {
                                status.setText(lastError.isEmpty() ? "没有找到封面，换个写法试试" : "没搜到：" + lastError);
                            } else {
                                status.setText("没有更多了");
                            }
                            more.setVisibility(View.GONE);
                        } else {
                            status.setText("共 " + items.size() + " 张，点一张替换封面");
                            more.setVisibility(View.VISIBLE);
                            more.setText("＋ 加载更多");
                        }
                    }
                });
            }
        });
    }

    private String errText(Throwable t) {
        String raw = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        raw = raw.replace("java.lang.RuntimeException: ", "").replace("java.lang.Exception: ", "");
        java.util.regex.Matcher mt = java.util.regex.Pattern.compile("HTTP (\\d{3})").matcher(raw);
        if (mt.find()) {
            String code = mt.group(1);
            if (code.startsWith("5")) return "对方平台服务器出错（HTTP " + code + "）";
            if ("429".equals(code)) return "请求太频繁被限流了（HTTP 429）";
            if ("403".equals(code) || "412".equals(code)) return "对方平台拒绝访问（HTTP " + code + "）";
            if ("404".equals(code)) return "对方平台没有这个接口了（HTTP 404）";
            return "请求失败（HTTP " + code + "）";
        }
        if (raw.toLowerCase().contains("timeout") || raw.toLowerCase().contains("timed out")) return "请求超时了";
        return raw;
    }

    private void loadThumb(final CoverItem it) {
        if (it.url.isEmpty() || pics.containsKey(it.url) || loadingPic.containsKey(it.url)) return;
        loadingPic.put(it.url, 1);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] raw = PluginRunner.download(CoverSearchActivity.this, it.url, it.plugin.id);
                    final Bitmap b = decode(raw, 320);
                    if (b != null) pics.put(it.url, b);
                } catch (Throwable ignored) {
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        loadingPic.remove(it.url);
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        });
    }

    private void pick(final CoverItem it) {
        status.setText("正在下载这张封面…");
        pool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] raw = PluginRunner.download(CoverSearchActivity.this, it.url, it.plugin.id);
                    final byte[] out = compressCover(raw);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (out == null || out.length == 0) {
                                status.setText("这张图下载失败，换一张试试");
                                return;
                            }
                            Intent data = new Intent();
                            data.putExtra("cover", out);
                            setResult(RESULT_OK, data);
                            finish();
                        }
                    });
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("下载失败：" + errText(t));
                        }
                    });
                }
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
        if (raw == null || raw.length == 0) return null;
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

    private class CellAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View cell = convertView;
            if (cell == null) {
                cell = LayoutInflater.from(CoverSearchActivity.this).inflate(R.layout.item_cover_cell, parent, false);
            }
            final CoverItem it = items.get(position);
            ImageView img = (ImageView) cell.findViewById(R.id.cell_img);
            TextView tag = (TextView) cell.findViewById(R.id.cell_source);
            TextView title = (TextView) cell.findViewById(R.id.cell_title);
            TextView meta = (TextView) cell.findViewById(R.id.cell_meta);

            Bitmap b = pics.get(it.url);
            if (b != null) {
                img.setImageBitmap(b);
            } else {
                img.setImageDrawable(null);
                loadThumb(it);
            }
            tag.setText(it.source);
            title.setText(etQuery.getText().toString().trim());
            String m = artistHint.isEmpty() ? "点一下替换封面" : artistHint;
            meta.setText(m);

            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick(it);
                }
            });
            return cell;
        }
    }

    @Override
    public void onBackPressed() {
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }
}
