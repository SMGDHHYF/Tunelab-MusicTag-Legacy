package com.tunelab.musictag.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 插件清单（manifest.json）。
 *
 * 形制参考 Lyrico-Plugins：一个插件是一个目录，至少包含 manifest.json 与入口脚本。
 * 字段保持宽松——缺字段不报错，取默认值，插件写错不该让主程序崩。
 */
public final class PluginManifest {

    public final String id;
    public final String name;
    public final int versionCode;
    public final String versionName;
    public final String author;
    public final String description;
    public final int apiVersion;
    public final int minHostApiVersion;
    public final String entry;
    public final String icon;
    public final List<String> includeDirs;
    public final List<String> capabilities;
    public final String updateUrl;
    public final File dir;

    private PluginManifest(JSONObject o, File dir) {
        this.dir = dir;
        this.id = str(o, "id");
        this.name = str(o, "name");
        this.versionCode = o.optInt("versionCode", 1);
        this.versionName = str(o, "versionName");
        this.author = str(o, "author");
        this.apiVersion = o.optInt("apiVersion", 1);
        this.minHostApiVersion = o.optInt("minHostApiVersion", 1);
        this.entry = str(o, "entry").isEmpty() ? "source.js" : str(o, "entry");
        this.icon = str(o, "icon");
        this.updateUrl = str(o, "updateUrl");

        List<String> dirs = new ArrayList<>();
        JSONArray a = o.optJSONArray("includeDirs");
        if (a != null) for (int i = 0; i < a.length(); i++) dirs.add(a.optString(i, ""));
        this.includeDirs = Collections.unmodifiableList(dirs);

        List<String> caps = new ArrayList<>();
        JSONArray c = o.optJSONArray("capabilities");
        if (c != null) for (int i = 0; i < c.length(); i++) caps.add(c.optString(i, ""));
        this.capabilities = Collections.unmodifiableList(caps);

        this.description = resolveText(str(o, "description"), o, dir);
    }

    /** 文案支持 "@key" 形式，从 i18n 的 zh-Hans（缺则 en）资源里取。 */
    private static String resolveText(String raw, JSONObject o, File dir) {
        if (raw == null || !raw.startsWith("@")) return raw == null ? "" : raw;
        String key = raw.substring(1);
        JSONObject i18n = o.optJSONObject("i18n");
        if (i18n == null) return key;
        JSONObject res = i18n.optJSONObject("resources");
        if (res == null) return key;
        String[] prefer = {"zh-Hans", "zh-CN", "en"};
        for (String loc : prefer) {
            String path = res.optString(loc, "");
            if (path.isEmpty()) continue;
            JSONObject dict = readJson(new File(dir, path));
            if (dict == null) continue;
            String v = JPath.str(dict, "$." + key);
            if (!v.isEmpty()) return v;
        }
        return key;
    }

    private static JSONObject readJson(File f) {
        try {
            if (!f.isFile()) return null;
            return new JSONObject(readText(f));
        } catch (Throwable t) {
            return null;
        }
    }

    static String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), Charset.forName("UTF-8"));
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
    }

    private static String str(JSONObject o, String k) {
        String v = o.optString(k, "");
        return v == null ? "" : v;
    }

    /** 解析目录下的 manifest.json；失败返回 null。 */
    public static PluginManifest parse(File dir) {
        try {
            File f = new File(dir, "manifest.json");
            if (!f.isFile()) return null;
            PluginManifest m = new PluginManifest(new JSONObject(readText(f)), dir);
            if (m.id.isEmpty() || m.name.isEmpty()) return null;
            return m;
        } catch (Throwable t) {
            return null;
        }
    }

    public boolean has(String capability) {
        return capabilities.contains(capability);
    }

    public String label() {
        return name + (versionName.isEmpty() ? "" : " " + versionName);
    }
}
