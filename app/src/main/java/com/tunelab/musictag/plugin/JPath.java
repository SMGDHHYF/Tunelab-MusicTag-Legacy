package com.tunelab.musictag.plugin;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 极简 JSON 取值：只需支持声明式插件里用到的写法。
 *
 * <pre>
 * $.recordings            对象成员
 * $.artist-credit[0].name 数组下标（键名可带连字符）
 * $                       整个文档
 * </pre>
 *
 * 取不到时返回 null，不抛异常——插件写错路径不应该让主程序崩。
 */
public final class JPath {

    private JPath() {}

    public static Object get(Object root, String path) {
        if (root == null) return null;
        if (path == null) return null;
        String p = path.trim();
        if (p.isEmpty() || "$".equals(p)) return root;

        Object cur = root;
        int i = 0;
        if (p.charAt(0) == '$') i = 1;
        while (i < p.length()) {
            char c = p.charAt(i);
            if (c == '.') {
                i++;
                StringBuilder sb = new StringBuilder();
                while (i < p.length() && p.charAt(i) != '.' && p.charAt(i) != '[') {
                    sb.append(p.charAt(i));
                    i++;
                }
                String key = sb.toString();
                if (key.isEmpty()) continue;
                if (!(cur instanceof JSONObject)) return null;
                JSONObject o = (JSONObject) cur;
                cur = o.has(key) ? o.opt(key) : null;
                if (cur == null) return null;
            } else if (c == '[') {
                int close = p.indexOf(']', i);
                if (close < 0) return null;
                String idx = p.substring(i + 1, close).trim();
                if (!(cur instanceof JSONArray)) return null;
                int n;
                try {
                    n = Integer.parseInt(idx);
                } catch (Exception e) {
                    return null;
                }
                JSONArray a = (JSONArray) cur;
                if (n < 0 || n >= a.length()) return null;
                cur = a.opt(n);
                if (cur == null) return null;
                i = close + 1;
            } else if (c == ']') {
                i++;
            } else {
                StringBuilder sb = new StringBuilder();
                while (i < p.length() && p.charAt(i) != '.' && p.charAt(i) != '[') {
                    sb.append(p.charAt(i));
                    i++;
                }
                String key = sb.toString();
                if (!(cur instanceof JSONObject)) return null;
                JSONObject o = (JSONObject) cur;
                cur = o.has(key) ? o.opt(key) : null;
                if (cur == null) return null;
            }
        }
        return cur;
    }

    /** 取出来转成字符串；JSONObject.NULL / 缺失 都当空串。 */
    public static String str(Object o) {
        if (o == null || o == JSONObject.NULL) return "";
        if (o instanceof String) return (String) o;
        if (o instanceof Double) {
            double d = (Double) o;
            if (d == Math.rint(d) && !Double.isInfinite(d)) return String.valueOf((long) d);
        }
        return String.valueOf(o);
    }

    /** 直接取路径并转字符串。 */
    public static String str(Object root, String path) {
        return str(get(root, path));
    }
}
