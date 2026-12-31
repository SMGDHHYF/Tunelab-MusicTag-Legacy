package com.tunelab.musictag;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;

public class LyricActivity extends Activity {

    private static final int REQ_SAVE_AS = 31;
    private static final int REQ_PICK_AUDIO = 32;
    private static final int REQ_COPY_AUDIO = 33;
    private static final int REQ_TIMELINE = 34;

    private Uri uri;
    private String name = "新建歌词.lrc";
    private EditText et;
    private TextView tip, titleText;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private byte[] pendingAudio;
    private String pendingLyrics;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Util.applyTheme(this);
        setContentView(R.layout.activity_lyric);
        Util.systemBars(this);

        et = findViewById(R.id.et_lyrics);
        tip = findViewById(R.id.tip);
        titleText = findViewById(R.id.title_text);

        uri = getIntent().getData();
        String n = getIntent().getStringExtra("name");
        if (n != null && !n.isEmpty()) name = n;

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.btn_shift_minus).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shift(-500);
            }
        });
        findViewById(R.id.btn_shift_plus).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shift(500);
            }
        });
        findViewById(R.id.btn_tidy).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                et.setText(LrcUtil.tidy(et.getText().toString()));
                toast("已整理");
            }
        });
        findViewById(R.id.btn_save).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
        findViewById(R.id.btn_embed).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickAudioForEmbed();
            }
        });
        findViewById(R.id.btn_save_as).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAs();
            }
        });
        findViewById(R.id.btn_timeline).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openTimeline();
            }
        });

        et.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateTip();
            }
        });

        titleText.setText(name);
        if (uri != null) load();
        else updateTip();
    }

    private void updateTip() {
        String text = et.getText().toString();
        int n = LrcUtil.countTimestamps(text);
        int lines = text.isEmpty() ? 0 : text.split("\n", -1).length;
        tip.setText(n + " 行时间轴 · 共 " + lines + " 行");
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

    private void load() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    InputStream in = openReadable(uri);
                    if (in == null) throw new Exception("no stream");
                    final byte[] raw = Util.readAll(in);
                    in.close();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            et.setText(Util.decodeText(raw));
                            updateTip();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("读取失败");
                        }
                    });
                }
            }
        }).start();
    }

    private void shift(int deltaMs) {
        String text = et.getText().toString();
        if (LrcUtil.countTimestamps(text) == 0) {
            toast("还没有时间标签可以调整");
            return;
        }
        et.setText(LrcUtil.offsetAll(text, deltaMs));
        updateTip();
        toast(deltaMs > 0 ? "已整体延后 0.5 秒" : "已整体提前 0.5 秒");
    }

    private void save() {
        if (uri == null) {
            saveAs();
            return;
        }
        if (isAudioName(name)) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("这是音频文件")
                    .setMessage("当前版本可把歌词写进 MP3 / FLAC / M4A，其余音频格式不能用歌词方式直接保存。\n\n可以另存一份 .lrc 歌词文件。")
                    .setPositiveButton("另存为", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int w) {
                            saveAs();
                        }
                    })
                    .setNegativeButton("知道了", null)
                    .show();
            return;
        }
        final String text = et.getText().toString();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                try {
                    OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                    if (os == null) throw new java.io.IOException("no stream");
                    os.write(text.getBytes("UTF-8"));
                    os.flush();
                    os.close();
                } catch (Throwable e) {
                    err = e.getClass().getSimpleName();
                }
                final String e2 = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (e2 == null && uri != null) {
                            RecentStore.add(LyricActivity.this, uri.toString(), name, 1);
                        }
                        toast(e2 == null ? "已保存" : "保存失败：" + e2 + "，试试另存为");
                    }
                });
            }
        }).start();
    }

    private void saveAs() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        String fileName = name.toLowerCase().endsWith(".lrc") ? name : Util.baseName(name) + ".lrc";
        i.putExtra(Intent.EXTRA_TITLE, fileName);
        try {
            startActivityForResult(i, REQ_SAVE_AS);
        } catch (Exception e) {
            toast("无法打开保存对话框");
        }
    }

    private void openTimeline() {
        Intent i = new Intent(this, TimelineActivity.class);
        if (uri != null) i.setData(uri);
        i.putExtra("name", name);
        i.putExtra(TimelineActivity.EXTRA_LYRICS, et.getText().toString());
        try {
            startActivityForResult(i, REQ_TIMELINE);
        } catch (Exception e) {
            toast("打不开时间轴编辑器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_TIMELINE) {
            if (resultCode == RESULT_OK && data != null) {
                String lyr = data.getStringExtra(TimelineActivity.EXTRA_RESULT);
                if (lyr != null) {
                    et.setText(LrcUtil.tidy(lyr));
                    et.setSelection(et.getText().length());
                    updateTip();
                    toast("时间轴已带回，记得保存");
                }
            }
            return;
        }
        if (requestCode == REQ_PICK_AUDIO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                embedInto(data.getData(), et.getText().toString().trim());
            }
            return;
        }
        if (requestCode == REQ_COPY_AUDIO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                writeCopy(data.getData());
            }
            return;
        }
        if (requestCode != REQ_SAVE_AS || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        final String text = et.getText().toString();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                try {
                    OutputStream os = getContentResolver().openOutputStream(u, "wt");
                    if (os == null) throw new java.io.IOException("no stream");
                    os.write(text.getBytes("UTF-8"));
                    os.flush();
                    os.close();
                } catch (Exception e) {
                    err = e.getClass().getSimpleName();
                }
                final String e2 = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (e2 == null) {
                            uri = u;
                            name = Util.queryName(LyricActivity.this, u);
                            titleText.setText(name);
                            RecentStore.add(LyricActivity.this, u.toString(), name, 1);
                            toast("已保存到 " + name);
                        } else {
                            toast("保存失败：" + e2);
                        }
                    }
                });
            }
        }).start();
    }


    // ------------------------------------------------------------ 写进歌曲标签

    private void pickAudioForEmbed() {
        final String text = et.getText().toString().trim();
        if (text.isEmpty()) {
            toast("还没有歌词内容");
            return;
        }
        if (LrcUtil.countTimestamps(text) == 0) {
            toast("先给歌词打上时间标签再写进歌曲");
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_PICK_AUDIO);
        } catch (Exception e) {
            toast("无法打开文件选择器");
        }
    }

    private void embedInto(final Uri target, final String text) {
        toast("正在写入标签…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                byte[] raw = null;
                try {
                    InputStream in = getContentResolver().openInputStream(target);
                    raw = Util.readAll(in);
                    in.close();
                    byte[] out = TagWriter.withLyrics(raw, text);
                    if (out == null) {
                        err = "只认 MP3 / FLAC / M4A";
                    } else {
                        OutputStream os = null;
                        try {
                            os = getContentResolver().openOutputStream(target, "rwt");
                        } catch (Exception e) {
                            os = null;
                        }
                        if (os == null) throw new java.io.IOException("没有写入权限");
                        os.write(out);
                        os.flush();
                        os.close();
                    }
                } catch (Exception e) {
                    err = e.getClass().getSimpleName();
                }
                final String e2 = err;
                final byte[] kept = raw;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (e2 == null) {
                            toast("已写进这首歌的歌词标签");
                        } else {
                            askCopy(kept, text, e2);
                        }
                    }
                });
            }
        }).start();
    }

    /** 原文件写不进去时，退一步：另存一份带歌词的音频副本。 */
    private void askCopy(final byte[] raw, final String text, String reason) {
        pendingAudio = raw;
        pendingLyrics = text;
        new android.app.AlertDialog.Builder(this)
                .setTitle("写不进原文件")
                .setMessage("系统返回：" + reason + "\n\n可以另存一份带歌词的音频副本，原文件不动。")
                .setNegativeButton("算了", null)
                .setPositiveButton("另存副本", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        copyAudio(text);
                    }
                })
                .show();
    }

    private void copyAudio(String text) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.putExtra(Intent.EXTRA_TITLE, Util.baseName(name) + "（含歌词）" + (name.toLowerCase().endsWith(".flac") ? ".flac" : ".mp3"));
        try {
            startActivityForResult(i, REQ_COPY_AUDIO);
        } catch (Exception e) {
            toast("无法打开保存对话框");
        }
    }


    private void writeCopy(final Uri target) {
        final byte[] src = pendingAudio;
        final String text = pendingLyrics;
        if (src == null) {
            toast("源文件已经读不到了");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                try {
                    byte[] out = TagWriter.withLyrics(src, text);
                    if (out == null) throw new java.io.IOException("format");
                    OutputStream os = getContentResolver().openOutputStream(target, "wt");
                    if (os == null) throw new java.io.IOException("no stream");
                    os.write(out);
                    os.flush();
                    os.close();
                } catch (Exception e) {
                    err = e.getClass().getSimpleName();
                }
                final String e2 = err;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(e2 == null ? "副本已保存" : "保存失败：" + e2);
                    }
                });
            }
        }).start();
    }

    private static boolean isAudioName(String n) {
        if (n == null) return false;
        String s = n.toLowerCase();
        String[] ex = {".mp3", ".flac", ".m4a", ".wav", ".ogg", ".opus", ".ape", ".wma",
                ".aac", ".dsf", ".dff", ".wv", ".mpc", ".tta", ".aif", ".aiff", ".mp4", ".m4b"};
        for (String e : ex) if (s.endsWith(e)) return true;
        return false;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
    }

}