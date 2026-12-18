package com.cxfile.manager;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 路径书签与开屏路径的本地持久化 */
public class BookmarkStore {
    private static final String KEY_BOOKMARKS = "path_bookmarks_v1";
    private static final String KEY_STARTUP = "startup_location_v1";

    public static class Item {
        public String name;
        public Location location;
    }

    public static Location copy(Location l) {
        if (l == null) return null;
        Location c = new Location();
        c.type = l.type;
        c.path = l.path;
        c.serverId = l.serverId;
        c.share = l.share;
        c.netProto = l.netProto;
        return c;
    }

    public static boolean sameLocation(Location a, Location b) {
        if (a == null || b == null) return false;
        if (a.type != b.type || a.netProto != b.netProto) return false;
        if (!eq(a.path, b.path)) return false;
        if (!eq(a.serverId, b.serverId)) return false;
        return eq(a.share, b.share);
    }

    private static boolean eq(String x, String y) {
        return x == null ? y == null : x.equals(y);
    }

    private static JSONObject toJson(Location l) {
        JSONObject o = new JSONObject();
        try {
            o.put("type", l.type);
            o.put("path", l.path == null ? "/" : l.path);
            o.put("netProto", l.netProto);
            if (l.serverId != null) o.put("serverId", l.serverId);
            if (l.share != null) o.put("share", l.share);
        } catch (Throwable ignored) {
        }
        return o;
    }

    private static Location fromJson(JSONObject o) {
        if (o == null) return null;
        Location l = new Location();
        l.type = o.optInt("type", Location.LOCAL);
        l.path = o.optString("path", "/");
        l.netProto = o.optInt("netProto", 0);
        if (o.has("serverId") && !o.isNull("serverId")) l.serverId = o.optString("serverId", null);
        if (o.has("share") && !o.isNull("share")) l.share = o.optString("share", null);
        return l;
    }

    public static List<Item> loadBookmarks(Context c) {
        List<Item> list = new ArrayList<>();
        try {
            SharedPreferences sp = c.getSharedPreferences(Ui.PREF, 0);
            String raw = sp.getString(KEY_BOOKMARKS, "");
            if (raw == null || raw.isEmpty()) return list;
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Location l = fromJson(o.optJSONObject("location"));
                if (l == null) continue;
                Item it = new Item();
                it.name = o.optString("name", "");
                if (it.name.isEmpty()) it.name = "书签";
                it.location = l;
                list.add(it);
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    public static void saveBookmarks(Context c, List<Item> list) {
        try {
            JSONArray arr = new JSONArray();
            if (list != null) {
                for (Item it : list) {
                    if (it == null || it.location == null) continue;
                    JSONObject o = new JSONObject();
                    o.put("name", it.name == null ? "" : it.name);
                    o.put("location", toJson(it.location));
                    arr.put(o);
                }
            }
            c.getSharedPreferences(Ui.PREF, 0).edit().putString(KEY_BOOKMARKS, arr.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    public static Location loadStartup(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(Ui.PREF, 0);
            String raw = sp.getString(KEY_STARTUP, "");
            if (raw == null || raw.isEmpty()) return null;
            return fromJson(new JSONObject(raw));
        } catch (Throwable t) {
            return null;
        }
    }

    public static void saveStartup(Context c, Location l) {
        if (l == null) return;
        try {
            c.getSharedPreferences(Ui.PREF, 0).edit().putString(KEY_STARTUP, toJson(l).toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    public static void clearStartup(Context c) {
        try {
            c.getSharedPreferences(Ui.PREF, 0).edit().remove(KEY_STARTUP).apply();
        } catch (Throwable ignored) {
        }
    }
}