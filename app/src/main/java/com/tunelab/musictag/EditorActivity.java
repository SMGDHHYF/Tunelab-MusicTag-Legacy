package com.tunelab.musictag;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader.TileMode;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Build;
import android.os.Looper;

import com.tunelab.musictag.plugin.PluginManifest;
import com.tunelab.musictag.plugin.PluginRunner;
import com.tunelab.musictag.plugin.PluginStore;

import org.json.JSONObject;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

public class EditorActivity extends Activity {

    /** 外部播放器调起编辑页用的 action */
    public static final String ACTION_EDIT_TAG = "com.tunelab.musictag.action.EDIT_TAG";
    private boolean externalEdit = false;

    private static final int REQ_ONLINE = 25;
    private static final int REQ_COVER_SEARCH = 30;
    private static final int REQ_COVER = 21;
    private static final int REQ_IMPORT_LRC = 22;
    private static final int REQ_SAVE_AS = 23;
    private static final int REQ_WRITE_ACCESS = 28;
    private static final int REQ_EXPORT_LRC = 24;
    private static final int REQ_TIMELINE = 26;

    private Uri uri;
    private String displayName = "未命名.mp3";
    private byte[] bytes;
    private Id3Tag tag = new Id3Tag();
    private boolean mp3;
    private boolean flac;
    private boolean wav;
    private boolean mp4;

    private MediaPlayer player;
    private boolean prepared = false;
    private boolean playingNow = false;

    private Bitmap coverBmp;
    private boolean coverAnimated;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private EditText etTitle, etArtist, etAlbum, etAlbumArtist, etTrack, etDisc, etYear, etGenre, etComment, etLyrics;
    private TextView fileMeta, timeText, playBtn, lyricCount;
    private ImageView coverImg;
    private TextView coverPlaceholder;
    private SeekBar seek;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Util.applyTheme(this);
        setContentView(R.layout.activity_editor);
        Util.systemBars(this);

        // 外部编辑接入：别的播放器/文件管理器丢过来的音频，编辑完把结果还回去
        String act = getIntent().getAction() == null ? "" : getIntent().getAction();
        externalEdit = ACTION_EDIT_TAG.equals(act)
                || Intent.ACTION_EDIT.equals(act)
                || Intent.ACTION_VIEW.equals(act)
                || Intent.ACTION_SEND.equals(act);

        uri = getIntent().getData();
        if (uri == null && Intent.ACTION_SEND.equals(act)) {
            Object extra = getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
            if (extra instanceof Uri) uri = (Uri) extra;
        }
        String n = getIntent().getStringExtra("name");
        if (n != null && !n.isEmpty()) displayName = n;

        bindViews();
        if (uri == null) {
            Toast.makeText(this, "没有收到文件", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        ((TextView) findViewById(R.id.title_text)).setText(displayName);
        ((TextView) findViewById(R.id.file_name)).setText(displayName);
        sizeCoverBox();
        load();
    }

    private void bindViews() {
        etTitle = findViewById(R.id.et_title);
        etArtist = findViewById(R.id.et_artist);
        etAlbum = findViewById(R.id.et_album);
        etAlbumArtist = findViewById(R.id.et_albumartist);
        etTrack = findViewById(R.id.et_track);
        etDisc = findViewById(R.id.et_disc);
        etYear = findViewById(R.id.et_year);
        etGenre = findViewById(R.id.et_genre);
        etComment = findViewById(R.id.et_comment);
        etLyrics = findViewById(R.id.et_lyrics);
        fileMeta = findViewById(R.id.file_meta);
        timeText = findViewById(R.id.time_text);
        playBtn = findViewById(R.id.btn_play);
        lyricCount = findViewById(R.id.lyric_count);
        coverImg = findViewById(R.id.cover_img);
        coverPlaceholder = findViewById(R.id.cover_placeholder);
        seek = findViewById(R.id.seek);

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        View.OnClickListener save = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save(false);
            }
        };
        findViewById(R.id.btn_save).setOnClickListener(save);
        findViewById(R.id.btn_act_save).setOnClickListener(save);
        View.OnClickListener saveAs = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save(true);
            }
        };
        findViewById(R.id.btn_save_as).setOnClickListener(saveAs);
        findViewById(R.id.btn_save_as_top).setOnClickListener(saveAs);
        findViewById(R.id.btn_act_lyric).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scrollToLyrics();
            }
        });
        findViewById(R.id.btn_cover_add).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickCover();
            }
        });
        findViewById(R.id.btn_cover_search).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCoverSearch();
            }
        });
        findViewById(R.id.btn_lyric_search).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openOnline("lyric");
            }
        });

        findViewById(R.id.btn_act_search).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openOnline();
            }
        });
        findViewById(R.id.btn_cover_del).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                coverBmp = null;
                tag.cover = null;
                showCover();
                Toast.makeText(EditorActivity.this, "保存后生效", Toast.LENGTH_SHORT).show();
            }
        });
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        findViewById(R.id.btn_stamp).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                insertStamp();
            }
        });
        findViewById(R.id.btn_import_lrc).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickLrc();
            }
        });
        findViewById(R.id.btn_export_lrc).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportLrc();
            }
        });
        findViewById(R.id.btn_timeline).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openTimeline();
            }
        });
        findViewById(R.id.btn_tidy).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                etLyrics.setText(LrcUtil.tidy(etLyrics.getText().toString()));
                etLyrics.setSelection(etLyrics.getText().length());
                toast("已整理空行");
            }
        });
        findViewById(R.id.btn_tag_s2t).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                convertTagFields(true);
            }
        });
        findViewById(R.id.btn_tag_t2s).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                convertTagFields(false);
            }
        });
        findViewById(R.id.btn_lyric_s2t).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                convertLyrics(true);
            }
        });
        findViewById(R.id.btn_lyric_t2s).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                convertLyrics(false);
            }
        });

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && player != null && prepared) {
                    int dur = player.getDuration();
                    player.seekTo((int) (dur * progress / 1000f));
                    timeText.setText(LrcUtil.formatTime((long) (dur * progress / 1000f)));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });

        etLyrics.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                lyricCount.setText(statsText(s.toString()));
            }
        });
    }

    // ------------------------------------------------------------ 读取文件

    private void load() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    long size = Util.querySize(EditorActivity.this, uri);
                    final long[] holder = new long[1];
                    InputStream in = openReadable(uri);
                    if (in == null) throw new java.io.IOException("no stream");
                    final byte[] data = Util.readAll(in);
                    in.close();
                    final boolean isFlac = FlacTag.looksLikeFlac(data) || Id3Tag.looksLikeFlac(data);
                    final boolean isOgg = !isFlac && OggTag.looksLikeOgg(data);
                    final boolean isMp3 = !isFlac && !isOgg && Id3Tag.looksLikeMp3(data);
                    final boolean isWav = !isFlac && !isOgg && !isMp3 && Id3Tag.looksLikeWav(data);
                    final boolean isMp4 = !isFlac && !isOgg && !isMp3 && Mp4Tag.looksLikeMp4(data);
                    final Id3Tag t;
                    if (isFlac) t = fromFlac(data);
                    else if (isOgg) t = fromOgg(data);
                    else t = Id3Tag.parse(data);
                    if (isMp4) t.lyrics = Mp4Tag.readLyrics(data);
                    final long sz = size > 0 ? size : data.length;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            bytes = data;
                            tag = t;
                            mp3 = isMp3;
                            flac = isFlac;
                            wav = isWav;
                            mp4 = isMp4;
                            fillUi(isFlac, sz);
                            preparePlayer();
                        }
                    });
                } catch (final Throwable e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("读取失败：" + e.getClass().getSimpleName());
                        }
                    });
                }
            }
        }).start();
    }

    /** FLAC 的标签只读，转成同一套结构用于展示。 */
    private Id3Tag fromFlac(byte[] data) {
        Id3Tag t = new Id3Tag();
        FlacTag f = FlacTag.parse(data);
        if (f == null) return t;
        t.title = f.title;
        t.artist = f.artist;
        t.album = f.album;
        t.track = f.track;
        t.disc = f.disc;
        t.year = f.year;
        t.genre = f.genre;
        t.comment = f.comment;
        t.lyrics = f.lyrics;
        if (f.cover != null) {
            t.cover = f.cover;
            t.coverMime = f.coverMime;
        }
        return t;
    }

    /** Ogg / Opus 注释包只读，转成同一套结构用于展示。 */
    private Id3Tag fromOgg(byte[] data) {
        Id3Tag t = new Id3Tag();
        OggTag o = OggTag.parse(data);
        if (o == null) return t;
        t.title = o.title;
        t.artist = o.artist;
        t.album = o.album;
        t.track = o.track;
        t.disc = o.disc;
        t.year = o.year;
        t.genre = o.genre;
        t.comment = o.comment;
        t.lyrics = o.lyrics;
        return t;
    }

    private static boolean wantField(String field, String name) {
        return field == null || field.isEmpty() || "all".equals(field) || name.equals(field);
    }

    /** 历史记录里可能是 file:// 路径：ContentResolver 读不到时回退文件流，避免历史打不开。 */
    private InputStream openReadable(Uri u) {
        try {
            InputStream s = getContentResolver().openInputStream(u);
            if (s != null) return s;
        } catch (Exception ignored) {
        }
        if ("file".equals(u.getScheme())) {
            try {
                return new java.io.FileInputStream(u.getPath());
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private void scrollToLyrics() {
        View sv = findViewById(R.id.scroll_view);
        if (!(sv instanceof ScrollView)) return;
        ScrollView sc = (ScrollView) sv;
        int y = 0;
        View v = etLyrics;
        while (v != null && v != sc) {
            y += v.getTop();
            Object p = v.getParent();
            v = (p instanceof View) ? (View) p : null;
        }
        sc.smoothScrollTo(0, Math.max(0, y - 100));
    }

    /** 歌词统计：多少行时间轴，有逐字时补上逐字句数。 */
    private String statsText(String text) {
        int lines = LrcUtil.countTimestamps(text);
        int words = LrcUtil.countWordLines(text);
        if (words > 0) return lines + " 行时间轴 · " + words + " 句逐字";
        return lines + " 行时间轴";
    }

    private void fillUi(boolean isFlac, long size) {
        String fmt = isFlac ? "FLAC" : (mp3 ? "MP3" : (wav ? "WAV" : (mp4 ? "M4A" : "音频")));
        fileMeta.setText(fmt + " · " + Util.humanSize(size)
                + (isFlac ? " · Vorbis 可写" : mp3 ? " · ID3v2 可写" : mp4 ? " · iTunes 可写" : " · 标签只读"));

        etTitle.setText(tag.title);
        etArtist.setText(tag.artist);
        etAlbum.setText(tag.album);
        etAlbumArtist.setText(tag.albumArtist);
        etTrack.setText(tag.track);
        etDisc.setText(tag.disc);
        etYear.setText(tag.year);
        etGenre.setText(tag.genre);
        etComment.setText(tag.comment);
        etLyrics.setText(tag.lyrics);
        lyricCount.setText(statsText(tag.lyrics));

        if (tag.title.isEmpty()) {
            etTitle.setHint(Util.baseName(displayName));
        }
        if (tag.cover != null) {
            coverBmp = decodeCover(tag.cover);
        }
        showCover();
    }

    private Bitmap decodeCover(byte[] data) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            while (o.outWidth / sample > 720 || o.outHeight / sample > 720) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
            return b;
        } catch (Exception e) {
            return null;
        }
    }

    /** 给封面图片加 16dp 圆角（纯系统控件实现，不依赖 Material）。 */
    private Bitmap roundedCover(Bitmap src) {
        if (src == null) return null;
        int w = src.getWidth(), h = src.getHeight();
        if (w <= 0 || h <= 0) return src;
        float radius = 16 * getResources().getDisplayMetrics().density + 0.5f;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(src, TileMode.CLAMP, TileMode.CLAMP));
        RectF r = new RectF(0, 0, w, h);
        c.drawRoundRect(r, radius, radius, p);
        return out;
    }

    /** 封面框做成正方形，并把图按原比例完整放进去，避免被拉伸或裁掉。 */
    private void sizeCoverBox() {
        View box = findViewById(R.id.cover_box);
        if (box == null) return;
        int w = getResources().getDisplayMetrics().widthPixels;
        int maxPx = (int) (360 * getResources().getDisplayMetrics().density + 0.5f);
        int side = Math.min(w, maxPx);
        android.view.ViewGroup.LayoutParams lp = box.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) lp;
            p.width = side;
            p.height = side;
            p.gravity = Gravity.CENTER_HORIZONTAL;
            box.setLayoutParams(p);
        }
    }

    private void showCover() {
        if (coverBmp != null) {
            coverImg.setImageBitmap(roundedCover(coverBmp));
            if (!coverAnimated) {
                coverAnimated = true;
                coverImg.setAlpha(0f);
                coverImg.setScaleX(0.94f);
                coverImg.setScaleY(0.94f);
                coverImg.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).start();
            }
            coverImg.setVisibility(View.VISIBLE);
            coverPlaceholder.setVisibility(View.GONE);
        } else {
            coverImg.setVisibility(View.GONE);
            coverPlaceholder.setVisibility(View.VISIBLE);
        }
    }

    // ------------------------------------------------------------ 播放器

    private void preparePlayer() {
        releasePlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(this, uri);
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    prepared = true;
                    seek.setMax(1000);
                }
            });
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    playingNow = false;
                    playBtn.setText("▶");
                    seek.setProgress(0);
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    prepared = false;
                    toast("这个文件无法播放，但仍可编辑标签");
                    return true;
                }
            });
            player.prepareAsync();
        } catch (Exception e) {
            prepared = false;
        }
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (player != null && prepared) {
                try {
                    int pos = player.getCurrentPosition();
                    int dur = player.getDuration();
                    if (dur > 0) seek.setProgress((int) (pos * 1000L / dur));
                    timeText.setText(LrcUtil.formatTime(pos) + " / " + LrcUtil.formatTime(dur));
                } catch (Exception ignored) {
                }
            }
            ui.postDelayed(this, 300);
        }
    };

    private long currentPosition() {
        if (player != null && prepared) {
            try {
                return player.getCurrentPosition();
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    private void togglePlay() {
        if (player == null) {
            preparePlayer();
            return;
        }
        if (!prepared) {
            toast("正在准备播放…");
            return;
        }
        try {
            if (player.isPlaying()) {
                player.pause();
                playingNow = false;
                playBtn.setText("▶");
            } else {
                player.start();
                playingNow = true;
                playBtn.setText("❚❚");
            }
        } catch (Exception e) {
            toast("播放失败");
        }
    }

    private void releasePlayer() {
        prepared = false;
        playingNow = false;
        playBtn.setText("▶");
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }

    // ------------------------------------------------------------ 打轴

    // ------------------------------------------------------------ 简繁互转

    private void convertTagFields(boolean toTraditional) {
        EditText[] fields = {etTitle, etArtist, etAlbum, etAlbumArtist, etGenre, etComment};
        int changed = 0;
        for (EditText et : fields) {
            String s = et.getText().toString();
            if (s.isEmpty()) continue;
            String r = toTraditional ? ZhConvert.toTraditional(s) : ZhConvert.toSimplified(s);
            if (!r.equals(s)) {
                et.setText(r);
                et.setSelection(et.getText().length());
                changed++;
            }
        }
        toast(changed == 0 ? "没有需要转换的文字" : (toTraditional ? "标签已转成繁体" : "标签已转成简体"));
    }

    private void convertLyrics(boolean toTraditional) {
        Editable e = etLyrics.getText();
        int a = etLyrics.getSelectionStart();
        int b = etLyrics.getSelectionEnd();
        if (a < 0) a = 0;
        if (b < 0) b = e.length();
        if (a > b) { int t = a; a = b; b = t; }
        boolean whole = a == 0 && b == e.length();
        if (a == b) { a = 0; b = e.length(); whole = true; }
        String seg = e.subSequence(a, b).toString();
        if (seg.isEmpty()) { toast("歌词是空的"); return; }
        String r = toTraditional ? ZhConvert.toTraditional(seg) : ZhConvert.toSimplified(seg);
        if (r.equals(seg)) { toast("没有需要转换的文字"); return; }
        e.replace(a, b, r);
        toast(whole ? (toTraditional ? "整段歌词已转成繁体" : "整段歌词已转成简体") : "选中段落已转换");
    }

    private void insertStamp() {
        String text = etLyrics.getText().toString();
        int pos = etLyrics.getSelectionStart();
        if (pos < 0) pos = text.length();
        int start = pos;
        while (start > 0 && text.charAt(start - 1) != '\n') start--;
        int end = pos;
        while (end < text.length() && text.charAt(end) != '\n') end++;

        String line = text.substring(start, end);
        String clean = LrcUtil.stripTimestamps(line).trim();
        String stamp = "[" + LrcUtil.formatTime(currentPosition()) + "]";
        String newLine = clean.isEmpty() ? stamp : stamp + clean;

        String out = text.substring(0, start) + newLine + text.substring(end);
        etLyrics.setText(out);
        etLyrics.setSelection(start + newLine.length());
        toast("已插入 " + stamp);
    }

    // ------------------------------------------------------------ 在线匹配

    // ------------------------------------------------------------ 逐句打轴

    private void openTimeline() {
        Intent i = new Intent(this, TimelineActivity.class);
        if (uri != null) i.setData(uri);
        i.putExtra("name", displayName);
        i.putExtra(TimelineActivity.EXTRA_LYRICS, etLyrics.getText().toString());
        try {
            startActivityForResult(i, REQ_TIMELINE);
        } catch (Exception e) {
            toast("打不开逐句编辑器");
        }
    }

    // ------------------------------------------------------------ 封面 / LRC

    private void pickCover() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_COVER);
        } catch (Exception e) {
            toast("没有可用的图片选择器");
        }
    }

    private void pickLrc() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_IMPORT_LRC);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    private void exportLrc() {
        String text = etLyrics.getText().toString();
        if (text.trim().isEmpty()) {
            toast("歌词是空的，先写几句吧");
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, Util.baseName(displayName) + ".lrc");
        try {
            startActivityForResult(i, REQ_EXPORT_LRC);
        } catch (Exception e) {
            toast("无法打开保存对话框");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_ONLINE) {
            if (resultCode == RESULT_OK && data != null) applyOnline(data);
            return;
        }
        if (requestCode == REQ_COVER_SEARCH) {
            if (resultCode == RESULT_OK && data != null) {
                byte[] cov = data.getByteArrayExtra("cover");
                if (cov != null && cov.length > 0) {
                    Bitmap b = decodeCover(cov);
                    if (b != null) {
                        coverBmp = b;
                        tag.cover = cov;
                        tag.coverMime = "image/jpeg";
                        showCover();
                        toast("封面已替换，确认后保存");
                    }
                }
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_WRITE_ACCESS) {
            if (resultCode == RESULT_OK) writeTo(uri, false);
            else toast("没有拿到写入授权");
            return;
        }
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_TIMELINE) {
            String lyr = data.getStringExtra(TimelineActivity.EXTRA_RESULT);
            if (lyr != null) {
                etLyrics.setText(LrcUtil.tidy(lyr));
                etLyrics.setSelection(etLyrics.getText().length());
                toast("逐句时间已带回，确认后点保存");
            }
            return;
        }
        Uri u = data.getData();
        if (u == null) return;
        if (requestCode == REQ_COVER) {
            try {
                InputStream in = getContentResolver().openInputStream(u);
                byte[] raw = Util.readAll(in);
                in.close();
                Bitmap b = decodeCover(raw);
                if (b == null) {
                    toast("这张图片读不出来");
                    return;
                }
                coverBmp = scaleDown(b, 800);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                coverBmp.compress(Bitmap.CompressFormat.JPEG, 88, bo);
                tag.cover = bo.toByteArray();
                tag.coverMime = "image/jpeg";
                showCover();
                toast("封面已更新，记得保存");
            } catch (Exception e) {
                toast("读取图片失败");
            }
        } else if (requestCode == REQ_IMPORT_LRC) {
            try {
                InputStream in = getContentResolver().openInputStream(u);
                byte[] raw = Util.readAll(in);
                in.close();
                String text = Util.decodeText(raw);
                etLyrics.setText(LrcUtil.tidy(text));
                toast("已导入歌词");
            } catch (Exception e) {
                toast("导入失败");
            }
        } else if (requestCode == REQ_EXPORT_LRC) {
            try {
                OutputStream out = getContentResolver().openOutputStream(u, "wt");
                out.write(etLyrics.getText().toString().getBytes("UTF-8"));
                out.flush();
                out.close();
                toast("歌词已导出");
            } catch (Exception e) {
                toast("导出失败");
            }
        } else if (requestCode == REQ_SAVE_AS) {
            writeTo(u, true);
        }
    }

    private Bitmap scaleDown(Bitmap src, int max) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= max && h <= max) return src;
        float r = Math.min((float) max / w, (float) max / h);
        return Bitmap.createScaledBitmap(src, Math.max(1, (int) (w * r)), Math.max(1, (int) (h * r)), true);
    }

    // ------------------------------------------------------------ 保存

    private void collect() {
        tag.title = etTitle.getText().toString().trim();
        tag.artist = etArtist.getText().toString().trim();
        tag.album = etAlbum.getText().toString().trim();
        tag.albumArtist = etAlbumArtist.getText().toString().trim();
        tag.track = etTrack.getText().toString().trim();
        tag.disc = etDisc.getText().toString().trim();
        tag.year = etYear.getText().toString().trim();
        tag.genre = etGenre.getText().toString().trim();
        tag.comment = etComment.getText().toString().trim();
        tag.lyrics = etLyrics.getText().toString();
    }

    private byte[] buildFile() throws Exception {
        if (bytes == null) throw new java.io.IOException("文件还没读好");
        if (mp4) {
            byte[] out = Mp4Tag.writeLyrics(bytes, tag.lyrics);
            if (out == null) throw new java.io.IOException("M4A 标签结构不完整");
            return out;
        }
        if (flac) {
            FlacTag f = new FlacTag();
            f.title = tag.title;
            f.artist = tag.artist;
            f.albumArtist = tag.albumArtist;
            f.album = tag.album;
            f.track = tag.track;
            f.disc = tag.disc;
            f.year = tag.year;
            f.genre = tag.genre;
            f.comment = tag.comment;
            f.lyrics = tag.lyrics;
            f.cover = tag.cover;
            f.coverMime = tag.coverMime;
            if (coverBmp != null) {
                f.coverW = coverBmp.getWidth();
                f.coverH = coverBmp.getHeight();
            }
            return f.write(bytes);
        }
        byte[] tagBytes = tag.build();
        int off = Math.max(0, Math.min(tag.audioOffset, bytes.length));
        byte[] rest = Arrays.copyOfRange(bytes, off, bytes.length);
        byte[] out = new byte[tagBytes.length + rest.length];
        System.arraycopy(tagBytes, 0, out, 0, tagBytes.length);
        System.arraycopy(rest, 0, out, tagBytes.length, rest.length);
        return out;
    }

    /** 只有 MP3 / FLAC / M4A 允许写回；WAV、OGG 等一律只读。 */
    private boolean writable() {
        if (mp3 || flac || mp4) return true;
        if (bytes != null) {
            return FlacTag.looksLikeFlac(bytes) || Id3Tag.looksLikeMp3(bytes)
                    || Mp4Tag.looksLikeMp4(bytes);
        }
        return false;
    }

    private void save(final boolean saveAs) {
        collect();
        if (!writable()) {
            new AlertDialog.Builder(this)
                    .setTitle("这个格式暂不支持写标签")
                    .setMessage("当前版本支持 MP3（ID3v2）、FLAC（Vorbis Comment）和 M4A（iTunes）。"
                            + (wav ? "WAV 不能直接改标签，" : "这个文件的格式认不出来，")
                            + "你仍然可以把歌词单独导出成 .lrc 文件。")
                    .setPositiveButton("导出歌词", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int w) {
                            exportLrc();
                        }
                    })
                    .setNegativeButton("知道了", null)
                    .show();
            return;
        }
        if (saveAs) {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(flac ? "audio/flac" : "audio/mpeg");
            i.putExtra(Intent.EXTRA_TITLE, displayName);
            try {
                startActivityForResult(i, REQ_SAVE_AS);
            } catch (Exception e) {
                toast("无法打开保存对话框");
            }
            return;
        }
        writeTo(uri, false);
    }

    private void writeTo(final Uri target, final boolean switchTarget) {
        if (!writable() || bytes == null) {
            toast("这个格式不能写标签");
            return;
        }
        final byte[] out;
        try {
            out = buildFile();
        } catch (Exception e) {
            toast("生成标签失败：" + e.getClass().getSimpleName());
            return;
        }
        toast("正在写入…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                try {
                    OutputStream os = null;
                    try {
                        os = getContentResolver().openOutputStream(target, "rwt");
                    } catch (Exception e) {
                        os = null;
                    }
                    if (os == null) {
                        os = getContentResolver().openOutputStream(target, "wt");
                    }
                    if (os == null) throw new java.io.IOException("no stream");
                    os.write(out);
                    os.flush();
                    os.close();
                } catch (final Exception e) {
                    err = e.getClass().getSimpleName();
                }
                final String e2 = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                      try {
                        if (e2 == null) {
                            bytes = out;
                            RecentStore.add(EditorActivity.this, uri.toString(), displayName, 0);
                            tag = flac ? fromFlac(out) : Id3Tag.parse(out);
                            if (mp4) tag.lyrics = Mp4Tag.readLyrics(out);
                            if (switchTarget) {
                                uri = target;
                                displayName = Util.queryName(EditorActivity.this, target);
                                ((TextView) findViewById(R.id.title_text)).setText(displayName);
                                ((TextView) findViewById(R.id.file_name)).setText(displayName);
                            }
                            if (externalEdit) {
                                setResult(Activity.RESULT_OK, new Intent().setData(uri));
                                finish();
                                return;
                            }
                            releasePlayer();
                            preparePlayer();
                            toast("已保存 · " + Util.humanSize(out.length));
                        } else {
                            final boolean mediaUri = "content".equals(target.getScheme())
                                    && target.getAuthority() != null
                                    && target.getAuthority().startsWith("media");
                            AlertDialog.Builder b = new AlertDialog.Builder(EditorActivity.this)
                                    .setTitle("写入失败")
                                    .setMessage("系统返回：" + e2 + "\n\n"
                                            + (mediaUri ? "这个文件在系统媒体库里，需要你先授权一次写入，或者另存一份到别处。"
                                            : "可能是这个文件被设为只读，或用「另存为副本」保存到其他位置。"));
                            if (mediaUri && Build.VERSION.SDK_INT >= 30) {
                                b.setNeutralButton("授权写入", new android.content.DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(android.content.DialogInterface d, int w) {
                                        requestWriteAccess(target);
                                    }
                                });
                            }
                            b.setPositiveButton("另存为", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface d, int w) {
                                    save(true);
                                }
                            }).setNegativeButton("取消", null).show();
                        }
                      } catch (Throwable t) {
                          toast("保存过程出错：" + t.getClass().getSimpleName());
                      }
                    }
                });
            }
        }).start();
    }

    /** API 30+ 可以向系统申请一次性的媒体文件写入授权。 */
    private void requestWriteAccess(Uri target) {
        try {
            PendingIntent pi = MediaStore.createWriteRequest(getContentResolver(),
                    java.util.Collections.singletonList(target));
            startIntentSenderForResult(pi.getIntentSender(), REQ_WRITE_ACCESS, null, 0, 0, 0);
        } catch (Exception e) {
            toast("这个系统不支持授权写入，请用「另存为」");
        }
    }

    // ------------------------------------------------------------ 插件

    private String errText(Throwable t) {
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }

    private void applyOnline(Intent data) {
        String title = data.getStringExtra("title");
        String artist = data.getStringExtra("artist");
        String album = data.getStringExtra("album");
        String year = data.getStringExtra("year");
        String track = data.getStringExtra("track");
        String lyric = data.getStringExtra("lyric");
        boolean scrolling = data.getBooleanExtra("scrolling", false);
        int wordLines = data.getIntExtra("wordLines", 0);
        byte[] cov = data.getByteArrayExtra("cover");
        final String field = data.getStringExtra("field") == null ? "" : data.getStringExtra("field");
        final String wordNote = scrolling && wordLines > 0 ? "（逐字滚动 " + wordLines + " 句）" : "";

        if (wantField(field, "title") && title != null && !title.isEmpty()) etTitle.setText(title);
        if (wantField(field, "artist") && artist != null && !artist.isEmpty()) etArtist.setText(artist);
        if (wantField(field, "album") && album != null && !album.isEmpty()) etAlbum.setText(album);
        if (wantField(field, "year") && year != null && !year.isEmpty()) etYear.setText(year);
        if (wantField(field, "track") && track != null && !track.isEmpty()) etTrack.setText(track);

        if (wantField(field, "cover") && cov != null && cov.length > 0) {
            Bitmap b = decodeCover(cov);
            if (b != null) {
                coverBmp = b;
                tag.cover = cov;
                tag.coverMime = "image/jpeg";
                showCover();
            }
        }
        final String lyr = lyric == null ? "" : lyric.trim();
        String cur = etLyrics.getText().toString().trim();
        if (!wantField(field, "lyric")) {
            toast("已填入对应信息，确认后保存");
        } else if (lyr.isEmpty()) {
            toast(field.isEmpty() || "all".equals(field) ? "标签已填入（这首没有歌词）" : "这首没有可填的歌词");
        } else if (cur.isEmpty() || cur.equals(lyr)) {
            etLyrics.setText(LrcUtil.tidy(lyr));
            toast("歌词已填入" + wordNote + "，确认后保存");
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("替换现有歌词？")
                    .setMessage("这个文件里已经有歌词，要用在线歌词覆盖吗？")
                    .setPositiveButton("覆盖", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int w) {
                            etLyrics.setText(LrcUtil.tidy(lyr));
                            toast("已替换为在线歌词" + wordNote + "，确认后保存");
                        }
                    })
                    .setNegativeButton("保留原歌词", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int w) {
                            toast("标签已填入，歌词保留原样");
                        }
                    })
                    .show();
        }
    }

    private void openOnline() {
        openOnline("all");
    }

    /** 搜封面：直接进封面墙页面，不再绕到在线匹配里取单张 */
    private void openCoverSearch() {
        String q = etTitle.getText().toString().trim();
        if (q.isEmpty()) q = Util.baseName(displayName);
        String artist = etArtist.getText().toString().trim();
        Intent i = new Intent(this, CoverSearchActivity.class);
        i.putExtra("query", q);
        i.putExtra("artist", artist);
        try {
            startActivityForResult(i, REQ_COVER_SEARCH);
        } catch (Exception ex) {
            toast("打不开搜索封面");
        }
    }

    private void openOnline(String target) {
        String q = etTitle.getText().toString().trim();
        if (q.isEmpty()) q = Util.baseName(displayName);
        String artist = etArtist.getText().toString().trim();
        Intent i = new Intent(this, OnlineActivity.class);
        i.putExtra("query", artist.isEmpty() ? q : q + " " + artist);
        i.putExtra("artist", artist);
        i.putExtra("field", target);
        startActivityForResult(i, REQ_ONLINE);
    }

    private void searchWith(final PluginManifest m) {
        // 插件页关掉的插件，这里一律不准用
        if (!PluginStore.enabled(this, m.id)) {
            toast("「" + m.name + "」已经在插件页关掉了，重新打开后再试");
            return;
        }
        final String t = etTitle.getText().toString().trim();
        final String a = etArtist.getText().toString().trim();
        final String al = etAlbum.getText().toString().trim();
        final String kw = (t + " " + a).trim();
        toast("正在通过 " + m.name + " 搜索…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject req = new JSONObject();
                    req.put("keyword", kw);
                    req.put("title", t);
                    req.put("artist", a);
                    req.put("album", al);
                    req.put("page", 1);
                    req.put("pageSize", 20);
                    req.put("config", new JSONObject(PluginStore.config(EditorActivity.this, m.id)));
                    final java.util.List<PluginRunner.Song> songs =
                            PluginRunner.parseSongs(PluginRunner.call(EditorActivity.this, m, "searchSongs", req));
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            showSongs(m, songs);
                        }
                    });
                } catch (final Throwable e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("搜索失败：" + errText(e));
                        }
                    });
                }
            }
        }).start();
    }

    private void showSongs(final PluginManifest m, final java.util.List<PluginRunner.Song> songs) {
        if (songs.isEmpty()) {
            toast("这个插件没搜到结果，换个关键词试试");
            return;
        }
        String[] items = new String[songs.size()];
        for (int i = 0; i < songs.size(); i++) items[i] = songs.get(i).line();
        new AlertDialog.Builder(this)
                .setTitle("搜索结果（共 " + songs.size() + " 条）")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        chooseAction(m, songs.get(which));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void chooseAction(final PluginManifest m, final PluginRunner.Song song) {
        final java.util.List<String> acts = new java.util.ArrayList<String>();
        acts.add("套用标签");
        if (m.has("getLyrics")) acts.add("取歌词");
        if (m.has("searchCovers")) acts.add("取封面");
        new AlertDialog.Builder(this)
                .setTitle(song.line())
                .setItems(acts.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String a = acts.get(which);
                        if ("套用标签".equals(a)) applyTags(song);
                        else if ("取歌词".equals(a)) fetchLyrics(m, song);
                        else fetchCover(m, song);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void applyTags(PluginRunner.Song song) {
        if (!song.title.isEmpty()) etTitle.setText(song.title);
        if (!song.artist.isEmpty()) etArtist.setText(song.artist);
        if (!song.album.isEmpty()) etAlbum.setText(song.album);
        if (!song.year.isEmpty()) etYear.setText(song.year);
        if (!song.track.isEmpty()) etTrack.setText(song.track);
        toast("已套用标签，记得保存");
    }

    private JSONObject baseReq(final PluginManifest m, final PluginRunner.Song song) throws Exception {
        JSONObject req = new JSONObject();
        req.put("id", song.id);
        req.put("keyword", (song.title + " " + song.artist).trim());
        req.put("title", song.title);
        req.put("artist", song.artist);
        req.put("album", song.album);
        req.put("config", new JSONObject(PluginStore.config(this, m.id)));
        return req;
    }

    private void fetchLyrics(final PluginManifest m, final PluginRunner.Song song) {
        toast("正在取歌词…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String lrc = PluginRunner.parseLyrics(
                            PluginRunner.call(EditorActivity.this, m, "getLyrics", baseReq(m, song))).lrc;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (lrc.isEmpty()) toast("这个插件没给歌词");
                            else {
                                etLyrics.setText(lrc);
                                lyricCount.setText(statsText(lrc));
                                toast("已套用歌词，记得保存");
                            }
                        }
                    });
                } catch (final Throwable e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("取歌词失败：" + errText(e));
                        }
                    });
                }
            }
        }).start();
    }

    private void fetchCover(final PluginManifest m, final PluginRunner.Song song) {
        toast("正在取封面…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = song.coverUrl;
                    if (url.isEmpty()) {
                        java.util.List<String> urls = PluginRunner.parseCovers(
                                PluginRunner.call(EditorActivity.this, m, "searchCovers", baseReq(m, song)));
                        if (!urls.isEmpty()) url = urls.get(0);
                    }
                    final byte[] bytes = url.isEmpty() ? null
                            : PluginRunner.download(EditorActivity.this, url, m.id);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (bytes == null || bytes.length == 0) {
                                toast("这个插件没给封面");
                                return;
                            }
                            tag.cover = bytes;
                            coverBmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                            showCover();
                            toast("已套用封面，保存后写入文件");
                        }
                    });
                } catch (final Throwable e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("取封面失败：" + errText(e));
                        }
                    });
                }
            }
        }).start();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        releasePlayer();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null && playingNow) {
            try {
                player.pause();
                playingNow = false;
                playBtn.setText("▶");
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
    }


}