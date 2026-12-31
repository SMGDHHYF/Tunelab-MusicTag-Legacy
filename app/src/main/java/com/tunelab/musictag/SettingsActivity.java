package com.tunelab.musictag;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

import com.tunelab.musictag.plugin.AppUpdate;
import com.tunelab.musictag.plugin.PluginStore;

public class SettingsActivity extends Activity {

    private static final int REQ_TREE = 21;
    private static final String KEY_TREE = "music_tree";

    private SharedPreferences prefs;
    private TextView folderValue;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Util.applyTheme(this);
        setContentView(R.layout.activity_settings);
        Util.systemBars(this);
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        folderValue = (TextView) findViewById(R.id.folder_value);
        ((TextView) findViewById(R.id.version_value)).setText("版本 " + versionName());

        findViewById(R.id.row_crash).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCrash();
            }
        });
        paintCrash();

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        findViewById(R.id.row_folder).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try {
                    startActivityForResult(i, REQ_TREE);
                } catch (Exception e) {
                    toast("这个系统不支持选择文件夹");
                }
            }
        });

        findViewById(R.id.row_clear_cache).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MusicLibrary.invalidate();
                DeviceAudio.invalidate();
                toast("已清空缓存，回到歌曲页会重新读取");
            }
        });

        findViewById(R.id.row_clear_recent).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this)
                        .setTitle("清空最近记录？")
                        .setMessage("只会清掉列表，不会删除任何文件。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清空", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                RecentStore.save(SettingsActivity.this, new ArrayList<RecentStore.Item>());
                                toast("已清空");
                            }
                        })
                        .show();
            }
        });

        findViewById(R.id.row_theme).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showThemeDialog();
            }
        });

        findViewById(R.id.row_changelog).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, ChangelogActivity.class));
            }
        });

        ((TextView) findViewById(R.id.changelog_value)).setText(
                Changelog.ENTRIES.length > 1
                        ? "共 " + Changelog.ENTRIES.length + " 个版本 · 当前 " + versionName()
                        : "当前 " + versionName());

        findViewById(R.id.row_plugins).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, PluginsActivity.class));
            }
        });

        final android.widget.Switch skip = (android.widget.Switch) findViewById(R.id.switch_skip_short);
        skip.setChecked(prefs.getBoolean("skip_short", true));
        findViewById(R.id.row_skip_short).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                skip.setChecked(!skip.isChecked());
            }
        });
        skip.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                prefs.edit().putBoolean("skip_short", on).apply();
                DeviceAudio.invalidate();
                MusicLibrary.invalidate();
            }
        });

        findViewById(R.id.row_update).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkUpdate();
            }
        });

        refresh();
    }

    private void checkUpdate() {
        final TextView value = (TextView) findViewById(R.id.update_value);
        value.setText("正在检查…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final AppUpdate.Result r = AppUpdate.check(SettingsActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        value.setText(r.summary());
                        showUpdateDialog(r);
                    }
                });
            }
        }).start();
    }

    private void showUpdateDialog(final AppUpdate.Result r) {
        StringBuilder sb = new StringBuilder();
        sb.append("当前版本 ").append(r.ok ? versionName() : versionName());
        if (!r.tag.isEmpty()) sb.append(" · 上游 ").append(r.tag);
        if (r.error != null && !r.error.isEmpty()) sb.append("\n\n").append(r.error);
        if (!r.notes.isEmpty()) sb.append("\n\n").append(r.notes);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(r.summary())
                .setMessage(sb.toString())
                .setNegativeButton("关闭", null);
        if (r.newer) {
            b.setPositiveButton("打开下载页", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    String url = r.apkUrl.isEmpty() ? r.pageUrl : r.apkUrl;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                    } catch (Exception e) {
                        toast("没有可用的浏览器");
                    }
                }
            });
        }
        b.show();
    }

    private void showThemeDialog() {
        final String[] items = {"跟随系统", "浅色", "深色"};
        new AlertDialog.Builder(this)
                .setTitle("主题")
                .setSingleChoiceItems(items, Util.themeMode(this), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        if (Util.themeMode(SettingsActivity.this) == which) return;
                        Util.prefs(SettingsActivity.this).edit().putInt("theme_mode", which).apply();
                        recreate();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String themeLabel(int mode) {
        if (mode == Util.THEME_LIGHT) return "浅色";
        if (mode == Util.THEME_DARK) return "深色";
        return "跟随系统";
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.0.0_261211";
        }
    }

    private void refresh() {
        ((TextView) findViewById(R.id.theme_value)).setText(themeLabel(Util.themeMode(this)));
        try {
            int n = PluginStore.list(this).size();
            ((TextView) findViewById(R.id.plugin_value)).setText(
                    n == 0 ? "未安装" : "已安装 " + n + " 个");
        } catch (Throwable ignored) {
        }
        String tree = prefs.getString(KEY_TREE, "");
        if (tree.isEmpty()) {
            folderValue.setText("未选择");
            return;
        }
        try {
            String last = Uri.decode(Uri.parse(tree).getLastPathSegment());
            int c = last.indexOf(':');
            folderValue.setText(c >= 0 ? last.substring(c + 1) : last);
        } catch (Exception e) {
            folderValue.setText(tree);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_TREE && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(u,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            prefs.edit().putString(KEY_TREE, u.toString()).apply();
            MusicLibrary.invalidate();
            refresh();
            toast("已设为音乐库");
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
    }


    private void paintCrash() {
        TextView value = (TextView) findViewById(R.id.crash_value);
        if (value == null) return;
        String log = Crash.read(this);
        value.setText(log.isEmpty() ? "没有记录" : "有记录，点开可以复制给我");
    }

    private void showCrash() {
        final String log = Crash.read(this);
        String head = "系统 Android " + android.os.Build.VERSION.RELEASE
                + "（API " + android.os.Build.VERSION.SDK_INT + "）"

                + "\n" + (log.isEmpty() ? "\n还没有崩溃记录" : "\n———— 上次崩溃 ————\n");
        TextView tv = new TextView(this);
        tv.setText("如果出现崩溃以及 bug 问题，请及时反馈，QQ 群：1138480041\n\n" + head + log);
        tv.setTextSize(11);
        tv.setTextIsSelectable(true);
        tv.setTextColor(getResources().getColor(R.color.text_primary));
        int pad = (int) (getResources().getDisplayMetrics().density * 16);
        tv.setPadding(pad, pad, pad, pad);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("上次崩溃")
                .setView(sv)
                .setPositiveButton("复制", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(
                                android.content.ClipData.newPlainText("crash", log));
                        Toast.makeText(SettingsActivity.this, "已复制", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("清空", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        Crash.clear(SettingsActivity.this);
                        paintCrash();
                    }
                })
                .setNeutralButton("关闭", null)
                .show();
    }

}