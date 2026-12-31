package com.tunelab.musictag;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.tunelab.musictag.plugin.PluginManifest;
import com.tunelab.musictag.plugin.PluginStore;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * 插件管理（View 版）：导入 ZIP、在线订阅、启用停用、卸载。
 *
 * 与主线共用 plugin 包里的同一套核心代码，只是界面用原生控件。
 */
public class PluginsActivity extends Activity {

    private static final int REQ_ZIP = 51;

    private LinearLayout listBox;
    private TextView status;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private float d;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Util.applyTheme(this);
        d = getResources().getDisplayMetrics().density;
        buildUi();
        reload();
    }

    private int dp(float v) {
        return (int) (v * d + 0.5f);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(10));

        // 顶栏：返回 + 标题
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹ 返回");
        back.setTextSize(15);
        back.setPadding(0, dp(6), dp(12), dp(6));
        back.setTextColor(getResources().getColor(R.color.text_primary));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        TextView title = new TextView(this);
        title.setText("插件");
        title.setTextSize(19);
        title.setTextColor(getResources().getColor(R.color.text_primary));
        bar.addView(back);
        bar.addView(title);
        root.addView(bar);

        TextView hint = new TextView(this);
        hint.setText("插件给音笺补上在线找标签、歌词、封面的能力。本体不含任何平台接口，装什么由你决定。");
        hint.setTextSize(11);
        hint.setTextColor(getResources().getColor(R.color.text_secondary));
        hint.setPadding(0, dp(8), 0, dp(10));
        root.addView(hint);

        Button importBtn = new Button(this);
        importBtn.setText("导入 ZIP 插件包");
        importBtn.setAllCaps(false);
        importBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickZip(); }
        });
        root.addView(importBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button subBtn = new Button(this);
        subBtn.setText("在线订阅（catalog.json 链接）");
        subBtn.setAllCaps(false);
        subBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { askUrl(); }
        });
        root.addView(subBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        status = new TextView(this);
        status.setTextSize(11);
        status.setTextColor(getResources().getColor(R.color.text_secondary));
        status.setPadding(0, dp(8), 0, dp(6));
        root.addView(status);

        ScrollView sv = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listBox, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private void reload() {
        listBox.removeAllViews();
        List<PluginManifest> list = PluginStore.list(this);
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有装插件。\n\n在插件库下载 ZIP 后点上面的「导入 ZIP 插件包」；"
                    + "也可以点「在线订阅」，粘贴 catalog.json 订阅链接。\n\n"
                    + "github.com/SMGDHHYF/Tunelab-MusicTag-Plugins");
            empty.setTextSize(12);
            empty.setTextColor(getResources().getColor(R.color.text_secondary));
            empty.setPadding(0, dp(10), 0, 0);
            listBox.addView(empty);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            final PluginManifest m = list.get(i);
            listBox.addView(makeRow(m));
        }
    }

    private View makeRow(final PluginManifest m) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView name = new TextView(this);
        name.setText(m.name);
        name.setTextSize(14);
        name.setTextColor(getResources().getColor(R.color.text_primary));
        textCol.addView(name);

        TextView sub = new TextView(this);
        StringBuilder sb = new StringBuilder();
        if (!m.versionName.isEmpty()) sb.append("v").append(m.versionName);
        if (!m.capabilities.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            for (int i = 0; i < m.capabilities.size(); i++) {
                String c = m.capabilities.get(i);
                if (i > 0) sb.append("/");
                sb.append("searchSongs".equals(c) ? "标签"
                        : "getLyrics".equals(c) ? "歌词"
                        : "searchCovers".equals(c) ? "封面" : c);
            }
        }
        if (!m.description.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(m.description);
        }
        sub.setText(sb.length() == 0 ? "无说明" : sb.toString());
        sub.setTextSize(11);
        sub.setTextColor(getResources().getColor(R.color.text_secondary));
        textCol.addView(sub);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(textCol, lp);

        final Switch sw = new Switch(this);
        sw.setChecked(PluginStore.enabled(this, m.id));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                PluginStore.setEnabled(PluginsActivity.this, m.id, on);
            }
        });
        row.addView(sw);

        Button del = new Button(this);
        del.setText("卸载");
        del.setAllCaps(false);
        del.setTextSize(12);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(PluginsActivity.this)
                        .setTitle("卸载 " + m.name + "？")
                        .setMessage("只删插件目录与它的配置，歌曲文件不受影响。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("卸载", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dlg, int w) {
                                PluginStore.delete(PluginsActivity.this, m.id);
                                toast("已卸载");
                                reload();
                            }
                        })
                        .show();
            }
        });
        row.addView(del);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        View line = new View(this);
        line.setBackgroundColor(getResources().getColor(R.color.divider));
        wrap.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f))));
        return wrap;
    }

    private void pickZip() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_ZIP);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ZIP || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        status.setText("正在导入…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) {
                        msg = "打不开这个文件";
                    } else {
                        List<PluginManifest> list = PluginStore.installZip(PluginsActivity.this, in);
                        in.close();
                        if (list.isEmpty()) {
                            msg = "没有找到可用的插件（manifest.json 缺失或 id/name 为空）";
                        } else {
                            StringBuilder sb = new StringBuilder("已安装 " + list.size() + " 个插件：");
                            for (int i = 0; i < list.size(); i++) {
                                if (i > 0) sb.append("、");
                                sb.append(list.get(i).name);
                            }
                            msg = sb.toString();
                        }
                    }
                } catch (Throwable t) {
                    msg = "导入失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                }
                final String m = msg;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        status.setText("");
                        toast(m);
                        reload();
                    }
                });
            }
        }).start();
    }

    private void askUrl() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://…/catalog.json");
        int pad = dp(14);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle("在线订阅")
                .setMessage("粘贴插件包的 ZIP 直链，或 catalog.json 订阅链接（会装上里面列出的全部插件）。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("安装", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int w) {
                        installUrl(input.getText().toString().trim());
                    }
                })
                .show();
    }

    private void installUrl(final String url) {
        if (url.isEmpty()) return;
        if (!url.startsWith("http")) {
            toast("链接要以 http(s):// 开头");
            return;
        }
        status.setText("正在下载…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    byte[] bytes = download(url);
                    // zip 以 PK 开头；其余当 catalog.json 处理
                    if (bytes.length > 2 && bytes[0] == 'P' && bytes[1] == 'K') {
                        List<PluginManifest> list = PluginStore.installZip(
                                PluginsActivity.this, new java.io.ByteArrayInputStream(bytes));
                        if (list.isEmpty()) msg = "包里没有可用的插件";
                        else {
                            StringBuilder sb = new StringBuilder("已安装 " + list.size() + " 个插件：");
                            for (int i = 0; i < list.size(); i++) {
                                if (i > 0) sb.append("、");
                                sb.append(list.get(i).name);
                            }
                            msg = sb.toString();
                        }
                    } else {
                        msg = installCatalog(new String(bytes, "UTF-8"));
                    }
                } catch (Throwable t) {
                    msg = "安装失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                }
                final String m = msg;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        status.setText("");
                        toast(m);
                        reload();
                    }
                });
            }
        }).start();
    }

    /** 解析订阅索引 catalog.json：逐个下载 zip 安装，最后汇总一句结果。 */
    private String installCatalog(String text) {
        StringBuilder ok = new StringBuilder();
        StringBuilder bad = new StringBuilder();
        int okCount = 0;
        try {
            org.json.JSONObject root = new org.json.JSONObject(text);
            org.json.JSONArray arr = root.optJSONArray("plugins");
            if (arr == null) return "这个 JSON 里没有 plugins 字段";
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                String name = item.optString("name", item.optString("id", "未知"));
                String zip = item.optString("zip", "");
                if (zip.isEmpty()) {
                    if (bad.length() > 0) bad.append("、");
                    bad.append(name);
                    continue;
                }
                try {
                    byte[] bytes = download(zip);
                    List<PluginManifest> list = PluginStore.installZip(PluginsActivity.this,
                            new java.io.ByteArrayInputStream(bytes));
                    if (list.isEmpty()) {
                        if (bad.length() > 0) bad.append("、");
                        bad.append(name);
                    } else {
                        for (int k = 0; k < list.size(); k++) {
                            if (okCount > 0) ok.append("、");
                            ok.append(list.get(k).name);
                            okCount++;
                        }
                    }
                } catch (Throwable t) {
                    if (bad.length() > 0) bad.append("、");
                    bad.append(name);
                }
            }
        } catch (Throwable t) {
            return "订阅内容解析失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        }
        StringBuilder sb = new StringBuilder();
        if (okCount > 0) sb.append("已安装 ").append(okCount).append(" 个插件：").append(ok);
        if (bad.length() > 0) {
            if (sb.length() > 0) sb.append("；");
            sb.append("失败：").append(bad);
        }
        if (sb.length() == 0) sb.append("订阅里没有可安装的插件");
        return sb.toString();
    }

    private byte[] download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "TunelabMusicTag");
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
            InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 12 * 1024 * 1024) throw new IllegalStateException("文件过大");
                bo.write(buf, 0, n);
            }
            in.close();
            return bo.toByteArray();
        } finally {
            c.disconnect();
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

    @SuppressWarnings("unused")
    private void tint(TextView v, int color) {
        v.setTextColor(color);
    }

    @SuppressWarnings("unused")
    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }

    @SuppressWarnings("unused")
    private int alpha(int c, int a) {
        return Color.argb(a, Color.red(c), Color.green(c), Color.blue(c));
    }
}
