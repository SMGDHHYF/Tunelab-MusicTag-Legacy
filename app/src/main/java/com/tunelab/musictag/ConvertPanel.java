package com.tunelab.musictag;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * MP4 / M4A / AAC → FLAC 转换面板，内嵌在主页「文件转换」页签里。
 * 选文件、权限申请由宿主 Activity 转发回来。
 */
final class ConvertPanel {

    static final int REQ_PICK = 51;
    static final int REQ_WRITE = 52;

    private final Activity act;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable openEditor;

    private final TextView srcName, srcInfo, status, result, btnStart, btnOpen;
    private final ProgressBar bar;

    private Uri src;
    private File outFile;
    private boolean working = false;
    private boolean srcAac = false;
    private AtomicBoolean cancel;

    ConvertPanel(Activity act, View root, Runnable openEditor) {
        this.act = act;
        this.openEditor = openEditor;

        srcName = (TextView) root.findViewById(R.id.src_name);
        srcInfo = (TextView) root.findViewById(R.id.src_info);
        status = (TextView) root.findViewById(R.id.conv_status);
        result = (TextView) root.findViewById(R.id.conv_result);
        bar = (ProgressBar) root.findViewById(R.id.conv_progress);
        btnStart = (TextView) root.findViewById(R.id.btn_start);
        btnOpen = (TextView) root.findViewById(R.id.btn_open);

        root.findViewById(R.id.btn_pick).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick();
            }
        });
        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (working) {
                    if (cancel != null) cancel.set(true);
                    return;
                }
                if (src == null) {
                    toast("先选一个文件");
                    return;
                }
                if (!srcAac) {
                    toast("这个文件不是 AAC 编码，不能转 FLAC");
                    return;
                }
                start();
            }
        });
        btnOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (outFile == null || !outFile.exists()) return;
                if (openEditor != null) openEditor.run();
            }
        });
    }

    /** 外部直接带入一个待转换文件（歌曲页点到 m4a/mp4 时）。 */
    void setSource(Uri u) {
        if (u != null) setSourceInternal(u);
    }

    File getOutFile() {
        return outFile;
    }

    void onPickResult(Uri u) {
        if (u != null) setSourceInternal(u);
    }

    /** 写入权限拿到后由宿主回调。 */
    void onPermissionGranted() {
        doStart();
    }

    private void pick() {
        if (working) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"audio/*", "video/mp4", "application/mp4"});
        try {
            act.startActivityForResult(Intent.createChooser(i, "选择 MP4 / M4A"), REQ_PICK);
        } catch (Exception e) {
            toast("这个系统打不开文件选择");
        }
    }

    private void setSourceInternal(final Uri u) {
        src = u;
        outFile = null;
        srcAac = false;
        btnOpen.setVisibility(View.GONE);
        result.setVisibility(View.GONE);
        bar.setProgress(0);
        status.setText("正在读文件信息…");
        String name = Util.queryName(act, u);
        srcName.setText(name);
        srcInfo.setText("");

        new Thread(new Runnable() {
            @Override
            public void run() {
                final Mp4ToFlac.Info info = Mp4ToFlac.probe(act, u);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (info == null) {
                            srcInfo.setText("读不出音频信息——这个文件可能不是 AAC 音频，或者已经损坏");
                            status.setText("等待开始");
                            return;
                        }
                        srcAac = info.aac;
                        StringBuilder sb = new StringBuilder();
                        sb.append(info.sampleRate / 1000f).append(" kHz");
                        if (info.sampleRate % 1000 != 0) {
                            sb.setLength(0);
                            sb.append(info.sampleRate).append(" Hz");
                        }
                        sb.append(" · ").append(info.channels).append(" 声道");
                        if (info.durationMs > 0) {
                            long sec = info.durationMs / 1000;
                            sb.append(" · ").append(sec / 60).append(":").append(String.format("%02d", sec % 60));
                        }
                        if (!info.title.isEmpty() || !info.artist.isEmpty()) {
                            sb.append("\n标签：").append(info.title);
                            if (!info.artist.isEmpty()) sb.append(" — ").append(info.artist);
                        }
                        srcInfo.setText(sb.toString());
                        if (srcAac) {
                            status.setText("可以开始转换");
                        } else {
                            status.setText("不支持：" + Mp4ToFlac.friendlyCodec(info.codec)
                                    + "，只能转 AAC 编码的 m4a/mp4/aac");
                        }
                    }
                });
            }
        }).start();
    }

    private void start() {
        if (android.os.Build.VERSION.SDK_INT >= 23 && android.os.Build.VERSION.SDK_INT < 29) {
            if (act.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                act.requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        REQ_WRITE);
                return;
            }
        }
        doStart();
    }

    private void doStart() {
        working = true;
        cancel = new AtomicBoolean(false);
        btnStart.setText("取消");
        btnOpen.setVisibility(View.GONE);
        result.setVisibility(View.GONE);
        bar.setProgress(0);
        status.setText("准备中…");

        final Uri source = src;
        new Thread(new Runnable() {
            @Override
            public void run() {
                File out = Mp4ToFlac.targetFor(act, source);
                final String err = Mp4ToFlac.convert(act, source, out,
                        new Mp4ToFlac.Progress() {
                            @Override
                            public void onProgress(final int percent, final String note) {
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!working) return;
                                        bar.setProgress(percent);
                                        status.setText(note);
                                    }
                                });
                            }
                        }, cancel);

                final File f = out;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        working = false;
                        btnStart.setText("开始转换");
                        if (err == null) {
                            outFile = f;
                            bar.setProgress(100);
                            status.setText("转换完成 · " + Util.humanSize(f.length()));
                            result.setText("已保存到：\n" + f.getAbsolutePath());
                            result.setVisibility(View.VISIBLE);
                            btnOpen.setVisibility(View.VISIBLE);
                        } else if ("已取消".equals(err)) {
                            status.setText("已取消，没有留下残文件");
                            bar.setProgress(0);
                        } else {
                            status.setText(err);
                            bar.setProgress(0);
                        }
                    }
                });
            }
        }).start();
    }

    void onDestroy() {
        if (cancel != null) cancel.set(true);
        ui.removeCallbacksAndMessages(null);
    }

    private void toast(String s) {
        Toast.makeText(act, s, Toast.LENGTH_SHORT).show();
    }
}
