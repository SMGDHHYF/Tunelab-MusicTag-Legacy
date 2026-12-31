package com.tunelab.musictag.plugin;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 插件的安装、列表、启用状态与脚本拼装。
 *
 * 存放位置：{@code files/plugins/<plugin-id>/}。安装时先解到临时目录，校验通过再换名，
 * 避免半个插件留在盘上。zip 条目做了路径逃逸检查。
 */
public final class PluginStore {

    private static final String PREFS = "plugins";

    private PluginStore() { }

    public static File root(Context ctx) {
        File f = new File(ctx.getFilesDir(), "plugins");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    public static List<PluginManifest> list(Context ctx) {
        List<PluginManifest> out = new ArrayList<>();
        File[] dirs = root(ctx).listFiles();
        if (dirs == null) return out;
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            PluginManifest m = PluginManifest.parse(d);
            if (m != null) out.add(m);
        }
        Collections.sort(out, new Comparator<PluginManifest>() {
            @Override
            public int compare(PluginManifest a, PluginManifest b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    public static PluginManifest find(Context ctx, String id) {
        for (PluginManifest m : list(ctx)) if (m.id.equals(id)) return m;
        return null;
    }

    public static boolean enabled(Context ctx, String id) {
        return prefs(ctx).getBoolean("on_" + id, true);
    }

    public static void setEnabled(Context ctx, String id, boolean on) {
        prefs(ctx).edit().putBoolean("on_" + id, on).apply();
    }

    public static String config(Context ctx, String pluginId) {
        return prefs(ctx).getString("cfg_" + pluginId, "{}");
    }

    public static void setConfig(Context ctx, String pluginId, String json) {
        prefs(ctx).edit().putString("cfg_" + pluginId, json).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 删除整个插件目录。 */
    public static void delete(Context ctx, String id) {
        File d = new File(root(ctx), id);
        deleteTree(d);
        prefs(ctx).edit().remove("on_" + id).remove("cfg_" + id).apply();
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        f.delete();
    }

    /**
     * 安装一个 zip（单插件包或多插件包）。
     *
     * @return 成功安装的插件列表
     */
    public static List<PluginManifest> installZip(Context ctx, InputStream raw) throws IOException {
        File tmp = new File(ctx.getCacheDir(), "plugin_import_" + System.currentTimeMillis());
        if (!tmp.mkdirs()) throw new IOException("无法创建临时目录");
        try {
            unzip(raw, tmp);
            List<File> found = new ArrayList<>();
            collectManifestDirs(tmp, found);
            List<PluginManifest> done = new ArrayList<>();
            for (File d : found) {
                PluginManifest m = PluginManifest.parse(d);
                if (m == null) continue;
                installDir(ctx, d);
                PluginManifest installed = find(ctx, m.id);
                if (installed != null) done.add(installed);
            }
            return done;
        } finally {
            deleteTree(tmp);
        }
    }

    /** 从任意目录安装（把目录整体拷进插件根）。 */
    public static PluginManifest installDir(Context ctx, File src) throws IOException {
        PluginManifest m = PluginManifest.parse(src);
        if (m == null) throw new IOException("manifest.json 缺失或 id/name 为空");
        if (m.id.contains("/") || m.id.contains("..")) throw new IOException("插件 id 非法");
        File target = new File(root(ctx), m.id);
        if (target.exists()) deleteTree(target);
        copyTree(src, target);
        prefs(ctx).edit().putBoolean("on_" + m.id, true).apply();
        return PluginManifest.parse(target);
    }

    private static void collectManifestDirs(File dir, List<File> out) {
        if (new File(dir, "manifest.json").isFile()) {
            out.add(dir);
            return;
        }
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) if (k.isDirectory()) collectManifestDirs(k, out);
    }

    private static void unzip(InputStream in, File dest) throws IOException {
        ZipInputStream zi = new ZipInputStream(in);
        try {
            ZipEntry e;
            byte[] buf = new byte[8192];
            int guard = 0;
            while ((e = zi.getNextEntry()) != null) {
                if (++guard > 4000) throw new IOException("zip 条目过多");
                String name = e.getName();
                if (name.contains("..")) throw new IOException("zip 路径非法");
                File out = new File(dest, name);
                if (!out.getCanonicalPath().startsWith(dest.getCanonicalPath())) {
                    throw new IOException("zip 路径越界");
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                } else {
                    File parent = out.getParentFile();
                    if (parent != null) parent.mkdirs();
                    FileOutputStream fo = new FileOutputStream(out);
                    try {
                        int n;
                        while ((n = zi.read(buf)) > 0) fo.write(buf, 0, n);
                    } finally {
                        try { fo.close(); } catch (Throwable ignored) { }
                    }
                }
                zi.closeEntry();
            }
        } finally {
            try { zi.close(); } catch (Throwable ignored) { }
        }
    }

    private static void copyTree(File src, File dst) throws IOException {
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("无法创建 " + dst.getName());
            File[] kids = src.listFiles();
            if (kids != null) for (File k : kids) copyTree(k, new File(dst, k.getName()));
        } else {
            FileInputStream in = new FileInputStream(src);
            try {
                FileOutputStream out = new FileOutputStream(dst);
                try {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                } finally {
                    try { out.close(); } catch (Throwable ignored) { }
                }
            } finally {
                try { in.close(); } catch (Throwable ignored) { }
            }
        }
    }

    /** 拼装可执行脚本：includeDirs 里的 .js 按文件名排序在前，入口脚本最后。 */
    public static String script(PluginManifest m) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String d : m.includeDirs) {
            File dir = new File(m.dir, d);
            File[] files = dir.listFiles();
            if (files == null) continue;
            List<File> js = new ArrayList<>();
            for (File f : files) if (f.isFile() && f.getName().endsWith(".js")) js.add(f);
            Collections.sort(js, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return a.getName().compareTo(b.getName());
                }
            });
            for (File f : js) {
                sb.append("/* ---- ").append(f.getName()).append(" ---- */\n");
                try {
                    sb.append(PluginManifest.readText(f)).append("\n;\n");
                } catch (Exception e) {
                    throw new IOException("读不了 " + f.getName(), e);
                }
            }
        }
        File entry = new File(m.dir, m.entry);
        if (!entry.isFile()) throw new IOException("入口脚本 " + m.entry + " 不存在");
        try {
            sb.append(PluginManifest.readText(entry));
        } catch (Exception e) {
            throw new IOException("读不了入口脚本 " + m.entry, e);
        }
        return sb.toString();
    }

    /** 读 icon.png 为字节；没有则 null。 */
    public static byte[] icon(PluginManifest m) {
        if (m.icon == null || m.icon.isEmpty()) return null;
        File f = new File(m.dir, m.icon);
        if (!f.isFile()) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toByteArray();
            } finally {
                try { in.close(); } catch (Throwable ignored) { }
            }
        } catch (Throwable t) {
            return null;
        }
    }
}
