package com.tunelab.musictag;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** 逐句打轴 + 滚动歌词：每句可以微调时间、记当前时间、从该句播放。 */
public class TimelineActivity extends Activity {

    public static final String EXTRA_LYRICS = "lyrics";
    public static final String EXTRA_RESULT = "lyrics_result";

    private Uri uri;
    private String displayName = "";
    private String lyricsText = "";

    private final List<LrcUtil.Line> lines = new ArrayList<LrcUtil.Line>();
    private final List<View> rowViews = new ArrayList<View>();
    private final List<TextView> rowTimes = new ArrayList<TextView>();

    private LinearLayout lineList;
    private ScrollView scroll;
    private TextView lineEmpty, timeCur, timeTotal, playBtn, followBtn, songTitle;
    private SeekBar seek;

    private MediaPlayer player;
    private boolean prepared = false;
    private boolean playing = false;
    private boolean follow = true;
    private int currentRow = -1;
    private boolean binding = false;
    private boolean warnedWords = false;
    /** 手指刚碰过列表的时间点：这之后的一小会儿暂停自动滚动，免得刚翻上去又被拽回去。 */
    private long holdUntil = 0;
    private Runnable repeatTask;

    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Util.applyTheme(this);
        setContentView(R.layout.activity_timeline);
        Util.systemBars(this);

        uri = getIntent().getData();
        String n = getIntent().getStringExtra("name");
        if (n != null && !n.isEmpty()) displayName = n;
        else if (uri != null) displayName = Util.queryName(this, uri);
        lyricsText = getIntent().getStringExtra(EXTRA_LYRICS);

        lineList = (LinearLayout) findViewById(R.id.line_list);
        scroll = (ScrollView) findViewById(R.id.line_scroll);
        lineEmpty = (TextView) findViewById(R.id.line_empty);
        timeCur = (TextView) findViewById(R.id.time_cur);
        timeTotal = (TextView) findViewById(R.id.time_total);
        playBtn = (TextView) findViewById(R.id.btn_play);
        followBtn = (TextView) findViewById(R.id.btn_follow);
        seek = (SeekBar) findViewById(R.id.seek);

        ((TextView) findViewById(R.id.timeline_title)).setText("逐句歌词");
        songTitle = (TextView) findViewById(R.id.song_title);
        songTitle.setText(displayName.isEmpty() ? "未命名" : Util.baseName(displayName));

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.btn_apply).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyBack();
            }
        });
        followBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                follow = !follow;
                followBtn.setText(follow ? "滚动 开" : "滚动 关");
                if (follow && currentRow >= 0) scrollToRow(currentRow);
            }
        });
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlay();
            }
        });
        findViewById(R.id.btn_back5).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                seekBy(-5000);
            }
        });
        findViewById(R.id.btn_fwd5).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                seekBy(5000);
            }
        });

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && prepared) {
                    int dur = player.getDuration();
                    player.seekTo((int) (dur * progress / 1000f));
                    timeCur.setText(LrcUtil.shortTime((int) (dur * progress / 1000f)));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });

        scroll.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                    holdUntil = SystemClock.uptimeMillis() + 4000;
                } else if (a == MotionEvent.ACTION_UP) {
                    holdUntil = Math.max(holdUntil, SystemClock.uptimeMillis() + 2500);
                }
                return false;
            }
        });

        if (lyricsText != null && !lyricsText.trim().isEmpty()) {
            renderLines(lyricsText);
        } else if (uri != null) {
            loadLyricsFromFile();
        } else {
            showEmpty();
        }

        if (uri != null) preparePlayer();
        else {
            timeTotal.setText("--:--");
            playBtn.setText("—");
        }
        ui.post(tick);
    }

    // ---------------------------------------------------------------- 歌词

    private void loadLyricsFromFile() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String text = "";
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    byte[] data = Util.readAll(in);
                    in.close();
                    if (FlacTag.looksLikeFlac(data)) {
                        FlacTag f = FlacTag.parse(data);
                        if (f != null) text = f.lyrics;
                    } else {
                        text = Id3Tag.parse(data).lyrics;
                    }
                } catch (Exception ignored) {
                }
                final String t = text == null ? "" : text;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (t.trim().isEmpty()) showEmpty();
                        else renderLines(t);
                    }
                });
            }
        }).start();
    }

    private void renderLines(String text) {
        lines.clear();
        lines.addAll(LrcUtil.parseLines(text));
        lineList.removeAllViews();
        rowViews.clear();
        rowTimes.clear();
        if (lines.isEmpty()) {
            showEmpty();
            return;
        }
        lineEmpty.setVisibility(View.GONE);
        for (int i = 0; i < lines.size(); i++) addRow(i);
        refreshHeader();
    }

    private void showEmpty() {
        lineEmpty.setVisibility(View.VISIBLE);
    }

    private void addRow(final int index) {
        final LrcUtil.Line line = lines.get(index);
        View row = getLayoutInflater().inflate(R.layout.item_line, lineList, false);
        final TextView time = (TextView) row.findViewById(R.id.row_time);
        final TextView text = (TextView) row.findViewById(R.id.row_text);

        text.setText(line.text);
        time.setText(line.hasTime() ? LrcUtil.formatTime(line.time) : "--:--.--");

        // 文字用 TextView 而不是 EditText：EditText 会把手势吃掉，列表就翻不动。
        // 想改字点一下这句，弹框里改。
        text.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editLine(index);
            }
        });

        bindNudge(row.findViewById(R.id.btn_time_up), new Runnable() {
            @Override
            public void run() {
                if (!line.hasTime()) {
                    line.time = position();
                    toast("记在 " + LrcUtil.formatTime(line.time));
                } else {
                    LrcUtil.shiftLine(line, 10);
                }
                refreshTime(index);
            }
        });

        bindNudge(row.findViewById(R.id.btn_time_down), new Runnable() {
            @Override
            public void run() {
                if (!line.hasTime()) return;
                LrcUtil.shiftLine(line, -10);
                refreshTime(index);
            }
        });

        row.findViewById(R.id.btn_row_stamp).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (uri == null) {
                    toast("没有音频，先微调时间");
                    return;
                }
                int pos = position();
                if (line.hasTime() && line.hasWords()) {
                    LrcUtil.shiftLine(line, pos - line.time);
                } else {
                    line.time = pos;
                }
                refreshTime(index);
                toast("第 " + (index + 1) + " 句记在 " + LrcUtil.formatTime(line.time));
            }
        });

        row.findViewById(R.id.btn_row_play).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!prepared) {
                    toast("音频还没准备好");
                    return;
                }
                player.seekTo((int) (line.hasTime() ? line.time : 0));
                player.start();
                playing = true;
                playBtn.setText("❚❚");
            }
        });

        rowViews.add(row);
        rowTimes.add(time);
        lineList.addView(row);
    }

    /** 点这句改字：不再用行内输入框，避免输入框抢走上下滑的手势。 */
    private void editLine(final int index) {
        final LrcUtil.Line line = lines.get(index);
        final EditText input = new EditText(this);
        input.setText(line.text);
        input.setSelection(input.getText().length());
        input.setTextSize(15);
        input.setMinLines(2);
        input.setMaxLines(6);
        input.setGravity(android.view.Gravity.START | android.view.Gravity.TOP);
        int pad = (int) (getResources().getDisplayMetrics().density * 18);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));
        new android.app.AlertDialog.Builder(this)
                .setTitle("第 " + (index + 1) + " 句")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        String now = input.getText().toString().trim();
                        if (now.equals(line.text)) return;
                        if (line.hasWords()) {
                            line.words.clear();
                            if (!warnedWords) {
                                warnedWords = true;
                                toast("改了这一句的文字，它的逐字时间就清掉了");
                            }
                        }
                        line.text = now;
                        refreshText(index);
                    }
                })
                .show();
    }

    private void refreshText(int index) {
        if (index < 0 || index >= rowViews.size()) return;
        TextView tv = (TextView) rowViews.get(index).findViewById(R.id.row_text);
        tv.setText(lines.get(index).text);
    }

    private void refreshTime(int index) {
        LrcUtil.Line line = lines.get(index);
        rowTimes.get(index).setText(line.hasTime() ? LrcUtil.formatTime(line.time) : "--:--.--");
        refreshHeader();
    }

    private void refreshHeader() {
        if (songTitle == null) return;
        String base = displayName.isEmpty() ? "未命名" : Util.baseName(displayName);
        int wordLines = 0;
        for (LrcUtil.Line l : lines) if (l.hasWords()) wordLines++;
        if (wordLines > 0) base = base + " · 逐字 " + wordLines + "/" + lines.size() + " 句";
        songTitle.setText(base);
    }

    /** 点一下微调 10ms，按住连续微调。 */
    private void bindNudge(View v, final Runnable action) {
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                action.run();
            }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View x) {
                stopRepeat();
                repeatTask = new Runnable() {
                    @Override
                    public void run() {
                        action.run();
                        ui.postDelayed(this, 80);
                    }
                };
                ui.postDelayed(repeatTask, 320);
                return true;
            }
        });
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View x, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    stopRepeat();
                }
                return false;
            }
        });
    }

    private void stopRepeat() {
        if (repeatTask != null) {
            ui.removeCallbacks(repeatTask);
            repeatTask = null;
        }
    }

    private void applyBack() {
        Intent data = new Intent();
        data.putExtra(EXTRA_RESULT, LrcUtil.buildLines(lines));
        setResult(RESULT_OK, data);
        finish();
    }

    // ---------------------------------------------------------------- 播放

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
                    timeTotal.setText(LrcUtil.shortTime(mp.getDuration()));
                }
            });
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    playing = false;
                    playBtn.setText("▶");
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    prepared = false;
                    toast("这个文件放不出来，仍然可以手动改时间");
                    return true;
                }
            });
            player.prepareAsync();
        } catch (Exception e) {
            prepared = false;
        }
    }

    private void releasePlayer() {
        prepared = false;
        playing = false;
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }

    private void togglePlay() {
        if (!prepared) {
            toast(uri == null ? "没有音频文件" : "正在准备播放…");
            return;
        }
        try {
            if (player.isPlaying()) {
                player.pause();
                playing = false;
                playBtn.setText("▶");
            } else {
                player.start();
                playing = true;
                playBtn.setText("❚❚");
            }
        } catch (Exception e) {
            toast("播放失败");
        }
    }

    private void seekBy(int delta) {
        if (!prepared) return;
        int target = Math.max(0, Math.min(player.getDuration(), player.getCurrentPosition() + delta));
        player.seekTo(target);
        timeCur.setText(LrcUtil.shortTime(target));
        updateHighlight(target);
    }

    private int position() {
        if (prepared) {
            try {
                return player.getCurrentPosition();
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (prepared) {
                try {
                    int pos = player.getCurrentPosition();
                    int dur = player.getDuration();
                    if (dur > 0) seek.setProgress((int) (pos * 1000L / dur));
                    timeCur.setText(LrcUtil.shortTime(pos));
                    updateHighlight(pos);
                } catch (Exception ignored) {
                }
            }
            ui.postDelayed(this, 250);
        }
    };

    private void updateHighlight(int pos) {
        int found = -1;
        long best = -1;
        for (int i = 0; i < lines.size(); i++) {
            LrcUtil.Line l = lines.get(i);
            if (l.hasTime() && l.time <= pos && l.time >= best) {
                best = l.time;
                found = i;
            }
        }
        if (found == currentRow) return;
        if (currentRow >= 0 && currentRow < rowViews.size()) {
            rowViews.get(currentRow).setBackgroundColor(Color.TRANSPARENT);
        }
        currentRow = found;
        if (found >= 0 && found < rowViews.size()) {
            rowViews.get(found).setBackgroundResource(R.drawable.bg_line_current);
            if (follow) scrollToRow(found);
        }
    }

    private void scrollToRow(int index) {
        if (index < 0 || index >= rowViews.size()) return;
        if (SystemClock.uptimeMillis() < holdUntil) return;
        final View row = rowViews.get(index);
        scroll.post(new Runnable() {
            @Override
            public void run() {
                int y = row.getTop() - (scroll.getHeight() - row.getHeight()) / 2;
                scroll.smoothScrollTo(0, Math.max(0, y));
            }
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null && playing) {
            try {
                player.pause();
                playing = false;
                playBtn.setText("▶");
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        releasePlayer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
    }

}