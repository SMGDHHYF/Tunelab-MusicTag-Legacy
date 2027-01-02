package com.tunelab.musictag;

import android.app.Activity;
import android.content.Intent;
import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.animation.DecelerateInterpolator;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.text.Editable;
import android.text.TextWatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_AUDIO = 11;
    private static final int REQ_LRC = 12;
    private static final int REQ_TREE = 13;
    private static final String KEY_TREE = "music_tree";
    private static final int REQ_PERM_AUDIO = 31;

    private FrameLayout container;
    private View pageSongs, pageTags, pageLyrics, pageConvert;
    private View navSongs, navTags, navLyrics, navConvert;
    private ImageView iconSongs, iconTags, iconLyrics, iconConvert;
    private TextView labelSongs, labelTags, labelLyrics, labelConvert;
    private ConvertPanel convertPanel;

    private LinearLayout songList;
    private TextView songsEmpty, libraryTitle;
    private android.widget.EditText searchBox;
    private String searchKw = "";
    private LinearLayout recentAudioBox, recentLyricBox;
    private TextView recentAudioEmpty, recentLyricEmpty;

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int tab = 0;
    private int scanToken = 0;
    private String scanningTree = null;
    private boolean flat = false;      // true = 平铺的「全部歌曲」
    private StorageBrowser browser;
    private TextView btnUp;
    private TextView allFilesBtn;
    private boolean wasAllFiles;
    private int deviceToken = 0;
    private String renderedKey = "";
    private int rowSeq = 0;
    private int renderGen = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Util.applyTheme(this);
        setContentView(R.layout.activity_main);
        Util.systemBars(this);
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        // 默认进「音乐库」（按系统媒体库列歌），需要逐目录翻文件时再点「选择目录」
        flat = prefs.getBoolean("flat", true);

        container = (FrameLayout) findViewById(R.id.content_container);
        pageSongs = getLayoutInflater().inflate(R.layout.tab_songs, container, false);
        pageTags = getLayoutInflater().inflate(R.layout.tab_tags, container, false);
        pageLyrics = getLayoutInflater().inflate(R.layout.tab_lyrics, container, false);
        pageConvert = getLayoutInflater().inflate(R.layout.tab_convert, container, false);
        convertPanel = new ConvertPanel(this, pageConvert, new Runnable() {
            @Override
            public void run() {
                openConvertResult();
            }
        });

        navSongs = findViewById(R.id.nav_songs);
        navTags = findViewById(R.id.nav_tags);
        navLyrics = findViewById(R.id.nav_lyrics);
        navConvert = findViewById(R.id.nav_convert);
        iconSongs = (ImageView) findViewById(R.id.icon_songs);
        iconTags = (ImageView) findViewById(R.id.icon_tags);
        iconLyrics = (ImageView) findViewById(R.id.icon_lyrics);
        iconConvert = (ImageView) findViewById(R.id.icon_convert);
        labelSongs = (TextView) findViewById(R.id.label_songs);
        labelTags = (TextView) findViewById(R.id.label_tags);
        labelLyrics = (TextView) findViewById(R.id.label_lyrics);
        labelConvert = (TextView) findViewById(R.id.label_convert);
        tint(iconConvert, labelConvert, false);

        findViewById(R.id.btn_settings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });

        navSongs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(0);
            }
        });
        navTags.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(1);
            }
        });
        navLyrics.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(2);
            }
        });
        navConvert.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(3);
            }
        });

        bindSongsPage();
        bindTagsPage();
        bindLyricsPage();

        wasAllFiles = browser != null && browser.canAllFiles();
        selectTab(b != null ? b.getInt("tab", 0) : 0);
        handleIntent(getIntent());
        showBranchTip();
    }

    /** 1.1.x 长期维护分支提示：不再提醒会持久化，我知道了本次关闭。 */
    private void showBranchTip() {
        if (prefs.getBoolean("tip_115_dismissed", false)) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("温馨提示")
                .setMessage("您所安装的版本为 1.1.x 长期维护版本，如您为安卓 12 及以上设备，建议使用 1.2.x 分支版本以便拥有更好的体验，感谢支持")
                .setNegativeButton("不再提醒", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        prefs.edit().putBoolean("tip_115_dismissed", true).apply();
                    }
                })
                .setPositiveButton("我知道了", null)
                .setCancelable(false)
                .show();
    }

    /* ---------------- 页面绑定 ---------------- */

    private void bindSongsPage() {
        songList = (LinearLayout) pageSongs.findViewById(R.id.song_list);
        songsEmpty = (TextView) pageSongs.findViewById(R.id.songs_empty);
        libraryTitle = (TextView) pageSongs.findViewById(R.id.library_title);
        btnUp = (TextView) pageSongs.findViewById(R.id.btn_up);
        searchBox = (android.widget.EditText) pageSongs.findViewById(R.id.search_box);
        if (searchBox != null) {
            searchBox.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) {
                    searchKw = s == null ? "" : s.toString();
                    if (flat && DeviceAudio.hasCache()) renderDeviceSongs();
                }
            });
        }

        browser = new StorageBrowser(this, songList, new StorageBrowser.Listener() {
            @Override
            public void onOpenAudio(final String uri, final String name) {
                if (Mp4ToFlac.looksConvertible(name)) {
                    probeThenOpen(uri, name);
                } else {
                    openEditor(uri, name);
                }
            }

            @Override
            public void onOpenLyric(String uri, String name) {
                openLyric(uri, name);
            }

            @Override
            public void onPath(String path, boolean atRoot) {
                libraryTitle.setText(path);
                if (btnUp != null) btnUp.setVisibility(atRoot ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onHint(String text, boolean show) {
                if (songsEmpty == null) return;
                if (show) {
                    songsEmpty.setText(text);
                    songsEmpty.setVisibility(View.VISIBLE);
                } else {
                    songsEmpty.setVisibility(View.GONE);
                }
            }
        });

        btnUp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (flat) {
                    setFlat(false);
                    renderedKey = "";
                    if (browser != null) browser.resetKey();
                    renderSongs();
                } else {
                    browser.up();
                }
            }
        });
        allFilesBtn = (TextView) pageSongs.findViewById(R.id.btn_pick_folder);
        allFilesBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (browser.canAllFiles()) {
                    renderedKey = "";
                    browser.refresh();
                } else {
                    openAllFilesSettings();
                }
            }
        });
        pageSongs.findViewById(R.id.btn_scan_all).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setFlat(true);
                renderedKey = "";
                if (browser != null) browser.resetKey();
                renderSongs();
            }
        });
    }

    private void bindTagsPage() {
        recentAudioBox = (LinearLayout) pageTags.findViewById(R.id.recent_audio_box);
        recentAudioEmpty = (TextView) pageTags.findViewById(R.id.recent_audio_empty);
        pageTags.findViewById(R.id.btn_pick_audio).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(Intent.createChooser(i, "选择音频文件"), REQ_AUDIO);
            }
        });
        pageTags.findViewById(R.id.btn_history).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, HistoryActivity.class));
            }
        });
    }

    private void bindLyricsPage() {
        recentLyricBox = (LinearLayout) pageLyrics.findViewById(R.id.recent_lyric_box);
        recentLyricEmpty = (TextView) pageLyrics.findViewById(R.id.recent_lyric_empty);
        pageLyrics.findViewById(R.id.btn_new_lrc).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, LyricActivity.class));
            }
        });
        pageLyrics.findViewById(R.id.btn_pick_lrc).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(Intent.createChooser(i, "选择歌词文件"), REQ_LRC);
            }
        });
        pageLyrics.findViewById(R.id.btn_history).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, HistoryActivity.class));
            }
        });
    }

    /* ---------------- 页签 ---------------- */

    private void selectTab(int index) {
        tab = index;
        if (prefs != null) prefs.edit().putInt("tab", index).apply();
        settleRows();
        container.removeAllViews();
        View page = index == 0 ? pageSongs : index == 1 ? pageTags : index == 2 ? pageLyrics : pageConvert;
        container.addView(page);
        Util.enterAnim(page);
        tint(iconSongs, labelSongs, index == 0);
        tint(iconTags, labelTags, index == 1);
        tint(iconLyrics, labelLyrics, index == 2);
        tint(iconConvert, labelConvert, index == 3);
        if (index == 0) renderSongs();
        else if (index == 1) renderRecents(0);
        else if (index == 2) renderRecents(1);
    }

    private void tint(ImageView icon, TextView label, boolean active) {
        int c = getResources().getColor(active ? R.color.primary : R.color.text_hint);
        if (icon != null) icon.setColorFilter(c);
        if (label != null) label.setTextColor(c);
    }

    /* ---------------- 歌曲页 ---------------- */

    private String treeUri() {
        return prefs.getString(KEY_TREE, "");
    }

    private String audioPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? "android.permission.READ_MEDIA_AUDIO"
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean hasAudioPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    private void requestAudioPermission() {
        if (Build.VERSION.SDK_INT >= 23 && !hasAudioPermission()) {
            requestPermissions(new String[]{audioPermission()}, REQ_PERM_AUDIO);
        }
    }

    private void startDeviceScan() {
        setFlat(true);
        if (!hasAudioPermission()) {
            songsEmpty.setText("要列出手机里的歌，需要一次「音乐和音频」权限（只读文件名，不动文件内容）。");
            songsEmpty.setVisibility(View.VISIBLE);
            requestAudioPermission();
            return;
        }
        renderDeviceSongs();
    }

    private void renderDeviceSongs() {
        if (songList == null) return;
        renderGen++;
        libraryTitle.setText("全部歌曲");
        if (btnUp != null) btnUp.setVisibility(View.VISIBLE);
        if (DeviceAudio.hasCache()) {
            // 走缓存渲染时先把上一轮扫描的逐条回调作废，避免行重复
            deviceToken++;
            String key = "dev:" + DeviceAudio.generation() + ":" + searchKw;
            if (key.equals(renderedKey) && songList.getChildCount() > 0) return;
            songList.removeAllViews();
            renderedKey = key;
            songsEmpty.setVisibility(View.GONE);
            final List<DeviceAudio.Item> list = filteredDevice(searchKw);
            rowSeq = 0;
            insertChunked(list.size(), new RowFeeder() {
                @Override
                public void row(int index) {
                    if (index < 0 || index >= list.size()) return;
                    DeviceAudio.Item it = list.get(index);
                    if (it == null) return;
                    addSongRow(it.title, it.artist, it.album, it.thumb, it.uri, it.name);
                }
            });
            if (list.isEmpty()) {
                songsEmpty.setText(searchKw.trim().isEmpty()
                        ? "音乐库里没有找到歌曲。可以在设置里关掉「不扫描 60 秒以下音频」，或点「选择目录」指定文件夹。"
                        : "未找到与此名称相关的文件");
                songsEmpty.setVisibility(View.VISIBLE);
            }
            return;
        }
        songList.removeAllViews();
        renderedKey = "";
        rowSeq = 0;
        songsEmpty.setText("正在扫全盘的歌曲…");
        songsEmpty.setVisibility(View.VISIBLE);
        final int token = ++deviceToken;
        DeviceAudio.scan(this, new DeviceAudio.Listener() {
            @Override
            public void onItem(final DeviceAudio.Item it) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != deviceToken) return;
                        if (it == null) return;
                        songsEmpty.setVisibility(View.GONE);
                        addSongRow(it.title, it.artist, it.album, it.thumb, it.uri, it.name);
                    }
                });
            }

            @Override
            public void onDone(final int total) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != deviceToken) return;
                        libraryTitle.setText("全部歌曲 · " + total + " 首");
                        if (total == 0) {
                            songsEmpty.setText("音乐库里没有找到歌曲。可以在设置里关掉「不扫描 60 秒以下音频」，或点「选择目录」指定文件夹。");
                            songsEmpty.setVisibility(View.VISIBLE);
                        }
                        if (!searchKw.trim().isEmpty()) renderDeviceSongs();
                    }
                });
            }

            @Override
            public void onError(final Exception e) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != deviceToken) return;
                        songsEmpty.setText("读取媒体库失败：" + e.getClass().getSimpleName());
                        songsEmpty.setVisibility(View.VISIBLE);
                    }
                });
            }
        });
    }

    /** 按歌名 / 歌手 / 专辑 / 文件名过滤全盘歌曲；空关键词返回全部。 */
    private List<DeviceAudio.Item> filteredDevice(String kw) {
        List<DeviceAudio.Item> all = DeviceAudio.cache();
        if (kw == null || kw.trim().isEmpty()) return all;
        String k = kw.trim().toLowerCase(Locale.getDefault());
        List<DeviceAudio.Item> out = new ArrayList<DeviceAudio.Item>();
        for (DeviceAudio.Item it : all) {
            if (it == null) continue;
            if (hit(it.title, k) || hit(it.artist, k) || hit(it.album, k) || hit(it.name, k)) out.add(it);
        }
        return out;
    }

    private boolean hit(String s, String k) {
        return s != null && s.toLowerCase(Locale.getDefault()).contains(k);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == ConvertPanel.REQ_WRITE) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
                convertPanel.onPermissionGranted();
            }
            return;
        }
        if (req == REQ_PERM_AUDIO) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) {
                if (browser != null) browser.invalidate();
                renderedKey = "";
                renderSongs();
            } else {
                songsEmpty.setText("没有权限就读不到列表。可以去系统设置里给「音乐和音频」权限，或者用「选择文件夹」的方式。");
                songsEmpty.setVisibility(View.VISIBLE);
            }
        }
    }

    /** 申请「所有文件访问」：打开系统的应用专属开关页。 */
    private void openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                return;
            } catch (Exception ignored) {
            }
        }
        toast("这个系统没有「所有文件访问」开关，就先按媒体库里的歌来列");
    }

    private void setFlat(boolean f) {
        flat = f;
        if (prefs != null) prefs.edit().putBoolean("flat", f).apply();
    }

    private void renderSongs() {
        if (songList == null) return;
        renderGen++;
        if (allFilesBtn != null) {
            allFilesBtn.setText(browser != null && browser.canAllFiles() ? "刷新" : "开启全盘");
        }
        if (flat) {
            startDeviceScan();
            return;
        }
        if (browser.canAllFiles()) {
            browser.open();
            return;
        }
        if (!hasAudioPermission()) {
            songList.removeAllViews();
            renderedKey = "";
            libraryTitle.setText("存储");
            songsEmpty.setText("两种方式都能看到文件：\n\n· 点右上「开启全盘」，在系统里给一次「所有文件访问」，之后打开就是存储根目录，能翻所有文件夹\n· 或者给一次「音乐和音频」权限，先列出手机里放歌的文件夹");
            songsEmpty.setVisibility(View.VISIBLE);
            btnUp.setVisibility(View.GONE);
            requestAudioPermission();
            return;
        }
        browser.open();
    }

    private void addSongRow(final MusicLibrary.Entry e) {
        addSongRow(e.title, e.artist, e.album, e.thumb, e.uri, e.name);
    }

    private void addSongRow(String t, String ar, String al, Bitmap bmp, final String uri, final String name) {
        View row = getLayoutInflater().inflate(R.layout.item_song_row, songList, false);
        ImageView cover = (ImageView) row.findViewById(R.id.row_cover);
        android.view.View empty = row.findViewById(R.id.row_cover_empty);
        TextView title = (TextView) row.findViewById(R.id.row_title);
        TextView artist = (TextView) row.findViewById(R.id.row_artist);
        TextView album = (TextView) row.findViewById(R.id.row_album);

        title.setText(t == null || t.isEmpty() ? name : t);
        if (ar == null || ar.isEmpty()) {
            artist.setVisibility(View.GONE);
        } else {
            artist.setText(ar);
            artist.setVisibility(View.VISIBLE);
        }
        if (al == null || al.isEmpty()) {
            album.setVisibility(View.GONE);
        } else {
            album.setText(al);
            album.setVisibility(View.VISIBLE);
        }
        if (bmp != null) {
            cover.setImageBitmap(bmp);
            cover.setVisibility(View.VISIBLE);
            empty.setVisibility(View.GONE);
        } else {
            cover.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openEditor(uri, name);
            }
        });
        songList.addView(row);
        animateRow(row);
    }

    /**
     * 新行错峰淡入：杀后台再打开时歌曲是陆续出现的，
     * 加一点位移+淡入，让它们像一条波浪流进来，而不是硬生生蹦出来。
     */

    /** 动画被打断（快速切页签/进设置）时，把停在半透明的行恢复常显，避免留下“看不见的歌曲”。 */
    private void settleRows() {
        if (songList == null) return;
        int n = songList.getChildCount();
        for (int i = 0; i < n; i++) {
            View c = songList.getChildAt(i);
            if (c.getAlpha() < 1f) {
                c.animate().cancel();
                c.setAlpha(1f);
                c.setTranslationY(0f);
            }
        }
    }

    private void animateRow(View row) {
        if (row == null) return;
        int slot = rowSeq++ % 16;
        float d = row.getResources().getDisplayMetrics().density;
        row.setAlpha(0f);
        row.setTranslationY(10f * d);
        row.animate().alpha(1f).translationY(0f)
                .setDuration(190)
                .setStartDelay(slot * 16L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** 分批把行塞进列表，每帧只建一小批，避免首帧一次布局几千行导致掉帧。 */
    private void insertChunked(final int total, final RowFeeder feeder) {
        final int gen = ++renderGen;
        final int[] pos = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = new Runnable() {
            @Override
            public void run() {
                if (songList == null || gen != renderGen) return;
                int end = Math.min(total, pos[0] + 24);
                for (; pos[0] < end; pos[0]++) feeder.row(pos[0]);
                if (pos[0] < total) ui.post(step[0]);
            }
        };
        ui.post(step[0]);
    }

    private interface RowFeeder {
        void row(int index);
    }

    /* ---------------- 最近记录 ---------------- */

    private void renderRecents(int kind) {
        LinearLayout box = kind == 0 ? recentAudioBox : recentLyricBox;
        TextView empty = kind == 0 ? recentAudioEmpty : recentLyricEmpty;
        if (box == null) return;
        box.removeAllViews();
        List<RecentStore.Item> all = RecentStore.load(this);
        List<RecentStore.Item> items = new java.util.ArrayList<RecentStore.Item>();
        for (RecentStore.Item it : all) if (it.kind == kind) items.add(it);
        if (items.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            return;
        }
        empty.setVisibility(View.GONE);
        for (final RecentStore.Item it : items) {
            View row = getLayoutInflater().inflate(R.layout.item_recent, box, false);
            TextView name = (TextView) row.findViewById(R.id.item_name);
            TextView meta = (TextView) row.findViewById(R.id.item_meta);
            name.setText(it.name);
            meta.setText((kind == 0 ? "音频" : "歌词") + " · " + Util.friendlyTime(it.time));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (kind == 0) openEditor(it.uri, it.name);
                    else openLyric(it.uri, it.name);
                }
            });
            box.addView(row);
        }
    }

    /* ---------------- 跳转 ---------------- */

    /** 先探真实编码：AAC 才问要不要转 FLAC，ALAC 等其他编码直接说明。 */
    private void probeThenOpen(final String uri, final String name) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Mp4ToFlac.Info info = Mp4ToFlac.probe(MainActivity.this, Uri.parse(uri));
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        // M4A / MP4 现在可直接在编辑页改歌词（iTunes ©lyr），转换入口留在「文件转换」页签。
                        openEditor(uri, name);
                    }
                });
            }
        }).start();
    }

    /** m4a / mp4 / aac 不能直接改标签，问一下要不要先转成 FLAC。 */
    private void askConvert(final String uri, final String name) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("转成 FLAC？")
                .setMessage(name + "\n\n这个格式不能直接改标签。可以先用内置转换转成无损 FLAC，"
                        + "标签和封面会一起带过去，原文件不动。")
                .setPositiveButton("转成 FLAC", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        selectTab(3);
                        if (convertPanel != null) convertPanel.setSource(Uri.parse(uri));
                    }
                })
                .setNegativeButton("算了", null)
                .show();
    }

    private void openEditor(String uri, String name) {
        Intent i = new Intent(this, EditorActivity.class);
        i.setData(Uri.parse(uri));
        i.putExtra("name", name);
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("打不开这个文件：" + e.getClass().getSimpleName());
        }
    }

    private void openLyric(String uri, String name) {
        Intent i = new Intent(this, LyricActivity.class);
        i.setData(Uri.parse(uri));
        i.putExtra("name", name);
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("打不开这个歌词文件");
        }
    }

    private void handleIntent(Intent it) {
        if (it == null || it.getData() == null) return;
        Uri u = it.getData();
        String name = it.getStringExtra("name");
        if (name == null) {
            try {
                name = Util.queryName(this, u);
            } catch (Exception ignored) {
            }
        }
        if (name == null) name = "未命名";
        String lower = name.toLowerCase();
        if (lower.endsWith(".lrc") || lower.endsWith(".txt")) openLyric(u.toString(), name);
        else openEditor(u.toString(), name);
    }

    private void openConvertResult() {
        java.io.File f = convertPanel == null ? null : convertPanel.getOutFile();
        if (f == null || !f.exists()) return;
        Intent i = new Intent(this, EditorActivity.class);
        i.setData(Uri.fromFile(f));
        i.putExtra("name", f.getName());
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("打不开：" + e.getClass().getSimpleName());
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == ConvertPanel.REQ_PICK) {
            if (res == RESULT_OK && data != null) convertPanel.onPickResult(data.getData());
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (req == REQ_AUDIO) {
            String name = Util.queryName(this, u);
            if (Mp4ToFlac.looksConvertible(name)) {
                probeThenOpen(u.toString(), name);
            } else {
                openEditor(u.toString(), name == null ? "未命名" : name);
            }
            return;
        }
        if (req == REQ_LRC) {
            String name = Util.queryName(this, u);
            openLyric(u.toString(), name == null ? "未命名.lrc" : name);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
        if (browser != null && browser.canAllFiles() != wasAllFiles) {
            wasAllFiles = browser.canAllFiles();
            browser.invalidate();
            renderedKey = "";
        }
        if (tab == 0) {
            settleRows();
            if (browser != null) browser.resetKey();   // 编辑/转换回来时重读当前文件夹
            renderSongs();
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (convertPanel != null) convertPanel.onDestroy();
    }

}