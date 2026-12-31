package com.tunelab.musictag;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 最近打开记录（本地 SharedPreferences）。 */
public class RecentStore {

    public static class Item {
        public String uri;
        public String name;
        public int kind; // 0 音频 1 歌词
        public long time;
    }

    private static final String PREF = "recent";
    private static final String KEY = "items";
    private static final int MAX = 8;

    public static List<Item> load(Context c) {
        List<Item> list = new ArrayList<Item>();
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Item it = new Item();
                it.uri = o.getString("uri");
                it.name = o.optString("name", "");
                it.kind = o.optInt("kind", 0);
                it.time = o.optLong("time", 0);
                list.add(it);
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static void add(Context c, String uri, String name, int kind) {
        List<Item> list = load(c);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).uri.equals(uri)) list.remove(i);
        }
        Item it = new Item();
        it.uri = uri;
        it.name = name;
        it.kind = kind;
        it.time = System.currentTimeMillis();
        list.add(0, it);
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(c, list);
    }

    public static void save(Context c, List<Item> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : list) {
                JSONObject o = new JSONObject();
                o.put("uri", it.uri);
                o.put("name", it.name);
                o.put("kind", it.kind);
                o.put("time", it.time);
                arr.put(o);
            }
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }
}